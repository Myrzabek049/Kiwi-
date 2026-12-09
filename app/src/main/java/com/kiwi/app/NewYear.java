package com.kiwi.app;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.Calendar;
import java.util.Random;

/**
 * New Year mode: a blinking garland under the status bar and fireworks.
 * Fireworks start by themselves at midnight on January 1st (for ten minutes)
 * and can be launched any time with {@link #launch(float)}.
 */
final class NewYear {
    private static final int[] BULB_COLORS = {0xFFFF4D5E, 0xFFFFC53D, 0xFF4ADE80, 0xFF60A5FA, 0xFFF472B6};
    private static final int[][] FW_PALETTES = {
            {0xFFFF5A6E, 0xFFFFD1D8},
            {0xFFFFC53D, 0xFFFFF1C2},
            {0xFF4ADE80, 0xFFD9FFE6},
            {0xFF60A5FA, 0xFFDCEBFF},
            {0xFFC084FC, 0xFFF3E3FF},
            {0xFFFFFFFF, 0xFFFFE9A8},
    };

    boolean garland = true;
    boolean midnightShow = true;

    private final float dp;
    private final Random rnd = new Random();
    private float time;

    // ---- garland ----
    private final Paint wire = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bulb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint capPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path wirePath = new Path();
    private float[] bulbX = new float[0], bulbY = new float[0];
    private float[] bulbSeed = new float[0];
    private int builtW = -1;
    private float builtY = -1;
    private int pattern;
    private float patternTimer = 8f;

    // ---- fireworks ----
    private static final int MAXP = 1600;
    private final float[] px = new float[MAXP], py = new float[MAXP];
    private final float[] ox = new float[MAXP], oy = new float[MAXP];
    private final float[] vx = new float[MAXP], vy = new float[MAXP];
    private final float[] life = new float[MAXP], maxLife = new float[MAXP];
    private final int[] color = new int[MAXP];
    private final float[] grav = new float[MAXP];
    private final boolean[] rocket = new boolean[MAXP];
    private final float[] burstAt = new float[MAXP];
    private final int[] palette = new int[MAXP];
    private int count;
    private float showUntil;     // engine time until which rockets keep launching
    private float nextRocket;
    private float clockCheck;
    private boolean midnightNow;
    private boolean greeting;
    private float greetingAlpha;
    private int greetingYear;

    private final Paint spark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textShadow = new Paint(Paint.ANTI_ALIAS_FLAG);

