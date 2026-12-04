package cm.odigital.dextercopy.ui;

import cm.odigital.dextercopy.engine.CancellationToken;
import cm.odigital.dextercopy.engine.ConflictPolicy;
import cm.odigital.dextercopy.engine.CopyEngine;
import cm.odigital.dextercopy.engine.CopyItem;
import cm.odigital.dextercopy.engine.CopyMode;
import cm.odigital.dextercopy.engine.CopyOptions;
import cm.odigital.dextercopy.engine.CopyPlan;
import cm.odigital.dextercopy.engine.CopyResult;
import cm.odigital.dextercopy.engine.EnginePreference;
import cm.odigital.dextercopy.engine.EngineSelector;
import cm.odigital.dextercopy.engine.ExclusionRules;
import cm.odigital.dextercopy.engine.FileFailure;
import cm.odigital.dextercopy.engine.Formats;
import cm.odigital.dextercopy.engine.PathUtils;
import cm.odigital.dextercopy.engine.PlanException;
import cm.odigital.dextercopy.engine.Planner;
import cm.odigital.dextercopy.engine.ProgressListener;
import cm.odigital.dextercopy.settings.Settings;

import java.awt.Desktop;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.RadioButton;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

/**
 * The main window: menu bar, sources, destination, job options, progress and log.
 *
 * <p>All configuration that is not per-job lives in {@link Settings} and is
 * edited in {@link SettingsDialog}. The window keeps only what changes from run
 * to run: the source list, the destination, copy or move, and the conflict
 * policy.</p>
 */
public final class MainView extends BorderPane {

    private static final int LOG_LIMIT = 120_000;
    private static final long SAMPLE_NANOS = 200_000_000L;

    private final Stage stage;
    private Settings settings;

    private final ObservableList<SourceEntry> sources = FXCollections.observableArrayList();
    private final TableView<SourceEntry> sourceTable = new TableView<>();
    private final Label sourcesCount = new Label();
    private final TextField destinationField = new TextField();
    private final RadioButton copyModeButton = new RadioButton(CopyMode.COPY.getLabel());
    private final RadioButton moveModeButton = new RadioButton(CopyMode.MOVE.getLabel());
    private final ComboBox<ConflictPolicy> conflictBox =
            new ComboBox<>(FXCollections.observableArrayList(ConflictPolicy.values()));
    private final Label settingsSummary = new Label();
    private final Label exclusionsSummary = new Label();

    private final Button addFilesButton = new Button("Add files...");
    private final Button addFolderButton = new Button("Add folder...");
    private final Button removeButton = new Button("Remove");
    private final Button clearButton = new Button("Clear");
    private final Button browseButton = new Button("Browse...");
    private final Button previewButton = new Button("Preview");
    private final Button startButton = new Button("Start");
    private final Button cancelButton = new Button("Cancel");
    private final Button openButton = new Button("Open destination");

    private final ProgressBar progressBar = new ProgressBar(0);
    private final Label statusLabel = new Label("Ready");
    private final Label detailLabel = new Label();
    private final TextArea logArea = new TextArea();

    private final AtomicLong transferredBytes = new AtomicLong();
    private final AtomicInteger filesDone = new AtomicInteger();
    private volatile long totalBytes;
    private volatile int totalFiles;
    private volatile boolean running;
    private volatile boolean scanning;

    private Thread jobThread;
    private CancellationToken token;

    private long lastSampleNanos;
    private long lastSampleBytes;
    private double speed;

    public MainView(Stage stage) {
        this.stage = stage;
        this.settings = Settings.load();

        setPadding(new Insets(12));
        setTop(buildTop());
        setCenter(buildBody());
        setBottom(buildFooter());

        wireEvents();
        startTicker();
        updateSourceCount();
        updateSettingsSummary();
        conflictBox.setValue(settings.getConflictPolicy());
    }

    // ------------------------------------------------------------------ layout

    private Node buildTop() {
        ImageView logo = buildLogo();
        Label title = new Label("DexterCopy");
        title.getStyleClass().add("app-title");
        Label subtitle = new Label("High-speed copy and move - many sources, one destination.");
        subtitle.getStyleClass().add("app-subtitle");
        VBox titles = new VBox(2, title, subtitle);

        HBox header = new HBox(12);
        if (logo != null) {
            header.getChildren().add(logo);
        }
        header.getChildren().add(titles);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(10, 0, 12, 2));

