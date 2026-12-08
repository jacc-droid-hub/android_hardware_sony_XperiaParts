package com.jaccdroid.xperiaparts;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemProperties;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Log;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * Read-only modem status for devices whose modem picks its MCFG profile itself
 * (ro.vendor.xperiaparts.modem=qcom, e.g. edo: Qualcomm's RIL selects it from the SIM).
 * The active profile per SIM slot comes from Qualcomm's QcRilHook (product framework library
 * com.qualcomm.qcrilhook), loaded by reflection so XperiaParts still builds and runs without it.
 */
public final class QcomModem {

    private static final String TAG = "XperiaPartsQcomModem";
    private static final String HOOK = "com.qualcomm.qcrilhook.QcRilHook";
    private static final String CALLBACK = "com.qualcomm.qcrilhook.QcRilHookCallback";

    private QcomModem() {}

    public static boolean isSupported() {
        return "qcom".equals(SystemProperties.get("ro.vendor.xperiaparts.modem", ""));
    }

    /**
     * Connects to the RIL, reads each slot's active profile and calls back on the main thread
     * with the status text. Calls back once, also on failure.
     */
    public static void readStatus(Context context, Consumer<String> done) {
        final Context app = context.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        try {
            final Class<?> hookClass = Class.forName(HOOK);
            final Class<?> callbackClass = Class.forName(CALLBACK);
            final Object[] hook = new Object[1];
            final Object callback = Proxy.newProxyInstance(callbackClass.getClassLoader(),
                    new Class<?>[] { callbackClass }, (proxy, method, args) -> {
                        if ("onQcRilHookReady".equals(method.getName())) {
                            new Thread(() -> {
                                final String text = query(app, hookClass, hook[0]);
                                dispose(hookClass, hook[0]);
                                main.post(() -> done.accept(text));
                            }, TAG).start();
                        } else if ("onQcRilHookDisconnected".equals(method.getName())) {
                            Log.w(TAG, "QcRilHook disconnected");
                        }
                        return null;
                    });
            final Constructor<?> ctor = hookClass.getConstructor(Context.class, callbackClass);
            hook[0] = ctor.newInstance(app, callback);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.e(TAG, "QcRilHook unavailable", e);
            main.post(() -> done.accept(app.getString(R.string.modem_status_unavailable)));
        }
    }

    /** Same three lines as the other devices; per slot ("SIM 1: ..., SIM 2: ...") on dual SIM. */
    private static String query(Context context, Class<?> hookClass, Object hook) {
        final TelephonyManager tm = context.getSystemService(TelephonyManager.class);
        final SubscriptionManager sm = context.getSystemService(SubscriptionManager.class);
        final int slots = Math.max(1, tm.getPhoneCount());
        final StringBuilder active = new StringBuilder();
        final StringBuilder sim = new StringBuilder();
        for (int slot = 0; slot < slots; slot++) {
            if (slot > 0) {
                active.append(", ");
                sim.append(", ");
            }
            if (slots > 1) {
                final String prefix = context.getString(R.string.modem_status_slot, slot + 1) + " ";
                active.append(prefix);
                sim.append(prefix);
            }
            final String unavailable = SimStatus.unavailable(context, slot);
            if (unavailable != null) {
                active.append(context.getString(R.string.modem_status_none));
                sim.append(unavailable);
                continue;
            }
            active.append(profile(context, hookClass, hook, slot));
            final SubscriptionInfo info = sm.getActiveSubscriptionInfoForSimSlotIndex(slot);
            sim.append(info != null && info.getMccString() != null && info.getMncString() != null
                    ? info.getMccString() + "-" + info.getMncString()
                    : context.getString(R.string.modem_status_sim_present));
        }
        return context.getString(R.string.modem_status_summary, active, sim,
                context.getString(R.string.modem_status_qcom_auto));
    }

    /**
     * The active profile for a slot. The RIL reports it by config ID: the 20-byte SHA-1 of the
     * profile's mcfg_sw.mbn, as a Latin-1 string (its meta info query fails on this modem). The
     * device ships a table of those hashes (ro.vendor.xperiaparts.modem.ids, "<sha1> <path>"
     * lines); unknown IDs are shown in hex.
     */
    private static String profile(Context context, Class<?> hookClass, Object hook, int slot) {
        try {
            final Method getConfig = hookClass.getMethod("qcRilGetConfig", int.class);
            final String id = (String) getConfig.invoke(hook, slot);
            if (id == null || id.isEmpty())
                return context.getString(R.string.modem_status_none);
            final String hex = toHex(id);
            final String path = profilePath(hex);
            return path != null ? McfgModem.label(path) : hex;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.e(TAG, "qcRilGetConfig failed for slot " + slot, e);
            return context.getString(R.string.modem_status_unavailable);
        }
    }

    private static String toHex(String latin1) {
        final StringBuilder hex = new StringBuilder();
        for (byte b : latin1.getBytes(StandardCharsets.ISO_8859_1))
            hex.append(String.format("%02x", b & 0xff));
        return hex.toString();
    }

    /** The profile path for a config ID (lowercase hex SHA-1), from the device's table. */
    private static String profilePath(String hex) {
        final String table = SystemProperties.get("ro.vendor.xperiaparts.modem.ids", "");
        if (table.isEmpty())
            return null;
        try (BufferedReader reader = new BufferedReader(new FileReader(table))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(hex + " "))
                    return line.substring(hex.length() + 1).trim();
            }
        } catch (IOException e) {
            Log.w(TAG, "Can't read " + table, e);
        }
        return null;
    }

    private static void dispose(Class<?> hookClass, Object hook) {
        try {
            hookClass.getMethod("dispose").invoke(hook);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(TAG, "dispose failed", e);
        }
    }
}
