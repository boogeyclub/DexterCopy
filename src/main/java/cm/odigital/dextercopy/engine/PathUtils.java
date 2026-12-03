package cm.odigital.dextercopy.engine;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

/**
 * File-system helpers that exist mainly for Windows.
 *
 * <p>The interesting one is {@link #io(Path)}: Win32 refuses paths longer than
 * {@code MAX_PATH} (260 characters) unless they are passed with the extended
 * {@code \\?\} prefix. Java's NIO does not add that prefix for every call, so a
 * deep {@code node_modules} tree can fail with "The system cannot find the path
 * specified" even though the path exists. Routing all I/O through
 * {@link #io(Path)} fixes that.</p>
 */
public final class PathUtils {

    private static final boolean WINDOWS = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT).startsWith("windows");

    /** Leave room for the 8.3 aliases some tools add before hitting MAX_PATH. */
    private static final int LONG_PATH_THRESHOLD = 240;

    private PathUtils() {
    }

    public static boolean isWindows() {
        return WINDOWS;
    }

    /**
     * Returns a path that is safe to hand to the operating system.
     *
     * <p>On Windows and for long paths, this returns the absolute path with the
     * {@code \\?\} (or {@code \\?\UNC\}) prefix. Everywhere else it is the
     * absolute, normalised path, unchanged in meaning.</p>
     */
    public static Path io(Path path) {
        if (path == null) {
            return null;
        }
        Path absolute = path.toAbsolutePath().normalize();
        if (!WINDOWS) {
            return absolute;
        }
        String text = absolute.toString();
        if (text.startsWith("\\\\?\\")) {
            return absolute;
        }
        if (text.length() < LONG_PATH_THRESHOLD) {
            return absolute;
        }
        if (text.startsWith("\\\\")) {
            // UNC share: \\server\share -> \\?\UNC\server\share
            return Paths.get("\\\\?\\UNC\\" + text.substring(2));
        }
        return Paths.get("\\\\?\\" + text);
    }

    /**
     * Case-insensitive comparison key on Windows, exact string elsewhere.
     * Used to detect duplicate sources and already-existing targets.
     */
    public static String key(Path path) {
        Path absolute = path.toAbsolutePath().normalize();
        String text = absolute.toString();
        return WINDOWS ? text.toLowerCase(Locale.ROOT) : text;
    }

    /** True when {@code child} is {@code parent} itself or lives underneath it. */
    public static boolean isSameOrInside(Path parent, Path child) {
        if (parent == null || child == null) {
            return false;
        }
        Path p = parent.toAbsolutePath().normalize();
        Path c = child.toAbsolutePath().normalize();
        return c.startsWith(p);
    }

    /** {@code null}-safe file name, used when a path points at a drive root. */
    public static String fileName(Path path) {
        Path name = path.getFileName();
        return name == null ? path.toString() : name.toString();
    }
}
