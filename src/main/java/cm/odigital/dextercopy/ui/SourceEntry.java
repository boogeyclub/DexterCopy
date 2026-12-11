package cm.odigital.dextercopy.ui;

import cm.odigital.dextercopy.engine.Formats;
import cm.odigital.dextercopy.engine.PathUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * One row of the sources table: a file or a folder selected by the user.
 *
 * <p>Folders are not walked here. Their contents are measured once, during
 * planning, so adding a huge tree to the list stays instantaneous.</p>
 */
public final class SourceEntry {

    /** What the row represents. */
    public enum Kind {
        FILE("File"),
        FOLDER("Folder");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    private final Path path;
    private final Kind kind;
    private final long size;

    private final StringProperty name = new SimpleStringProperty();
    private final StringProperty type = new SimpleStringProperty();
    private final StringProperty sizeText = new SimpleStringProperty();
    private final StringProperty location = new SimpleStringProperty();

    public SourceEntry(Path path) {
        this.path = path;
        boolean folder = Files.isDirectory(PathUtils.io(path));
        this.kind = folder ? Kind.FOLDER : Kind.FILE;
        long bytes = 0L;
        if (!folder) {
            try {
                bytes = Files.size(PathUtils.io(path));
            } catch (IOException ignored) {
                bytes = 0L;
            }
        }
        this.size = bytes;

        name.set(PathUtils.fileName(path));
        type.set(kind.getLabel());
        sizeText.set(folder ? "-" : Formats.bytes(bytes));
        Path parent = path.getParent();
        location.set(parent == null ? path.toString() : parent.toString());
    }

    public Path getPath() {
        return path;
    }

    public Kind getKind() {
        return kind;
    }

    /** Size in bytes for files, 0 for folders (measured later during planning). */
    public long getSize() {
        return size;
    }

    public StringProperty nameProperty() {
        return name;
    }

    public StringProperty typeProperty() {
        return type;
    }

    public StringProperty sizeProperty() {
        return sizeText;
    }

    public StringProperty locationProperty() {
        return location;
    }
}
