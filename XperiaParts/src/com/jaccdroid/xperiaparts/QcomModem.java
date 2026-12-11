package com.jaccdroid.xperiaparts;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Modem profiles on devices whose modem picks its MCFG profile itself
 * (ro.vendor.xperiaparts.modem=qcom, e.g. edo: the modem selects it from the SIM's ICCID).
 * Everything goes through Qualcomm's QcRilHook (product framework library
 * com.qualcomm.qcrilhook), loaded by reflection so XperiaParts still builds and runs without it:
 * - status: the active profile per SIM slot
 * - fallback: a SIM the modem has no profile for gets ROW or Default, neither of which has
 *   VoLTE; that slot is switched to the generic GSMA IR.51/IR.92 profile, like the other
 *   devices' ir51_ir92_ims fallback (Wi-Fi calling still only runs if turned on in Settings)
 * - forcing: one profile for every slot with a SIM, picked in Modem config
 * Selecting and activating a profile restarts the modem, not the phone.
 */
public final class QcomModem {

    private static final String TAG = "XperiaPartsQcomModem";
    private static final String HOOK = "com.qualcomm.qcrilhook.QcRilHook";
    private static final String CALLBACK = "com.qualcomm.qcrilhook.QcRilHookCallback";

    /** The fallback for SIMs the modem has no profile for. */
    static final String FALLBACK = "mcfg_sw/generic/TEST/IR51_92/VLVW/TEST/mcfg_sw.mbn";
    /** What the modem picks for SIMs it has no profile for: no VoLTE in either. */
    private static final Set<String> UNMATCHED = new HashSet<>(Arrays.asList(
            "mcfg_sw/generic/common/ROW/Commercial/mcfg_sw.mbn",
            "mcfg_sw/generic/common/Default/Default/mcfg_sw.mbn"));
    private static final int MBN_TYPE_SW = 0;
    /** Last read active profile path per slot, for the notification (cleared at boot). */
    private static final String ACTIVE_PROP = "sys.xperiaparts.modem_active_";
    /** Profile path last applied per slot this boot, so a profile that won't stick isn't retried. */
    private static final String TRIED_PROP = "sys.xperiaparts.modem_tried_";
    /**
     * The profile the modem picked itself for the SIM in a slot, "<ICCID> <path>": deactivating
     * a profile doesn't make the modem pick again (it only does on a new SIM), so going back to
     * automatic selects this one.
     */
    private static final String AUTO_PROP = "persist.sys.xperiaparts.modem_auto_";

    private static final ExecutorService sWorker = Executors.newSingleThreadExecutor();

    private QcomModem() {}

    public static boolean isSupported() {
        return "qcom".equals(SystemProperties.get("ro.vendor.xperiaparts.modem", ""));
    }

    /**
     * Connects to the RIL, runs work on a worker thread once the hook is ready, then calls back
     * on the main thread with its result (or fallback if the hook can't be reached). Calls back
     * once.
     */
    private static <T> void withHook(Context context, BiFunction<Class<?>, Object, T> work,
            T fallback, Consumer<T> done) {
        final Context app = context.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        try {
            final Class<?> hookClass = Class.forName(HOOK);
            final Class<?> callbackClass = Class.forName(CALLBACK);
            final Object[] hook = new Object[1];
            final Object callback = Proxy.newProxyInstance(callbackClass.getClassLoader(),
                    new Class<?>[] { callbackClass }, (proxy, method, args) -> {
                        if ("onQcRilHookReady".equals(method.getName())) {
                            sWorker.execute(() -> {
                                T result = fallback;
                                try {
                                    result = work.apply(hookClass, hook[0]);
                                } catch (RuntimeException e) {
                                    Log.e(TAG, "QcRilHook call failed", e);
                                }
                                dispose(hookClass, hook[0]);
                                final T r = result;
                                main.post(() -> done.accept(r));
                            });
                        } else if ("onQcRilHookDisconnected".equals(method.getName())) {
                            Log.w(TAG, "QcRilHook disconnected");
                        }
                        return null;
                    });
            final Constructor<?> ctor = hookClass.getConstructor(Context.class, callbackClass);
            hook[0] = ctor.newInstance(app, callback);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.e(TAG, "QcRilHook unavailable", e);
            main.post(() -> done.accept(fallback));
        }
    }

    /** Reads each slot's active profile and calls back on the main thread with the status text. */
    public static void readStatus(Context context, Consumer<String> done) {
        final Context app = context.getApplicationContext();
        withHook(app, (hookClass, hook) -> query(app, hookClass, hook),
                app.getString(R.string.modem_status_unavailable), done);
    }

