package cm.odigital.dextercopy.engine;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * User-defined patterns for files and folders that must never be transferred.
 *
 * <p>One pattern per line, blank lines and <code>#</code> comments ignored. A
 * pattern without a slash matches a <em>name</em> anywhere in the tree; a
 * pattern with a slash matches the path relative to the folder being copied.</p>
 *
 * <pre>
 *   *.tmp              every file ending in .tmp
 *   Thumbs.db          that file, at any depth
 *   node_modules       that folder, at any depth (its contents are skipped too)
 *   **&#47;build&#47;**        build folders at any depth
 *   src&#47;generated&#47;**   only below src/generated of the folder being copied
 * </pre>
 *
 * <p>Matching is case-insensitive on Windows and case-sensitive elsewhere, in
 * line with the file systems.</p>
 */
public final class ExclusionRules {

    private static final ExclusionRules NONE = new ExclusionRules(Collections.<Rule>emptyList());

    private final List<Rule> rules;

    private ExclusionRules(List<Rule> rules) {
        this.rules = rules;
    }

    /** No patterns at all: nothing is ever excluded. */
    public static ExclusionRules none() {
        return NONE;
    }

    /** Parses the text of the exclusions box / settings file. */
    public static ExclusionRules fromText(String text) {
        if (text == null || text.trim().isEmpty()) {
            return NONE;
        }
        List<Rule> parsed = new ArrayList<>();
        String[] lines = text.split("\r?\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            try {
                parsed.add(Rule.of(line));
            } catch (RuntimeException malformed) {
                // A pattern that cannot be compiled is ignored rather than breaking every job.
            }
        }
        return parsed.isEmpty() ? NONE : new ExclusionRules(Collections.unmodifiableList(parsed));
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }

    public int size() {
        return rules.size();
    }

    /** The patterns exactly as the user typed them, in order. */
    public List<String> getPatterns() {
        List<String> text = new ArrayList<>(rules.size());
        for (Rule rule : rules) {
            text.add(rule.text);
        }
        return text;
    }

    /**
     * @param path the file or folder being considered
     * @param root the selected source it belongs to, may be {@code null}
     */
    public boolean isExcluded(Path path, Path root) {
        if (rules.isEmpty() || path == null) {
            return false;
        }
        String name = PathUtils.fileName(path);
        String relative = relativeTo(path, root);
        for (Rule rule : rules) {
            String candidate = rule.pathRule ? relative : name;
            if (rule.pattern.matcher(candidate).matches()
                    || rule.pattern.matcher(candidate + "/").matches()) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return the first pattern that excludes {@code path}, or {@code null} when
     *         the path is allowed. Used by the settings dialog's tester.
     */
    public String matchedPattern(Path path, Path root) {
        if (rules.isEmpty() || path == null) {
            return null;
        }
        String name = PathUtils.fileName(path);
        String relative = relativeTo(path, root);
        for (Rule rule : rules) {
            String candidate = rule.pathRule ? relative : name;
            if (rule.pattern.matcher(candidate).matches()
                    || rule.pattern.matcher(candidate + "/").matches()) {
                return rule.text;
            }
        }
        return null;
    }

    private String relativeTo(Path path, Path root) {
        Path absolute = path.toAbsolutePath().normalize();
        if (root != null) {
            Path base = root.toAbsolutePath().normalize();
            if (absolute.startsWith(base)) {
                Path relative = base.relativize(absolute);
                String text = relative.toString().replace('\\', '/');
                if (!text.isEmpty()) {
                    return text;
                }
            }
        }
        return absolute.toString().replace('\\', '/');
    }

    // ------------------------------------------------------------------ rules

    private static final class Rule {

        private final String text;
        private final boolean pathRule;
        private final Pattern pattern;

        private Rule(String text, boolean pathRule, Pattern pattern) {
            this.text = text;
            this.pathRule = pathRule;
            this.pattern = pattern;
        }

        static Rule of(String text) {
            String cleaned = text.trim();
            while (cleaned.endsWith("/") || cleaned.endsWith("\\")) {
                cleaned = cleaned.substring(0, cleaned.length() - 1);
            }
            if (cleaned.startsWith("./")) {
                cleaned = cleaned.substring(2);
            }
            String normalized = cleaned.replace('\\', '/');
            boolean pathRule = normalized.indexOf('/') >= 0;
            int flags = PathUtils.isWindows()
                    ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
                    : 0;
            return new Rule(text, pathRule, Pattern.compile(toRegex(normalized), flags));
        }

        /**
         * Glob to regex. Supports {@code *} (within one path element), {@code ?}
         * and {@code **} (across elements, including "this folder and below").
         */
        static String toRegex(String glob) {
            StringBuilder out = new StringBuilder();
            int i = 0;
            while (i < glob.length()) {
                char c = glob.charAt(i);
                if (c == '*') {
                    boolean doubleStar = i + 1 < glob.length() && glob.charAt(i + 1) == '*';
                    if (doubleStar) {
                        boolean atStart = i == 0;
                        boolean followedBySlash = i + 2 < glob.length() && glob.charAt(i + 2) == '/';
                        if (atStart && followedBySlash) {
                            out.append("(?:.*/)?");
                            i += 3;
                        } else {
                            out.append(".*");
                            i += 2;
                        }
                        continue;
                    }
                    out.append("[^/]*");
                    i++;
                    continue;
                }
                if (c == '?') {
                    out.append("[^/]");
                    i++;
                    continue;
                }
                if ("\\^$.|+()[]{}".indexOf(c) >= 0) {
                    out.append('\\');
                }
                out.append(c);
                i++;
            }
            String regex = out.toString();
            // "something/**" must also match the folder "something" itself.
            if (regex.endsWith("/.*")) {
                regex = regex.substring(0, regex.length() - 3) + "(?:/.*)?";
            }
            return regex;
        }

        @Override
        public String toString() {
            return text;
        }
    }
}
