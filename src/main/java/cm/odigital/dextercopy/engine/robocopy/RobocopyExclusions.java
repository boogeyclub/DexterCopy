package cm.odigital.dextercopy.engine.robocopy;

import cm.odigital.dextercopy.engine.ExclusionRules;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Translates DexterCopy's exclusion patterns into Robocopy's {@code /XF} (files)
 * and {@code /XD} (directories) switches.
 *
 * <p>Robocopy understands names and wildcards, and absolute paths, but not
 * arbitrary glob expressions. Three shapes are supported:</p>
 *
 * <table summary="supported shapes">
 *   <tr><td>{@code *.tmp}, {@code Thumbs.db}</td><td>no slash: passed to /XF and /XD by name</td></tr>
 *   <tr><td>{@code **&#47;build&#47;**}</td><td>single segment at any depth: /XD build</td></tr>
 *   <tr><td>{@code src&#47;generated}</td><td>plain relative path: /XD &lt;root&gt;\src\generated</td></tr>
 * </table>
 *
 * <p>Anything else is reported as unmappable, and the caller falls back to the
 * Java engine rather than silently copying excluded files.</p>
 */
public final class RobocopyExclusions {

    private RobocopyExclusions() {
    }

    /** Patterns ready for the command line. */
    public static final class Mapping {

        private final List<String> filePatterns;
        private final List<String> directoryPatterns;

        Mapping(List<String> filePatterns, List<String> directoryPatterns) {
            this.filePatterns = filePatterns;
            this.directoryPatterns = directoryPatterns;
        }

        public List<String> getFilePatterns() {
            return filePatterns;
        }

        public List<String> getDirectoryPatterns() {
            return directoryPatterns;
        }
    }

    /** True when every pattern has a Robocopy equivalent (shape check only, no root needed). */
    public static boolean canMap(ExclusionRules rules) {
        if (rules == null || rules.isEmpty()) {
            return true;
        }
        for (String pattern : rules.getPatterns()) {
            if (!isSupportedShape(normalize(pattern))) {
                return false;
            }
        }
        return true;
    }

    /**
     * @param root source folder the patterns are relative to, may be {@code null}
     *             for selections that are single files
     * @return the switch values, or {@code null} when a pattern cannot be expressed
     */
    public static Mapping map(ExclusionRules rules, Path root) {
        List<String> files = new ArrayList<>();
        List<String> directories = new ArrayList<>();
        if (rules == null || rules.isEmpty()) {
            return new Mapping(files, directories);
        }
        for (String raw : rules.getPatterns()) {
            String pattern = normalize(raw);
            if (pattern.isEmpty()) {
                continue;
            }
            if (pattern.indexOf('/') < 0) {
                // A bare name or wildcard: could be a file or a folder.
                files.add(pattern);
                directories.add(pattern);
                continue;
            }
            if (pattern.startsWith("**/") && pattern.endsWith("/**")) {
                String middle = pattern.substring(3, pattern.length() - 3);
                if (middle.indexOf('/') < 0 && middle.indexOf('*') < 0 && middle.indexOf('?') < 0
                        && !middle.isEmpty()) {
                    directories.add(middle);
                    continue;
                }
                return null;
            }
            if (pattern.indexOf('*') < 0 && pattern.indexOf('?') < 0) {
                if (root == null) {
                    // Relative path without a root to resolve it: let the Java engine handle it.
                    return null;
                }
                directories.add(root.resolve(pattern.replace('/', java.io.File.separatorChar)).toString());
                continue;
            }
            return null;
        }
        return new Mapping(files, directories);
    }

    private static boolean isSupportedShape(String pattern) {
        if (pattern.isEmpty()) {
            return true;
        }
        if (pattern.indexOf('/') < 0) {
            return true;
        }
        if (pattern.startsWith("**/") && pattern.endsWith("/**")) {
            String middle = pattern.substring(3, pattern.length() - 3);
            return !middle.isEmpty() && middle.indexOf('/') < 0
                    && middle.indexOf('*') < 0 && middle.indexOf('?') < 0;
        }
        return pattern.indexOf('*') < 0 && pattern.indexOf('?') < 0;
    }

    private static String normalize(String pattern) {
        String text = pattern == null ? "" : pattern.trim();
        while (text.endsWith("/") || text.endsWith("\\")) {
            text = text.substring(0, text.length() - 1);
        }
        if (text.startsWith("./")) {
            text = text.substring(2);
        }
        return text.replace('\\', '/');
    }
}