    /**
     * Applies the forced profile, or the IR.51/IR.92 fallback where the modem picked a profile
     * without VoLTE, to every slot with a SIM. Each profile is tried once per boot per slot, so a
     * profile the modem won't keep can't restart it over and over. done runs on the main thread.
     */
    public static void enforce(Context context, Runnable done) {
        final Context app = context.getApplicationContext();
        withHook(app, (hookClass, hook) -> {
            final int slots = Math.max(1, app.getSystemService(TelephonyManager.class).getPhoneCount());
            for (int slot = 0; slot < slots; slot++) {
                if (SimStatus.unavailable(app, slot) != null)
                    continue;
                final String active = activePath(hookClass, hook, slot);
                if (active == null)
                    continue; // couldn't read it
                rememberAuto(app, slot, active);
                final String wanted = McfgModem.isForced() ? McfgModem.forcedId()
                        : (active.isEmpty() || UNMATCHED.contains(active) ? FALLBACK : active);
                if (wanted.isEmpty() || wanted.equals(active))
                    continue;
                if (wanted.equals(SystemProperties.get(TRIED_PROP + slot, ""))) {
                    Log.w(TAG, "Slot " + slot + ": " + McfgModem.label(wanted)
                            + " didn't stick, keeping " + McfgModem.label(active));
                    continue;
                }
                SystemProperties.set(TRIED_PROP + slot, wanted);
                Log.i(TAG, "Slot " + slot + ": " + McfgModem.label(active) + " -> "
                        + McfgModem.label(wanted) + (McfgModem.isForced() ? " (forced)"
                        : " (no VoLTE profile for this SIM, generic IR.51/IR.92)"));
                select(hookClass, hook, wanted, slot);
            }
            return null;
        }, null, r -> {
            if (done != null)
                done.run();
        });
    }

    /**
     * A new choice in Modem config: allow one more try on every slot, then apply it. Back to
     * automatic, each slot gets the profile the modem had picked itself for its SIM (then the
     * fallback applies as usual); without one on record the current profile stays until the
     * SIM changes.
     */
    public static void applyNow(Context context, Runnable done) {
        final Context app = context.getApplicationContext();
        final int slots = Math.max(1, app.getSystemService(TelephonyManager.class).getPhoneCount());
        for (int slot = 0; slot < slots; slot++)
            SystemProperties.set(TRIED_PROP + slot, "");
        if (McfgModem.isForced()) {
            enforce(app, done);
            return;
        }
        withHook(app, (hookClass, hook) -> {
            for (int slot = 0; slot < slots; slot++) {
                if (SimStatus.unavailable(app, slot) != null)
                    continue;
                final String auto = rememberedAuto(app, slot);
                final String active = activePath(hookClass, hook, slot);
                if (auto.isEmpty()) {
                    Log.w(TAG, "Slot " + slot + ": the modem's own choice for this SIM isn't known,"
                            + " keeping " + McfgModem.label(active) + " until the SIM changes");
                } else if (!auto.equals(active)) {
                    Log.i(TAG, "Slot " + slot + ": back to automatic, " + McfgModem.label(active)
                            + " -> " + McfgModem.label(auto));
                    SystemProperties.set(TRIED_PROP + slot, auto);
                    select(hookClass, hook, auto, slot);
                }
            }
            return null;
        }, null, r -> {
            if (done != null)
                done.run();
        });
    }

    /** Records what the modem picked itself (automatic mode, before any fallback of ours). */
    private static void rememberAuto(Context context, int slot, String active) {
        if (McfgModem.isForced() || active == null || active.isEmpty()
                || active.equals(SystemProperties.get(TRIED_PROP + slot, "")))
            return;
        final String iccid = iccid(context, slot);
        if (!iccid.isEmpty() && !(iccid + " " + active).equals(SystemProperties.get(AUTO_PROP + slot, "")))
            SystemProperties.set(AUTO_PROP + slot, iccid + " " + active);
    }

    /** The modem's own choice for the SIM now in the slot, "" if not on record. */
    private static String rememberedAuto(Context context, int slot) {
        final String iccid = iccid(context, slot);
        final String value = SystemProperties.get(AUTO_PROP + slot, "");
        return !iccid.isEmpty() && value.startsWith(iccid + " ")
                ? value.substring(iccid.length() + 1) : "";
    }

    private static String iccid(Context context, int slot) {
        final SubscriptionInfo info = context.getSystemService(SubscriptionManager.class)
                .getActiveSubscriptionInfoForSimSlotIndex(slot);
        return info != null && info.getIccId() != null ? info.getIccId() : "";
    }

