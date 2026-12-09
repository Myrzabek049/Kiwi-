package com.kiwi.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.service.quicksettings.TileService;
import android.view.Gravity;
import android.view.WindowManager;

import java.util.HashSet;
import java.util.Set;

/**
 * Keeps a full-screen, touch-through window with falling snow on top of every app.
 * Runs as a foreground service so the system does not kill it.
 */
public class OverlayService extends Service
        implements SharedPreferences.OnSharedPreferenceChangeListener, SensorEventListener,
        IconSurfaces.Listener {

    public static final String ACTION_STOP = "com.kiwi.app.STOP_SNOW";
    private static final String CHANNEL = "snow";
    private static final int NOTIF_ID = 1;
    private static final long WEATHER_EVERY_MS = 30 * 60 * 1000L;

    private static OverlayService instance;

    private WindowManager wm;
    private SnowView view;
    private SharedPreferences prefs;
    private SensorManager sensors;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private float gx, gy, gz;
    private long lastShake;

    // ---- which app is in front: snow hides in apps and games unless allowed ----
    private UsageStatsManager usage;
    private Set<String> launchers = new HashSet<>();
    private String foreground;
    private long lastQuery;
    private boolean snowVisible = true;
    private boolean screenOn = true;

    private final Runnable foregroundTick = new Runnable() {
        @Override
        public void run() {
            checkForeground();
            handler.postDelayed(this, 700);
        }
    };

    private final Runnable weatherTick = new Runnable() {
        @Override
        public void run() {
            if (Prefs.bool(prefs, Prefs.WEATHER_ON)) Weather.refresh(OverlayService.this, null);
            handler.postDelayed(this, WEATHER_EVERY_MS);
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (view == null) return;
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                screenOn = false;
                view.stop();
                stopSensors();
                handler.removeCallbacks(foregroundTick);
            } else {
                screenOn = true;
                if (snowVisible) view.start();
                startSensors();
                handler.removeCallbacks(foregroundTick);
                handler.post(foregroundTick);
            }
        }
    };

    public static boolean isRunning() {
        return instance != null;
    }

    /** Starts fireworks on the overlay (from the app's button). @return false if the snow is off */
    public static boolean fireworks(float seconds) {
        if (instance == null || instance.view == null) return false;
        instance.view.engine.launchFireworks(seconds);
        instance.setSnowVisible(true);
        return true;
    }

    /** Shakes the snow off (from the app's button). */
    public static void shakeOff() {
        if (instance != null && instance.view != null) instance.view.engine.shake();
    }

    public static void start(Context c) {
        c.startForegroundService(new Intent(c, OverlayService.class));
        Prefs.get(c).edit().putBoolean(Prefs.SNOW_ON, true).apply();
        TileService.requestListeningState(c, new android.content.ComponentName(c, SnowTileService.class));
    }

    public static void stop(Context c) {
        Prefs.get(c).edit().putBoolean(Prefs.SNOW_ON, false).apply();
        c.stopService(new Intent(c, OverlayService.class));
        TileService.requestListeningState(c, new android.content.ComponentName(c, SnowTileService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        prefs = Prefs.get(this);
        startInForeground();

        if (!Settings.canDrawOverlays(this)) {
            prefs.edit().putBoolean(Prefs.SNOW_ON, false).apply();
            stopSelf();
            return;
        }

        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        view = new SnowView(this);
        applyPrefs();
        updateInsets();

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        // Android 12+ only lets touches pass through an overlay whose opacity is at most 0.8.
        lp.alpha = 0.8f;
        lp.setTitle("Kiwi");
        try {
            wm.addView(view, lp);
        } catch (Exception e) {
            view = null;
            prefs.edit().putBoolean(Prefs.SNOW_ON, false).apply();
            stopSelf();
            return;
        }

        prefs.registerOnSharedPreferenceChangeListener(this);
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screenReceiver, f);
        startSensors();
        handler.post(weatherTick);

        usage = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
        launchers = AppFilter.launchers(this);
        handler.post(foregroundTick);
        IconSurfaces.setListener(this);
    }

    @Override
    public void onIcons(java.util.List<android.graphics.RectF> rects, java.util.List<String> keys, boolean stable) {
        if (view == null) return;
        if (!stable || rects.isEmpty()) {
            view.engine.icons.hide();
            return;
        }
        int[] loc = new int[2];
        view.getLocationOnScreen(loc);
        for (android.graphics.RectF r : rects) r.offset(-loc[0], -loc[1]);
        view.engine.icons.setIcons(rects, keys);
    }

    private void checkForeground() {
        if (view == null) return;
        // Fireworks are shown everywhere, even inside apps and games.
        if (view.engine.fireworksActive()
                || (Prefs.bool(prefs, Prefs.FIREWORKS_ON) && NewYear.isMidnightWindow())) {
            setSnowVisible(true);
            return;
        }
        if (!Prefs.bool(prefs, Prefs.APP_FILTER_ON)) {
            setSnowVisible(true);
            return;
        }
        if (IconSurfaces.connected && IconSurfaces.foreground != null) {
            setSnowVisible(AppFilter.snowAllowedIn(this, prefs, launchers, IconSurfaces.foreground));
            return;
        }
        if (!AppFilter.hasUsageAccess(this)) {
            setSnowVisible(true);
            return;
        }
        long now = System.currentTimeMillis();
        long from = lastQuery == 0 ? now - 10 * 60_000L : lastQuery - 2000;
        lastQuery = now;
        try {
            UsageEvents events = usage.queryEvents(from, now);
            UsageEvents.Event e = new UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(e);
                // MOVE_TO_FOREGROUND has the same value as ACTIVITY_RESUMED on newer systems.
                @SuppressWarnings("deprecation")
                int fg = UsageEvents.Event.MOVE_TO_FOREGROUND;
                if (e.getEventType() == fg) foreground = e.getPackageName();
            }
        } catch (Exception ignored) {
        }
        setSnowVisible(AppFilter.snowAllowedIn(this, prefs, launchers, foreground));
    }

    private void setSnowVisible(boolean visible) {
        if (visible == snowVisible || view == null) return;
        snowVisible = visible;
        view.animate().cancel();
        if (visible) {
            if (screenOn) view.start();
            view.animate().alpha(1f).setDuration(350).start();
        } else {
            view.animate().alpha(0f).setDuration(250).withEndAction(() -> {
                if (!snowVisible && view != null) view.stop();
            }).start();
        }
    }

    private void startInForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Снег на экране",
                NotificationManager.IMPORTANCE_MIN);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private Notification buildNotification() {
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), flags);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, OverlayService.class).setAction(ACTION_STOP), flags);
        String text = Prefs.bool(Prefs.get(this), Prefs.WEATHER_ON)
                ? Weather.summary(Prefs.get(this))
                : (Season.current(Prefs.get(this)) == Season.SPRING
                    ? "Весна на экране" : "Снег идёт поверх всех приложений");
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_snowflake)
                .setContentTitle("Kiwi")
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Выключить", stop).build())
                .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stop(this);
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void applyPrefs() {
        if (view == null) return;
        Prefs.applyTo(view.engine, prefs, true);
        view.setFpsLimit(Prefs.bool(prefs, Prefs.FPS60) ? 60 : 30);
    }

    private void updateInsets() {
        if (view == null) return;
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        view.engine.topInset = id > 0 ? getResources().getDimensionPixelSize(id) : 0;
        view.engine.bottomInset = 0;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        updateInsets();
        launchers = AppFilter.launchers(this);
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        applyPrefs();
        if (key != null && key.startsWith("w_")) {
            getSystemService(NotificationManager.class).notify(NOTIF_ID, buildNotification());
        }
        if (Prefs.WEATHER_ON.equals(key) && Prefs.bool(p, Prefs.WEATHER_ON)) {
            Weather.refresh(this, null);
        }
        if (Prefs.MOTION_ON.equals(key)) {
            stopSensors();
            startSensors();
        }
    }

    // ---- motion: tilt the phone to blow the snow, shake it to clear the drifts ----

    private void startSensors() {
        if (!Prefs.bool(prefs, Prefs.MOTION_ON)) return;
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        Sensor acc = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (acc != null) sensors.registerListener(this, acc, SensorManager.SENSOR_DELAY_UI);
    }

    private void stopSensors() {
        if (sensors != null) sensors.unregisterListener(this);
        if (view != null) view.engine.tiltWind = 0;
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        float ax = e.values[0], ay = e.values[1], az = e.values[2];
        // Low-pass to get gravity, the rest is the user's motion.
        gx = gx * 0.85f + ax * 0.15f;
        gy = gy * 0.85f + ay * 0.15f;
        gz = gz * 0.85f + az * 0.15f;
        float lx = ax - gx, ly = ay - gy, lz = az - gz;
        float motion = (float) Math.sqrt(lx * lx + ly * ly + lz * lz);
        long now = System.currentTimeMillis();
        if (motion > 13f && now - lastShake > 1500) {
            lastShake = now;
            if (view != null) view.engine.shake();
        }
        if (view != null) {
            int rot = wm.getDefaultDisplay().getRotation();
            float side;
            switch (rot) {
                case 1: side = gy; break;      // ROTATION_90
                case 2: side = -gx; break;     // ROTATION_180
                case 3: side = -gy; break;     // ROTATION_270
                default: side = -gx;
            }
            // Ignore small tilts so a phone held casually does not blow the snow sideways.
            float tilt = side / 9.81f;
            float dead = 0.25f;
            tilt = Math.abs(tilt) < dead ? 0 : (tilt - Math.signum(tilt) * dead) / (1 - dead);
            view.engine.tiltWind = Prefs.clamp(tilt * 1.5f, -1.2f, 1.2f);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override
    public void onDestroy() {
        instance = null;
        IconSurfaces.setListener(null);
        handler.removeCallbacksAndMessages(null);
        stopSensors();
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(this);
        if (view != null) {
            try { unregisterReceiver(screenReceiver); } catch (Exception ignored) {}
            view.stop();
            try { wm.removeView(view); } catch (Exception ignored) {}
            view = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
