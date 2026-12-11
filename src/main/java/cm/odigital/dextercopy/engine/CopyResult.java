package cm.odigital.dextercopy.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What actually happened during a job.
 */
public final class CopyResult {

    private final long bytesCopied;
    private final int filesCopied;
    private final int filesSkipped;
    private final int filesFailed;
    private final int filesVerified;
    private final boolean cancelled;
    private final long elapsedMillis;
    private final List<FileFailure> failures;

    public CopyResult(long bytesCopied,
                      int filesCopied,
                      int filesSkipped,
                      int filesFailed,
                      int filesVerified,
                      boolean cancelled,
                      long elapsedMillis,
                      List<FileFailure> failures) {
        this.bytesCopied = bytesCopied;
        this.filesCopied = filesCopied;
        this.filesSkipped = filesSkipped;
        this.filesFailed = filesFailed;
        this.filesVerified = filesVerified;
        this.cancelled = cancelled;
        this.elapsedMillis = Math.max(0L, elapsedMillis);
        this.failures = Collections.unmodifiableList(new ArrayList<>(failures));
    }

    public long getBytesCopied() {
        return bytesCopied;
    }

    public int getFilesCopied() {
        return filesCopied;
    }

    public int getFilesSkipped() {
        return filesSkipped;
    }

    public int getFilesFailed() {
        return filesFailed;
    }

    public int getFilesVerified() {
        return filesVerified;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public long getElapsedMillis() {
        return elapsedMillis;
    }

    public List<FileFailure> getFailures() {
        return failures;
    }

    /** Average throughput of the whole job, in bytes per second. */
    public double getAverageSpeed() {
        if (elapsedMillis <= 0) {
            return 0;
        }
        return bytesCopied / (elapsedMillis / 1000.0);
    }

    public boolean isSuccess() {
        return !cancelled && filesFailed == 0;
    }

    /** Human readable one-liner for the status bar and the log. */
    public String summary() {
        StringBuilder text = new StringBuilder();
        text.append(cancelled ? "Cancelled" : "Finished");
        text.append(" - ").append(Formats.files(filesCopied)).append(" (").append(Formats.bytes(bytesCopied)).append(')');
        if (filesSkipped > 0) {
            text.append(", ").append(filesSkipped).append(" skipped");
        }
        if (filesFailed > 0) {
            text.append(", ").append(filesFailed).append(" failed");
        }
        if (filesVerified > 0) {
            text.append(", ").append(filesVerified).append(" verified");
        }
        text.append(" in ").append(Formats.duration(elapsedMillis));
        text.append(" (").append(Formats.speed(getAverageSpeed())).append(')');
        return text.toString();
    }
}
