package com.kiwi.app;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Snow caps on top of home-screen icons and icicles hanging under them. */
final class IconSnow {
    private static final class Pad {
        final RectF r = new RectF();
        float[] snow;
        float[] iceX;
        float[] iceLen;
        float[] iceMax;
        float max;
    }

    private final float dp;
    private final float colW;
    private final Map<String, Pad> cache = new HashMap<>();
    private final List<Pad> live = new ArrayList<>();
    private boolean visible;
    boolean debug;

    private final Paint snowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint icePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iceShine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint debugPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Random rnd = new Random();

    IconSnow(float dp) {
        this.dp = dp;
        colW = 3f * dp;
        snowPaint.setColor(0xFFFBFDFF);
        shadowPaint.setColor(0xFF1E2A40);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(0.9f * dp);
        edgePaint.setColor(0xFFA9BED8);
        icePaint.setColor(0xFFD8EBFF);
        iceShine.setColor(0xFFFFFFFF);
        iceShine.setStrokeWidth(0.8f * dp);
        iceShine.setStrokeCap(Paint.Cap.ROUND);
        debugPaint.setStyle(Paint.Style.STROKE);
        debugPaint.setStrokeWidth(1.5f * dp);
        debugPaint.setColor(0xFFFF4060);
    }

    boolean isActive() {
        return visible && !live.isEmpty();
    }

    /** New icon positions in view coordinates. Snow is kept for icons that did not move. */
    void setIcons(List<RectF> rects, List<String> keys) {
        live.clear();
        if (cache.size() > 300) cache.clear();
        float grid = 6 * dp;
        for (int i = 0; i < rects.size(); i++) {
            RectF r = rects.get(i);
            String key = keys.get(i) + "@" + Math.round(r.left / grid) + "," + Math.round(r.top / grid)
                    + "," + Math.round(r.width() / grid);
            Pad p = cache.get(key);
            if (p == null) {
                p = newPad(r);
                cache.put(key, p);
            }
            p.r.set(r);
            live.add(p);
        }
        visible = !rects.isEmpty();
    }

    void hide() {
        visible = false;
    }

    private Pad newPad(RectF r) {
        Pad p = new Pad();
        p.r.set(r);
        int cols = Math.max(2, (int) Math.ceil(r.width() / colW) + 1);
        p.snow = new float[cols];
        p.max = Math.min(15 * dp, r.width() * 0.13f);
        int n = 2 + rnd.nextInt(3);
        p.iceX = new float[n];
        p.iceLen = new float[n];
        p.iceMax = new float[n];
        for (int i = 0; i < n; i++) {
            p.iceX[i] = 0.18f + (i + rnd.nextFloat() * 0.8f) / n * 0.64f;
            p.iceMax[i] = (3.5f + rnd.nextFloat() * 6f) * dp;
        }
        return p;
    }

    /** @return true if the flake landed on an icon */
    boolean catchFlake(float x, float prevY, float y, float r, Random random) {
        if (!isActive()) return false;
        for (int k = 0; k < live.size(); k++) {
            Pad p = live.get(k);
            if (x < p.r.left || x > p.r.right) continue;
            int col = (int) ((x - p.r.left) / colW);
            if (col >= p.snow.length) col = p.snow.length - 1;
            float surface = p.r.top - p.snow[col];
            if (prevY < surface && y >= surface) {
                if (random.nextFloat() > 0.6f || p.snow[col] >= p.max) return false; // flies past
                float amount = (float) (Math.PI * r * r) / colW * 0.5f;
                add(p, col, amount * 0.5f);
                add(p, col - 1, amount * 0.25f);
                add(p, col + 1, amount * 0.25f);
                return true;
            }
        }
        return false;
    }

    private void add(Pad p, int i, float v) {
        if (i < 0 || i >= p.snow.length) return;
        p.snow[i] = Math.min(p.max, p.snow[i] + v);
    }

