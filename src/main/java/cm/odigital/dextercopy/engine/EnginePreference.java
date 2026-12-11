package cm.odigital.dextercopy.engine;

/**
 * Which transfer backend the user wants. Lives in the engine package so the
 * engine never has to depend on the settings layer.
 */
public enum EnginePreference {

    AUTO("Automatic (fastest available)"),
    JAVA("Java NIO (portable)"),
    ROBOCOPY("Robocopy /MT (Windows)");

    private final String label;

    EnginePreference(String label) {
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
