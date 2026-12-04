package cm.odigital.dextercopy.engine;

import cm.odigital.dextercopy.engine.robocopy.RobocopyCommand;
import cm.odigital.dextercopy.engine.robocopy.RobocopyExclusions;
import cm.odigital.dextercopy.engine.robocopy.RobocopyOutput;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Native Windows backend: {@code robocopy /MT} instead of copying through the JVM.
 *
 * <p>This is the fastest option on Windows for trees of many small files, where
 * per-file latency dominates: Robocopy works with several native threads, uses
 * the Win32 copy path directly, and knows about long paths, ACLs, retries and
 * locked files. For one huge file the difference is small - the device is the
 * limit either way.</p>
 *
 * <p>Progress is approximate by necessity: Robocopy prints one line per file
 * with its size, which the engine parses, but it never reports a running total.</p>
 */
public final class RobocopyEngine implements CopyEngine {

    private static final long CANCEL_POLL_MILLIS = 120L;

    /** Robocopy exit codes 0-7 mean "worked", 8 and above mean trouble. */
    private static final int FIRST_FAILURE_CODE = 8;

    @Override
    public String getName() {
        return "Robocopy /MT (native)";
    }

    /** True on Windows when {@code robocopy.exe} is where Windows keeps it. */
    public static boolean isAvailable() {
        try {
            return PathUtils.isWindows() && Files.isRegularFile(executable());
        } catch (RuntimeException unexpected) {
            return false;
        }
    }

    public static Path executable() {
        String systemRoot = System.getenv("SystemRoot");
        if (systemRoot == null || systemRoot.trim().isEmpty()) {
            systemRoot = "C:\\Windows";
        }
        return Paths.get(systemRoot, "System32", "robocopy.exe");
    }

    @Override
    public CopyResult execute(CopyPlan plan,
                              CopyOptions options,
                              ProgressListener listener,
                              CancellationToken token) throws IOException {
        long startedNanos = System.nanoTime();
        Counters counters = new Counters();

        Files.createDirectories(PathUtils.io(plan.getDestination()));

        List<Job> jobs = buildJobs(plan, options);
        listener.onStarted(plan);

        String executable = executable().toString();
        for (Job job : jobs) {
            if (token.isCancelled()) {
                break;
            }
            runJob(executable, job, options, listener, token, counters);
        }

        CopyResult result = buildResult(counters, token, startedNanos);
        listener.onFinished(result);
        return result;
    }

    // ------------------------------------------------------------------- jobs

    /** One Robocopy invocation: a folder tree, or a set of files sharing a parent. */
    private static final class Job {

        private final Path source;
        private final Path destination;
        private final List<String> fileNames;
        private final boolean directory;
        private final boolean move;

        private Job(Path source, Path destination, List<String> fileNames, boolean directory, boolean move) {
            this.source = source;
            this.destination = destination;
            this.fileNames = fileNames;
            this.directory = directory;
            this.move = move;
        }
    }

    private List<Job> buildJobs(CopyPlan plan, CopyOptions options) throws IOException {
        boolean move = options.getMode() == CopyMode.MOVE;
        List<Job> jobs = new ArrayList<>();

        for (Path root : plan.getSourceDirectories()) {
            RobocopyExclusions.Mapping mapping = RobocopyExclusions.map(options.getExclusions(), root);
            if (mapping == null) {
                throw new IOException("These exclusion patterns cannot be expressed for Robocopy; "
                        + "switch the engine to Java NIO in Settings.");
            }
            Path target = plan.getDestination().resolve(PathUtils.fileName(root));
            jobs.add(new Job(root, target, null, true, move));
        }

        // Files that were selected on their own (not part of a copied folder).
        Map<Path, List<String>> looseFiles = new LinkedHashMap<>();
        for (CopyItem item : plan.getItems()) {
            if (item.isSkipped()) {
                continue;
            }
            if (isInsideAnyDirectoryRoot(item.getSource(), plan.getSourceDirectories())) {
                continue;
            }
            Path parent = item.getSource().getParent();
            if (parent == null) {
                continue;
            }
            List<String> names = looseFiles.get(parent);
            if (names == null) {
                names = new ArrayList<>();
                looseFiles.put(parent, names);
            }
            names.add(PathUtils.fileName(item.getSource()));
        }
        for (Map.Entry<Path, List<String>> entry : looseFiles.entrySet()) {
            jobs.add(new Job(entry.getKey(), plan.getDestination(), entry.getValue(), false, move));
        }
        return jobs;
    }

