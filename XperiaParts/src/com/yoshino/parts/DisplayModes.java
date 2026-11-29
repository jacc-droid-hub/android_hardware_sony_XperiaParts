package com.yoshino.parts;

import android.content.Context;
import android.graphics.Point;
import android.os.RemoteException;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.IWindowManager;
import android.view.WindowManagerGlobal;

import java.util.ArrayList;
import java.util.List;

import static com.yoshino.parts.Constants.*;

/**
 * Panel refresh rate (for devices that declare a node for it) and render resolution.
 *
 * Refresh rate: ro.vendor.xperiaparts.fps.node is the panel's rate node and
 * ro.vendor.xperiaparts.fps.values lists what to offer, as "<Hz>" or "<Hz>=<value to write>"
 * (comma separated). ro.vendor.xperiaparts.fps.default is the panel's normal rate. XperiaParts
 * sets sys.xperiaparts.fps and init.xperiaparts.rc writes it to the node.
 *
 * Render resolution: the system renders at a lower resolution and the display hardware scales it
 * up to the panel, with the density scaled to match so everything keeps its size. This lightens
 * the GPU's load; it doesn't change what refresh rates the panel can do.
 */
public final class DisplayModes {

    private static final String TAG = "XperiaPartsDisplay";

    // Offered render widths, when narrower than the panel and at least 60% of its width
    // The short side of 1600x900, iPhone 1334x750, 1280x720, iPhone 1136x640 and 960x540
    private static final int[] RENDER_WIDTHS = { 900, 750, 720, 640, 540 };

    private DisplayModes() {}

    // ---- Refresh rate ----

    public static boolean hasRefreshRate() {
        return !SystemProperties.get(FPS_NODE_PROP, "").isEmpty()
                && !SystemProperties.get(FPS_VALUES_PROP, "").isEmpty();
    }

    public static int defaultRefreshRate() {
        return SystemProperties.getInt(FPS_DEFAULT_PROP, 60);
    }

    /** The offered rates, in Hz, in the order the device lists them. */
    public static List<Integer> refreshRates() {
        final List<Integer> rates = new ArrayList<>();
        for (String entry : SystemProperties.get(FPS_VALUES_PROP, "").split(",")) {
            try {
                rates.add(Integer.parseInt(entry.split("=", 2)[0].trim()));
            } catch (NumberFormatException e) {
                Log.w(TAG, "Bad " + FPS_VALUES_PROP + " entry: " + entry);
            }
        }
        return rates;
    }

    /** What to write to the node for a rate: the "=value" part, or the rate itself. */
    private static String nodeValue(int hz) {
        for (String entry : SystemProperties.get(FPS_VALUES_PROP, "").split(",")) {
            final String[] parts = entry.split("=", 2);
            if (parts[0].trim().equals(String.valueOf(hz)))
                return parts.length > 1 ? parts[1].trim() : String.valueOf(hz);
        }
        return String.valueOf(hz);
    }

    public static int savedRefreshRate(Context context) {
        return Settings.System.getInt(context.getContentResolver(), REFRESH_RATE,
                defaultRefreshRate());
    }

    /** Applies a rate to the panel without saving it. */
    public static void applyRefreshRate(int hz) {
        Log.i(TAG, "Refresh rate " + hz + " Hz");
        SystemProperties.set(FPS_PROP, nodeValue(hz));
    }

    public static void saveRefreshRate(Context context, int hz) {
        Settings.System.putInt(context.getContentResolver(), REFRESH_RATE, hz);
    }

    /** At boot: apply the saved rate if it isn't the panel's normal one. */
    public static void restoreRefreshRate(Context context) {
        if (!hasRefreshRate())
            return;
        final int hz = savedRefreshRate(context);
        if (hz != defaultRefreshRate() && refreshRates().contains(hz))
            applyRefreshRate(hz);
    }

    // ---- Render resolution ----

    private static IWindowManager wm() {
        return WindowManagerGlobal.getWindowManagerService();
    }

    /** The panel's own size. */
    public static Point nativeSize() {
        final Point size = new Point();
        try {
            wm().getInitialDisplaySize(Display.DEFAULT_DISPLAY, size);
        } catch (RemoteException e) {
            Log.e(TAG, "getInitialDisplaySize failed", e);
        }
        return size;
    }

    /** Offered widths, native first. */
    public static List<Integer> renderWidths() {
        final Point size = nativeSize();
        final int nativeWidth = Math.min(size.x, size.y);
        final List<Integer> widths = new ArrayList<>();
        widths.add(nativeWidth);
        for (int width : RENDER_WIDTHS) {
            if (width < nativeWidth && width * 10 >= nativeWidth * 6)
                widths.add(width);
        }
        return widths;
    }

    /** The size the system renders at for a width (keeps the panel's aspect ratio, even). */
    public static Point renderSize(int width) {
        final Point size = nativeSize();
        final boolean portrait = size.x <= size.y;
        final int nativeWidth = portrait ? size.x : size.y;
        final int nativeHeight = portrait ? size.y : size.x;
        final int height = Math.round(nativeHeight * width / (float) nativeWidth / 2) * 2;
        return portrait ? new Point(width, height) : new Point(height, width);
    }

    public static int currentRenderWidth() {
        final Point size = new Point();
        try {
            wm().getBaseDisplaySize(Display.DEFAULT_DISPLAY, size);
        } catch (RemoteException e) {
            Log.e(TAG, "getBaseDisplaySize failed", e);
        }
        return Math.min(size.x, size.y);
    }

    /** Renders at the given width (the native width clears it). The system keeps it across boots. */
    public static void setRenderWidth(int width) {
        final Point size = nativeSize();
        final int nativeWidth = Math.min(size.x, size.y);
        try {
            if (width >= nativeWidth) {
                wm().clearForcedDisplaySize(Display.DEFAULT_DISPLAY);
                wm().clearForcedDisplayDensityForUser(Display.DEFAULT_DISPLAY,
                        UserHandle.USER_CURRENT);
                return;
            }
            final Point render = renderSize(width);
            final int density = Math.round(
                    wm().getInitialDisplayDensity(Display.DEFAULT_DISPLAY) * width
                            / (float) nativeWidth);
            Log.i(TAG, "Render at " + render.x + "x" + render.y + ", " + density + " dpi");
            wm().setForcedDisplaySize(Display.DEFAULT_DISPLAY, render.x, render.y);
            wm().setForcedDisplayDensityForUser(Display.DEFAULT_DISPLAY, density,
                    UserHandle.USER_CURRENT);
        } catch (RemoteException e) {
            Log.e(TAG, "Changing the render resolution failed", e);
        }
    }
}
