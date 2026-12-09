package com.kiwi.app;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.Random;

/** Spring meadow along the bottom of the screen: grass that sways and flowers that open as it grows. */
final class Meadow {
    static final int[] FLOWER_COLORS = {0xFFFFFFFF, 0xFFFFD43B, 0xFFFF6B8A, 0xFFB794F6, 0xFFFF8C42, 0xFF74C0FC};
    private static final int[] GRASS = {0xFF3E8E3A, 0xFF56A845, 0xFF74C25A};

    private final float dp;
    private int w = -1;
    private float[] bladeX, bladeH, bladeLean;
    private int[] bladeShade;
    private float[] flowerX, flowerH, flowerAt;
    private int[] flowerColor, flowerKind;

    private final Path[] grassPaths = {new Path(), new Path(), new Path()};
    private final Paint[] grassPaints = new Paint[3];
    private final Paint stem = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint petal = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint center = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint soil = new Paint(Paint.ANTI_ALIAS_FLAG);

    Meadow(float dp) {
        this.dp = dp;
        for (int i = 0; i < 3; i++) {
            grassPaints[i] = new Paint(Paint.ANTI_ALIAS_FLAG);
            grassPaints[i].setColor(GRASS[i]);
        }
        stem.setColor(0xFF3E8E3A);
        stem.setStrokeWidth(1.2f * dp);
        stem.setStrokeCap(Paint.Cap.ROUND);
        center.setColor(0xFFFFC21A);
        soil.setColor(0xFF4C8B3F);
    }

    private void build(int width) {
        w = width;
        Random r = new Random(11);
        int n = Math.max(10, (int) (width / (3.2f * dp)));
        bladeX = new float[n];
        bladeH = new float[n];
        bladeLean = new float[n];
        bladeShade = new int[n];
        for (int i = 0; i < n; i++) {
            bladeX[i] = (i + r.nextFloat()) * width / n;
            bladeH[i] = (12 + r.nextFloat() * 22) * dp;
            bladeLean[i] = (r.nextFloat() - 0.5f) * 6 * dp;
            bladeShade[i] = r.nextInt(3);
        }
        int f = Math.max(3, (int) (width / (26 * dp)));
        flowerX = new float[f];
        flowerH = new float[f];
        flowerAt = new float[f];
        flowerColor = new int[f];
        flowerKind = new int[f];
        for (int i = 0; i < f; i++) {
            flowerX[i] = (i + 0.15f + r.nextFloat() * 0.7f) * width / f;
            flowerH[i] = (16 + r.nextFloat() * 20) * dp;
            flowerAt[i] = 0.35f + r.nextFloat() * 0.55f;
            flowerColor[i] = FLOWER_COLORS[r.nextInt(FLOWER_COLORS.length)];
            flowerKind[i] = r.nextInt(3);
        }
    }

    /** Height of the grass at full growth scaled by growth (px above the bottom). */
    float topAt(float growth) {
        return (4 + 18 * growth) * dp;
    }

    void draw(Canvas c, int width, float bottom, float growth, float time, float wind, int alpha) {
        if (width != w) build(width);
        float g = Math.max(0.08f, growth);
        // a strip of turf so the grass has something to stand on
        soil.setAlpha(alpha);
        c.drawRect(0, bottom - 3 * dp * g, width, bottom, soil);

        for (Path p : grassPaths) p.rewind();
        for (int i = 0; i < bladeX.length; i++) {
            float x = bladeX[i];
            float h = bladeH[i] * g;
            float sway = (float) Math.sin(time * 1.7f + x * 0.025f) * 3 * dp + wind * 6 * dp;
            float tipX = x + bladeLean[i] + sway;
            float half = 1.4f * dp;
            Path p = grassPaths[bladeShade[i]];
            p.moveTo(x - half, bottom);
            p.quadTo(x - half * 0.3f + sway * 0.3f, bottom - h * 0.6f, tipX, bottom - h);
            p.quadTo(x + half * 0.3f + sway * 0.3f, bottom - h * 0.6f, x + half, bottom);
            p.close();
        }
        for (int i = 0; i < 3; i++) {
            grassPaints[i].setAlpha(alpha);
            c.drawPath(grassPaths[i], grassPaints[i]);
        }

        stem.setAlpha(alpha);
        for (int i = 0; i < flowerX.length; i++) {
            float open = (growth - flowerAt[i]) / 0.15f;
            if (open <= -1f) continue; // not even a bud yet
            float sway = (float) Math.sin(time * 1.3f + i) * 2.5f * dp + wind * 4 * dp;
            float stemH = flowerH[i] * Math.min(1f, Math.max(0.3f, growth + 0.2f));
            float x = flowerX[i], topX = x + sway, topY = bottom - stemH;
            c.drawLine(x, bottom, topX, topY, stem);
            drawFlower(c, topX, topY, flowerColor[i], flowerKind[i], Math.max(0, Math.min(1, open)), alpha,
                    petal, center, dp);
        }
    }

    /** A flower head; open = 0 is a closed bud, 1 fully open. Shared with the icon garden. */
    static void drawFlower(Canvas c, float x, float y, int color, int kind, float open, int alpha,
                           Paint petal, Paint center, float dp) {
        if (open <= 0.01f) {
            petal.setColor(0xFF5FAF4F);
            petal.setAlpha(alpha);
            c.drawOval(x - 1.5f * dp, y - 3.5f * dp, x + 1.5f * dp, y + 0.5f * dp, petal);
            return;
        }
        petal.setColor(color);
        petal.setAlpha(alpha);
        float r = (2.2f + 1.6f * open) * dp;
        if (kind == 1) {
            // tulip cup
            c.drawOval(x - r * 0.75f, y - r * 1.5f, x + r * 0.75f, y + r * 0.2f, petal);
            petal.setColor(darken(color));
            petal.setAlpha(alpha);
            c.drawOval(x - r * 0.25f, y - r * 1.6f, x + r * 0.25f, y - r * 0.2f, petal);
            return;
        }
        int petals = kind == 2 ? 8 : 5;
        float pr = kind == 2 ? r * 0.38f : r * 0.55f;
        for (int k = 0; k < petals; k++) {
            double a = Math.PI * 2 * k / petals;
            c.drawCircle(x + (float) Math.cos(a) * r * 0.62f * open, y + (float) Math.sin(a) * r * 0.62f * open,
                    pr, petal);
        }
        center.setAlpha(alpha);
        c.drawCircle(x, y, r * 0.38f, center);
    }

    private static int darken(int c) {
        int r = (int) (((c >> 16) & 0xFF) * 0.8f), g = (int) (((c >> 8) & 0xFF) * 0.8f), b = (int) ((c & 0xFF) * 0.8f);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
