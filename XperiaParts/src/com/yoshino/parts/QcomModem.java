package com.yoshino.parts;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemProperties;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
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

    private static String query(Context context, Class<?> hookClass, Object hook) {
        final TelephonyManager tm = context.getSystemService(TelephonyManager.class);
        final SubscriptionManager sm = context.getSystemService(SubscriptionManager.class);
        final int slots = Math.max(1, tm.getPhoneCount());
        final StringBuilder text = new StringBuilder();
        for (int slot = 0; slot < slots; slot++) {
            if (text.length() > 0)
                text.append('\n');
            if (slots > 1)
                text.append(context.getString(R.string.modem_status_slot, slot + 1)).append(' ');
            final int state = tm.getSimState(slot);
            if (state == TelephonyManager.SIM_STATE_ABSENT) {
                text.append(context.getString(R.string.modem_status_no_sim));
                continue;
            }
            if (state == TelephonyManager.SIM_STATE_UNKNOWN) {
                // Radio off (airplane mode) or still starting: the modem can't say
                text.append(context.getString(R.string.modem_status_radio_off));
                continue;
            }
            text.append(profile(context, hookClass, hook, slot));
            final SubscriptionInfo info = sm.getActiveSubscriptionInfoForSimSlotIndex(slot);
            if (info != null && info.getMccString() != null && info.getMncString() != null)
                text.append(" (").append(info.getMccString()).append('-')
                        .append(info.getMncString()).append(')');
        }
        text.append('\n').append(context.getString(R.string.modem_status_qcom_auto));
        return text.toString();
    }

    /** The active profile's name for a slot, or its config id if it has no name. */
    private static String profile(Context context, Class<?> hookClass, Object hook, int slot) {
        try {
            final Method getConfig = hookClass.getMethod("qcRilGetConfig", int.class);
            final String id = (String) getConfig.invoke(hook, slot);
            if (id == null || id.isEmpty())
                return context.getString(R.string.modem_status_none);
            String name = null;
            try {
                final Method meta = hookClass.getMethod("qcRilGetMetaInfoForConfig",
                        String.class, int.class);
                name = (String) meta.invoke(hook, id, slot);
            } catch (ReflectiveOperationException | RuntimeException e) {
                Log.w(TAG, "No meta info for " + id, e);
            }
            return name == null || name.trim().isEmpty() ? id : name.trim();
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.e(TAG, "qcRilGetConfig failed for slot " + slot, e);
            return context.getString(R.string.modem_status_unavailable);
        }
    }

    private static void dispose(Class<?> hookClass, Object hook) {
        try {
            hookClass.getMethod("dispose").invoke(hook);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(TAG, "dispose failed", e);
        }
    }
}
