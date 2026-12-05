/*
 * Copyright (c) 2020, Shashank Verma (shank03) <shashank.verma2002@gmail.com>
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

package com.yoshino.parts;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemProperties;
import android.provider.Settings;

import static com.yoshino.parts.Constants.GLOVE_MODE;
import static com.yoshino.parts.Constants.GLOVE_PROP;
import static com.yoshino.parts.Constants.SMART_STAMINA_MODE;
import static com.yoshino.parts.Constants.SMART_STAMINA_PROP;
import com.yoshino.parts.QSUltraDim;

public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null)
            return;

        if (Features.hasGloveMode()) {
            boolean isGloveModeEnabled = Settings.System.getInt(context.getContentResolver(), GLOVE_MODE, 0) == 1;
            SystemProperties.set(GLOVE_PROP, Features.gloveValue(isGloveModeEnabled));
        }

        if (Features.hasSmartStamina()) {
            boolean isSmartStaminaModeEnabled = Settings.System.getInt(context.getContentResolver(), SMART_STAMINA_MODE, 0) == 1;
            SystemProperties.set(SMART_STAMINA_PROP, Features.smartStaminaValue(isSmartStaminaModeEnabled));
        }

        QSUltraDim.init(context);

        // Lift to wake (ambient display pick-up gesture) off by default. Android treats an unset
        // doze_pulse_on_pick_up as on and has no build-time default for it, so write the off
        // value once; a later choice in Settings is kept.
        if (Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.DOZE_PULSE_ON_PICK_UP) == null) {
            Settings.Secure.putInt(context.getContentResolver(),
                    Settings.Secure.DOZE_PULSE_ON_PICK_UP, 0);
        }

        McfgModem.notifyStatus(context);

        BugReport.applyPersistLogs(context);
        CrashWatchService.update(context);
        final String bootReason = SystemProperties.get("sys.boot.reason", "");
        if (BugReport.isCrashBootReason(bootReason))
            BugReport.captureAutomatically(context, "boot reason " + bootReason);
    }
}
