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
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemProperties;
import android.os.storage.StorageEventListener;
import android.os.storage.StorageManager;
import android.os.storage.VolumeInfo;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

/**
 * USB mass storage for the SD card: unmounts it, hands its block device to the USB gadget
 * (init.xperiaparts.rc builds the mass storage config) and shows a notification while shared.
 * Stopping, or unplugging the cable, restores the previous USB mode and remounts the card.
 */
public class UsbMassStorage extends Service {

    private static final String TAG = "XperiaPartsUms";
    private static final String CHANNEL_ID = "usb_mass_storage";
    private static final int NOTIFICATION_ID = 3;
    static final String ACTION_START = "com.jaccdroid.xperiaparts.action.UMS_START";
    static final String ACTION_STOP = "com.jaccdroid.xperiaparts.action.UMS_STOP";

    private static final String PROP_MODE = "sys.xperiaparts.ums";
    private static final String PROP_FILE = "sys.xperiaparts.ums.file";
    private static final String PROP_PREV = "sys.xperiaparts.ums.prev";

    private String mVolumeId;
    private boolean mWatching;
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private final BroadcastReceiver mUsbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!intent.getBooleanExtra(UsbManager.USB_CONNECTED, true))
                stop();
        }
    };

    /** Sharing, by the gadget's real state (survives our process being restarted). */
    static boolean isActive() {
        final String mode = SystemProperties.get(PROP_MODE, "0");
        return "1".equals(mode) || "2".equals(mode);
    }

    // Android's storage service remounts unmounted volumes when it resets (unlock, restarts):
    // while the card is shared, unmount it again at once so only the computer has it
    private final StorageEventListener mVolumeListener = new StorageEventListener() {
        @Override
        public void onVolumeStateChanged(VolumeInfo vol, int oldState, int newState) {
            if (isActive() && newState == VolumeInfo.STATE_MOUNTED && vol.getDisk() != null
                    && vol.getDisk().isSd()) {
                Log.w(TAG, vol.getId() + " got mounted while shared, unmounting it again");
                final StorageManager sm = getSystemService(StorageManager.class);
                new Thread(() -> sm.unmount(vol.getId()), TAG).start();
            }
        }
    };

    private void watch() {
        if (mWatching) return;
        mWatching = true;
        registerReceiver(mUsbReceiver, new IntentFilter(UsbManager.ACTION_USB_STATE));
        getSystemService(StorageManager.class).registerListener(mVolumeListener);
    }

    private void unwatch() {
        if (!mWatching) return;
        mWatching = false;
        try {
            unregisterReceiver(mUsbReceiver);
        } catch (IllegalArgumentException e) {
            // not registered
        }
        getSystemService(StorageManager.class).unregisterListener(mVolumeListener);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // Restarted while sharing (our process died): keep the notification and the watchers
        if (isActive()) {
            startForeground(NOTIFICATION_ID, buildNotification());
            watch();
        }
    }

    /** The SD card's public volume (mounted or not), or null if there's no card. */
    static VolumeInfo findSdVolume(Context context) {
        final StorageManager sm = context.getSystemService(StorageManager.class);
        for (VolumeInfo vol : sm.getVolumes()) {
            if (vol.getType() == VolumeInfo.TYPE_PUBLIC && vol.getDisk() != null
                    && vol.getDisk().isSd())
                return vol;
        }
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stop();
        } else if (intent != null && ACTION_START.equals(intent.getAction()) && !isActive()) {
            start();
        } else if (!isActive()) {
            stopSelf();
        }
        return START_STICKY;
    }

    private void start() {
        // Foreground first: started with startForegroundService, stopping without it crashes
        startForeground(NOTIFICATION_ID, buildNotification());
        final VolumeInfo vol = findSdVolume(this);
        if (vol == null) {
            Toast.makeText(this, R.string.usb_mass_storage_no_card, Toast.LENGTH_LONG).show();
            stopForeground(true);
            stopSelf();
            return;
        }
        mVolumeId = vol.getId();
        watch();
        final StorageManager sm = getSystemService(StorageManager.class);
        new Thread(() -> {
            try {
                if (vol.getState() == VolumeInfo.STATE_MOUNTED)
                    sm.unmount(mVolumeId);
            } catch (RuntimeException e) {
                Log.e(TAG, "Couldn't unmount " + mVolumeId, e);
            }
            final String prev = SystemProperties.get("sys.usb.config", "");
            final boolean adb = Settings.Global.getInt(getContentResolver(),
                    Settings.Global.ADB_ENABLED, 0) == 1;
            SystemProperties.set(PROP_PREV, prev.isEmpty() ? "none" : prev);
            // The whole card (partition table included), like classic USB mass storage
            SystemProperties.set(PROP_FILE, "/dev/block/vold/" + vol.getDiskId());
            SystemProperties.set(PROP_MODE, adb ? "2" : "1");
            Log.i(TAG, "Sharing " + mVolumeId + " over USB (was " + prev + ")");
        }, TAG).start();
    }

    private void stop() {
        // Always detach, whatever this process remembers
        unwatch();
        final StorageManager sm = getSystemService(StorageManager.class);
        new Thread(() -> {
            SystemProperties.set(PROP_MODE, "0");
            final VolumeInfo vol = findSdVolume(this);
            final String volumeId = vol != null && vol.getState() != VolumeInfo.STATE_MOUNTED
                    ? vol.getId() : null;
            // Give init a moment to detach the card from the gadget before vold mounts it
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                // ignore
            }
            try {
                if (volumeId != null)
                    sm.mount(volumeId);
            } catch (RuntimeException e) {
                Log.e(TAG, "Couldn't mount " + volumeId, e);
            }
            Log.i(TAG, "Stopped sharing " + volumeId);
            mHandler.post(() -> {
                stopForeground(true);
                stopSelf();
            });
        }, TAG).start();
    }

    private Notification buildNotification() {
        final NotificationManager nm = getSystemService(NotificationManager.class);
        final NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                getString(R.string.usb_mass_storage), NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);
        final PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, UsbMassStorage.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(com.android.internal.R.drawable.stat_sys_data_usb)
                .setContentTitle(getString(R.string.usb_mass_storage_active))
                .setContentText(getString(R.string.usb_mass_storage_active_text))
                .addAction(new Notification.Action.Builder(null,
                        getString(R.string.usb_mass_storage_stop), stop).build())
                .addExtras(Modem.appName(getString(R.string.usb_mass_storage)))
                .setOngoing(true)
                .setShowWhen(false)
                .build();
    }

    @Override
    public void onDestroy() {
        unwatch();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
