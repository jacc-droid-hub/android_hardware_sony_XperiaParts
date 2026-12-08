package com.jaccdroid.xperiaparts;

import android.content.Context;
import android.graphics.Point;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Log;
import android.view.Display;
import android.view.IWindowManager;
import android.view.WindowManagerGlobal;

import java.util.ArrayList;
import java.util.List;

import static com.jaccdroid.xperiaparts.Constants.*;

/**
 * Render resolution: the system renders at a lower resolution and the display hardware scales it
 * up to the panel, with the density scaled to match so everything keeps its size. This lightens
 * the GPU's load.
 */
public final class DisplayModes {

    private static final String TAG = "XperiaPartsDisplay";

    // Offered render widths, when narrower than the panel and at least half its width
    // The short side of 1600x900, iPhone 1334x750, 1280x720, iPhone 1136x640 and 960x540
    private static final int[] RENDER_WIDTHS = { 900, 750, 720, 640, 540 };

    private DisplayModes() {}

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
            if (width < nativeWidth && width * 2 >= nativeWidth)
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
