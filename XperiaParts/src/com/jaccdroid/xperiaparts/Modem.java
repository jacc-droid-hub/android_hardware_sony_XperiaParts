/*
 * Copyright (c) 2026, The LineageOS Project
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 */

package com.jaccdroid.xperiaparts;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;
import android.provider.Settings;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The Modem section, picker and notification, the same on every device. The backends only
 * supply facts and apply a choice:
 * - CS: Sony's tar.mbn switcher, driven by CustomizationSelector (yoshino, nile)
 * - MCFG: the MCFG switcher, driven by XperiaParts (tama)
 * - QCOM: the modem picks its profile itself; XperiaParts falls back to IR.51/IR.92 or forces
 *   one through Qualcomm's RIL hook (edo)
 */
public final class Modem {

    public enum Type { NONE, CS, MCFG, QCOM }

    public static final class Profile {
        public final String id;
        public final String label;

        Profile(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    private static final String CHANNEL_ID = "sony_modem";
    private static final int NOTIFICATION_ID = 100; // + slot

    private Modem() {}

    public static Type type(Context context) {
        if (McfgModem.isSupported())
            return Type.MCFG;
        if (QcomModem.isSupported())
            return Type.QCOM;
        if (Features.hasCustomizationSelector(context))
            return Type.CS;
        return Type.NONE;
    }

    /** Whether a config can be picked (and so whether there's a notification to show). */
    public static boolean canSelect(Context context) {
        final Type type = type(context);
        return type != Type.NONE;
    }

    public static List<Profile> profiles(Context context) {
        if (type(context) == Type.CS)
            return CsModem.profiles();
        if (type(context) == Type.QCOM)
            return QcomModem.profiles();
        final List<Profile> profiles = new ArrayList<>();
        for (McfgModem.Profile p : McfgModem.profiles())
            profiles.add(new Profile(p.id, p.label() + " (" + p.id + ")"));
        return profiles;
    }

    /** The active config for a slot, "" if none. One config for both slots on CS devices. */
    public static String active(Context context, int slot) {
        switch (type(context)) {
            case CS:
                return CsModem.active(context);
            case QCOM:
                return QcomModem.active(slot);
            default:
                return McfgModem.label(McfgModem.activeProfile(slot));
        }
    }

    public static boolean isForced(Context context) {
        return type(context) == Type.CS ? !CsModem.forced(context).isEmpty()
                : McfgModem.isForced();
    }

    public static String forcedLabel(Context context) {
        switch (type(context)) {
            case CS:
                return CsModem.label(CsModem.forced(context));
            case QCOM:
                return McfgModem.label(McfgModem.forcedId());
            default:
                return McfgModem.forcedId();
        }
    }

    /** "automatic, from the SIM" or "forced to X". */
    public static String selection(Context context) {
        if (type(context) == Type.QCOM)
            return QcomModem.selection(context);
        return isForced(context)
                ? context.getString(R.string.modem_status_forced, forcedLabel(context))
                : context.getString(R.string.modem_status_auto);
    }

    /** Modem status: active profile, SIM config, selection. Calls back on the main thread. */
    public static void readStatus(Context context, Consumer<String> done) {
        switch (type(context)) {
            case MCFG:
                done.accept(McfgModem.statusText(context));
                return;
            case QCOM:
                QcomModem.readStatus(context, done);
                return;
            case CS:
                final String active = CsModem.active(context);
                final String unavailable = SimStatus.unavailable(context, 0);
                final String sim = unavailable != null ? unavailable : simLabel(context, 0);
                done.accept(context.getString(R.string.modem_status_summary,
                        active.isEmpty() ? context.getString(R.string.modem_status_none) : active,
                        sim.isEmpty() ? context.getString(R.string.modem_status_none) : sim,
                        selection(context)));
                return;
            default:
                done.accept("");
        }
    }

    /** The SIM's MCC-MNC ("310-260"), "" if unknown. */
    static String mccMnc(Context context, int slot) {
        final SubscriptionInfo info = context.getSystemService(SubscriptionManager.class)
                .getActiveSubscriptionInfoForSimSlotIndex(slot);
        return info != null && info.getMccString() != null && info.getMncString() != null
                ? info.getMccString() + "-" + info.getMncString() : "";
    }

    /**
     * The SIM line everywhere: the config id the switcher matched (CustomizationSelector's on CS
     * devices, ModemConfig's on MCFG ones) plus the MCC-MNC, e.g. "S264.6 (310-240)", or just
     * the MCC-MNC when there's no id (a SIM without a config, or edo).
     */
    static String simLabel(Context context, int slot) {
        final Type type = type(context);
        final String id = type == Type.CS ? CsModem.simConfig()
                : type == Type.MCFG && slot == 0 ? McfgModem.simConfigId() : "";
        final String mccMnc = mccMnc(context, slot);
        if (id.isEmpty())
            return mccMnc;
        return mccMnc.isEmpty() ? id : id + " (" + mccMnc + ")";
    }

    public static String configSummary(Context context) {
        return context.getString(R.string.modem_config_summary, isForced(context)
                ? forcedLabel(context) : context.getString(R.string.modem_config_auto));
    }

    /**
     * Forces a profile, or automatic selection for null, and restarts the phone so the modem
     * loads it (CustomizationSelector restarts it itself on CS devices). On QCOM devices the
     * RIL switches the profile and only the modem restarts.
     */
    public static void apply(Context context, String id) {
        if (type(context) == Type.CS) {
            CsModem.apply(context, id);
            return;
        }
        if (id == null)
            McfgModem.setAutomatic();
        else
            McfgModem.force(id);
        if (type(context) == Type.QCOM) {
            QcomModem.applyNow(context, () -> notifyStatus(context));
            return;
        }
        context.getSystemService(PowerManager.class).reboot(null);
    }

    public static boolean isNotificationEnabled(Context context) {
        return Settings.System.getInt(context.getContentResolver(),
                Constants.CS_NOTIFICATION, 1) == 1;
    }

    public static void setNotificationEnabled(Context context, boolean enabled) {
        Settings.System.putInt(context.getContentResolver(), Constants.CS_NOTIFICATION,
                enabled ? 1 : 0);
        notifyStatus(context);
    }

    /**
     * The modem config notification: one per slot titled "Slot N", "Applied: <config>" and the
     * SIM line. Posted at boot and on SIM, airplane mode and switcher changes while turned on.
     */
    /** Extras that make the notification header show name instead of "XperiaParts". */
    static android.os.Bundle appName(String name) {
        final android.os.Bundle extras = new android.os.Bundle();
        extras.putString("android.substName", name); // Notification.EXTRA_SUBSTITUTE_APP_NAME
        return extras;
    }

    public static void notifyStatus(Context context) {
        if (!canSelect(context))
            return;
        final NotificationManager nm = context.getSystemService(NotificationManager.class);
        final boolean cs = type(context) == Type.CS;
        final int slots = cs ? 1
                : Math.max(1, context.getSystemService(TelephonyManager.class).getPhoneCount());
        if (!isNotificationEnabled(context)) {
            for (int slot = 0; slot < slots; slot++)
                nm.cancel(NOTIFICATION_ID + slot);
            return;
        }
        nm.deleteNotificationChannel("modem_status"); // the old channel
        final NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                context.getString(R.string.modem_channel), NotificationManager.IMPORTANCE_LOW);
        channel.setSound(null, null);
        channel.enableVibration(false);
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);

        final PendingIntent open = PendingIntent.getActivity(context, 0,
                new Intent(context, DeviceSettingsActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        for (int slot = 0; slot < slots; slot++) {
            final String active = active(context, slot);
            final String applied = context.getString(R.string.modem_notification_applied,
                    active.isEmpty() ? context.getString(R.string.modem_status_none) : active);
            String sim = SimStatus.unavailable(context, slot);
            if (sim == null) {
                sim = simLabel(context, slot);
                if (sim.isEmpty())
                    sim = context.getString(R.string.modem_status_sim_present);
            }
            nm.notify(NOTIFICATION_ID + slot, new Notification.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_sim_card_filled)
                    .setContentTitle(context.getString(R.string.modem_notification_slot, slot))
                    .setContentText(applied)
                    .setStyle(new Notification.BigTextStyle().bigText(applied + "\n"
                            + context.getString(R.string.modem_notification_sim, sim)))
                    .setContentIntent(open)
                    .addExtras(appName(context.getString(R.string.modem_channel)))
                    .setShowWhen(false)
                    .build());
        }
    }
}
