package cm.odigital.dextercopy.engine;

import java.util.Locale;

/**
 * Human readable formatting for sizes, speeds and durations.
 */
public final class Formats {

    private static final String[] UNITS = {"B", "KB", "MB", "GB", "TB", "PB"};

    private Formats() {
    }

    /** 12345678 -> "11.8 MB". */
    public static String bytes(long value) {
        if (value < 0) {
            return "-";
        }
        double size = value;
        int unit = 0;
        while (size >= 1024.0 && unit < UNITS.length - 1) {
            size /= 1024.0;
            unit++;
        }
        if (unit == 0) {
            return value + " B";
        }
        return String.format(Locale.ROOT, "%.1f %s", size, UNITS[unit]);
    }

    /** Bytes per second -> "312.4 MB/s". */
    public static String speed(double bytesPerSecond) {
        if (bytesPerSecond <= 0 || Double.isNaN(bytesPerSecond) || Double.isInfinite(bytesPerSecond)) {
            return "0 B/s";
        }
        return bytes((long) bytesPerSecond) + "/s";
    }

    /** Elapsed milliseconds -> "1h 04m", "2m 05s", "7.3s". */
    public static String duration(long millis) {
        if (millis < 0) {
            return "-";
        }
        long seconds = millis / 1000L;
        if (seconds < 60) {
            return String.format(Locale.ROOT, "%.1fs", millis / 1000.0);
        }
        long minutes = seconds / 60;
        long restSeconds = seconds % 60;
        if (minutes < 60) {
            return String.format(Locale.ROOT, "%dm %02ds", minutes, restSeconds);
        }
        long hours = minutes / 60;
        long restMinutes = minutes % 60;
        return String.format(Locale.ROOT, "%dh %02dm", hours, restMinutes);
    }

    /** Remaining transfer time in seconds -> "about 2m 10s" or an empty string when unknown. */
    public static String eta(long remainingBytes, double bytesPerSecond) {
        if (bytesPerSecond <= 0 || remainingBytes <= 0) {
            return "";
        }
        double seconds = remainingBytes / bytesPerSecond;
        if (seconds < 1) {
            return "< 1s left";
        }
        if (seconds > 86_400) {
            return "> 1 day left";
        }
        return duration((long) (seconds * 1000.0)) + " left";
    }

    /** Plural-safe count: 1 file / 3 files. */
    public static String files(long count) {
        return count + (count == 1 ? " file" : " files");
    }
}
