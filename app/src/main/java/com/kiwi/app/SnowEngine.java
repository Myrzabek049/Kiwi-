package com.kiwi.app;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;

import java.util.Random;

/**
 * Snowfall simulation: falling flakes (or rain), drifts that pile up at the bottom
 * of the screen following an angle of repose, a snow cap with icicles under the status bar,
 * and a cat walking on top of the drifts. Pure drawing code, shared by the overlay,
 * the live wallpaper and the in-app previews.
 */
public final class SnowEngine {
    public static final int MODE_SNOW = 0;
    public static final int MODE_RAIN = 1;

    // ---- configuration (written by Prefs.applyTo / the hosts) ----
    public float intensity = 0.5f;   // 0..1
    public float sizeScale = 1f;
    public float speedScale = 1f;
    public float userWind = 0f;      // -1..1
    public float weatherWind = 0f;   // -1..1
    public float tiltWind = 0f;      // from the accelerometer
    public boolean driftsEnabled = true;
    public boolean ledgeEnabled = true;
    public boolean catEnabled = true;
    public int mode = MODE_SNOW;
    public float meltRate = 0f;      // dp per second
    public float alpha = 1f;
    public float topInset = 0f;      // px: y of the ledge (status bar bottom)
    public float bottomInset = 0f;   // px kept free under the drifts
    public float maxDriftDp = 64f;
    public float density = 1f;       // flake count multiplier (previews use fewer)

    // ---- spring ----
    public Season season = Season.WINTER;
    public boolean birdsEnabled = true;
    public long springSince = 0;      // when the garden started growing (ms)
    public float growHours = 3f;      // hours to grow from sprouts to full bloom
    public float growthOverride = -1; // previews: fixed growth 0..1
    private float growth;
    private float growthCheck;
    private static final int[] PETALS = {0xFFFFC1D6, 0xFFFFD9E6, 0xFFF9A3C2, 0xFFFFF0F6};
    private final Paint petalPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private static final int MAX = 800;
    private static final float MAX_LEDGE_DP = 11f;

    private final float dp;
    private final Random rnd = new Random();

    private final float[] fx = new float[MAX];
    private final float[] fy = new float[MAX];
    private final float[] fr = new float[MAX];
    private final float[] fv = new float[MAX];
    private final float[] fph = new float[MAX];
    private final float[] famp = new float[MAX];
    private final float[] ffreq = new float[MAX];
    private int active = 0;

    private int w, h;
    private float colW;
    private int cols;
    private float[] drift = new float[0];
    private float[] ledge = new float[0];
    private float[] icicleX = new float[0];
    private float[] icicleLen = new float[0];

    private float time;
    private float shakeTimer;
    private float windNow;

    private final Paint flakePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rainPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint driftPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iciclePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path fillPath = new Path();
    private final Path edgePath = new Path();

    private final Cat cat;
    public final IconSnow icons;
    public final NewYear newYear;
    private final Meadow meadow;
    private final Birds birds;

    public SnowEngine(float dp) {
        this.dp = dp;
        flakePaint.setColor(0xFFFFFFFF);
        shadowPaint.setColor(0xFF2E3D58);
        rainPaint.setColor(0xFFB8CDE6);
        rainPaint.setStrokeWidth(1.3f * dp);
        rainPaint.setStrokeCap(Paint.Cap.ROUND);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(1.1f * dp);
        edgePaint.setColor(0xFF9DB4D3);
        iciclePaint.setColor(0xFFE4F1FF);
        cat = new Cat(dp);
        icons = new IconSnow(dp);
        newYear = new NewYear(dp);
        meadow = new Meadow(dp);
        birds = new Birds(dp);
    }

    public boolean isSpring() {
        return season == Season.SPRING;
    }

    /** Switches season; snow piles from winter do not carry over into spring. */
    public void setSeason(Season s) {
        if (s != season) {
            season = s;
            clearDrifts();
        }
    }

