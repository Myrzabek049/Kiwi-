package com.kiwi.app;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Optional accessibility service. It only reads where the home screen's app icons are
 * (so snow and icicles can pile on them) and which app is in front (so the snow can hide).
 * It never reads or sends anything else.
 */
public class KiwiAccessibilityService extends AccessibilityService
        implements SharedPreferences.OnSharedPreferenceChangeListener {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable scan = this::scan;
    private Set<String> launchers;
    private float dp;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        dp = getResources().getDisplayMetrics().density;
        launchers = AppFilter.launchers(this);
        IconSurfaces.connected = true;
        Prefs.get(this).registerOnSharedPreferenceChangeListener(this);
        handler.postDelayed(scan, 300);
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if (Prefs.ICONS_ON.equals(key) || Prefs.ICON_OFFSET.equals(key)) {
            handler.removeCallbacks(scan);
            handler.postDelayed(scan, 100);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        int type = e.getEventType();
        if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED
                || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            IconSurfaces.unstable();
        }
        handler.removeCallbacks(scan);
        handler.postDelayed(scan, type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ? 150 : 400);
    }

    private void scan() {
        AccessibilityNodeInfo root;
        try {
            root = getRootInActiveWindow();
        } catch (Exception e) {
            root = null;
        }
        if (root == null) return;
        CharSequence pkgCs = root.getPackageName();
        String pkg = pkgCs == null ? null : pkgCs.toString();
        if (pkg != null && !pkg.equals("com.android.systemui")) IconSurfaces.foreground = pkg;

        List<RectF> rects = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        SharedPreferences p = Prefs.get(this);
        if (pkg != null && launchers.contains(pkg) && Prefs.bool(p, Prefs.ICONS_ON)) {
            float offset = (Prefs.num(p, Prefs.ICON_OFFSET) - 50) * 0.8f * dp;
            collect(root, rects, keys, 0);
            for (RectF r : rects) r.offset(0, offset);
        }
        IconSurfaces.publish(rects, keys);
    }

    private void collect(AccessibilityNodeInfo n, List<RectF> out, List<String> keys, int depth) {
        if (n == null || depth > 40 || out.size() >= 60) return;
        if (!n.isVisibleToUser()) return;
        Rect b = new Rect();
        n.getBoundsInScreen(b);
        if (isIcon(n, b)) {
            RectF icon = iconRect(n, b);
            if (icon != null) {
                out.add(icon);
                CharSequence label = !TextUtils.isEmpty(n.getText()) ? n.getText() : n.getContentDescription();
                keys.add(String.valueOf(label));
                return;
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c != null) collect(c, out, keys, depth + 1);
        }
    }

    /** An app shortcut / folder: clickable, labelled, roughly icon-sized and not too wide. */
    private boolean isIcon(AccessibilityNodeInfo n, Rect b) {
        if (!(n.isClickable() || n.isLongClickable())) return false;
        if (TextUtils.isEmpty(n.getText()) && TextUtils.isEmpty(n.getContentDescription())) return false;
        float w = b.width() / dp, h = b.height() / dp;
        if (w < 36 || w > 170 || h < 36 || h > 200) return false;
        float ratio = h / w;
        return ratio > 0.75f && ratio < 1.9f;
    }

    private RectF iconRect(AccessibilityNodeInfo n, Rect b) {
        // Some launchers expose the picture as its own node: use its exact bounds.
        RectF img = findImage(n, 0);
        if (img != null) return img;

        float w = b.width(), h = b.height();
        // The dock row at the bottom of the screen usually has no labels even when
        // the node still carries the app name.
        int screenH = getResources().getDisplayMetrics().heightPixels;
        boolean dock = b.top > screenH * 0.78f;
        boolean label = !dock && (!TextUtils.isEmpty(n.getText()) || h > w * 1.15f);
        float s0, top0;
        if (label) {
            s0 = Math.min(w * 0.72f, h * 0.62f);
            top0 = b.top + Math.max(0, (h - s0 - h * 0.24f) / 2f);
        } else {
            s0 = Math.min(w, h) * 0.8f;
            top0 = b.exactCenterY() - s0 / 2f;
        }
        // The picture is a touch smaller than the space reserved for it.
        float s = s0 * 0.96f;
        float top = top0 + (s0 - s) / 2f;
        float left = b.exactCenterX() - s / 2f;
        return new RectF(left, top, left + s, top + s);
    }

    private RectF findImage(AccessibilityNodeInfo n, int depth) {
        if (depth > 3) return null;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c == null || !c.isVisibleToUser()) continue;
            CharSequence cls = c.getClassName();
            if (cls != null && cls.toString().contains("Image")) {
                Rect r = new Rect();
                c.getBoundsInScreen(r);
                float w = r.width(), h = r.height();
                if (w >= 24 * dp && Math.abs(w - h) < w * 0.25f) return new RectF(r);
            }
            RectF deeper = findImage(c, depth + 1);
            if (deeper != null) return deeper;
        }
        return null;
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        Prefs.get(this).unregisterOnSharedPreferenceChangeListener(this);
        IconSurfaces.connected = false;
        IconSurfaces.foreground = null;
        IconSurfaces.publish(new ArrayList<>(), new ArrayList<>());
        super.onDestroy();
    }
}
