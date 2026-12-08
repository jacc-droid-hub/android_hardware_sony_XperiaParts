package com.jaccdroid.xperiaparts;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.DropBoxManager;
import android.os.IBinder;
import android.util.Log;
import android.text.format.DateFormat;
import android.widget.Toast;

import java.util.Date;

/**
 * Watches the dropbox for system crashes and captures a bug report when one happens. The
 * dropbox broadcast only reaches receivers registered at runtime, so this runs as a foreground
 * service; its (silent) notification doubles as a one-tap "Capture bug report" button.
 */
public class CrashWatchService extends Service {

    private static final String TAG = "XperiaPartsCrashWatch";
    private static final String CHANNEL_ID = "crash_watch";
    private static final int NOTIFICATION_ID = 1;
    private static final String ACTION_CAPTURE = "com.jaccdroid.xperiaparts.action.CAPTURE_BUGREPORT";

    private final BroadcastReceiver mDropBoxReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            final String tag = intent.getStringExtra(DropBoxManager.EXTRA_TAG);
            if (!BugReport.isAutoTag(tag))
                return;
            final long time = intent.getLongExtra(DropBoxManager.EXTRA_TIME,
                    System.currentTimeMillis());
            final String what = crashedProcess(context, tag, time);
            final String title = what != null
                    ? context.getString(R.string.bugreport_crash_title, what)
                    : context.getString(R.string.bugreport_auto_title, tag);
            final String description = context.getString(R.string.bugreport_crash_description,
                    tag, DateFormat.getTimeFormat(context).format(new Date(time)));
            BugReport.captureAutomatically(context, tag, title, description);
        }
    };

    /**
     * What crashed, from the dropbox entry: "Process: x" (Java crashes, ANRs), "Cmd line: x"
     * or ">>> x <<<" (native crashes and tombstones). Null if it can't be read.
     */
    private static String crashedProcess(Context context, String tag, long time) {
        final DropBoxManager dropbox = context.getSystemService(DropBoxManager.class);
        try (DropBoxManager.Entry entry = dropbox.getNextEntry(tag, time - 1)) {
            final String text = entry != null ? entry.getText(8192) : null;
            if (text == null)
                return null;
            for (String line : text.split("\n")) {
                if (line.startsWith("Process: "))
                    return line.substring("Process: ".length()).trim();
                if (line.startsWith("Cmd line: "))
                    return line.substring("Cmd line: ".length()).trim();
                final int start = line.indexOf(">>> ");
                final int end = line.indexOf(" <<<");
                if (start >= 0 && end > start)
                    return line.substring(start + 4, end).trim();
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Couldn't read the " + tag + " entry", e);
        }
        return null;
    }

    /** Starts or stops the service to match the setting. */
    public static void update(Context context) {
        final Intent intent = new Intent(context, CrashWatchService.class);
        if (BugReport.isAutoEnabled(context))
            context.startForegroundService(intent);
        else
            context.stopService(intent);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        final NotificationManager nm = getSystemService(NotificationManager.class);
        final NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                getString(R.string.crash_watch_channel), NotificationManager.IMPORTANCE_MIN);
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);

        final PendingIntent capture = PendingIntent.getService(this, 0,
                new Intent(this, CrashWatchService.class).setAction(ACTION_CAPTURE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        final PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, DeviceSettingsActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        final Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_outline_bug_report_24)
                .setContentTitle(getString(R.string.crash_watch_title))
                .setContentText(getString(R.string.crash_watch_text))
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null,
                        getString(R.string.bugreport_capture), capture).build())
                .addExtras(Modem.appName(getString(R.string.crash_watch_channel)))
                .setOngoing(true)
                .setShowWhen(false)
                .build();
        startForeground(NOTIFICATION_ID, notification);

        registerReceiver(mDropBoxReceiver,
                new IntentFilter(DropBoxManager.ACTION_DROPBOX_ENTRY_ADDED),
                android.Manifest.permission.READ_LOGS, null);
        Log.i(TAG, "Watching for system crashes");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CAPTURE.equals(intent.getAction())) {
            final boolean started = BugReport.capture("notification");
            Toast.makeText(this, started ? R.string.bugreport_started : R.string.bugreport_failed,
                    Toast.LENGTH_LONG).show();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(mDropBoxReceiver);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
