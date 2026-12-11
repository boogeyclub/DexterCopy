package cm.odigital.dextercopy;

import javafx.application.Application;

/**
 * Plain {@code main} class, separate from the JavaFX application, so the program
 * also starts when the JavaFX modules are on the class path rather than the
 * module path (for example from a fat jar).
 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        Application.launch(DexterCopyApp.class, args);
    }
}