    void update(float dt, float meltPx, boolean shaking) {
        for (Pad p : live) {
            float[] a = p.snow;
            // settle
            float lim = colW * 0.9f;
            for (int i = 0; i < a.length - 1; i++) {
                float d = a[i] - a[i + 1];
                if (d > lim) { float m = (d - lim) / 2; a[i] -= m; a[i + 1] += m; }
                else if (d < -lim) { float m = (-d - lim) / 2; a[i] += m; a[i + 1] -= m; }
            }
            // snow slides off the rounded corners
            a[0] *= 1f - dt * 0.6f;
            a[a.length - 1] *= 1f - dt * 0.6f;
            float sum = 0;
            for (int i = 0; i < a.length; i++) {
                if (meltPx > 0) a[i] = Math.max(0, a[i] - meltPx);
                sum += a[i];
            }
            float fill = sum / (a.length * p.max);
            for (int i = 0; i < p.iceLen.length; i++) {
                if (shaking) p.iceLen[i] = 0;
                else if (fill > 0.3f) p.iceLen[i] = Math.min(p.iceMax[i], p.iceLen[i] + dt * 0.25f * dp);
                else if (fill < 0.05f) p.iceLen[i] = Math.max(0, p.iceLen[i] - dt * 0.5f * dp);
            }
        }
    }

    void draw(Canvas c, int alpha) {
        if (!visible) return;
        for (Pad p : live) {
            if (debug) c.drawRect(p.r, debugPaint);
            drawIcicles(c, p, alpha);
            drawCap(c, p, alpha);
        }
    }

    private void drawCap(Canvas c, Pad p, int alpha) {
        float[] a = p.snow;
        float max = 0;
        for (float v : a) max = Math.max(max, v);
        if (max < 0.6f * dp) return;

        float over = 1.5f * dp;          // the cap hangs a little over the edges
        float base = p.r.top + Math.min(3 * dp, max * 0.5f); // and covers the top of the icon slightly
        float left = p.r.left - over, right = p.r.right + over;
        float span = right - left;

        path.rewind();
        path.moveTo(left, base);
        float y0 = p.r.top - a[0];
        path.lineTo(left, Math.min(base, y0 + 1 * dp));
        int n = a.length;
        for (int i = 0; i < n - 1; i++) {
            float x1 = left + span * i / (n - 1), yA = p.r.top - a[i];
            float x2 = left + span * (i + 1) / (n - 1), yB = p.r.top - a[i + 1];
            path.quadTo(x1, yA, (x1 + x2) / 2, (yA + yB) / 2);
        }
        path.lineTo(right, Math.min(base, p.r.top - a[n - 1] + 1 * dp));
        path.lineTo(right, base);
        // wavy lower edge where the snow sits on the icon
        int waves = Math.max(3, (int) (span / (9 * dp)));
        for (int i = waves; i > 0; i--) {
            float xa = left + span * i / waves;
            float xb = left + span * (i - 1) / waves;
            path.quadTo((xa + xb) / 2, base + 2.2f * dp, xb, base);
        }
        path.close();

        shadowPaint.setAlpha(alpha / 6);
        c.save();
        c.translate(0, 1.2f * dp);
        c.drawPath(path, shadowPaint);
        c.restore();
        snowPaint.setAlpha(alpha);
        c.drawPath(path, snowPaint);
        edgePaint.setAlpha((int) (alpha * 0.45f));
        c.drawPath(path, edgePaint);
    }

    private void drawIcicles(Canvas c, Pad p, int alpha) {
        icePaint.setAlpha((int) (alpha * 0.85f));
        iceShine.setAlpha((int) (alpha * 0.7f));
        for (int i = 0; i < p.iceX.length; i++) {
            float len = p.iceLen[i];
            if (len < 1 * dp) continue;
            float x = p.r.left + p.r.width() * p.iceX[i];
            float top = p.r.bottom - 1.5f * dp;
            float half = 1.4f * dp + len * 0.12f;
            path.rewind();
            path.moveTo(x - half, top);
            path.lineTo(x + half, top);
            path.lineTo(x + half * 0.15f, top + len);
            path.lineTo(x - half * 0.15f, top + len);
            path.close();
            c.drawPath(path, icePaint);
            c.drawLine(x - half * 0.4f, top + 1 * dp, x - half * 0.1f, top + len * 0.7f, iceShine);
        }
    }
}