    /** Top of the meadow grass at x (where birds stand). */
    float meadowTop(float x) {
        return h - bottomInset - (4 + 10 * growth) * dp;
    }

    /** Fireworks for the given number of seconds (also runs by itself at New Year's midnight). */
    public void launchFireworks(float seconds) {
        newYear.launch(seconds);
    }

    public boolean fireworksActive() {
        return newYear.fireworksActive();
    }

    public int width() { return w; }
    public int height() { return h; }

    public void resize(int width, int height) {
        if (width <= 0 || height <= 0) return;
        boolean first = w == 0;
        w = width;
        h = height;
        colW = 4f * dp;
        cols = Math.max(2, (int) Math.ceil(w / colW) + 1);
        drift = new float[cols];
        ledge = new float[cols];
        int n = Math.max(1, (int) (w / (26 * dp)));
        icicleX = new float[n];
        icicleLen = new float[n];
        for (int i = 0; i < n; i++) {
            icicleX[i] = (i + 0.2f + rnd.nextFloat() * 0.6f) * w / n;
            icicleLen[i] = 0.35f + rnd.nextFloat() * 0.65f;
        }
        driftPaint.setShader(new LinearGradient(0, h - maxDriftDp * dp, 0, h,
                0xFFFFFFFF, 0xFFDCE7F4, Shader.TileMode.CLAMP));
        // Spread existing flakes over the new area so the screen is not empty after rotation.
        for (int i = 0; i < active; i++) {
            fx[i] = rnd.nextFloat() * w;
            fy[i] = rnd.nextFloat() * h;
        }
        cat.reset(w, rnd);
        if (first) active = 0;
    }

    /** Clears the drifts with a short burst of fast melting (used on shake). */
    public void shake() {
        shakeTimer = 0.9f;
    }

    public void clearDrifts() {
        java.util.Arrays.fill(drift, 0f);
        java.util.Arrays.fill(ledge, 0f);
    }

    private int targetCount() {
        if (w == 0) return 0;
        float areaDp = (w / dp) * (h / dp);
        float areaFactor = areaDp / (400f * 860f);
        int base = mode == MODE_RAIN ? 260 : (isSpring() ? 170 : 380);
        int n = (int) (intensity * base * areaFactor * density);
        return Math.max(0, Math.min(MAX, n));
    }

    private void spawn(int i, boolean anywhere) {
        float depth = rnd.nextFloat();
        depth = depth * depth; // more small, distant flakes
        if (mode == MODE_RAIN) {
            fr[i] = (0.6f + depth * 0.8f) * dp;
            fv[i] = (650f + depth * 450f) * dp;
        } else if (isSpring()) {
            fr[i] = (2.2f + depth * 2.6f) * dp * sizeScale;
            fv[i] = (26f + depth * 34f + rnd.nextFloat() * 8f) * dp;
        } else {
            fr[i] = (1.1f + depth * 3.4f) * dp * sizeScale;
            fv[i] = (32f + depth * 55f + rnd.nextFloat() * 10f) * dp;
        }
        fx[i] = rnd.nextFloat() * w;
        fy[i] = anywhere ? rnd.nextFloat() * h : -fr[i] - rnd.nextFloat() * 40f * dp;
        fph[i] = rnd.nextFloat() * 6.283f;
        famp[i] = (6f + rnd.nextFloat() * 22f) * dp * (0.5f + depth) * (isSpring() ? 1.8f : 1f);
        ffreq[i] = 0.6f + rnd.nextFloat() * 1.4f;
    }

