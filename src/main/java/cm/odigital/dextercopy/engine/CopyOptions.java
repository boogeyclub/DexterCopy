package cm.odigital.dextercopy.engine;

/**
 * Immutable-ish bag of settings for one copy / move job.
 *
 * <p>All setters return {@code this} so a job can be configured fluently:</p>
 *
 * <pre>{@code
 * CopyOptions options = new CopyOptions()
 *         .setMode(CopyMode.MOVE)
 *         .setConflictPolicy(ConflictPolicy.RENAME)
 *         .setThreads(8)
 *         .setVerify(true);
 * }</pre>
 */
public final class CopyOptions {

    /** Default transfer buffer: 8 MiB. Large enough to keep the kernel busy, small enough to stay cache friendly. */
    public static final int DEFAULT_BUFFER_SIZE = 8 * 1024 * 1024;

    /** Hard bounds so a bad value cannot turn into an OutOfMemoryError. */
    public static final int MIN_BUFFER_SIZE = 64 * 1024;
    public static final int MAX_BUFFER_SIZE = 256 * 1024 * 1024;

    public static final int MIN_THREADS = 1;
    public static final int MAX_THREADS = 32;

    private CopyMode mode = CopyMode.COPY;
    private ConflictPolicy conflictPolicy = ConflictPolicy.OVERWRITE;
    private int threads = defaultThreads();
    private int bufferSize = DEFAULT_BUFFER_SIZE;
    private boolean verify = false;
    private boolean preserveTimestamps = true;
    private ExclusionRules exclusions = ExclusionRules.none();

    /**
     * Sensible default worker count: more workers help with many small files,
     * while a single spinning disk is usually fastest with 2-4.
     */
    public static int defaultThreads() {
        int cores = Runtime.getRuntime().availableProcessors();
        return Math.max(2, Math.min(8, cores));
    }

    public CopyMode getMode() {
        return mode;
    }

    public CopyOptions setMode(CopyMode mode) {
        this.mode = mode == null ? CopyMode.COPY : mode;
        return this;
    }

    public ConflictPolicy getConflictPolicy() {
        return conflictPolicy;
    }

    public CopyOptions setConflictPolicy(ConflictPolicy conflictPolicy) {
        this.conflictPolicy = conflictPolicy == null ? ConflictPolicy.OVERWRITE : conflictPolicy;
        return this;
    }

    public int getThreads() {
        return threads;
    }

    public CopyOptions setThreads(int threads) {
        this.threads = Math.max(MIN_THREADS, Math.min(MAX_THREADS, threads));
        return this;
    }

    public int getBufferSize() {
        return bufferSize;
    }

    public CopyOptions setBufferSize(int bufferSize) {
        this.bufferSize = Math.max(MIN_BUFFER_SIZE, Math.min(MAX_BUFFER_SIZE, bufferSize));
        return this;
    }

    /** Read both files back after copying and compare SHA-256 digests. Halves the throughput of a job. */
    public boolean isVerify() {
        return verify;
    }

    public CopyOptions setVerify(boolean verify) {
        this.verify = verify;
        return this;
    }

    public boolean isPreserveTimestamps() {
        return preserveTimestamps;
    }

    public CopyOptions setPreserveTimestamps(boolean preserveTimestamps) {
        this.preserveTimestamps = preserveTimestamps;
        return this;
    }

    /** Patterns for files and folders that must never be transferred. */
    public ExclusionRules getExclusions() {
        return exclusions;
    }

    public CopyOptions setExclusions(ExclusionRules exclusions) {
        this.exclusions = exclusions == null ? ExclusionRules.none() : exclusions;
        return this;
    }
}
