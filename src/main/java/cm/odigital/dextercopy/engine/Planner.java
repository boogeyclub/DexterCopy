package cm.odigital.dextercopy.engine;

import java.io.IOException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Turns "these sources, that destination, these options" into a {@link CopyPlan}.
 *
 * <p>Planning is deliberately separate from transferring. Walking a large tree
 * can take seconds, and doing it up front buys three things: a real progress
 * bar (we know the total byte count), a real ETA, and the ability to refuse a
 * job that cannot work (destination inside the source, nothing selected, ...)
 * before a single file has been touched.</p>
 *
 * <p>Conflicts are resolved here as well, once, on one thread. With the
 * "keep both" policy that guarantees two workers can never pick the same new
 * name for two different files.</p>
 */
public final class Planner {

    private static final int MAX_RENAME_ATTEMPTS = 100_000;

    /**
     * @param sources     files and/or folders selected by the user
     * @param destination folder that receives the copies
     * @param options     mode, conflict policy and friends
     * @throws PlanException when the selection cannot produce a sensible job
     */
    public CopyPlan plan(List<Path> sources, Path destination, CopyOptions requestedOptions) throws PlanException {
        if (sources == null || sources.isEmpty()) {
            throw new PlanException("Add at least one file or folder first.");
        }
        if (destination == null) {
            throw new PlanException("Choose a destination folder first.");
        }
        // A final local: the file-tree visitor below captures it, and anonymous
        // classes may only capture effectively final values.
        final CopyOptions options = requestedOptions == null ? new CopyOptions() : requestedOptions;

        Path dest = destination.toAbsolutePath().normalize();
        if (Files.exists(PathUtils.io(dest)) && !Files.isDirectory(PathUtils.io(dest))) {
            throw new PlanException("The destination is a file, not a folder:\n" + dest);
        }

        List<String> warnings = new ArrayList<>();
        List<Path> unique = deduplicate(sources, warnings);
        if (unique.isEmpty()) {
            throw new PlanException("None of the selected sources exist any more.");
        }
        List<Path> roots = dropNestedSources(unique, warnings);
        assertDestinationOutsideSources(roots, dest);

        List<CopyItem> items = new ArrayList<>();
        List<Path> directories = new ArrayList<>();
        List<Path> sourceDirectories = new ArrayList<>();
        List<Path> excluded = new ArrayList<>();
        Set<String> reserved = new HashSet<>();
        long totalBytes = 0L;

        for (Path root : roots) {
            if (Files.isDirectory(PathUtils.io(root))) {
                sourceDirectories.add(root);
                Path rootTarget = dest.resolve(PathUtils.fileName(root));
                directories.add(rootTarget);
                totalBytes += collectDirectory(root, rootTarget, options, items, directories, excluded,
                        warnings, reserved);
            } else if (options.getExclusions().isExcluded(root, null)) {
                excluded.add(root);
            } else {
                Path desired = dest.resolve(PathUtils.fileName(root));
                totalBytes += addFile(root, desired, sizeOf(root), options, items, warnings, reserved);
            }
        }

        if (items.isEmpty() && excluded.size() > 0) {
            warnings.add(excluded.size() + (excluded.size() == 1 ? " entry was" : " entries were")
                    + " excluded by your rules, so nothing is left to transfer.");
        }
        if (items.isEmpty() && warnings.isEmpty() && excluded.isEmpty()) {
            throw new PlanException("Nothing to transfer: the selection contains no files.");
        }
        return new CopyPlan(dest, items, directories, sourceDirectories, excluded, warnings, totalBytes);
    }

    // ---------------------------------------------------------------- sources

