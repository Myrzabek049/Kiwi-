package com.kiwi.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** The app's only screen: season, toggles, effect settings, wallpaper and radio. Built in code. */
public class MainActivity extends Activity
        implements SharedPreferences.OnSharedPreferenceChangeListener, RadioService.Listener {

    public static final String EXTRA_START_SNOW = "start_snow";

    private static final int BG = 0xFF0E1424;
    private static final int CARD = 0xFF182136;
    private static final int CARD_ON = 0xFF1D3150;
    private static final int STROKE = 0xFF2A3858;
    private static final int TEXT = 0xFFEAF1FF;
    private static final int SUB = 0xFF8F9BB8;
    private static final int ACCENT = 0xFF7FB8FF;

    private static final int REQ_LOCATION = 10;
    private static final int REQ_NOTIF = 11;

    private SharedPreferences prefs;
    private float dp;
    private boolean pendingOverlayStart;

    private final FrameLayout[] pages = new FrameLayout[4];
    private final TextView[] tabs = new TextView[4];
    private SnowView heroSnow;
    private Button heroButton;
    private TextView weatherText;
    private final List<Runnable> refreshers = new ArrayList<>();
    private LinearLayout stationList;
    private TextView radioStatus;
    private LinearLayout sleepRow;

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = Prefs.get(this);
        dp = getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        pages[0] = page(buildHome());
        pages[1] = page(buildEffects());
        pages[2] = page(buildWallpaper());
        pages[3] = page(buildRadio());
        for (FrameLayout p : pages) content.addView(p);
        root.addView(buildTabBar());
        setContentView(root);

        selectTab(getIntent().getIntExtra("tab", 0));
        prefs.registerOnSharedPreferenceChangeListener(this);
        RadioService.addListener(this);
        askNotificationPermission();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.hasExtra("tab")) selectTab(intent.getIntExtra("tab", 0));
        handleIntent(intent);
    }

    private void handleIntent(Intent i) {
        if (i.getBooleanExtra(EXTRA_START_SNOW, false)) {
            i.removeExtra(EXTRA_START_SNOW);
            setSnow(true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingOverlayStart) {
            pendingOverlayStart = false;
            if (Settings.canDrawOverlays(this)) setSnow(true);
            else toast("Без разрешения «Поверх других приложений» снег не сможет идти по экрану");
        }
        if (Prefs.bool(prefs, Prefs.WEATHER_ON) && isWeatherStale()) Weather.refresh(this, null);
        refreshAll();
        if (heroSnow != null) heroSnow.start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (heroSnow != null) heroSnow.stop();
    }

    @Override
    protected void onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(this);
        RadioService.removeListener(this);
        super.onDestroy();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if (heroSnow != null) Prefs.applyTo(heroSnow.engine, p, false);
        refreshAll();
    }

    @Override
    public void onRadioState() {
        runOnUiThread(this::refreshAll);
    }

    private void refreshAll() {
        for (Runnable r : refreshers) r.run();
    }

    private boolean isWeatherStale() {
        return System.currentTimeMillis() - prefs.getLong(Prefs.W_TIME, 0) > 30 * 60 * 1000L;
    }

    // ------------------------------------------------------------------ snow on/off

    private void setSnow(boolean on) {
        if (!on) {
            OverlayService.stop(this);
            refreshAll();
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("Нужно разрешение")
                    .setMessage("Чтобы снег шёл поверх всех приложений, разрешите Kiwi "
                            + "«Показывать поверх других приложений». Нажатия будут проходить сквозь снег.")
                    .setPositiveButton("Открыть настройки", (d, w) -> {
                        pendingOverlayStart = true;
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                    })
                    .setNegativeButton("Отмена", null)
                    .show();
            return;
        }
        try {
            OverlayService.start(this);
        } catch (Exception e) {
            toast("Не удалось запустить снег: " + e.getMessage());
        }
        if (Prefs.bool(prefs, Prefs.APP_FILTER_ON) && !IconSurfaces.connected
                && !AppFilter.hasUsageAccess(this)) askUsageAccess();
        // The service flips its state a moment later.
        getWindow().getDecorView().postDelayed(this::refreshAll, 300);
    }

    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }
    }

    // ------------------------------------------------------------------ home

    private View buildHome() {
        LinearLayout col = column();

        TextView brand = text("Kiwi", 15, ACCENT, true);
        brand.setLetterSpacing(0.15f);
        col.addView(brand, margins(-1, -2, 4, 4, 4, 10));

        // season picker
        LinearLayout seasons = new LinearLayout(this);
        for (Season s : Season.values()) {
            TextView chip = chip(s.ready ? s.title : s.title + " · скоро", false);
            chip.setOnClickListener(v -> {
                if (s.ready && Season.current(prefs) != s) {
                    SharedPreferences.Editor ed = prefs.edit().putString(Prefs.SEASON, s.name());
                    if (s == Season.SPRING) ed.putLong(Prefs.SPRING_SINCE, System.currentTimeMillis());
                    ed.apply();
                    toast(s == Season.SPRING
                            ? "Весна! Трава и цветы на иконках будут расти постепенно 🌱"
                            : s.title + "!");
                }
                else toast(s.title + " появится в следующих версиях: " + s.description.toLowerCase());
            });
            refreshers.add(() -> styleChip(chip, Season.current(prefs) == s, s.ready ? s.accent : SUB));
            seasons.addView(chip, margins(-2, -2, 0, 0, 8, 0));
        }
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(seasons);
        col.addView(hs, margins(-1, -2, 0, 0, 0, 14));

        // hero card with a live preview
        FrameLayout hero = new FrameLayout(this);
        hero.setClipToOutline(true);
        GradientDrawable heroBg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF243A6E, 0xFF15213F});
        heroBg.setCornerRadius(22 * dp);
        hero.setBackground(heroBg);
        heroSnow = new SnowView(this);
        Prefs.applyTo(heroSnow.engine, prefs, false);
        heroSnow.engine.density = 0.9f;
        heroSnow.engine.maxDriftDp = 26f;
        heroSnow.engine.growthOverride = 1f; // the preview shows the garden in full bloom
        hero.addView(heroSnow, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout heroText = column();
        heroText.setPadding(px(20), px(20), px(20), px(20));
        TextView title = text("", 36, Color.WHITE, true);
        heroText.addView(title);
        TextView sub = text("", 14, 0xFFC9D6F0, false);
        heroText.addView(sub, margins(-1, -2, 0, 4, 60, 0));
        View spacer = new View(this);
        heroText.addView(spacer, new LinearLayout.LayoutParams(-1, 0, 1f));
        heroButton = new Button(this);
        heroButton.setAllCaps(false);
        heroButton.setTextSize(16);
        heroButton.setTypeface(Typeface.DEFAULT_BOLD);
        heroButton.setOnClickListener(v -> setSnow(!OverlayService.isRunning()));
        heroText.addView(heroButton, new LinearLayout.LayoutParams(-1, px(52)));
        hero.addView(heroText, new FrameLayout.LayoutParams(-1, -1));
        refreshers.add(() -> {
            Season season = Season.current(prefs);
            title.setText(season.title);
            sub.setText(season.description);
            heroBg.setColors(season == Season.SPRING
                    ? new int[]{0xFF2F6B5A, 0xFF1B3B38}
                    : new int[]{0xFF243A6E, 0xFF15213F});
            boolean on = OverlayService.isRunning();
            heroButton.setText(on ? "Остановить" : (season == Season.SPRING
                    ? "Включить весну на экране" : "Включить снег на экране"));
            heroButton.setTextColor(on ? TEXT : 0xFF0E1424);
            heroButton.setBackground(round(on ? 0x33FFFFFF : Color.WHITE, 16, 0));
        });
        col.addView(hero, new LinearLayout.LayoutParams(-1, px(260)));

        // what is on
        col.addView(text("Что включено", 20, TEXT, true), margins(-1, -2, 2, 24, 0, 2));
        col.addView(text("Нажми на плитку, чтобы включить или выключить. Подробные настройки — в разделе «Эффекты».",
                13, SUB, false), margins(-1, -2, 2, 2, 0, 12));

        LinearLayout grid = column();
        addTileRow(grid,
                tile(() -> spring() ? "🌸" : "❄", () -> spring() ? "Весна на экране" : "Снег на экране",
                        () -> spring() ? "Лепестки и птички на рабочем столе" : "Поверх всех приложений",
                        OverlayService::isRunning, () -> setSnow(!OverlayService.isRunning())),
                tile("☁", "Погода как на улице",
                        () -> Prefs.bool(prefs, Prefs.WEATHER_ON) ? Weather.summary(prefs)
                                : (spring() ? "Дождь и ветер по реальной погоде" : "Снег по реальной погоде"),
                        () -> Prefs.bool(prefs, Prefs.WEATHER_ON), this::toggleWeather));
        addTileRow(grid,
                tile(() -> spring() ? "🌼" : "▁", () -> spring() ? "Лужайка" : "Сугробы",
                        () -> spring() ? "Трава и цветы внизу экрана" : "Копятся внизу экрана",
                        () -> Prefs.bool(prefs, Prefs.DRIFTS_ON), () -> toggle(Prefs.DRIFTS_ON)),
                tile(() -> spring() ? "🐦" : "⌂", () -> spring() ? "Птички" : "Снег на шторке",
                        () -> spring() ? "Летают и садятся на иконки" : "Шапка снега и сосульки сверху",
                        () -> Prefs.bool(prefs, spring() ? Prefs.BIRDS_ON : Prefs.LEDGE_ON),
                        () -> toggle(spring() ? Prefs.BIRDS_ON : Prefs.LEDGE_ON)));
        addTileRow(grid,
                tile("🐈", "Котик", () -> spring() ? "Охотится на птичек" : "Гуляет по сугробам",
                        () -> Prefs.bool(prefs, Prefs.CAT_ON), () -> toggle(Prefs.CAT_ON)),
                tile("📳", "Движение", () -> spring() ? "Встряска — птички разлетаются" : "Наклон — ветер, встряска — сдуть снег",
                        () -> Prefs.bool(prefs, Prefs.MOTION_ON), () -> toggle(Prefs.MOTION_ON)));
        LinearLayout nyRow = addTileRow(grid,
                tile("🎄", "Новый год", () -> "Гирлянда и салют в полночь",
                        () -> Prefs.bool(prefs, Prefs.GARLAND_ON) || Prefs.bool(prefs, Prefs.FIREWORKS_ON),
                        () -> {
                            boolean on = !(Prefs.bool(prefs, Prefs.GARLAND_ON) || Prefs.bool(prefs, Prefs.FIREWORKS_ON));
                            prefs.edit().putBoolean(Prefs.GARLAND_ON, on).putBoolean(Prefs.FIREWORKS_ON, on).apply();
                        }),
                tile("🎆", "Салют сейчас", () -> "Посмотреть, как будет в полночь",
                        () -> false, this::launchFireworks));
        refreshers.add(() -> nyRow.setVisibility(spring() ? View.GONE : View.VISIBLE));
        col.addView(grid);
        View countdown = buildCountdownCard();
        col.addView(countdown, margins(-1, -2, 0, 0, 0, 10));

        col.addView(buildIconsCard(), margins(-1, -2, 0, 0, 0, 10));
        col.addView(buildWhereCard(), margins(-1, -2, 0, 0, 0, 10));

        // weather card
        LinearLayout wc = card();
        wc.addView(text("Погода", 17, TEXT, true));
        weatherText = text("", 14, SUB, false);
        wc.addView(weatherText, margins(-1, -2, 0, 4, 0, 10));
        refreshers.add(() -> weatherText.setText(Weather.summary(prefs)
                + (Prefs.bool(prefs, Prefs.WEATHER_ON) ? "" : "\nВключите «Погода как на улице», чтобы снег повторял погоду")));
        LinearLayout wb = new LinearLayout(this);
        wb.addView(smallButton("Моё место", v -> detectLocation()), new LinearLayout.LayoutParams(0, -2, 1f));
        wb.addView(smallButton("Выбрать город", v -> askCity()), margins(0, -2, 8, 0, 0, 0, 1f));
        wb.addView(smallButton("Обновить", v -> refreshWeather()), margins(0, -2, 8, 0, 0, 0, 1f));
        wc.addView(wb);
        col.addView(wc, margins(-1, -2, 0, 8, 0, 0));

        TextView tip = text("Совет: добавьте плитку «Снег» в шторку уведомлений, чтобы включать снег одним касанием.",
                12, SUB, false);
        col.addView(tip, margins(-1, -2, 4, 16, 4, 8));
        return col;
    }

    private void toggle(String key) {
        prefs.edit().putBoolean(key, !Prefs.bool(prefs, key)).apply();
    }

    private void toggleWeather() {
        boolean on = !Prefs.bool(prefs, Prefs.WEATHER_ON);
        prefs.edit().putBoolean(Prefs.WEATHER_ON, on).apply();
        if (on) {
            if (Prefs.hasLocation(prefs)) refreshWeather();
            else detectLocation();
        }
    }

    private void detectLocation() {
        if (!Weather.hasLocationPermission(this)) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            return;
        }
        toast("Определяю местоположение…");
        Weather.detectLocation(this, this::onWeatherDone);
    }

    private void refreshWeather() {
        toast("Обновляю погоду…");
        Weather.refresh(this, this::onWeatherDone);
    }

    private void onWeatherDone(String error) {
        if (error != null) {
            toast(error);
            if (!Prefs.hasLocation(prefs)) askCity();
        }
        refreshAll();
    }

    private void askCity() {
        EditText input = new EditText(this);
        input.setHint("Например, Бишкек");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setSingleLine(true);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(px(20), px(8), px(20), 0);
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("Ваш город")
                .setView(box)
                .setPositiveButton("Готово", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    toast("Ищу «" + name + "»…");
                    Weather.setCity(this, name, err -> {
                        if (err != null) toast(err);
                        else prefs.edit().putBoolean(Prefs.WEATHER_ON, true).apply();
                        refreshAll();
                    });
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_LOCATION) {
            if (results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Weather.detectLocation(this, this::onWeatherDone);
            } else {
                askCity();
            }
        }
    }




    // ------------------------------------------------------------------ new year

    private void launchFireworks() {
        if (heroSnow != null) heroSnow.engine.launchFireworks(15f);
        if (OverlayService.fireworks(20f)) toast("Салют! Посмотрите на рабочий стол 🎆");
        else toast("Салют в карточке «Зима». Включите снег, чтобы салют был на всём экране");
    }

    private View buildCountdownCard() {
        LinearLayout c = card();
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF3A1D3F, 0xFF1D2A4F});
        bg.setCornerRadius(18 * dp);
        bg.setStroke(Math.max(1, px(1)), 0xFF5A3B66);
        c.setBackground(bg);
        TextView title = text("До Нового года", 14, 0xFFFFD27A, true);
        c.addView(title);
        TextView value = text("", 26, Color.WHITE, true);
        c.addView(value, margins(-1, -2, 0, 2, 0, 0));
        TextView hint = text("В полночь 1 января на экране будет салют — даже в приложениях и играх.", 12, 0xFFC9C2E0, false);
        c.addView(hint, margins(-1, -2, 0, 4, 0, 0));
        Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (NewYear.isMidnightWindow()) {
                    title.setText("Уже наступил!");
                    value.setText("С Новым годом! 🎆");
                } else {
                    long s = NewYear.secondsToNewYear();
                    long d = s / 86400, h = (s % 86400) / 3600, m = (s % 3600) / 60, sec = s % 60;
                    title.setText("До Нового года");
                    value.setText(d > 0
                            ? d + " " + plural(d, "день", "дня", "дней") + " " + h + " ч " + m + " мин"
                            : String.format(java.util.Locale.US, "%02d:%02d:%02d", h, m, sec));
                }
                c.setVisibility(!spring() && (Prefs.bool(prefs, Prefs.FIREWORKS_ON) || Prefs.bool(prefs, Prefs.GARLAND_ON))
                        ? View.VISIBLE : View.GONE);
                c.postDelayed(this, 1000);
            }
        };
        c.post(tick);
        return c;
    }

    private static String plural(long n, String one, String few, String many) {
        long m10 = n % 10, m100 = n % 100;
        if (m10 == 1 && m100 != 11) return one;
        if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) return few;
        return many;
    }

    // ------------------------------------------------------------------ snow on icons

    private View buildIconsCard() {
        LinearLayout c = card();
        TextView head = text("", 17, TEXT, true);
        c.addView(head);
        TextView desc = text("", 13, SUB, false);
        c.addView(desc, margins(-1, -2, 0, 4, 0, 8));
        Button enable = smallButton("Включить в спец. возможностях", v -> askAccessibility());
        c.addView(enable, margins(-1, px(46), 0, 0, 0, 0));
        refreshers.add(() -> {
            boolean on = IconSurfaces.connected;
            head.setText(spring() ? "Трава и цветы на иконках" : "Снег и сосульки на иконках");
            desc.setText(on
                    ? (Prefs.bool(prefs, Prefs.ICONS_ON)
                        ? (spring()
                            ? "Работает: на иконках прорастает трава, распускаются цветы, а птички садятся отдохнуть. "
                              + gardenProgress()
                            : "Работает: на иконках рабочего стола копится снег, а снизу растут сосульки. "
                              + "Если снег лежит не точно на иконках — подстройте в «Эффектах».")
                        : "Выключено в разделе «Эффекты».")
                    : "Android не сообщает приложениям, где стоят иконки. Kiwi может узнать это через "
                      + "«Специальные возможности» — тогда снег будет ложиться на иконки, а прятаться в "
                      + "приложениях мгновенно.");
            enable.setVisibility(on ? View.GONE : View.VISIBLE);
        });
        return c;
    }

    private void askAccessibility() {
        new AlertDialog.Builder(this)
                .setTitle("Снег на иконках")
                .setMessage("В следующем окне откройте «Kiwi — снег на иконках» (может быть в разделе "
                        + "«Скачанные приложения» или «Установленные службы») и включите.\n\n"
                        + "Kiwi узнаёт только положение иконок и какое приложение открыто. Он не читает "
                        + "текст, ничего не нажимает и никуда не отправляет данные.\n\n"
                        + "Если переключатель серый и написано «Ограниченная настройка»: откройте "
                        + "Настройки → Приложения → Kiwi → ⋮ (вверху справа) → «Разрешить ограниченные "
                        + "настройки», затем вернитесь сюда.")
                .setPositiveButton("Открыть", (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    } catch (Exception e) {
                        toast("Откройте Настройки → Спец. возможности вручную");
                    }
                })
                .setNeutralButton("О приложении", (d, w) -> startActivity(
                        new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName()))))
                .setNegativeButton("Отмена", null)
                .show();
    }

    // ------------------------------------------------------------------ where it snows

    private View buildWhereCard() {
        LinearLayout c = card();
        c.addView(text("Где идёт снег", 17, TEXT, true));
        TextView desc = text("", 13, SUB, false);
        c.addView(desc, margins(-1, -2, 0, 4, 0, 8));

        Switch onlyHome = new Switch(this);
        onlyHome.setText("Прятать снег в приложениях и играх");
        onlyHome.setTextColor(TEXT);
        onlyHome.setTextSize(15);
        onlyHome.setPadding(0, px(6), 0, px(6));
        onlyHome.setOnCheckedChangeListener((b, checked) -> {
            if (checked == Prefs.bool(prefs, Prefs.APP_FILTER_ON)) return;
            prefs.edit().putBoolean(Prefs.APP_FILTER_ON, checked).apply();
            if (checked && !IconSurfaces.connected && !AppFilter.hasUsageAccess(this)) askUsageAccess();
        });
        c.addView(onlyHome);

        TextView warn = text("Нужен доступ к истории использования — без него Kiwi не видит, "
                + "какое приложение открыто, и снег идёт везде.", 13, 0xFFFFC27A, false);
        c.addView(warn, margins(-1, -2, 0, 8, 0, 6));
        Button grant = smallButton("Дать доступ", v -> openUsageAccessSettings());
        c.addView(grant, margins(-2, -2, 0, 0, 0, 6));

        Button pick = smallButton("", v -> showAppPicker());
        c.addView(pick, margins(-1, px(46), 0, 6, 0, 0));

        refreshers.add(() -> {
            boolean filter = Prefs.bool(prefs, Prefs.APP_FILTER_ON);
            boolean access = IconSurfaces.connected || AppFilter.hasUsageAccess(this);
            int n = AppFilter.allowed(prefs).size();
            if (onlyHome.isChecked() != filter) onlyHome.setChecked(filter);
            desc.setText(filter
                    ? "Снег идёт на рабочем столе" + (n > 0 ? " и в выбранных приложениях" : "")
                    + ". Когда открываете приложение или игру, он плавно исчезает."
                    : "Снег идёт поверх всех приложений и игр.");
            boolean needAccess = filter && !access;
            warn.setVisibility(needAccess ? View.VISIBLE : View.GONE);
            grant.setVisibility(needAccess ? View.VISIBLE : View.GONE);
            pick.setVisibility(filter ? View.VISIBLE : View.GONE);
            pick.setText(n == 0 ? "Выбрать приложения со снегом" : "Приложения со снегом: " + n);
        });
        return c;
    }

    private void askUsageAccess() {
        new AlertDialog.Builder(this)
                .setTitle("Снег только на рабочем столе")
                .setMessage("Чтобы снег прятался, когда вы открываете приложения и игры, Kiwi нужно знать, "
                        + "какое приложение сейчас на экране.\n\nВ следующем окне найдите Kiwi и включите "
                        + "«Доступ к истории использования». Kiwi никуда не отправляет эти данные.")
                .setPositiveButton("Открыть настройки", (d, w) -> openUsageAccessSettings())
                .setNegativeButton("Позже", null)
                .show();
    }

    private void openUsageAccessSettings() {
        Intent i = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
        if (Build.VERSION.SDK_INT >= 29) i.setData(Uri.parse("package:" + getPackageName()));
        try {
            startActivity(i);
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
        }
    }

    private static final class AppItem {
        String pkg;
        String label;
        android.graphics.drawable.Drawable icon;
        boolean game;
    }

    private void showAppPicker() {
        android.app.Dialog d = new android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar);
        LinearLayout col = column();
        col.setBackgroundColor(BG);
        col.setPadding(px(16), px(16), px(16), px(12));

        col.addView(text("Снег в приложениях", 24, TEXT, true));
        col.addView(text("Отметьте приложения и игры, в которых снег должен идти. "
                + "На рабочем столе он идёт всегда.", 13, SUB, false), margins(-1, -2, 0, 4, 0, 10));

        EditText search = new EditText(this);
        search.setHint("Поиск");
        search.setHintTextColor(SUB);
        search.setTextColor(TEXT);
        search.setSingleLine(true);
        search.setBackground(round(CARD, 12, STROKE));
        search.setPadding(px(14), px(10), px(14), px(10));
        col.addView(search, margins(-1, -2, 0, 0, 0, 8));

        TextView loading = text("Загружаю список приложений…", 14, SUB, false);
        col.addView(loading, margins(-1, -2, 4, 8, 0, 8));

        android.widget.ListView list = new android.widget.ListView(this);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(true);
        col.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));

        Button done = bigButton("Готово");
        done.setOnClickListener(v -> d.dismiss());
        col.addView(done, margins(-1, px(52), 0, 10, 0, 0));

        Set<String> selected = AppFilter.allowed(prefs);
        List<AppItem> all = new ArrayList<>();
        List<AppItem> shown = new ArrayList<>();

        android.widget.BaseAdapter adapter = new android.widget.BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View convert, ViewGroup parent) {
                LinearLayout row = (LinearLayout) convert;
                if (row == null) {
                    row = new LinearLayout(MainActivity.this);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(px(4), px(8), px(4), px(8));
                    android.widget.ImageView iv = new android.widget.ImageView(MainActivity.this);
                    row.addView(iv, margins(px(40), px(40), 0, 0, 12, 0));
                    LinearLayout texts = column();
                    texts.addView(text("", 15, TEXT, false));
                    texts.addView(text("", 12, SUB, false));
                    row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
                    android.widget.CheckBox cb = new android.widget.CheckBox(MainActivity.this);
                    cb.setClickable(false);
                    cb.setFocusable(false);
                    row.addView(cb);
                }
                AppItem it = shown.get(i);
                ((android.widget.ImageView) row.getChildAt(0)).setImageDrawable(it.icon);
                LinearLayout texts = (LinearLayout) row.getChildAt(1);
                ((TextView) texts.getChildAt(0)).setText(it.label);
                TextView tag = (TextView) texts.getChildAt(1);
                tag.setText(it.game ? "Игра" : "");
                tag.setVisibility(it.game ? View.VISIBLE : View.GONE);
                ((android.widget.CheckBox) row.getChildAt(2)).setChecked(selected.contains(it.pkg));
                return row;
            }
        };
        list.setAdapter(adapter);

        Runnable filter = () -> {
            String q = search.getText().toString().trim().toLowerCase();
            shown.clear();
            for (AppItem it : all) {
                if (q.isEmpty() || it.label.toLowerCase().contains(q)) shown.add(it);
            }
            adapter.notifyDataSetChanged();
        };
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable e) { filter.run(); }
        });

        list.setOnItemClickListener((parent, view, pos, id) -> {
            AppItem it = shown.get(pos);
            if (!selected.remove(it.pkg)) selected.add(it.pkg);
            AppFilter.setAllowed(prefs, selected);
            adapter.notifyDataSetChanged();
        });

        new Thread(() -> {
            android.content.pm.PackageManager pm = getPackageManager();
            Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            Set<String> skip = AppFilter.launchers(this);
            skip.add(getPackageName());
            Set<String> seen = new java.util.HashSet<>();
            List<AppItem> items = new ArrayList<>();
            for (android.content.pm.ResolveInfo ri : pm.queryIntentActivities(launch, 0)) {
                String pkg = ri.activityInfo.packageName;
                if (skip.contains(pkg) || !seen.add(pkg)) continue;
                AppItem it = new AppItem();
                it.pkg = pkg;
                it.label = String.valueOf(ri.loadLabel(pm));
                it.icon = ri.loadIcon(pm);
                android.content.pm.ApplicationInfo ai = ri.activityInfo.applicationInfo;
                @SuppressWarnings("deprecation")
                boolean legacyGame = (ai.flags & android.content.pm.ApplicationInfo.FLAG_IS_GAME) != 0;
                it.game = ai.category == android.content.pm.ApplicationInfo.CATEGORY_GAME || legacyGame;
                items.add(it);
            }
            java.text.Collator coll = java.text.Collator.getInstance();
            java.util.Collections.sort(items, (a, b) -> {
                boolean sa = selected.contains(a.pkg), sb = selected.contains(b.pkg);
                if (sa != sb) return sa ? -1 : 1;
                return coll.compare(a.label, b.label);
            });
            runOnUiThread(() -> {
                all.clear();
                all.addAll(items);
                loading.setVisibility(View.GONE);
                filter.run();
            });
        }).start();

        d.setContentView(col);
        d.setOnDismissListener(x -> refreshAll());
        d.show();
    }

    // ------------------------------------------------------------------ effects

    private View buildEffects() {
        LinearLayout col = column();
        col.addView(text("Эффекты", 28, TEXT, true), margins(-1, -2, 2, 4, 0, 4));
        col.addView(text("Изменения сразу видны на экране.", 13, SUB, false), margins(-1, -2, 2, 0, 0, 12));

        LinearLayout c = card();
        c.addView(slider("Сила снегопада", Prefs.INTENSITY, 0, 100, v -> v + "%"));
        c.addView(slider("Размер снежинок", Prefs.SIZE, 0, 100, v -> v < 33 ? "мелкие" : v < 66 ? "средние" : "крупные"));
        c.addView(slider("Скорость падения", Prefs.SPEED, 0, 100, v -> v < 33 ? "медленно" : v < 66 ? "обычно" : "быстро"));
        c.addView(slider("Ветер", Prefs.WIND, 0, 100,
                v -> v == 50 ? "штиль" : (v < 50 ? "← влево " + (50 - v) * 2 + "%" : "вправо " + (v - 50) * 2 + "% →")));
        c.addView(slider("Яркость снега", Prefs.OPACITY, 20, 100, v -> v + "%"));
        col.addView(c);

        LinearLayout s = card();
        s.addView(toggleRow("Сугробы внизу экрана", Prefs.DRIFTS_ON));
        s.addView(toggleRow("Снег и сосульки под строкой состояния", Prefs.LEDGE_ON));
        s.addView(toggleRow("Снег и сосульки на иконках", Prefs.ICONS_ON));
        s.addView(toggleRow("Котик", Prefs.CAT_ON));
        s.addView(toggleRow("Новогодняя гирлянда", Prefs.GARLAND_ON));
        s.addView(toggleRow("Салют в полночь 1 января", Prefs.FIREWORKS_ON));
        s.addView(toggleRow("Наклон и встряска телефона", Prefs.MOTION_ON));
        s.addView(toggleRow("Плавность 60 FPS (тратит больше батареи)", Prefs.FPS60));
        col.addView(s, margins(-1, -2, 0, 12, 0, 0));

        LinearLayout sp = card();
        sp.addView(text("🌸 Весна", 15, TEXT, true));
        sp.addView(text("За сколько трава и цветы вырастут полностью:", 12, SUB, false), margins(-1, -2, 0, 2, 0, 8));
        LinearLayout speeds = new LinearLayout(this);
        int[] minutes = {10, 30, 60, 180};
        String[] minuteNames = {"10 мин", "30 мин", "1 час", "3 часа"};
        for (int i = 0; i < minutes.length; i++) {
            int mv = minutes[i];
            TextView chip = chip(minuteNames[i], false);
            chip.setOnClickListener(v -> prefs.edit().putInt(Prefs.GROW_MINUTES, mv).apply());
            refreshers.add(() -> styleChip(chip, Prefs.growMinutes(prefs) == mv, 0xFFFFA8C8));
            speeds.addView(chip, margins(-2, -2, 0, 0, 8, 0));
        }
        android.widget.HorizontalScrollView speedScroll = new android.widget.HorizontalScrollView(this);
        speedScroll.setHorizontalScrollBarEnabled(false);
        speedScroll.addView(speeds);
        sp.addView(speedScroll, margins(-1, -2, 0, 0, 0, 6));
        TextView progress = text("", 13, SUB, false);
        sp.addView(progress, margins(-1, -2, 0, 4, 0, 4));
        refreshers.add(() -> progress.setText(gardenProgress()));
        sp.addView(toggleRow("Птички", Prefs.BIRDS_ON));
        sp.addView(smallButton("Посадить сад заново", v -> {
            prefs.edit().putLong(Prefs.SPRING_SINCE, System.currentTimeMillis()).apply();
            toast("Сад начал расти заново 🌱");
        }), margins(-1, px(44), 0, 6, 0, 0));
        col.addView(sp, margins(-1, -2, 0, 12, 0, 0));

        LinearLayout ic = card();
        ic.addView(text("Подстройка иконок", 15, TEXT, true));
        ic.addView(text("Включите рамки и подберите сдвиг и форму, чтобы красные контуры "
                + "совпали с иконками на рабочем столе — тогда снег ляжет точно по краю.", 12, SUB, false),
                margins(-1, -2, 0, 2, 0, 8));
        ic.addView(slider("Сдвиг по высоте", Prefs.ICON_OFFSET, 0, 100,
                v -> v == 50 ? "0" : (v > 50 ? "ниже на " + Math.round((v - 50) * 0.8f) : "выше на " + Math.round((50 - v) * 0.8f)) + (v == 50 ? "" : " dp")));
        ic.addView(text("Форма иконок", 15, TEXT, false), margins(-1, -2, 0, 4, 0, 6));
        LinearLayout shapes = new LinearLayout(this);
        String[] shapeNames = {"Квадратные", "Скруглённые", "Круглые"};
        for (int i = 0; i < shapeNames.length; i++) {
            int idx = i;
            TextView chip = chip(shapeNames[i], false);
            chip.setOnClickListener(v -> prefs.edit().putInt(Prefs.ICON_SHAPE, idx).apply());
            refreshers.add(() -> styleChip(chip, prefs.getInt(Prefs.ICON_SHAPE, 1) == idx, ACCENT));
            shapes.addView(chip, margins(-2, -2, 0, 0, 8, 0));
        }
        ic.addView(shapes, margins(-1, -2, 0, 0, 0, 8));
        ic.addView(toggleRow("Показать рамки иконок", Prefs.ICON_DEBUG));
        col.addView(ic, margins(-1, -2, 0, 12, 0, 0));

        Button fw = smallButton("🎆 Запустить салют сейчас", v -> launchFireworks());
        col.addView(fw, margins(-1, px(48), 0, 12, 0, 0));

        Button shake = smallButton("Стряхнуть сугробы", v -> {
            if (OverlayService.isRunning()) OverlayService.shakeOff();
            else toast("Сначала включите снег");
        });
        col.addView(shake, margins(-1, px(48), 0, 12, 0, 8));
        return col;
    }

    private interface Label {
        String of(int v);
    }

    private View slider(String title, String key, int min, int max, Label label) {
        LinearLayout box = column();
        LinearLayout head = new LinearLayout(this);
        head.addView(text(title, 15, TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView value = text("", 14, ACCENT, false);
        head.addView(value);
        box.addView(head);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min);
        int cur = Prefs.num(prefs, key);
        bar.setProgress(cur - min);
        value.setText(label.of(cur));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                value.setText(label.of(p + min));
                if (fromUser) prefs.edit().putInt(key, p + min).apply();
            }

            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        box.addView(bar, margins(-1, -2, 0, 4, 0, 14));
        return box;
    }

    private View toggleRow(String title, String key) {
        Switch sw = new Switch(this);
        sw.setText(title);
        sw.setTextColor(TEXT);
        sw.setTextSize(15);
        sw.setPadding(0, px(10), 0, px(10));
        sw.setOnCheckedChangeListener((b, checked) -> {
            if (checked != Prefs.bool(prefs, key)) prefs.edit().putBoolean(key, checked).apply();
        });
        refreshers.add(() -> {
            boolean v = Prefs.bool(prefs, key);
            if (sw.isChecked() != v) sw.setChecked(v);
        });
        return sw;
    }

    // ------------------------------------------------------------------ wallpaper

    private View buildWallpaper() {
        LinearLayout col = column();
        col.addView(text("Живые обои", 28, TEXT, true), margins(-1, -2, 2, 4, 0, 4));
        col.addView(text("Ночной зимний городок: снег идёт прямо на обоях, растут сугробы, "
                + "гуляет котик. Настройки снега общие с разделом «Эффекты».", 13, SUB, false), margins(-1, -2, 2, 0, 0, 12));

        FrameLayout preview = new FrameLayout(this);
        GradientDrawable frame = new GradientDrawable();
        frame.setCornerRadius(22 * dp);
        frame.setColor(0xFF000000);
        preview.setBackground(frame);
        preview.setClipToOutline(true);
        SnowView wp = new SnowView(this) {
            private final WinterScene scene = new WinterScene();

            @Override
            protected void onSizeChanged(int w, int h, int ow, int oh) {
                super.onSizeChanged(w, h, ow, oh);
                if (w > 0 && h > 0) setBackgroundBitmap(scene.bitmap(w, h, dp * 0.7f));
            }
        };
        Prefs.applyTo(wp.engine, prefs, false);
        wp.engine.density = 0.6f;
        wp.engine.maxDriftDp = 30f;
        refreshers.add(() -> Prefs.applyTo(wp.engine, prefs, false));
        preview.addView(wp, new FrameLayout.LayoutParams(-1, -1));
        col.addView(preview, new LinearLayout.LayoutParams(-1, px(380)));

        Button set = bigButton("Установить живые обои");
        set.setOnClickListener(v -> {
            Intent i = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
            i.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    new ComponentName(this, SnowWallpaperService.class));
            try {
                startActivity(i);
            } catch (Exception e) {
                try {
                    startActivity(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER));
                } catch (Exception e2) {
                    toast("Этот телефон не поддерживает живые обои");
                }
            }
        });
        col.addView(set, margins(-1, px(54), 0, 16, 0, 8));
        return col;
    }

    // ------------------------------------------------------------------ radio

    private View buildRadio() {
        LinearLayout col = column();
        col.addView(text("Интернет-радио", 28, TEXT, true), margins(-1, -2, 2, 4, 0, 4));
        col.addView(text("Музыка играет в фоне, даже когда приложение закрыто.", 13, SUB, false),
                margins(-1, -2, 2, 0, 0, 12));

        LinearLayout now = card();
        radioStatus = text("", 15, TEXT, true);
        now.addView(radioStatus);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        Button stop = smallButton("Стоп", v -> RadioService.stop(this));
        row.addView(stop, new LinearLayout.LayoutParams(-2, -2));
        now.addView(row, margins(-1, -2, 0, 10, 0, 0));

        now.addView(text("Таймер сна", 13, SUB, false), margins(-1, -2, 0, 14, 0, 6));
        sleepRow = new LinearLayout(this);
        int[] mins = {0, 15, 30, 60};
        for (int m : mins) {
            TextView chip = chip(m == 0 ? "Выкл" : m + " мин", false);
            chip.setOnClickListener(v -> {
                RadioService.setSleepTimer(m);
                if (m > 0 && RadioService.state() == RadioService.IDLE) toast("Таймер сработает, когда включите станцию");
            });
            chip.setTag(m);
            sleepRow.addView(chip, margins(-2, -2, 0, 0, 8, 0));
        }
        now.addView(sleepRow);
        col.addView(now);

        stationList = column();
        for (RadioService.Station s : RadioService.STATIONS) {
            stationList.addView(stationRow(s.name, s.info, s.url), margins(-1, -2, 0, 8, 0, 0));
        }
        col.addView(stationList, margins(-1, -2, 0, 8, 0, 0));

        LinearLayout custom = card();
        custom.addView(text("Своя станция", 15, TEXT, true));
        EditText url = new EditText(this);
        url.setHint("https://… ссылка на поток");
        url.setHintTextColor(SUB);
        url.setTextColor(TEXT);
        url.setSingleLine(true);
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setText(prefs.getString(Prefs.RADIO_CUSTOM, ""));
        custom.addView(url);
        custom.addView(smallButton("Играть", v -> {
            String u = url.getText().toString().trim();
            if (!u.startsWith("http")) {
                toast("Вставьте ссылку на аудиопоток (http/https)");
                return;
            }
            prefs.edit().putString(Prefs.RADIO_CUSTOM, u).apply();
            RadioService.play(this, "Своя станция", u);
        }), margins(-2, -2, 0, 6, 0, 0));
        col.addView(custom, margins(-1, -2, 0, 12, 0, 8));

        refreshers.add(this::refreshRadio);
        return col;
    }

    private View stationRow(String name, String info, String url) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(16), px(12), px(16), px(12));
        TextView icon = text("♪", 20, ACCENT, true);
        row.addView(icon, margins(px(28), -2, 0, 0, 10, 0));
        LinearLayout texts = column();
        texts.addView(text(name, 15, TEXT, true));
        texts.addView(text(info, 12, SUB, false));
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        row.setTag(url);
        row.setOnClickListener(v -> {
            if (url.equals(RadioService.currentUrl()) && RadioService.state() != RadioService.ERROR) {
                RadioService.stop(this);
            } else {
                RadioService.play(this, name, url);
            }
        });
        return row;
    }

    private void refreshRadio() {
        if (radioStatus == null) return;
        String name = RadioService.currentName();
        switch (RadioService.state()) {
            case RadioService.BUFFERING:
                radioStatus.setText("Подключаюсь к «" + name + "»…");
                break;
            case RadioService.PLAYING:
                radioStatus.setText("Играет: " + name);
                break;
            case RadioService.ERROR:
                radioStatus.setText("Не удалось включить «" + name + "». Проверьте интернет или выберите другую станцию.");
                break;
            default:
                radioStatus.setText("Выберите станцию");
        }
        String cur = RadioService.currentUrl();
        for (int i = 0; i < stationList.getChildCount(); i++) {
            View row = stationList.getChildAt(i);
            boolean active = cur != null && cur.equals(row.getTag()) && RadioService.state() != RadioService.ERROR;
            row.setBackground(round(active ? CARD_ON : CARD, 16, active ? ACCENT : STROKE));
        }
        long at = RadioService.sleepAt();
        int left = at == 0 ? 0 : (int) Math.ceil((at - System.currentTimeMillis()) / 60000.0);
        for (int i = 0; i < sleepRow.getChildCount(); i++) {
            TextView chip = (TextView) sleepRow.getChildAt(i);
            int m = (Integer) chip.getTag();
            boolean sel = m == 0 ? at == 0 : (at != 0 && Math.abs(left - m) <= 1);
            styleChip(chip, sel, ACCENT);
        }
    }

    // ------------------------------------------------------------------ tabs

    private View buildTabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(0xFF121A2E);
        bar.setPadding(px(6), px(6), px(6), px(8));
        String[] names = {"❄\nГлавная", "🎛\nЭффекты", "🖼\nОбои", "♪\nРадио"};
        for (int i = 0; i < 4; i++) {
            TextView t = text(names[i], 12, SUB, false);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, px(6), 0, px(6));
            int idx = i;
            t.setOnClickListener(v -> selectTab(idx));
            tabs[i] = t;
            bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        return bar;
    }

    private void selectTab(int idx) {
        if (idx < 0 || idx > 3) idx = 0;
        for (int i = 0; i < 4; i++) {
            pages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
            tabs[i].setTextColor(i == idx ? ACCENT : SUB);
            tabs[i].setBackground(i == idx ? round(0x1F7FB8FF, 14, 0) : null);
        }
    }

    // ------------------------------------------------------------------ tiles

    private interface Text {
        String get();
    }

    private interface Flag {
        boolean get();
    }

    private View tile(String icon, String title, Text subtitle, Flag on, Runnable click) {
        return tile(() -> icon, () -> title, subtitle, on, click);
    }

    /** A tile whose icon and title can change (e.g. with the season). */
    private View tile(Text icon, Text title, Text subtitle, Flag on, Runnable click) {
        LinearLayout t = column();
        t.setPadding(px(14), px(14), px(14), px(14));
        t.setMinimumHeight(px(118));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView iconView = text("", 20, ACCENT, false);
        head.addView(iconView, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView badge = text("Вкл", 11, 0xFFCFE6FF, true);
        badge.setPadding(px(8), px(2), px(8), px(2));
        badge.setBackground(round(0xFF2D5A8C, 10, 0));
        head.addView(badge);
        t.addView(head);
        TextView titleView = text("", 15, TEXT, true);
        t.addView(titleView, margins(-1, -2, 0, 10, 0, 2));
        TextView sub = text("", 12, SUB, false);
        t.addView(sub);
        t.setOnClickListener(v -> {
            click.run();
            refreshAll();
        });
        refreshers.add(() -> {
            boolean v = on.get();
            badge.setVisibility(v ? View.VISIBLE : View.INVISIBLE);
            t.setBackground(round(v ? CARD_ON : CARD, 18, v ? 0xFF3C6AA8 : STROKE));
            sub.setText(subtitle.get());
            iconView.setText(icon.get());
            titleView.setText(title.get());
        });
        return t;
    }

    /** "Сад вырос на 40%" for the spring garden. */
    private String gardenProgress() {
        if (!spring()) return "Включите весну на главном экране, чтобы сад начал расти.";
        long since = prefs.getLong(Prefs.SPRING_SINCE, 0);
        if (since == 0) return "";
        float minutes = (System.currentTimeMillis() - since) / 60_000f;
        float t = Math.min(1f, minutes / Math.max(1, Prefs.growMinutes(prefs)));
        int pct = Math.round((float) Math.sqrt(t) * 100);
        return pct >= 100 ? "Сад в полном цвету 🌷" : "Сад вырос на " + pct + "% 🌱";
    }

    private boolean spring() {
        return Season.current(prefs) == Season.SPRING;
    }

    private LinearLayout addTileRow(LinearLayout parent, View a, View b) {
        LinearLayout row = new LinearLayout(this);
        row.addView(a, new LinearLayout.LayoutParams(0, -1, 1f));
        row.addView(b, margins(0, -1, 10, 0, 0, 0, 1f));
        parent.addView(row, margins(-1, -2, 0, 0, 0, 10));
        return row;
    }

    // ------------------------------------------------------------------ view helpers

    private FrameLayout page(View content) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setClipToPadding(false);
        sv.addView(content);
        content.setPadding(px(16), px(16), px(16), px(16));
        FrameLayout f = new FrameLayout(this);
        f.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        return f;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout card() {
        LinearLayout c = column();
        c.setPadding(px(16), px(14), px(16), px(14));
        c.setBackground(round(CARD, 18, STROKE));
        return c;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView chip(String s, boolean selected) {
        TextView t = text(s, 13, TEXT, true);
        t.setPadding(px(14), px(8), px(14), px(8));
        styleChip(t, selected, ACCENT);
        return t;
    }

    private void styleChip(TextView t, boolean selected, int accent) {
        t.setTextColor(selected ? 0xFF0E1424 : (accent == SUB ? SUB : TEXT));
        t.setBackground(round(selected ? accent : CARD, 50, selected ? 0 : STROKE));
    }

    private Button smallButton(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTextColor(TEXT);
        b.setBackground(round(0xFF24324F, 12, 0));
        b.setPadding(px(12), 0, px(12), 0);
        b.setOnClickListener(l);
        return b;
    }

    private Button bigButton(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(0xFF0E1424);
        b.setBackground(round(Color.WHITE, 16, 0));
        return b;
    }

    private GradientDrawable round(int color, float radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusDp * dp);
        if (strokeColor != 0) g.setStroke(Math.max(1, px(1)), strokeColor);
        return g;
    }

    private LinearLayout.LayoutParams margins(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(px(l), px(t), px(r), px(b));
        return p;
    }

    private LinearLayout.LayoutParams margins(int w, int h, int l, int t, int r, int b, float weight) {
        LinearLayout.LayoutParams p = margins(w, h, l, t, r, b);
        p.weight = weight;
        return p;
    }

    private int px(float dpValue) {
        return Math.round(dpValue * dp);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
