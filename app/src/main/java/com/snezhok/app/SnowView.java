package com.snezhok.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.Choreographer;
import android.view.View;

/** A view that runs a {@link SnowEngine} on the display's frame clock. */
public class SnowView extends View implements Choreographer.FrameCallback {
    public final SnowEngine engine;
    private boolean running;
    private long lastNanos;
    private long lastDrawNanos;
    private int fpsLimit = 30;
    private Bitmap background;
    private final Rect src = new Rect();
    private final Rect dst = new Rect();

    public SnowView(Context context) {
        super(context);
        engine = new SnowEngine(context.getResources().getDisplayMetrics().density);
    }

    public void setFpsLimit(int fps) {
        fpsLimit = fps;
    }

    /** Optional picture drawn under the snow (used by the wallpaper preview). */
    public void setBackgroundBitmap(Bitmap bmp) {
        background = bmp;
        invalidate();
    }

    public void start() {
        if (running) return;
        running = true;
        lastNanos = 0;
        Choreographer.getInstance().postFrameCallback(this);
    }

    public void stop() {
        running = false;
        Choreographer.getInstance().removeFrameCallback(this);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        start();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        engine.resize(w, h);
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        if (!running) return;
        Choreographer.getInstance().postFrameCallback(this);
        long minGap = 1_000_000_000L / Math.max(10, fpsLimit) - 2_000_000L;
        if (lastDrawNanos != 0 && frameTimeNanos - lastDrawNanos < minGap) return;
        float dt = lastNanos == 0 ? 0.016f : (frameTimeNanos - lastNanos) / 1e9f;
        lastNanos = frameTimeNanos;
        lastDrawNanos = frameTimeNanos;
        engine.update(dt);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (background != null) {
            // centre-crop
            float sw = background.getWidth(), sh = background.getHeight();
            float scale = Math.max(getWidth() / sw, getHeight() / sh);
            int cw = (int) (getWidth() / scale), ch = (int) (getHeight() / scale);
            int left = (int) ((sw - cw) / 2), top = (int) ((sh - ch) / 2);
            src.set(left, top, left + cw, top + ch);
            dst.set(0, 0, getWidth(), getHeight());
            canvas.drawBitmap(background, src, dst, null);
        }
        engine.draw(canvas);
    }
}
