package cm.odigital.dextercopy.engine;

import cm.odigital.dextercopy.engine.robocopy.RobocopyExclusions;

/**
 * Chooses the backend for a job.
 *
 * <p>Rules, in order:</p>
 * <ol>
 *   <li>{@link EnginePreference#JAVA} always means the Java engine.</li>
 *   <li>Robocopy is only usable on Windows where {@code robocopy.exe} exists.</li>
 *   <li>Robocopy must be able to express the exclusion patterns. Otherwise the
 *       Java engine runs instead - never silently copying excluded files.</li>
 * </ol>
 */
public final class EngineSelector {

    private EngineSelector() {
    }

    public static CopyEngine select(EnginePreference preference, ExclusionRules exclusions) {
        boolean robocopyAvailable = RobocopyEngine.isAvailable();
        boolean exclusionsExpressible = exclusions == null || exclusions.isEmpty()
                || RobocopyExclusions.canMap(exclusions);

        EnginePreference choice = preference == null ? EnginePreference.AUTO : preference;
        switch (choice) {
            case JAVA:
                return new NioCopyEngine();
            case ROBOCOPY:
                return robocopyAvailable && exclusionsExpressible ? new RobocopyEngine() : new NioCopyEngine();
            default:
                return robocopyAvailable && exclusionsExpressible ? new RobocopyEngine() : new NioCopyEngine();
        }
    }

    /** One line for the settings dialog, so the user knows what "automatic" picked. */
    public static String availabilityText() {
        if (!PathUtils.isWindows()) {
            return "Robocopy is Windows-only. This system will use the Java engine.";
        }
        if (!RobocopyEngine.isAvailable()) {
            return "robocopy.exe was not found in System32. The Java engine will be used.";
        }
        return "Robocopy " + RobocopyEngine.executable() + " detected - the fastest option for many small files.";
    }

    /** Explains a fallback, or an empty string when the requested engine is used. */
    public static String fallbackReason(EnginePreference preference, ExclusionRules exclusions) {
        EnginePreference choice = preference == null ? EnginePreference.AUTO : preference;
        if (choice == EnginePreference.JAVA) {
            return "";
        }
        if (!RobocopyEngine.isAvailable()) {
            return "Robocopy is not available here, using the Java engine.";
        }
        if (exclusions != null && !exclusions.isEmpty() && !RobocopyExclusions.canMap(exclusions)) {
            return "Some exclusion patterns cannot be expressed for Robocopy, using the Java engine.";
        }
        return "";
    }
}
