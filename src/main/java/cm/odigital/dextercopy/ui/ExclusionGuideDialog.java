package cm.odigital.dextercopy.ui;

import java.net.URL;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * Plain-language reference for the exclusion syntax, reachable from the
 * settings dialog and from Help, so users do not have to guess what
 * {@code **} does.
 */
public final class ExclusionGuideDialog {

    private static final String GUIDE =
            "EXCLUSION PATTERNS - HOW THEY WORK\n"
            + "\n"
            + "One pattern per line. Blank lines and lines starting with # are ignored.\n"
            + "Patterns apply to every copy and move, including jobs started from Preview.\n"
            + "\n"
            + "1. A pattern WITHOUT a slash matches a NAME, at any depth\n"
            + "   *.tmp            every file ending in .tmp\n"
            + "   Thumbs.db        that file, anywhere\n"
            + "   node_modules     that folder anywhere, including everything inside\n"
            + "   ~$*              Office lock files\n"
            + "\n"
            + "2. A pattern WITH a slash matches a PATH relative to the folder you copy\n"
            + "   src/generated/**     only below src/generated\n"
            + "   **/build/**          any build folder, at any depth\n"
            + "   docs/drafts/report.docx\n"
            + "\n"
            + "3. Wildcards\n"
            + "   *    any characters inside one path element (not across folders)\n"
            + "   ?    exactly one character\n"
            + "   **   any number of folders\n"
            + "\n"
            + "GOOD TO KNOW\n"
            + "\n"
            + "- Excluding a folder skips the whole subtree: nothing inside it is read,\n"
            + "  which is what makes node_modules almost free to skip.\n"
            + "- A MOVE leaves excluded files (and their folders) in place. Nothing is\n"
            + "  ever deleted that was not transferred.\n"
            + "- Excluding an explicitly selected file also works; the preview and the\n"
            + "  log will say so, because 'always excluded' means always.\n"
            + "- Matching is case-insensitive on Windows and case-sensitive elsewhere.\n"
            + "- Use the tester at the bottom of the Exclusions tab to check a pattern\n"
            + "  before trusting it: paste a path and it tells you which rule matched.\n"
            + "\n"
            + "COMMON PRESETS\n"
            + "\n"
            + "   *.tmp  Thumbs.db  desktop.ini  .DS_Store  ~$*  *.crdownload\n"
            + "   .git  node_modules  **/build/**  **/.idea/**  *.log\n"
            + "\n"
            + "LOCKING\n"
            + "\n"
            + "When 'Lock exclusions globally' is on, the list is read-only and every job\n"
            + "uses it. That is the mode to use on a shared or production machine: the\n"
            + "rules cannot be changed by accident while a transfer runs.\n";

    private ExclusionGuideDialog() {
    }

    public static void show(Window owner) {
        Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle("Exclusion patterns - guide");

        TextArea text = new TextArea(GUIDE);
        text.setEditable(false);
        text.setWrapText(false);
        text.setPrefRowCount(26);
        text.getStyleClass().add("log");

        Button closeButton = new Button("Close");
        closeButton.setOnAction(event -> dialog.close());
        HBox buttons = new HBox(closeButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        buttons.setPadding(new Insets(12, 0, 0, 0));

        BorderPane root = new BorderPane(text);
        root.setBottom(buttons);
        root.setPadding(new Insets(16));

        Scene scene = new Scene(root, 760, 620);
        URL stylesheet = ExclusionGuideDialog.class.getResource("/cm/odigital/dextercopy/css/app.css");
        if (stylesheet != null) {
            scene.getStylesheets().add(stylesheet.toExternalForm());
        }
        dialog.setScene(scene);
        dialog.showAndWait();
    }
}
