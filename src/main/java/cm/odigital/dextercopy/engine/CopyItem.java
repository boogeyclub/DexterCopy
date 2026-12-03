package cm.odigital.dextercopy.engine;

import java.nio.file.Path;

/**
 * One file to transfer: where it comes from, where it goes, and how big it is.
 */
public final class CopyItem {

    private final Path source;
    private final Path target;
    private final long size;

    private boolean skipped;
    private String skipReason = "";

    public CopyItem(Path source, Path target, long size) {
        this.source = source;
        this.target = target;
        this.size = Math.max(0L, size);
    }

    public Path getSource() {
        return source;
    }

    public Path getTarget() {
        return target;
    }

    public long getSize() {
        return size;
    }

    public boolean isSkipped() {
        return skipped;
    }

    public String getSkipReason() {
        return skipReason;
    }

    /** Marks the item as intentionally not transferred (existing destination, self copy, ...). */
    public CopyItem skip(String reason) {
        this.skipped = true;
        this.skipReason = reason == null ? "" : reason;
        return this;
    }

    @Override
    public String toString() {
        return source + " -> " + target + (skipped ? " [skipped: " + skipReason + "]" : "");
    }
}
