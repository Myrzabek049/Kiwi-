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

/**
 * Snow caps on top of home-screen icons and icicles hanging under them.
 * The snow follows the icon's shape: it drapes over rounded corners and barely
 * holds on steep edges, so it looks right on squircle and round icons too.
 */
final class IconSnow {
    /** Corner radius as a share of the icon width, per shape setting. */
    static final float[] SHAPES = {0.08f, 0.24f, 0.5f}; // square, rounded, round

    private static final class Pad {
        final RectF r = new RectF();
        float[] snow;
        float[] drop;   // how far the icon's top edge is below r.top at each column (rounded corners)
        float[] cap;    // most snow that can stay at each column
        float[] iceX;
        float[] iceLen;
        float[] iceMax;
        float max;
        float shapeFrac = -1;
    }

    private final float dp;
    private final float colW;
    private final Map<String, Pad> cache = new HashMap<>();
    private final List<Pad> live = new ArrayList<>();
    private boolean visible;
    boolean debug;
    float cornerFrac = SHAPES[1];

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
        colW = 2.5f * dp;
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
        int cols = Math.max(3, (int) Math.ceil(r.width() / colW) + 1);
        p.snow = new float[cols];
        p.drop = new float[cols];
        p.cap = new float[cols];
        p.max = Math.min(15 * dp, r.width() * 0.13f);
        int n = 2 + rnd.nextInt(3);
        p.iceX = new float[n];
        p.iceLen = new float[n];
        p.iceMax = new float[n];
        for (int i = 0; i < n; i++) {
            p.iceX[i] = (i + 0.15f + rnd.nextFloat() * 0.7f) / n; // 0..1 within the flat part
            p.iceMax[i] = (3.5f + rnd.nextFloat() * 6f) * dp;
        }
        return p;
    }

    /** Distance from the bounding box edge down to the icon outline at x (rounded corners). */
    private float edgeDrop(RectF r, float x) {
        float rad = r.width() * cornerFrac;
        if (rad <= 0) return 0;
        float d;
        if (x < r.left + rad) d = r.left + rad - x;
        else if (x > r.right - rad) d = x - (r.right - rad);
        else return 0;
        d = Math.min(d, rad);
        return rad - (float) Math.sqrt(rad * rad - d * d);
    }

    /** Recomputes the outline when the shape setting changed. */
    private void shape(Pad p) {
        if (p.shapeFrac == cornerFrac) return;
        p.shapeFrac = cornerFrac;
        int n = p.snow.length;
        float rad = p.r.width() * cornerFrac;
        for (int i = 0; i < n; i++) {
            float x = p.r.left + p.r.width() * i / (n - 1);
            p.drop[i] = edgeDrop(p.r, x);
            // Snow does not hold where the outline is steep.
            float steep = rad <= 0 ? 0 : Math.min(1f, p.drop[i] / (rad * 0.45f));
            p.cap[i] = p.max * (1f - steep) * (1f - steep);
            p.snow[i] = Math.min(p.snow[i], p.cap[i]);
        }
    }

    /** @return true if the flake landed on an icon */
    boolean catchFlake(float x, float prevY, float y, float r, Random random) {
        if (!isActive()) return false;
        for (int k = 0; k < live.size(); k++) {
            Pad p = live.get(k);
            if (x < p.r.left || x > p.r.right) continue;
            shape(p);
            int n = p.snow.length;
            int col = Math.round((x - p.r.left) / p.r.width() * (n - 1));
            if (col < 0) col = 0;
            if (col >= n) col = n - 1;
            float surface = p.r.top + p.drop[col] - p.snow[col];
            if (prevY < surface && y >= surface) {
                if (random.nextFloat() > 0.6f || p.snow[col] >= p.cap[col]) return false; // flies past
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
        p.snow[i] = Math.min(p.cap[i], p.snow[i] + v);
    }

    void update(float dt, float meltPx, boolean shaking) {
        for (Pad p : live) {
            shape(p);
            float[] a = p.snow;
            int n = a.length;
            // settle on the surface (outline + snow), so it slides off rounded corners
            float lim = colW * 0.9f;
            for (int i = 0; i < n - 1; i++) {
                float hA = a[i] - p.drop[i], hB = a[i + 1] - p.drop[i + 1];
                float d = hA - hB;
                if (d > lim) {
                    float m = Math.min(a[i], (d - lim) / 2);
                    a[i] -= m;
                    a[i + 1] = Math.min(p.cap[i + 1], a[i + 1] + m);
                } else if (d < -lim) {
                    float m = Math.min(a[i + 1], (-d - lim) / 2);
                    a[i + 1] -= m;
                    a[i] = Math.min(p.cap[i], a[i] + m);
                }
            }
            float sum = 0, capSum = 0;
            for (int i = 0; i < n; i++) {
                if (meltPx > 0) a[i] = Math.max(0, a[i] - meltPx);
                sum += a[i];
                capSum += p.cap[i];
            }
            float fill = capSum <= 0 ? 0 : sum / capSum;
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
            shape(p);
            if (debug) {
                float rad = p.r.width() * cornerFrac;
                c.drawRoundRect(p.r, rad, rad, debugPaint);
            }
            drawIcicles(c, p, alpha);
            drawCap(c, p, alpha);
        }
    }

    private void drawCap(Canvas c, Pad p, int alpha) {
        float[] a = p.snow;
        int n = a.length;
        float max = 0;
        for (float v : a) max = Math.max(max, v);
        if (max < 0.6f * dp) return;

        float left = p.r.left, span = p.r.width();
        // upper contour: outline lifted by the snow depth
        path.rewind();
        float x0 = left;
        path.moveTo(x0, p.r.top + p.drop[0]);
        for (int i = 0; i < n - 1; i++) {
            float x1 = left + span * i / (n - 1), yA = p.r.top + p.drop[i] - a[i];
            float x2 = left + span * (i + 1) / (n - 1), yB = p.r.top + p.drop[i + 1] - a[i + 1];
            path.quadTo(x1, yA, (x1 + x2) / 2, (yA + yB) / 2);
        }
        path.lineTo(left + span, p.r.top + p.drop[n - 1] - a[n - 1]);
        // lower contour: the snow hugs the icon a little below its outline, with soft lumps
        for (int i = n - 1; i >= 0; i--) {
            float x = left + span * i / (n - 1);
            float hang = Math.min(3f * dp, a[i] * 0.55f)
                    * (0.75f + 0.25f * (float) Math.sin(i * 1.7f));
            path.lineTo(x, p.r.top + p.drop[i] + hang);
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
        // Icicles only hang from the flat part of the bottom edge.
        float rad = p.r.width() * cornerFrac;
        float flatL = p.r.left + Math.max(rad * 0.8f, p.r.width() * 0.15f);
        float flatR = p.r.right - Math.max(rad * 0.8f, p.r.width() * 0.15f);
        if (flatR <= flatL) {
            flatL = p.r.centerX() - p.r.width() * 0.12f;
            flatR = p.r.centerX() + p.r.width() * 0.12f;
        }
        for (int i = 0; i < p.iceX.length; i++) {
            float len = p.iceLen[i];
            if (len < 1 * dp) continue;
            float x = flatL + (flatR - flatL) * p.iceX[i];
            float top = p.r.bottom - edgeDrop(p.r, x) - 1.5f * dp;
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
