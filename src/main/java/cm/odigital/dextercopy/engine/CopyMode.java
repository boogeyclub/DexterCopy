package cm.odigital.dextercopy.engine;

/**
 * What DexterCopy should do with a source entry.
 */
public enum CopyMode {

    /** Duplicate the sources into the destination, leaving the originals untouched. */
    COPY("Copy"),

    /** Move the sources into the destination (rename when possible, copy + delete otherwise). */
    MOVE("Move");

    private final String label;

    CopyMode(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    @Override
    public String toString() {
        return label;
    }
}
