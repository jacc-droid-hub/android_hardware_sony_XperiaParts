package com.jaccdroid.xperiaparts;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Keeps the modem config notification current: SIM, airplane mode and switcher changes. On
 * QCOM devices it first applies the forced profile or the IR.51/IR.92 fallback (SIM loaded =
 * carrier config changed).
 */
public class ModemEventReceiver extends BroadcastReceiver {

    // Sent by CustomizationSelector after it publishes what the switcher applied
    public static final String ACTION_MODEM_STATUS_CHANGED =
            "com.jaccdroid.xperiaparts.action.MODEM_STATUS_CHANGED";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null)
            return;
        if (Modem.type(context) == Modem.Type.QCOM) {
            final PendingResult result = goAsync();
            QcomModem.enforce(context, () -> {
                Modem.notifyStatus(context);
                result.finish();
            });
            return;
        }
        Modem.notifyStatus(context);
    }
}
