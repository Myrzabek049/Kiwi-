package com.kiwi.app;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Little birds that fly across the screen, sometimes land on an icon or on the meadow,
 * hop and peck for a while, then fly away. A shake (or the cat) scares them off.
 */
final class Birds {
    private static final int FLY = 0, APPROACH = 1, SIT = 2, LEAVE = 3;

    /** Colour schemes: back, belly, wing, beak. */
    private static final int[][] KINDS = {
            {0xFF8A5A3B, 0xFFE9D3B6, 0xFF5E3B24, 0xFF3A2A20},   // sparrow
            {0xFF3F6FB5, 0xFFF5D547, 0xFF2D4F86, 0xFF222222},   // blue tit
            {0xFF243556, 0xFFF4F1EA, 0xFF16223A, 0xFF1A1A1A},   // swallow
            {0xFF56606B, 0xFFE8584A, 0xFF2E353D, 0xFF1C1C1C},   // robin-ish
    };

    private static final class Bird {
        float x, y, vx, vy;
        int dir;
        int state;
        float timer;
        float flap;
        int kind;
        float bob;
        // perch
        Object pad;      // icon pad, or null for the meadow
        float perchFrac; // position along the icon (0..1)
        float perchX, perchY;
        float hop;       // vertical hop offset while sitting
        float peck;      // 0..1 head down
        float speed;
    }

    boolean enabled = true;
    private final float dp;
    private final Random rnd = new Random();
    private final List<Bird> birds = new ArrayList<>();
    private float spawnTimer = 2f;
    private boolean scare;

    private final Paint back = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint belly = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint beak = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eye = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint leg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    Birds(float dp) {
        this.dp = dp;
        eye.setColor(0xFF111111);
        leg.setColor(0xFF6B4A2E);
        leg.setStrokeWidth(0.9f * dp);
        leg.setStrokeCap(Paint.Cap.ROUND);
    }

    /** Everyone takes off. */
    void scare() {
        scare = true;
    }

    /** X of a bird sitting on the meadow near x (within range), or NaN. */
    float groundBirdNear(float x, float range) {
        float best = Float.NaN, bd = range;
        for (Bird b : birds) {
            if ((b.state == SIT || b.state == APPROACH) && b.pad == null) {
                float d = Math.abs(b.perchX - x);
                if (d < bd) {
                    bd = d;
                    best = b.perchX;
                }
            }
        }
        return best;
    }

    /** Scares birds on the meadow close to x (the cat got too near). */
    void startleNear(float x, float range) {
        for (Bird b : birds) {
            if (b.state == SIT && b.pad == null && Math.abs(b.perchX - x) < range) takeOff(b);
        }
    }

    void update(float dt, int w, int h, SnowEngine e, boolean rain) {
        if (!enabled || w == 0) {
            birds.clear();
            return;
        }
        int max = Math.max(2, Math.min(5, (int) (w / dp / 120f)));
        spawnTimer -= dt;
        if (spawnTimer <= 0 && !rain) {
            spawnTimer = 5f + rnd.nextFloat() * 9f;
            if (birds.size() < max) spawn(w, h);
        }

        for (int i = birds.size() - 1; i >= 0; i--) {
            Bird b = birds.get(i);
            b.flap += dt * (b.state == SIT ? 0 : (b.state == APPROACH ? 16f : 13f));
            if (scare && (b.state == SIT || b.state == APPROACH)) takeOff(b);

            switch (b.state) {
                case FLY: {
                    b.bob += dt;
                    b.x += b.vx * dt;
                    b.y += (float) Math.sin(b.bob * 2.2f) * 18 * dp * dt;
                    b.timer -= dt;
                    if (b.timer <= 0) {
                        b.timer = 1.5f + rnd.nextFloat() * 2f;
                        if (rnd.nextFloat() < 0.45f) choosePerch(b, w, h, e);
                    }
                    if (b.x < -40 * dp || b.x > w + 40 * dp) birds.remove(i);
                    break;
                }
                case APPROACH: {
                    if (!refreshPerch(b, e, h)) {
                        takeOff(b);
                        break;
                    }
                    float dx = b.perchX - b.x, dy = b.perchY - b.y;
                    float dist = (float) Math.sqrt(dx * dx + dy * dy);
                    float sp = Math.max(40 * dp, Math.min(b.speed, dist * 2.2f));
                    if (dist < 2 * dp) {
                        b.state = SIT;
                        b.x = b.perchX;
                        b.y = b.perchY;
                        b.timer = 4f + rnd.nextFloat() * 9f;
                    } else {
                        b.x += dx / dist * sp * dt;
                        b.y += dy / dist * sp * dt;
                        if (Math.abs(dx) > 2 * dp) b.dir = dx > 0 ? 1 : -1;
                    }
                    break;
                }
                case SIT: {
                    if (!refreshPerch(b, e, h)) {
                        takeOff(b);
                        break;
                    }
                    b.x = b.perchX;
                    b.timer -= dt;
                    // hop now and then, peck, turn around
                    if (b.hop > 0 || rnd.nextFloat() < dt * 0.5f) {
                        b.hop += dt * 9f;
                        if (b.hop > (float) Math.PI) b.hop = 0;
                    }
                    if (rnd.nextFloat() < dt * 0.4f) b.dir = -b.dir;
                    if (rnd.nextFloat() < dt * 0.8f) b.peck = 1f;
                    b.peck = Math.max(0, b.peck - dt * 3f);
                    b.y = b.perchY - (float) Math.sin(b.hop) * 4 * dp;
                    if (b.timer <= 0) takeOff(b);
                    break;
                }
                default: { // LEAVE
                    b.vy -= 60 * dp * dt;
                    b.x += b.vx * dt;
                    b.y += b.vy * dt;
                    if (b.x < -40 * dp || b.x > w + 40 * dp || b.y < -40 * dp) birds.remove(i);
                }
            }
        }
        scare = false;
    }

