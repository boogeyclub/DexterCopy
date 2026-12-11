package cm.odigital.dextercopy.engine;

import java.nio.file.Path;

/**
 * A file that could not be transferred, with the reason the OS gave us.
 */
public final class FileFailure {

    private final CopyItem item;
    private final String message;

    public FileFailure(CopyItem item, String message) {
        this.item = item;
        this.message = message;
    }

    public CopyItem getItem() {
        return item;
    }

    public Path getSource() {
        return item.getSource();
    }

    public Path getTarget() {
        return item.getTarget();
    }

    public String getMessage() {
        return message;
    }

    @Override
    public String toString() {
        return item.getSource() + " : " + message;
    }
}