        VBox top = new VBox(buildMenuBar(), header);
        return top;
    }

    private ImageView buildLogo() {
        try {
            java.net.URL resource = MainView.class.getResource("/cm/odigital/dextercopy/icon.png");
            if (resource == null) {
                return null;
            }
            ImageView view = new ImageView(new Image(resource.toExternalForm()));
            view.setFitWidth(42);
            view.setPreserveRatio(true);
            return view;
        } catch (RuntimeException missing) {
            return null;
        }
    }

    private MenuBar buildMenuBar() {
        MenuItem addFiles = new MenuItem("Add files...");
        addFiles.setAccelerator(KeyCombination.keyCombination("Shortcut+O"));
        addFiles.setOnAction(event -> chooseFiles());

        MenuItem addFolder = new MenuItem("Add folder...");
        addFolder.setAccelerator(KeyCombination.keyCombination("Shortcut+Shift+O"));
        addFolder.setOnAction(event -> chooseFolder());

        MenuItem remove = new MenuItem("Remove selected");
        remove.setOnAction(event -> removeSelected());

        MenuItem clear = new MenuItem("Clear list");
        clear.setOnAction(event -> sources.clear());

        MenuItem exit = new MenuItem("Exit");
        exit.setOnAction(event -> stage.close());

        Menu file = new Menu("File");
        file.getItems().addAll(addFiles, addFolder, new SeparatorMenuItem(), remove, clear,
                new SeparatorMenuItem(), exit);

        MenuItem settingsItem = new MenuItem("Settings...");
        settingsItem.setAccelerator(KeyCombination.keyCombination("Shortcut+Comma"));
        settingsItem.setOnAction(event -> openSettings());

        MenuItem exclusionsItem = new MenuItem("Exclusions...");
        exclusionsItem.setOnAction(event -> openExclusions());

        Menu edit = new Menu("Edit");
        edit.getItems().addAll(settingsItem, exclusionsItem);

        MenuItem guide = new MenuItem("Exclusion patterns guide");
        guide.setOnAction(event -> ExclusionGuideDialog.show(stage));

        MenuItem about = new MenuItem("About DexterCopy");
        about.setOnAction(event -> showAbout());

        Menu help = new Menu("Help");
        help.getItems().addAll(guide, about);

        MenuBar menuBar = new MenuBar(file, edit, help);
        menuBar.setUseSystemMenuBar(true);
        return menuBar;
    }

    private Node buildBody() {
        return new VBox(12, buildSourcesCard(), buildDestinationCard(), buildJobCard());
    }

    private Node buildSourcesCard() {
        Label title = new Label("Sources");
        title.getStyleClass().add("card-title");
        sourcesCount.getStyleClass().add("hint");
        HBox titleRow = new HBox(10, title, sourcesCount);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        buildTable();
        VBox.setVgrow(sourceTable, Priority.ALWAYS);

        HBox buttons = new HBox(8, addFilesButton, addFolderButton, removeButton, clearButton);
        buttons.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(8, titleRow, sourceTable, buttons);
        card.getStyleClass().add("card");
        VBox.setVgrow(card, Priority.ALWAYS);
        return card;
    }

    private void buildTable() {
        TableColumn<SourceEntry, String> nameColumn = new TableColumn<>("Name");
        nameColumn.setCellValueFactory(cell -> cell.getValue().nameProperty());
        nameColumn.setPrefWidth(250);

        TableColumn<SourceEntry, String> typeColumn = new TableColumn<>("Type");
        typeColumn.setCellValueFactory(cell -> cell.getValue().typeProperty());
        typeColumn.setPrefWidth(80);

        TableColumn<SourceEntry, String> sizeColumn = new TableColumn<>("Size");
        sizeColumn.setCellValueFactory(cell -> cell.getValue().sizeProperty());
        sizeColumn.setPrefWidth(90);

        TableColumn<SourceEntry, String> locationColumn = new TableColumn<>("Location");
        locationColumn.setCellValueFactory(cell -> cell.getValue().locationProperty());
        locationColumn.setPrefWidth(400);

        sourceTable.getColumns().add(nameColumn);
        sourceTable.getColumns().add(typeColumn);
        sourceTable.getColumns().add(sizeColumn);
        sourceTable.getColumns().add(locationColumn);
        sourceTable.setItems(sources);
        sourceTable.getSelectionModel().setSelectionMode(javafx.scene.control.SelectionMode.MULTIPLE);
        sourceTable.setPlaceholder(new Label("Drop files or folders here, or use the buttons below."));
        sourceTable.setPrefHeight(190);
        sourceTable.setMinHeight(120);
    }

    private Node buildDestinationCard() {
        Label title = new Label("Destination");
        title.getStyleClass().add("card-title");
        destinationField.setPromptText("Folder that receives the copies");
        HBox.setHgrow(destinationField, Priority.ALWAYS);
        HBox row = new HBox(8, destinationField, browseButton);
        row.setAlignment(Pos.CENTER_LEFT);
        VBox card = new VBox(8, title, row);
        card.getStyleClass().add("card");
        return card;
    }

    private Node buildJobCard() {
        Label title = new Label("This job");
        title.getStyleClass().add("card-title");

        ToggleGroup modeGroup = new ToggleGroup();
        copyModeButton.setToggleGroup(modeGroup);
        moveModeButton.setToggleGroup(modeGroup);
        copyModeButton.setSelected(true);
        HBox modeRow = new HBox(12, copyModeButton, moveModeButton);
        modeRow.setAlignment(Pos.CENTER_LEFT);

        conflictBox.setPrefWidth(180);
        HBox conflictRow = new HBox(8, new Label("On conflict:"), conflictBox);
        conflictRow.setAlignment(Pos.CENTER_LEFT);

        settingsSummary.getStyleClass().add("hint");
        exclusionsSummary.getStyleClass().add("hint");
        Button settingsButton = new Button("Settings...");
        settingsButton.setOnAction(event -> openSettings());
        Button exclusionsButton = new Button("Edit...");
        exclusionsButton.setOnAction(event -> openExclusions());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox firstRow = new HBox(16, modeRow, conflictRow, spacer, settingsButton);
        firstRow.setAlignment(Pos.CENTER_LEFT);

        HBox secondRow = new HBox(10, settingsSummary);
        secondRow.setAlignment(Pos.CENTER_LEFT);
        HBox thirdRow = new HBox(10, exclusionsSummary, exclusionsButton);
        thirdRow.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(8, title, firstRow, secondRow, thirdRow);
        card.getStyleClass().add("card");
        return card;
    }

    private Node buildFooter() {
        progressBar.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(progressBar, Priority.ALWAYS);
        statusLabel.getStyleClass().add("status");
        detailLabel.getStyleClass().add("hint");

        HBox statusRow = new HBox(14, progressBar, statusLabel);
        statusRow.setAlignment(Pos.CENTER_LEFT);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        startButton.getStyleClass().add("primary");
        cancelButton.getStyleClass().add("danger");
        cancelButton.setDisable(true);
        HBox actions = new HBox(8, detailLabel, spacer, openButton, previewButton, cancelButton, startButton);
        actions.setAlignment(Pos.CENTER_LEFT);

        logArea.setEditable(false);
        logArea.setWrapText(false);
        logArea.setPrefRowCount(5);
        logArea.getStyleClass().add("log");
        logArea.setPromptText("Progress and failures are logged here.");

        VBox footer = new VBox(10, statusRow, actions, logArea);
        footer.setPadding(new Insets(12, 0, 0, 0));
        return footer;
    }

    // ------------------------------------------------------------------ events

    private void wireEvents() {
        addFilesButton.setOnAction(event -> chooseFiles());
        addFolderButton.setOnAction(event -> chooseFolder());
        removeButton.setOnAction(event -> removeSelected());
        clearButton.setOnAction(event -> sources.clear());
        browseButton.setOnAction(event -> chooseDestination());
        previewButton.setOnAction(event -> previewJob());
        startButton.setOnAction(event -> startJob());
        cancelButton.setOnAction(event -> cancelJob());
        openButton.setOnAction(event -> openDestination());

        sources.addListener((ListChangeListener<SourceEntry>) change -> updateSourceCount());

        setOnDragOver(event -> {
            if (event.getDragboard().hasFiles()) {
                event.acceptTransferModes(TransferMode.COPY);
            }
            event.consume();
        });
        setOnDragDropped(event -> {
            Dragboard board = event.getDragboard();
            boolean accepted = false;
            if (board.hasFiles()) {
                for (File file : board.getFiles()) {
                    addSource(file.toPath());
                }
                accepted = true;
            }
            event.setDropCompleted(accepted);
            event.consume();
        });
    }

    private void chooseFiles() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Add files to copy");
        List<File> files = chooser.showOpenMultipleDialog(stage);
        if (files != null) {
            for (File file : files) {
                addSource(file.toPath());
            }
        }
    }

    private void chooseFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Add a folder to copy");
        File folder = chooser.showDialog(stage);
        if (folder != null) {
            addSource(folder.toPath());
        }
    }

    private void chooseDestination() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Choose the destination folder");
        Path current = destination();
        if (current != null && Files.isDirectory(current)) {
            try {
                chooser.setInitialDirectory(current.toFile());
            } catch (IllegalArgumentException ignored) {
                // Disconnected shares cannot be used as a starting point.
            }
        }
        File folder = chooser.showDialog(stage);
        if (folder != null) {
            destinationField.setText(folder.getAbsolutePath());
        }
    }

    private void addSource(Path path) {
        if (path == null || !Files.exists(path)) {
            return;
        }
        Path absolute = path.toAbsolutePath().normalize();
        String key = PathUtils.key(absolute);
        for (SourceEntry entry : sources) {
            if (PathUtils.key(entry.getPath()).equals(key)) {
                statusLabel.setText("Already in the list: " + PathUtils.fileName(absolute));
                return;
            }
        }
        sources.add(new SourceEntry(absolute));
    }

    private void removeSelected() {
        List<SourceEntry> selected = new ArrayList<>(sourceTable.getSelectionModel().getSelectedItems());
        sources.removeAll(selected);
    }

    private void updateSourceCount() {
        long files = 0;
        long folders = 0;
        for (SourceEntry entry : sources) {
            if (entry.getKind() == SourceEntry.Kind.FOLDER) {
                folders++;
            } else {
                files++;
            }
        }
        sourcesCount.setText(sources.isEmpty() ? "nothing selected yet"
                : files + " file(s), " + folders + " folder(s)");
    }

    private Path destination() {
        String text = destinationField.getText();
        if (text == null || text.trim().isEmpty()) {
            return null;
        }
        try {
            return Paths.get(text.trim());
        } catch (InvalidPathException e) {
            return null;
        }
    }

    // --------------------------------------------------------------- settings

    private void openSettings() {
        if (running || scanning) {
            return;
        }
        SettingsDialog dialog = new SettingsDialog(stage, settings);
        if (dialog.showAndWait()) {
            settings = Settings.load();
            conflictBox.setValue(settings.getConflictPolicy());
            updateSettingsSummary();
            appendLog("Settings saved.");
        }
    }

    private void openExclusions() {
        if (running || scanning) {
            return;
        }
        SettingsDialog dialog = new SettingsDialog(stage, settings, "exclusions");
        if (dialog.showAndWait()) {
            settings = Settings.load();
            updateSettingsSummary();
            appendLog("Exclusion rules saved.");
        }
    }

    private void updateSettingsSummary() {
        String engine = settings.getEngine() == EnginePreference.AUTO
                ? "engine automatic"
                : "engine " + settings.getEngine().getLabel();
        settingsSummary.setText(engine
                + "  -  " + settings.getWorkers() + " workers"
                + ", " + settings.getBufferMegabytes() + " MB buffer"
                + (settings.isVerify() ? ", SHA-256 verify" : "")
                + (settings.isPreserveTimestamps() ? ", keep timestamps" : ""));

        ExclusionRules rules = ExclusionRules.fromText(settings.getExclusionText());
        if (rules.isEmpty()) {
            exclusionsSummary.setText("Exclusions: none");
        } else {
            exclusionsSummary.setText("Exclusions: " + rules.size() + " pattern(s)"
                    + (settings.isExclusionsLocked() ? " - locked" : ""));
        }
    }

    // -------------------------------------------------------------------- job

    private void startJob() {
        if (running || scanning) {
            return;
        }
        if (!validateSelection()) {
            return;
        }
        final List<Path> paths = sourcePaths();
        final Path target = destination();
        final CopyOptions options = buildOptions();
        final CancellationToken jobToken = new CancellationToken();
        this.token = jobToken;

        resetProgress();
        setRunning(true);
        appendLog("");
        appendLog("== " + options.getMode().getLabel() + " " + paths.size()
                + " source(s) -> " + target);
        statusLabel.setText("Scanning sources...");

        jobThread = new Thread(() -> runJob(paths, target, options, jobToken), "dextercopy-job");
        jobThread.setDaemon(true);
        jobThread.start();
    }

    private boolean validateSelection() {
        if (sources.isEmpty()) {
            warn("Nothing to do", "Add at least one file or folder.");
            return false;
        }
        if (destination() == null) {
            warn("No destination", "Choose the folder that should receive the copies.");
            return false;
        }
        return true;
    }

    private List<Path> sourcePaths() {
        List<Path> paths = new ArrayList<>();
        for (SourceEntry entry : sources) {
            paths.add(entry.getPath());
        }
        return paths;
    }

    private void runJob(List<Path> paths, Path destination, CopyOptions options, CancellationToken jobToken) {
        try {
            final CopyPlan plan;
            try {
                plan = new Planner().plan(paths, destination, options);
            } catch (PlanException e) {
                Platform.runLater(() -> {
                    appendLog("Cannot start: " + e.getMessage());
                    warn("Cannot start", e.getMessage());
                    setRunning(false);
                    statusLabel.setText("Ready");
                });
                return;
            }
            Platform.runLater(() -> startTransfer(plan, options, jobToken));
        } catch (Throwable failure) {
            Platform.runLater(() -> {
                appendLog("Unexpected error: " + failure);
                warn("Unexpected error", String.valueOf(failure.getMessage()));
                setRunning(false);
                statusLabel.setText("Failed");
            });
        }
    }

    /** Pre-flight: renders the plan without touching the disk. */
    private void previewJob() {
        if (running || scanning) {
            return;
        }
        if (!validateSelection()) {
            return;
        }
        final List<Path> paths = sourcePaths();
        final Path target = destination();
        final CopyOptions options = buildOptions();

        setScanning(true);
        statusLabel.setText("Scanning for preview...");

        Thread previewer = new Thread(() -> {
            try {
                final CopyPlan plan = new Planner().plan(paths, target, options);
                Platform.runLater(() -> {
                    setScanning(false);
                    PreviewDialog dialog = new PreviewDialog(stage, plan, options,
                            () -> startWithPlan(plan, options));
                    dialog.show();
                    if (!running) {
                        statusLabel.setText("Ready");
                    }
                });
            } catch (PlanException e) {
                Platform.runLater(() -> {
                    setScanning(false);
                    statusLabel.setText("Ready");
                    warn("Cannot preview", e.getMessage());
                });
            } catch (Throwable failure) {
                Platform.runLater(() -> {
                    setScanning(false);
                    statusLabel.setText("Ready");
                    warn("Cannot preview", String.valueOf(failure));
                });
            }
        }, "dextercopy-preview");
        previewer.setDaemon(true);
        previewer.start();
    }

    private void startWithPlan(CopyPlan plan, CopyOptions options) {
        if (running) {
            return;
        }
        final CancellationToken jobToken = new CancellationToken();
        this.token = jobToken;
        resetProgress();
        setRunning(true);
        appendLog("");
        appendLog("== " + options.getMode().getLabel() + " " + sources.size()
                + " source(s) -> " + plan.getDestination());
        startTransfer(plan, options, jobToken);
    }

    /** Executes a plan on a background thread. Must be called on the JavaFX thread. */
    private void startTransfer(final CopyPlan plan, final CopyOptions options, final CancellationToken jobToken) {
        totalBytes = plan.getTotalBytes();
        totalFiles = plan.getFilesToTransfer();
        transferredBytes.set(0);
        filesDone.set(0);
        lastSampleNanos = 0;
        lastSampleBytes = 0;
        speed = 0;

        CopyEngine engine = EngineSelector.select(settings.getEngine(), options.getExclusions());
        String fallback = EngineSelector.fallbackReason(settings.getEngine(), options.getExclusions());
        if (!fallback.isEmpty()) {
            appendLog("note: " + fallback);
        }
        appendLog("Engine: " + engine.getName());
        appendLog("Planned " + plan.describe()
                + (plan.getExcludedCount() > 0 ? ", " + plan.getExcludedCount() + " excluded" : "")
                + (plan.getSkippedCount() > 0 ? ", " + plan.getSkippedCount() + " skipped" : ""));
        for (String warning : plan.getWarnings()) {
            appendLog("note: " + warning);
        }
        statusLabel.setText(options.getMode() == CopyMode.MOVE ? "Moving..." : "Copying...");

        Thread worker = new Thread(() -> {
            try {
                CopyResult result = engine.execute(plan, options, new UiProgressListener(), jobToken);
                Platform.runLater(() -> finishJob(result));
            } catch (Throwable failure) {
                Platform.runLater(() -> {
                    appendLog("Unexpected error: " + failure);
                    warn("Unexpected error", String.valueOf(failure.getMessage()));
                    setRunning(false);
                    statusLabel.setText("Failed");
                });
            }
        }, "dextercopy-job");
        worker.setDaemon(true);
        jobThread = worker;
        worker.start();
    }

    private void cancelJob() {
        CancellationToken current = token;
        if (current != null) {
            current.cancel();
            statusLabel.setText("Cancelling...");
            cancelButton.setDisable(true);
        }
    }

    private void finishJob(CopyResult result) {
        setRunning(false);
        if (!result.isCancelled()) {
            progressBar.setProgress(1.0);
        }
        if (result.isCancelled()) {
            statusLabel.setText("Cancelled");
        } else if (result.getFilesFailed() > 0) {
            statusLabel.setText("Finished with errors");
        } else {
            statusLabel.setText("Done");
        }
        detailLabel.setText(result.summary());
        appendLog(result.summary());

        if (result.getFilesFailed() > 0) {
            appendLog("Failures:");
            int shown = 0;
            for (FileFailure failure : result.getFailures()) {
                if (shown >= 50) {
                    appendLog("  ... " + (result.getFilesFailed() - shown) + " more");
                    break;
                }
                appendLog("  " + failure.getSource() + " - " + failure.getMessage());
                shown++;
            }
            warn("Finished with errors", result.getFilesFailed()
                    + " file(s) could not be transferred. The log lists them.");
        } else if (!result.isCancelled() && settings.isOpenDestinationWhenDone()) {
            openDestination();
        }
    }

    private CopyOptions buildOptions() {
        ConflictPolicy policy = conflictBox.getValue();
        return new CopyOptions()
                .setMode(moveModeButton.isSelected() ? CopyMode.MOVE : CopyMode.COPY)
                .setConflictPolicy(policy == null ? settings.getConflictPolicy() : policy)
                .setThreads(settings.getWorkers())
                .setBufferSize(settings.getBufferSize())
                .setVerify(settings.isVerify())
                .setPreserveTimestamps(settings.isPreserveTimestamps())
                .setExclusions(ExclusionRules.fromText(settings.getExclusionText()));
    }

    private void resetProgress() {
        transferredBytes.set(0);
        filesDone.set(0);
        totalBytes = 0;
        totalFiles = 0;
        speed = 0;
        lastSampleNanos = 0;
        lastSampleBytes = 0;
        progressBar.setProgress(0);
        detailLabel.setText("");
    }

    private void setRunning(boolean value) {
        this.running = value;
        updateControls();
    }

    private void setScanning(boolean value) {
        this.scanning = value;
        updateControls();
    }

    private void updateControls() {
        boolean locked = running || scanning;
        addFilesButton.setDisable(locked);
        addFolderButton.setDisable(locked);
        removeButton.setDisable(locked);
        clearButton.setDisable(locked);
        browseButton.setDisable(locked);
        destinationField.setDisable(locked);
        sourceTable.setDisable(locked);
        conflictBox.setDisable(locked);
        copyModeButton.setDisable(locked);
        moveModeButton.setDisable(locked);
        startButton.setDisable(locked);
        previewButton.setDisable(locked);
        cancelButton.setDisable(!running);
    }

    private void startTicker() {
        new AnimationTimer() {
            private long lastTick;

            @Override
            public void handle(long now) {
                if (now - lastTick < 100_000_000L) {
                    return;
                }
                lastTick = now;
                if (running) {
                    updateProgress(now);
                }
            }
        }.start();
    }

    private void updateProgress(long now) {
        long done = transferredBytes.get();
        long total = totalBytes;
        int files = totalFiles;
        int finished = filesDone.get();

        double progress = 0;
        if (total > 0) {
            progress = Math.min(1.0, done / (double) total);
        } else if (files > 0) {
            progress = Math.min(1.0, finished / (double) files);
        }
        progressBar.setProgress(progress);

        if (lastSampleNanos == 0) {
            lastSampleNanos = now;
            lastSampleBytes = done;
        } else if (now - lastSampleNanos >= SAMPLE_NANOS) {
            double instant = (done - lastSampleBytes) / ((now - lastSampleNanos) / 1_000_000_000.0);
            speed = speed <= 0 ? instant : speed * 0.7 + instant * 0.3;
            lastSampleNanos = now;
            lastSampleBytes = done;
        }

        StringBuilder detail = new StringBuilder();
        detail.append(Formats.bytes(done)).append(" of ").append(Formats.bytes(total));
        if (speed > 1) {
            detail.append("  -  ").append(Formats.speed(speed));
        }
        String eta = Formats.eta(total - done, speed);
        if (!eta.isEmpty()) {
            detail.append("  -  ").append(eta);
        }
        detailLabel.setText(detail.toString());

        if (files > 0) {
            statusLabel.setText(finished + " of " + files + " files");
        }
    }

    // ------------------------------------------------------------------- misc

    private void openDestination() {
        Path destination = destination();
        if (destination == null || !Files.isDirectory(destination)) {
            warn("No folder", "Choose an existing destination folder first.");
            return;
        }
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(destination.toFile());
            } else {
                statusLabel.setText("Opening folders is not supported on this system");
            }
        } catch (Exception e) {
            statusLabel.setText("Cannot open the folder: " + e.getMessage());
        }
    }

    private void showAbout() {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.initOwner(stage);
        alert.setTitle("About DexterCopy");
        alert.setHeaderText("DexterCopy 1.1");
        alert.setContentText("High-speed copy and move for Windows.\n\n"
                + "Engines: Java NIO (transferTo) and Robocopy /MT.\n"
                + "Settings: " + Settings.defaultFile());
        alert.getDialogPane().setPrefWidth(520);
        alert.showAndWait();
    }

    private void appendLog(String line) {
        if (logArea.getLength() > LOG_LIMIT) {
            logArea.deleteText(0, 20_000);
        }
        logArea.appendText(line + System.lineSeparator());
        logArea.setScrollTop(Double.MAX_VALUE);
    }

    private void warn(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.initOwner(stage);
        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.setContentText(message);
        alert.getDialogPane().setPrefWidth(560);
        alert.showAndWait();
    }

    /** Bridges worker-thread callbacks to the atomic counters the ticker reads. */
    private final class UiProgressListener implements ProgressListener {

        @Override
        public void onBytesTransferred(long bytes) {
            transferredBytes.addAndGet(bytes);
        }

        @Override
        public void onFileCompleted(CopyItem item) {
            filesDone.incrementAndGet();
        }

        @Override
        public void onFilesCompleted(int count) {
            filesDone.addAndGet(count);
        }

        @Override
        public void onFileSkipped(CopyItem item, String reason) {
            filesDone.incrementAndGet();
            Platform.runLater(() -> appendLog("skipped " + item.getSource() + " (" + reason + ")"));
        }

        @Override
        public void onFileFailed(CopyItem item, String message) {
            filesDone.incrementAndGet();
            Platform.runLater(() -> appendLog("FAILED " + item.getSource() + " - " + message));
        }
    }
}
