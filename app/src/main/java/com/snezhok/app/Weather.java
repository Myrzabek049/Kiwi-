package com.snezhok.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Real weather from Open-Meteo (free, no API key) and the location to ask it about. */
public final class Weather {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface Callback {
        /** @param error null on success, otherwise a message for the user */
        void done(String error);
    }

    private Weather() {}

    // ---- WMO weather codes ----

    public static boolean isSnow(int code) {
        return (code >= 71 && code <= 77) || code == 85 || code == 86;
    }

    public static boolean isRain(int code) {
        return (code >= 51 && code <= 67) || (code >= 80 && code <= 82) || code >= 95;
    }

    /** Snowfall strength for a weather code. Clear skies still get light flurries for the mood. */
    public static float intensity(int code) {
        switch (code) {
            case 71: return 0.4f;
            case 73: return 0.65f;
            case 75: return 1f;
            case 77: return 0.35f;
            case 85: return 0.65f;
            case 86: return 1f;
            case 51: return 0.3f;
            case 53: return 0.45f;
            case 55: return 0.6f;
            case 56: return 0.4f;
            case 57: return 0.6f;
            case 61: return 0.45f;
            case 63: return 0.7f;
            case 65: return 0.95f;
            case 66: return 0.5f;
            case 67: return 0.8f;
            case 80: return 0.5f;
            case 81: return 0.75f;
            case 82: return 1f;
            case 95: case 96: case 99: return 0.9f;
            case 45: case 48: return 0.3f;
            default: return 0.22f;
        }
    }

    public static String describe(int code) {
        switch (code) {
            case 0: return "ясно";
            case 1: return "преимущественно ясно";
            case 2: return "переменная облачность";
            case 3: return "облачно";
            case 45: case 48: return "туман";
            case 51: case 53: case 55: return "морось";
            case 56: case 57: return "ледяная морось";
            case 61: return "небольшой дождь";
            case 63: return "дождь";
            case 65: return "ливень";
            case 66: case 67: return "ледяной дождь";
            case 71: return "небольшой снег";
            case 73: return "снег";
            case 75: return "сильный снегопад";
            case 77: return "снежная крупа";
            case 80: case 81: case 82: return "ливневый дождь";
            case 85: return "снегопад";
            case 86: return "сильный снегопад";
            case 95: return "гроза";
            case 96: case 99: return "гроза с градом";
            default: return "—";
        }
    }

    /** One-line summary, e.g. "Москва: −3°, снег, ветер 12 км/ч". */
    public static String summary(SharedPreferences p) {
        if (!Prefs.hasWeather(p)) {
            return Prefs.hasLocation(p) ? "Погода ещё не загружена" : "Город не выбран";
        }
        float t = p.getFloat(Prefs.W_TEMP, 0);
        int temp = Math.round(t);
        String ts = (temp > 0 ? "+" : (temp < 0 ? "−" : "")) + Math.abs(temp) + "°";
        String city = p.getString(Prefs.CITY, "");
        return (city.isEmpty() ? "" : city + ": ") + ts + ", " + describe(p.getInt(Prefs.W_CODE, 0))
                + ", ветер " + Math.round(p.getFloat(Prefs.W_WIND, 0)) + " км/ч";
    }

    // ---- network ----

