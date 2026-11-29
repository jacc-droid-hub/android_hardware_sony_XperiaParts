package com.yoshino.parts;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.RemoteException;
import android.os.SystemProperties;
import android.provider.Settings;
import android.util.Log;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static com.yoshino.parts.Constants.AUTO_BUGREPORT;
import static com.yoshino.parts.Constants.PERSIST_LOGS;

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

    /** Starts a full bug report. Returns false if the system refused. */
    public static boolean capture(String reason) {
        Log.i(TAG, "Capturing a bug report: " + reason);
        try {
            ActivityManager.getService().requestBugReport(ActivityManager.BUGREPORT_OPTION_FULL);
            return true;
        } catch (RemoteException | SecurityException | IllegalStateException e) {
            Log.e(TAG, "Bug report request failed", e);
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
        capture("automatic, " + reason);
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
