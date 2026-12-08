package com.jaccdroid.xperiaparts;

import android.content.Context;
import android.provider.Settings;
import android.telephony.TelephonyManager;

/**
 * Why a SIM slot can't be read, for the modem status (same wording on every device):
 * "unknown (radio off)" in airplane mode or while the modem reports no SIM state yet,
 * "not ready" when the card is there but its subscription isn't usable,
 * "none (no SIM)" when the slot is empty. Null when there is a SIM to show.
 */
public final class SimStatus {

    private SimStatus() {}

    public static boolean isRadioOff(Context context) {
        return Settings.Global.getInt(context.getContentResolver(),
                Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
    }

    public static String unavailable(Context context, int slot) {
        if (isRadioOff(context))
            return context.getString(R.string.modem_status_radio_off);
        switch (context.getSystemService(TelephonyManager.class).getSimState(slot)) {
            case TelephonyManager.SIM_STATE_ABSENT:
                return context.getString(R.string.modem_status_no_sim);
            case TelephonyManager.SIM_STATE_UNKNOWN:
                return context.getString(R.string.modem_status_radio_off);
            case TelephonyManager.SIM_STATE_NOT_READY:
                // Radio on, card there, but its subscription isn't usable (e.g. an inactive line)
                return context.getString(R.string.modem_status_not_ready);
            default:
                return null;
        }
    }
}
