package com.kiwi.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.Random;

/** Paints the static part of the live wallpaper: a winter night over a small town. */
public final class WinterScene {
    private final float[] starX, starY, starR, starPh;
    private final Paint starPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap bitmap;
    private boolean bitmapSpring;
    /** Spring: a sunny day with blossoming trees instead of a winter night. */
    public boolean spring;

    public WinterScene() {
        Random r = new Random(7);
        int n = 90;
        starX = new float[n];
        starY = new float[n];
        starR = new float[n];
        starPh = new float[n];
        for (int i = 0; i < n; i++) {
            starX[i] = r.nextFloat();
            starY[i] = r.nextFloat() * 0.5f;
            starR[i] = 0.5f + r.nextFloat() * 1.3f;
            starPh[i] = r.nextFloat() * 6.28f;
        }
        starPaint.setColor(0xFFFFFFFF);
    }

    public Bitmap bitmap(int w, int h, float dp) {
        if (bitmap == null || bitmap.getWidth() != w || bitmap.getHeight() != h || bitmapSpring != spring) {
            if (bitmap != null) bitmap.recycle();
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bitmapSpring = spring;
            if (spring) paintSpring(new Canvas(bitmap), w, h, dp);
            else paint(new Canvas(bitmap), w, h, dp);
        }
        return bitmap;
    }

    /** Twinkling stars, drawn every frame over the bitmap. */
    public void drawStars(Canvas c, int w, int h, float dp, float time) {
        if (spring) return;
        for (int i = 0; i < starX.length; i++) {
            float tw = 0.55f + 0.45f * (float) Math.sin(time * (0.8f + (i % 5) * 0.3f) + starPh[i]);
            starPaint.setAlpha((int) (tw * 220));
            c.drawCircle(starX[i] * w, starY[i] * h, starR[i] * dp, starPaint);
        }
    }

    private static void paint(Canvas c, int w, int h, float dp) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Random r = new Random(42);