    public void update(float dt) {
        if (w == 0) return;
        if (dt > 0.06f) dt = 0.06f;
        time += dt;

        int target = targetCount();
        if (active < target) {
            // Fill gradually so a mode switch does not pop in hundreds of flakes at once,
            // except on the very first frame.
            boolean initial = active == 0;
            int add = initial ? target : Math.max(1, (int) (target * dt * 0.6f));
            for (int k = 0; k < add && active < target; k++) spawn(active++, initial);
        } else if (active > target) {
            active = Math.max(target, active - Math.max(1, (int) (active * dt)));
        }

        float gust = (float) (Math.sin(time * 0.23) * Math.sin(time * 0.61)) * 22f * dp
                * (Math.abs(userWind + weatherWind) + 0.35f);
        windNow = (userWind + weatherWind) * 85f * dp + tiltWind * 130f * dp + gust;

        float speed = speedScale;
        float bottom = h - bottomInset;
        float ledgeY = topInset;
        float maxDrift = maxDriftDp * dp;
        float maxLedge = MAX_LEDGE_DP * dp;
        float maxR = 4.5f * dp * sizeScale;

        for (int i = 0; i < active; i++) {
            float prevY = fy[i];
            float vx;
            if (mode == MODE_RAIN) {
                vx = windNow * 1.6f;
                fy[i] += fv[i] * dt * (0.6f + speed * 0.4f);
            } else {
                float depth = Math.min(1f, fr[i] / maxR);
                vx = windNow * (0.45f + depth * 0.55f)
                        + (float) Math.sin(time * ffreq[i] + fph[i]) * famp[i];
                fy[i] += fv[i] * dt * speed;
            }
            fx[i] += vx * dt;
            if (fx[i] < -10 * dp) fx[i] += w + 20 * dp;
            else if (fx[i] > w + 10 * dp) fx[i] -= w + 20 * dp;

            int col = (int) (fx[i] / colW);
            if (col < 0) col = 0;
            if (col >= cols) col = cols - 1;

            // Snow cap under the status bar: a small share of flakes gets caught on it.
            if (ledgeEnabled && mode == MODE_SNOW && !isSpring() && ledgeY > 0) {
                float surface = ledgeY - ledge[col];
                if (prevY < surface && fy[i] >= surface && rnd.nextFloat() < 0.07f) {
                    if (ledge[col] < maxLedge) deposit(ledge, col, fr[i], maxLedge);
                    spawn(i, false);
                    continue;
                }
            }

            if (mode == MODE_SNOW && icons.catchFlake(fx[i], prevY, fy[i], fr[i], rnd)) {
                spawn(i, false);
                continue;
            }

            if (driftsEnabled) {
                float surface = bottom - drift[col];
                if (fy[i] >= surface) {
                    if (isSpring()) {
                        // petals just settle into the grass
                    } else if (mode == MODE_SNOW) {
                        if (drift[col] < maxDrift) deposit(drift, col, fr[i], maxDrift);
                    } else {
                        drift[col] = Math.max(0f, drift[col] - 0.25f * dp); // rain washes snow away
                    }
                    spawn(i, false);
                    continue;
                }
            }
            if (fy[i] - fr[i] > h) spawn(i, false);
        }

        if (driftsEnabled || ledgeEnabled) {
            settle(drift, colW * 0.85f);
            settle(ledge, colW * 0.5f);
            float melt = meltRate * dp * dt;
            if (shakeTimer > 0) {
                shakeTimer -= dt;
                melt += 90f * dp * dt;
            }
            if (melt > 0) {
                for (int i = 0; i < cols; i++) {
                    drift[i] = Math.max(0f, drift[i] - melt);
                    ledge[i] = Math.max(0f, ledge[i] - melt * 0.6f);
                }
            }
        }
        {
            float iconMelt = meltRate * dp * dt + (shakeTimer > 0 ? 90f * dp * dt : 0f);
            if (mode == MODE_RAIN) iconMelt += 3f * dp * dt;
            icons.update(dt, iconMelt, shakeTimer > 0);
        }
        if (!driftsEnabled) java.util.Arrays.fill(drift, 0f);
        if (!ledgeEnabled) java.util.Arrays.fill(ledge, 0f);

        // spring: garden growth, birds, the cat goes after birds on the meadow
        growthCheck -= dt;
        if (growthCheck <= 0) {
            growthCheck = 1f;
            if (growthOverride >= 0) {
                growth = growthOverride;
            } else if (springSince > 0) {
                float hours = (System.currentTimeMillis() - springSince) / 3_600_000f;
                float t = Math.max(0f, Math.min(1f, hours / Math.max(0.05f, growHours)));
                // fast start: sprouts show up in the first minutes, then the garden fills in
                growth = (float) Math.sqrt(t);
            } else {
                growth = 0f;
            }
        }
        icons.spring = isSpring();
        icons.growth = growth;
        icons.time = time;
        icons.wind = (userWind + weatherWind) * 0.5f + tiltWind * 0.5f;
        if (isSpring()) {
            birds.enabled = birdsEnabled;
            if (shakeTimer > 0) birds.scare();
            birds.update(dt, w, h, this, mode == MODE_RAIN);
            if (catEnabled) {
                float prey = birds.groundBirdNear(cat.x(), 170 * dp);
                cat.chaseX = prey;
                if (!Float.isNaN(prey)) birds.startleNear(cat.x(), 36 * dp);
            }
        } else {
            birds.enabled = false;
            birds.update(dt, w, h, this, false);
            cat.chaseX = Float.NaN;
        }

        if (catEnabled) cat.update(dt, w, this, rnd);
        newYear.update(dt, w, h);
    }

