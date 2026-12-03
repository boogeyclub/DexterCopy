package cm.odigital.dextercopy.ui;

import cm.odigital.dextercopy.engine.CancellationToken;
import cm.odigital.dextercopy.engine.ConflictPolicy;
import cm.odigital.dextercopy.engine.CopyEngine;
import cm.odigital.dextercopy.engine.CopyItem;
import cm.odigital.dextercopy.engine.CopyMode;
import cm.odigital.dextercopy.engine.CopyOptions;
import cm.odigital.dextercopy.engine.CopyPlan;
import cm.odigital.dextercopy.engine.CopyResult;
import cm.odigital.dextercopy.engine.ExclusionRules;
import cm.odigital.dextercopy.engine.FileFailure;
import cm.odigital.dextercopy.engine.Formats;
import cm.odigital.dextercopy.engine.NioCopyEngine;
import cm.odigital.dextercopy.engine.PathUtils;
import cm.odigital.dextercopy.engine.PlanException;
import cm.odigital.dextercopy.engine.Planner;
import cm.odigital.dextercopy.engine.ProgressListener;
import cm.odigital.dextercopy.settings.UserSettings;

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
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.RadioButton;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;

/**
 * The whole window: sources, destination, options, progress and log.
 *
 * <p>Everything here runs on the JavaFX application thread. The copy job runs on
 * its own thread and is reported back through {@link ProgressListener}; the
 * progress display is driven by an {@link AnimationTimer} that samples atomic
 * counters, so a fast copy cannot flood the UI event queue.</p>
 */
public final class MainView extends BorderPane {

    private static final int LOG_LIMIT = 120_000;
    private static final long SAMPLE_NANOS = 200_000_000L;

    private final Stage stage;

    private final ObservableList<SourceEntry> sources = FXCollections.observableArrayList();
    private final TableView<SourceEntry> sourceTable = new TableView<>();
    private final Label sourcesCount = new Label();
    private final TextField destinationField = new TextField();
    private final RadioButton copyModeButton = new RadioButton(CopyMode.COPY.getLabel());
    private final RadioButton moveModeButton = new RadioButton(CopyMode.MOVE.getLabel());
    private final ComboBox<ConflictPolicy> conflictBox =
            new ComboBox<>(FXCollections.observableArrayList(ConflictPolicy.values()));
    private final Spinner<Integer> threadsSpinner;
    private final Spinner<Integer> bufferSpinner;
    private final CheckBox verifyBox = new CheckBox("Verify with SHA-256 (slower)");
    private final CheckBox timestampBox = new CheckBox("Keep modification time");

    private final Button addFilesButton = new Button("Add files...");
    private final Button addFolderButton = new Button("Add folder...");
    private final Button removeButton = new Button("Remove");
    private final Button clearButton = new Button("Clear");
    private final Button browseButton = new Button("Browse...");
    private final Button startButton = new Button("Start");
    private final Button cancelButton = new Button("Cancel");
    private final Button openButton = new Button("Open destination");
    private final Button previewButton = new Button("Preview");

    private final ProgressBar progressBar = new ProgressBar(0);
    private final Label statusLabel = new Label("Ready");
    private final Label detailLabel = new Label();
    private final TextArea logArea = new TextArea();
    private final TextArea exclusionsArea = new TextArea();
    private final Label exclusionCount = new Label();
    private final PauseTransition saveDebounce = new PauseTransition(Duration.millis(600));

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
        this.threadsSpinner = new Spinner<>(new SpinnerValueFactory.IntegerSpinnerValueFactory(
                1, CopyOptions.MAX_THREADS, CopyOptions.defaultThreads()));
        this.bufferSpinner = new Spinner<>(new SpinnerValueFactory.IntegerSpinnerValueFactory(
                1, 64, CopyOptions.DEFAULT_BUFFER_SIZE / (1024 * 1024)));

        setPadding(new Insets(18));
        setTop(buildHeader());
        setCenter(buildBody());
        setBottom(buildFooter());

