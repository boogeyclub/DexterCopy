package cm.odigital.dextercopy.engine;

/**
 * Callbacks from the engine. Implementations are called from worker threads,
 * so a UI implementation must marshal to its own thread (JavaFX:
 * {@code Platform.runLater}).
 *
 * <p>Every method has a no-op default so callers only override what they need.</p>
 */
public interface ProgressListener {

    /** Planning finished, the transfer is about to start. */
    default void onStarted(CopyPlan plan) {
    }

    /** A worker picked up a file. */
    default void onFileStarted(CopyItem item) {
    }

    /** Bytes were written since the last call; may fire many times per file. */
    default void onBytesTransferred(long bytes) {
    }

    default void onFileCompleted(CopyItem item) {
    }

    /**
     * Number of files finished, for backends that cannot map output lines back to
     * {@link CopyItem}s (Robocopy prints relative paths).
     */
    default void onFilesCompleted(int count) {
    }

    default void onFileSkipped(CopyItem item, String reason) {
    }

    default void onFileFailed(CopyItem item, String message) {
    }

    default void onFinished(CopyResult result) {
    }
}