    private static boolean select(Class<?> hookClass, Object hook, String path, int slot) {
        final String id = idFor(path);
        if (id == null) {
            Log.e(TAG, "No config ID for " + path);
            return false;
        }
        try {
            // Both take a SIM bitmask (1 = slot 0, 2 = slot 1), unlike qcRilGetConfig's slot index
            final boolean selected = (Boolean) hookClass.getMethod("qcRilSelectConfig",
                    String.class, int.class, int.class).invoke(hook, id, 1 << slot, MBN_TYPE_SW);
            // Select returns once the RIL has queued it; the modem confirms later, and activating
            // before that fails. Give it a moment, then retry for a few seconds.
            boolean activated = false;
            final Method activate = hookClass.getMethod("qcRilActivateConfig", int.class, int.class);
            for (int attempt = 0; selected && !activated && attempt < 5; attempt++) {
                SystemClock.sleep(attempt == 0 ? 1000 : 2000);
                activated = (Boolean) activate.invoke(hook, 1 << slot, MBN_TYPE_SW);
            }
            if (!activated)
                Log.e(TAG, "Slot " + slot + ": couldn't " + (selected ? "activate " : "select ")
                        + McfgModem.label(path));
            return activated;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.e(TAG, "Selecting " + path + " failed for slot " + slot, e);
            return false;
        }
    }

    /** Every profile in the device's table, for Modem config. Id = profile path. */
    public static List<Modem.Profile> profiles() {
        final List<Modem.Profile> profiles = new ArrayList<>();
        for (String path : table().values()) {
            String label = McfgModem.label(path);
            if (path.equals(FALLBACK))
                label += " (generic VoLTE)";
            profiles.add(new Modem.Profile(path, label));
        }
        profiles.sort((a, b) -> a.label.compareTo(b.label));
        return profiles;
    }

    /** The active profile for a slot as last read from the RIL, "" if not known yet. */
    public static String active(int slot) {
        return McfgModem.label(SystemProperties.get(ACTIVE_PROP + slot, ""));
    }

    /** The selection line: forced, or automatic with the fallback. */
    static String selection(Context context) {
        return McfgModem.isForced()
                ? context.getString(R.string.modem_status_forced,
                        McfgModem.label(McfgModem.forcedId()))
                : context.getString(R.string.modem_status_qcom_auto);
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
                selection(context));
    }

    /** The active profile for a slot, for the status text. */
    private static String profile(Context context, Class<?> hookClass, Object hook, int slot) {
        final String path = activePath(hookClass, hook, slot);
        if (path == null)
            return context.getString(R.string.modem_status_unavailable);
        rememberAuto(context, slot, path);
        if (path.isEmpty())
            return context.getString(R.string.modem_status_none);
        return path.startsWith("mcfg_sw/") ? McfgModem.label(path) : path;
    }

    /**
     * The active profile path for a slot: "" for none, null if the RIL can't be asked. The RIL
     * reports it by config ID: the 20-byte SHA-1 of the profile's mcfg_sw.mbn, as a Latin-1
     * string (its meta info query fails on this modem). The device ships a table of those hashes
     * (ro.vendor.xperiaparts.modem.ids, "<sha1> <path>" lines); unknown IDs come back in hex.
     * Also remembered for the notification.
     */
    private static String activePath(Class<?> hookClass, Object hook, int slot) {
        try {
            final String id = (String) hookClass.getMethod("qcRilGetConfig", int.class)
                    .invoke(hook, slot);
            String path = "";
            if (id != null && !id.isEmpty()) {
                final String hex = toHex(id);
                path = table().getOrDefault(hex, hex);
            }
            SystemProperties.set(ACTIVE_PROP + slot, path);
            return path;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.e(TAG, "qcRilGetConfig failed for slot " + slot, e);
            return null;
        }
    }

    private static String toHex(String latin1) {
        final StringBuilder hex = new StringBuilder();
        for (byte b : latin1.getBytes(StandardCharsets.ISO_8859_1))
            hex.append(String.format("%02x", b & 0xff));
        return hex.toString();
    }

    /** The config ID (Latin-1 SHA-1) for a profile path, null if it isn't in the table. */
    private static String idFor(String path) {
        for (Map.Entry<String, String> e : table().entrySet()) {
            if (e.getValue().equals(path)) {
                final byte[] raw = new byte[e.getKey().length() / 2];
                for (int i = 0; i < raw.length; i++)
                    raw[i] = (byte) Integer.parseInt(e.getKey().substring(2 * i, 2 * i + 2), 16);
                return new String(raw, StandardCharsets.ISO_8859_1);
            }
        }
        return null;
    }

    /** The device's config ID table: lowercase hex SHA-1 -> profile path. */
    private static Map<String, String> table() {
        final Map<String, String> table = new LinkedHashMap<>();
        final String file = SystemProperties.get("ro.vendor.xperiaparts.modem.ids", "");
        if (file.isEmpty())
            return table;
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                final int space = line.indexOf(' ');
                if (space == 40)
                    table.put(line.substring(0, space), line.substring(space + 1).trim());
            }
        } catch (IOException e) {
            Log.w(TAG, "Can't read " + file, e);
        }
        return table;
    }

    private static void dispose(Class<?> hookClass, Object hook) {
        try {
            hookClass.getMethod("dispose").invoke(hook);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(TAG, "dispose failed", e);
        }
    }
}