    private List<Path> deduplicate(List<Path> sources, List<String> warnings) {
        List<Path> unique = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Path source : sources) {
            if (source == null) {
                continue;
            }
            Path absolute = source.toAbsolutePath().normalize();
            if (!Files.exists(PathUtils.io(absolute))) {
                warnings.add("Skipped missing source: " + absolute);
                continue;
            }
            if (seen.add(PathUtils.key(absolute))) {
                unique.add(absolute);
            } else {
                warnings.add("Ignored duplicate selection: " + absolute);
            }
        }
        return unique;
    }

    /** Selecting both {@code C:\data} and {@code C:\data\pics} would copy the pictures twice. */
    private List<Path> dropNestedSources(List<Path> sources, List<String> warnings) {
        List<Path> roots = new ArrayList<>();
        for (Path candidate : sources) {
            boolean covered = false;
            for (Path other : sources) {
                if (!other.equals(candidate) && Files.isDirectory(PathUtils.io(other))
                        && PathUtils.isSameOrInside(other, candidate)) {
                    covered = true;
                    break;
                }
            }
            if (covered) {
                warnings.add("Ignored " + candidate + " (already inside another selected folder)");
            } else {
                roots.add(candidate);
            }
        }
        return roots;
    }

    private void assertDestinationOutsideSources(List<Path> roots, Path dest) throws PlanException {
        for (Path root : roots) {
            if (Files.isDirectory(PathUtils.io(root)) && PathUtils.isSameOrInside(root, dest)) {
                throw new PlanException("The destination folder is inside the source folder:\n"
                        + "  source      " + root + "\n"
                        + "  destination " + dest + "\n"
                        + "Pick a destination outside the folder you are copying.");
            }
        }
    }

    // ------------------------------------------------------------------ walk

    private long collectDirectory(final Path root,
                                  final Path rootTarget,
                                  final CopyOptions options,
                                  final List<CopyItem> items,
                                  final List<Path> directories,
                                  final List<Path> excluded,
                                  final List<String> warnings,
                                  final Set<String> reserved) {
        final long[] counted = new long[] {0L};
        try {
            Files.walkFileTree(root, EnumSet.noneOf(FileVisitOption.class), Integer.MAX_VALUE,
                    new SimpleFileVisitor<Path>() {
                        @Override
                        public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                            if (attrs.isSymbolicLink()) {
                                warnings.add("Skipped linked folder: " + dir);
                                return FileVisitResult.SKIP_SUBTREE;
                            }
                            if (options.getExclusions().isExcluded(dir, root)) {
                                excluded.add(dir);
                                return FileVisitResult.SKIP_SUBTREE;
                            }
                            directories.add(rootTarget.resolve(root.relativize(dir)));
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                            if (attrs.isSymbolicLink()) {
                                warnings.add("Skipped link: " + file);
                                return FileVisitResult.CONTINUE;
                            }
                            if (!attrs.isRegularFile()) {
                                warnings.add("Skipped special file: " + file);
                                return FileVisitResult.CONTINUE;
                            }
                            if (options.getExclusions().isExcluded(file, root)) {
                                excluded.add(file);
                                return FileVisitResult.CONTINUE;
                            }
                            Path target = rootTarget.resolve(root.relativize(file));
                            counted[0] += addFile(file, target, attrs.size(), options, items, warnings, reserved);
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFileFailed(Path file, IOException exc) {
                            warnings.add("Cannot read " + file + ": "
                                    + (exc == null ? "unknown error" : exc.getMessage()));
                            return FileVisitResult.CONTINUE;
                        }
                    });
        } catch (IOException e) {
            warnings.add("Cannot scan " + root + ": " + e.getMessage());
        }
        return counted[0];
    }

    // -------------------------------------------------------------- conflicts

    private long addFile(Path source,
                         Path desiredTarget,
                         long size,
                         CopyOptions options,
                         List<CopyItem> items,
                         List<String> warnings,
                         Set<String> reserved) {
        Path target = resolveTarget(desiredTarget, options.getConflictPolicy(), reserved);
        if (PathUtils.key(target).equals(PathUtils.key(source))) {
            warnings.add("Skipped " + source + " (destination is the same file)");
            return 0L;
        }

        CopyItem item = new CopyItem(source, target, size);
        boolean exists = Files.exists(PathUtils.io(target));
        if (exists) {
            if (options.getConflictPolicy() == ConflictPolicy.SKIP) {
                item.skip("already exists");
            } else if (options.getConflictPolicy() == ConflictPolicy.OVERWRITE
                    && Files.isDirectory(PathUtils.io(target))) {
                item.skip("a folder with that name already exists");
            }
        }
        items.add(item);
        return item.isSkipped() ? 0L : size;
    }

    private Path resolveTarget(Path desired, ConflictPolicy policy, Set<String> reserved) {
        if (policy == ConflictPolicy.RENAME
                && (Files.exists(PathUtils.io(desired)) || reserved.contains(PathUtils.key(desired)))) {
            return uniqueSibling(desired, reserved);
        }
        reserved.add(PathUtils.key(desired));
        return desired;
    }

    /** {@code report.pdf} -> {@code report (2).pdf}, skipping names that already exist. */
    private Path uniqueSibling(Path desired, Set<String> reserved) {
        String name = PathUtils.fileName(desired);
        String base = name;
        String extension = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) {
            base = name.substring(0, dot);
            extension = name.substring(dot);
        }
        for (int index = 2; index < MAX_RENAME_ATTEMPTS; index++) {
            Path candidate = desired.resolveSibling(base + " (" + index + ")" + extension);
            if (!Files.exists(PathUtils.io(candidate)) && reserved.add(PathUtils.key(candidate))) {
                return candidate;
            }
        }
        throw new IllegalStateException("Cannot find a free name for " + desired);
    }

    private long sizeOf(Path path) {
        try {
            return Files.size(PathUtils.io(path));
        } catch (IOException e) {
            return 0L;
        }
    }
}