        wireEvents();
        startTicker();
        updateSourceCount();
        loadExclusions();
    }

    // ------------------------------------------------------------------ layout

    private Node buildHeader() {
        Label title = new Label("DexterCopy");
        title.getStyleClass().add("app-title");
        Label subtitle = new Label("High-speed copy and move for Windows - many sources, one destination.");
        subtitle.getStyleClass().add("app-subtitle");
        VBox header = new VBox(2, title, subtitle);
        header.setPadding(new Insets(0, 0, 14, 2));
        return header;
    }

    private Node buildBody() {
        Node optionsCard = buildOptionsCard();
        Node exclusionsCard = buildExclusionsCard();
        HBox.setHgrow(optionsCard, Priority.ALWAYS);
        HBox.setHgrow(exclusionsCard, Priority.ALWAYS);
        HBox optionsRow = new HBox(14, optionsCard, exclusionsCard);
        return new VBox(14, buildSourcesCard(), buildDestinationCard(), optionsRow);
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
        nameColumn.setPrefWidth(260);

        TableColumn<SourceEntry, String> typeColumn = new TableColumn<>("Type");
        typeColumn.setCellValueFactory(cell -> cell.getValue().typeProperty());
        typeColumn.setPrefWidth(80);

        TableColumn<SourceEntry, String> sizeColumn = new TableColumn<>("Size");
        sizeColumn.setCellValueFactory(cell -> cell.getValue().sizeProperty());
        sizeColumn.setPrefWidth(90);

        TableColumn<SourceEntry, String> locationColumn = new TableColumn<>("Location");
        locationColumn.setCellValueFactory(cell -> cell.getValue().locationProperty());
        locationColumn.setPrefWidth(420);

        sourceTable.getColumns().add(nameColumn);
        sourceTable.getColumns().add(typeColumn);
        sourceTable.getColumns().add(sizeColumn);
        sourceTable.getColumns().add(locationColumn);
        sourceTable.setItems(sources);
        sourceTable.getSelectionModel().setSelectionMode(javafx.scene.control.SelectionMode.MULTIPLE);
        sourceTable.setPlaceholder(new Label("Drop files or folders here, or use the buttons below."));
        sourceTable.setPrefHeight(210);
        sourceTable.setMinHeight(140);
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

    private Node buildOptionsCard() {
        Label title = new Label("Options");
        title.getStyleClass().add("card-title");

        ToggleGroup modeGroup = new ToggleGroup();
        copyModeButton.setToggleGroup(modeGroup);
        moveModeButton.setToggleGroup(modeGroup);
        copyModeButton.setSelected(true);
        HBox modeRow = new HBox(12, copyModeButton, moveModeButton);
        modeRow.setAlignment(Pos.CENTER_LEFT);

        conflictBox.setPrefWidth(170);
        conflictBox.setValue(ConflictPolicy.OVERWRITE);
        threadsSpinner.setPrefWidth(90);
        bufferSpinner.setPrefWidth(90);

        GridPane grid = new GridPane();
        grid.setHgap(20);
        grid.setVgap(10);
        grid.add(labelled("Mode", modeRow), 0, 0);
        grid.add(labelled("On conflict", conflictBox), 1, 0);
        grid.add(labelled("Workers", threadsSpinner), 2, 0);
        grid.add(labelled("Buffer (MB)", bufferSpinner), 3, 0);
        grid.add(verifyBox, 0, 1, 2, 1);
        grid.add(timestampBox, 2, 1, 2, 1);
        timestampBox.setSelected(true);

        VBox card = new VBox(10, title, grid);
        card.getStyleClass().add("card");
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    /** Patterns that are silently skipped by every copy and move. */
    private Node buildExclusionsCard() {
        Label title = new Label("Always exclude");
        title.getStyleClass().add("card-title");
        exclusionCount.getStyleClass().add("hint");
        HBox titleRow = new HBox(10, title, exclusionCount);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        exclusionsArea.setPrefRowCount(4);
        exclusionsArea.setPromptText("*.tmp\nThumbs.db\nnode_modules\n**/build/**");
        exclusionsArea.getStyleClass().add("log");
        VBox.setVgrow(exclusionsArea, Priority.ALWAYS);

        Label hint = new Label("One pattern per line. Saved automatically and applied to every job.");
        hint.getStyleClass().add("hint");
        hint.setWrapText(true);

        VBox card = new VBox(8, titleRow, exclusionsArea, hint);
        card.getStyleClass().add("card");
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    private Node labelled(String text, Node control) {
        Label label = new Label(text);
        label.getStyleClass().add("hint");
        VBox box = new VBox(4, label, control);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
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
        logArea.setPrefRowCount(6);
        logArea.getStyleClass().add("log");
        logArea.setPromptText("Progress and failures are logged here.");

        VBox footer = new VBox(10, statusRow, actions, logArea);
        footer.setPadding(new Insets(14, 0, 0, 0));
        return footer;
    }

    // ------------------------------------------------------------------ events

    private void wireEvents() {
        addFilesButton.setOnAction(event -> chooseFiles());
        addFolderButton.setOnAction(event -> chooseFolder());
        removeButton.setOnAction(event -> removeSelected());
        clearButton.setOnAction(event -> sources.clear());
        browseButton.setOnAction(event -> chooseDestination());
        startButton.setOnAction(event -> startJob());
        previewButton.setOnAction(event -> previewJob());
        cancelButton.setOnAction(event -> cancelJob());
        openButton.setOnAction(event -> openDestination());

        sources.addListener((ListChangeListener<SourceEntry>) change -> updateSourceCount());

        exclusionsArea.textProperty().addListener((observable, oldText, newText) -> {
            updateExclusionCount();
            saveDebounce.playFromStart();
        });
        saveDebounce.setOnFinished(event -> UserSettings.saveExclusionText(exclusionsArea.getText()));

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
                // Some locations (for example a disconnected share) cannot be used as a starting point.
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

    // -------------------------------------------------------------------- job

    private void startJob() {
        if (running) {
            return;
        }
        if (sources.isEmpty()) {
            warn("Nothing to do", "Add at least one file or folder.");
            return;
        }
        Path destination = destination();
        if (destination == null) {
            warn("No destination", "Choose the folder that should receive the copies.");
            return;
        }

        final List<Path> paths = new ArrayList<>();
        for (SourceEntry entry : sources) {
            paths.add(entry.getPath());
        }
        final Path target = destination;
        final CopyOptions options = buildOptions();
        final CancellationToken jobToken = new CancellationToken();
        this.token = jobToken;

        resetProgress();
        setRunning(true);
        appendLog("");
        appendLog("== " + options.getMode().getLabel() + " " + paths.size()
                + " source(s) -> " + target + " [engine: " + engineName() + "]");
        statusLabel.setText("Scanning sources...");

        jobThread = new Thread(() -> runJob(paths, target, options, jobToken), "dextercopy-job");
        jobThread.setDaemon(true);
        jobThread.start();
    }

    private void runJob(List<Path> paths, Path destination, CopyOptions options, CancellationToken jobToken) {
        try {
            CopyPlan plan;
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
            final CopyPlan planned = plan;
            Platform.runLater(() -> startTransfer(planned, options, jobToken));
        } catch (Throwable failure) {
            Platform.runLater(() -> {
                appendLog("Unexpected error: " + failure);
                warn("Unexpected error", String.valueOf(failure.getMessage()));
                setRunning(false);
                statusLabel.setText("Failed");
            });
        }
    }

    /**
     * Shows the plan - what would be copied, skipped or excluded - before a
     * single byte moves. The dialog can start the very plan it displays, so the
     * preview and the job cannot disagree and the tree is scanned only once.
     */
    private void previewJob() {
        if (running || scanning) {
            return;
        }
        if (sources.isEmpty()) {
            warn("Nothing to preview", "Add at least one file or folder.");
            return;
        }
        Path destination = destination();
        if (destination == null) {
            warn("No destination", "Choose the folder that should receive the copies.");
            return;
        }

        final List<Path> paths = new ArrayList<>();
        for (SourceEntry entry : sources) {
            paths.add(entry.getPath());
        }
        final Path target = destination;
        final CopyOptions options = buildOptions();

        setScanning(true);
        statusLabel.setText("Scanning for preview...");

        Thread previewer = new Thread(() -> {
            try {
                final CopyPlan plan = new Planner().plan(paths, target, options);
                Platform.runLater(() -> {
                    setScanning(false);
                    statusLabel.setText("Preview");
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

    /** Starts a job from an already built plan - the one the preview displayed. */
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
                + " source(s) -> " + plan.getDestination() + " [engine: " + engineName() + "]");
        startTransfer(plan, options, jobToken);
    }

    /**
     * Executes a plan on a background thread. Must be called on the JavaFX
     * thread: it publishes the plan totals for the progress ticker first.
     */
    private void startTransfer(final CopyPlan plan, final CopyOptions options, final CancellationToken jobToken) {
        totalBytes = plan.getTotalBytes();
        totalFiles = plan.getFilesToTransfer();
        transferredBytes.set(0);
        filesDone.set(0);
        lastSampleNanos = 0;
        lastSampleBytes = 0;
        speed = 0;

        appendLog("Planned " + plan.describe()
                + (plan.getExcludedCount() > 0 ? ", " + plan.getExcludedCount() + " excluded" : "")
                + (plan.getSkippedCount() > 0 ? ", " + plan.getSkippedCount() + " skipped" : ""));
        for (String warning : plan.getWarnings()) {
            appendLog("note: " + warning);
        }
        statusLabel.setText(options.getMode() == CopyMode.MOVE ? "Moving..." : "Copying...");

        Thread worker = new Thread(() -> {
            try {
                CopyEngine engine = new NioCopyEngine();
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
        }
    }

    private CopyOptions buildOptions() {
        Integer threads = threadsSpinner.getValue();
        Integer buffer = bufferSpinner.getValue();
        ConflictPolicy policy = conflictBox.getValue();
        return new CopyOptions()
                .setMode(moveModeButton.isSelected() ? CopyMode.MOVE : CopyMode.COPY)
                .setConflictPolicy(policy == null ? ConflictPolicy.OVERWRITE : policy)
                .setThreads(threads == null ? CopyOptions.defaultThreads() : threads)
                .setBufferSize((buffer == null ? 8 : buffer) * 1024 * 1024)
                .setVerify(verifyBox.isSelected())
                .setPreserveTimestamps(timestampBox.isSelected())
                .setExclusions(ExclusionRules.fromText(exclusionsArea.getText()));
    }

    private String engineName() {
        return new NioCopyEngine().getName();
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

    /** Single place deciding what is clickable: editing is blocked while scanning or transferring. */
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
        threadsSpinner.setDisable(locked);
        bufferSpinner.setDisable(locked);
        verifyBox.setDisable(locked);
        timestampBox.setDisable(locked);
        copyModeButton.setDisable(locked);
        moveModeButton.setDisable(locked);
        exclusionsArea.setDisable(locked);
        startButton.setDisable(locked);
        previewButton.setDisable(locked);
        cancelButton.setDisable(!running);
    }

    // ----------------------------------------------------------------- ticks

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

    // ------------------------------------------------------------------ misc

    private void loadExclusions() {
        exclusionsArea.setText(UserSettings.loadExclusionText());
        updateExclusionCount();
    }

    private void updateExclusionCount() {
        ExclusionRules rules = ExclusionRules.fromText(exclusionsArea.getText());
        exclusionCount.setText(rules.isEmpty() ? "no patterns" : rules.size() + " pattern(s)");
    }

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
