package com.kiwi.app;

import android.content.Context;
import android.content.SharedPreferences;

/** All user settings in one place, plus the mapping from settings (and weather) to the snow engine. */
public final class Prefs {
    public static final String FILE = "kiwi";

    public static final String SEASON = "season";
    public static final String SNOW_ON = "snow_on";
    public static final String APP_FILTER_ON = "app_filter_on";
    public static final String ALLOWED_APPS = "allowed_apps";
    public static final String ICONS_ON = "icons_on";
    public static final String ICON_DEBUG = "icon_debug";
    public static final String ICON_OFFSET = "icon_offset"; // 0..100, 50 = no shift
    public static final String GARLAND_ON = "garland_on";
    public static final String BIRDS_ON = "birds_on";
    public static final String SPRING_SINCE = "spring_since"; // ms when the garden started
    public static final String GROW_MINUTES = "grow_minutes"; // minutes to full bloom
    public static final String FIREWORKS_ON = "fireworks_on";
    public static final String ICON_SHAPE = "icon_shape";   // 0 square, 1 rounded, 2 round
    public static final String WEATHER_ON = "weather_on";
    public static final String DRIFTS_ON = "drifts_on";
    public static final String LEDGE_ON = "ledge_on";
    public static final String CAT_ON = "cat_on";
    public static final String MOTION_ON = "motion_on";
    public static final String FPS60 = "fps60";

    public static final String INTENSITY = "intensity"; // 0..100
    public static final String SIZE = "size";           // 0..100
    public static final String SPEED = "speed";         // 0..100
    public static final String WIND = "wind";           // 0..100, 50 = calm
    public static final String OPACITY = "opacity";     // 20..100

    public static final String LAT = "lat";
    public static final String LON = "lon";
    public static final String CITY = "city";
    public static final String W_TEMP = "w_temp";
    public static final String W_CODE = "w_code";
    public static final String W_WIND = "w_wind";
    public static final String W_DIR = "w_dir";
    public static final String W_TIME = "w_time";

    public static final String RADIO_CUSTOM = "radio_custom";

    private Prefs() {}

    public static SharedPreferences get(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static boolean bool(SharedPreferences p, String key) {
        boolean def;
        switch (key) {
            case DRIFTS_ON:
            case LEDGE_ON:
            case CAT_ON:
            case MOTION_ON:
            case APP_FILTER_ON:
            case ICONS_ON:
            case GARLAND_ON:
            case FIREWORKS_ON:
            case BIRDS_ON:
                def = true;
                break;
            default:
                def = false;
        }
        return p.getBoolean(key, def);
    }

    public static int num(SharedPreferences p, String key) {
        int def = key.equals(OPACITY) ? 90 : 50;
        return p.getInt(key, def);
    }

    public static boolean hasLocation(SharedPreferences p) {
        return p.contains(LAT) && p.contains(LON);
    }

    public static boolean hasWeather(SharedPreferences p) {
        return p.contains(W_CODE) && p.contains(W_TEMP);
    }

    /**
     * Copies settings into an engine.
     *
     * @param forOverlay overlay mode draws the ledge (snow cap under the status bar);
     *                   the wallpaper and previews do not.
     */
    public static void applyTo(SnowEngine e, SharedPreferences p, boolean forOverlay) {
        float intensity = num(p, INTENSITY) / 100f;
        e.sizeScale = 0.5f + num(p, SIZE) / 100f * 1.5f;
        e.speedScale = 0.35f + num(p, SPEED) / 100f * 1.65f;
        e.userWind = (num(p, WIND) - 50) / 50f;
        e.alpha = forOverlay ? Math.max(20, num(p, OPACITY)) / 100f : 1f;
        e.driftsEnabled = bool(p, DRIFTS_ON);
        e.ledgeEnabled = forOverlay && bool(p, LEDGE_ON);
        e.catEnabled = bool(p, CAT_ON);
        e.icons.debug = forOverlay && bool(p, ICON_DEBUG);
        Season season = Season.current(p);
        e.setSeason(season);
        boolean winter = season == Season.WINTER;
        e.ledgeEnabled = e.ledgeEnabled && winter;
        e.newYear.garland = winter && bool(p, GARLAND_ON);
        e.birdsEnabled = bool(p, BIRDS_ON);
        e.springSince = p.getLong(SPRING_SINCE, 0);
        e.growHours = growMinutes(p) / 60f;
        e.newYear.midnightShow = bool(p, FIREWORKS_ON);
        int shape = p.getInt(ICON_SHAPE, 1);
        e.icons.cornerFrac = IconSnow.SHAPES[Math.max(0, Math.min(IconSnow.SHAPES.length - 1, shape))];
        e.mode = SnowEngine.MODE_SNOW;
        e.weatherWind = 0f;
        e.meltRate = 0f;

        if (bool(p, WEATHER_ON) && hasWeather(p)) {
            int code = p.getInt(W_CODE, 0);
            float temp = p.getFloat(W_TEMP, -5f);
            float windKmh = p.getFloat(W_WIND, 0f);
            float windDir = p.getFloat(W_DIR, 270f);

            e.mode = Weather.isRain(code) && temp > 1.5f ? SnowEngine.MODE_RAIN : SnowEngine.MODE_SNOW;
            // Weather sets the base strength, the user slider scales it (50% = as is).
            intensity = Weather.intensity(code) * (0.4f + intensity * 1.2f);
            // Meteorological direction is where the wind blows FROM: from the west (270°) pushes flakes right.
            double rad = Math.toRadians(windDir);
            e.weatherWind = clamp((float) (-Math.sin(rad) * windKmh / 30.0), -1.3f, 1.3f);
            e.meltRate = temp > 0 ? 0.25f + temp * 0.12f : 0f;
        }
        e.intensity = clamp(intensity, 0f, 1f);
    }

    public static int growMinutes(SharedPreferences p) {
        return p.getInt(GROW_MINUTES, 30);
    }

    public static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