        // sky
        p.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xFF070E24, 0xFF14285A, 0xFF33508C, 0xFF6E86B8},
                new float[]{0f, 0.45f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);

        // moon with a halo
        float mx = w * 0.74f, my = h * 0.16f, mr = Math.min(w, h) * 0.07f;
        p.setShader(new RadialGradient(mx, my, mr * 4, 0x55CFE0FF, 0x00CFE0FF, Shader.TileMode.CLAMP));
        c.drawCircle(mx, my, mr * 4, p);
        p.setShader(null);
        p.setColor(0xFFF4F1E4);
        c.drawCircle(mx, my, mr, p);
        p.setColor(0x22B8B09A);
        c.drawCircle(mx - mr * 0.3f, my - mr * 0.2f, mr * 0.22f, p);
        c.drawCircle(mx + mr * 0.35f, my + mr * 0.3f, mr * 0.15f, p);

        // far hills
        hill(c, p, w, h, 0.66f, 0.05f, 0xFF27406E, r);
        hill(c, p, w, h, 0.72f, 0.04f, 0xFF3A5688, r);

        // pines on the far hill
        p.setColor(0xFF1A2E52);
        for (int i = 0; i < 26; i++) {
            float x = r.nextFloat() * w;
            float base = h * (0.72f + r.nextFloat() * 0.04f);
            float th = (18 + r.nextFloat() * 26) * dp;
            pine(c, p, x, base, th);
        }

        // houses with warm windows
        float groundY = h * 0.8f;
        float x = -10 * dp;
        while (x < w) {
            float hw = (54 + r.nextFloat() * 40) * dp;
            float hh = (40 + r.nextFloat() * 34) * dp;
            house(c, p, x, groundY - r.nextFloat() * 6 * dp, hw, hh, r, dp);
            x += hw + (14 + r.nextFloat() * 50) * dp;
        }

        // near snowy ground
        Path g = new Path();
        g.moveTo(0, groundY);
        for (int i = 0; i <= 8; i++) {
            float gx = w * i / 8f;
            g.lineTo(gx, groundY + (float) Math.sin(i * 1.3) * 6 * dp);
        }
        g.lineTo(w, h);
        g.lineTo(0, h);
        g.close();
        p.setShader(new LinearGradient(0, groundY, 0, h, 0xFFE8F0FA, 0xFFA9BCD8, Shader.TileMode.CLAMP));
        c.drawPath(g, p);
        p.setShader(null);

        // a few foreground pines
        p.setColor(0xFF132442);
        pine(c, p, w * 0.08f, h * 0.9f, 120 * dp);
        pine(c, p, w * 0.93f, h * 0.93f, 150 * dp);
    }

    private static void paintSpring(Canvas c, int w, int h, float dp) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Random r = new Random(42);

        // morning sky
        p.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xFF7EC8F2, 0xFFB5E0F7, 0xFFFFE3D1, 0xFFFFF4E0},
                new float[]{0f, 0.4f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);

        // sun
        float sx = w * 0.78f, sy = h * 0.14f, sr = Math.min(w, h) * 0.08f;
        p.setShader(new RadialGradient(sx, sy, sr * 4, 0x66FFF3B0, 0x00FFF3B0, Shader.TileMode.CLAMP));
        c.drawCircle(sx, sy, sr * 4, p);
        p.setShader(null);
        p.setColor(0xFFFFF0A0);
        c.drawCircle(sx, sy, sr, p);

        // a few soft clouds
        p.setColor(0xDDFFFFFF);
        for (int i = 0; i < 4; i++) {
            float cx = r.nextFloat() * w, cy = h * (0.08f + r.nextFloat() * 0.25f), cs = (18 + r.nextFloat() * 22) * dp;
            c.drawCircle(cx, cy, cs, p);
            c.drawCircle(cx + cs, cy + cs * 0.2f, cs * 0.8f, p);
            c.drawCircle(cx - cs, cy + cs * 0.25f, cs * 0.7f, p);
        }

        // hills
        hill(c, p, w, h, 0.66f, 0.05f, 0xFF9CCB86, r);
        hill(c, p, w, h, 0.72f, 0.04f, 0xFF7DB86A, r);

        // blossoming trees on the far hill
        for (int i = 0; i < 18; i++) {
            float x = r.nextFloat() * w;
            float base = h * (0.71f + r.nextFloat() * 0.05f);
            blossomTree(c, p, x, base, (24 + r.nextFloat() * 30) * dp, r);
        }

        // houses without snow, red roofs
        float groundY = h * 0.8f;
        float x = -10 * dp;
        while (x < w) {
            float hw = (54 + r.nextFloat() * 40) * dp;
            float hh = (40 + r.nextFloat() * 34) * dp;
            float gy = groundY - r.nextFloat() * 6 * dp;
            p.setShader(null);
            p.setColor(0xFFF4E6D0);
            c.drawRect(x, gy - hh, x + hw, gy, p);
            Path roof = new Path();
            roof.moveTo(x - 6 * dp, gy - hh);
            roof.lineTo(x + hw / 2, gy - hh - hh * 0.45f);
            roof.lineTo(x + hw + 6 * dp, gy - hh);
            roof.close();
            p.setColor(r.nextBoolean() ? 0xFFC8553D : 0xFF8E5B9A);
            c.drawPath(roof, p);
            int cols = hw > 75 * dp ? 2 : 1;
            float ww = 13 * dp, wh = 15 * dp;
            for (int i = 0; i < cols; i++) {
                float wx = x + hw * (i + 1) / (cols + 1) - ww / 2, wy = gy - hh * 0.72f;
                p.setColor(0xFF8FC9EE);
                c.drawRect(wx, wy, wx + ww, wy + wh, p);
                p.setColor(0xFFFFFFFF);
                c.drawRect(wx + ww / 2 - 0.7f * dp, wy, wx + ww / 2 + 0.7f * dp, wy + wh, p);
                c.drawRect(wx, wy + wh / 2 - 0.7f * dp, wx + ww, wy + wh / 2 + 0.7f * dp, p);
                // flower box
                p.setColor(0xFF6B4A2E);
                c.drawRect(wx - 2 * dp, wy + wh, wx + ww + 2 * dp, wy + wh + 3 * dp, p);
                for (int k = 0; k < 4; k++) {
                    p.setColor(Meadow.FLOWER_COLORS[r.nextInt(Meadow.FLOWER_COLORS.length)]);
                    c.drawCircle(wx + ww * (k + 0.5f) / 4f, wy + wh - 0.5f * dp, 1.8f * dp, p);
                }
            }
            x += hw + (14 + r.nextFloat() * 50) * dp;
        }

        // near green ground
        Path g = new Path();
        g.moveTo(0, groundY);
        for (int i = 0; i <= 8; i++) g.lineTo(w * i / 8f, groundY + (float) Math.sin(i * 1.3) * 6 * dp);
        g.lineTo(w, h);
        g.lineTo(0, h);
        g.close();
        p.setShader(new LinearGradient(0, groundY, 0, h, 0xFF8CCB6E, 0xFF4F9A43, Shader.TileMode.CLAMP));
        c.drawPath(g, p);
        p.setShader(null);

        // big sakura trees in front
        blossomTree(c, p, w * 0.06f, h * 0.92f, 150 * dp, r);
        blossomTree(c, p, w * 0.95f, h * 0.95f, 170 * dp, r);
    }

    private static void blossomTree(Canvas c, Paint p, float x, float base, float th, Random r) {
        p.setShader(null);
        p.setColor(0xFF6E4B3A);
        c.drawRect(x - th * 0.04f, base - th * 0.55f, x + th * 0.04f, base, p);
        int[] pinks = {0xFFFFB7CE, 0xFFFFC9DA, 0xFFF79AB8, 0xFFFFDDE8};
        for (int i = 0; i < 9; i++) {
            p.setColor(pinks[r.nextInt(pinks.length)]);
            float cx = x + (r.nextFloat() - 0.5f) * th * 0.6f;
            float cy = base - th * (0.55f + r.nextFloat() * 0.4f);
            c.drawCircle(cx, cy, th * (0.13f + r.nextFloat() * 0.1f), p);
        }
    }

    private static void hill(Canvas c, Paint p, int w, int h, float y, float amp, int color, Random r) {
        Path path = new Path();
        path.moveTo(0, h);
        float ph = r.nextFloat() * 6f;
        for (int i = 0; i <= 40; i++) {
            float x = w * i / 40f;
            float yy = h * (y - amp * (float) (Math.sin(i * 0.25 + ph) * 0.6 + Math.sin(i * 0.11 + ph * 2) * 0.4));
            path.lineTo(x, yy);
        }
        path.lineTo(w, h);
        path.close();
        p.setShader(null);
        p.setColor(color);
        c.drawPath(path, p);
    }

    private static void pine(Canvas c, Paint p, float x, float base, float th) {
        Path t = new Path();
        for (int k = 0; k < 3; k++) {
            float top = base - th * (0.45f + k * 0.27f);
            float half = th * (0.32f - k * 0.08f);
            float bottom = base - th * k * 0.25f;
            t.moveTo(x, top);
            t.lineTo(x + half, bottom);
            t.lineTo(x - half, bottom);
            t.close();
        }
        c.drawPath(t, p);
        int old = p.getColor();
        p.setColor(0xDDEFF5FF);
        c.drawCircle(x, base - th * 0.97f, th * 0.035f, p);
        p.setColor(old);
    }

    private static void house(Canvas c, Paint p, float x, float ground, float hw, float hh, Random r, float dp) {
        p.setShader(null);
        p.setColor(0xFF22345E);
        c.drawRect(x, ground - hh, x + hw, ground, p);
        // roof with snow
        float roofH = hh * 0.45f;
        Path roof = new Path();
        roof.moveTo(x - 6 * dp, ground - hh);
        roof.lineTo(x + hw / 2, ground - hh - roofH);
        roof.lineTo(x + hw + 6 * dp, ground - hh);
        roof.close();
        p.setColor(0xFF2B3E6A);
        c.drawPath(roof, p);
        Path cap = new Path();
        cap.moveTo(x - 7 * dp, ground - hh + 1 * dp);
        cap.lineTo(x + hw / 2, ground - hh - roofH - 3 * dp);
        cap.lineTo(x + hw + 7 * dp, ground - hh + 1 * dp);
        cap.lineTo(x + hw + 3 * dp, ground - hh + 4 * dp);
        cap.lineTo(x + hw / 2, ground - hh - roofH + 4 * dp);
        cap.lineTo(x - 3 * dp, ground - hh + 4 * dp);
        cap.close();
        p.setColor(0xFFF2F6FC);
        c.drawPath(cap, p);
        // windows
        int cols = hw > 75 * dp ? 2 : 1;
        float ww = 13 * dp, wh = 15 * dp;
        for (int i = 0; i < cols; i++) {
            float wx = x + hw * (i + 1) / (cols + 1) - ww / 2;
            float wy = ground - hh * 0.72f;
            boolean lit = r.nextFloat() < 0.8f;
            if (lit) {
                p.setShader(new RadialGradient(wx + ww / 2, wy + wh / 2, ww * 2.2f,
                        0x66FFB85A, 0x00FFB85A, Shader.TileMode.CLAMP));
                c.drawCircle(wx + ww / 2, wy + wh / 2, ww * 2.2f, p);
                p.setShader(null);
            }
            p.setColor(lit ? 0xFFFFC768 : 0xFF0F1A33);
            c.drawRect(wx, wy, wx + ww, wy + wh, p);
            p.setColor(0xFF22345E);
            c.drawRect(wx + ww / 2 - 0.7f * dp, wy, wx + ww / 2 + 0.7f * dp, wy + wh, p);
            c.drawRect(wx, wy + wh / 2 - 0.7f * dp, wx + ww, wy + wh / 2 + 0.7f * dp, p);
            p.setColor(0xFFF2F6FC);
            c.drawRoundRect(new RectF(wx - 2 * dp, wy + wh - 1 * dp, wx + ww + 2 * dp, wy + wh + 3 * dp),
                    2 * dp, 2 * dp, p);
        }
    }
}
