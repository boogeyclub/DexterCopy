package cm.odigital.dextercopy.settings;

import cm.odigital.dextercopy.engine.ConflictPolicy;
import cm.odigital.dextercopy.engine.CopyOptions;
import cm.odigital.dextercopy.engine.EnginePreference;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Properties;

/**
 * Everything the user can configure, in one place: transfer engine, worker and
 * buffer defaults, verification, timestamps, what happens when a job finishes,
 * and the exclusion patterns including their global lock.
 *
 * <p>Stored as a properties file so it survives restarts and can be inspected by
 * hand: {@code %APPDATA%\DexterCopy\settings.properties} on Windows,
 * {@code ~/.dextercopy/settings.properties} elsewhere.</p>
 */
public final class Settings {

    private static final String FILE_NAME = "settings.properties";

    private EnginePreference engine = EnginePreference.AUTO;
    private int workers = CopyOptions.defaultThreads();
    private int bufferMegabytes = CopyOptions.DEFAULT_BUFFER_SIZE / (1024 * 1024);
    private boolean verify = false;
    private boolean preserveTimestamps = true;
    private ConflictPolicy conflictPolicy = ConflictPolicy.OVERWRITE;
    private boolean openDestinationWhenDone = false;
    private String exclusionText = "";
    private boolean exclusionsLocked = false;

