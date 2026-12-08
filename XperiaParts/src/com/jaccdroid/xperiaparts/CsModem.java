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

import android.content.Context;
import android.content.Intent;
import android.os.SystemProperties;
import android.provider.Settings;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Modem backend for Sony's tar.mbn switcher (yoshino, nile). CustomizationSelector does the
 * work (it owns the TA access) and publishes what the switcher applied; XperiaParts shows it.
 */
final class CsModem {

    // Published by CustomizationSelector: "<switcher result>,<file>", result 0 = success
    static final String STATUS = "cs_modem_status";
    // The file the user forced from XperiaParts, "" while the SIM decides
    static final String FORCED = "cs_modem_forced";

    private static final String ACTION_SET_MODEM =
            "com.sonymobile.customizationselector.action.SET_MODEM";
    private static final String EXTRA_MODEM = "modem";
    private static final String MODEM_DIR = "/system/etc/customization/modem/";
    private static final String SUFFIX = "_tar.mbn";
    private static final String DSDS_TAG = "_dsds_";

    private CsModem() {}

    /** The file name as is (amss_fsg_lilac_tmobile_us_ims_tar.mbn): that's what these devices show. */
    static String label(String file) {
        return file == null ? "" : new File(file).getName();
    }

    static List<Modem.Profile> profiles() {
        final List<Modem.Profile> profiles = new ArrayList<>();
        final String[] files = new File(MODEM_DIR).list((dir, name) -> name.endsWith(SUFFIX));
        if (files == null)
            return profiles;
        Arrays.sort(files);
        // nile ships both the single- and dual-SIM (amss_fsg_<device>_dsds_*) sets: like
        // CustomizationSelector, offer only the one matching this phone's SIM slots
        boolean single = false, dual = false;
        for (String file : files) {
            if (file.contains(DSDS_TAG)) dual = true; else single = true;
        }
        final String config = SystemProperties.get("persist.radio.multisim.config", "");
        final boolean wantDual = "dsds".equals(config) || "dsda".equals(config);
        for (String file : files) {
            if (single && dual && file.contains(DSDS_TAG) != wantDual)
                continue;
            profiles.add(new Modem.Profile(file, label(file)));
        }
        return profiles;
    }

    /** What the switcher applied this boot, "" if nothing yet; marks a failed switch. */
    static String active(Context context) {
        final String status = Settings.System.getString(context.getContentResolver(), STATUS);
        if (status == null || !status.contains(","))
            return "";
        final String[] parts = status.split(",", 2);
        final String label = label(parts[1]);
        if (label.isEmpty() || "N/A".equals(parts[1]))
            return "";
        return "0".equals(parts[0]) ? label
                : context.getString(R.string.modem_status_failed, label);
    }

    /** The carrier config ids CustomizationSelector matched for the SIM (e.g. "S264.6"). */
    static String simConfig() {
        return SystemProperties.get("persist.sys.sim_config_ids", "");
    }

    static String forced(Context context) {
        final String forced = Settings.System.getString(context.getContentResolver(), FORCED);
        return forced == null ? "" : forced;
    }

    /**
     * Forces a file, or back to automatic for null. CustomizationSelector writes it to TA and
     * restarts the phone (or just forgets the forced file if the SIM's choice is already active).
     */
    static void apply(Context context, String file) {
        Settings.System.putString(context.getContentResolver(), FORCED, file == null ? "" : file);
        context.sendBroadcast(new Intent(ACTION_SET_MODEM)
                .setPackage(Constants.CS_PACKAGE_NAME)
                .putExtra(EXTRA_MODEM, file == null ? "" : file));
    }
}
