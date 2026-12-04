package cm.odigital.dextercopy.engine.robocopy;

import cm.odigital.dextercopy.engine.CopyOptions;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Builds Robocopy command lines. Pure string work, so the exact switches are
 * unit tested on any operating system, not only on Windows.
 *
 * <p>Switches chosen and why:</p>
 * <ul>
 *   <li>{@code /MT:n} - n parallel native threads, the entire reason to use
 *       Robocopy for trees of small files.</li>
 *   <li>{@code /E} - recurse including empty folders.</li>
 *   <li>{@code /R:1 /W:1} - one retry after one second instead of the default
 *       one million retries at 30 s, which is what makes Robocopy look hung.</li>
 *   <li>{@code /NJH /NJS /NDL} - drop the header, summary and directory list so
 *       every remaining line is a file record the progress parser can read.</li>
 *   <li>{@code /BYTES} - sizes in bytes, no K/M/G suffixes to parse.</li>
 *   <li>{@code /NP} - no per-file percentage spam.</li>
 *   <li>{@code /COPY:DAT} or {@code /COPY:DA} - timestamps kept only when asked.</li>
 *   <li>{@code /MOVE} (folders) and {@code /MOV} (files) - Robocopy deletes the
 *       source itself, including emptied folders, which is exactly the MOVE
 *       semantics of the Java engine.</li>
 * </ul>
 */
public final class RobocopyCommand {

    private RobocopyCommand() {
    }

    /** Command that copies or moves a whole folder into a destination folder. */
    public static List<String> forDirectory(String executable,
                                            Path source,
                                            Path destination,
                                            boolean move,
                                            CopyOptions options,
                                            RobocopyExclusions.Mapping exclusions) {
        List<String> command = new ArrayList<>();
        command.add(executable);
        command.add(source.toString());
        command.add(destination.toString());
        command.add("/E");
        command.addAll(common(options, exclusions));
        if (move) {
            command.add("/MOVE");
        }
        return Collections.unmodifiableList(command);
    }

    /**
     * Command that copies or moves an explicit list of files living in the same
     * folder. Robocopy takes trailing arguments as the file list.
     */
    public static List<String> forFiles(String executable,
                                        Path sourceFolder,
                                        Path destination,
                                        List<String> fileNames,
                                        boolean move,
                                        CopyOptions options,
                                        RobocopyExclusions.Mapping exclusions) {
        List<String> command = new ArrayList<>();
        command.add(executable);
        command.add(sourceFolder.toString());
        command.add(destination.toString());
        command.addAll(common(options, exclusions));
        if (move) {
            command.add("/MOV");
        }
        command.addAll(fileNames);
        return Collections.unmodifiableList(command);
    }

    private static List<String> common(CopyOptions options, RobocopyExclusions.Mapping exclusions) {
        List<String> switches = new ArrayList<>();
        switches.add("/MT:" + Math.max(1, Math.min(128, options.getThreads())));
        switches.add("/R:1");
        switches.add("/W:1");
        switches.add("/NJH");
        switches.add("/NJS");
        switches.add("/NDL");
        switches.add("/BYTES");
        switches.add("/NP");
        // What to copy: data + attributes + timestamps, or data + attributes only.
        switches.add(options.isPreserveTimestamps() ? "/COPY:DAT" : "/COPY:DA");
        if (exclusions != null) {
            if (!exclusions.getDirectoryPatterns().isEmpty()) {
                switches.add("/XD");
                switches.addAll(exclusions.getDirectoryPatterns());
            }
            if (!exclusions.getFilePatterns().isEmpty()) {
                switches.add("/XF");
                switches.addAll(exclusions.getFilePatterns());
            }
        }
        return switches;
    }
}
