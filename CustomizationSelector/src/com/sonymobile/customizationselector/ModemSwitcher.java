package com.sonymobile.customizationselector;

import android.content.Context;
import android.os.Environment;
import android.os.SystemProperties;
import android.provider.Settings;
import com.sonymobile.miscta.MiscTaException;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;

public class ModemSwitcher {

    private static final String TAG = "ModemSwitcher";

    private static final int MODEM_COMMAND_UNIT = 2405;
    private static final int MODEM_MAGIC_COMMAND_LENGTH = 3;
    private static final byte MODEM_COMMAND_CHANGE = (byte) 1;
    private static final byte MODEM_MISC_TA_MAGIC1 = (byte) -16;
    private static final byte MODEM_MISC_TA_MAGIC2 = (byte) 122;
    private static final int TA_FOTA_INTERNAL = 2404;

    private static final String DEFAULT_MODEM = "default";
    private static final String RESET_MODEM_ST1 = "reset_modemst1";
    private static final String RESET_MODEM_ST2 = "reset_modemst2";

    public static final String MODEM_FS_PATH = Environment.getRootDirectory() + "/etc/customization/modem/";

    // Dual-SIM configs are named amss_fsg_<device>_dsds_*_tar.mbn. A device that ships both the
    // single- and the dual-SIM sets (nile) only offers the set matching its SIM slots.
    private static final String DSDS_TAG = "_dsds_";

    /** Whether the hardware has two SIM slots (nile sets this from /proc/cei_simslot_id). */
    public static boolean isDualSim() {
        String config = SystemProperties.get("persist.radio.multisim.config", "");
        return "dsds".equals(config) || "dsda".equals(config);
    }

    /** Drop the configs of the other SIM slot count, if both kinds are present. */
    static String[] forThisHardware(String[] names) {
        boolean single = false, dual = false;
        for (String n : names) {
            if (n.contains(DSDS_TAG)) dual = true; else single = true;
        }
        if (!single || !dual)
            return names;
        boolean wantDual = isDualSim();
        return Arrays.stream(names).filter(n -> n.contains(DSDS_TAG) == wantDual).toArray(String[]::new);
    }

    /** The other set's counterpart of a config name (amss_fsg_x_tar.mbn <-> amss_fsg_x_dsds_tar.mbn). */
    private static String otherSimCount(String name) {
        return name.contains(DSDS_TAG) ? name.replaceFirst(DSDS_TAG, "_")
                : name.replaceFirst("^(amss_fsg_[^_]+)_", "$1" + DSDS_TAG);
    }

    public static final String MODEM_REPORT_FILE = "/cache/modem/modem_switcher_report";
    public static final String MODEM_STATUS_FILE = "/cache/modem/modem_switcher_status";
    // Switchers that write no status file (nile's Pie one) report "<status>,<modem>" here instead
    public static final String MODEM_STATUS_PROP = "sony.modemswitcher.status";
    public static final String SINGLE_MODEM_FS = "single_filesystem";

    public static final String CS_REAPPLY_MODEM = "cs_re_apply_modem";

    private static final int MAXIMUM_STATUS_FILE_LENGTH = 128;
    public static final int UA_MODEM_SWITCHER_STATUS_SUCCESS = 0;

    private String[] mCachedModemConfigurations = null;
    private boolean mConfigurationSet = false;

    private static class ModemFilter implements FilenameFilter {
        private final String modemST1Name;
        private final String modemST2Name;

        ModemFilter(String st1Name, String st2Name) {
            modemST1Name = st1Name;
            modemST2Name = st2Name;
        }

        public boolean accept(File file, String fileName) {
            if (fileName.equals(modemST1Name) || fileName.equals(modemST2Name))
                return false;
            return fileName.endsWith(ModemConfiguration.MODEM_APPENDIX);
        }
    }

    public static class ModemStatusContent {
        final String success;
        final String currentModem;

        ModemStatusContent(String statusSuccess, String modem) {
            success = statusSuccess;
            currentModem = modem;
        }
    }

    public static class ModemStatus {
        final boolean success;
        final String currentModem;

        ModemStatus(boolean statusSuccess, String modem) {
            success = statusSuccess;
            currentModem = modem;
        }
    }

    private static String lookupSymlinkTarget(String filename) {
        String resolvedName;
        try {
            resolvedName = new File(MODEM_FS_PATH, filename).getCanonicalFile().getName();
        } catch (IOException e) {
            CSLog.e(TAG, "Error when getting canonical File: ", e);
            resolvedName = filename;
        }
        CSLog.d(TAG, "Target filename of: " + filename + " is: " + resolvedName);
        return resolvedName;
    }

