package com.sonymobile.customizationselector;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.SystemProperties;
import android.provider.Settings;
import android.telephony.CarrierConfigManager;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import androidx.core.app.NotificationCompat;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

public class EventReceiver extends BroadcastReceiver {
    private static final String TAG = "EventReceiver";

    public static final String CS_NOTIFICATION = "cs_notification";
    public static final String SUBID_KEY = "event_subID";

    private static final String CHANNEL_ID = "Sony Modem";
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

        if (!CommonUtil.isIMSEnabledBySetting(context)) {
            CSLog.d(TAG, "IMS disabled, not parsing");
            if (!CommonUtil.isModemDefault(readModemFile()[1])) {
                CSLog.d(TAG, "Modem not default but IMS turned off as per settings.");
                new ImsSwitcher(context).switchOffIMS();
            }
            return;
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
            // SIM inserted, removed or radio toggled: keep the notification's SIM line current
            notifyStatus(context);
        } else if (Intent.ACTION_AIRPLANE_MODE_CHANGED.equals(action)) {
            // Radio on/off doesn't change the carrier config here, so refresh the SIM line directly
            notifyStatus(context);
        } else if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            if (CommonUtil.isDualSim(context))
                DSDataSubContentJob.scheduleJob(context);
            notifyStatus(context);
        }
    }

    private void notifyStatus(Context context) {
        String[] status = readModemFile();

        NotificationManager manager = context.getSystemService(NotificationManager.class);
        createChannel(manager);

        if (Settings.System.getInt(context.getContentResolver(), CS_NOTIFICATION, 0) == 1) {
            manager.notify(1, new NotificationCompat.Builder(context, CHANNEL_ID)
                    .setContentTitle(CHANNEL_ID)
                    .setContentText(summary(status))
                    .setSmallIcon(R.drawable.ic_baseline_sim_card_24)
                    .setOngoing(false)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setSound(null)
                    .setStyle(new NotificationCompat.BigTextStyle()
                            .bigText("Status: " + status[0] + "\nConfig: " + status[1] +
                                    "\nSIM: " + simText(context) +
                                    "\nCust ID: " + SystemProperties.get(Configurator.PROP_TA_AC_VERSION, "N/A")))
                    .setColorized(true)
                    .addAction(R.drawable.ic_baseline_sim_card_24,
                               "Disable Notification",
                               PendingIntent.getBroadcast(context, 1, new Intent(context, NotificationReceiver.class), PendingIntent.FLAG_UPDATE_CURRENT))
                    .build());
        }
    }

    private void createChannel(NotificationManager manager) {
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, CHANNEL_ID, NotificationManager.IMPORTANCE_HIGH);
        channel.setLightColor(Color.WHITE);
        channel.setSound(null, null);
        channel.enableVibration(false);

        manager.createNotificationChannel(channel);
    }

    /** Same wording as XperiaParts: why the SIM can't be read, or its MCC-MNC. */
    private static String simText(Context context) {
        if (Settings.Global.getInt(context.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0)
            return "unknown (radio off)";
        TelephonyManager tm = context.getSystemService(TelephonyManager.class);
        // Slot 0 directly: the default data SIM isn't assigned yet when the SIM has just loaded
        switch (tm.getSimState(0)) {
            case TelephonyManager.SIM_STATE_ABSENT:
                return "none (no SIM)";
            case TelephonyManager.SIM_STATE_UNKNOWN:
            case TelephonyManager.SIM_STATE_NOT_READY:
                return "unknown (radio off)";
            default:
                String op = tm.getSimOperator();
                return op == null || op.length() < 5 ? "present"
                        : op.substring(0, 3) + "-" + op.substring(3);
        }
    }

    private static String summary(String[] status) {
        if ("N/A".equals(status[0]))
            return "No config applied yet (chosen once a SIM is in)";
        String result = String.valueOf(ModemSwitcher.UA_MODEM_SWITCHER_STATUS_SUCCESS).equals(status[0])
                ? "Applied: " : "Failed: ";
        return result + status[1];
    }

    private String[] readModemFile() {
        String[] stat = {"N/A", "N/A"};
        ModemSwitcher.ModemStatusContent data = ModemSwitcher.readModemStatusFile();
        if (data != null)
            stat = new String[]{data.success, data.currentModem};
        return stat;
    }
}
