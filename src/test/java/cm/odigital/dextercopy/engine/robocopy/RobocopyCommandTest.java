package cm.odigital.dextercopy.engine.robocopy;

import cm.odigital.dextercopy.engine.CopyOptions;
import cm.odigital.dextercopy.engine.ExclusionRules;

import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Robocopy command line is the whole backend, so it is tested on every
 * platform: no process is started, only the argument list is inspected.
 */
class RobocopyCommandTest {

    @Test
    void directoryCopyUsesTheFastSwitches() {
        CopyOptions options = new CopyOptions().setThreads(16);

        List<String> command = RobocopyCommand.forDirectory("robocopy.exe",
                Paths.get("C:\\src"), Paths.get("D:\\dst"), false, options, null);

        assertEquals("robocopy.exe", command.get(0));
        assertEquals("C:\\src", command.get(1));
        assertEquals("D:\\dst", command.get(2));
        assertTrue(command.contains("/E"));
        assertTrue(command.contains("/MT:16"));
        assertTrue(command.contains("/R:1"));
        assertTrue(command.contains("/W:1"));
        assertTrue(command.contains("/NJH"));
        assertTrue(command.contains("/NJS"));
        assertTrue(command.contains("/NDL"));
        assertTrue(command.contains("/BYTES"));
        assertTrue(command.contains("/NP"));
        assertTrue(command.contains("/COPY:DAT"));
        assertFalse(command.contains("/MOVE"));
    }

    @Test
    void moveSwitchesDifferBetweenFoldersAndFiles() {
        CopyOptions options = new CopyOptions();

        List<String> folder = RobocopyCommand.forDirectory("robocopy.exe",
                Paths.get("C:\\src"), Paths.get("D:\\dst"), true, options, null);
        assertTrue(folder.contains("/MOVE"));
        assertFalse(folder.contains("/MOV"));

        List<String> files = RobocopyCommand.forFiles("robocopy.exe",
                Paths.get("C:\\src"), Paths.get("D:\\dst"), Arrays.asList("a.txt"), true, options, null);
        assertTrue(files.contains("/MOV"));
    }

    @Test
    void threadCountIsClampedToRobocopyLimits() {
        // CopyOptions clamps the worker count itself, so the command must carry
        // the clamped value rather than the 500 that was asked for.
        List<String> command = RobocopyCommand.forDirectory("robocopy.exe",
                Paths.get("C:\\a"), Paths.get("C:\\b"), false,
                new CopyOptions().setThreads(500), null);

        assertTrue(command.contains("/MT:" + CopyOptions.MAX_THREADS));
        assertFalse(command.contains("/MT:500"));
    }

    @Test
    void fileListComesLast() {
        List<String> command = RobocopyCommand.forFiles("robocopy.exe",
                Paths.get("C:\\src"), Paths.get("D:\\dst"),
                Arrays.asList("a.txt", "b.txt"), false, new CopyOptions(), null);

        assertEquals("a.txt", command.get(command.size() - 2));
        assertEquals("b.txt", command.get(command.size() - 1));
    }

    @Test
    void disablingTimestampsChangesTheCopyMode() {
        List<String> command = RobocopyCommand.forDirectory("robocopy.exe",
                Paths.get("C:\\a"), Paths.get("C:\\b"), false,
                new CopyOptions().setPreserveTimestamps(false), null);

        assertTrue(command.contains("/COPY:DA"));
        assertFalse(command.contains("/COPY:DAT"));
    }

    @Test
    void exclusionsBecomeXfAndXd() {
        RobocopyExclusions.Mapping mapping = RobocopyExclusions.map(
                ExclusionRules.fromText("*.tmp\nnode_modules"), Paths.get("C:\\src"));
        assertNotNull(mapping);

        List<String> command = RobocopyCommand.forDirectory("robocopy.exe",
                Paths.get("C:\\src"), Paths.get("D:\\dst"), false, new CopyOptions(), mapping);

        assertTrue(command.contains("/XF"));
        assertTrue(command.contains("*.tmp"));
        assertTrue(command.contains("/XD"));
        assertTrue(command.contains("node_modules"));
    }

    @Test
    void depthWildcardBecomesADirectoryName() {
        RobocopyExclusions.Mapping mapping = RobocopyExclusions.map(
                ExclusionRules.fromText("**/build/**"), Paths.get("C:\\work"));

        assertNotNull(mapping);
        assertEquals(Arrays.asList("build"), mapping.getDirectoryPatterns());
    }

    @Test
    void plainRelativePathIsResolvedAgainstTheRoot() {
        RobocopyExclusions.Mapping mapping = RobocopyExclusions.map(
                ExclusionRules.fromText("src/generated"), Paths.get("C:\\work"));

        assertNotNull(mapping);
        assertEquals(1, mapping.getDirectoryPatterns().size());
        assertTrue(mapping.getDirectoryPatterns().get(0).endsWith("generated"));
    }

    @Test
    void wildcardPathPatternsAreNotExpressible() {
        ExclusionRules rules = ExclusionRules.fromText("src/*/gen/**");

        assertFalse(RobocopyExclusions.canMap(rules));
        assertNull(RobocopyExclusions.map(rules, Paths.get("C:\\work")));
    }

    @Test
    void nameOnlyPatternsAreAlwaysExpressible() {
        assertTrue(RobocopyExclusions.canMap(ExclusionRules.fromText("*.tmp\nThumbs.db\nnode_modules")));
        assertTrue(RobocopyExclusions.canMap(ExclusionRules.none()));
    }
}
