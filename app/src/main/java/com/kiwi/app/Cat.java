package com.kiwi.app;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import java.util.Random;

/** A little ginger cat that wanders along the snow drifts, sits down and dozes off. */
final class Cat {
    private static final int WALK = 0, SIT = 1, SLEEP = 2;

    private final float u; // size unit, ~1dp
    private float x;
    private int dir = 1;
    private int state = WALK;
    private float timer = 6f;
    private float legPhase;
    private float t;
    private float snowOnBack; // white cap that grows while the cat sits still
    /** Spring: x of a bird on the meadow to sneak up on, or NaN. */
    float chaseX = Float.NaN;

    float x() {
        return x;
    }

    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint limb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tail = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eye = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint nose = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint snow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint zzz = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    Cat(float dp) {
        u = dp * 1.05f;
        body.setColor(0xFFE9A55E);
        dark.setColor(0xFFC77B35);
        dark.setStyle(Paint.Style.STROKE);
        dark.setStrokeCap(Paint.Cap.ROUND);
        dark.setStrokeWidth(1.6f * u);
        limb.setColor(0xFFE9A55E);
        limb.setStyle(Paint.Style.STROKE);
        limb.setStrokeCap(Paint.Cap.ROUND);
        limb.setStrokeWidth(3.4f * u);
        tail.set(limb);
        tail.setStrokeWidth(3.6f * u);
        eye.setColor(0xFF2A2420);
        eye.setStrokeWidth(1.2f * u);
        eye.setStrokeCap(Paint.Cap.ROUND);
        nose.setColor(0xFFF08A9A);
        snow.setColor(0xFFFFFFFF);
        zzz.setColor(0xFFDDE8FF);
        zzz.setTextSize(9 * u);
        zzz.setFakeBoldText(true);
    }

    void reset(int w, Random rnd) {
        x = w * (0.2f + rnd.nextFloat() * 0.6f);
        dir = rnd.nextBoolean() ? 1 : -1;
        state = WALK;
        timer = 4f + rnd.nextFloat() * 5f;
    }

    void update(float dt, int w, SnowEngine e, Random rnd) {
        t += dt;
        timer -= dt;
        if (!Float.isNaN(chaseX) && Math.abs(chaseX - x) > 20 * u) {
            if (state != WALK) state = WALK;
            dir = chaseX > x ? 1 : -1;
            timer = Math.max(timer, 2f);
        }
        if (state == WALK) {
            float speed = (Float.isNaN(chaseX) ? 30f : 48f) * u;
            float ahead = e.driftAt(x + dir * 12 * u) - e.driftAt(x);
            if (ahead > 0) speed *= 0.65f; // climbing up a drift is slower
            x += dir * speed * dt;
            legPhase += dt * 9f;
            snowOnBack = Math.max(0f, snowOnBack - dt * 2f);
            float margin = 24 * u;
            if (x < margin) { x = margin; dir = 1; }
            if (x > w - margin) { x = w - margin; dir = -1; }
            if (timer <= 0) {
                state = rnd.nextFloat() < 0.75f ? SIT : SLEEP;
                timer = state == SIT ? 3f + rnd.nextFloat() * 5f : 6f + rnd.nextFloat() * 8f;
            }
        } else {
            if (e.mode == SnowEngine.MODE_SNOW && !e.isSpring() && e.intensity > 0.05f) {
                snowOnBack = Math.min(1f, snowOnBack + dt * 0.04f * (0.5f + e.intensity));
            }
            if (timer <= 0) {
                state = WALK;
                timer = 4f + rnd.nextFloat() * 8f;
                if (rnd.nextFloat() < 0.5f) dir = -dir;
            }
        }
    }

