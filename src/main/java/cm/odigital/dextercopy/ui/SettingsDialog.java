package cm.odigital.dextercopy.ui;

import cm.odigital.dextercopy.engine.ConflictPolicy;
import cm.odigital.dextercopy.engine.CopyOptions;
import cm.odigital.dextercopy.engine.EnginePreference;
import cm.odigital.dextercopy.engine.EngineSelector;
import cm.odigital.dextercopy.settings.Settings;

import java.net.URL;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

/**
 * Settings window: performance, behaviour and exclusions in tabs.
 *
 * <p>Edits happen on a copy; nothing is written until Save. Cancel therefore
 * really cancels, including half-typed exclusion patterns.</p>
 */
public final class SettingsDialog {

    private final Stage dialog = new Stage();
    private final Settings working;

    private final ComboBox<EnginePreference> engineBox =
            new ComboBox<>(FXCollections.observableArrayList(EnginePreference.values()));
    private final Spinner<Integer> workersSpinner =
            new Spinner<>(CopyOptions.MIN_THREADS, CopyOptions.MAX_THREADS, CopyOptions.defaultThreads());
    private final Spinner<Integer> bufferSpinner = new Spinner<>(1, 256, 8);
    private final CheckBox verifyBox = new CheckBox("Verify every file with SHA-256 after copying (about half the speed)");
    private final CheckBox timestampsBox = new CheckBox("Preserve modification times");

    private final ComboBox<ConflictPolicy> conflictBox =
            new ComboBox<>(FXCollections.observableArrayList(ConflictPolicy.values()));
    private final CheckBox openBox = new CheckBox("Open the destination folder when a job finishes");

    private final ExclusionEditor exclusions = new ExclusionEditor();
    private final Label engineStatus = new Label();

    private boolean saved;

    public SettingsDialog(Stage owner, Settings current) {
        this(owner, current, "performance");
    }

    /**
     * @param initialTab id of the tab to open: "performance", "behaviour",
     *                   "exclusions" or "about"
     */
    public SettingsDialog(Stage owner, Settings current, String initialTab) {
        this.working = current.copy();

        dialog.initOwner(owner);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle("Settings - DexterCopy");
        dialog.setMinWidth(860);
        dialog.setMinHeight(620);

        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(performanceTab(), behaviourTab(), exclusionsTab(), aboutTab());
        for (Tab tab : tabs.getTabs()) {
            if (tab.getId() != null && tab.getId().equals(initialTab)) {
                tabs.getSelectionModel().select(tab);
            }
        }

        Button cancelButton = new Button("Cancel");
        cancelButton.setOnAction(event -> dialog.close());
        Button saveButton = new Button("Save");
        saveButton.getStyleClass().add("primary");
        saveButton.setOnAction(event -> save());

        HBox buttons = new HBox(8, cancelButton, saveButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        buttons.setPadding(new Insets(12, 0, 0, 0));

        BorderPane root = new BorderPane(tabs);
        root.setBottom(buttons);
        root.setPadding(new Insets(16));

        Scene scene = new Scene(root, 900, 640);
        URL stylesheet = SettingsDialog.class.getResource("/cm/odigital/dextercopy/css/app.css");
        if (stylesheet != null) {
            scene.getStylesheets().add(stylesheet.toExternalForm());
        }
        dialog.setScene(scene);

        loadValues();
    }

    /** Shows the dialog and returns true when the user saved. */
    public boolean showAndWait() {
        dialog.showAndWait();
        return saved;
    }

    // ------------------------------------------------------------------- tabs

    private Tab performanceTab() {
        engineBox.setMaxWidth(Double.MAX_VALUE);
        workersSpinner.setEditable(true);
        bufferSpinner.setEditable(true);
        engineStatus.setWrapText(true);
        engineStatus.getStyleClass().add("hint");

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);
        grid.addRow(0, label("Transfer engine"), engineBox);
        grid.add(engineStatus, 1, 1);
        grid.addRow(2, label("Parallel workers"), workersSpinner);
        grid.add(hint("More workers help with many small files. 2-4 is usually best on a mechanical disk."), 1, 3);
        grid.addRow(4, label("Transfer buffer (MB)"), bufferSpinner);
        grid.add(hint("8 MB is a good default. Larger helps on very fast NVMe pairs."), 1, 5);
        grid.add(verifyBox, 1, 6);
        grid.add(timestampsBox, 1, 7);

        VBox box = new VBox(12, grid, new Separator(), hint(EngineSelector.availabilityText()));
        box.setPadding(new Insets(16));
        Tab tab = new Tab("Performance", box);
        tab.setId("performance");
        return tab;
    }

    private Tab behaviourTab() {
        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);
        grid.addRow(0, label("Default conflict policy"), conflictBox);
        grid.add(hint("Jobs started from the main window can still change this per run."), 1, 1);
        grid.add(openBox, 1, 2);

        VBox box = new VBox(12, grid);
        box.setPadding(new Insets(16));
        Tab tab = new Tab("Behaviour", box);
        tab.setId("behaviour");
        return tab;
    }

    private Tab exclusionsTab() {
        VBox.setVgrow(exclusions, Priority.ALWAYS);
        VBox box = new VBox(exclusions);
        box.setPadding(new Insets(6));
        Tab tab = new Tab("Exclusions", box);
        tab.setId("exclusions");
        return tab;
    }

    private Tab aboutTab() {
        Label title = new Label("DexterCopy");
        title.getStyleClass().add("app-title");
        Label version = new Label("Version 1.1 - high-speed copy and move");
        version.getStyleClass().add("hint");
        Label body = new Label(
                "Engine: Java NIO (transferTo) or Robocopy /MT on Windows.\n"
                + "Settings file: " + Settings.defaultFile() + "\n\n"
                + "Exclusions are applied to every job. When locked, they cannot be edited here.");
        body.setWrapText(true);
        VBox box = new VBox(8, title, version, new Separator(), body);
        box.setPadding(new Insets(16));
        Tab tab = new Tab("About", box);
        tab.setId("about");
        return tab;
    }

    private Label label(String text) {
        Label label = new Label(text);
        label.setMinWidth(170);
        return label;
    }

    private Label hint(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("hint");
        label.setWrapText(true);
        return label;
    }

    // ------------------------------------------------------------------ state

    private void loadValues() {
        engineBox.setValue(working.getEngine());
        workersSpinner.getValueFactory().setValue(working.getWorkers());
        bufferSpinner.getValueFactory().setValue(working.getBufferMegabytes());
        verifyBox.setSelected(working.isVerify());
        timestampsBox.setSelected(working.isPreserveTimestamps());
        conflictBox.setValue(working.getConflictPolicy());
        openBox.setSelected(working.isOpenDestinationWhenDone());
        exclusions.load(working);
    }

    private void save() {
        working.setEngine(engineBox.getValue());
        working.setWorkers(workersSpinner.getValue() == null ? CopyOptions.defaultThreads() : workersSpinner.getValue());
        working.setBufferMegabytes(bufferSpinner.getValue() == null ? 8 : bufferSpinner.getValue());
        working.setVerify(verifyBox.isSelected());
        working.setPreserveTimestamps(timestampsBox.isSelected());
        working.setConflictPolicy(conflictBox.getValue());
        working.setOpenDestinationWhenDone(openBox.isSelected());
        exclusions.applyTo(working);
        working.save();
        saved = true;
        dialog.close();
    }
}