    private boolean isInsideAnyDirectoryRoot(Path file, List<Path> roots) {
        for (Path root : roots) {
            if (PathUtils.isSameOrInside(root, file)) {
                return true;
            }
        }
        return false;
    }

    // -------------------------------------------------------------- execution

    private void runJob(String executable,
                        Job job,
                        CopyOptions options,
                        ProgressListener listener,
                        CancellationToken token,
                        Counters counters) throws IOException {
        RobocopyExclusions.Mapping mapping = RobocopyExclusions.map(options.getExclusions(), job.source);
        List<String> command;
        if (job.directory) {
            command = RobocopyCommand.forDirectory(executable, job.source, job.destination,
                    job.move, options, mapping);
        } else {
            command = RobocopyCommand.forFiles(executable, job.source, job.destination,
                    job.fileNames, job.move, options, null);
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);

        Process process;
        try {
            process = builder.start();
        } catch (IOException cannotStart) {
            throw new IOException("Robocopy could not be started: " + cannotStart.getMessage(), cannotStart);
        }

        Thread watcher = startCancellationWatcher(process, token);
        long fallbackSize = averageSize(options);
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), Charset.defaultCharset()))) {
            String line = reader.readLine();
            while (line != null) {
                if (token.isCancelled()) {
                    process.destroyForcibly();
                    break;
                }
                RobocopyOutput.FileRecord record = RobocopyOutput.parseFileLine(line);
                if (record != null) {
                    if (record.isFailed()) {
                        counters.failed.incrementAndGet();
                        counters.failures.add(new FileFailure(
                                new CopyItem(Paths.get(record.getPath()), Paths.get(record.getPath()), 0L),
                                "robocopy could not copy this file"));
                    } else if (record.isSkipped()) {
                        counters.skipped.incrementAndGet();
                    } else {
                        long bytes = record.hasSize() && record.getBytes() >= 0
                                ? record.getBytes() : fallbackSize;
                        counters.bytes.addAndGet(bytes);
                        counters.copied.incrementAndGet();
                        listener.onBytesTransferred(bytes);
                        listener.onFilesCompleted(1);
                    }
                } else if (RobocopyOutput.isErrorLine(line)) {
                    counters.failures.add(new FileFailure(
                            new CopyItem(job.source, job.destination, 0L), line.trim()));
                }
                line = reader.readLine();
            }
        } finally {
            watcher.interrupt();
        }

        int exitCode;
        try {
            exitCode = process.waitFor();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            return;
        }
        if (exitCode >= FIRST_FAILURE_CODE) {
            counters.failures.add(new FileFailure(
                    new CopyItem(job.source, job.destination, 0L),
                    "robocopy exit code " + exitCode + describeExitCode(exitCode)));
        }
    }

    private long averageSize(CopyOptions options) {
        // Robocopy occasionally omits the size column; fall back to a small constant
        // so the byte counter keeps moving instead of stalling.
        return 64L * 1024L;
    }

    private String describeExitCode(int exitCode) {
        if ((exitCode & 16) != 0) {
            return " (fatal error, nothing was copied)";
        }
        if ((exitCode & 8) != 0) {
            return " (some files could not be copied)";
        }
        return "";
    }

    private Thread startCancellationWatcher(final Process process, final CancellationToken token) {
        Thread watcher = new Thread(() -> {
            try {
                while (process.isAlive()) {
                    if (token.isCancelled()) {
                        process.destroyForcibly();
                        return;
                    }
                    Thread.sleep(CANCEL_POLL_MILLIS);
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        }, "dextercopy-robocopy-watch");
        watcher.setDaemon(true);
        watcher.start();
        return watcher;
    }

    private CopyResult buildResult(Counters counters, CancellationToken token, long startedNanos) {
        long elapsedMillis = (System.nanoTime() - startedNanos) / 1_000_000L;
        return new CopyResult(
                counters.bytes.get(),
                counters.copied.get(),
                counters.skipped.get(),
                counters.failed.get(),
                0,
                token.isCancelled(),
                elapsedMillis,
                new ArrayList<>(counters.failures));
    }

    private static final class Counters {
        private final AtomicLong bytes = new AtomicLong();
        private final AtomicInteger copied = new AtomicInteger();
        private final AtomicInteger skipped = new AtomicInteger();
        private final AtomicInteger failed = new AtomicInteger();
        private final Queue<FileFailure> failures = new ConcurrentLinkedQueue<>();
    }
}
