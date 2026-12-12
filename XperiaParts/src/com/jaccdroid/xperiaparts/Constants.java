/*
 * Copyright (c) 2020, Shashank Verma (shank03) <shashank.verma2002@gmail.com>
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

public class Constants {


    public static final String GLOVE_MODE = "glove_mode";
    public static final String GLOVE_PROP = "persist.sys.touch.glove_mode";
    // Set by the device when it has a glove mode node (see xperiaparts.rc). The values
    // written for on/off default to "1"/"0".
    public static final String GLOVE_NODE_PROP = "ro.vendor.xperiaparts.glove.node";
    public static final String GLOVE_ON_PROP = "ro.vendor.xperiaparts.glove.on";
    public static final String GLOVE_OFF_PROP = "ro.vendor.xperiaparts.glove.off";

    public static final String SMART_STAMINA_MODE = "smart_stamina_mode";
    // Set by XperiaParts (system), applied by init.xperiaparts.rc. System-owned so devices that
    // launched with Q (compatible_property_only) allow it too.
    public static final String SMART_STAMINA_PROP = "sys.xperiaparts.stamina";
    public static final String SMART_STAMINA_NODE_PROP = "ro.vendor.xperiaparts.stamina.node";
    public static final String SMART_STAMINA_ON_PROP = "ro.vendor.xperiaparts.stamina.on";
    public static final String SMART_STAMINA_OFF_PROP = "ro.vendor.xperiaparts.stamina.off";

    public static final String MODEM_STATUS = "modem_status";
    public static final String MODEM_CONFIG = "modem_config";
    public static final String MODEM_LOGS = "modem_logs";
    public static final String CS_NOTIFICATION = "cs_notification";


    public static final String ULTRA_DIM = "ultra_dim";
    public static final String ULTRA_DIM_DEFAULT_PROP = "vendor.ultra_dim.default";
    public static final String ULTRA_DIM_LOW_PROP = "vendor.ultra_dim.low";
    public static final String ULTRA_DIM_CURRENT_PROP = "sys.xperiaparts.ultradim";
    public static final String ULTRA_DIM_NODE_PROP = "ro.vendor.xperiaparts.ultradim.node";

    public static final String BUGREPORT_CAPTURE = "bugreport_capture";
    public static final String AUTO_BUGREPORT = "xperiaparts_auto_bugreport";
    public static final String PERSIST_LOGS = "xperiaparts_persist_logs";

    public static final String RENDER_RESOLUTION = "render_resolution";

    public static final String CHARGE_PROFILE = "charge_profile";
    public static final String CHARGE_LIMIT = "charge_limit";
    // Set by XperiaParts (system), applied by init.xperiaparts.rc: stock, max or min, and
    // off, 80, 75 or 70 (the LRC charge limit)
    public static final String CHARGE_PROFILE_PROP = "persist.sys.xperiaparts.charge";
    public static final String CHARGE_LIMIT_PROP = "persist.sys.xperiaparts.charge_limit";
    // Set by the device: its FG aging profiles (node, lowest level, their max voltages; a device
    // with one profile sets only max_mv) and the
    // power_supply dir with Sony's LRC charge limit
    public static final String AGING_NODE_PROP = "ro.vendor.xperiaparts.aging.node";
    public static final String AGING_MAX_MV_PROP = "ro.vendor.xperiaparts.aging.max_mv";
    public static final String AGING_MIN_MV_PROP = "ro.vendor.xperiaparts.aging.min_mv";
    public static final String LRC_DIR_PROP = "ro.vendor.xperiaparts.lrc.dir";
    // Offer the 70 % limit even with aging profiles (a device whose lowest profile is still high)
    public static final String LRC_LOW_PROP = "ro.vendor.xperiaparts.lrc.low";

    public static final String CS_PACKAGE_NAME = "com.sonymobile.customizationselector";
}