    NewYear(float dp) {
        this.dp = dp;
        wire.setStyle(Paint.Style.STROKE);
        wire.setStrokeWidth(1.3f * dp);
        wire.setColor(0xFF1F3A2A);
        capPaint.setColor(0xFF3A4A3E);
        spark.setStrokeCap(Paint.Cap.ROUND);
        textPaint.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.CENTER);
        textShadow.set(textPaint);
        textShadow.setColor(0xAA000000);
    }

    /** Launches fireworks for the given number of seconds. */
    void launch(float seconds) {
        showUntil = Math.max(showUntil, time + seconds);
        nextRocket = 0;
    }

    boolean fireworksActive() {
        return time < showUntil || count > 0 || midnightNow;
    }

    /** Seconds until the next New Year's midnight, local time. */
    static long secondsToNewYear() {
        Calendar now = Calendar.getInstance();
        Calendar ny = Calendar.getInstance();
        ny.clear();
        ny.set(now.get(Calendar.YEAR) + 1, Calendar.JANUARY, 1, 0, 0, 0);
        return Math.max(0, (ny.getTimeInMillis() - now.getTimeInMillis()) / 1000);
    }

    /** True during the first ten minutes of January 1st. */
    static boolean isMidnightWindow() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.MONTH) == Calendar.JANUARY && c.get(Calendar.DAY_OF_MONTH) == 1
                && c.get(Calendar.HOUR_OF_DAY) == 0 && c.get(Calendar.MINUTE) < 10;
    }

    void update(float dt, int w, int h) {
        time += dt;

        // garland pattern
        patternTimer -= dt;
        if (patternTimer <= 0) {
            pattern = (pattern + 1) % 4;
            patternTimer = 7f + rnd.nextFloat() * 5f;
        }

        // midnight check about once a second
        clockCheck -= dt;
        if (clockCheck <= 0) {
            clockCheck = 1f;
            boolean wasMidnight = midnightNow;
            midnightNow = midnightShow && isMidnightWindow();
            if (midnightNow) {
                showUntil = Math.max(showUntil, time + 2f);
                if (!wasMidnight) {
                    greeting = true;
                    greetingYear = Calendar.getInstance().get(Calendar.YEAR);
                }
            }
            Calendar c = Calendar.getInstance();
            if (greeting && !(c.get(Calendar.MONTH) == Calendar.JANUARY && c.get(Calendar.DAY_OF_MONTH) == 1
                    && c.get(Calendar.HOUR_OF_DAY) == 0 && c.get(Calendar.MINUTE) < 2)) {
                greeting = false;
            }
        }
        greetingAlpha += (greeting ? 1 : -1) * dt * 0.8f;
        greetingAlpha = Math.max(0, Math.min(1, greetingAlpha));

        // rockets
        if (time < showUntil && w > 0) {
            nextRocket -= dt;
            if (nextRocket <= 0) {
                int salvo = rnd.nextFloat() < 0.2f ? 3 : 1;
                for (int k = 0; k < salvo; k++) launchRocket(w, h);
                nextRocket = 0.45f + rnd.nextFloat() * (midnightNow ? 0.7f : 1.0f);
            }
        }

        // particles
        for (int i = 0; i < count; i++) {
            ox[i] = px[i];
            oy[i] = py[i];
            float drag = rocket[i] ? 1f : (1f - dt * 1.6f);
            vx[i] *= drag;
            vy[i] = vy[i] * drag + grav[i] * dt;
            px[i] += vx[i] * dt;
            py[i] += vy[i] * dt;
            life[i] -= dt;
            if (rocket[i]) {
                // smoke-free spark trail
                if (rnd.nextFloat() < 0.7f) add(px[i], py[i], (rnd.nextFloat() - 0.5f) * 20 * dp,
                        30 * dp, 0.35f, 0xFFFFE2A8, 120 * dp, false);
                if (py[i] <= burstAt[i] || vy[i] >= -40 * dp) {
                    explode(px[i], py[i], palette[i]);
                    life[i] = 0;
                }
            }
        }
        // compact dead particles
        int j = 0;
        for (int i = 0; i < count; i++) {
            if (life[i] > 0) {
                if (i != j) copy(i, j);
                j++;
            }
        }
        count = j;
    }

    private void launchRocket(int w, int h) {
        float x = w * (0.12f + rnd.nextFloat() * 0.76f);
        float target = h * (0.12f + rnd.nextFloat() * 0.33f);
        float dist = h - target;
        float speed = (float) Math.sqrt(2 * 260 * dp * dist) * 1.05f;
        int i = add(x, h + 4 * dp, (rnd.nextFloat() - 0.5f) * 40 * dp, -speed, 5f,
                0xFFFFE6B0, 260 * dp, true);
        if (i >= 0) {
            burstAt[i] = target;
            palette[i] = rnd.nextInt(FW_PALETTES.length);
        }
    }

    private void explode(float x, float y, int palette) {
        int[] pal = FW_PALETTES[palette % FW_PALETTES.length];
        int type = rnd.nextInt(4); // 0 peony, 1 ring, 2 willow, 3 double
        int n = type == 1 ? 70 : 95;
        float base = (150 + rnd.nextFloat() * 90) * dp;
        for (int k = 0; k < n; k++) {
            double a = (Math.PI * 2 * k) / n + rnd.nextFloat() * 0.08;
            float sp;
            switch (type) {
                case 1: sp = base; break;
                case 2: sp = base * (0.4f + rnd.nextFloat() * 0.6f); break;
                case 3: sp = (k % 2 == 0 ? base : base * 0.55f) * (0.92f + rnd.nextFloat() * 0.08f); break;
                default: sp = base * (0.3f + rnd.nextFloat() * 0.7f);
            }
            int c = type == 2 ? 0xFFFFD27A : (rnd.nextFloat() < 0.8f ? pal[0] : pal[1]);
            float lifeS = type == 2 ? 2.6f + rnd.nextFloat() : 1.3f + rnd.nextFloat() * 0.7f;
            float g = type == 2 ? 140 * dp : 85 * dp;
            add(x, y, (float) Math.cos(a) * sp, (float) Math.sin(a) * sp, lifeS, c, g, false);
        }
    }

    /** @return index of the new particle, or -1 if the pool is full */
    private int add(float x, float y, float vx0, float vy0, float lifeS, int col, float g, boolean isRocket) {
        if (count >= MAXP) return -1;
        int i = count++;
        px[i] = ox[i] = x;
        py[i] = oy[i] = y;
        vx[i] = vx0;
        vy[i] = vy0;
        life[i] = maxLife[i] = lifeS;
        color[i] = col;
        grav[i] = g;
        rocket[i] = isRocket;
        return i;
    }

    private void copy(int a, int b) {
        px[b] = px[a]; py[b] = py[a]; ox[b] = ox[a]; oy[b] = oy[a];
        vx[b] = vx[a]; vy[b] = vy[a]; life[b] = life[a]; maxLife[b] = maxLife[a];
        color[b] = color[a]; grav[b] = grav[a]; rocket[b] = rocket[a]; burstAt[b] = burstAt[a];
        palette[b] = palette[a];
    }

    // ------------------------------------------------------------------ drawing

    void draw(Canvas c, int w, int h, float topY, int alpha) {
        if (count > 0) drawFireworks(c, alpha);
        if (garland) drawGarland(c, w, topY, alpha);
        if (greetingAlpha > 0.01f) drawGreeting(c, w, h, alpha);
    }

    private void buildGarland(int w, float y) {
        builtW = w;
        builtY = y;
        float span = 74 * dp, sag = 9 * dp;
        int hooks = Math.max(2, Math.round(w / span) + 1);
        float step = (float) w / (hooks - 1);
        wirePath.rewind();
        wirePath.moveTo(0, y);
        int per = Math.max(3, Math.round(step / (15 * dp)));
        int total = (hooks - 1) * per;
        bulbX = new float[total];
        bulbY = new float[total];
        bulbSeed = new float[total];
        int b = 0;
        for (int i = 0; i < hooks - 1; i++) {
            float x0 = i * step, x1 = x0 + step;
            wirePath.quadTo((x0 + x1) / 2, y + sag * 2, x1, y);
            for (int k = 0; k < per; k++) {
                float t = (k + 0.5f) / per;
                // point on the quadratic curve
                float mt = 1 - t;
                bulbX[b] = mt * mt * x0 + 2 * mt * t * (x0 + x1) / 2 + t * t * x1;
                bulbY[b] = mt * mt * y + 2 * mt * t * (y + sag * 2) + t * t * y;
                bulbSeed[b] = rnd.nextFloat() * 6.28f;
                b++;
            }
        }
    }

    private void drawGarland(Canvas c, int w, float topY, int alpha) {
        float y = topY + 2 * dp;
        if (w != builtW || Math.abs(y - builtY) > 0.5f) buildGarland(w, y);
        wire.setAlpha(alpha);
        c.drawPath(wirePath, wire);
        for (int i = 0; i < bulbX.length; i++) {
            float on = brightness(i);
            int col = BULB_COLORS[i % BULB_COLORS.length];
            float x = bulbX[i], by = bulbY[i] + 2.5f * dp;
            if (on > 0.05f) {
                glow.setColor(col);
                glow.setAlpha((int) (alpha * 0.22f * on));
                c.drawCircle(x, by + 2 * dp, 8 * dp, glow);
                glow.setAlpha((int) (alpha * 0.35f * on));
                c.drawCircle(x, by + 2 * dp, 4.5f * dp, glow);
            }
            capPaint.setAlpha(alpha);
            c.drawRect(x - 1.3f * dp, by - 1.5f * dp, x + 1.3f * dp, by + 0.8f * dp, capPaint);
            bulb.setColor(dim(col, 0.35f + 0.65f * on));
            bulb.setAlpha(alpha);
            c.drawOval(x - 2.3f * dp, by, x + 2.3f * dp, by + 5.5f * dp, bulb);
        }
    }

    /** 0..1 light level of bulb i under the current blinking pattern. */
    private float brightness(int i) {
        switch (pattern) {
            case 0: // twinkle
                return 0.5f + 0.5f * (float) Math.sin(time * 3f + bulbSeed[i] * 3f);
            case 1: { // running wave
                float v = (float) Math.sin(time * 4f - i * 0.45f);
                return Math.max(0, v);
            }
            case 2: // two groups alternate
                return ((int) (time * 1.5f) + i) % 2 == 0 ? 1f : 0.1f;
            default: // slow breathing, all together
                return 0.55f + 0.45f * (float) Math.sin(time * 1.4f);
        }
    }

    private static int dim(int c, float k) {
        int r = (int) (((c >> 16) & 0xFF) * k), g = (int) (((c >> 8) & 0xFF) * k), b = (int) ((c & 0xFF) * k);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private void drawFireworks(Canvas c, int alpha) {
        for (int i = 0; i < count; i++) {
            float k = Math.max(0, life[i] / maxLife[i]);
            // late sparks crackle
            if (!rocket[i] && k < 0.35f && rnd.nextFloat() < 0.35f) continue;
            spark.setColor(color[i]);
            spark.setAlpha((int) (alpha * Math.min(1f, k * 1.6f)));
            spark.setStrokeWidth((rocket[i] ? 2.4f : 2f) * dp);
            c.drawLine(ox[i], oy[i], px[i], py[i], spark);
        }
    }

    private void drawGreeting(Canvas c, int w, int h, int alpha) {
        float size = Math.min(w, h) * 0.11f;
        textPaint.setTextSize(size);
        textShadow.setTextSize(size);
        textPaint.setShader(new LinearGradient(0, h * 0.5f - size, 0, h * 0.5f,
                0xFFFFF3C4, 0xFFFFB238, Shader.TileMode.CLAMP));
        int a = (int) (alpha * greetingAlpha);
        float y = h * 0.52f;
        textShadow.setAlpha(a / 2);
        textPaint.setAlpha(a);
        c.drawText("С Новым годом!", w / 2f + 2 * dp, y + 2 * dp, textShadow);
        c.drawText("С Новым годом!", w / 2f, y, textPaint);
        String year = String.valueOf(greetingYear);
        textPaint.setTextSize(size * 1.4f);
        textShadow.setTextSize(size * 1.4f);
        c.drawText(year, w / 2f + 2 * dp, y + size * 1.6f + 2 * dp, textShadow);
        c.drawText(year, w / 2f, y + size * 1.6f, textPaint);
    }
}
