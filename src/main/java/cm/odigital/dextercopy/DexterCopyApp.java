package cm.odigital.dextercopy;

import cm.odigital.dextercopy.ui.MainView;

import java.net.URL;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * JavaFX application entry point: builds the window and loads the stylesheet.
 */
public final class DexterCopyApp extends Application {

    @Override
    public void start(Stage stage) {
        MainView view = new MainView(stage);
        Scene scene = new Scene(view, 1060, 780);

        URL stylesheet = DexterCopyApp.class.getResource("app.css");
        if (stylesheet != null) {
            scene.getStylesheets().add(stylesheet.toExternalForm());
        }

        stage.setTitle("DexterCopy");
        stage.setMinWidth(900);
        stage.setMinHeight(660);
        stage.setScene(scene);
        stage.show();
    }
}
