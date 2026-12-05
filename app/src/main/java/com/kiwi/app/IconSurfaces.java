package com.kiwi.app;

import android.graphics.RectF;

import java.util.ArrayList;
import java.util.List;

/**
 * Hand-off point between the accessibility service (which sees where the launcher's icons are)
 * and the snow overlay (which piles snow on them). Everything runs on the main thread.
 */
public final class IconSurfaces {
    public interface Listener {
        /** @param rects icon rectangles in screen coordinates; empty when there is nothing to snow on */
        void onIcons(List<RectF> rects, List<String> keys, boolean stable);
    }

    /** True while Kiwi's accessibility service is enabled and running. */
    public static boolean connected;
    /** Package of the app in front, as seen by the accessibility service (null if unknown). */
    public static String foreground;

    private static final List<RectF> rects = new ArrayList<>();
    private static final List<String> keys = new ArrayList<>();
    private static boolean stable;
    private static Listener listener;

    private IconSurfaces() {}

    public static void setListener(Listener l) {
        listener = l;
        if (l != null) l.onIcons(new ArrayList<>(rects), new ArrayList<>(keys), stable);
    }

    static void publish(List<RectF> r, List<String> k) {
        rects.clear();
        rects.addAll(r);
        keys.clear();
        keys.addAll(k);
        stable = true;
        if (listener != null) listener.onIcons(new ArrayList<>(rects), new ArrayList<>(keys), true);
    }

    /** The icons are moving (page swipe, app launch): hide the snow on them until they settle. */
    static void unstable() {
        if (!stable) return;
        stable = false;
        if (listener != null) listener.onIcons(new ArrayList<>(), new ArrayList<>(), false);
    }
}
