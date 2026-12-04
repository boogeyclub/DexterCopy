package cm.odigital.dextercopy;

import cm.odigital.dextercopy.ui.MainView;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;

/**
 * JavaFX application entry point: builds the window and loads the stylesheet.
 */
public final class DexterCopyApp extends Application {

    @Override
    public void start(Stage stage) {
        MainView view = new MainView(stage);
        Scene scene = new Scene(view, 1060, 780);

        URL stylesheet = DexterCopyApp.class.getResource("css/app.css");
        if (stylesheet != null) {
            scene.getStylesheets().add(stylesheet.toExternalForm());
        }

        stage.setTitle("DexterCopy");
        applyIcon(stage);
        stage.setMinWidth(900);
        stage.setMinHeight(660);
        stage.setScene(scene);
        stage.show();
    }

    /** Window, taskbar and Alt-Tab icon, taken from the bundled 512px artwork. */
    private void applyIcon(Stage stage) {
        try (InputStream stream = DexterCopyApp.class.getResourceAsStream("icon.png")) {
            if (stream != null) {
                stage.getIcons().add(new Image(stream));
            }
        } catch (IOException ignored) {
            // A missing or unreadable icon must never stop the application from starting.
        }
    }
}
