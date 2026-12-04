package com.snezhok.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.List;

/** Internet radio in the background, with a sleep timer. */
public class RadioService extends Service implements AudioManager.OnAudioFocusChangeListener {

    public static final class Station {
        public final String name, info, url;

        Station(String name, String info, String url) {
            this.name = name;
            this.info = info;
            this.url = url;
        }
    }

    public static final Station[] STATIONS = {
            new Station("Christmas Lounge", "Спокойные рождественские песни — SomaFM",
                    "https://ice1.somafm.com/christmas-128-mp3"),
            new Station("Groove Salad", "Эмбиент и даунтемпо для работы — SomaFM",
                    "https://ice1.somafm.com/groovesalad-128-mp3"),
            new Station("Drone Zone", "Атмосферный эмбиент без ритма — SomaFM",
                    "https://ice1.somafm.com/dronezone-128-mp3"),
            new Station("Lush", "Мягкий вокал и электроника — SomaFM",
                    "https://ice1.somafm.com/lush-128-mp3"),
            new Station("Deep Space One", "Глубокий космический эмбиент — SomaFM",
                    "https://ice1.somafm.com/deepspaceone-128-mp3"),
            new Station("Fluid", "Инструментальный хип-хоп и лоу-фай — SomaFM",
                    "https://ice1.somafm.com/fluid-128-mp3"),
            new Station("Secret Agent", "Шпионский лаунж — SomaFM",
                    "https://ice1.somafm.com/secretagent-128-mp3"),
            new Station("Radio Record Chill-Out", "Чилаут — Радио Рекорд",
                    "https://radiorecord.hostingradio.ru/chil96.aacp"),
            new Station("Radio Record Lo-Fi", "Лоу-фай — Радио Рекорд",
                    "https://radiorecord.hostingradio.ru/lofi96.aacp"),
    };

    public static final int IDLE = 0, BUFFERING = 1, PLAYING = 2, ERROR = 3;

    public interface Listener {
        void onRadioState();
    }

    private static final String ACTION_PLAY = "play";
    private static final String ACTION_STOP = "stop";
    private static final String CHANNEL = "radio";
    private static final int NOTIF_ID = 2;

    private static int state = IDLE;
    private static String currentName = null;
    private static String currentUrl = null;
    private static long sleepAt = 0;
    private static final List<Listener> listeners = new ArrayList<>();
    private static RadioService instance;

    private MediaPlayer player;
    private AudioManager audio;
    private AudioFocusRequest focusRequest;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable sleepStop = () -> stopSelfAndReset();

    public static int state() { return state; }
    public static String currentName() { return currentName; }
    public static String currentUrl() { return currentUrl; }
    public static long sleepAt() { return sleepAt; }

    public static void addListener(Listener l) { listeners.add(l); }
    public static void removeListener(Listener l) { listeners.remove(l); }

    private static void setState(int s) {
        state = s;
        for (Listener l : new ArrayList<>(listeners)) l.onRadioState();
    }

    public static void play(Context c, String name, String url) {
        c.startForegroundService(new Intent(c, RadioService.class)
                .setAction(ACTION_PLAY).putExtra("name", name).putExtra("url", url));
    }

    public static void stop(Context c) {
        if (instance != null) instance.stopSelfAndReset();
    }

    /** @param minutes 0 cancels the timer */
    public static void setSleepTimer(int minutes) {
        sleepAt = minutes <= 0 ? 0 : System.currentTimeMillis() + minutes * 60_000L;
        if (instance != null) instance.scheduleSleep();
        setState(state);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        audio = getSystemService(AudioManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Радио", NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action) || action == null) {
            // Show the notification briefly to satisfy startForegroundService, then leave.
            startInForeground("Радио");
            stopSelfAndReset();
            return START_NOT_STICKY;
        }
        String name = intent.getStringExtra("name");
        String url = intent.getStringExtra("url");
        currentName = name;
        currentUrl = url;
        startInForeground(name);
        startPlayer(url);
        scheduleSleep();
        return START_NOT_STICKY;
    }

    private void startInForeground(String title) {
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).putExtra("tab", 3), flags);
        PendingIntent stop = PendingIntent.getService(this, 2,
                new Intent(this, RadioService.class).setAction(ACTION_STOP), flags);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_snowflake)
                .setContentTitle(title)
                .setContentText("Снежок · интернет-радио")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Стоп", stop).build())
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private void startPlayer(String url) {
        releasePlayer();
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(this)
                .build();
        if (audio.requestAudioFocus(focusRequest) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            fail();
            return;
        }
        player = new MediaPlayer();
        player.setAudioAttributes(attrs);
        player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
        player.setOnPreparedListener(mp -> {
            mp.start();
            setState(PLAYING);
        });
        player.setOnErrorListener((mp, what, extra) -> {
            fail();
            return true;
        });
        player.setOnCompletionListener(mp -> stopSelfAndReset());
        try {
            player.setDataSource(url);
            setState(BUFFERING);
            player.prepareAsync();
        } catch (Exception e) {
            fail();
        }
    }

    /** Stream failed: stop the service but keep the station name so the UI can show the error. */
    private void fail() {
        handler.removeCallbacks(sleepStop);
        releasePlayer();
        if (focusRequest != null) audio.abandonAudioFocusRequest(focusRequest);
        sleepAt = 0;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        setState(ERROR);
    }

    private void scheduleSleep() {
        handler.removeCallbacks(sleepStop);
        if (sleepAt > 0) {
            long delay = sleepAt - System.currentTimeMillis();
            handler.postDelayed(sleepStop, Math.max(0, delay));
        }
    }

    @Override
    public void onAudioFocusChange(int change) {
        if (player == null) return;
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS:
                stopSelfAndReset();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                if (player.isPlaying()) player.pause();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                player.setVolume(0.3f, 0.3f);
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                player.setVolume(1f, 1f);
                if (state == PLAYING && !player.isPlaying()) player.start();
                break;
        }
    }

    private void releasePlayer() {
        if (player != null) {
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
    }

    private void stopSelfAndReset() {
        handler.removeCallbacks(sleepStop);
        releasePlayer();
        if (focusRequest != null) audio.abandonAudioFocusRequest(focusRequest);
        sleepAt = 0;
        currentName = null;
        currentUrl = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        setState(IDLE);
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(sleepStop);
        releasePlayer();
        instance = null;
        if (state != IDLE && state != ERROR) setState(IDLE);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