    public static Path defaultFile() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) {
            String appData = System.getenv("APPDATA");
            if (appData != null && !appData.trim().isEmpty()) {
                return Paths.get(appData, "DexterCopy", FILE_NAME);
            }
        }
        return Paths.get(System.getProperty("user.home", "."), ".dextercopy", FILE_NAME);
    }

    /** Loads from the per-user location, never throws. */
    public static Settings load() {
        return load(defaultFile());
    }

    /** Loads from an explicit file (used by tests). Missing or broken files give defaults. */
    public static Settings load(Path file) {
        Settings settings = new Settings();
        if (file == null || !Files.isRegularFile(file)) {
            settings.migrateOldExclusions();
            return settings;
        }
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            properties.load(in);
        } catch (IOException unreadable) {
            return settings;
        }
        settings.engine = parseEngine(properties.getProperty("engine"));
        settings.workers = parseInt(properties.getProperty("workers"), settings.workers,
                CopyOptions.MIN_THREADS, CopyOptions.MAX_THREADS);
        settings.bufferMegabytes = parseInt(properties.getProperty("bufferMegabytes"), settings.bufferMegabytes, 1, 256);
        settings.verify = Boolean.parseBoolean(properties.getProperty("verify", "false"));
        settings.preserveTimestamps = Boolean.parseBoolean(properties.getProperty("preserveTimestamps", "true"));
        settings.conflictPolicy = parseConflict(properties.getProperty("conflictPolicy"));
        settings.openDestinationWhenDone = Boolean.parseBoolean(properties.getProperty("openDestinationWhenDone", "false"));
        settings.exclusionText = properties.getProperty("exclusions", "").trim();
        settings.exclusionsLocked = Boolean.parseBoolean(properties.getProperty("exclusionsLocked", "false"));
        return settings;
    }

    public void save() {
        save(defaultFile());
    }

    public void save(Path file) {
        try {
            Path folder = file.getParent();
            if (folder != null) {
                Files.createDirectories(folder);
            }
            Properties properties = new Properties();
            properties.setProperty("engine", engine.name());
            properties.setProperty("workers", Integer.toString(workers));
            properties.setProperty("bufferMegabytes", Integer.toString(bufferMegabytes));
            properties.setProperty("verify", Boolean.toString(verify));
            properties.setProperty("preserveTimestamps", Boolean.toString(preserveTimestamps));
            properties.setProperty("conflictPolicy", conflictPolicy.name());
            properties.setProperty("openDestinationWhenDone", Boolean.toString(openDestinationWhenDone));
            properties.setProperty("exclusions", exclusionText);
            properties.setProperty("exclusionsLocked", Boolean.toString(exclusionsLocked));
            try (OutputStream out = Files.newOutputStream(file)) {
                properties.store(out, "DexterCopy settings");
            }
        } catch (IOException ignored) {
            // Settings must never break the application.
        }
    }

    /** Copies the pre-1.1 exclusions.txt into the new model, once. */
    private void migrateOldExclusions() {
        Path legacy = defaultFile().resolveSibling("exclusions.txt");
        if (!Files.isRegularFile(legacy)) {
            return;
        }
        try {
            StringBuilder text = new StringBuilder();
            for (String line : Files.readAllLines(legacy)) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                if (text.length() > 0) {
                    text.append('\n');
                }
                text.append(trimmed);
            }
            exclusionText = text.toString();
        } catch (IOException ignored) {
            // Migration is best effort.
        }
    }

    private static EnginePreference parseEngine(String value) {
        if (value == null) {
            return EnginePreference.AUTO;
        }
        try {
            return EnginePreference.valueOf(value.trim());
        } catch (IllegalArgumentException unknown) {
            return EnginePreference.AUTO;
        }
    }

    private static ConflictPolicy parseConflict(String value) {
        if (value == null) {
            return ConflictPolicy.OVERWRITE;
        }
        try {
            return ConflictPolicy.valueOf(value.trim());
        } catch (IllegalArgumentException unknown) {
            return ConflictPolicy.OVERWRITE;
        }
    }

    private static int parseInt(String value, int fallback, int min, int max) {
        if (value == null) {
            return fallback;
        }
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(value.trim())));
        } catch (NumberFormatException invalid) {
            return fallback;
        }
    }

    // ---------------------------------------------------------------- getters

    public EnginePreference getEngine() {
        return engine;
    }

    public Settings setEngine(EnginePreference engine) {
        this.engine = engine == null ? EnginePreference.AUTO : engine;
        return this;
    }

    public int getWorkers() {
        return workers;
    }

    public Settings setWorkers(int workers) {
        this.workers = Math.max(CopyOptions.MIN_THREADS, Math.min(CopyOptions.MAX_THREADS, workers));
        return this;
    }

    public int getBufferMegabytes() {
        return bufferMegabytes;
    }

    public Settings setBufferMegabytes(int bufferMegabytes) {
        this.bufferMegabytes = Math.max(1, Math.min(256, bufferMegabytes));
        return this;
    }

    public int getBufferSize() {
        return bufferMegabytes * 1024 * 1024;
    }

    public boolean isVerify() {
        return verify;
    }

    public Settings setVerify(boolean verify) {
        this.verify = verify;
        return this;
    }

    public boolean isPreserveTimestamps() {
        return preserveTimestamps;
    }

    public Settings setPreserveTimestamps(boolean preserveTimestamps) {
        this.preserveTimestamps = preserveTimestamps;
        return this;
    }

    public ConflictPolicy getConflictPolicy() {
        return conflictPolicy;
    }

    public Settings setConflictPolicy(ConflictPolicy conflictPolicy) {
        this.conflictPolicy = conflictPolicy == null ? ConflictPolicy.OVERWRITE : conflictPolicy;
        return this;
    }

    public boolean isOpenDestinationWhenDone() {
        return openDestinationWhenDone;
    }

    public Settings setOpenDestinationWhenDone(boolean openDestinationWhenDone) {
        this.openDestinationWhenDone = openDestinationWhenDone;
        return this;
    }

    public String getExclusionText() {
        return exclusionText;
    }

    public Settings setExclusionText(String exclusionText) {
        this.exclusionText = exclusionText == null ? "" : exclusionText;
        return this;
    }

    public boolean isExclusionsLocked() {
        return exclusionsLocked;
    }

    public Settings setExclusionsLocked(boolean exclusionsLocked) {
        this.exclusionsLocked = exclusionsLocked;
        return this;
    }

    /** Copy of this settings object, used by the settings dialog's Cancel button. */
    public Settings copy() {
        return new Settings()
                .setEngine(engine)
                .setWorkers(workers)
                .setBufferMegabytes(bufferMegabytes)
                .setVerify(verify)
                .setPreserveTimestamps(preserveTimestamps)
                .setConflictPolicy(conflictPolicy)
                .setOpenDestinationWhenDone(openDestinationWhenDone)
                .setExclusionText(exclusionText)
                .setExclusionsLocked(exclusionsLocked);
    }
}
