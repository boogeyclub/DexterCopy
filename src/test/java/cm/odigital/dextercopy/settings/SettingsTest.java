package cm.odigital.dextercopy.settings;

import cm.odigital.dextercopy.engine.ConflictPolicy;
import cm.odigital.dextercopy.engine.CopyOptions;
import cm.odigital.dextercopy.engine.EnginePreference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Settings persistence: round trip, defaults for a first run, and sane clamping
 * when a hand-edited file contains nonsense.
 */
class SettingsTest {

    @TempDir
    Path temp;

    @Test
    void roundTripsEveryValue() {
        Path file = temp.resolve("settings.properties");
        new Settings()
                .setEngine(EnginePreference.JAVA)
                .setWorkers(12)
                .setBufferMegabytes(32)
                .setVerify(true)
                .setPreserveTimestamps(false)
                .setConflictPolicy(ConflictPolicy.RENAME)
                .setOpenDestinationWhenDone(true)
                .setExclusionText("*.tmp\nnode_modules")
                .setExclusionsLocked(true)
                .save(file);

        Settings loaded = Settings.load(file);

        assertEquals(EnginePreference.JAVA, loaded.getEngine());
        assertEquals(12, loaded.getWorkers());
        assertEquals(32, loaded.getBufferMegabytes());
        assertEquals(32 * 1024 * 1024, loaded.getBufferSize());
        assertTrue(loaded.isVerify());
        assertFalse(loaded.isPreserveTimestamps());
        assertEquals(ConflictPolicy.RENAME, loaded.getConflictPolicy());
        assertTrue(loaded.isOpenDestinationWhenDone());
        assertEquals("*.tmp\nnode_modules", loaded.getExclusionText());
        assertTrue(loaded.isExclusionsLocked());
    }

    @Test
    void missingFileGivesSensibleDefaults() {
        Settings loaded = Settings.load(temp.resolve("absent.properties"));

        assertEquals(EnginePreference.AUTO, loaded.getEngine());
        assertTrue(loaded.isPreserveTimestamps());
        assertFalse(loaded.isVerify());
        assertFalse(loaded.isExclusionsLocked());
        assertEquals("", loaded.getExclusionText());
        assertTrue(loaded.getWorkers() >= CopyOptions.MIN_THREADS);
    }

    @Test
    void nonsenseValuesAreClampedInsteadOfThrowing() throws Exception {
        Path file = temp.resolve("broken.properties");
        Files.write(file, ("engine=WARP\nworkers=9999\nbufferMegabytes=-4\n"
                + "conflictPolicy=WHATEVER\nverify=perhaps\n").getBytes(StandardCharsets.ISO_8859_1));

        Settings loaded = Settings.load(file);

        assertEquals(EnginePreference.AUTO, loaded.getEngine());
        assertEquals(CopyOptions.MAX_THREADS, loaded.getWorkers());
        assertEquals(1, loaded.getBufferMegabytes());
        assertEquals(ConflictPolicy.OVERWRITE, loaded.getConflictPolicy());
        assertFalse(loaded.isVerify());
    }

    @Test
    void copyIsIndependentOfTheOriginal() {
        Settings original = new Settings().setWorkers(6).setExclusionText("*.log");
        Settings copy = original.copy();

        copy.setWorkers(10).setExclusionText("*.tmp");

        assertEquals(6, original.getWorkers());
        assertEquals("*.log", original.getExclusionText());
        assertEquals(10, copy.getWorkers());
    }
}
