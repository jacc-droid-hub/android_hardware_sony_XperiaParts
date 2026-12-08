package com.jaccdroid.xperiaparts;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.RemoteException;
import android.os.SystemProperties;
import android.provider.Settings;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static com.jaccdroid.xperiaparts.Constants.AUTO_BUGREPORT;
import static com.jaccdroid.xperiaparts.Constants.PERSIST_LOGS;

/**
 * Captures full bug reports (dumpstate: logcat from every buffer, dmesg, the previous boot's
 * kernel log from pstore, tombstones, ANR traces and dumpsys). The finished report shows up as
 * a notification to share, and stays in /bugreports (the shell app keeps the latest few).
 */
public final class BugReport {

    private static final String TAG = "XperiaPartsBugReport";

    private static final String PREFS = "bugreport";
    private static final String PREF_LAST_AUTO = "last_auto";
    // Don't capture again within this long of the last automatic report: one crash often
    // brings more (a crash loop, or the tombstone that follows a system_server crash).
    private static final long AUTO_MIN_INTERVAL_MS = 15 * 60 * 1000L;

    // Dropbox tags for problems with the system itself. App crashes are left out.
    private static final Set<String> AUTO_TAGS = new HashSet<>(Arrays.asList(
            "system_server_crash",
            "system_server_native_crash",
            "system_server_anr",
            "system_server_watchdog",
            "system_app_crash",
            "system_app_native_crash",
            "system_app_anr",
            "SYSTEM_TOMBSTONE",
            "SYSTEM_RESTART"));

    private static final String LOGPERSIST_PROP = "persist.logd.logpersistd";
    private static final String LOGPERSIST_SIZE_PROP = "persist.logd.logpersistd.size";
    private static final String LOGPERSIST_CONTROL_PROP = "logd.logpersistd";
    // In 1 MiB files: enough for a few boots without filling /data
    private static final String LOGPERSIST_SIZE = "32";

    private BugReport() {}

    // Shell shows these as the finished report's notification title and text (dumpstate passes
    // them on; the same thing ActivityManager's requestBugReportWithDescription does)
    private static final String TITLE_PROP = "dumpstate.options.title";
    private static final String DESCRIPTION_PROP = "dumpstate.options.description";
    private static final int MAX_TITLE = 50;
    private static final int MAX_DESCRIPTION_BYTES = 91;

    /** Starts a full bug report. Returns false if the system refused. */
    public static boolean capture(String reason) {
        return capture(reason, null, null);
    }

    /**
     * Starts a full bug report whose notification says what it's about (title and description
     * may be null). Returns false if the system refused.
     */
    public static boolean capture(String reason, String title, String description) {
        Log.i(TAG, "Capturing a bug report: " + reason);
        if (title != null) {
            try {
                SystemProperties.set(DESCRIPTION_PROP, description == null ? ""
                        : truncateBytes(description, MAX_DESCRIPTION_BYTES));
                SystemProperties.set(TITLE_PROP, title.length() > MAX_TITLE
                        ? title.substring(0, MAX_TITLE - 1) + "\u2026" : title);
            } catch (RuntimeException e) {
                Log.w(TAG, "Couldn't set the bug report title", e);
            }
        }
        try {
            ActivityManager.getService().requestBugReport(ActivityManager.BUGREPORT_OPTION_FULL);
            return true;
        } catch (RemoteException | SecurityException | IllegalStateException e) {
            Log.e(TAG, "Bug report request failed", e);
            if (title != null) {
                // Don't leave the title for the next report
                SystemProperties.set(TITLE_PROP, "");
                SystemProperties.set(DESCRIPTION_PROP, "");
            }
            return false;
        }
    }

    public static boolean isAutoEnabled(Context context) {
        return Settings.System.getInt(context.getContentResolver(), AUTO_BUGREPORT, 1) == 1;
    }

    public static boolean isAutoTag(String tag) {
        return tag != null && AUTO_TAGS.contains(tag);
    }

    /** Captures a report for a system problem, unless turned off or one was taken recently. */
    public static void captureAutomatically(Context context, String reason) {
        captureAutomatically(context, reason,
                context.getString(R.string.bugreport_auto_title, reason), null);
    }

    /**
     * Same, with what to show on the finished report's notification: e.g. title
     * "Crash: com.android.phone", description "system_app_crash at 14:03".
     */
    public static void captureAutomatically(Context context, String reason, String title,
            String description) {
        if (!isAutoEnabled(context))
            return;

        final SharedPreferences prefs = context.createDeviceProtectedStorageContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final long now = System.currentTimeMillis();
        final long last = prefs.getLong(PREF_LAST_AUTO, 0);
        if (now >= last && now - last < AUTO_MIN_INTERVAL_MS) {
            Log.i(TAG, "Not capturing for " + reason + ": the last automatic report was "
                    + ((now - last) / 1000) + " s ago");
            return;
        }
        prefs.edit().putLong(PREF_LAST_AUTO, now).apply();
        capture("automatic, " + reason, title, description);
    }

    private static String truncateBytes(String text, int max) {
        String s = text;
        while (s.getBytes(StandardCharsets.UTF_8).length > max)
            s = s.substring(0, s.length() - 1);
        return s;
    }

    /** Boot reasons that mean the last boot ended in a crash or hang rather than a reboot. */
    public static boolean isCrashBootReason(String reason) {
        if (reason == null)
            return false;
        return reason.startsWith("kernel_panic") || reason.startsWith("watchdog")
                || reason.startsWith("hard") || reason.contains("crash");
    }

    /** logcatd can only be started on debuggable builds (sepolicy allows it on eng/userdebug). */
    public static boolean canPersistLogs() {
        return SystemProperties.getBoolean("ro.debuggable", false);
    }

    public static boolean isPersistLogsEnabled(Context context) {
        return Settings.System.getInt(context.getContentResolver(), PERSIST_LOGS, 1) == 1;
    }

    /** Starts or stops logcatd, which keeps logcat in /data/misc/logd across reboots. */
    public static void applyPersistLogs(Context context) {
        if (!canPersistLogs())
            return;
        final boolean enabled = isPersistLogsEnabled(context);
        final boolean running = "logcatd".equals(SystemProperties.get(LOGPERSIST_PROP, ""));
        try {
            if (enabled && !running) {
                SystemProperties.set(LOGPERSIST_SIZE_PROP, LOGPERSIST_SIZE);
                SystemProperties.set(LOGPERSIST_PROP, "logcatd");
            } else if (!enabled && running) {
                // logcatd.rc clears persist.logd.logpersistd and stops the service
                SystemProperties.set(LOGPERSIST_CONTROL_PROP, "stop");
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Couldn't change persistent logging", e);
        }
    }
}