    private void spawn(int w, int h) {
        Bird b = new Bird();
        b.dir = rnd.nextBoolean() ? 1 : -1;
        b.x = b.dir > 0 ? -30 * dp : w + 30 * dp;
        b.y = h * (0.15f + rnd.nextFloat() * 0.45f);
        b.speed = (90 + rnd.nextFloat() * 60) * dp;
        b.vx = b.dir * b.speed;
        b.kind = rnd.nextInt(KINDS.length);
        b.state = FLY;
        b.timer = 0.8f + rnd.nextFloat();
        b.flap = rnd.nextFloat() * 6f;
        birds.add(b);
    }

    private void choosePerch(Bird b, int w, int h, SnowEngine e) {
        Object pad = e.icons.randomPad(rnd);
        if (pad != null && rnd.nextFloat() < 0.75f) {
            b.pad = pad;
            b.perchFrac = 0.3f + rnd.nextFloat() * 0.4f;
        } else if (e.driftsEnabled) {
            b.pad = null;
            // land ahead of the bird so it does not turn back sharply
            float ahead = b.x + b.dir * (60 + rnd.nextFloat() * 160) * dp;
            b.perchX = Math.max(20 * dp, Math.min(w - 20 * dp, ahead));
        } else {
            return;
        }
        if (refreshPerch(b, e, h)) b.state = APPROACH;
    }

    /** Updates the perch point; false if the perch is gone (icons moved or hidden). */
    private boolean refreshPerch(Bird b, SnowEngine e, int h) {
        if (b.pad != null) {
            float px = e.icons.perchX(b.pad, b.perchFrac);
            float py = e.icons.perchY(b.pad, b.perchFrac);
            if (Float.isNaN(px) || Float.isNaN(py)) return false;
            b.perchX = px;
            b.perchY = py;
        } else {
            b.perchY = e.meadowTop(b.perchX) + 2 * dp;
        }
        return true;
    }

    private void takeOff(Bird b) {
        b.state = LEAVE;
        b.pad = null;
        b.hop = 0;
        if (rnd.nextFloat() < 0.5f) b.dir = -b.dir;
        b.vx = b.dir * b.speed;
        b.vy = -90 * dp;
    }

    void draw(Canvas c, int alpha) {
        for (Bird b : birds) drawBird(c, b, alpha);
    }

    private void drawBird(Canvas c, Bird b, int alpha) {
        int[] k = KINDS[b.kind];
        back.setColor(k[0]);
        belly.setColor(k[1]);
        wing.setColor(k[2]);
        beak.setColor(0xFFE8A33A);
        back.setAlpha(alpha);
        belly.setAlpha(alpha);
        wing.setAlpha(alpha);
        beak.setAlpha(alpha);
        eye.setAlpha(alpha);
        leg.setAlpha(alpha);

        float u = dp;
        boolean sitting = b.state == SIT;
        c.save();
        c.translate(b.x, b.y);
        c.scale(b.dir, 1);

        if (sitting) {
            // legs
            c.drawLine(-1 * u, -3 * u, -1.5f * u, 0, leg);
            c.drawLine(1.5f * u, -3 * u, 1.2f * u, 0, leg);
            c.translate(0, -3 * u);
        }
        // tail
        path.rewind();
        path.moveTo(-5 * u, -3 * u);
        path.lineTo(-11 * u, sitting ? -1 * u : -4.5f * u);
        path.lineTo(-10 * u, sitting ? 1 * u : -2 * u);
        path.close();
        c.drawPath(path, wing);
        // body
        c.drawOval(-7 * u, -7 * u, 5 * u, 0, back);
        c.drawOval(-4 * u, -4.2f * u, 4.5f * u, 0, belly);
        // head (lowered while pecking)
        float hx = 5 * u, hy = -6.5f * u + b.peck * 4 * u;
        c.drawCircle(hx, hy, 3.4f * u, back);
        c.drawCircle(hx + 1.3f * u, hy - 0.6f * u, 0.75f * u, eye);
        path.rewind();
        path.moveTo(hx + 2.8f * u, hy - 0.8f * u);
        path.lineTo(hx + 5.6f * u, hy + 0.2f * u);
        path.lineTo(hx + 2.8f * u, hy + 1f * u);
        path.close();
        c.drawPath(path, beak);
        // wing
        path.rewind();
        if (sitting) {
            c.drawOval(-6 * u, -6 * u, 2 * u, -2 * u, wing);
        } else {
            float f = (float) Math.sin(b.flap);
            float tipY = -4 * u - f * 9 * u;
            path.moveTo(-3 * u, -4 * u);
            path.quadTo(-1 * u, tipY - 2 * u, 3 * u, tipY);
            path.lineTo(2 * u, -4 * u);
            path.close();
            c.drawPath(path, wing);
        }
        c.restore();
    }
}
