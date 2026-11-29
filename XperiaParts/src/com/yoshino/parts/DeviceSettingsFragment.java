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
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Point;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.PowerManager;
import android.os.SystemProperties;
import android.provider.Settings;
import android.widget.Toast;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragment;
import androidx.preference.SwitchPreference;

import java.util.List;

import static com.yoshino.parts.Constants.*;

public class DeviceSettingsFragment extends PreferenceFragment implements Preference.OnPreferenceChangeListener {
    private static final String PREF_EXTRA_KEY = "pref";
    private static final int PREF_IMS = 0;
    private static final int PREF_REAPPLY_MODEM = 1;

    private Intent make_CS_ActivityIntent(String className) {
        return new Intent().setClassName(CS_PACKAGE_NAME, CS_PACKAGE_NAME + "." + className);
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

        setUpMcfgModem();
        setUpRefreshRate();
        setUpRenderResolution();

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

        if (!Features.hasCustomizationSelector(getContext())) {
            // The modem switcher and IMS options all live in CustomizationSelector.
            getPreferenceScreen().removePreference(findPreference("cs"));
            return;
        }

        final SwitchPreference notificationPref = findPreference(CS_NOTIFICATION);
        assert notificationPref != null;
        notificationPref.setChecked(Settings.System.getInt(notificationPref.getContext().getContentResolver(),
                CS_NOTIFICATION, 1) == 1);
        notificationPref.setOnPreferenceChangeListener(this);

        findPreference(CS_STATUS).setOnPreferenceClickListener(preference -> {
            preference.getContext().startActivity(make_CS_ActivityIntent("StatusActivity"));
            return true;
        });

        findPreference(CS_LOG).setOnPreferenceClickListener(preference -> {
            preference.getContext().startActivity(make_CS_ActivityIntent("LogActivity"));
            return true;
        });

        Preference msActPref = findPreference(MODEM_SWITCHER);
        assert msActPref != null;
        msActPref.setOnPreferenceClickListener(preference -> {
            preference.getContext().startActivity(make_CS_ActivityIntent("ModemSwitcherActivity"));
            return true;
        });

        final SwitchPreference imsPref = findPreference(CS_IMS);
        assert imsPref != null;
        if (Settings.System.getInt(imsPref.getContext().getContentResolver(), CS_IMS, 1) == 0) {
            imsPref.setChecked(false);
            notificationPref.setEnabled(false);
            msActPref.setEnabled(false);
        } else {
            imsPref.setChecked(true);
            notificationPref.setEnabled(true);
            msActPref.setEnabled(true);
        }
        imsPref.setOnPreferenceClickListener(preference -> {
            final int ims = Settings.System.getInt(imsPref.getContext().getContentResolver(), CS_IMS, 1);
            if (ims == 1) {
                AlertDialog.Builder builder = new AlertDialog.Builder(imsPref.getContext());
                builder.setCancelable(false);
                builder.setTitle("Disable IMS features ?");
                builder.setMessage("You will lose all the carrier specific features such as VoLTE, VoWiFi and " +
                        "WiFi Calling; and Your device will switch to default modem config with basic mobile data feature.");
                builder.setPositiveButton("Disable", (dialogInterface, i) -> {
                    dialogInterface.dismiss();
                    Settings.System.putInt(imsPref.getContext().getContentResolver(), CS_IMS, 0);
                    imsPref.setChecked(false);
                    notificationPref.setEnabled(false);
                    msActPref.setEnabled(false);

                    sendBroadcast(preference.getContext(), CS_IMS);
                });
                builder.setNegativeButton(R.string.cancel_button_label, (dialogInterface, i) -> {
                    dialogInterface.dismiss();
                    imsPref.setChecked(true);
                });
                builder.create().show();
            }
            if (ims == 0) {
                AlertDialog.Builder builder = new AlertDialog.Builder(imsPref.getContext());
                builder.setCancelable(false);
                builder.setTitle("Enable IMS features?");
                builder.setMessage("This will allow you to use the provided carrier specific features such as VoLTE, " +
                        "VoWiFi and WiFi Calling; only if it worked on stock.\n\nYour device will prompt reboot if it " +
                        "found carrier specific modem.");
                builder.setPositiveButton("Enable", (dialogInterface, i) -> {
                    dialogInterface.dismiss();
                    Settings.System.putInt(imsPref.getContext().getContentResolver(), CS_IMS, 1);
                    imsPref.setChecked(true);
                    notificationPref.setEnabled(true);
                    msActPref.setEnabled(true);

                    sendBroadcast(preference.getContext(), CS_IMS);
                });
                builder.setNegativeButton(R.string.cancel_button_label, (dialogInterface, i) -> {
                    dialogInterface.dismiss();
                    imsPref.setChecked(false);
                });
                builder.create().show();
            }
            return true;
        });

        final SwitchPreference modemPref = findPreference(CS_RE_APPLY_MODEM);
        assert modemPref != null;
        modemPref.setChecked(Settings.System.getInt(modemPref.getContext().getContentResolver(), CS_RE_APPLY_MODEM, 1) == 1);
        modemPref.setOnPreferenceClickListener(preference -> {
            final int applyModem = Settings.System.getInt(modemPref.getContext().getContentResolver(), CS_RE_APPLY_MODEM, 1);

            final AlertDialog.Builder builder = new AlertDialog.Builder(modemPref.getContext());
            builder.setCancelable(false);
            builder.setTitle("Reboot required");
            builder.setMessage("A reboot is required to " + (applyModem == 0 ? "enable" : "disable") + " this feature. Are you sure you want to reboot ?");
            builder.setPositiveButton("Reboot", (dialogInterface, i) -> {
                dialogInterface.dismiss();
                Settings.System.putInt(modemPref.getContext().getContentResolver(), CS_RE_APPLY_MODEM, (applyModem ^ 1));
                modemPref.setChecked(applyModem == 0);

                sendBroadcast(preference.getContext(), CS_RE_APPLY_MODEM);
            });
            builder.setNegativeButton(R.string.cancel_button_label, (dialogInterface, i) -> {
                dialogInterface.dismiss();
                modemPref.setChecked(applyModem == 1);
            });
            builder.create().show();
            return true;
        });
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
                break;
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

    private void setUpMcfgModem() {
        if (!McfgModem.isSupported()) {
            findPreference("modem_mcfg").setVisible(false);
            return;
        }
        final List<McfgModem.Profile> profiles = McfgModem.profiles();
        final CharSequence[] entries = new CharSequence[profiles.size() + 1];
        final CharSequence[] values = new CharSequence[profiles.size() + 1];
        entries[0] = getString(R.string.modem_config_auto);
        values[0] = McfgModem.AUTO;
        for (int i = 0; i < profiles.size(); i++) {
            entries[i + 1] = profiles.get(i).label();
            values[i + 1] = profiles.get(i).id;
        }
        final ListPreference pref = findPreference("mcfg_config");
        pref.setEntries(entries);
        pref.setEntryValues(values);
        pref.setValue(McfgModem.isForced() ? McfgModem.forcedId() : McfgModem.AUTO);
        updateMcfgSummaries();
        pref.setOnPreferenceChangeListener((preference, newValue) -> {
            final String value = (String) newValue;
            if (McfgModem.AUTO.equals(value))
                McfgModem.setAutomatic();
            else
                McfgModem.force(value);
            pref.setValue(value);
            updateMcfgSummaries();
            new AlertDialog.Builder(getContext())
                    .setTitle(R.string.modem_reboot_title)
                    .setMessage(R.string.modem_reboot_message)
                    .setPositiveButton(R.string.modem_reboot_now, (d, w) ->
                            getContext().getSystemService(PowerManager.class).reboot(null))
                    .setNegativeButton(R.string.modem_reboot_later, null)
                    .show();
            return false;
        });
    }

    private void updateMcfgSummaries() {
        final String active = McfgModem.label(McfgModem.activeProfile());
        final String sim = McfgModem.simConfigId();
        final String selection = McfgModem.isForced()
                ? getString(R.string.modem_status_forced, McfgModem.forcedId())
                : getString(R.string.modem_status_auto);
        // What the switcher will load next boot, if that differs from what's active
        final String next = McfgModem.label(McfgModem.pathFor(McfgModem.selectedId()));
        final String activeText = active.isEmpty() ? getString(R.string.modem_status_none)
                : (!next.isEmpty() && !next.equals(active)
                        ? getString(R.string.modem_status_pending, active, next) : active);
        findPreference("mcfg_status").setSummary(getString(R.string.modem_status_summary,
                activeText,
                sim.isEmpty() ? getString(R.string.modem_status_no_sim) : sim,
                selection));
        final ListPreference pref = findPreference("mcfg_config");
        pref.setSummary(getString(R.string.modem_config_summary, pref.getEntry()));
    }

    private static final int REFRESH_RATE_CONFIRM_SECONDS = 15;

    private void setUpRefreshRate() {
        final ListPreference pref = findPreference(REFRESH_RATE);
        if (!DisplayModes.hasRefreshRate()) {
            pref.setVisible(false);
            return;
        }
        final List<Integer> rates = DisplayModes.refreshRates();
        final int defaultRate = DisplayModes.defaultRefreshRate();
        final CharSequence[] entries = new CharSequence[rates.size()];
        final CharSequence[] values = new CharSequence[rates.size()];
        for (int i = 0; i < rates.size(); i++) {
            final int hz = rates.get(i);
            entries[i] = getString(hz == defaultRate ? R.string.refresh_rate_entry_default
                    : R.string.refresh_rate_entry, hz);
            values[i] = String.valueOf(hz);
        }
        pref.setEntries(entries);
        pref.setEntryValues(values);
        pref.setValue(String.valueOf(DisplayModes.savedRefreshRate(getContext())));
        updateRefreshRateSummary(pref);
        pref.setOnPreferenceChangeListener((preference, newValue) -> {
            final int previous = DisplayModes.savedRefreshRate(getContext());
            final int hz = Integer.parseInt((String) newValue);
            if (hz == previous)
                return true;
            DisplayModes.applyRefreshRate(hz);
            confirmRefreshRate(pref, hz, previous);
            return false;  // set once confirmed
        });
    }

    private void updateRefreshRateSummary(ListPreference pref) {
        pref.setSummary(getString(R.string.refresh_rate_summary, pref.getEntry()));
    }

    // A rate the panel can't take can leave the screen unreadable, so it only sticks once
    // confirmed, and goes back by itself otherwise.
    private void confirmRefreshRate(ListPreference pref, int hz, int previous) {
        final AlertDialog dialog = new AlertDialog.Builder(getContext())
                .setTitle(R.string.refresh_rate_confirm_title)
                .setMessage(getString(R.string.refresh_rate_confirm_message, previous,
                        REFRESH_RATE_CONFIRM_SECONDS))
                .setCancelable(false)
                .setPositiveButton(R.string.refresh_rate_keep, null)
                .setNegativeButton(R.string.refresh_rate_revert, null)
                .create();
        final CountDownTimer timer = new CountDownTimer(REFRESH_RATE_CONFIRM_SECONDS * 1000L, 1000) {
            @Override
            public void onTick(long left) {
                dialog.setMessage(getString(R.string.refresh_rate_confirm_message, previous,
                        (int) Math.ceil(left / 1000.0)));
            }

            @Override
            public void onFinish() {
                DisplayModes.applyRefreshRate(previous);
                dialog.dismiss();
            }
        };
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                timer.cancel();
                DisplayModes.saveRefreshRate(getContext(), hz);
                pref.setValue(String.valueOf(hz));
                updateRefreshRateSummary(pref);
                dialog.dismiss();
            });
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
                timer.cancel();
                DisplayModes.applyRefreshRate(previous);
                dialog.dismiss();
            });
        });
        dialog.show();
        timer.start();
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

    private void sendBroadcast(Context context, String pref) throws IllegalArgumentException {
        Intent broadcast = new Intent()
            .putExtra(pref, Settings.System.getInt(context.getContentResolver(), pref, 1))
            .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            .setComponent(new ComponentName(CS_PACKAGE_NAME, CS_PACKAGE_NAME + ".PreferenceReceiver"));
        if (pref.equals(CS_IMS))
            broadcast.putExtra(PREF_EXTRA_KEY, PREF_IMS);
        else if (pref.equals(CS_RE_APPLY_MODEM))
            broadcast.putExtra(PREF_EXTRA_KEY, PREF_REAPPLY_MODEM);
        else
            throw new IllegalArgumentException("Wrong preference: " + pref);
        context.sendBroadcast(broadcast);
    }
}