    private static String httpGet(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(10000);
        con.setReadTimeout(10000);
        con.setRequestProperty("User-Agent", "Snezhok-Android/1.0");
        try {
            int code = con.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(con.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            return sb.toString();
        } finally {
            con.disconnect();
        }
    }

    private static void fetchInto(SharedPreferences p, double lat, double lon) throws Exception {
        String url = String.format(Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                        + "&current=temperature_2m,weather_code,wind_speed_10m,wind_direction_10m"
                        + "&wind_speed_unit=kmh",
                lat, lon);
        JSONObject cur = new JSONObject(httpGet(url)).getJSONObject("current");
        p.edit()
                .putFloat(Prefs.W_TEMP, (float) cur.getDouble("temperature_2m"))
                .putInt(Prefs.W_CODE, cur.getInt("weather_code"))
                .putFloat(Prefs.W_WIND, (float) cur.getDouble("wind_speed_10m"))
                .putFloat(Prefs.W_DIR, (float) cur.getDouble("wind_direction_10m"))
                .putLong(Prefs.W_TIME, System.currentTimeMillis())
                .apply();
    }

    private static void post(Callback cb, String error) {
        if (cb != null) MAIN.post(() -> cb.done(error));
    }

    /** Refreshes the weather for the saved location; if there is none, tries to detect it. */
    public static void refresh(Context ctx, Callback cb) {
        Context app = ctx.getApplicationContext();
        SharedPreferences p = Prefs.get(app);
        if (!Prefs.hasLocation(p)) {
            detectLocation(app, cb);
            return;
        }
        double lat = Double.longBitsToDouble(p.getLong(Prefs.LAT, 0));
        double lon = Double.longBitsToDouble(p.getLong(Prefs.LON, 0));
        IO.execute(() -> {
            try {
                fetchInto(p, lat, lon);
                post(cb, null);
            } catch (Exception e) {
                post(cb, "Не удалось загрузить погоду");
            }
        });
    }

    /** Finds a city by name, saves it and loads its weather. */
    public static void setCity(Context ctx, String name, Callback cb) {
        Context app = ctx.getApplicationContext();
        SharedPreferences p = Prefs.get(app);
        IO.execute(() -> {
            try {
                String url = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=ru&name="
                        + URLEncoder.encode(name.trim(), "UTF-8");
                JSONArray res = new JSONObject(httpGet(url)).optJSONArray("results");
                if (res == null || res.length() == 0) {
                    post(cb, "Город «" + name.trim() + "» не найден");
                    return;
                }
                JSONObject r = res.getJSONObject(0);
                double lat = r.getDouble("latitude"), lon = r.getDouble("longitude");
                saveLocation(p, lat, lon, r.optString("name", name.trim()));
                fetchInto(p, lat, lon);
                post(cb, null);
            } catch (Exception e) {
                post(cb, "Нет связи с сервером погоды");
            }
        });
    }

    private static void saveLocation(SharedPreferences p, double lat, double lon, String city) {
        p.edit()
                .putLong(Prefs.LAT, Double.doubleToRawLongBits(lat))
                .putLong(Prefs.LON, Double.doubleToRawLongBits(lon))
                .putString(Prefs.CITY, city)
                .apply();
    }

    public static boolean hasLocationPermission(Context c) {
        return c.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Uses the phone's coarse location (needs the permission granted beforehand). */
    @SuppressLint("MissingPermission")
    public static void detectLocation(Context ctx, Callback cb) {
        Context app = ctx.getApplicationContext();
        if (!hasLocationPermission(app)) {
            post(cb, "Нет доступа к местоположению — укажите город вручную");
            return;
        }
        LocationManager lm = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
        Location best = null;
        for (String prov : lm.getProviders(true)) {
            try {
                Location l = lm.getLastKnownLocation(prov);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            } catch (Exception ignored) {
            }
        }
        if (best != null) {
            onLocation(app, best, cb);
            return;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            String prov = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
                    ? LocationManager.NETWORK_PROVIDER : LocationManager.GPS_PROVIDER;
            try {
                lm.getCurrentLocation(prov, null, app.getMainExecutor(), loc -> {
                    if (loc == null) post(cb, "Не удалось определить местоположение — укажите город");
                    else onLocation(app, loc, cb);
                });
            } catch (Exception e) {
                post(cb, "Геолокация выключена — укажите город вручную");
            }
        } else {
            post(cb, "Не удалось определить местоположение — укажите город");
        }
    }

    private static void onLocation(Context app, Location loc, Callback cb) {
        SharedPreferences p = Prefs.get(app);
        double lat = loc.getLatitude(), lon = loc.getLongitude();
        IO.execute(() -> {
            String city = "Рядом с вами";
            try {
                if (Geocoder.isPresent()) {
                    @SuppressWarnings("deprecation")
                    List<Address> list = new Geocoder(app, new Locale("ru")).getFromLocation(lat, lon, 1);
                    if (list != null && !list.isEmpty()) {
                        Address a = list.get(0);
                        String name = a.getLocality() != null ? a.getLocality() : a.getSubAdminArea();
                        if (name != null) city = name;
                    }
                }
            } catch (Exception ignored) {
            }
            saveLocation(p, lat, lon, city);
            try {
                fetchInto(p, lat, lon);
                post(cb, null);
            } catch (Exception e) {
                post(cb, "Не удалось загрузить погоду");
            }
        });
    }
}
