package cm.odigital.dextercopy.engine;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exclusion patterns: matching rules, and their effect on planning and execution.
 */
class ExclusionTest {

    @TempDir
    Path temp;

    private Path write(String relative, String content) throws Exception {
        Path file = temp.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    // --------------------------------------------------------------- patterns

    @Test
    void matchesFileNamesAtAnyDepth() {
        ExclusionRules rules = ExclusionRules.fromText("*.tmp\nThumbs.db");
        Path root = temp.resolve("root");

        assertTrue(rules.isExcluded(root.resolve("a.tmp"), root));
        assertTrue(rules.isExcluded(root.resolve("deep/x/b.tmp"), root));
        assertTrue(rules.isExcluded(root.resolve("deep/Thumbs.db"), root));
        assertFalse(rules.isExcluded(root.resolve("keep.txt"), root));
    }

    @Test
    void matchesFolderNames() {
        ExclusionRules rules = ExclusionRules.fromText("node_modules");
        Path root = temp.resolve("root");

        assertTrue(rules.isExcluded(root.resolve("node_modules"), root));
        assertTrue(rules.isExcluded(root.resolve("web/node_modules"), root));
        assertFalse(rules.isExcluded(root.resolve("node_modules_notes.txt"), root));
    }

    @Test
    void matchesPathPatterns() {
        ExclusionRules rules = ExclusionRules.fromText("**/build/**\nsrc/generated/**");
        Path root = temp.resolve("root");

        assertTrue(rules.isExcluded(root.resolve("build"), root));
        assertTrue(rules.isExcluded(root.resolve("build/x.class"), root));
        assertTrue(rules.isExcluded(root.resolve("mod/build/x.class"), root));
        assertTrue(rules.isExcluded(root.resolve("src/generated/Thing.java"), root));
        assertTrue(rules.isExcluded(root.resolve("src/generated"), root));
        assertFalse(rules.isExcluded(root.resolve("src/other/Thing.java"), root));
    }

    @Test
    void ignoresCommentsAndBlankLines() {
        ExclusionRules rules = ExclusionRules.fromText("# a comment\n\n*.tmp\n   \n");

        assertEquals(1, rules.size());
    }

    @Test
    void emptyTextExcludesNothing() {
        assertTrue(ExclusionRules.fromText(null).isEmpty());
        assertTrue(ExclusionRules.fromText("  \n\n").isEmpty());
        assertFalse(ExclusionRules.none().isExcluded(temp.resolve("a.tmp"), temp));
    }

    // ------------------------------------------------------------------ plan

    @Test
    void plannerSkipsExcludedFilesAndFolders() throws Exception {
        write("data/keep/a.txt", "a");
        write("data/junk.tmp", "j");
        write("data/node_modules/pkg/index.js", "x");

        CopyOptions options = new CopyOptions()
                .setExclusions(ExclusionRules.fromText("*.tmp\nnode_modules"));

        CopyPlan plan = new Planner().plan(
                Collections.singletonList(temp.resolve("data")), temp.resolve("out"), options);

        assertEquals(1, plan.getTotalFiles());
        assertEquals(1L, plan.getTotalBytes());
        assertEquals(2, plan.getExcludedCount());
    }

    @Test
    void engineLeavesExcludedFilesBehind() throws Exception {
        write("data/keep/a.txt", "a");
        write("data/skip.tmp", "s");

        CopyOptions options = new CopyOptions().setExclusions(ExclusionRules.fromText("*.tmp"));
        Path destination = temp.resolve("out");
        CopyPlan plan = new Planner().plan(
                Collections.singletonList(temp.resolve("data")), destination, options);
        CopyResult result = new NioCopyEngine().execute(plan, options, new ProgressListener() {
        }, new CancellationToken());

        assertEquals(1, result.getFilesCopied());
        assertTrue(Files.exists(destination.resolve("data/keep/a.txt")));
        assertFalse(Files.exists(destination.resolve("data/skip.tmp")));
    }

    @Test
    void excludedMoveKeepsTheSourceFile() throws Exception {
        write("move/keep.txt", "keep");
        write("move/drop.tmp", "drop");

        CopyOptions options = new CopyOptions()
                .setMode(CopyMode.MOVE)
                .setExclusions(ExclusionRules.fromText("*.tmp"));
        Path destination = temp.resolve("out");
        CopyPlan plan = new Planner().plan(
                Collections.singletonList(temp.resolve("move")), destination, options);
        new NioCopyEngine().execute(plan, options, new ProgressListener() {
        }, new CancellationToken());

        assertTrue(Files.exists(destination.resolve("move/keep.txt")));
        assertFalse(Files.exists(destination.resolve("move/drop.tmp")));
        // The excluded file must survive, and so must its folder.
        assertTrue(Files.exists(temp.resolve("move/drop.tmp")));
    }

    @Test
    void explicitFileSelectionHonoursExclusions() throws Exception {
        Path source = write("single/report.tmp", "data");

        CopyOptions options = new CopyOptions().setExclusions(ExclusionRules.fromText("*.tmp"));
        CopyPlan plan = new Planner().plan(
                Collections.singletonList(source), temp.resolve("out"), options);

        assertEquals(0, plan.getTotalFiles());
        assertEquals(1, plan.getExcludedCount());
        assertFalse(plan.getWarnings().isEmpty());
    }
}
