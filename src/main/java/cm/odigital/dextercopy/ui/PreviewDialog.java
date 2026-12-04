package cm.odigital.dextercopy.ui;

import cm.odigital.dextercopy.engine.CopyItem;
import cm.odigital.dextercopy.engine.CopyMode;
import cm.odigital.dextercopy.engine.CopyOptions;
import cm.odigital.dextercopy.engine.CopyPlan;
import cm.odigital.dextercopy.engine.Formats;

import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

/**
 * Pre-flight view of a job: every file that would be copied or moved, every
 * entry the conflict policy would skip, and every entry the exclusion rules
 * removed - before anything touches the disk.
 *
 * <p>The dialog receives the already built {@link CopyPlan}, so pressing
 * "Start" runs exactly what was displayed instead of scanning again and
 * possibly producing a different result.</p>
 */
public final class PreviewDialog {

    /** A TableView with 200 000 rows is a bad idea; the summary still counts everything. */
    private static final int MAX_ROWS = 3000;

    private final Stage dialog = new Stage();
    private final CopyPlan plan;
    private final CopyOptions options;
    private final Runnable onStart;

    public PreviewDialog(Stage owner, CopyPlan plan, CopyOptions options, Runnable onStart) {
        this.plan = plan;
        this.options = options;
        this.onStart = onStart;

        dialog.initOwner(owner);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle("Preview - DexterCopy");
        dialog.setMinWidth(760);
        dialog.setMinHeight(500);

        BorderPane root = new BorderPane();
        root.setPadding(new Insets(16));
        root.setTop(header());
        root.setCenter(table());
        root.setBottom(footer());

        Scene scene = new Scene(root, 920, 660);
        URL stylesheet = PreviewDialog.class.getResource("/cm/odigital/dextercopy/css/app.css");
        if (stylesheet != null) {
            scene.getStylesheets().add(stylesheet.toExternalForm());
        }
        dialog.setScene(scene);
    }

    /** Opens the dialog and blocks until it is closed. Call on the JavaFX thread. */
    public void show() {
        dialog.showAndWait();
    }

    // ------------------------------------------------------------------ layout

    private VBox header() {
        Label title = new Label("Preview");
        title.getStyleClass().add("card-title");
        Label summary = new Label(summaryText());
        summary.setWrapText(true);
        summary.getStyleClass().add("hint");
        VBox box = new VBox(6, title, summary);
        box.setPadding(new Insets(0, 0, 10, 0));
        return box;
    }

    private TableView<Row> table() {
        TableView<Row> table = new TableView<>(FXCollections.observableArrayList(buildRows()));

        TableColumn<Row, String> actionColumn = new TableColumn<>("Action");
        actionColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().action));
        actionColumn.setPrefWidth(160);

        TableColumn<Row, String> sourceColumn = new TableColumn<>("Source");
        sourceColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().source));
        sourceColumn.setPrefWidth(340);

        TableColumn<Row, String> targetColumn = new TableColumn<>("Destination");
        targetColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().target));
        targetColumn.setPrefWidth(340);

        TableColumn<Row, String> sizeColumn = new TableColumn<>("Size");
        sizeColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().size));
        sizeColumn.setPrefWidth(90);

        table.getColumns().add(actionColumn);
        table.getColumns().add(sourceColumn);
        table.getColumns().add(targetColumn);
        table.getColumns().add(sizeColumn);
        table.setPlaceholder(new Label("Nothing would be transferred."));
        return table;
    }

    private VBox footer() {
        VBox box = new VBox(10);
        box.setPadding(new Insets(10, 0, 0, 0));

        List<String> warnings = plan.getWarnings();
        if (!warnings.isEmpty()) {
            TextArea notes = new TextArea();
            notes.setEditable(false);
            notes.setWrapText(false);
            notes.setPrefRowCount(3);
            notes.getStyleClass().add("log");
            StringBuilder text = new StringBuilder();
            int shown = 0;
            for (String warning : warnings) {
                if (shown >= 100) {
                    text.append("... ").append(warnings.size() - 100).append(" more notes");
                    break;
                }
                text.append(warning).append(System.lineSeparator());
                shown++;
            }
            notes.setText(text.toString());
            box.getChildren().add(notes);
        }

        Button closeButton = new Button("Close");
        closeButton.setOnAction(event -> dialog.close());

        Button startButton = new Button(options.getMode() == CopyMode.MOVE ? "Start moving" : "Start copying");
        startButton.getStyleClass().add("primary");
        startButton.setOnAction(event -> {
            dialog.close();
            if (onStart != null) {
                onStart.run();
            }
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox buttons = new HBox(8, spacer, closeButton, startButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        box.getChildren().add(buttons);
        return box;
    }

    private String summaryText() {
        StringBuilder text = new StringBuilder();
        text.append(Formats.files(plan.getFilesToTransfer()))
                .append(" (").append(Formats.bytes(plan.getTotalBytes())).append(") will be ")
                .append(options.getMode() == CopyMode.MOVE ? "moved" : "copied")
                .append(" into ").append(plan.getDestination());
        if (plan.getSkippedCount() > 0) {
            text.append("  -  ").append(plan.getSkippedCount()).append(" skipped");
        }
        if (plan.getExcludedCount() > 0) {
            text.append("  -  ").append(plan.getExcludedCount()).append(" excluded by your rules");
        }
        if (!plan.getDirectories().isEmpty()) {
            text.append("  -  ").append(plan.getDirectories().size()).append(" folder(s)");
        }
        int totalRows = plan.getItems().size() + plan.getExcludedCount();
        if (totalRows > MAX_ROWS) {
            text.append(System.lineSeparator())
                    .append("Showing the first ").append(MAX_ROWS)
                    .append(" of ").append(totalRows).append(" entries.");
        }
        return text.toString();
    }

    private List<Row> buildRows() {
        List<Row> rows = new ArrayList<>();
        for (CopyItem item : plan.getItems()) {
            if (rows.size() >= MAX_ROWS) {
                return rows;
            }
            String action = item.isSkipped()
                    ? "Skip (" + item.getSkipReason() + ")"
                    : options.getMode().getLabel();
            rows.add(new Row(action, item.getSource().toString(), item.getTarget().toString(),
                    Formats.bytes(item.getSize())));
        }
        for (Path excluded : plan.getExcluded()) {
            if (rows.size() >= MAX_ROWS) {
                return rows;
            }
            rows.add(new Row("Excluded", excluded.toString(), "-", ""));
        }
        return rows;
    }

    /** One display row; plain fields because the table columns wrap strings anyway. */
    private static final class Row {

        private final String action;
        private final String source;
        private final String target;
        private final String size;

        private Row(String action, String source, String target, String size) {
            this.action = action;
            this.source = source;
            this.target = target;
            this.size = size;
        }
    }
}
