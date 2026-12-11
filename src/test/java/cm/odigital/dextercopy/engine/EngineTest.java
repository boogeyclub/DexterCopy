package cm.odigital.dextercopy.engine;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Behavioural tests for planning and transferring. They exercise the real file
 * system in a JUnit temporary directory, so they run on Windows, macOS and Linux
 * without any JavaFX runtime.
 */
class EngineTest {

    @TempDir
    Path temp;

    // ------------------------------------------------------------------ setup

    private Path write(String relative, String content) throws IOException {
        Path file = temp.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private CopyResult run(List<Path> sources, Path destination, CopyOptions options) throws Exception {
        CopyPlan plan = new Planner().plan(sources, destination, options);
        return new NioCopyEngine().execute(plan, options, new ProgressListener() {
        }, new CancellationToken());
    }

    private CopyResult runOne(Path source, Path destination, CopyOptions options) throws Exception {
        return run(Collections.singletonList(source), destination, options);
    }

    // ------------------------------------------------------------------ copy

    @Test
    void copiesSingleFile() throws Exception {
        Path source = write("src/a.txt", "hello");
        Path destination = temp.resolve("out");

        CopyResult result = runOne(source, destination, new CopyOptions());

        assertEquals(1, result.getFilesCopied());
        assertEquals(0, result.getFilesFailed());
        assertTrue(result.isSuccess());
        assertEquals("hello", read(destination.resolve("a.txt")));
        assertEquals(5L, result.getBytesCopied());
    }

    @Test
    void copiesFolderTreeAndEmptyFolders() throws Exception {
        write("tree/a.txt", "a");
        write("tree/sub/b.txt", "b");
        Files.createDirectories(temp.resolve("tree/empty"));
        Path destination = temp.resolve("out");

        CopyResult result = runOne(temp.resolve("tree"), destination, new CopyOptions());

        assertEquals(2, result.getFilesCopied());
        assertEquals("a", read(destination.resolve("tree/a.txt")));
        assertEquals("b", read(destination.resolve("tree/sub/b.txt")));
        assertTrue(Files.isDirectory(destination.resolve("tree/empty")));
    }

    @Test
    void copiesEmptyFile() throws Exception {
        Path source = write("e/empty.bin", "");
        Path destination = temp.resolve("out");

        CopyResult result = runOne(source, destination, new CopyOptions());

        assertEquals(1, result.getFilesCopied());
        assertTrue(Files.exists(destination.resolve("empty.bin")));
        assertEquals(0L, Files.size(destination.resolve("empty.bin")));
    }

    @Test
    void copiesBinaryContentByteForByte() throws Exception {
        byte[] data = new byte[5 * 1024 * 1024 + 123];
        new Random(42L).nextBytes(data);
        Path source = temp.resolve("big.bin");
        Files.write(source, data);
        Path destination = temp.resolve("out");

        CopyResult result = runOne(source, destination, new CopyOptions().setBufferSize(1024 * 1024));

        assertEquals(1, result.getFilesCopied());
        assertArrayEquals(data, Files.readAllBytes(destination.resolve("big.bin")));
    }

    @Test
    void copiesSeveralSourcesIntoOneDestination() throws Exception {
        Path first = write("one/a.txt", "a");
        Path second = write("two/b.txt", "b");
        Path destination = temp.resolve("out");

        CopyResult result = run(Arrays.asList(first, second), destination, new CopyOptions());

        assertEquals(2, result.getFilesCopied());
        assertEquals("a", read(destination.resolve("a.txt")));
        assertEquals("b", read(destination.resolve("b.txt")));
    }

    // ------------------------------------------------------------------ move

    @Test
    void moveRemovesTheSource() throws Exception {
        Path source = write("m/a.txt", "payload");
        Path destination = temp.resolve("out");

        CopyResult result = runOne(source, destination, new CopyOptions().setMode(CopyMode.MOVE));

        assertEquals(1, result.getFilesCopied());
        assertFalse(Files.exists(source));
        assertEquals("payload", read(destination.resolve("a.txt")));
    }

    @Test
    void moveRemovesTheEmptiedSourceFolder() throws Exception {
        write("folder/a.txt", "x");
        Path folder = temp.resolve("folder");
        Path destination = temp.resolve("out");

        runOne(folder, destination, new CopyOptions().setMode(CopyMode.MOVE));

        assertFalse(Files.exists(folder));
        assertEquals("x", read(destination.resolve("folder/a.txt")));
    }

    // ------------------------------------------------------------- conflicts

    @Test
    void overwriteReplacesTheExistingFile() throws Exception {
        Path source = write("s/a.txt", "new");
        Path destination = temp.resolve("out");
        Files.createDirectories(destination);
        Files.write(destination.resolve("a.txt"), "old".getBytes(StandardCharsets.UTF_8));

        CopyResult result = runOne(source, destination, new CopyOptions());

        assertEquals("new", read(destination.resolve("a.txt")));
        assertEquals(1, result.getFilesCopied());
    }

    @Test
    void skipKeepsTheExistingFile() throws Exception {
        Path source = write("s/a.txt", "new");
        Path destination = temp.resolve("out");
        Files.createDirectories(destination);
        Files.write(destination.resolve("a.txt"), "old".getBytes(StandardCharsets.UTF_8));

        CopyResult result = runOne(source, destination,
                new CopyOptions().setConflictPolicy(ConflictPolicy.SKIP));

        assertEquals(1, result.getFilesSkipped());
        assertEquals(0, result.getFilesCopied());
        assertEquals("old", read(destination.resolve("a.txt")));
    }

    @Test
    void keepBothRenamesTheNewFile() throws Exception {
        Path source = write("s/a.txt", "new");
        Path destination = temp.resolve("out");
        Files.createDirectories(destination);
        Files.write(destination.resolve("a.txt"), "old".getBytes(StandardCharsets.UTF_8));

        CopyResult result = runOne(source, destination,
                new CopyOptions().setConflictPolicy(ConflictPolicy.RENAME));

        assertEquals(1, result.getFilesCopied());
        assertEquals("old", read(destination.resolve("a.txt")));
        assertEquals("new", read(destination.resolve("a (2).txt")));
    }

    // ------------------------------------------------------------- attributes

    @Test
    void keepsTheModificationTime() throws Exception {
        Path source = write("t/a.txt", "x");
        long stamp = 1_600_000_000_000L;
        Files.setLastModifiedTime(source, FileTime.fromMillis(stamp));
        Path destination = temp.resolve("out");

        runOne(source, destination, new CopyOptions().setPreserveTimestamps(true));

        assertEquals(stamp, Files.getLastModifiedTime(destination.resolve("a.txt")).toMillis());
    }

    @Test
    void verificationAcceptsAnIdenticalCopy() throws Exception {
        Path source = write("v/a.txt", "verify me");
        Path destination = temp.resolve("out");

        CopyResult result = runOne(source, destination, new CopyOptions().setVerify(true));

        assertEquals(1, result.getFilesVerified());
        assertEquals(0, result.getFilesFailed());
        assertTrue(result.isSuccess());
    }

    // --------------------------------------------------------------- planning

    @Test
    void refusesADestinationInsideTheSource() throws Exception {
        Path folder = temp.resolve("data");
        Files.createDirectories(folder);

        assertThrows(PlanException.class, () -> new Planner().plan(
                Collections.singletonList(folder), folder.resolve("inside"), new CopyOptions()));
    }

    @Test
    void refusesAnEmptySelection() {
        assertThrows(PlanException.class, () -> new Planner().plan(
                Collections.<Path>emptyList(), temp.resolve("out"), new CopyOptions()));
    }

    @Test
    void dropsSourcesNestedInsideAnotherSource() throws Exception {
        write("root/inner/f.txt", "x");

        CopyPlan plan = new Planner().plan(
                Arrays.asList(temp.resolve("root"), temp.resolve("root/inner")),
                temp.resolve("out"),
                new CopyOptions());

        assertEquals(1, plan.getTotalFiles());
        assertFalse(plan.getWarnings().isEmpty());
    }

    @Test
    void ignoresDuplicateSelections() throws Exception {
        Path source = write("dup/a.txt", "x");

        CopyPlan plan = new Planner().plan(Arrays.asList(source, source), temp.resolve("out"), new CopyOptions());

        assertEquals(1, plan.getTotalFiles());
        assertEquals(1L, plan.getTotalBytes());
    }

    @Test
    void planReportsTheByteTotal() throws Exception {
        write("sizes/a.txt", "12345");
        write("sizes/b.txt", "123");

        CopyPlan plan = new Planner().plan(
                Collections.singletonList(temp.resolve("sizes")), temp.resolve("out"), new CopyOptions());

        assertEquals(2, plan.getTotalFiles());
        assertEquals(8L, plan.getTotalBytes());
    }

    // ----------------------------------------------------------------- format

    @Test
    void formatsSizesAndDurations() {
        assertEquals("512 B", Formats.bytes(512));
        assertEquals("1.5 KB", Formats.bytes(1536));
        assertEquals("2.0 MB", Formats.bytes(2L * 1024 * 1024));
        assertEquals("1.0s", Formats.duration(1000));
        assertEquals("2m 05s", Formats.duration(125_000));
    }
}