    private static String readLineFromFile(File file) {
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8));
            try {
                return reader.readLine();
            } finally {
                reader.close();
            }
        } catch (IOException e) {
            CSLog.e(TAG, "Failed to read from " + file + ": " + e);
        }
        return null;
    }

    /** Read the modem status file and returns its content if it is valid, else null */
    public static ModemStatusContent readModemStatusFile() {
        File statusFile = new File(MODEM_STATUS_FILE);

        if (!statusFile.isFile()) {
            String prop = SystemProperties.get(MODEM_STATUS_PROP, "");
            if (!prop.isEmpty()) {
                CSLog.d(TAG, "Status from " + MODEM_STATUS_PROP + ": " + prop);
                String[] values = prop.split(",", 2);
                if (values.length == 2)
                    return new ModemStatusContent(values[0], values[1]);
                CSLog.e(TAG, "Format error in " + MODEM_STATUS_PROP);
                return null;
            }
            CSLog.e(TAG, "Status file does not exists or is not a file.");
            return null;
        } else if (statusFile.length() > MAXIMUM_STATUS_FILE_LENGTH) {
            CSLog.e(TAG, "Status file is too large: " + statusFile.length() + ", more than limit: " + MAXIMUM_STATUS_FILE_LENGTH);
            return null;
        }
        String line = readLineFromFile(statusFile);
        if (line == null) {
            CSLog.e(TAG, "Line is null");
            return null;
        }
        CSLog.d(TAG, "Read line: " + line);
        String[] values = line.split(",");

        if (values.length != 2) {
            CSLog.e(TAG, "Format error status file, nbr of fields found:" + values.length);
            return null;
        }
        return new ModemStatusContent(values[0], values[1]);
    }

    /** Read and parse the modem status file. Return null if invalid or error */
    public static ModemStatus readModemAndStatus() {
        try {
            ModemStatusContent content = readModemStatusFile();
            if (content != null)
                return new ModemStatus(Integer.parseInt(content.success) == UA_MODEM_SWITCHER_STATUS_SUCCESS, content.currentModem);
        } catch (Exception e) {
            CSLog.e(TAG, "Failed to read FOTA STATUS() " + e);
        }
        return null;
    }

    public String[] getAvailableModemConfigurations() {
        if (mCachedModemConfigurations == null) {
            File modemsDir = new File(MODEM_FS_PATH);
            if (!modemsDir.isDirectory()) {
                CSLog.e(TAG, "Could not open directory: " + MODEM_FS_PATH);
                mCachedModemConfigurations = new String[]{SINGLE_MODEM_FS};
            } else {
                String[] modemFiles = modemsDir.list(new ModemFilter(lookupSymlinkTarget(RESET_MODEM_ST1), lookupSymlinkTarget(RESET_MODEM_ST2)));
                if (modemFiles != null)
                    modemFiles = forThisHardware(modemFiles);
                if (modemFiles != null && modemFiles.length > 0) {
                    Arrays.sort(modemFiles, Comparator.comparingInt(String::length));
                    for (int i = 0; i < modemFiles.length; i++)
                        modemFiles[i] = MODEM_FS_PATH + modemFiles[i];
                    mCachedModemConfigurations = modemFiles;
                } else {
                    CSLog.e(TAG, "Could not get list of available modem filesystems");
                    mCachedModemConfigurations = new String[]{SINGLE_MODEM_FS};
                }
            }
        }
        return Arrays.copyOf(mCachedModemConfigurations, mCachedModemConfigurations.length);
    }

    /** Full path of the config the "default" symlink points to, or null if there is none. */
    public static String getDefaultModemConfig() {
        File def = new File(MODEM_FS_PATH, DEFAULT_MODEM);
        try {
            if (!def.exists())
                return null;
            File target = def.getCanonicalFile();
            String name = target.getName();
            if (name.equals(DEFAULT_MODEM))
                return null;
            // The "default" link names one set; on the other kind of hardware use its counterpart
            String other = otherSimCount(name);
            if (name.contains(DSDS_TAG) != isDualSim() && new File(MODEM_FS_PATH, other).exists())
                name = other;
            return MODEM_FS_PATH + name;
        } catch (IOException e) {
            return null;
        }
    }

    public static String getCurrentModemConfig() throws IOException {
        ModemStatus modemStatus = readModemAndStatus();
        if (modemStatus == null || !modemStatus.success)
            throw new IOException("Current modem configuration could not be read due to error");

        String currentModem = lookupSymlinkTarget(modemStatus.currentModem);

        if (new File(MODEM_FS_PATH, currentModem).exists()) {
            if (DEFAULT_MODEM.equals(currentModem)) {
                String msg = "Default modem is a file node that does not point to valid modem fs";
                CSLog.e(TAG, msg);
                throw new IOException(msg);
            }
            return MODEM_FS_PATH + currentModem;
        } else if (DEFAULT_MODEM.equals(currentModem)) {
            CSLog.d(TAG, "No modem filesystems exists, return SINGLE_MODEM_FS");
            return SINGLE_MODEM_FS;
        } else {
            CSLog.w(TAG, "Current modem configuration is set to an invalid value: " + currentModem + ". Returning");
            return "";
        }
    }

    public boolean isModemStatusSuccess() {
        ModemStatus status = readModemAndStatus();
        return status != null && status.success;
    }

    public boolean setModemConfiguration(String modemConfig) {
        if (mConfigurationSet) {
            CSLog.e(TAG, "A configuration has already been set, phone needs to reboot");
            return false;
        }
        boolean hasModemConfig = false;
        for (String m : getAvailableModemConfigurations()) {
            if (m.equals(modemConfig)) {
                hasModemConfig = true;
                break;
            }
        }

        if (hasModemConfig) {
            try {
                if (getCurrentModemConfig().equals(modemConfig)) {
                    CSLog.e(TAG, "Selected modem configuration is already active!: " + modemConfig);
                    return false;
                }
            } catch (IOException e) {
                CSLog.w(TAG, "Unable to read out current configuration");
            }

            String modemFileName = new File(modemConfig).getName();
            if (writeModemToMiscTA(modemFileName)) {
                CSLog.d(TAG, "Modem set " + modemFileName);
                mConfigurationSet = true;
                return true;
            }
            CSLog.e(TAG, "Failed to write selected configuration to miscta");
            return false;
        }
        CSLog.e(TAG, "Modem name " + modemConfig + " is not valid.");
        return false;
    }

    public static boolean writeModemToMiscTA(String modemFileName) {
        byte[] bFileName = modemFileName.getBytes(StandardCharsets.UTF_8);
        byte[] data = new byte[(bFileName.length + MODEM_MAGIC_COMMAND_LENGTH)];
        data[0] = MODEM_MISC_TA_MAGIC1;
        data[1] = MODEM_MISC_TA_MAGIC2;
        data[2] = MODEM_COMMAND_CHANGE;
        System.arraycopy(bFileName, 0, data, MODEM_MAGIC_COMMAND_LENGTH, bFileName.length);
        try {
            MiscTA.write(MODEM_COMMAND_UNIT, data);
            return true;
        } catch (MiscTaException e) {
            CSLog.e(TAG, "Unable to write to miscta:" + e);
            return false;
        }
    }

    private static final String REAPPLY_UNDONE = "cs_re_apply_undone";

    /**
     * Older builds had a "Re-apply modem" option (on by default; stock Sony has no such thing).
     * Every boot it wrote the modem command to TA again, so the switcher rewrote fsg/modemst, and
     * it left the FOTA internal unit at "temporary_modem". Once, put that unit back to the current
     * modem's name, as the option's own revert did, and never re-apply again.
     */
    public static void undoReApplyModem(Context ctx) {
        if (Settings.System.getInt(ctx.getContentResolver(), REAPPLY_UNDONE, 0) == 1)
            return;
        if (Settings.System.getInt(ctx.getContentResolver(), CS_REAPPLY_MODEM, 1) == 0) {
            Settings.System.putInt(ctx.getContentResolver(), REAPPLY_UNDONE, 1);
            return;
        }
        String modem;
        try {
            modem = getCurrentModemConfig();
        } catch (IOException e) {
            CSLog.e(TAG, "undoReApplyModem - current modem unknown, trying again later: ", e);
            return;
        }
        if (modem.isEmpty()) {
            CSLog.e(TAG, "undoReApplyModem - Modem is EMPTY, trying again later");
            return;
        }
        try {
            MiscTA.write(TA_FOTA_INTERNAL, new File(modem).getName());
            Settings.System.putInt(ctx.getContentResolver(), CS_REAPPLY_MODEM, 0);
            Settings.System.putInt(ctx.getContentResolver(), REAPPLY_UNDONE, 1);
            CSLog.i(TAG, "undoReApplyModem - FOTA internal unit set back to " + new File(modem).getName());
        } catch (MiscTaException e) {
            CSLog.e(TAG, "undoReApplyModem - There was an error writing internal TA: ", e);
        }
    }
}
