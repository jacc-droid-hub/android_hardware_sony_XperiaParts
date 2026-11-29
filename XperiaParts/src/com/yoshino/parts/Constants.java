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

package com.yoshino.parts;

public class Constants {

    public static final String MODEM_SWITCHER = "modem_sw";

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

    public static final String CS_LOG = "cs_log";
    public static final String CS_STATUS = "cs_status";
    public static final String CS_NOTIFICATION = "cs_notification";
    public static final String CS_IMS = "cs_ims";
    public static final String CS_RE_APPLY_MODEM = "cs_re_apply_modem";


    public static final String ULTRA_DIM = "ultra_dim";
    public static final String ULTRA_DIM_DEFAULT_PROP = "vendor.ultra_dim.default";
    public static final String ULTRA_DIM_LOW_PROP = "vendor.ultra_dim.low";
    public static final String ULTRA_DIM_CURRENT_PROP = "sys.xperiaparts.ultradim";
    public static final String ULTRA_DIM_NODE_PROP = "ro.vendor.xperiaparts.ultradim.node";

    public static final String BUGREPORT_CAPTURE = "bugreport_capture";
    public static final String AUTO_BUGREPORT = "xperiaparts_auto_bugreport";
    public static final String PERSIST_LOGS = "xperiaparts_persist_logs";

    public static final String REFRESH_RATE = "xperiaparts_refresh_rate";
    public static final String RENDER_RESOLUTION = "render_resolution";
    // Set by XperiaParts, written to ro.vendor.xperiaparts.fps.node by init.xperiaparts.rc
    public static final String FPS_PROP = "sys.xperiaparts.fps";
    public static final String FPS_NODE_PROP = "ro.vendor.xperiaparts.fps.node";
    public static final String FPS_VALUES_PROP = "ro.vendor.xperiaparts.fps.values";
    public static final String FPS_DEFAULT_PROP = "ro.vendor.xperiaparts.fps.default";

    public static final String CS_PACKAGE_NAME = "com.sonymobile.customizationselector";
}
