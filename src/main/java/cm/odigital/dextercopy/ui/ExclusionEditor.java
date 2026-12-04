package cm.odigital.dextercopy.ui;

import cm.odigital.dextercopy.engine.ExclusionRules;
import cm.odigital.dextercopy.settings.Settings;

import java.nio.file.InvalidPathException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * Structured editor for the exclusion rules: a list you can add to and remove
 * from, one-click presets, a global lock, a live pattern tester and a link to
 * the guide.
 *
 * <p>Everything here only edits the widget state; {@link #applyTo(Settings)}
 * writes it back, so Cancel in the settings dialog really cancels.</p>
 */
public final class ExclusionEditor extends VBox {

    /** Patterns people ask for most often, with a one-line explanation each. */
    private static final String[][] PRESETS = {
            {"*.tmp", "Temporary files"},
            {"Thumbs.db", "Windows thumbnail cache"},
            {"desktop.ini", "Explorer folder settings"},
            {".DS_Store", "macOS folder metadata"},
            {"~$*", "Office lock files"},
            {"*.crdownload", "Unfinished browser downloads"},
            {"*.log", "Log files"},
            {".git", "Git metadata"},
            {"node_modules", "JavaScript dependencies"},
            {"**/build/**", "Build output folders"},
            {"**/.idea/**", "IntelliJ project files"}
    };

    private final ObservableList<String> patterns = FXCollections.observableArrayList();
    private final ListView<String> patternList = new ListView<>(patterns);
    private final TextField addField = new TextField();
    private final Button addButton = new Button("Add");
    private final Button removeButton = new Button("Remove");
    private final CheckBox lockBox = new CheckBox("Lock exclusions globally (read-only, always enforced)");
    private final TextField testField = new TextField();
    private final Label testResult = new Label();
    private final Label status = new Label();
    private final VBox presetBox = new VBox(4);

    public ExclusionEditor() {
        super(10);
        setPadding(new Insets(12));

        Label intro = new Label("Files and folders that must never be copied or moved. "
                + "Folders are skipped entirely, so their contents are not even read.");
        intro.setWrapText(true);
        intro.getStyleClass().add("hint");

        patternList.setPrefHeight(180);
        patternList.setPlaceholder(new Label("No exclusions yet."));

        addField.setPromptText("Pattern, for example *.tmp or **/build/**");
        HBox.setHgrow(addField, Priority.ALWAYS);
        addButton.setOnAction(event -> addPattern(addField.getText()));
        addField.setOnAction(event -> addPattern(addField.getText()));
        removeButton.setOnAction(event -> removeSelected());
        HBox addRow = new HBox(8, addField, addButton, removeButton);
        addRow.setAlignment(Pos.CENTER_LEFT);

        lockBox.setOnAction(event -> updateLock());
        Label lockHint = new Label("Locked rules cannot be edited here and are used by every job. "
                + "Useful on a shared machine.");
        lockHint.setWrapText(true);
        lockHint.getStyleClass().add("hint");

        Button guideButton = new Button("Pattern guide");
        guideButton.setOnAction(event -> ExclusionGuideDialog.show(getScene() == null ? null : getScene().getWindow()));

        VBox left = new VBox(8, patternList, addRow, lockBox, lockHint, status);
        VBox.setVgrow(patternList, Priority.ALWAYS);
        HBox.setHgrow(left, Priority.ALWAYS);

        buildPresets();
        ScrollPane presetScroll = new ScrollPane(presetBox);
        presetScroll.setFitToWidth(true);
        presetScroll.setPrefHeight(180);
        presetScroll.setMinWidth(230);
        Label presetsTitle = new Label("Quick add");
        presetsTitle.getStyleClass().add("card-title");
        VBox right = new VBox(8, presetsTitle, presetScroll, guideButton);

        GridPane columns = new GridPane();
        columns.setHgap(16);
        columns.add(left, 0, 0);
        columns.add(right, 1, 0);
        javafx.scene.layout.ColumnConstraints first = new javafx.scene.layout.ColumnConstraints();
        first.setHgrow(Priority.ALWAYS);
        first.setPercentWidth(62);
        javafx.scene.layout.ColumnConstraints second = new javafx.scene.layout.ColumnConstraints();
        second.setPercentWidth(38);
        columns.getColumnConstraints().addAll(first, second);
        VBox.setVgrow(columns, Priority.ALWAYS);

        testField.setPromptText("Test a path, for example C:\\work\\node_modules\\pkg\\index.js");
        testField.textProperty().addListener((observable, oldText, newText) -> updateTest());
        testResult.getStyleClass().add("hint");
        Label testTitle = new Label("Does a path match?");
        testTitle.getStyleClass().add("card-title");
        VBox tester = new VBox(6, testTitle, testField, testResult);

        getChildren().addAll(intro, columns, tester);
    }

    // ------------------------------------------------------------------- data

    /** Fills the editor from saved settings. */
    public void load(Settings settings) {
        patterns.setAll(parse(settings.getExclusionText()));
        lockBox.setSelected(settings.isExclusionsLocked());
        updateLock();
        updatePresets();
        updateTest();
    }

    /** Writes the editor state back into the settings object (not to disk). */
    public void applyTo(Settings settings) {
        StringBuilder text = new StringBuilder();
        for (String pattern : patterns) {
            if (text.length() > 0) {
                text.append('\n');
            }
            text.append(pattern);
        }
        settings.setExclusionText(text.toString());
        settings.setExclusionsLocked(lockBox.isSelected());
    }

    public static List<String> parse(String text) {
        List<String> result = new ArrayList<>();
        if (text == null) {
            return result;
        }
        for (String line : text.split("\r?\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#") && !result.contains(trimmed)) {
                result.add(trimmed);
            }
        }
        return result;
    }

    // ---------------------------------------------------------------- actions

    private void addPattern(String raw) {
        if (lockBox.isSelected()) {
            return;
        }
        String pattern = raw == null ? "" : raw.trim();
        if (pattern.isEmpty()) {
            status.setText("Type a pattern first.");
            return;
        }
        if (patterns.contains(pattern)) {
            status.setText("Already in the list: " + pattern);
            return;
        }
        patterns.add(pattern);
        patterns.sort(String.CASE_INSENSITIVE_ORDER);
        addField.clear();
        status.setText("Added " + pattern);
        updatePresets();
        updateTest();
    }

    private void removeSelected() {
        if (lockBox.isSelected()) {
            return;
        }
        String selected = patternList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            status.setText("Select a pattern to remove.");
            return;
        }
        patterns.remove(selected);
        status.setText("Removed " + selected);
        updatePresets();
        updateTest();
    }

    private void updateLock() {
        boolean locked = lockBox.isSelected();
        patternList.setDisable(locked);
        addField.setDisable(locked);
        addButton.setDisable(locked);
        removeButton.setDisable(locked);
        presetBox.setDisable(locked);
        status.setText(locked
                ? "Locked: every job uses these patterns and they cannot be edited."
                : "Editable: changes apply to the next job.");
    }

    private void buildPresets() {
        for (final String[] preset : PRESETS) {
            final CheckBox box = new CheckBox(preset[0]);
            box.setTooltip(new javafx.scene.control.Tooltip(preset[1]));
            box.setOnAction(event -> {
                if (lockBox.isSelected()) {
                    box.setSelected(patterns.contains(preset[0]));
                    return;
                }
                if (box.isSelected()) {
                    if (!patterns.contains(preset[0])) {
                        patterns.add(preset[0]);
                    }
                } else {
                    patterns.remove(preset[0]);
                }
                patterns.sort(String.CASE_INSENSITIVE_ORDER);
                updateTest();
            });
            presetBox.getChildren().add(box);
        }
    }

    private void updatePresets() {
        for (javafx.scene.Node node : presetBox.getChildren()) {
            if (node instanceof CheckBox) {
                CheckBox box = (CheckBox) node;
                box.setSelected(patterns.contains(box.getText()));
            }
        }
    }

    private void updateTest() {
        String text = testField.getText() == null ? "" : testField.getText().trim();
        if (text.isEmpty()) {
            testResult.setText("Patterns match by name (*.tmp) or by path (**/build/**).");
            return;
        }
        ExclusionRules rules = ExclusionRules.fromText(String.join("\n", patterns));
        if (rules.isEmpty()) {
            testResult.setText("No patterns: nothing is excluded.");
            return;
        }
        try {
            String matched = rules.matchedPattern(Paths.get(text), null);
            if (matched == null) {
                testResult.setText("Allowed - no pattern matches this path.");
            } else {
                testResult.setText("Excluded by \"" + matched + "\"");
            }
        } catch (InvalidPathException invalid) {
            testResult.setText("That is not a valid path on this system.");
        }
    }

    /** Exposed for tests: the patterns currently in the editor. */
    public List<String> getPatterns() {
        return new ArrayList<>(patterns);
    }

    /** Exposed for tests: presets offered by the UI. */
    public static List<String> presetNames() {
        List<String> names = new ArrayList<>();
        for (String[] preset : PRESETS) {
            names.add(preset[0]);
        }
        return names;
    }

    static {
        // Keeps the preset array honest for tests: every entry has a description.
        for (String[] preset : PRESETS) {
            if (preset.length != 2) {
                throw new IllegalStateException("preset without description: " + Arrays.toString(preset));
            }
        }
    }
}