    void draw(Canvas c, SnowEngine e, int alpha) {
        float ground = e.groundY(x) + Math.min(e.driftAt(x) * 0.25f, 5 * u); // paws sink into the snow
        setAlpha(alpha);
        c.save();
        c.translate(x, ground);
        c.scale(dir, 1);

        boolean resting = state != WALK;
        float bodyDrop = resting ? 4 * u : 0;
        float breathe = resting ? (float) Math.sin(t * 2.2) * 0.5f * u : 0;

        // tail
        float sway = (float) Math.sin(t * (resting ? 1.3 : 3.0)) * 4 * u;
        path.rewind();
        if (state == SLEEP) {
            path.moveTo(-12 * u, -8 * u);
            path.cubicTo(-20 * u, -6 * u, -18 * u, 0, -6 * u, -1.5f * u);
        } else {
            path.moveTo(-12 * u, -13 * u + bodyDrop);
            path.cubicTo(-22 * u, -15 * u, -20 * u + sway, -30 * u, -15 * u + sway, -32 * u);
        }
        c.drawPath(path, tail);

        // legs
        if (!resting) {
            float s1 = (float) Math.sin(legPhase) * 3.2f * u;
            float s2 = -s1;
            leg(c, -9 * u, s1);
            leg(c, -5 * u, s2);
            leg(c, 6 * u, s2);
            leg(c, 10 * u, s1);
        } else {
            leg(c, 7 * u, 0);
            leg(c, 10 * u, 0);
        }

        // body
        rect.set(-14 * u, -19 * u + bodyDrop - breathe, 13 * u, -6 * u + bodyDrop);
        if (state == SLEEP) rect.set(-14 * u, -13 * u - breathe, 13 * u, -1 * u);
        c.drawOval(rect, body);
        // stripes
        float sy = rect.top;
        c.drawLine(-6 * u, sy + 1.5f * u, -4 * u, sy + 5 * u, dark);
        c.drawLine(-1 * u, sy + 1 * u, 1 * u, sy + 5 * u, dark);
        c.drawLine(4 * u, sy + 1.5f * u, 6 * u, sy + 5 * u, dark);
        // snow on the back
        if (snowOnBack > 0.05f) {
            snow.setAlpha((int) (alpha * Math.min(1f, snowOnBack * 1.5f)));
            float sh = 3.5f * u * snowOnBack;
            rect.set(-11 * u, sy - sh, 9 * u, sy + sh * 0.9f + 1 * u);
            c.drawOval(rect, snow);
        }

        // head
        float hx = 14 * u, hy = (state == SLEEP ? -9 * u : -20 * u + bodyDrop);
        if (state == SLEEP) hx = 11 * u;
        c.drawCircle(hx, hy, 7 * u, body);
        // ears
        path.rewind();
        path.moveTo(hx - 5.5f * u, hy - 3.5f * u);
        path.lineTo(hx - 3.5f * u, hy - 11 * u);
        path.lineTo(hx - 0.5f * u, hy - 6 * u);
        path.close();
        path.moveTo(hx + 1 * u, hy - 6.5f * u);
        path.lineTo(hx + 4.5f * u, hy - 11 * u);
        path.lineTo(hx + 6.2f * u, hy - 3.5f * u);
        path.close();
        c.drawPath(path, body);
        // face
        if (state == SLEEP) {
            c.drawLine(hx + 1.5f * u, hy - 0.5f * u, hx + 4 * u, hy - 0.5f * u, eye);
        } else {
            boolean blink = (t % 4.3f) < 0.15f;
            if (blink) c.drawLine(hx + 1.8f * u, hy - 1.5f * u, hx + 4.2f * u, hy - 1.5f * u, eye);
            else c.drawCircle(hx + 3 * u, hy - 1.5f * u, 1.1f * u, eye);
        }
        c.drawCircle(hx + 6.6f * u, hy + 1 * u, 1 * u, nose);
        c.restore();

        if (state == SLEEP) {
            float phase = (t * 0.6f) % 1f;
            zzz.setAlpha((int) (alpha * (1f - phase)));
            float zx = x + dir * 14 * u + phase * 8 * u;
            c.drawText("z", zx, ground - 20 * u - phase * 14 * u, zzz);
        }
    }

    private void leg(Canvas c, float lx, float swing) {
        c.drawLine(lx, -9 * u, lx + swing, -0.5f * u, limb);
    }

    private void setAlpha(int a) {
        body.setAlpha(a);
        dark.setAlpha(a);
        limb.setAlpha(a);
        tail.setAlpha(a);
        eye.setAlpha(a);
        nose.setAlpha(a);
    }
}
