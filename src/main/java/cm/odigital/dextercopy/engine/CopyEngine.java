package cm.odigital.dextercopy.engine;

import java.io.IOException;

/**
 * A transfer strategy. Implementations are pluggable so a faster
 * platform-specific backend (for example {@code robocopy /MT}) can be added
 * without touching the UI.
 */
public interface CopyEngine {

    /** Short name shown in the log, e.g. "NIO (FileChannel.transferTo)". */
    String getName();

    /**
     * Executes the plan. Returns only when every item has been attempted or the
     * token was cancelled.
     *
     * @throws IOException if the destination itself cannot be created, which
     *                     makes the whole job pointless
     */
    CopyResult execute(CopyPlan plan, CopyOptions options, ProgressListener listener, CancellationToken token)
            throws IOException;
}
