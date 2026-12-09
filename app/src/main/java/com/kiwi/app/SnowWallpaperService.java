package com.kiwi.app;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.view.SurfaceHolder;

/** Live wallpaper: a winter town at night with the same snowfall and drifts as the overlay. */
public class SnowWallpaperService extends WallpaperService {

    @Override
    public Engine onCreateEngine() {
        return new SnowWallpaperEngine();
    }

    private class SnowWallpaperEngine extends Engine
            implements SharedPreferences.OnSharedPreferenceChangeListener {
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final float dp = getResources().getDisplayMetrics().density;
        private final SnowEngine snow = new SnowEngine(dp);
        private final WinterScene scene = new WinterScene();
        private final SharedPreferences prefs = Prefs.get(SnowWallpaperService.this);
        private boolean visible;
        private long last;
        private float time;
        private int w, h;

        private final Runnable frame = this::drawFrame;

        @Override
        public void onCreate(SurfaceHolder holder) {
            super.onCreate(holder);
            apply();
            prefs.registerOnSharedPreferenceChangeListener(this);
        }

        private void apply() {
            Prefs.applyTo(snow, prefs, false);
            snow.maxDriftDp = 90f;
            // The town already has its lights; fireworks still go off at midnight.
            snow.newYear.garland = false;
            scene.spring = snow.isSpring();
        }

        @Override
        public void onSharedPreferenceChanged(SharedPreferences p, String key) {
            apply();
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            w = width;
            h = height;
            snow.resize(width, height);
            drawFrame();
        }

        @Override
        public void onVisibilityChanged(boolean v) {
            visible = v;
            handler.removeCallbacks(frame);
            if (v) {
                last = 0;
                drawFrame();
            }
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder holder) {
            visible = false;
            handler.removeCallbacks(frame);
            super.onSurfaceDestroyed(holder);
        }

        @Override
        public void onDestroy() {
            handler.removeCallbacks(frame);
            prefs.unregisterOnSharedPreferenceChangeListener(this);
            super.onDestroy();
        }

        private void drawFrame() {
            if (w == 0 || h == 0) return;
            long now = SystemClock.uptimeMillis();
            float dt = last == 0 ? 0.033f : (now - last) / 1000f;
            last = now;
            time += dt;
            snow.update(dt);

            SurfaceHolder holder = getSurfaceHolder();
            Canvas c = null;
            try {
                c = holder.lockHardwareCanvas();
            } catch (Exception e) {
                c = null;
            }
            if (c == null) {
                try { c = holder.lockCanvas(); } catch (Exception ignored) {}
            }
            if (c != null) {
                try {
                    c.drawBitmap(scene.bitmap(w, h, dp), 0, 0, null);
                    scene.drawStars(c, w, h, dp, time);
                    snow.draw(c);
                } finally {
                    try { holder.unlockCanvasAndPost(c); } catch (Exception ignored) {}
                }
            }
            handler.removeCallbacks(frame);
            if (visible) handler.postDelayed(frame, Prefs.bool(prefs, Prefs.FPS60) ? 16 : 33);
        }
    }
}
