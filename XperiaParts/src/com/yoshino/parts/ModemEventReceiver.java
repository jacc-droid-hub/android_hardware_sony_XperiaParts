package com.yoshino.parts;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Keeps the MCFG "Sony Modem" notification current on SIM and airplane mode changes. */
public class ModemEventReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context != null)
            McfgModem.notifyStatus(context);
    }
}
