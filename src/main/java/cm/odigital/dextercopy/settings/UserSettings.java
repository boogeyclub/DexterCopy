package cm.odigital.dextercopy.settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;

/**
 * Per-user settings that must survive a restart. Today that is only the
 * exclusion pattern list, stored as a plain text file so it can be edited by
 * hand: {@code %APPDATA%\DexterCopy\exclusions.txt} on Windows,
 * {@code ~/.dextercopy/exclusions.txt} everywhere else.
 */
public final class UserSettings {

    private static final String WINDOWS_FOLDER = "DexterCopy";
    private static final String UNIX_FOLDER = ".dextercopy";
    private static final String FILE_NAME = "exclusions.txt";

    private static final String HEADER = String.join(System.lineSeparator(),
            "# DexterCopy exclusions - one pattern per line, # starts a comment.",
            "# A pattern without a slash matches a name at any depth (*.tmp, Thumbs.db, node_modules).",
            "# A pattern with a slash matches the path relative to the folder being copied (**/build/**).",
            "");

    private UserSettings() {
    }

    /** Location of the settings file; the folder is not created until something is saved. */
    public static Path exclusionsFile() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) {
            String appData = System.getenv("APPDATA");
            if (appData != null && !appData.trim().isEmpty()) {
                return Paths.get(appData, WINDOWS_FOLDER, FILE_NAME);
            }
        }
        String home = System.getProperty("user.home", ".");
        return Paths.get(home, UNIX_FOLDER, FILE_NAME);
    }

    /** Reads the pattern text, or an empty string when nothing has been saved yet. */
    public static String loadExclusionText() {
        Path file = exclusionsFile();
        if (!Files.isRegularFile(file)) {
            return "";
        }
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            StringBuilder text = new StringBuilder();
            for (String line : lines) {
                if (line.trim().isEmpty() || line.trim().startsWith("#")) {
                    continue;
                }
                if (text.length() > 0) {
                    text.append(System.lineSeparator());
                }
                text.append(line.trim());
            }
            return text.toString();
        } catch (IOException unreadable) {
            return "";
        }
    }

    /** Writes the pattern text; failures are ignored so a read-only profile cannot break the UI. */
    public static void saveExclusionText(String text) {
        Path file = exclusionsFile();
        try {
            Path folder = file.getParent();
            if (folder != null) {
                Files.createDirectories(folder);
            }
            String body = text == null ? "" : text.trim();
            String content = HEADER + body + (body.isEmpty() ? "" : System.lineSeparator());
            Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // Settings are a convenience; never surface an error for them.
        }
    }

    /** Folder shown to the user next to the exclusions box. */
    public static String describeLocation() {
        return exclusionsFile().toString();
    }
}
