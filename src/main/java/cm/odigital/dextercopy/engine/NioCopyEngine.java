package cm.odigital.dextercopy.engine;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The default transfer backend: {@link FileChannel#transferTo(long, long, java.nio.channels.WritableByteChannel)}
 * with a pool of workers.
 *
 * <p>Why this is fast:</p>
 * <ul>
 *   <li>{@code transferTo} hands the copy to the kernel, so data does not have to
 *       pass through a Java byte array. That removes one copy per buffer and, on
 *       platforms that support it, becomes a single {@code sendfile}/{@code CopyFile}
 *       style operation.</li>
 *   <li>An 8 MiB buffer means a handful of syscalls per gigabyte instead of tens
 *       of thousands.</li>
 *   <li>Several workers in parallel are what actually matters for directories
 *       full of small files, where per-file latency dominates throughput.</li>
 *   <li>A move inside one volume is a rename, which is effectively free.</li>
 * </ul>
 *
 * <p>Every worker checks the {@link CancellationToken} between chunks, so
 * cancelling stops a huge file in milliseconds and deletes the half-written
 * destination.</p>
 */
public final class NioCopyEngine implements CopyEngine {

    /** One retry covers the classic "file is briefly locked by a virus scanner" case. */
    private static final int MAX_RETRIES = 1;
    private static final long RETRY_DELAY_MILLIS = 250L;

    /** Cap for the buffered fallback path so a 256 MiB setting cannot exhaust the heap per worker. */
    private static final int MAX_FALLBACK_BUFFER = 16 * 1024 * 1024;

    /** Above this average file size, more workers stop helping and start hurting. */
    private static final long LARGE_FILE_THRESHOLD = 64L * 1024L * 1024L;
    private static final int LARGE_FILE_WORKERS = 4;

    @Override
    public String getName() {
        return "NIO (FileChannel.transferTo)";
    }

    @Override
    public CopyResult execute(CopyPlan plan,
                              CopyOptions options,
                              ProgressListener listener,
                              CancellationToken token) throws IOException {
        long startedNanos = System.nanoTime();
        Counters counters = new Counters();

        Files.createDirectories(PathUtils.io(plan.getDestination()));
        for (Path directory : plan.getDirectories()) {
            if (token.isCancelled()) {
                break;
            }
            Files.createDirectories(PathUtils.io(directory));
        }

        listener.onStarted(plan);

        List<CopyItem> items = plan.getItems();
        if (!items.isEmpty()) {
            int workers = workerCount(options, plan);
            ExecutorService pool = Executors.newFixedThreadPool(workers, new WorkerFactory());
            try {
                List<Future<?>> futures = new ArrayList<>(items.size());
                for (final CopyItem item : items) {
                    futures.add(pool.submit(new Runnable() {
                        @Override
                        public void run() {
                            process(item, options, listener, token, counters);
                        }
                    }));
                }
                pool.shutdown();
                for (Future<?> future : futures) {
                    try {
                        future.get();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        token.cancel();
                    } catch (ExecutionException e) {
                        // Failures are recorded per file inside process(); nothing to add here.
                    }
                }
            } finally {
                pool.shutdownNow();
            }
        }

        if (options.getMode() == CopyMode.MOVE && !token.isCancelled()) {
            for (Path sourceDirectory : plan.getSourceDirectories()) {
                pruneEmptyDirectories(sourceDirectory);
            }
        }

        CopyResult result = buildResult(counters, token, startedNanos);
        listener.onFinished(result);
        return result;
    }

    /**
     * Worker count for this job.
     *
     * <p>Many workers win when files are small, because the time is spent waiting
     * on per-file latency. When the average file is large, extra workers only make
     * the head and the cache thrash, so the pool is capped. Both numbers stay
     * inside the user's setting.</p>
     */
    private int workerCount(CopyOptions options, CopyPlan plan) {
        int configured = Math.max(1, Math.min(options.getThreads(), plan.getFilesToTransfer()));
        long files = Math.max(1, plan.getFilesToTransfer());
        long averageBytes = plan.getTotalBytes() / files;
        if (averageBytes >= LARGE_FILE_THRESHOLD) {
            return Math.max(1, Math.min(configured, LARGE_FILE_WORKERS));
        }
        return configured;
    }

    // --------------------------------------------------------------- one file

    private void process(CopyItem item,
                         CopyOptions options,
                         ProgressListener listener,
                         CancellationToken token,
                         Counters counters) {
        if (token.isCancelled() || Thread.currentThread().isInterrupted()) {
            return;
        }
        listener.onFileStarted(item);

        if (item.isSkipped()) {
            counters.skipped.incrementAndGet();
            listener.onFileSkipped(item, item.getSkipReason());
            return;
        }

        IOException failure = null;
        for (int attempt = 0; attempt <= MAX_RETRIES; attempt++) {
            if (token.isCancelled()) {
                return;
            }
            try {
                transfer(item, options, token, counters, listener);
                failure = null;
                break;
            } catch (CancelledTransfer cancelled) {
                return;
            } catch (IOException e) {
                failure = e;
                if (attempt < MAX_RETRIES) {
                    deleteQuietly(item.getTarget());
                    sleepQuietly(RETRY_DELAY_MILLIS);
                }
            }
        }

        if (failure != null) {
            String message = describe(failure);
            counters.failed.incrementAndGet();
            counters.failures.add(new FileFailure(item, message));
            listener.onFileFailed(item, message);
            return;
        }
        counters.copied.incrementAndGet();
        listener.onFileCompleted(item);
    }

    private void transfer(CopyItem item,
                          CopyOptions options,
                          CancellationToken token,
                          Counters counters,
                          ProgressListener listener) throws IOException {
        Path source = PathUtils.io(item.getSource());
        Path target = PathUtils.io(item.getTarget());

        // A move inside a single volume is a rename: instant, no data copied.
        if (options.getMode() == CopyMode.MOVE && sameRoot(item.getSource(), item.getTarget())) {
            try {
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
                counters.bytes.addAndGet(item.getSize());
                listener.onBytesTransferred(item.getSize());
                return;
            } catch (IOException renameFailed) {
                // Cross-volume, permission problem or target locked: fall back to copy + delete.
            }
        }

        copyBytes(item, source, target, options, token, counters, listener);

        if (options.isPreserveTimestamps()) {
            applyTimestamp(source, target);
        }
        if (options.isVerify()) {
            verifyChecksum(item, counters);
        }
        if (options.getMode() == CopyMode.MOVE) {
            Files.delete(source);
        }
    }

    // ------------------------------------------------------------- byte moving

    private void copyBytes(CopyItem item,
                           Path source,
                           Path target,
                           CopyOptions options,
                           CancellationToken token,
                           Counters counters,
                           ProgressListener listener) throws IOException {
        long size = item.getSize();
        try {
            copyChannels(item, source, target, size, options, token, counters, listener);
        } catch (NoSuchFileException missingFolder) {
            // The planner pre-creates every directory, so this only happens when a
            // folder appeared between planning and transfer (or was created late).
            Path parent = target.getParent();
            if (parent == null) {
                throw missingFolder;
            }
            Files.createDirectories(parent);
            copyChannels(item, source, target, size, options, token, counters, listener);
        }
    }

    private void copyChannels(CopyItem item,
                              Path source,
                              Path target,
                              long size,
                              CopyOptions options,
                              CancellationToken token,
                              Counters counters,
                              ProgressListener listener) throws IOException {
        try (FileChannel in = FileChannel.open(source, StandardOpenOption.READ);
             FileChannel out = FileChannel.open(target,
                     StandardOpenOption.CREATE,
                     StandardOpenOption.WRITE,
                     StandardOpenOption.TRUNCATE_EXISTING)) {

            long position = 0L;
            int stalls = 0;
            while (position < size) {
                if (token.isCancelled()) {
                    throw new CancelledTransfer();
                }
                long chunk = Math.min((long) options.getBufferSize(), size - position);
                long written = in.transferTo(position, chunk, out);
                if (written > 0) {
                    position += written;
                    counters.bytes.addAndGet(written);
                    listener.onBytesTransferred(written);
                    stalls = 0;
                } else {
                    // Some filesystems return 0 instead of EOF for special files;
                    // after two stalls, finish with an explicit read/write loop.
                    stalls++;
                    if (stalls >= 2) {
                        copyWithBuffers(in, out, position, size, options, token, counters, listener);
                        break;
                    }
                }
            }
        } catch (CancelledTransfer cancelled) {
            deleteQuietly(item.getTarget());
            throw cancelled;
        } catch (IOException e) {
            deleteQuietly(item.getTarget());
            throw e;
        }
    }

    private void copyWithBuffers(FileChannel in,
                                 FileChannel out,
                                 long position,
                                 long size,
                                 CopyOptions options,
                                 CancellationToken token,
                                 Counters counters,
                                 ProgressListener listener) throws IOException {
        int bufferSize = Math.min(options.getBufferSize(), MAX_FALLBACK_BUFFER);
        ByteBuffer buffer = ByteBuffer.allocateDirect(bufferSize);
        in.position(position);
        out.position(position);
        long current = position;
        while (current < size) {
            if (token.isCancelled()) {
                throw new CancelledTransfer();
            }
            buffer.clear();
            buffer.limit((int) Math.min((long) buffer.capacity(), size - current));
            int read = in.read(buffer);
            if (read < 0) {
                break;
            }
            buffer.flip();
            while (buffer.hasRemaining()) {
                out.write(buffer);
            }
            current += read;
            counters.bytes.addAndGet(read);
            listener.onBytesTransferred(read);
        }
    }

    // ----------------------------------------------------------------- helpers

    private boolean sameRoot(Path source, Path target) {
        Path sourceRoot = source.toAbsolutePath().getRoot();
        Path targetRoot = target.toAbsolutePath().getRoot();
        return sourceRoot != null && sourceRoot.equals(targetRoot);
    }

    private void applyTimestamp(Path source, Path target) {
        try {
            Files.setLastModifiedTime(target, Files.getLastModifiedTime(source));
        } catch (IOException ignored) {
            // Nice to have: a filesystem without timestamp support is not an error.
        }
    }

    private void verifyChecksum(CopyItem item, Counters counters) throws IOException {
        String sourceHash = Checksums.sha256(item.getSource());
        String targetHash = Checksums.sha256(item.getTarget());
        counters.verified.incrementAndGet();
        if (!sourceHash.equals(targetHash)) {
            throw new IOException("verification failed: checksum mismatch");
        }
    }

    /** A MOVE leaves empty source folders behind; remove them bottom-up. */
    private void pruneEmptyDirectories(Path root) {
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
                    try {
                        Files.deleteIfExists(PathUtils.io(dir));
                    } catch (IOException notEmptyOrInUse) {
                        // A folder that still holds skipped files must stay.
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
            // Best effort only; the transfer itself already succeeded.
        }
    }

    private void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(PathUtils.io(path));
        } catch (IOException ignored) {
            // Nothing useful to do: the caller is already reporting a failure.
        }
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String describe(IOException failure) {
        String message = failure.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return failure.getClass().getSimpleName();
        }
        return message;
    }

    private CopyResult buildResult(Counters counters, CancellationToken token, long startedNanos) {
        long elapsedMillis = (System.nanoTime() - startedNanos) / 1_000_000L;
        return new CopyResult(
                counters.bytes.get(),
                counters.copied.get(),
                counters.skipped.get(),
                counters.failed.get(),
                counters.verified.get(),
                token.isCancelled(),
                elapsedMillis,
                new ArrayList<>(counters.failures));
    }

    // ------------------------------------------------------------ inner types

    /** Thrown internally to unwind a worker without being reported as a failure. */
    private static final class CancelledTransfer extends IOException {
        private static final long serialVersionUID = 1L;

        CancelledTransfer() {
            super("cancelled", null);
        }
    }

    private static final class Counters {
        private final AtomicLong bytes = new AtomicLong();
        private final AtomicInteger copied = new AtomicInteger();
        private final AtomicInteger skipped = new AtomicInteger();
        private final AtomicInteger failed = new AtomicInteger();
        private final AtomicInteger verified = new AtomicInteger();
        private final Queue<FileFailure> failures = new ConcurrentLinkedQueue<>();
    }

    private static final class WorkerFactory implements ThreadFactory {
        private final AtomicInteger sequence = new AtomicInteger();

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "dextercopy-worker-" + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }
}
