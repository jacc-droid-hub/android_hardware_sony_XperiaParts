package com.jaccdroid.xperiaparts;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Keeps the MCFG "Sony Modem" notification current on SIM and airplane mode changes. */
/** Keeps the modem config notification current: SIM, airplane mode and switcher changes. */
public class ModemEventReceiver extends BroadcastReceiver {

    // Sent by CustomizationSelector after it publishes what the switcher applied
    public static final String ACTION_MODEM_STATUS_CHANGED =
            "com.jaccdroid.xperiaparts.action.MODEM_STATUS_CHANGED";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context != null)
            Modem.notifyStatus(context);
    }
}
