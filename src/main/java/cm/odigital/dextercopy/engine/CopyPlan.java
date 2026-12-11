package cm.odigital.dextercopy.engine;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The result of scanning the sources: every file to transfer, every folder to
 * create, and everything that looked suspicious while walking the tree.
 *
 * <p>A plan is produced once, on a background thread, before any data moves.
 * That is what makes an accurate progress bar and a meaningful ETA possible.</p>
 */
public final class CopyPlan {

    private final Path destination;
    private final List<CopyItem> items;
    private final List<Path> directories;
    private final List<Path> sourceDirectories;
    private final List<Path> excluded;
    private final List<String> warnings;
    private final long totalBytes;

    public CopyPlan(Path destination,
                    List<CopyItem> items,
                    List<Path> directories,
                    List<Path> sourceDirectories,
                    List<Path> excluded,
                    List<String> warnings,
                    long totalBytes) {
        this.destination = destination;
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
        this.directories = Collections.unmodifiableList(new ArrayList<>(directories));
        this.sourceDirectories = Collections.unmodifiableList(new ArrayList<>(sourceDirectories));
        this.excluded = Collections.unmodifiableList(new ArrayList<>(excluded));
        this.warnings = Collections.unmodifiableList(new ArrayList<>(warnings));
        this.totalBytes = totalBytes;
    }

    public Path getDestination() {
        return destination;
    }

    public List<CopyItem> getItems() {
        return items;
    }

    public List<Path> getDirectories() {
        return directories;
    }

    /** Folder sources, kept so a MOVE job can remove the emptied source trees afterwards. */
    public List<Path> getSourceDirectories() {
        return sourceDirectories;
    }

    /** Files and folders skipped because of the user's exclusion patterns. */
    public List<Path> getExcluded() {
        return excluded;
    }

    public int getExcludedCount() {
        return excluded.size();
    }

    public List<String> getWarnings() {
        return warnings;
    }

    /** Bytes that will actually be transferred (skipped items excluded). */
    public long getTotalBytes() {
        return totalBytes;
    }

    public int getTotalFiles() {
        return items.size();
    }

    public int getSkippedCount() {
        int skipped = 0;
        for (CopyItem item : items) {
            if (item.isSkipped()) {
                skipped++;
            }
        }
        return skipped;
    }

    public int getFilesToTransfer() {
        return items.size() - getSkippedCount();
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    /** One-line description used in the log and in the status bar. */
    public String describe() {
        return Formats.files(getFilesToTransfer()) + ", " + Formats.bytes(totalBytes);
    }
}