    /** Ground height (px from the bottom inset) at x, used by the cat. */
    float driftAt(float x) {
        if (cols == 0) return 0;
        int c = (int) (x / colW);
        if (c < 0) c = 0;
        if (c >= cols) c = cols - 1;
        return drift[c];
    }

    float groundY(float x) {
        return h - bottomInset - driftAt(x);
    }

    private void deposit(float[] a, int col, float r, float max) {
        float amount = (float) (Math.PI * r * r) / colW * 0.35f;
        add(a, col, amount * 0.5f, max);
        add(a, col - 1, amount * 0.25f, max);
        add(a, col + 1, amount * 0.25f, max);
    }

    private void add(float[] a, int i, float v, float max) {
        if (i < 0 || i >= a.length) return;
        a[i] = Math.min(max, a[i] + v);
    }

    /** Lets steep slopes slide down so the pile keeps a natural angle of repose. */
    private void settle(float[] a, float lim) {
        int n = a.length;
        for (int pass = 0; pass < 2; pass++) {
            boolean fwd = ((int) (time * 60) + pass) % 2 == 0;
            for (int k = 0; k < n - 1; k++) {
                int i = fwd ? k : n - 2 - k;
                float d = a[i] - a[i + 1];
                if (d > lim) {
                    float m = (d - lim) * 0.5f;
                    a[i] -= m;
                    a[i + 1] += m;
                } else if (d < -lim) {
                    float m = (-d - lim) * 0.5f;
                    a[i] += m;
                    a[i + 1] -= m;
                }
            }
        }
    }

