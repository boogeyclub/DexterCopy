package cm.odigital.dextercopy.engine;

/**
 * What to do when the destination already contains a file with the same name.
 */
public enum ConflictPolicy {

    /** Replace the existing destination file. */
    OVERWRITE("Overwrite"),

    /** Leave the existing destination file alone and skip the source. */
    SKIP("Skip"),

    /** Copy anyway under a free name ("report (2).pdf"). */
    RENAME("Keep both (rename)");

    private final String label;

    ConflictPolicy(String label) {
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
