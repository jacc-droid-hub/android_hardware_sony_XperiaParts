/*
 * Copyright (c) 2020, Shashank Verma (shank03) <shashank.verma2002@gmail.com>
 * Copyright (c) 2024 Alexander Grund (Flamefire)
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

import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Point;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemProperties;
import android.provider.Settings;
import android.os.RemoteException;
import android.os.UserHandle;
import android.view.Display;
import android.view.IWindowManager;
import android.view.WindowManagerGlobal;
import android.telephony.CarrierConfigManager;
import android.widget.Toast;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragment;
import androidx.preference.SwitchPreference;

import java.util.ArrayList;
import java.util.List;

import static com.yoshino.parts.Constants.*;

public class DeviceSettingsFragment extends PreferenceFragment implements Preference.OnPreferenceChangeListener {

    private Intent make_CS_ActivityIntent(String className) {
        return new Intent().setClassName(CS_PACKAGE_NAME, CS_PACKAGE_NAME + "." + className);
    }

    // Keeps the modem status current while the page is open: a SIM change updates the
    // switcher's props a moment after the broadcast, so refresh again shortly after each one
    private final Handler mHandler = new Handler();
    private final Runnable mRefreshModem = this::updateModemSummaries;
    private final BroadcastReceiver mSimReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateModemSummaries();
            mHandler.removeCallbacks(mRefreshModem);
            mHandler.postDelayed(mRefreshModem, 2000);
        }
    };
    private boolean mSimReceiverRegistered;

    @Override
    public void onResume() {
        super.onResume();
        // Repost what a missed boot (e.g. the first one after a wipe) may have skipped
        CrashWatchService.update(getContext());
        Modem.notifyStatus(getContext());
        if (Modem.type(getContext()) == Modem.Type.NONE)
            return;
        updateModemSummaries();
        final IntentFilter filter = new IntentFilter("android.intent.action.SIM_STATE_CHANGED");
        filter.addAction(CarrierConfigManager.ACTION_CARRIER_CONFIG_CHANGED);
        filter.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
        filter.addAction(ModemEventReceiver.ACTION_MODEM_STATUS_CHANGED);
        getContext().registerReceiver(mSimReceiver, filter);
        mSimReceiverRegistered = true;
    }

    @Override
    public void onPause() {
        if (mSimReceiverRegistered) {
            getContext().unregisterReceiver(mSimReceiver);
            mHandler.removeCallbacks(mRefreshModem);
            mSimReceiverRegistered = false;
        }
        super.onPause();
    }

    @Override
    public void onCreatePreferences(Bundle bundle, String key) {
        addPreferencesFromResource(R.xml.device_settings);

        // Hide what this device doesn't have.
        if (!Features.hasGloveMode())
            findPreference(GLOVE_MODE).setVisible(false);
        if (!Features.hasSmartStamina())
            findPreference(SMART_STAMINA_MODE).setVisible(false);
        if (!Features.hasGloveMode() && !Features.hasSmartStamina())
            findPreference("g").setVisible(false);

        final SwitchPreference glovePref = findPreference(GLOVE_MODE);
        assert glovePref != null;
        glovePref.setChecked(Settings.System.getInt(glovePref.getContext().getContentResolver(), GLOVE_MODE, 0) == 1);
        glovePref.setOnPreferenceChangeListener(this);

        final SwitchPreference smartStaminPref = findPreference(SMART_STAMINA_MODE);
        assert smartStaminPref != null;
        smartStaminPref.setChecked(Settings.System.getInt(smartStaminPref.getContext().getContentResolver(), SMART_STAMINA_MODE, 0) == 1);
        smartStaminPref.setOnPreferenceChangeListener(this);

        setUpModem();
        setUpRenderResolution();
        setUpDisplayDensity();
        setUpUsbMassStorage();
        setUpChargeProfile();

        findPreference(BUGREPORT_CAPTURE).setOnPreferenceClickListener(preference -> {
            final boolean started = BugReport.capture("XperiaParts");
            Toast.makeText(preference.getContext(),
                    started ? R.string.bugreport_started : R.string.bugreport_failed,
                    Toast.LENGTH_LONG).show();
            return true;
        });

        final SwitchPreference autoBugreportPref = findPreference(AUTO_BUGREPORT);
        autoBugreportPref.setChecked(BugReport.isAutoEnabled(getContext()));
        autoBugreportPref.setOnPreferenceChangeListener(this);

        final SwitchPreference persistLogsPref = findPreference(PERSIST_LOGS);
        if (BugReport.canPersistLogs()) {
            persistLogsPref.setChecked(BugReport.isPersistLogsEnabled(getContext()));
            persistLogsPref.setOnPreferenceChangeListener(this);
        } else {
            persistLogsPref.setVisible(false);
        }
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object o) {
        boolean enabled = (boolean) o;
        switch (preference.getKey()) {
            case GLOVE_MODE:
                SystemProperties.set(GLOVE_PROP, Features.gloveValue((boolean) o));
                break;
            case SMART_STAMINA_MODE:
                SystemProperties.set(SMART_STAMINA_PROP, Features.smartStaminaValue((boolean) o));
                break;
            case CS_NOTIFICATION:
                Modem.setNotificationEnabled(preference.getContext(), enabled);
                return true;
            case AUTO_BUGREPORT:
                Settings.System.putInt(preference.getContext().getContentResolver(), AUTO_BUGREPORT, enabled ? 1 : 0);
                CrashWatchService.update(preference.getContext());
                return true;
            case PERSIST_LOGS:
                Settings.System.putInt(preference.getContext().getContentResolver(), PERSIST_LOGS, enabled ? 1 : 0);
                BugReport.applyPersistLogs(preference.getContext());
                return true;
            default:
                return false;
        }
        Settings.System.putInt(preference.getContext().getContentResolver(), preference.getKey(), enabled ? 1 : 0);
        return true;
    }

    /**
     * One Modem section for every device, from Modem: the status (not a page), the config
     * picker and the notification where a config can be picked, and the switcher's logs.
     */
    private void setUpModem() {
        final Preference status = findPreference(MODEM_STATUS);
        final Preference config = findPreference(MODEM_CONFIG);
        final SwitchPreference notification = findPreference(CS_NOTIFICATION);
        final Preference logs = findPreference(MODEM_LOGS);

        final Modem.Type type = Modem.type(getContext());
        if (type == Modem.Type.NONE) {
            findPreference("modem").setVisible(false);
            return;
        }

        status.setSelectable(false);
        status.setSummary(R.string.modem_status_loading);

        final boolean canSelect = Modem.canSelect(getContext());
        config.setVisible(canSelect);
        notification.setVisible(canSelect);
        if (canSelect) {
            config.setOnPreferenceClickListener(preference -> {
                preference.getContext().startActivity(new Intent(preference.getContext(),
                        ModemConfigActivity.class));
                return true;
            });
            notification.setChecked(Modem.isNotificationEnabled(getContext()));
            notification.setOnPreferenceChangeListener(this);
        }

        switch (type) {
            case CS:
                logs.setSummary(R.string.logs_summary);
                logs.setOnPreferenceClickListener(preference -> {
                    preference.getContext().startActivity(make_CS_ActivityIntent("LogActivity"));
                    return true;
                });
                break;
            case MCFG:
                logs.setSummary(R.string.logs_mcfg_summary);
                logs.setOnPreferenceClickListener(preference -> {
                    preference.getContext().startActivity(new Intent(preference.getContext(),
                            ModemLogActivity.class));
                    return true;
                });
                break;
            default:
                logs.setVisible(false);
        }
        updateModemSummaries();
    }

    private void updateModemSummaries() {
        final Context context = getContext();
        if (context == null || Modem.type(context) == Modem.Type.NONE)
            return;
        Modem.readStatus(context, text -> {
            final Preference status = findPreference(MODEM_STATUS);
            if (status != null && isAdded())
                status.setSummary(text);
        });
        if (Modem.canSelect(context))
            findPreference(MODEM_CONFIG).setSummary(Modem.configSummary(context));
    }

    /**
     * Charge profile: stock (Sony's charge_service lowers the profile as the battery ages) or the
     * highest or lowest stock profile forced; greyed out with one profile (XA2). Charge limit:
     * Sony's LRC stops charging at 80/75 % (plus 70 % on single-profile devices, about what the
     * lowest profile plus 80 % gives elsewhere). Applied by init.xperiaparts.rc.
     */
    private void setUpChargeProfile() {
        final boolean aging = Features.hasAgingProfiles();
        final boolean limit = Features.hasChargeLimit();
        final int maxMv = SystemProperties.getInt(AGING_MAX_MV_PROP, 0);
        final int minMv = SystemProperties.getInt(AGING_MIN_MV_PROP, 0);
        if (!aging && !limit && maxMv == 0) {
            findPreference("battery").setVisible(false);
            return;
        }

        // The limit used to be a profile value
        final String old = SystemProperties.get(CHARGE_PROFILE_PROP, "stock");
        if (old.equals("80") || old.equals("75")) {
            SystemProperties.set(CHARGE_LIMIT_PROP, old);
            SystemProperties.set(CHARGE_PROFILE_PROP, "stock");
        }

        final ListPreference profile = findPreference(CHARGE_PROFILE);
        if (!aging) {
            profile.setEnabled(false);
            profile.setSummary(maxMv > 0 ? getString(R.string.charge_profile_single_summary, maxMv)
                    : null);
            profile.setVisible(maxMv > 0);
        } else {
            final String[] values = { "stock", "max", "min" };
            profile.setEntries(new CharSequence[] {
                    getString(R.string.charge_profile_stock, maxMv, minMv),
                    getString(R.string.charge_profile_max, maxMv),
                    getString(R.string.charge_profile_min, minMv) });
            profile.setEntryValues(values);
            String current = SystemProperties.get(CHARGE_PROFILE_PROP, "stock");
            if (!java.util.Arrays.asList(values).contains(current))
                current = "stock";
            profile.setValue(current);
            profile.setSummary(chargeProfileSummary(current, maxMv, minMv));
            profile.setOnPreferenceChangeListener((preference, newValue) -> {
                final String value = (String) newValue;
                SystemProperties.set(CHARGE_PROFILE_PROP, value);
                preference.setSummary(chargeProfileSummary(value, maxMv, minMv));
                return true;
            });
        }

        final ListPreference limitPref = findPreference(CHARGE_LIMIT);
        if (!limit) {
            limitPref.setVisible(false);
            return;
        }
        final List<CharSequence> entries = new ArrayList<>();
        final List<CharSequence> values = new ArrayList<>();
        entries.add(getString(R.string.charge_limit_off));
        values.add("off");
        for (int pct : aging ? new int[] { 80, 75 } : new int[] { 80, 75, 70 }) {
            entries.add(getString(R.string.charge_limit_entry, pct, pct - 5));
            values.add(String.valueOf(pct));
        }
        limitPref.setEntries(entries.toArray(new CharSequence[0]));
        limitPref.setEntryValues(values.toArray(new CharSequence[0]));
        String current = SystemProperties.get(CHARGE_LIMIT_PROP, "off");
        if (!values.contains(current))
            current = "off";
        limitPref.setValue(current);
        limitPref.setSummary(chargeLimitSummary(current));
        limitPref.setOnPreferenceChangeListener((preference, newValue) -> {
            final String value = (String) newValue;
            SystemProperties.set(CHARGE_LIMIT_PROP, value);
            preference.setSummary(chargeLimitSummary(value));
            return true;
        });
    }

    private String chargeProfileSummary(String value, int maxMv, int minMv) {
        switch (value) {
            case "max":
                return getString(R.string.charge_profile_max_summary, maxMv);
            case "min":
                return getString(R.string.charge_profile_min_summary, minMv);
            default:
                return getString(R.string.charge_profile_stock_summary, maxMv, minMv);
        }
    }

    /**
     * Escaped for ListPreference, which runs its summary through String.format (a bare % in
     * "Charges to 100%" crashed the screen).
     */
    private String chargeLimitSummary(String value) {
        final String text;
        if ("off".equals(value)) {
            text = getString(R.string.charge_limit_off_summary);
        } else {
            final int pct = Integer.parseInt(value);
            text = getString(R.string.charge_limit_summary, pct, pct - 5);
        }
        return text.replace("%", "%%");
    }

    /**
     * Display density: the build's compact density (ro.sf.lcd_density) or the device's stock one
     * (ro.vendor.xperiaparts.stock_density), applied as the window manager's forced density like
     * Settings > Display size. Plus the stock-size unlock pattern (read by SystemUI's keyguard).
     */
    private void setUpDisplayDensity() {
        final ListPreference pref = findPreference("display_density");
        final SwitchPreference pattern = findPreference("pattern_stock_size");
        final int stock = SystemProperties.getInt("ro.vendor.xperiaparts.stock_density", 0);
        final int compact = SystemProperties.getInt("ro.sf.lcd_density", 0);
        if (stock <= 0 || compact <= 0 || stock == compact) {
            pref.setVisible(false);
            pattern.setVisible(false);
            return;
        }
        // Optional: the panel's real density, when stock differs from it (XA2: 480 vs ~424 ppi)
        final int panel = SystemProperties.getInt("ro.vendor.xperiaparts.panel_density", 0);
        final boolean hasPanel = panel > 0 && panel != stock && panel != compact;
        // Optional extra choices (ro.vendor.xperiaparts.extra_densities, e.g. "320,360")
        final java.util.TreeMap<Integer, CharSequence> choices = new java.util.TreeMap<>();
        for (String extra : SystemProperties.get("ro.vendor.xperiaparts.extra_densities", "")
                .split(",")) {
            try {
                final int d = Integer.parseInt(extra.trim());
                if (d > 0)
                    choices.put(d, getString(R.string.display_density_other, d));
            } catch (NumberFormatException e) {
                // skip
            }
        }
        if (hasPanel)
            choices.put(panel, getString(R.string.display_density_panel, panel));
        choices.put(stock, getString(R.string.display_density_stock, stock));
        choices.put(compact, getString(R.string.display_density_compact, compact));
        final List<CharSequence> entries = new ArrayList<>(choices.values());
        final List<CharSequence> values = new ArrayList<>();
        for (int d : choices.keySet())
            values.add(String.valueOf(d));
        pref.setEntries(entries.toArray(new CharSequence[0]));
        pref.setEntryValues(values.toArray(new CharSequence[0]));
        int current = compact;
        try {
            current = WindowManagerGlobal.getWindowManagerService()
                    .getBaseDisplayDensity(Display.DEFAULT_DISPLAY);
        } catch (RemoteException e) {
            // keep compact
        }
        pref.setValue(String.valueOf(values.contains(String.valueOf(current)) ? current : compact));
        updatePatternPref(pattern, current >= stock, stock);
        pref.setOnPreferenceChangeListener((preference, newValue) -> {
            final int density = Integer.parseInt((String) newValue);
            try {
                final IWindowManager wm = WindowManagerGlobal.getWindowManagerService();
                if (density == compact)
                    wm.clearForcedDisplayDensityForUser(Display.DEFAULT_DISPLAY,
                            UserHandle.USER_CURRENT);
                else
                    wm.setForcedDisplayDensityForUser(Display.DEFAULT_DISPLAY, density,
                            UserHandle.USER_CURRENT);
            } catch (RemoteException e) {
                return false;
            }
            updatePatternPref(pattern, density >= stock, stock);
            return true;
        });

        pattern.setChecked(Settings.Secure.getInt(getContext().getContentResolver(),
                "xperiaparts_pattern_stock_size", 0) == 1);
        pattern.setOnPreferenceChangeListener((preference, newValue) -> {
            Settings.Secure.putInt(getContext().getContentResolver(),
                    "xperiaparts_pattern_stock_size", (Boolean) newValue ? 1 : 0);
            return true;
        });
    }

    private void updatePatternPref(SwitchPreference pattern, boolean atStock, int stock) {
        pattern.setEnabled(!atStock);
        pattern.setSummary(atStock ? getString(R.string.pattern_stock_size_summary_stock)
                : getString(R.string.pattern_stock_size_summary, stock));
    }

    /** USB mass storage for the SD card (UsbMassStorage does the work). */
    private void setUpUsbMassStorage() {
        final SwitchPreference pref = findPreference("usb_mass_storage");
        pref.setChecked(UsbMassStorage.isActive());
        pref.setOnPreferenceChangeListener((preference, newValue) -> {
            final Context context = getContext();
            if ((Boolean) newValue) {
                if (UsbMassStorage.findSdVolume(context) == null) {
                    Toast.makeText(context, R.string.usb_mass_storage_no_card,
                            Toast.LENGTH_LONG).show();
                    return false;
                }
                context.startForegroundService(new Intent(context, UsbMassStorage.class)
                        .setAction(UsbMassStorage.ACTION_START));
            } else {
                context.startService(new Intent(context, UsbMassStorage.class)
                        .setAction(UsbMassStorage.ACTION_STOP));
            }
            return true;
        });
    }

    private void setUpRenderResolution() {
        final ListPreference pref = findPreference(RENDER_RESOLUTION);
        final List<Integer> widths = DisplayModes.renderWidths();
        if (widths.size() < 2) {
            pref.setVisible(false);
            return;
        }
        final CharSequence[] entries = new CharSequence[widths.size()];
        final CharSequence[] values = new CharSequence[widths.size()];
        for (int i = 0; i < widths.size(); i++) {
            final Point size = DisplayModes.renderSize(widths.get(i));
            entries[i] = getString(i == 0 ? R.string.render_resolution_entry_native
                    : R.string.render_resolution_entry, size.x, size.y);
            values[i] = String.valueOf(widths.get(i));
        }
        pref.setEntries(entries);
        pref.setEntryValues(values);
        int current = DisplayModes.currentRenderWidth();
        if (!widths.contains(current))
            current = widths.get(0);
        pref.setValue(String.valueOf(current));
        pref.setSummary(getString(R.string.render_resolution_summary, pref.getEntry()));
        pref.setOnPreferenceChangeListener((preference, newValue) -> {
            DisplayModes.setRenderWidth(Integer.parseInt((String) newValue));
            // The activity is recreated with the new density
            return true;
        });
    }
}
