/*
 * Copyright (c) 2026 The LineageOS Project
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
import android.content.pm.PackageManager;
import android.os.SystemProperties;

import static com.jaccdroid.xperiaparts.Constants.*;

/**
 * What this device supports. Each device declares its sysfs nodes with
 * ro.vendor.xperiaparts.* properties; anything not declared is hidden.
 */
public final class Features {
    private Features() {}

    public static boolean hasGloveMode() {
        return !SystemProperties.get(GLOVE_NODE_PROP, "").isEmpty();
    }

    public static String gloveValue(boolean enabled) {
        return enabled ? SystemProperties.get(GLOVE_ON_PROP, "1")
                       : SystemProperties.get(GLOVE_OFF_PROP, "0");
    }

    public static boolean hasSmartStamina() {
        return !SystemProperties.get(SMART_STAMINA_NODE_PROP, "").isEmpty();
    }

    public static String smartStaminaValue(boolean enabled) {
        return enabled ? SystemProperties.get(SMART_STAMINA_ON_PROP, "1")
                       : SystemProperties.get(SMART_STAMINA_OFF_PROP, "0");
    }

    public static boolean hasUltraDim() {
        return !SystemProperties.get(ULTRA_DIM_NODE_PROP, "").isEmpty()
                && SystemProperties.getInt(ULTRA_DIM_DEFAULT_PROP, -1) > 0;
    }

    /** FG aging profiles that can be forced (max / lowest stock). */
    public static boolean hasAgingProfiles() {
        return !SystemProperties.get(AGING_NODE_PROP, "").isEmpty();
    }

    /** Sony's LRC charge limit (stop charging at a percentage). */
    public static boolean hasChargeLimit() {
        return !SystemProperties.get(LRC_DIR_PROP, "").isEmpty();
    }

    /**
     * The 70 % charge limit: always on single-profile devices; others opt in with
     * ro.vendor.xperiaparts.lrc.low when their lowest profile doesn't go low enough.
     */
    public static boolean hasLowChargeLimit() {
        return !hasAgingProfiles() || SystemProperties.getBoolean(LRC_LOW_PROP, false);
    }

    public static boolean hasCustomizationSelector(Context context) {
        try {
            context.getPackageManager().getPackageInfo(CS_PACKAGE_NAME, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }
}
