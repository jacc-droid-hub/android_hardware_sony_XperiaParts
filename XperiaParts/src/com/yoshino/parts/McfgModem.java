package com.yoshino.parts;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.SystemProperties;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Modem config for devices whose modem picks MCFG profiles (ro.vendor.xperiaparts.modem=mcfg).
 * ModemConfig sets persist.vendor.somc.cust.modemX from the SIM; init copies it to
 * persist.vendor.somc.simX, which Sony's switcher applies at boot from <confdir>/<id>/modem.conf.
 * Forcing a config sets the system props persist.sys.xperiaparts.modemX_{mode,id}, which init
 * uses instead (XperiaParts can read vendor props but not set them).
 */
public final class McfgModem {

    private static final String TAG = "XperiaPartsMcfg";

    public static final String AUTO = "auto";
    private static final String FORCED = "forced";

    public static final class Profile {
        public final String id;
        public final String path;

        Profile(String id, String path) {
            this.id = id;
            this.path = path;
        }

        /** "mcfg_sw/generic/euro/dtelekom/vl/hu/mcfg_sw.mbn" -> "euro/dtelekom/vl/hu" */
        public String label() {
            return McfgModem.label(path);
        }
    }

    private McfgModem() {}

    public static boolean isSupported() {
        return "mcfg".equals(SystemProperties.get("ro.vendor.xperiaparts.modem", ""));
    }

    private static File confDir() {
        return new File(SystemProperties.get("ro.vendor.xperiaparts.modem.confdir", "/vendor/modemconf"));
    }

    public static String label(String path) {
        if (path == null || path.isEmpty())
            return "";
        String s = path;
        if (s.startsWith("mcfg_sw/"))
            s = s.substring("mcfg_sw/".length());
        if (s.startsWith("generic/"))
            s = s.substring("generic/".length());
        if (s.endsWith("/mcfg_sw.mbn"))
            s = s.substring(0, s.length() - "/mcfg_sw.mbn".length());
        return s;
    }

    private static String readConf(File file) {
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty())
                    return line;
            }
        } catch (IOException e) {
            Log.w(TAG, "Can't read " + file + ": " + e);
        }
        return "";
    }

    /** One entry per distinct profile, named after the first SIM config id that uses it. */
    public static List<Profile> profiles() {
        final Map<String, Profile> byPath = new LinkedHashMap<>();
        final File[] dirs = confDir().listFiles(File::isDirectory);
        if (dirs == null)
            return new ArrayList<>();
        Arrays.sort(dirs, (a, b) -> a.getName().compareTo(b.getName()));
        for (File dir : dirs) {
            final String path = readConf(new File(dir, "modem.conf"));
            if (!path.isEmpty() && !byPath.containsKey(path))
                byPath.put(path, new Profile(dir.getName(), path));
        }
        final List<Profile> profiles = new ArrayList<>(byPath.values());
        profiles.sort((a, b) -> a.label().compareTo(b.label()));
        return profiles;
    }

    /** The profile the switcher last loaded into the modem. */
    public static String activeProfile() {
        return SystemProperties.get("sony.modemswitcher.modem_name_0", "");
    }

    /** The SIM config id ModemConfig picked for the inserted SIM ("" without a SIM). */
    public static String simConfigId() {
        return SystemProperties.get("persist.vendor.somc.cust.modem0", "");
    }

    /** The SIM config id the switcher applies at the next boot. */
    public static String selectedId() {
        return SystemProperties.get("persist.vendor.somc.sim0", "");
    }

    public static boolean isForced() {
        return FORCED.equals(SystemProperties.get("persist.sys.xperiaparts.modem0_mode", AUTO));
    }

    public static String forcedId() {
        return SystemProperties.get("persist.sys.xperiaparts.modem0_id", "");
    }

    public static void force(String id) {
        Log.i(TAG, "Forcing modem config " + id);
        SystemProperties.set("persist.sys.xperiaparts.modem0_id", id);
        SystemProperties.set("persist.sys.xperiaparts.modem0_mode", FORCED);
    }

    public static void setAutomatic() {
        Log.i(TAG, "Modem config follows the SIM");
        SystemProperties.set("persist.sys.xperiaparts.modem0_mode", AUTO);
    }

    /** Profile path for a SIM config id, from its modem.conf (the default one if it has none). */
    public static String pathFor(String id) {
        if (id == null || id.isEmpty())
            return readConf(new File(confDir(), "modem.conf"));
        final File conf = new File(new File(confDir(), id), "modem.conf");
        return conf.exists() ? readConf(conf) : readConf(new File(confDir(), "modem.conf"));
    }

    /** Settings.System key for the boot status notification (off unless the user turns it on). */
    public static final String NOTIFICATION = "mcfg_notification";
    private static final String CHANNEL_ID = "modem_status";
    private static final int NOTIFICATION_ID = 2;

    /** Multi-line status for the settings page and the notification. */
    public static String statusText(Context context) {
        final String active = label(activeProfile());
        // ModemConfig's prop is persistent and keeps the last SIM's id after the SIM is removed
        final boolean noSim = context.getSystemService(TelephonyManager.class).getSimState()
                == TelephonyManager.SIM_STATE_ABSENT;
        final String sim = noSim ? "" : simConfigId();
        final String selection = isForced()
                ? context.getString(R.string.modem_status_forced, forcedId())
                : context.getString(R.string.modem_status_auto);
        // What the switcher will load next boot, if that differs from what's active
        final String next = label(pathFor(selectedId()));
        final String activeText = active.isEmpty() ? context.getString(R.string.modem_status_none)
                : (!next.isEmpty() && !next.equals(active)
                        ? context.getString(R.string.modem_status_pending, active, next) : active);
        return context.getString(R.string.modem_status_summary, activeText,
                sim.isEmpty() ? context.getString(R.string.modem_status_no_sim) : sim, selection);
    }

    public static boolean isNotificationEnabled(Context context) {
        return Settings.System.getInt(context.getContentResolver(), NOTIFICATION, 0) == 1;
    }

    public static void setNotificationEnabled(Context context, boolean enabled) {
        Settings.System.putInt(context.getContentResolver(), NOTIFICATION, enabled ? 1 : 0);
        if (enabled)
            notifyStatus(context);
        else
            context.getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
    }

    /** Post the modem status notification if the user turned it on. Called at boot. */
    public static void notifyStatus(Context context) {
        if (!isSupported() || !isNotificationEnabled(context))
            return;
        final NotificationManager nm = context.getSystemService(NotificationManager.class);
        final NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                context.getString(R.string.modem_status), NotificationManager.IMPORTANCE_LOW);
        channel.setSound(null, null);
        channel.enableVibration(false);
        nm.createNotificationChannel(channel);

        final String active = label(activeProfile());
        final PendingIntent open = PendingIntent.getActivity(context, 0,
                new Intent(context, DeviceSettingsActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        nm.notify(NOTIFICATION_ID, new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_outline_sim_card_24)
                .setContentTitle(context.getString(R.string.modem_status))
                .setContentText(active.isEmpty()
                        ? context.getString(R.string.modem_status_none) : active)
                .setStyle(new Notification.BigTextStyle().bigText(statusText(context)))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build());
    }
}