    public void draw(Canvas c) {
        if (w == 0) return;
        int ga = (int) (alpha * 255);

        // Flakes / rain
        if (mode == MODE_RAIN) {
            rainPaint.setAlpha((int) (ga * 0.6f));
            float vx = windNow * 1.6f;
            for (int i = 0; i < active; i++) {
                float len = 0.022f;
                c.drawLine(fx[i], fy[i], fx[i] - vx * len, fy[i] - fv[i] * len, rainPaint);
            }
        } else if (isSpring()) {
            float maxR = 4.8f * dp * sizeScale;
            for (int i = 0; i < active; i++) {
                float depth = Math.min(1f, fr[i] / maxR);
                float r = fr[i];
                float ang = fph[i] + time * ffreq[i] * 1.3f;
                float flip = Math.max(0.25f, Math.abs((float) Math.cos(time * ffreq[i] * 1.7f + fph[i])));
                petalPaint.setColor(PETALS[i & 3]);
                petalPaint.setAlpha((int) (ga * (0.6f + depth * 0.4f)));
                c.save();
                c.translate(fx[i], fy[i]);
                c.rotate((float) Math.toDegrees(ang));
                c.drawOval(-r * 1.5f, -r * 0.9f * flip, r * 1.5f, r * 0.9f * flip, petalPaint);
                c.restore();
            }
        } else {
            float maxR = 4.5f * dp * sizeScale;
            for (int i = 0; i < active; i++) {
                float depth = Math.min(1f, fr[i] / maxR);
                int a = (int) (ga * (0.45f + depth * 0.55f));
                // A faint dark rim keeps flakes visible over white screens.
                shadowPaint.setAlpha(a / 5);
                c.drawCircle(fx[i], fy[i], fr[i] + 0.9f * dp, shadowPaint);
                flakePaint.setAlpha(a);
                c.drawCircle(fx[i], fy[i], fr[i], flakePaint);
            }
        }

        icons.draw(c, ga);
        if (isSpring()) {
            if (driftsEnabled) meadow.draw(c, w, h - bottomInset, growth, time,
                    (userWind + weatherWind) * 0.5f + tiltWind * 0.5f, ga);
            if (catEnabled) cat.draw(c, this, ga);
            birds.draw(c, ga);
            return;
        }
        if (driftsEnabled) drawPile(c, drift, h - bottomInset, true, ga);
        if (ledgeEnabled && topInset > 0) {
            drawPile(c, ledge, topInset, false, ga);
            drawIcicles(c, ga);
        }
        if (catEnabled) cat.draw(c, this, ga);
        // garland hangs under the status bar (or near the top when there is none, e.g. previews)
        newYear.draw(c, w, h, topInset > 0 ? topInset : 6 * dp, (int) (alpha * 255));
    }

    private void drawPile(Canvas c, float[] a, float base, boolean bottomPile, int ga) {
        float max = 0;
        for (float v : a) if (v > max) max = v;
        if (max < 0.5f) return;

        fillPath.rewind();
        edgePath.rewind();
        fillPath.moveTo(0, base);
        float y0 = base - a[0];
        fillPath.lineTo(0, y0);
        edgePath.moveTo(0, y0);
        for (int i = 0; i < cols - 1; i++) {
            float x1 = i * colW, yA = base - a[i];
            float x2 = (i + 1) * colW, yB = base - a[i + 1];
            float mx = (x1 + x2) / 2, my = (yA + yB) / 2;
            fillPath.quadTo(x1, yA, mx, my);
            edgePath.quadTo(x1, yA, mx, my);
        }
        float yl = base - a[cols - 1];
        fillPath.lineTo(w, yl);
        edgePath.lineTo(w, yl);
        fillPath.lineTo(w, base);
        fillPath.close();

        driftPaint.setAlpha(Math.min(255, (int) (ga * 1.05f)));
        if (!bottomPile) {
            Shader s = driftPaint.getShader();
            driftPaint.setShader(null);
            driftPaint.setColor(0xFFF6FAFF);
            driftPaint.setAlpha(ga);
            c.drawPath(fillPath, driftPaint);
            driftPaint.setShader(s);
        } else {
            c.drawPath(fillPath, driftPaint);
        }
        edgePaint.setAlpha((int) (ga * 0.55f));
        c.drawPath(edgePath, edgePaint);
    }

    private void drawIcicles(Canvas c, int ga) {
        iciclePaint.setAlpha((int) (ga * 0.9f));
        for (int i = 0; i < icicleX.length; i++) {
            float x = icicleX[i];
            float snow = ledge[Math.min(cols - 1, Math.max(0, (int) (x / colW)))];
            if (snow < 3 * dp) continue;
            float len = Math.min(snow * 1.4f, 16 * dp) * icicleLen[i];
            float half = 1.6f * dp + len * 0.08f;
            fillPath.rewind();
            fillPath.moveTo(x - half, topInset - 0.5f * dp);
            fillPath.lineTo(x + half, topInset - 0.5f * dp);
            fillPath.lineTo(x, topInset + len);
            fillPath.close();
            c.drawPath(fillPath, iciclePaint);
        }
    }
}
