package com.sonymobile.customizationselector;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;
import android.text.TextUtils;

/**
 * Applies the modem config picked in XperiaParts (its picker is the one on every device).
 * Extra "modem": a file in ModemSwitcher.MODEM_FS_PATH to force, or "" for the SIM's automatic
 * choice. Writes it for the switcher and restarts so the modem loads it; does nothing if it's
 * already active. Only senders holding REBOOT (XperiaParts, as system) can send this.
 */
public class ModemCommandReceiver extends BroadcastReceiver {
    private static final String TAG = "ModemCommandReceiver";

    public static final String ACTION_SET_MODEM =
            "com.sonymobile.customizationselector.action.SET_MODEM";
    private static final String EXTRA_MODEM = "modem";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || !ACTION_SET_MODEM.equals(intent.getAction()))
            return;

        String modem = intent.getStringExtra(EXTRA_MODEM);
        if (TextUtils.isEmpty(modem))
            modem = Configurator.getPreferences(context).getString(EventReceiver.AUTO_MODEM_PREF, "");
        if (TextUtils.isEmpty(modem) || modem.contains("/")) {
            CSLog.e(TAG, "No modem to apply: " + modem);
            return;
        }

        final String path = ModemSwitcher.MODEM_FS_PATH + modem;
        try {
            if (path.equals(ModemSwitcher.getCurrentModemConfig())) {
                CSLog.d(TAG, modem + " is already active");
                EventReceiver.publishStatus(context);
                return;
            }
        } catch (Exception e) {
            CSLog.e(TAG, "Couldn't read the current modem", e);
        }

        CSLog.d(TAG, "Applying " + modem + " from XperiaParts");
        if (new ModemSwitcher().setModemConfiguration(path)) {
            context.getSystemService(PowerManager.class)
                    .reboot(context.getString(R.string.reboot_reason_modem_debug));
        } else {
            CSLog.e(TAG, "Couldn't apply " + modem);
        }
    }
}
