package cm.odigital.dextercopy.engine;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cooperative cancellation flag shared between the UI thread and the worker threads.
 *
 * <p>The engine checks this between chunks, so cancelling a 200 GB transfer stops
 * within milliseconds instead of after the current file has finished.</p>
 */
public final class CancellationToken {

    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    /** Ask every worker to stop at the next safe point. Idempotent. */
    public void cancel() {
        cancelled.set(true);
    }

    public boolean isCancelled() {
        return cancelled.get();
    }

    /** Convenience for call sites that want to bail out early. */
    public void throwIfCancelled() {
        if (cancelled.get()) {
            throw new CancelledException();
        }
    }

    /** Internal signal used by the engine; not part of the public contract. */
    public static final class CancelledException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public CancelledException() {
            super("Transfer cancelled", null, false, false);
        }
    }
}
