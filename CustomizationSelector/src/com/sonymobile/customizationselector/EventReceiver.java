package com.sonymobile.customizationselector;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.telephony.CarrierConfigManager;
import android.telephony.SubscriptionManager;


public class EventReceiver extends BroadcastReceiver {
    private static final String TAG = "EventReceiver";

    public static final String SUBID_KEY = "event_subID";

    // Read by XperiaParts (CsModem)
    public static final String MODEM_STATUS = "cs_modem_status";
    public static final String MODEM_FORCED = "cs_modem_forced";
    public static final String AUTO_MODEM_PREF = "autoModem";
    private static final String XPERIAPARTS_PACKAGE = "com.jaccdroid.xperiaparts";
    private static final String ACTION_MODEM_STATUS_CHANGED = "com.jaccdroid.xperiaparts.action.MODEM_STATUS_CHANGED";

    private static final String OLD_CHANNEL_ID = "sony_modem";
    private static final int OLD_NOTIFICATION_ID = 1;
    private static final String SUBSCRIPTION_KEY = "subscription"; // PhoneConstants.SUBSCRIPTION_KEY (internal)

    private int getSubId(Context context, Intent intent) {
        int subId = intent.getIntExtra(SUBSCRIPTION_KEY, SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        CSLog.d(TAG, "Event received for subscription: " + subId);
        if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && CommonUtil.isMandatorySimParamsAvailable(context, subId))
            return subId;
        else
            return SubscriptionManager.INVALID_SUBSCRIPTION_ID;
    }

    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            CSLog.e(TAG, "Context or Intent is null");
            return;
        }

        int subID = getSubId(context, intent);
        if (subID != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            CSLog.d(TAG, "Saving sub ID for later");
            Configurator.getPreferences(context).edit().putInt(SUBID_KEY, subID).apply();
        }

        String action = intent.getAction();
        if (CarrierConfigManager.ACTION_CARRIER_CONFIG_CHANGED.equals(action)) {
            CSLog.d(TAG, "Carrier config changed received");

            if (CommonUtil.isDefaultDataSlot(context, getSubId(context, intent))) {
                CSLog.d(TAG, "Default data SIM loaded");
                Intent service = new Intent(context, CustomizationSelectorService.class)
                    .setAction(CustomizationSelectorService.EVALUATE_ACTION);
                context.startService(service);
            }
            // SIM inserted, removed or radio toggled: XperiaParts refreshes its status
            publishStatus(context);
        } else if (Intent.ACTION_AIRPLANE_MODE_CHANGED.equals(action)) {
            publishStatus(context);
        } else if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            if (CommonUtil.isDualSim(context))
                DSDataSubContentJob.scheduleJob(context);
            publishStatus(context);
        }
    }

    /**
     * Publishes what the switcher applied for XperiaParts, which shows the modem status and
     * notification on every device: Settings.System cs_modem_status ("<result>,<file>"). While
     * nothing is forced, the active file is also remembered as the SIM's automatic choice, which
     * "Restore automatic selection" goes back to.
     */
    static void publishStatus(Context context) {
        String[] status = readModemFile();
        Settings.System.putString(context.getContentResolver(), MODEM_STATUS,
                status[0] + "," + status[1]);
        String forced = Settings.System.getString(context.getContentResolver(), MODEM_FORCED);
        if ((forced == null || forced.isEmpty()) && "0".equals(status[0]) && !"N/A".equals(status[1]))
            Configurator.getPreferences(context).edit().putString(AUTO_MODEM_PREF, status[1]).apply();

        // The notification moved to XperiaParts: drop this app's old one
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.cancel(OLD_NOTIFICATION_ID);
        manager.deleteNotificationChannel(OLD_CHANNEL_ID);
        manager.deleteNotificationChannel("Sony Modem");

        context.sendBroadcast(new Intent(ACTION_MODEM_STATUS_CHANGED).setPackage(XPERIAPARTS_PACKAGE));
    }

    private static String[] readModemFile() {
        String[] stat = {"N/A", "N/A"};
        ModemSwitcher.ModemStatusContent data = ModemSwitcher.readModemStatusFile();
        if (data != null)
            stat = new String[]{data.success, data.currentModem};
        return stat;
    }
}
