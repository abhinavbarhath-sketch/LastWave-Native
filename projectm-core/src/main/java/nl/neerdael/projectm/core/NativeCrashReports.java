package nl.neerdael.projectm.core;

import android.content.Context;
import java.io.File;
import java.util.Collections;
import java.util.List;

/**
 * LastWave uses its own Diagnostics / CrashRecorder / SentryReporting pipeline,
 * so upstream xcrash integration is replaced with a no-op stub keeping the exact API.
 */
public final class NativeCrashReports {
    private static volatile String status = "Delegated to LastWave Diagnostics";

    private NativeCrashReports() {}

    public static final class Report {
        public final String fileName;
        public final long timestampMs;
        public final String details;

        private Report(File file, String details) {
            this.fileName = file.getName();
            this.timestampMs = file.lastModified();
            this.details = details;
        }
    }

    static synchronized void install(Context context) {
        status = "Delegated to LastWave Diagnostics";
    }

    public static String getStatus() { return status; }

    public static List<Report> listReports(Context context) { return Collections.emptyList(); }

    public static Report readLatestReport(Context context) { return null; }

    public static boolean clearReports(Context context) { return true; }
}
