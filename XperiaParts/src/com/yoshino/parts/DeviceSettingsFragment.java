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
     * Charge profile: stock (Sony's charge_service lowers the profile as the battery ages), the
     * highest or lowest stock profile forced, or Sony's LRC charge limit at 80/75 %. Applied by
     * init.xperiaparts.rc from persist.sys.xperiaparts.charge.
     */
    private void setUpChargeProfile() {
        final ListPreference pref = findPreference(CHARGE_PROFILE);
        final boolean aging = Features.hasAgingProfiles();
        final boolean limit = Features.hasChargeLimit();
        if (!aging && !limit) {
            findPreference("battery").setVisible(false);
            return;
        }
        final int maxMv = SystemProperties.getInt(AGING_MAX_MV_PROP, 0);
        final int minMv = SystemProperties.getInt(AGING_MIN_MV_PROP, 0);
        final List<CharSequence> entries = new ArrayList<>();
        final List<CharSequence> values = new ArrayList<>();
        entries.add(getString(R.string.charge_profile_stock));
        values.add("stock");
        if (aging) {
            entries.add(getString(R.string.charge_profile_max, maxMv));
            values.add("max");
            entries.add(getString(R.string.charge_profile_min, minMv));
            values.add("min");
        }
        if (limit) {
            entries.add(getString(R.string.charge_profile_limit, 80));
            values.add("80");
            entries.add(getString(R.string.charge_profile_limit, 75));
            values.add("75");
        }
        pref.setEntries(entries.toArray(new CharSequence[0]));
        pref.setEntryValues(values.toArray(new CharSequence[0]));
        String current = SystemProperties.get(CHARGE_PROFILE_PROP, "stock");
        if (!values.contains(current))
            current = "stock";
        pref.setValue(current);
        pref.setSummary(chargeProfileSummary(current, maxMv, minMv));
        pref.setOnPreferenceChangeListener((preference, newValue) -> {
            final String value = (String) newValue;
            SystemProperties.set(CHARGE_PROFILE_PROP, value);
            preference.setSummary(chargeProfileSummary(value, maxMv, minMv));
            return true;
        });
    }

    private String chargeProfileSummary(String value, int maxMv, int minMv) {
        switch (value) {
            case "max":
                return getString(R.string.charge_profile_max_summary, maxMv);
            case "min":
                return getString(R.string.charge_profile_min_summary, minMv);
            case "80":
                return getString(R.string.charge_profile_limit_summary, 80, 75);
            case "75":
                return getString(R.string.charge_profile_limit_summary, 75, 70);
            default:
                // Without aging profiles (XA2) stock simply charges to full
                return getString(Features.hasAgingProfiles() ? R.string.charge_profile_stock_summary
                        : R.string.charge_profile_stock_full_summary);
        }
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
