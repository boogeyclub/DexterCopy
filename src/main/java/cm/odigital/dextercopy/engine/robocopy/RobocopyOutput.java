package cm.odigital.dextercopy.engine.robocopy;

import java.util.Locale;

/**
 * Reads Robocopy's per-file output lines.
 *
 * <p>With {@code /NDL /NJH /NJS} the only lines left are file records such as:</p>
 *
 * <pre>
 * 	    New File  		    1234	C:\data\report.pdf
 * 	            same    		     987	C:\data\same.txt
 * </pre>
 *
 * <p>Robocopy separates the columns with tabs, but the exact spacing has changed
 * between Windows versions, so both a tab split and a tolerant regex are tried.
 * Anything that does not look like a file record is ignored, which keeps the
 * parser harmless if a future Windows prints a line it does not expect.</p>
 */
public final class RobocopyOutput {

    private static final String[] STATUS_WORDS = {
            "new file", "newer", "older", "changed", "same", "tweaked",
            "*extra file", "extra file", "new dir", "failed"
    };

    private static final java.util.regex.Pattern FALLBACK = java.util.regex.Pattern.compile(
            "^\\s*(New File|Newer|Older|Changed|Same|Tweaked|\\*EXTRA File|Failed)\\s+(\\d+)?\\s*(.+?)\\s*$",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    private RobocopyOutput() {
    }

    /** One copied, skipped or failed file. */
    public static final class FileRecord {

        private final long bytes;
        private final String path;
        private final boolean skipped;
        private final boolean failed;

        FileRecord(long bytes, String path, boolean skipped, boolean failed) {
            this.bytes = bytes;
            this.path = path;
            this.skipped = skipped;
            this.failed = failed;
        }

        public long getBytes() {
            return bytes;
        }

        public boolean hasSize() {
            return bytes >= 0;
        }

        public String getPath() {
            return path;
        }

        /** True for "same" lines: nothing had to be copied. */
        public boolean isSkipped() {
            return skipped;
        }

        public boolean isFailed() {
            return failed;
        }
    }

    /** @return a record, or {@code null} when the line is not a file record */
    public static FileRecord parseFileLine(String line) {
        if (line == null) {
            return null;
        }
        String trimmed = line.trim();
        if (trimmed.isEmpty()) {
            return null;
        }

        String[] parts = trimmed.split("\\t+");
        if (parts.length >= 2) {
            String status = parts[0].trim().toLowerCase(Locale.ROOT);
            if (isStatus(status)) {
                long bytes = -1L;
                int pathIndex = parts.length - 1;
                for (int i = 1; i < parts.length - 1; i++) {
                    String candidate = parts[i].trim();
                    if (isNumber(candidate)) {
                        bytes = parseLong(candidate);
                        pathIndex = parts.length - 1;
                        break;
                    }
                }
                String path = parts[pathIndex].trim();
                if (!path.isEmpty() && !isNumber(path)) {
                    return new FileRecord(bytes, path,
                            "same".equals(status), "failed".equals(status));
                }
            }
        }

        java.util.regex.Matcher matcher = FALLBACK.matcher(line);
        if (matcher.matches()) {
            String status = matcher.group(1).toLowerCase(Locale.ROOT);
            String size = matcher.group(2);
            String path = matcher.group(3).trim();
            long bytes = size == null ? -1L : parseLong(size);
            return new FileRecord(bytes, path, "same".equals(status), "failed".equals(status));
        }
        return null;
    }

    /** True for "ERROR 5 (0x00000005) ..." style lines. */
    public static boolean isErrorLine(String line) {
        return line != null && line.trim().toUpperCase(Locale.ROOT).startsWith("ERROR");
    }

    private static boolean isStatus(String status) {
        for (String word : STATUS_WORDS) {
            if (word.equals(status)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNumber(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isDigit(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static long parseLong(String text) {
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException invalid) {
            return -1L;
        }
    }
}
