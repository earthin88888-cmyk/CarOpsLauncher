package io.github.homelouis.carops;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.util.Log;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Rect;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.text.Collator;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

public class MainActivity extends Activity {
    private static final long SKIP_MS = 24 * 3_600_000L;
    private static final int PICK_PHOTO = 1, ASK_LOCATION = 2, SLOTS = 6;
    private static final long PICK_MS = 10_000;
    private static final int HOME = 0, APPS = 1, SETTINGS = 2, CARE = 3, EXPENSES = 4;
    private static final int FREEFORM = 5; // Android's windowing mode for apps in a window.
    /** Android 11, as on the Q11, does not shrink a full-screen app that is opened again with a smaller size. */
    private static final boolean OLD_WINDOWS = Build.VERSION.SDK_INT <= 30;
    private static final String OWN_SETTINGS = "@settings", CAR_SETTINGS = "@car", AUTO = "";
    private final String[][] sections = {{"look", Lang.t("หน้าตา", "Look")}, {"bg", Lang.t("พื้นหลัง", "Background")}, {"dock", Lang.t("แถบแอป", "App bar")}, {"music", Lang.t("เพลง", "Music")},
            {"speed", Lang.t("ความเร็ว", "Speed")}, {"care", Lang.t("ดูแลรถ", "Car care")}, {"map", Lang.t("แผนที่และอากาศ", "Map and weather")}, {"receiver", "CarPlay"}, {"startup", Lang.t("เปิดอัตโนมัติ", "Startup")}, {"sys", Lang.t("ระบบ", "System")}};
    private final String[][] scenes = {{"gauge", Lang.t("มาตรวัด", "Gauge")}, {"plain", Lang.t("เรียบ", "Plain")}, {"hills", Lang.t("ภูเขา", "Hills")},
            {"wave", Lang.t("คลื่น", "Waves")}, {"city", Lang.t("เมือง", "City")}, {"photo", Lang.t("รูปของฉัน", "My photo")}};
    /** Words that identify an app: they pick the first dock and give known apps a line icon. */
    private static final Object[][] KNOWN = {
            {R.drawable.ic_radio, "radio", "วิทยุ"}, {R.drawable.ic_youtube, "youtube"},
            {R.drawable.ic_phone, "phone", "dialer", "โทร"}, {R.drawable.ic_bluetooth, "bluetooth", "บลูทูธ"},
            {R.drawable.ic_camera, "camera", "กล้อง", "avin"}, {R.drawable.ic_map, "maps", "แผนที่", "waze"},
            {R.drawable.ic_music, "music", "เพลง", "spotify"}, {R.drawable.ic_video, "video", "วิดีโอ"},
            {R.drawable.ic_web, "chrome", "browser"}, {R.drawable.ic_files, "files", "ไฟล์", "file manager"}};

    private static final class App {
        String label;
        ComponentName component;
        Drawable icon;
        int line; // Line icon resource, or 0.
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<App> apps = new ArrayList<>();
    private SharedPreferences prefs;
    private AudioManager audio;
    private MediaSessionManager sessions;
    private CarData car;
    private Drive drive;
    private Care care;

    private Look look;
    private Backdrop backdrop;
    private FrameLayout root;
    private int page = HOME, slot = 0, selected = 0;
    private boolean quick, wasDark, fetching;
    private String section = "look", undo;
    private Bitmap photo;

    // Live parts of the current screen; null when that screen is not showing.
    private TextView clock, date, song, artist, volume, heading, wxTemp, wxText, wxRange;
    private ImageView art, play, mute, arrow, wxIcon;
    private Bar songBar, volumeBar;
    private GaugeView gauge;
    private LinearLayout strip;
    private Care.Item picked; // Chosen by tapping the strip; null shows the one due soonest.
    private long pickedAt;
    private final Runnable unpick = () -> { if (strip != null) fillStrip(); };
    private int shownOdo;
    private boolean asking; // A dialog is open, so the map window must stay below us.
    private ScrollView scroller;
    private String scrollKey = "";

    // The real maps app, shown as a window over the map card.
    private View mapWell;
    private final Rect mapAt = new Rect();
    private boolean started, mapShown, mapFails;
    private long mapDockedAt, touchedAt, resizedAt;
    private int mapReturns;

    // A newer release covers Home until it is installed or skipped for a day, but only while the car is parked.
    private Update update;
    private boolean updateShown, checking, installing;
    private long nextCheck, movedAt;

    private final BroadcastReceiver installs = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (ask != null) startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            }
            if (status == PackageInstaller.STATUS_SUCCESS) return; // Android restarts us.
            Log.w("CarOps", "install " + status + " " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            installEnded();
        }
    };

    private MediaController media;
    private boolean listening;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionListener = this::useSession;
    private final MediaController.Callback mediaCallback = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState s) { showMedia(); }
        @Override public void onMetadataChanged(MediaMetadata m) { showMedia(); }
        @Override public void onSessionDestroyed() { connectMedia(); }
    };
    private final BroadcastReceiver ticks = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            // Android can drop our GPS request, for example after an app update. Ask again each minute while there is no speed.
            if (Intent.ACTION_TIME_TICK.equals(i.getAction()) && drive.speed < 0) drive.start();
            if ("android.media.VOLUME_CHANGED_ACTION".equals(i.getAction())
                    || "android.media.STREAM_MUTE_CHANGED_ACTION".equals(i.getAction())) { showVolume(); return; }
            if (isDark() != wasDark || mustUpdate() != updateShown) build(); else showTime();
            refreshWeather();
            checkUpdate(false);
        }
    };
    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadApps(); }
    };
    private final Runnable dockMap = this::dockMapNow;
    private final Runnable progress = new Runnable() {
        @Override public void run() { showProgress(); handler.postDelayed(this, 1000); }
    };

    // ---- Lifecycle ----

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        audio = getSystemService(AudioManager.class);
        sessions = getSystemService(MediaSessionManager.class);
        care = new Care(prefs);
        readLedger();
        car = new CarData(this, prefs, this::showCar);
        drive = new Drive(this, prefs, car, this::onSpeed);
        photo = BitmapFactory.decodeFile(photoFile().getPath());
        root = new FrameLayout(this);
        // The unit's own top bar takes part of the screen, so measure what is really ours.
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) { resizedAt = SystemClock.uptimeMillis(); handler.post(this::build); }
        });
        setContentView(root);

        IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packages, f);
        IntentFilter done = new IntentFilter(Update.RESULT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(installs, done, RECEIVER_NOT_EXPORTED); else registerReceiver(installs, done);
        loadApps();
        if (!drive.allowed() && state == null) askLocation();
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction("android.media.VOLUME_CHANGED_ACTION");
        f.addAction("android.media.STREAM_MUTE_CHANGED_ACTION");
        registerReceiver(ticks, f);
        car.start();
        drive.start();
        connectMedia();
        handler.post(progress);
        if (look != null && (isDark() != wasDark || mustUpdate() != updateShown)) build();
        checkUpdate(false);
        showAll();
        refreshWeather();
        started = true;
        launchAfterBoot();
        dockMapSoon();
    }

    /** We are in front again, for example after Back closed the full map. */
    @Override public void onTopResumedActivityChanged(boolean top) {
        if (!top || !started) return;
        long now = SystemClock.uptimeMillis();
        // Android sometimes lifts Home over the map after a touch. Without a touch, maps itself closed: do not loop.
        if (mapShown && now - mapDockedAt < 5000 && now - touchedAt > 1500) { if (++mapReturns >= 4) stopDocking(); } else mapReturns = 0;
        mapShown = false;
        dockMapSoon();
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        touchedAt = SystemClock.uptimeMillis();
        return super.dispatchTouchEvent(e);
    }

    @Override protected void onStop() {
        started = mapShown = false;
        // A window leaves us visible. If maps covered us instead, it was already open in full. Android gives apps no way
        // to shrink it, so stop trying, or Home could never be reached.
        if (mapDockedAt != 0 && SystemClock.uptimeMillis() - mapDockedAt < 3000) {
            if (OLD_WINDOWS && mapTask() > 0) handler.postDelayed(() -> { if (!started) stopDocking(); }, 1500); // shrinkMap() may still fix it.
            else stopDocking();
        }
        mapDockedAt = 0;
        handler.removeCallbacks(dockMap);
        unregisterReceiver(ticks);
        handler.removeCallbacks(progress);
        car.stop();
        drive.stop();
        if (listening) sessions.removeOnActiveSessionsChangedListener(sessionListener);
        listening = false;
        setController(null);
        super.onStop();
    }

    @Override protected void onDestroy() {
        unregisterReceiver(packages);
        unregisterReceiver(installs);
        worker.shutdownNow();
        super.onDestroy();
    }

    /** The Home button was pressed while we were already open. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getBooleanExtra("stay", false)) return; // Sent by coverMap().
        mapShown = false; // Home now lies on top of the map window.
        go(HOME);
        dockMapSoon();
    }

    @Override public void onBackPressed() { if (page == EXPENSES) go(CARE); else if (page != HOME || quick) go(HOME); } // Home never exits.

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (code == ASK_LOCATION) { drive.start(); build(); }
    }

    // ---- Screens ----

    private void go(int to) {
        boolean same = page == to && !quick;
        page = to;
        quick = false;
        if (to != HOME) coverMap();
        if (!same) build();
    }

    private boolean isDark() {
        String m = prefs.getString("mode", "dark");
        int h = java.time.LocalTime.now().getHour();
        return m.equals("dark") || m.equals("auto") && (h >= 18 || h < 6);
    }

    private void set(String key, Object v) {
        SharedPreferences.Editor e = prefs.edit();
        if (v instanceof Boolean) e.putBoolean(key, (Boolean) v);
        else if (v instanceof Integer) e.putInt(key, (Integer) v);
        else e.putString(key, (String) v);
        e.apply();
        if (key.equals("music")) connectMedia();
        if (key.equals("paneChoice") || key.equals("embed") || key.equals("nav")) mapFails = false; // Try again.
        build();
    }

    private void build() {
        int w = root.getWidth(), h = root.getHeight();
        if (w == 0 || h == 0 || isDestroyed()) return;
        int keep = scroller == null ? 0 : scroller.getScrollY();
        String key = page + section;
        wasDark = isDark();
        look = new Look(Math.min(w / 1250f, h / 696f), wasDark, prefs.getInt("glass", 4));
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(wasDark ? 0xFF17191C : 0xFFFBFCFD)); // Shows behind the top bar.
        getWindow().getInsetsController().setSystemBarsAppearance(wasDark ? 0 : 8 | 16, 8 | 16); // Dark icons on a light screen.
        root.removeAllViews();
        clock = date = song = artist = volume = heading = wxTemp = wxText = wxRange = null;
        art = play = mute = arrow = wxIcon = null;
        songBar = volumeBar = null;
        gauge = null;
        strip = null;
        shownOdo = odo();
        mapWell = null;
        scroller = null;

        backdrop = new Backdrop(this, look, prefs.getString("bg", "gauge"), photo);
        root.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        updateShown = mustUpdate();
        if (updateShown) {
            coverMap();
            root.addView(updatePage(), new FrameLayout.LayoutParams(-1, -1));
        } else if (page == HOME) {
            root.addView(home(), new FrameLayout.LayoutParams(-1, -1));
            if (quick) root.addView(quickPanel());
            dockMapSoon();
        } else {
            LinearLayout sheet = box(true);
            sheet.setClickable(true);
            sheet.setPadding(px(40), px(16), px(40), px(28));
            backdrop.applyGlass(sheet, 0, look.sheet);
            if (page == APPS) appsPage(sheet);
            else if (page == SETTINGS) settingsPage(sheet);
            else if (page == EXPENSES) expenses(sheet);
            else carePage(sheet);
            root.addView(sheet, new FrameLayout.LayoutParams(-1, -1));
        }
        if (scroller != null && key.equals(scrollKey) && keep > 0) {
            ScrollView s = scroller;
            s.post(() -> s.scrollTo(0, keep));
        }
        scrollKey = key;
        showAll();
    }

    // ---- Updates ----

    private void onSpeed() {
        if (drive.speed > 5) movedAt = SystemClock.elapsedRealtime();
        if (look != null && mustUpdate() != updateShown) build();
        showSpeed();
    }

    /** Parked: not driven since start-up, or standing for three minutes, which is longer than a red light. */
    private boolean parked() {
        return drive.speed <= 5 && (movedAt == 0 || drive.speed >= 0 && SystemClock.elapsedRealtime() - movedAt > 180_000);
    }

    private boolean mustUpdate() { return update != null && parked() && !skipped(); }

    private boolean skipped() {
        long left = prefs.getLong("skipUntil", 0) - System.currentTimeMillis();
        return update.version.equals(prefs.getString("skip", "")) && left > 0 && left <= SKIP_MS; // The clock may have been set back.
    }

    /** Every six hours, or in half an hour when it fails, for example without internet. */
    private void checkUpdate(boolean asked) {
        if (checking || update != null && !asked || !asked && SystemClock.elapsedRealtime() < nextCheck) return;
        checking = true;
        worker.execute(() -> {
            Update found = null;
            boolean ok = false;
            try { found = Update.find(this); ok = true; } catch (Exception e) { Log.w("CarOps", "update check", e); }
            Update u = found;
            boolean fine = ok;
            runOnUiThread(() -> {
                checking = false;
                nextCheck = SystemClock.elapsedRealtime() + (fine ? 6 * 3_600_000L : 1_800_000L);
                if (u != null) { update = u; if (asked) prefs.edit().remove("skip").apply(); }
                if (asked && u == null) say(fine ? Lang.t("ใช้เวอร์ชันล่าสุดอยู่แล้ว", "You have the latest version") : Lang.t("ตรวจอัปเดตไม่ได้ ลองใหม่ตอนมีเน็ต", "Could not check. Try again with internet"));
                if (mustUpdate() != updateShown) build();
            });
        });
    }

    private void installUpdate() {
        if (!getPackageManager().canRequestPackageInstalls()) {
            say(Lang.t("อนุญาตให้ CarOps ติดตั้งแอปก่อน แล้วกลับมากดอีกครั้ง", "Allow CarOps to install apps, then come back and tap again"));
            open(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", getPackageName(), null)));
            return;
        }
        installing = true;
        build();
        Update u = update;
        worker.execute(() -> {
            try { u.install(this); } catch (Exception e) { Log.w("CarOps", "install", e); runOnUiThread(this::installEnded); }
        });
    }

    private void installEnded() {
        installing = false;
        say(Lang.t("ยังไม่ได้อัปเดต", "Not updated"));
        build();
    }

    private View updatePage() {
        LinearLayout sheet = box(true);
        sheet.setClickable(true);
        sheet.setGravity(Gravity.CENTER);
        backdrop.applyGlass(sheet, 0, look.sheet);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        sheet.addView(logo, size(130, 130, 0));
        TextView title = text(Lang.t("มีเวอร์ชันใหม่", "New version available"), 34, look.ink, true);
        title.setGravity(Gravity.CENTER);
        sheet.addView(title, size(900, -2, 0));
        gap(sheet, 10);
        TextView about = text(Lang.t("เวอร์ชัน ", "Version ") + update.version, 20, look.dim, false);
        about.setGravity(Gravity.CENTER);
        sheet.addView(about, size(900, -2, 0));
        if (!update.notes.isEmpty()) {
            gap(sheet, 20);
            TextView news = text(update.notes, 21, look.ink, false);
            news.setSingleLine(false);
            news.setLineSpacing(px(6), 1);
            news.setPadding(px(30), px(20), px(30), px(20));
            news.setBackground(round(look.soft, 24));
            View box = scroll(news);
            sheet.addView(box, size(820, -2, 0));
            // Long notes scroll, so the buttons always stay on the screen.
            box.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (b - t > px(250)) v.post(() -> { v.getLayoutParams().height = px(250); v.requestLayout(); });
            });
        }
        gap(sheet, 28);
        sheet.addView(pill(installing ? Lang.t("กำลังติดตั้ง...", "Installing...") : Lang.t("อัปเดตเลย", "Update now"), look.accent, look.onAccent, v -> { if (!installing) installUpdate(); }), size(420, 76, 0));
        gap(sheet, 14);
        sheet.addView(pill(Lang.t("ข้ามไปก่อน", "Skip for now"), look.soft, look.ink, v -> {
            installing = false;
            prefs.edit().putString("skip", update.version).putLong("skipUntil", System.currentTimeMillis() + SKIP_MS).apply();
            build();
        }), size(420, 64, 0));
        return sheet;
    }

    private void showAll() {
        if (look == null) return;
        showTime();
        showSpeed();
        showMedia();
        showVolume();
        showWeather();
    }

    private boolean premium() { return prefs.getBoolean("premium", true); }

    private View premiumHome() {
        LinearLayout pageView = box(true);
        pageView.setPadding(px(12), 0, px(12), px(10));
        LinearLayout head = box(false);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(px(14), 0, px(14), 0);
        TextView brand = text("D-MAX   |   HI-LANDER", 29, look.ink, true);
        brand.getPaint().setTextSkewX(-.18f);
        head.addView(brand, size(0, -2, 1));
        date = text("", 18, look.dim, false);
        date.setSingleLine(false);
        date.setGravity(Gravity.END);
        head.addView(date);
        if (prefs.getBoolean("wx", true)) {
            gap(head, 22);
            head.addView(weatherCard(), size(315, 58, 0));
        }
        gap(head, 22);
        clock = text("", 39, look.ink, true);
        head.addView(clock);
        gap(head, 20);
        head.addView(round(R.drawable.ic_screen, Lang.t("ทางลัด", "Shortcuts"), 56, 30,
                look.soft, look.ink, v -> { quick = true; build(); }), size(56, 56, 0));
        pageView.addView(head, size(-1, 70, 0));

        LinearLayout body = box(false);
        LinearLayout instruments = box(true);
        instruments.addView(gaugeCard(), size(-1, 0, 1));
        gap(instruments, 12);
        instruments.addView(premiumMusic(), size(-1, 178, 0));
        body.addView(instruments, size(0, -1, phonePane() ? 45 : 58));
        gap(body, 12);
        body.addView(mapCard(), size(0, -1, phonePane() ? 55 : 42));
        pageView.addView(body, size(-1, 0, 1));
        gap(pageView, 12);
        pageView.addView(premiumDock(), size(-1, 96, 0));
        return pageView;
    }

    private View premiumMusic() {
        LinearLayout panel = box(false);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setPadding(px(18), 0, px(18), 0);
        backdrop.applyGlass(panel, 24, 0);
        art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setBackground(round(look.soft, 16));
        art.setClipToOutline(true);
        art.setOnClickListener(v -> openPlayer());
        int cover = phonePane() ? 72 : 132;
        panel.addView(art, size(cover, cover, 0));
        gap(panel, 18);
        LinearLayout info = box(true);
        info.setGravity(Gravity.CENTER_VERTICAL);
        info.setOnClickListener(v -> openPlayer());
        song = text("", phonePane() ? 20 : 26, look.ink, true);
        artist = text("", 19, look.dim, false);
        info.addView(song, size(-1, -2, 0));
        info.addView(artist, size(-1, -2, 0));
        gap(info, 15);
        songBar = new Bar(look.line, look.accent);
        info.addView(songBar, size(-1, 5, 0));
        panel.addView(info, size(0, -1, 1));
        gap(panel, 14);
        LinearLayout controls = box(true);
        LinearLayout keys = box(false);
        keys.setGravity(Gravity.CENTER);
        keys.addView(round(R.drawable.ic_prev, Lang.t("เพลงก่อนหน้า", "Previous"), 72, 34, 0, look.ink, v -> control(-1)), size(72, 72, 0));
        play = round(R.drawable.ic_play, Lang.t("เล่นหรือหยุด", "Play or pause"), 72, 38, 0xFFFFFFFF, 0xFF07243C, v -> control(0));
        keys.addView(play, size(72, 72, 0));
        keys.addView(round(R.drawable.ic_next, Lang.t("เพลงถัดไป", "Next"), 72, 34, 0, look.ink, v -> control(1)), size(72, 72, 0));
        controls.addView(keys, size(-1, 76, 0));
        gap(controls, 6);
        LinearLayout vol = box(false);
        vol.setGravity(Gravity.CENTER_VERTICAL);
        vol.setBackground(round(0xFF182D40, 28));
        mute = round(R.drawable.ic_vol, Lang.t("ปิดเสียง", "Mute"), 56, 26, 0, 0xFFFFFFFF, v -> changeVolume(AudioManager.ADJUST_TOGGLE_MUTE));
        vol.addView(mute, size(56, 56, 0));
        vol.addView(round(R.drawable.ic_minus, Lang.t("ลดเสียง", "Volume down"), 56, 26, 0, 0xFFFFFFFF, v -> changeVolume(AudioManager.ADJUST_LOWER)), size(56, 56, 0));
        LinearLayout level = box(true);
        volume = text("", 18, 0xFFFFFFFF, true);
        volume.setGravity(Gravity.CENTER);
        volumeBar = new Bar(0x47FFFFFF, 0xFFFFFFFF);
        level.addView(volume, size(-1, -2, 0));
        level.addView(volumeBar, size(-1, 4, 0));
        vol.addView(level, size(0, -2, 1));
        vol.addView(round(R.drawable.ic_plus, Lang.t("เพิ่มเสียง", "Volume up"), 56, 26, 0, 0xFFFFFFFF, v -> changeVolume(AudioManager.ADJUST_RAISE)), size(56, 56, 0));
        controls.addView(vol, size(-1, 56, 0));
        panel.addView(controls, size(256, -2, 0));
        return panel;
    }

    private void premiumKey(LinearLayout bar, int res, String title, int color, View.OnClickListener action) {
        View key = cell(getDrawable(res), true, title, 38, 18, color);
        press(key, 0, 18, action);
        bar.addView(key, size(0, -1, 1));
    }

    private View premiumDock() {
        LinearLayout bar = box(false);
        backdrop.applyGlass(bar, 24, 0);
        premiumKey(bar, R.drawable.ic_map, Lang.t("แผนที่", "Map"), phonePane() ? look.ink : look.accent, v -> openMaps());
        premiumKey(bar, R.drawable.ic_music, Lang.t("เพลง", "Music"), look.ink, v -> openPlayer());
        premiumKey(bar, R.drawable.ic_phone, "CarPlay", look.dark ? 0xFF50E68A : 0xFF007039, v -> {
            if (!phonePane() || canDock() && !mapShown) selectPane(true);
            else expandReceiver();
        });
        bar.getChildAt(2).setOnLongClickListener(v -> { section = "receiver"; go(SETTINGS); return true; });
        premiumKey(bar, R.drawable.ic_car, Lang.t("ดูแลรถ", "Car care"), look.ink, v -> go(CARE));
        premiumKey(bar, R.drawable.ic_apps, Lang.t("แอป", "Apps"), look.ink, v -> go(APPS));
        premiumKey(bar, R.drawable.ic_settings, Lang.t("ตั้งค่า", "Settings"), look.ink, v -> go(SETTINGS));
        return bar;
    }

    private View home() {
        if (premium()) return premiumHome();
        LinearLayout all = box(false);
        all.setPadding(px(28), px(8), px(28), px(24));

        LinearLayout instruments = box(true);
        LinearLayout top = box(false);
        LinearLayout time = box(false);
        time.setGravity(Gravity.CENTER_VERTICAL);
        time.setPadding(px(28), 0, px(28), 0);
        backdrop.applyGlass(time, 30, 0);
        clock = text("", 84, look.ink, false);
        date = text("", 21, look.ink, false);
        date.setSingleLine(false);
        date.setGravity(Gravity.END);
        time.addView(clock);
        time.addView(date, size(0, -2, 1));
        top.addView(time, size(0, -1, 1));
        if (prefs.getBoolean("wx", true)) {
            gap(top, 20);
            top.addView(weatherCard(), size(0, -1, 1));
        }
        instruments.addView(top, size(-1, 0, 128));
        gap(instruments, 20);

        LinearLayout mid = box(false);
        mid.addView(gaugeCard(), size(420, -1, 0));
        gap(mid, 20);
        mid.addView(musicCard(), size(0, -1, 1));
        instruments.addView(mid, size(-1, 0, 396));
        gap(instruments, 20);
        instruments.addView(dock(), size(-1, 0, 100));
        all.addView(instruments, size(0, -1, 1));
        gap(all, 20);
        all.addView(mapCard(), size(330, -1, 0));
        return all;
    }

    private View mapCard() {
        LinearLayout card = box(true);
        card.setPadding(px(12), px(12), px(12), px(12));
        backdrop.applyGlass(card, 30, 0);
        LinearLayout body = box(true);
        body.setGravity(Gravity.CENTER);
        press(body, look.soft, 20, v -> { if (phonePane()) selectPane(true); else openMaps(); });
        mapWell = body;
        boolean waze = prefs.getString("nav", "google").equals("waze");
        FrameLayout ring = new FrameLayout(this);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(look.soft);
        ring.setBackground(circle);
        arrow = icon(R.drawable.ic_arrow, look.accent);
        ring.addView(arrow, new FrameLayout.LayoutParams(px(110), px(110), Gravity.CENTER));
        body.addView(ring, size(200, 200, 0));
        gap(body, 28);
        TextView name = text(phonePane() ? receiver().label : waze ? "Waze" : "Google Maps", 27, look.ink, true);
        name.setGravity(Gravity.CENTER);
        body.addView(name, size(-1, -2, 0));
        heading = text("", 19, look.dim, false);
        heading.setGravity(Gravity.CENTER);
        body.addView(heading, size(-1, -2, 0));
        card.addView(body, size(-1, 0, 1));
        if (phonePane()) {
            gap(card, 8);
            LinearLayout actions = box(false);
            actions.addView(pill(Lang.t("แผนที่ Android", "Android map"), look.soft, look.ink,
                    v -> selectPane(false)), size(0, -1, 1));
            gap(actions, 10);
            actions.addView(pill(Lang.t("เต็มจอ", "Full screen"), look.accent, look.onAccent,
                    v -> expandReceiver()), size(0, -1, 1));
            card.addView(actions, size(-1, 58, 0));
            return card;
        }
        if (canDock() && getPackageManager().getLaunchIntentForPackage(mapPackage()) != null) return card; // The map itself fills the card.
        gap(card, 12);
        LinearLayout go = box(false);
        go.setGravity(Gravity.CENTER);
        press(go, look.accent, 22, v -> openMaps());
        go.addView(icon(R.drawable.ic_arrow, look.onAccent), size(28, 28, 0));
        gap(go, 12);
        go.addView(text(Lang.t("เปิดแผนที่", "Open map"), 23, look.onAccent, true));
        card.addView(go, size(-1, 72, 0));
        return card;
    }

    private View weatherCard() {
        LinearLayout card = box(false);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(px(28), 0, px(24), 0);
        backdrop.applyGlass(card, 30, 0);
        wxIcon = icon(R.drawable.ic_cloud, look.ink);
        card.addView(wxIcon, size(premium() ? 34 : 62, premium() ? 34 : 62, 0));
        gap(card, 20);
        wxTemp = text("", premium() ? 26 : 54, look.ink, false);
        card.addView(wxTemp);
        gap(card, 20);
        LinearLayout words = box(true);
        wxText = text("", 19, look.ink, true);
        wxRange = text("", 19, look.dim, false);
        words.addView(wxText);
        words.addView(wxRange);
        card.addView(words, size(0, -2, 1));
        return card;
    }

    private View gaugeCard() {
        LinearLayout card = box(true);
        card.setPadding(px(20), px(16), px(20), px(16));
        backdrop.applyGlass(card, 30, 0);
        gauge = new GaugeView(this, look);
        gauge.setOnClickListener(v -> {
            if (car.trip < 0) return;
            prefs.edit().putInt("meter", (prefs.getInt("meter", 0) + 1) % 3).apply();
            showCar();
        });
        gauge.setOnLongClickListener(v -> car.trip >= 0 && editMeter());
        showCar();
        if (premium()) {
            LinearLayout hero = box(false);
            gauge.digital = true;
            hero.addView(gauge, size(phonePane() ? 140 : 178, -1, 0));
            ImageView truck = new ImageView(this);
            truck.setImageResource(R.drawable.dmax_pearl);
            truck.setScaleType(ImageView.ScaleType.FIT_CENTER);
            hero.addView(truck, size(0, -1, 1));
            card.addView(hero, size(-1, 0, 1));
        } else card.addView(gauge, size(-1, 0, 1));
        gauge.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> v.post(() -> {
            int[] a = new int[2], o = new int[2];
            v.getLocationInWindow(a);
            backdrop.getLocationInWindow(o);
            backdrop.setCentre(a[0] - o[0] + v.getWidth() / 2f, a[1] - o[1] + v.getHeight() * 170 / 292f);
        }));
        if (prefs.getBoolean("careHome", true)) {
            gap(card, 10);
            strip = box(false);
            strip.setGravity(Gravity.CENTER_VERTICAL);
            strip.setPadding(px(18), 0, px(18), 0);
            press(strip, look.soft, 18, v -> nextCare());
            strip.setOnLongClickListener(v -> { go(CARE); return true; });
            fillStrip();
            card.addView(strip, size(-1, 56, 0));
        }
        return card;
    }

    /** Shows the next care item. With nothing to switch between, opens the page. */
    private void nextCare() {
        List<Care.Item> set = new ArrayList<>();
        for (Care.Item i : care.items) if (i.set) set.add(i);
        if (set.size() < 2) { go(CARE); return; }
        Care.Item now = picked != null ? picked : care.urgent(odo(), warnDays());
        picked = set.get((set.indexOf(now) + 1) % set.size());
        pickedAt = SystemClock.uptimeMillis();
        fillStrip();
        handler.removeCallbacks(unpick);
        handler.postDelayed(unpick, PICK_MS);
    }

    /** The item the driver picked, but one that is nearly due always comes back after a while. */
    private void fillStrip() {
        int odo = odo(), warn = warnDays();
        Care.Item i = care.urgent(odo, warn);
        if (picked != null && (!picked.set || !care.items.contains(picked)
                || i.soon(odo, warn) && SystemClock.uptimeMillis() - pickedAt >= PICK_MS)) picked = null;
        if (picked != null) i = picked;
        strip.removeAllViews();
        strip.addView(text(i == null ? Lang.t("ตั้งค่าดูแลรถ", "Set up car care") : i.name + (i.rest(odo) < 0 ? "" : Lang.t(" เหลืออีก", " in")), 20, look.ink, false), size(0, -2, 1));
        strip.addView(text(i == null ? Lang.t("เริ่ม", "Start") : i.left(odo), 20, i != null && i.soon(odo, warn) ? look.warn : look.ink, true));
    }

    /** The distance grew while a page is open. Never rebuild the care page under someone who is typing. */
    private void odoMoved() {
        if (look == null || odo() == shownOdo) return;
        if (strip != null) { shownOdo = odo(); fillStrip(); }
        else if (page == CARE && !updateShown && !(getCurrentFocus() instanceof EditText)) build();
    }

    private View musicCard() {
        FrameLayout card = new FrameLayout(this);
        card.setBackground(round(0xFF07243C, 30));
        card.setClipToOutline(true);
        art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        card.addView(art, new FrameLayout.LayoutParams(-1, -1));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x0007243C, 0xD907243C, 0xF507243C}));
        card.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout in = box(true);
        in.setGravity(Gravity.BOTTOM);
        in.setPadding(px(28), 0, px(28), px(20));
        in.setOnClickListener(v -> openPlayer());
        song = text("", 27, 0xFFFFFFFF, true);
        artist = text("", 19, 0xFFCFE4F4, false);
        in.addView(song);
        in.addView(artist);
        gap(in, 12);
        songBar = new Bar(0x47FFFFFF, 0xFFFFFFFF);
        in.addView(songBar, size(-1, 6, 0));
        gap(in, 12);
        LinearLayout keys = box(false);
        keys.setGravity(Gravity.CENTER_VERTICAL);
        keys.setPadding(px(16), 0, px(16), 0);
        keys.addView(round(R.drawable.ic_prev, Lang.t("เพลงก่อนหน้า", "Previous track"), 72, 36, 0, 0xFFFFFFFF, v -> control(-1)), size(72, 72, 0));
        keys.addView(new Space(this), size(0, 1, 1));
        play = round(R.drawable.ic_play, Lang.t("เล่นหรือหยุด", "Play or pause"), 80, 40, 0xFFFFFFFF, 0xFF07243C, v -> control(0));
        keys.addView(play, size(80, 80, 0));
        keys.addView(new Space(this), size(0, 1, 1));
        keys.addView(round(R.drawable.ic_next, Lang.t("เพลงถัดไป", "Next track"), 72, 36, 0, 0xFFFFFFFF, v -> control(1)), size(72, 72, 0));
        in.addView(keys, size(-1, -2, 0));
        gap(in, 12);

        LinearLayout vol = box(false);
        vol.setGravity(Gravity.CENTER_VERTICAL);
        mute = round(R.drawable.ic_vol, Lang.t("ปิดเสียง", "Mute"), 64, 32, 0x29FFFFFF, 0xFFFFFFFF, v -> changeVolume(AudioManager.ADJUST_TOGGLE_MUTE));
        vol.addView(mute, size(64, 64, 0));
        gap(vol, 8);
        vol.addView(round(R.drawable.ic_minus, Lang.t("ลดเสียง", "Volume down"), 64, 32, 0x29FFFFFF, 0xFFFFFFFF, v -> changeVolume(AudioManager.ADJUST_LOWER)), size(64, 64, 0));
        gap(vol, 8);
        LinearLayout level = box(true);
        volume = text("", 24, 0xFFFFFFFF, true);
        volume.setGravity(Gravity.CENTER);
        volumeBar = new Bar(0x47FFFFFF, 0xFFFFFFFF);
        level.addView(volume, size(-1, -2, 0));
        level.addView(volumeBar, size(-1, 6, 0));
        vol.addView(level, size(0, -2, 1));
        gap(vol, 8);
        vol.addView(round(R.drawable.ic_plus, Lang.t("เพิ่มเสียง", "Volume up"), 64, 32, 0x29FFFFFF, 0xFFFFFFFF, v -> changeVolume(AudioManager.ADJUST_RAISE)), size(64, 64, 0));
        in.addView(vol, size(-1, -2, 0));
        card.addView(in, new FrameLayout.LayoutParams(-1, -1));
        return card;
    }

    private View dock() {
        LinearLayout bar = box(false);
        bar.setPadding(px(12), px(8), px(12), px(8));
        backdrop.applyGlass(bar, 34, 0);
        String[] ids = dockIds();
        for (int i = 0; i < SLOTS; i++) {
            final int n = i;
            View v = slotView(ids[i], 40, 18, look.ink);
            press(v, 0, 26, x -> openSlot(ids[n], n));
            v.setOnLongClickListener(x -> { slot = n; section = "dock"; go(SETTINGS); return true; });
            bar.addView(v, size(0, -1, 1));
        }
        View all = cell(getDrawable(R.drawable.ic_apps), true, Lang.t("แอป", "Apps"), 40, 18, look.ink);
        press(all, 0, 26, v -> go(APPS));
        bar.addView(all, size(0, -1, 1));
        View screen = cell(getDrawable(R.drawable.ic_screen), true, Lang.t("ทางลัด", "Shortcuts"), 40, 18, look.ink);
        press(screen, 0, 26, v -> { page = HOME; quick = !quick; build(); });
        bar.addView(screen, size(0, -1, 1));
        return bar;
    }

    private View quickPanel() {
        FrameLayout cover = new FrameLayout(this);
        cover.setOnClickListener(v -> { quick = false; build(); });
        LinearLayout p = box(true);
        p.setClickable(true);
        p.setPadding(px(28), px(22), px(28), px(24));
        backdrop.applyGlass(p, 30, look.sheet | 0xF0000000);
        LinearLayout head = box(false);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text(Lang.t("ทางลัด", "Shortcuts"), 27, look.ink, true), size(0, -2, 1));
        head.addView(pill(Lang.t("ปิด", "Close"), look.soft, look.ink, v -> { quick = false; build(); }), size(-2, 52, 0));
        p.addView(head, size(-1, -2, 0));
        gap(p, 16);
        p.addView(segments("mode", "dark", true, "light", Lang.t("สว่าง", "Light"), "dark", Lang.t("มืด", "Dark"), "auto", Lang.t("อัตโนมัติ", "Auto")), size(-1, 66, 0));
        gap(p, 16);
        p.addView(pill(Lang.t("เปลี่ยนพื้นหลัง", "Change background"), look.soft, look.ink, v -> { section = "bg"; go(SETTINGS); }), size(-1, 60, 0));
        gap(p, 16);
        p.addView(sliderRow(Lang.t("ความสว่างจอ", "Brightness"), brightness()), size(-1, 56, 0));
        gap(p, 8);
        p.addView(sliderRow(Lang.t("ความทึบกระจก", "Glass opacity"), glassSlider()), size(-1, 56, 0));
        gap(p, 16);
        p.addView(pill(Lang.t("ตั้งค่ารถ", "Car settings"), look.soft, look.ink, v -> openCarSettings()), size(-1, 60, 0));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(500), -2, Gravity.END | Gravity.BOTTOM);
        lp.setMargins(0, 0, px(28), px(140));
        cover.addView(p, lp);
        cover.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        return cover;
    }

    private void appsPage(LinearLayout sheet) {
        header(sheet, Lang.t("แอปทั้งหมด", "All apps"));
        if (premium()) sheet.addView(dock(), size(-1, 100, 0));
        sheet.addView(appGrid(6, apps, a -> launch(a.component), null), size(-1, 0, 1));
    }

    private interface AppAction { void run(App a); }
    private interface IdAction { void run(String id); }

    private View appGrid(int columns, List<App> list, AppAction action, IdAction pick) { return appGrid(columns, list, action, pick, null); }

    /** A scrolling grid of apps. pick makes it a chooser: those ids (our own shortcuts) come first and now is marked. */
    private View appGrid(int columns, List<App> list, AppAction action, IdAction pick, String now, String... own) {
        boolean choose = pick != null;
        GridLayout g = new GridLayout(this);
        g.setColumnCount(columns);
        for (String id : own) {
            View v = id.equals(AUTO) ? cell(getDrawable(R.drawable.ic_music), true, Lang.t("อัตโนมัติ", "Auto"), 56, 19, look.ink) : slotView(id, 56, 19, look.ink);
            press(v, id.equals(now) ? look.soft : 0, 24, x -> pick.run(id));
            v.setSelected(id.equals(now));
            g.addView(v, gridCell(140));
        }
        for (App a : list) {
            View v = cell(a.icon, false, a.label, choose ? 56 : 84, choose ? 19 : 20, look.ink);
            String id = a.component.flattenToString();
            press(v, id.equals(now) ? look.soft : 0, 28, x -> { if (choose) pick.run(id); else action.run(a); });
            v.setSelected(id.equals(now));
            if (!choose) v.setOnLongClickListener(x -> {
                open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.component.getPackageName(), null)));
                return true;
            });
            g.addView(v, gridCell(choose ? 140 : 180));
        }
        return scroll(g);
    }

    private GridLayout.LayoutParams gridCell(int height) {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        lp.height = px(height);
        return lp;
    }

    // ---- Settings ----

    private int bootNumber() {
        try { return Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, -1); }
        catch (SecurityException denied) { return -1; }
    }

    private void startupPicker(LinearLayout c) {
        String id = prefs.getString("bootApp", "");
        App chosen = find(id);
        row(c, Lang.t("เปิดครั้งเดียวหลังบูต", "Launch once after boot"),
                chosen == null ? Lang.t("ปิด", "Off") : chosen.label,
                pill(Lang.t("ปิด", "Off"), look.soft, look.ink, v -> set("bootApp", "")), 120, 60);
        if (bootNumber() < 0) {
            c.addView(text(Lang.t("จอนี้ไม่รายงานรอบบูต", "Boot counter unavailable"), 20, look.dim, false));
            return;
        }
        c.addView(appGrid(5, apps, null, picked -> {
            prefs.edit().putInt("lastBoot", bootNumber()).apply();
            set("bootApp", picked);
        }, id), size(-1, 0, 1));
    }

    // A return from another app, a redraw and a screen wake are not new boots.
    private void launchAfterBoot() {
        if (!started || !hasWindowFocus() || page != HOME || quick || asking || updateShown) return;
        String id = prefs.getString("bootApp", "");
        if (id.isEmpty()) return;
        int boot = bootNumber();
        if (boot < 0 || prefs.getInt("lastBoot", boot) == boot) return;
        ComponentName target = ComponentName.unflattenFromString(id);
        if (target == null || target.getPackageName().equals(getPackageName())) return;
        if (phonePane() && target.equals(receiver().component)) return;
        prefs.edit().putInt("lastBoot", boot).apply();
        launch(target);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && started) launchAfterBoot();
    }

    private void settingsPage(LinearLayout sheet) {
        header(sheet, Lang.t("ตั้งค่า", "Settings"));
        LinearLayout body = box(false);
        LinearLayout nav = box(true);
        for (String[] s : sections) {
            boolean on = s[0].equals(section);
            TextView t = pill(s[1], on ? look.accent : 0, on ? look.onAccent : look.ink, v -> { section = s[0]; build(); });
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setSelected(on);
            LinearLayout.LayoutParams lp = size(-1, 0, 1);
            lp.bottomMargin = px(8);
            nav.addView(t, lp);
        }
        body.addView(nav, size(270, -1, 0));
        gap(body, 24);
        LinearLayout card = box(true);
        card.setPadding(px(32), px(14), px(32), px(14));
        backdrop.applyGlass(card, 30, 0);
        fillSection(card);
        body.addView(card, size(0, -1, 1));
        sheet.addView(body, size(-1, 0, 1));
    }

    private void fillSection(LinearLayout c) {
        switch (section) {
            case "receiver": receiverSettings(c); break;
            case "startup": startupPicker(c); break;
            case "look":
                row(c, "D-MAX Hi-Lander", Lang.t("ปิดเพื่อใช้หน้าหลัก CarOps เดิม", "Turn off for the original CarOps layout"), toggle("premium"), 104, 60);
                row(c, Lang.t("โหมดสี", "Colour mode"), Lang.t("อัตโนมัติ: มืดช่วง 18:00 ถึง 06:00", "Auto: dark from 18:00 to 06:00"), segments("mode", "dark", false, "light", Lang.t("สว่าง", "Light"), "dark", Lang.t("มืด", "Dark"), "auto", Lang.t("อัตโนมัติ", "Auto")), -2, 66);
                row(c, Lang.t("ความสว่างหน้าจอ", "Screen brightness"), canBright() ? Lang.t("ปรับความสว่างของจอรถ", "Adjusts the car screen") : Lang.t("ต้องเปิดสิทธิ์ก่อน แตะแถบเพื่อเปิด", "Needs permission. Tap the slider to allow"), brightness(), 440, 56);
                row(c, Lang.t("ความทึบของกระจก", "Glass opacity"), Lang.t("ทึบขึ้นจะอ่านง่ายตอนแดดแรง", "Higher is easier to read in bright sun"), glassSlider(), 440, 56);
                row(c, Lang.t("แสงพื้นหลังตามความเร็ว", "Background glow follows speed"), Lang.t("ใช้กับพื้นหลังมาตรวัด ปิดถ้าเครื่องหน่วง", "For the gauge background. Turn off if the unit lags"), toggle("glow"), 104, 60);
                break;
            case "bg": backgrounds(c); break;
            case "dock": dockEditor(c); break;
            case "music": musicPicker(c); break;
            case "speed":
                row(c, Lang.t("เตือนเมื่อขับเร็วเกิน", "Speeding alert"), Lang.t("ตัวเลขความเร็วเปลี่ยนเป็นสีแดง", "The speed turns red"), toggle("alert"), 104, 60);
                int limit = prefs.getInt("limit", 90);
                row(c, Lang.t("เตือนที่ความเร็ว", "Alert at"), Lang.t("วัดจาก GPS อาจต่างจากหน้าปัดรถ", "From GPS, may differ from the car's dial"), stepper(limit + Lang.t(" กม./ชม.", " km/h"), 170, null,
                        d -> set("limit", Math.max(30, Math.min(GaugeView.MAX, limit + d * 5)))), -2, 64);
                break;
            case "care":
                row(c, Lang.t("แสดงบนหน้าหลัก", "Show on home screen"), Lang.t("โชว์รายการที่ใกล้ครบกำหนดที่สุด", "Shows the item due soonest"), toggle("careHome"), 104, 60);
                row(c, Lang.t("เตือนล่วงหน้า", "Remind me early"), Lang.t("สำหรับรายการที่นับตามวันที่", "For items due on a date"), segments("warnDays", "30", false, "7", Lang.t("7 วัน", "7 days"), "15", Lang.t("15 วัน", "15 days"), "30", Lang.t("30 วัน", "30 days")), -2, 66);
                row(c, Lang.t("รายการดูแลรถ", "Car care items"), Lang.t("ทั้งหมด ", "Total: ") + care.items.size() + Lang.t(" รายการ", ""), pill(Lang.t("จัดการ", "Manage"), look.soft, look.ink, v -> go(CARE)), -2, 64);
                break;
            case "map":
                row(c, Lang.t("แอปแผนที่", "Map app"), Lang.t("ใช้กับการ์ดแผนที่บนหน้าหลัก", "Used by the map card on the home screen"), segments("nav", "google", false, "google", "Google Maps", "waze", "Waze"), -2, 66);
                row(c, Lang.t("แสดงแผนที่ในการ์ด", "Show map in the card"), windowsAllowed() ? Lang.t("ถ้าปิด แผนที่จะเปิดเต็มจอหลังรีสตาร์ทจอรถ", "If off, the map opens full screen after a restart") : Lang.t("เครื่องนี้ยังไม่ได้เปิดโหมดหน้าต่าง", "Window mode is off on this unit"), toggle("embed"), 104, 60);
                row(c, Lang.t("แสดงอากาศ", "Show weather"), Lang.t("ส่งตำแหน่งโดยประมาณไปที่ Open-Meteo", "Sends your approximate location to Open-Meteo"), toggle("wx"), 104, 60);
                break;
            default:
                LinearLayout list = box(true);
                c.addView(scroll(list), size(-1, 0, 1));
                c = list;
                row(c, Lang.t("เวอร์ชัน", "Version"), Update.current(this), pill(Lang.t("ตรวจอัปเดต", "Check for updates"), look.soft, look.ink, v -> checkUpdate(true)), -2, 64);
                row(c, Lang.t("ตำแหน่ง", "Location"), drive.allowed() ? Lang.t("เปิดสิทธิ์แล้ว", "Allowed") : Lang.t("ใช้กับความเร็วและอากาศ", "Used for speed and weather"), pill(drive.allowed() ? Lang.t("ดูสิทธิ์", "View") : Lang.t("เปิดสิทธิ์", "Allow"), look.soft, look.ink, v -> {
                    if (drive.allowed()) open(appDetails()); else askLocation();
                }), -2, 64);
                row(c, Lang.t("ควบคุมเพลง", "Music control"), listening ? Lang.t("เปิดสิทธิ์แล้ว", "Allowed") : Lang.t("ให้เห็นชื่อเพลงและกดเปลี่ยนเพลงได้", "Shows the song and lets you change it"), pill(listening ? Lang.t("ดูสิทธิ์", "View") : Lang.t("เปิดสิทธิ์", "Allow"), look.soft, look.ink,
                        v -> open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))), -2, 64);
                row(c, Lang.t("ตั้งค่าของจอรถ", "Car unit settings"), Lang.t("เสียง หน้าจอ Wi-Fi และบลูทูธ", "Sound, display, Wi-Fi and Bluetooth"), pill(Lang.t("เปิด", "Open"), look.soft, look.ink, v -> openCarSettings()), -2, 64);
                row(c, Lang.t("หน้าหลักเดิม", "Original home screen"), Lang.t("สลับกลับไปใช้ launcher ที่มากับเครื่อง", "Switch back to the launcher that came with the unit"), pill(Lang.t("เปลี่ยน", "Change"), look.soft, look.ink,
                        v -> open(new Intent(Settings.ACTION_HOME_SETTINGS))), -2, 64);
        }
    }

    private void row(LinearLayout card, String name, String sub, View control, int w, int h) {
        LinearLayout r = box(false);
        r.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout words = box(true);
        words.addView(text(name, 23, look.ink, false));
        words.addView(text(sub, 18, look.dim, false));
        r.addView(words, size(0, -2, 1));
        gap(r, 24);
        control.setContentDescription(name);
        r.addView(control, size(w, h, 0));
        card.addView(r, size(-1, 100, 0));
        View line = new View(this);
        line.setBackgroundColor(look.soft);
        card.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, px(1))));
    }

    private void backgrounds(LinearLayout c) {
        c.addView(text(Lang.t("แตะเพื่อเลือก สีจะเปลี่ยนตามโหมดสว่างและมืด", "Tap to choose. Colours follow light and dark mode"), 21, look.ink, false));
        String now = prefs.getString("bg", "gauge");
        for (int r = 0; r < 2; r++) {
            gap(c, 14);
            LinearLayout line = box(false);
            for (int i = 0; i < 3; i++) {
                String[] s = scenes[r * 3 + i];
                boolean on = s[0].equals(now), mine = s[0].equals("photo");
                LinearLayout item = box(true);
                FrameLayout frame = new FrameLayout(this);
                GradientDrawable ring = round(look.soft, 22);
                if (on) ring.setStroke(px(4), look.accent);
                frame.setBackground(ring);
                frame.setPadding(px(6), px(6), px(6), px(6));
                ImageView pic = new ImageView(this);
                pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
                pic.setBackground(round(look.soft, 18));
                pic.setClipToOutline(true);
                if (!mine) pic.setImageResource(getResources().getIdentifier("scene_" + s[0] + (look.dark ? "_dark" : "_light"), "drawable", getPackageName()));
                else if (photo != null) pic.setImageBitmap(photo);
                else {
                    pic.setImageDrawable(tinted(R.drawable.ic_image, look.ink));
                    pic.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                }
                frame.addView(pic, new FrameLayout.LayoutParams(-1, -1));
                item.addView(frame, size(-1, 0, 1));
                TextView t = text(s[1], 20, look.ink, false);
                t.setGravity(Gravity.CENTER);
                item.addView(t, size(-1, -2, 0));
                item.setSelected(on);
                item.setContentDescription(Lang.t("พื้นหลัง ", "Background: ") + s[1]);
                item.setOnClickListener(v -> {
                    if (!mine) set("bg", s[0]);
                    else if (photo != null && !on) set("bg", "photo");
                    else pickPhoto();
                });
                if (i > 0) gap(line, 16);
                line.addView(item, size(0, -1, 1));
            }
            c.addView(line, size(-1, 0, 1));
        }
    }

    private void dockEditor(LinearLayout c) {
        c.addView(text(Lang.t("แตะช่องที่จะเปลี่ยน แล้วแตะแอปที่ต้องการ", "Tap a slot, then tap the app you want"), 21, look.ink, false));
        gap(c, 12);
        LinearLayout line = box(false);
        String[] ids = dockIds();
        for (int i = 0; i < SLOTS; i++) {
            final int n = i;
            boolean on = i == slot;
            View v = slotView(ids[i], 42, 19, on ? look.onAccent : look.ink);
            press(v, on ? look.accent : look.soft, 24, x -> { slot = n; build(); });
            v.setSelected(on);
            if (i > 0) gap(line, 12);
            line.addView(v, size(0, -1, 1));
        }
        c.addView(line, size(-1, 118, 0));
        gap(c, 16);
        c.addView(text(Lang.t("แอปในเครื่อง", "Installed apps"), 21, look.ink, false));
        c.addView(appGrid(6, apps, null, this::assign, null, OWN_SETTINGS, CAR_SETTINGS), size(-1, 0, 1));
    }

    private void musicPicker(LinearLayout c) {
        c.addView(text(Lang.t("แอปเพลงของการ์ดบนหน้าหลัก", "Music app for the home card"), 23, look.ink, false));
        c.addView(text(Lang.t("อัตโนมัติ: ใช้แอปที่กำลังเล่นอยู่ ถ้าเลือกแอป การ์ดจะคุมแอปนั้นแอปเดียว", "Auto: whichever app is playing. If you pick one, the card controls only that app"), 18, look.dim, false));
        gap(c, 12);
        List<App> list = new ArrayList<>(); // Music apps first.
        for (App a : apps) if (a.line == R.drawable.ic_music) list.add(a);
        for (App a : apps) if (a.line != R.drawable.ic_music) list.add(a);
        View grid = appGrid(6, list, null, id -> set("music", id), musicId(), AUTO);
        c.addView(grid, size(-1, 0, 1));
    }

    private void assign(String id) {
        String[] ids = dockIds();
        for (int i = 0; i < SLOTS; i++) if (id.equals(ids[i])) ids[i] = ids[slot]; // Swap instead of showing it twice.
        ids[slot] = id;
        set("dock", TextUtils.join("\n", ids));
    }

    // ---- Car care ----

    private void setOdo(int km) {
        prefs.edit().putFloat("metres", 0).apply(); // Count the next kilometre from here.
        set("odo", km);
    }

    private int odo() { return prefs.getInt("odo", 0); }
    private int warnDays() { return Integer.parseInt(prefs.getString("warnDays", "30")); }

    private Ledger ledger;
    private boolean logError;

    private void readLedger() {
        try {
            Ledger book = new Ledger();
            org.json.JSONArray data = new org.json.JSONArray(prefs.getString("expenses.v1", "[]"));
            for (int i = 0; i < data.length(); i++) {
                org.json.JSONArray a = data.getJSONArray(i);
                book.rows.add(new Ledger.Entry(LocalDate.parse(a.getString(0)), a.getInt(1), a.getLong(2),
                        a.getInt(3), a.getBoolean(4), a.getString(5)));
            }
            book.order();
            ledger = book;
        } catch (org.json.JSONException | RuntimeException bad) {
            logError = true; // Never replace unreadable records with an empty list.
        }
    }

    private void changeRecord(Ledger.Entry old, Ledger.Entry value) {
        Ledger book = new Ledger();
        book.rows.addAll(ledger.rows);
        if (old != null) book.rows.remove(old);
        if (value != null) book.rows.add(value);
        book.order();
        org.json.JSONArray data = new org.json.JSONArray();
        for (Ledger.Entry e : book.rows) {
            data.put(new org.json.JSONArray().put(e.day.toString()).put(e.km).put(e.satang)
                    .put(e.ml).put(e.full).put(e.note));
        }
        prefs.edit().putString("expenses.v1", data.toString()).apply();
        ledger = book;
        build();
    }

    private static String money(long satang) {
        return String.format(Locale.US, "฿%,.2f", satang / 100.0);
    }

    private void expenses(LinearLayout sheet) {
        LinearLayout head = header(sheet, Lang.t("ประวัติและค่าใช้จ่าย", "Vehicle expenses"));
        if (logError) {
            sheet.addView(text(Lang.t("อ่านประวัติไม่ได้ ข้อมูลเดิมยังอยู่", "Cannot read history. Data preserved."), 23, look.warn, true));
            return;
        }
        head.addView(pill(Lang.t("+ เติมน้ำมัน", "+ Fuel"), look.accent, look.onAccent,
                v -> entryDialog(true, null)), 1, size(190, 60, 0));
        head.addView(pill(Lang.t("+ ซ่อมบำรุง", "+ Service"), look.soft, look.ink,
                v -> entryDialog(false, null)), 2, size(200, 60, 0));
        Ledger.Totals t = ledger.totals();
        LinearLayout totals = box(false);
        totals.addView(text(Lang.t("น้ำมัน  ", "Fuel  ") + money(t.fuel), 23, look.ink, true), size(0, -2, 1));
        totals.addView(text(Lang.t("ซ่อมบำรุง  ", "Service  ") + money(t.service), 23, look.ink, true), size(0, -2, 1));
        totals.addView(text(Lang.t("รวมทั้งหมด  ", "Total  ") + money(t.fuel + t.service), 23, look.accent, true), size(0, -2, 1));
        sheet.addView(totals, size(-1, 46, 0));
        String stats = t.distance == 0
                ? Lang.t("บันทึกเต็มถัง 2 ครั้งที่เลขไมล์ต่างกันเพื่อดูอัตราสิ้นเปลือง", "Log two full tanks at different odometer readings to see economy")
                : String.format(Locale.US, Lang.t("ช่วงเต็มถัง  %,d กม.  •  %.2f กม./ลิตร  •  ค่าน้ำมัน %.2f บาท/กม.",
                        "Full tank intervals  %,d km  •  %.2f km/L  •  Fuel %.2f THB/km"), t.distance, t.efficiency(), t.perKm());
        sheet.addView(text(stats, 21, look.dim, false), size(-1, 44, 0));
        gap(sheet, 10);
        LinearLayout list = box(true);
        if (ledger.rows.isEmpty()) list.addView(text(Lang.t("ยังไม่มีรายการ กด + เพื่อเริ่มบันทึก", "No records yet. Tap + to start."), 23, look.ink, false));
        for (int i = ledger.rows.size() - 1; i >= 0; i--) {
            Ledger.Entry e = ledger.rows.get(i);
            LinearLayout line = box(false);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(px(20), 0, px(20), 0);
            press(line, look.soft, 18, v -> entryDialog(e.ml > 0, e));
            String kind = e.ml == 0 ? Lang.t("ซ่อมบำรุง", "Service")
                    : String.format(Locale.US, "%.3f L", e.ml / 1000.0) + (e.full ? Lang.t(" เต็มถัง", " Full") : Lang.t(" เติมย่อย", " Partial"));
            line.addView(text(e.day.toString(), 20, look.dim, false), size(165, -2, 0));
            line.addView(text(Care.num(e.km) + " km", 20, look.ink, false), size(170, -2, 0));
            line.addView(text(kind + "   " + e.note, 21, look.ink, false), size(0, -2, 1));
            line.addView(text(money(e.satang) + "   ›", 22, look.accent, true));
            list.addView(line, size(-1, 74, 0));
            gap(list, 8);
        }
        sheet.addView(scroll(list), size(-1, 0, 1));
    }

    private EditText field(LinearLayout form, String hint, String value, int type) {
        EditText input = new EditText(form.getContext());
        input.setSingleLine();
        input.setInputType(type);
        input.setHint(hint);
        input.setText(value);
        input.setSelectAllOnFocus(true);
        form.addView(input, size(-1, -2, 0));
        return input;
    }

    private void entryDialog(boolean fuel, Ledger.Entry old) {
        if (drive.speed > 0) { say(Lang.t("กรุณาจอดรถก่อน", "Park first")); return; }
        AlertDialog.Builder b = new AlertDialog.Builder(this, look.dark ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert);
        ScrollView scroll = new ScrollView(b.getContext());
        LinearLayout form = new LinearLayout(b.getContext());
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(px(24), 0, px(24), 0);
        scroll.addView(form);
        android.widget.Button dateButton = new android.widget.Button(b.getContext());
        dateButton.setText((old == null ? LocalDate.now() : old.day).toString());
        dateButton.setOnClickListener(v -> {
            LocalDate d = LocalDate.parse(dateButton.getText());
            new android.app.DatePickerDialog(this, (p, y, m, day) -> dateButton.setText(LocalDate.of(y, m + 1, day).toString()),
                    d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth()).show();
        });
        form.addView(dateButton);
        int number = InputType.TYPE_CLASS_NUMBER, decimal = number | InputType.TYPE_NUMBER_FLAG_DECIMAL;
        EditText km = field(form, Lang.t("เลขไมล์จริง (กม.)", "Odometer (km)"), old == null ? "" : "" + old.km, number);
        EditText cost = field(form, Lang.t("ยอดที่จ่าย (บาท)", "Total paid (THB)"), old == null ? "" : java.math.BigDecimal.valueOf(old.satang, 2).toPlainString(), decimal);
        EditText litres = fuel ? field(form, Lang.t("จำนวนลิตร", "Litres"), old == null ? "" : java.math.BigDecimal.valueOf(old.ml, 3).toPlainString(), decimal) : null;
        android.widget.CheckBox full = new android.widget.CheckBox(b.getContext());
        full.setText(Lang.t("เติมจนเต็มถัง", "Filled to full"));
        full.setChecked(old != null && old.full);
        if (fuel) form.addView(full);
        EditText note = field(form, Lang.t("รายละเอียด / ร้าน", "Details / shop"), old == null ? "" : old.note, InputType.TYPE_CLASS_TEXT);
        note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
        b.setTitle(fuel ? Lang.t("เติมน้ำมัน", "Fuel") : Lang.t("ซ่อมบำรุง", "Service"))
                .setView(scroll).setNegativeButton(Lang.t("ยกเลิก", "Cancel"), null)
                .setPositiveButton(Lang.t("บันทึก", "Save"), null);
        if (old != null) b.setNeutralButton(Lang.t("ลบ", "Delete"), null);
        AlertDialog dialog = b.show();
        if (old != null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v ->
                new AlertDialog.Builder(b.getContext()).setMessage(Lang.t("ลบรายการนี้?", "Delete this record?"))
                    .setNegativeButton(Lang.t("ยกเลิก", "Cancel"), null)
                    .setPositiveButton(Lang.t("ลบ", "Delete"), (d, n) -> { changeRecord(old, null); dialog.dismiss(); }).show());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                LocalDate day = LocalDate.parse(dateButton.getText());
                if (day.isAfter(LocalDate.now())) throw new IllegalArgumentException();
                Ledger.Entry e = new Ledger.Entry(day, Integer.parseInt(km.getText().toString()),
                        Ledger.amount(cost.getText().toString(), 2),
                        fuel ? Math.toIntExact(Ledger.amount(litres.getText().toString(), 3)) : 0,
                        full.isChecked(), note.getText().toString().trim());
                changeRecord(old, e);
                dialog.dismiss();
            } catch (IllegalArgumentException | ArithmeticException bad) {
                say(Lang.t("ตรวจวันที่ เลขไมล์ตามลำดับ และจำนวนที่กรอก", "Check date, odometer order and amounts"));
            }
        });
    }

    private void carePage(LinearLayout sheet) {
        LinearLayout head = header(sheet, Lang.t("ดูแลรถ", "Car care"));
        LinearLayout miles = box(false);
        miles.setGravity(Gravity.CENTER_VERTICAL);
        miles.addView(text(car.counts() ? Lang.t("เลขไมล์ (นับจากรถ)", "Odometer (from the car)") : Lang.t("เลขไมล์", "Odometer"), 20, look.dim, false));
        gap(miles, 14);
        miles.addView(pill(odo() == 0 ? Lang.t("แตะเพื่อกรอก", "Tap to enter") : Care.num(odo()) + Lang.t(" กม.", " km"), look.soft, look.ink,
                v -> askNumber(Lang.t("เลขไมล์ตอนนี้ (กม.)", "Current odometer (km)"), odo(), this::setOdo)), size(-2, 60, 0));
        gap(miles, 20);
        head.addView(miles, 1, size(-2, -2, 0));
        head.addView(pill(Lang.t("น้ำมัน / ค่าซ่อม", "Fuel / service"), look.accent, look.onAccent,
                v -> go(EXPENSES)), 1, size(225, 60, 0));

        selected = Math.max(0, Math.min(selected, care.items.size() - 1));
        LinearLayout body = box(false);
        LinearLayout left = box(true), list = box(true);
        TextView[] names = new TextView[care.items.size()];
        for (int i = 0; i < care.items.size(); i++) {
            final int n = i;
            Care.Item it = care.items.get(i);
            boolean soon = it.soon(odo(), warnDays());
            LinearLayout r = box(true);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(px(24), 0, px(24), 0);
            GradientDrawable bg = round(look.glass(), 24);
            if (n == selected) bg.setStroke(px(3), look.accent);
            r.setBackground(new RippleDrawable(ColorStateList.valueOf(look.soft), bg, null));
            r.setSelected(n == selected);
            r.setOnClickListener(v -> { selected = n; build(); });
            LinearLayout line = box(false);
            line.setGravity(Gravity.CENTER_VERTICAL);
            names[i] = text(it.name, 23, look.ink, true);
            line.addView(names[i]);
            gap(line, 14);
            line.addView(text(it.dueText(), 18, look.dim, false), size(0, -2, 1));
            line.addView(text(it.left(odo()), 23, soon ? look.warn : it.set ? look.ink : look.dim, true));
            r.addView(line, size(-1, -2, 0));
            gap(r, 8);
            Bar bar = new Bar(look.soft, soon ? look.warn : look.accent);
            bar.set(it.set ? it.used(odo()) : 0);
            r.addView(bar, size(-1, 7, 0));
            LinearLayout.LayoutParams lp = size(-1, 86, 0);
            lp.bottomMargin = px(10);
            list.addView(r, lp);
        }
        left.addView(scroll(list), size(-1, 0, 1));
        gap(left, 12);
        left.addView(pill(Lang.t("+ เพิ่มรายการ", "+ Add item"), look.soft, look.ink, v -> edit(() -> {
            Care.Item it = care.add(Lang.t("รายการใหม่", "New item"), false, 10000);
            it.last = odo();
            selected = care.items.size() - 1;
        })), size(-1, 66, 0));
        body.addView(left, size(0, -1, 1));
        gap(body, 24);
        LinearLayout card = box(true);
        card.setPadding(px(26), px(22), px(26), px(22));
        backdrop.applyGlass(card, 30, 0);
        if (!care.items.isEmpty()) editor(card, care.items.get(selected), names[selected]);
        body.addView(card, size(460, -1, 0));
        sheet.addView(body, size(-1, 0, 1));
    }

    private void editor(LinearLayout c, Care.Item it, TextView label) {
        EditText name = new EditText(this);
        name.setText(it.name);
        name.setSingleLine();
        name.setContentDescription(Lang.t("ชื่อรายการ", "Item name"));
        name.setTextColor(look.ink);
        name.setTypeface(Look.face(this, false));
        name.setTextSize(0, px(23));
        name.setBackground(round(look.soft, 20));
        name.setPadding(px(20), 0, px(20), 0);
        name.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable s) { it.name = s.toString(); label.setText(it.name); care.save(); }
        });
        c.addView(name, size(-1, 58, 0));
        gap(c, 14);
        LinearLayout type = segmentBox();
        segment(type, Lang.t("วันที่", "Date"), it.byDate, true, v -> edit(() -> it.byDate = true));
        segment(type, Lang.t("ระยะทาง", "Distance"), !it.byDate, true, v -> edit(() -> it.byDate = false));
        c.addView(type, size(-1, 60, 0));
        gap(c, 14);
        if (it.byDate) {
            LocalDate d = it.due;
            step(c, Lang.t("วัน", "Day"), "" + d.getDayOfMonth(), null, n -> due(it, d.plusDays(n)));
            step(c, Lang.t("เดือน", "Month"), Care.month(d), null, n -> due(it, d.plusMonths(n)));
            step(c, Lang.t("ปี", "Year"), "" + Care.year(d), null, n -> due(it, d.plusYears(n)));
        } else {
            step(c, Lang.t("ทำล่าสุดที่", "Last done at"), Care.num(it.last), v -> askNumber(Lang.t("ทำล่าสุดที่เลขไมล์ (กม.)", "Last done at odometer (km)"), it.last, n -> edit(() -> { it.last = n; it.set = true; })),
                    n -> edit(() -> { it.last = Math.max(0, it.last + n * 500); it.set = true; }));
            step(c, Lang.t("ทำทุกๆ (กม.)", "Every (km)"), Care.num(it.every), v -> askNumber(Lang.t("ทำทุกๆ กี่กิโลเมตร", "Repeat every how many km"), it.every, n -> edit(() -> it.every = Math.max(1000, n))),
                    n -> edit(() -> it.every = Math.max(1000, it.every + n * 1000)));
        }
        c.addView(new Space(this), size(-1, 0, 1));
        c.addView(pill(!it.byDate ? Lang.t("ทำแล้ววันนี้ เริ่มนับใหม่", "Done today, start again") : it.set ? Lang.t("ต่ออายุแล้ว เลื่อนไปอีก 1 ปี", "Renewed, move on 1 year") : Lang.t("ใช้วันที่นี้", "Use this date"), look.accent, look.onAccent, v -> {
            if (!it.byDate && odo() == 0) { say(Lang.t("กรอกเลขไมล์ด้านบนก่อน", "Enter the odometer above first")); return; }
            edit(() -> {
                if (!it.byDate) it.last = odo();
                else if (it.set) it.due = it.due.plusYears(1);
                it.set = true;
            });
        }), size(-1, 70, 0));
        gap(c, 12);
        LinearLayout last = box(false);
        TextView back = pill(Lang.t("เลิกทำ", "Undo"), look.soft, look.ink, v -> { if (undo != null) { care.load(undo); undo = null; care.save(); build(); } });
        back.setEnabled(undo != null);
        back.setAlpha(undo != null ? 1 : .45f);
        last.addView(back, size(0, 56, 1));
        gap(last, 10);
        last.addView(pill(Lang.t("ลบรายการ", "Delete item"), look.soft, look.warn, v -> edit(() -> care.items.remove(it))), size(0, 56, 1));
        c.addView(last, size(-1, -2, 0));
    }

    private void due(Care.Item it, LocalDate d) { edit(() -> { it.due = d; it.set = true; }); }

    /** Applies a change to the list, keeping the previous state for one undo. */
    private void edit(Runnable change) {
        undo = care.toJson();
        change.run();
        care.save();
        build();
    }

    private void step(LinearLayout c, String name, String value, View.OnClickListener type, IntConsumer by) {
        LinearLayout r = box(false);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(text(name, 20, look.ink, false), size(0, -2, 1));
        r.addView(stepper(value, 124, type, by));
        c.addView(r, size(-1, 66, 0));
    }

    private void askNumber(String title, int now, IntConsumer done) {
        asking = true;
        coverMap();
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(7)});
        if (now > 0) e.setText(String.valueOf(now));
        e.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this, look.dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle(title).setView(e).setNegativeButton(Lang.t("ยกเลิก", "Cancel"), null)
                .setPositiveButton(Lang.t("บันทึก", "Save"), (d, w) -> { if (e.length() > 0) done.accept(Integer.parseInt(e.getText().toString())); })
                .setOnDismissListener(d -> { asking = false; if (page == HOME) dockMapSoon(); }).show();
        e.requestFocus();
    }

    // ---- Apps ----

    private void loadApps() {
        worker.execute(() -> {
            PackageManager pm = getPackageManager();
            List<App> found = new ArrayList<>();
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                if (r.activityInfo.packageName.equals(getPackageName())) continue;
                App a = new App();
                a.label = r.loadLabel(pm).toString();
                a.component = new ComponentName(r.activityInfo.packageName, r.activityInfo.name);
                a.icon = r.loadIcon(pm);
                a.line = lineIcon(a);
                found.add(a);
            }
            Collator order = Collator.getInstance(Lang.locale());
            Collections.sort(found, (x, y) -> order.compare(x.label, y.label));
            runOnUiThread(() -> { apps.clear(); apps.addAll(found); if (listening) connectMedia(); build(); });
        });
    }

    private static int lineIcon(App a) {
        String s = (a.label + " " + a.component.getPackageName()).toLowerCase(Locale.ROOT);
        for (Object[] k : KNOWN) for (int i = 1; i < k.length; i++) if (s.contains((String) k[i])) return (int) k[0];
        return 0;
    }

    private String[] dockIds() {
        String saved = prefs.getString("dock", null);
        String[] ids = new String[SLOTS];
        if (saved != null) {
            String[] s = saved.split("\n", -1);
            for (int i = 0; i < SLOTS; i++) ids[i] = i < s.length ? s[i] : "";
            return ids;
        }
        for (int i = 0; i < SLOTS - 1; i++) {
            ids[i] = "";
            for (App a : apps) if (a.line == (int) KNOWN[i][0]) { ids[i] = a.component.flattenToString(); break; }
        }
        ids[SLOTS - 1] = OWN_SETTINGS;
        for (int i = 0; i < SLOTS; i++) if (ids[i].isEmpty()) { ids[i] = CAR_SETTINGS; break; } // Use a slot without a matching app.
        return ids;
    }

    private App find(String id) {
        for (App a : apps) if (a.component.flattenToString().equals(id)) return a;
        return null;
    }

    /** The chosen music app, or AUTO. A removed app counts as AUTO. */
    private String musicId() {
        String id = prefs.getString("music", AUTO);
        return find(id) == null ? AUTO : id;
    }

    private View slotView(String id, int iconSize, int textSize, int color) {
        if (CAR_SETTINGS.equals(id)) return cell(getDrawable(R.drawable.ic_car), true, Lang.t("ตั้งค่ารถ", "Car settings"), iconSize, textSize, color);
        if (OWN_SETTINGS.equals(id)) return cell(getDrawable(R.drawable.ic_settings), true, Lang.t("ตั้งค่า", "Settings"), iconSize, textSize, color);
        App a = find(id);
        if (a == null) return cell(getDrawable(R.drawable.ic_plus), true, Lang.t("เลือกแอป", "Choose app"), iconSize, textSize, color);
        return a.line != 0 ? cell(getDrawable(a.line), true, a.label, iconSize, textSize, color) : cell(a.icon, false, a.label, iconSize, textSize, color);
    }

    private void openSlot(String id, int n) {
        App a = find(id);
        if (OWN_SETTINGS.equals(id)) go(SETTINGS);
        else if (CAR_SETTINGS.equals(id)) openCarSettings();
        else if (a != null) launch(a.component);
        else { slot = n; section = "dock"; go(SETTINGS); }
    }

    private void launch(ComponentName c) {
        if (c.getPackageName().equals(mapPackage())) { openMaps(); return; }
        open(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(c));
    }

    private boolean open(Intent i) {
        mapDockedAt = 0;
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            return true;
        } catch (RuntimeException e) { // Not installed, or not exported by the vendor.
            say(Lang.t("เปิดไม่ได้บนเครื่องนี้", "Can't open this on this unit"));
            return false;
        }
    }

    // The receiver owns the iPhone session. Its presence does not imply a connected phone.
    private App receiver() {
        String chosen = prefs.getString("receiver", "");
        if (!chosen.isEmpty()) return find(chosen);
        App match = null;
        for (App a : apps) {
            String label = a.label.toLowerCase(Locale.ROOT).replaceAll("[ _.-]", "");
            if (!label.matches("(zlink|tlink|carletter|autokit|carplay|carlink)[0-9]*")) continue;
            if (match != null) return null; // Ask when there are several candidates.
            match = a;
        }
        return match;
    }

    private boolean phonePane() {
        return premium() && prefs.getString("paneChoice", "phone").equals("phone") && receiver() != null;
    }

    private void selectPane(boolean phone) {
        if (phone && receiver() == null) {
            section = "receiver";
            go(SETTINGS);
            return;
        }
        coverMap();
        prefs.edit().putString("paneChoice", phone ? "phone" : "map").apply();
        mapFails = false;
        mapReturns = 0;
        page = HOME;
        quick = false;
        build();
    }

    private void receiverSettings(LinearLayout c) {
        App app = receiver();
        String detail = Lang.t("เลือกแอปที่มากับจอด้านล่าง", "Choose the unit's receiver below");
        if (app != null) {
            String pkg = app.component.getPackageName();
            detail = app.label + "  ·  " + pkg;
            try {
                String version = getPackageManager().getPackageInfo(pkg, 0).versionName;
                if (version != null) detail = app.label + "  v" + version + "  ·  " + pkg;
            } catch (PackageManager.NameNotFoundException ignored) {}
        }
        row(c, Lang.t("แอปรับ CarPlay", "CarPlay receiver"), detail,
                pill(Lang.t("ค้นหาอัตโนมัติ", "Auto detect"), look.soft, look.ink, v -> {
                    prefs.edit().remove("receiver").apply();
                    mapFails = false;
                    build();
                }), 196, 60);
        row(c, Lang.t("ช่องขวาเมื่อใช้ธีม D-MAX", "D-MAX right panel"),
                windowsAllowed() && prefs.getBoolean("embed", true)
                    ? Lang.t("แอปต้องรองรับหน้าต่างย่อย", "Requires a window-compatible app")
                    : Lang.t("จอนี้เปิดได้เต็มจอในขณะนี้", "Full screen only at present"),
                segments("paneChoice", "phone", false,
                    "phone", "CarPlay", "map", Lang.t("แผนที่", "Map")), -2, 60);
        c.addView(appGrid(5, apps, null, id -> {
            prefs.edit().putString("receiver", id).apply();
            selectPane(true);
        }, app == null ? "" : app.component.flattenToString()), size(-1, 0, 1));
    }

    private String panePackage() {
        return phonePane() ? receiver().component.getPackageName() : mapPackage();
    }

    private Intent paneIntent() {
        if (phonePane()) return Intent.makeMainActivity(receiver().component);
        return getPackageManager().getLaunchIntentForPackage(mapPackage());
    }

    private void expandReceiver() {
        if (!phonePane()) return;
        Intent i = paneIntent();
        mapDockedAt = 0;
        mapShown = false;
        handler.removeCallbacks(dockMap);
        if (canDock()) {
            // API 30 retains the previous task size on a normal relaunch.
            Rect full = onScreen(root);
            if (OLD_WINDOWS && mapTask() > 0) {
                try {
                    Bundle resize = ActivityOptions.makeBasic().setLaunchBounds(full).toBundle();
                    resize.putInt("android.activity.windowingMode", FREEFORM);
                    getSystemService(ActivityManager.class).moveTaskToFront(mapTask(), 0, resize);
                    return;
                } catch (RuntimeException ignored) { /* Try a fresh launch below. */ }
            }
        }
        Bundle b = ActivityOptions.makeBasic().setLaunchBounds(onScreen(root)).toBundle();
        b.putInt("android.activity.windowingMode", 1);
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), b); }
        catch (RuntimeException unavailable) { open(i); }
    }

    private String mapPackage() { return prefs.getString("nav", "google").equals("waze") ? "com.waze" : "com.google.android.apps.maps"; }

    private void openMaps() {
        if (phonePane()) { selectPane(false); return; }
        Intent i = getPackageManager().getLaunchIntentForPackage(mapPackage());
        if (i == null) { say(mapPackage().equals("com.waze") ? Lang.t("ยังไม่ได้ติดตั้ง Waze", "Waze is not installed") : Lang.t("ไม่เจอ Google Maps ในเครื่อง", "Google Maps was not found")); return; }
        mapFails = false; // Try again: maps may have been closed since.
        if (!canDock()) { open(i); return; }
        go(HOME);
        mapShown = false;
        dockMapSoon();
    }

    /** 3-install.cmd turns on Android's window support; some units have it built in. */
    private boolean windowsAllowed() {
        return Settings.Global.getInt(getContentResolver(), "enable_freeform_support", 0) == 1
                || getPackageManager().hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT);
    }

    private boolean canDock() { return windowsAllowed() && !mapFails && prefs.getBoolean("embed", true); }

    private void stopDocking() {
        mapFails = true;
        handler.post(this::build); // Brings back the button that opens maps in full.
    }

    private boolean startMap(Intent i, Rect at) {
        Bundle b = ActivityOptions.makeCustomAnimation(this, 0, 0).setLaunchBounds(at).toBundle();
        b.putInt("android.activity.windowingMode", FREEFORM);
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), b);
            return true;
        } catch (RuntimeException e) {
            Log.e("CarOps", "map window", e);
            stopDocking();
            return false;
        }
    }

    private static Rect onScreen(View v) {
        int[] p = new int[2];
        v.getLocationOnScreen(p);
        return new Rect(p[0], p[1], p[0] + v.getWidth(), p[1] + v.getHeight());
    }

    private void dockMapSoon() {
        handler.removeCallbacks(dockMap);
        // Once for several causes at the same time. The window keeps its first size, so wait until the unit's own bars
        // have settled; right after start-up they come late.
        long settle = SystemClock.elapsedRealtime() < 90000 ? 6000 : 600;
        handler.postDelayed(dockMap, Math.max(120, resizedAt + settle - SystemClock.uptimeMillis()));
    }

    private void dockMapNow() {
        if (!started || asking || quick || updateShown || page != HOME || mapWell == null || mapWell.getWidth() == 0 || !canDock()) return;
        Rect at = onScreen(mapWell);
        if (mapShown && at.equals(mapAt)) return;
        Intent i = paneIntent();
        if (i == null) return;
        String target = panePackage();
        if (OLD_WINDOWS) {
            // One step at a time: Android does not run a probe that already has another app above it.
            probe(before -> {
                if (!started || page != HOME || !target.equals(panePackage()) || !canDock()) return;
                if (startMap(i, at)) probe(after -> {
                    if (target.equals(panePackage())) foundTask(before, after, at);
                });
            });
        } else if (!startMap(i, at)) return;
        mapAt.set(at);
        mapShown = true;
        mapDockedAt = SystemClock.uptimeMillis();
    }

    private void probe(IntConsumer found) {
        TaskProbe.found = found;
        startActivity(new Intent(this, TaskProbe.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    /** A gap of two means that maps got a new task between the probes. */
    private void foundTask(int before, int after, Rect at) {
        if (after - before == 2) prefs.edit().putInt("task:" + panePackage(), before + 1).apply();
        else if (after - before == 1 && mapTask() > 0) {
            // It was open already, perhaps in full. The first call makes it a window, the second sets its size.
            shrinkMap(at);
            String target = panePackage();
            handler.postDelayed(() -> { if (target.equals(panePackage()) && mapDockedAt != 0) shrinkMap(at); }, 250);
        }
    }

    private int mapTask() { return prefs.getInt("task:" + panePackage(), 0); }

    private void shrinkMap(Rect at) {
        if (page != HOME) return;
        Bundle b = ActivityOptions.makeBasic().setLaunchBounds(at).toBundle();
        b.putInt("android.activity.windowingMode", FREEFORM);
        try { getSystemService(ActivityManager.class).moveTaskToFront(mapTask(), 0, b); } catch (RuntimeException e) { Log.e("CarOps", "map size", e); }
    }

    /** Other pages use the whole screen, so bring our own window above the map. */
    private void coverMap() {
        if (!mapShown) return;
        mapShown = false;
        mapDockedAt = 0;
        startActivity(new Intent(this, MainActivity.class).putExtra("stay", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** Prefers the unit maker's settings app, which has the car options, over plain Android settings. */
    private void openCarSettings() {
        Intent unit = new Intent("com.spd.action.settingui"); // The Q11's own settings app.
        if (getPackageManager().resolveActivity(unit, 0) != null) { open(unit); return; }
        for (App a : apps) {
            String s = a.label.toLowerCase(Locale.ROOT);
            if ((s.contains("setting") || s.contains("ตั้งค่า")) && !a.component.getPackageName().equals("com.android.settings")) { launch(a.component); return; }
        }
        open(new Intent(Settings.ACTION_SETTINGS));
    }

    private Intent appDetails() { return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)); }

    private void askLocation() {
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, ASK_LOCATION);
    }

    private void say(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    // ---- Wallpaper photo ----

    private File photoFile() { return new File(getFilesDir(), "wallpaper.jpg"); }

    private void pickPhoto() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK_PHOTO);
        } catch (RuntimeException e) { say(Lang.t("เครื่องนี้ไม่มีแอปเลือกรูป", "This unit has no app for choosing photos")); }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (code != PICK_PHOTO || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        worker.execute(() -> {
            try {
                Bitmap b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri), (d, info, s) -> {
                    d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    float k = Math.max(2000f / info.getSize().getWidth(), 1200f / info.getSize().getHeight());
                    if (k < 1) d.setTargetSize(Math.max(1, Math.round(info.getSize().getWidth() * k)), Math.max(1, Math.round(info.getSize().getHeight() * k)));
                });
                try (FileOutputStream out = new FileOutputStream(photoFile())) { b.compress(Bitmap.CompressFormat.JPEG, 92, out); }
                runOnUiThread(() -> { photo = b; set("bg", "photo"); });
            } catch (Exception e) { runOnUiThread(() -> say(Lang.t("เปิดรูปนี้ไม่ได้", "Can't open this photo"))); }
        });
    }

    // ---- Live values ----

    private void showTime() {
        if (clock == null) return;
        Date now = new Date();
        clock.setText(new SimpleDateFormat("HH:mm", Locale.US).format(now));
        date.setText(new SimpleDateFormat("EEEE", Lang.locale()).format(now) + "\n" + new SimpleDateFormat("d MMMM", Lang.locale()).format(now));
    }

    private void showCar() {
        odoMoved();
        if (gauge == null) return;
        int meter = prefs.getInt("meter", 0);
        String km = Lang.t(" กม.", " km");
        if (car.trip < 0) gauge.setCar(car.average, null, null);
        else if (meter == 1) gauge.setCar(car.average, distance(prefs.getFloat("tripB", 0) / 1000), Lang.t("ทริป B", "Trip B") + km);
        else if (meter == 2) gauge.setCar(car.average, odo() == 0 ? "--" : String.valueOf(odo()), "ODO" + km);
        else gauge.setCar(car.average, distance(car.trip), Lang.t("ทริป A", "Trip A") + km);
    }

    private static String distance(float km) { return String.format(Locale.US, km < 1000 ? "%.1f" : "%.0f", km); }

    /** The car does not send trip B or the odometer, so CarOps keeps both and the driver can correct them. */
    private boolean editMeter() {
        int meter = prefs.getInt("meter", 0);
        if (meter == 1) askNumber(Lang.t("ทริป B (กม.) ใส่ 0 เพื่อเริ่มใหม่", "Trip B (km), 0 to start again"), Math.round(prefs.getFloat("tripB", 0) / 1000),
                n -> { prefs.edit().putFloat("tripB", n * 1000f).apply(); showCar(); });
        else if (meter == 2) askNumber(Lang.t("เลขไมล์ตอนนี้ (กม.)", "Current odometer (km)"), odo(), this::setOdo);
        else say(Lang.t("ทริป A มาจากรถ รีเซ็ตได้ที่หน้าปัดรถ", "Trip A comes from the car. Reset it on the dashboard."));
        return true;
    }

    private void showSpeed() {
        odoMoved();
        if (gauge == null) return;
        int v = drive.speed;
        gauge.setSpeed(v, prefs.getBoolean("alert", true) && v > prefs.getInt("limit", 90));
        backdrop.setSpeed(prefs.getBoolean("glow", true) ? Math.min(1, Math.max(0, v) / (float) GaugeView.MAX) : 0);
        String[] names = {Lang.t("เหนือ", "north"), Lang.t("ตะวันออกเฉียงเหนือ", "north-east"), Lang.t("ตะวันออก", "east"), Lang.t("ตะวันออกเฉียงใต้", "south-east"), Lang.t("ใต้", "south"), Lang.t("ตะวันตกเฉียงใต้", "south-west"), Lang.t("ตะวันตก", "west"), Lang.t("ตะวันตกเฉียงเหนือ", "north-west")};
        boolean moving = !Float.isNaN(drive.bearing);
        arrow.setRotation(moving ? drive.bearing : 0);
        heading.setText(moving ? Lang.t("มุ่งหน้าทิศ", "Heading ") + names[Math.round(drive.bearing / 45) % 8] : Lang.t("แตะเพื่อเปิด", "Tap to open"));
        if (phonePane()) heading.setText(canDock() ? Lang.t("แตะเพื่อลองแบ่งจอ", "Tap to retry split view")
                : Lang.t("ใช้ปุ่มเต็มจอด้านล่าง", "Use full screen below"));
        if (drive.where() != null && !Weather.fresh(prefs, drive.where())) refreshWeather();
    }

    private void showWeather() {
        if (wxTemp == null) return;
        boolean ok = System.currentTimeMillis() - prefs.getLong("wxTime", 0) < Weather.KEEP_MS;
        int code = prefs.getInt("wxCode", 3);
        wxIcon.setImageDrawable(tinted(ok ? Weather.icon(code) : R.drawable.ic_cloud, look.ink));
        wxTemp.setText(ok ? prefs.getInt("wxTemp", 0) + "°" : "--");
        wxText.setText(ok ? Weather.text(code) : drive.allowed() ? Lang.t("รอข้อมูลอากาศ", "Waiting for weather") : Lang.t("ยังไม่ได้เปิดตำแหน่ง", "Location is off"));
        wxRange.setText(ok ? prefs.getInt("wxMin", 0) + Lang.t("° ถึง ", "° to ") + prefs.getInt("wxMax", 0) + "°" : Lang.t("ต้องมีเน็ตและ GPS", "Needs internet and GPS"));
    }

    private long lastTry = -60_000;

    private void refreshWeather() {
        if (fetching || !prefs.getBoolean("wx", true) || drive.where() == null
                || Weather.fresh(prefs, drive.where())
                || SystemClock.elapsedRealtime() - lastTry < 60_000) { showWeather(); return; }
        fetching = true;
        lastTry = SystemClock.elapsedRealtime();
        android.location.Location at = drive.where();
        worker.execute(() -> {
            try { Weather.fetch(prefs, at); } catch (Exception e) { android.util.Log.w("CarOps", "weather", e); }
            runOnUiThread(() -> { fetching = false; showWeather(); });
        });
    }

    private void changeVolume(int how) {
        if (how != AudioManager.ADJUST_TOGGLE_MUTE && audio.isStreamMute(AudioManager.STREAM_MUSIC)) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
        }
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, how, 0);
        showVolume();
    }

    private void showVolume() {
        if (volume == null) return;
        boolean off = audio.isStreamMute(AudioManager.STREAM_MUSIC);
        int v = audio.getStreamVolume(AudioManager.STREAM_MUSIC), max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        volume.setText(off ? Lang.t("ปิด", "Off") : String.valueOf(v));
        volume.setContentDescription(off ? Lang.t("ปิดเสียงอยู่", "Muted") : Lang.t("ระดับเสียง ", "Volume ") + v + Lang.t(" จาก ", " of ") + max);
        volumeBar.set(off ? 0 : v / (float) max);
        mute.setImageDrawable(tinted(off ? R.drawable.ic_mute : R.drawable.ic_vol, off ? 0xFF07243C : 0xFFFFFFFF));
        mute.setBackground(ripple(off ? 0xFFFFFFFF : 0x29FFFFFF, 32));
        mute.setContentDescription(off ? Lang.t("เปิดเสียง", "Unmute") : Lang.t("ปิดเสียง", "Mute"));
    }

    // ---- Music ----

    private void connectMedia() {
        ComponentName me = new ComponentName(this, MediaAccessService.class);
        try {
            if (!listening) {
                sessions.addOnActiveSessionsChangedListener(sessionListener, me);
                listening = true;
            }
            useSession(sessions.getActiveSessions(me));
        } catch (SecurityException e) { listening = false; setController(null); }
    }

    private void useSession(List<MediaController> list) {
        MediaController best = null;
        if (list != null) for (MediaController c : list) if (fromPlayer(c) && (best == null || playing(c) && !playing(best))) best = c;
        setController(best);
    }

    /** On the Q11 the music, Bluetooth and radio screens play through a separate package. */
    private boolean fromPlayer(MediaController c) {
        String id = musicId(), from = c.getPackageName();
        if (id.equals(AUTO)) return true;
        String app = id.substring(0, id.indexOf('/'));
        return from.equals(app) || app.equals("com.spd.spdmedia") && from.equals("com.spd.media")
                || app.equals("com.spd.bt") && from.equals("com.android.bluetooth")
                || app.equals("com.spd.spdradio") && from.equals("com.spd.radio");
    }

    private void setController(MediaController c) {
        if (media != null) media.unregisterCallback(mediaCallback);
        media = c;
        if (media != null) media.registerCallback(mediaCallback);
        showMedia();
    }

    private static boolean playing(MediaController c) {
        PlaybackState s = c == null ? null : c.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    private void control(int what) {
        if (media == null) { openPlayer(); return; }
        MediaController.TransportControls t = media.getTransportControls();
        if (what < 0) t.skipToPrevious();
        else if (what > 0) t.skipToNext();
        else if (playing(media)) t.pause();
        else t.play();
    }

    private void openPlayer() {
        if (!listening) { open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); return; }
        App chosen = find(musicId());
        if (chosen != null) { launch(chosen.component); return; }
        Intent i = media == null ? null : getPackageManager().getLaunchIntentForPackage(media.getPackageName());
        if (i != null) { open(i); return; }
        for (App a : apps) if (a.line == R.drawable.ic_music) { launch(a.component); return; }
        go(APPS);
    }

    private void showMedia() {
        if (song == null) return;
        MediaMetadata m = media == null ? null : media.getMetadata();
        String name = m == null ? null : m.getString(MediaMetadata.METADATA_KEY_TITLE);
        String by = m == null ? null : m.getString(MediaMetadata.METADATA_KEY_ARTIST);
        App chosen = find(musicId());
        song.setText(!listening ? Lang.t("เปิดปุ่มควบคุมเพลง", "Turn on music control") : !TextUtils.isEmpty(name) ? name : chosen != null ? chosen.label : Lang.t("ยังไม่ได้เล่นเพลง", "Nothing playing"));
        artist.setText(!listening ? Lang.t("แตะเพื่อให้สิทธิ์", "Tap to allow") : TextUtils.isEmpty(by) ? Lang.t("แตะเพื่อเปิดแอปเพลง", "Tap to open music") : by);
        Bitmap b = m == null ? null : m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null && m != null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (b != null) art.setImageBitmap(b); else art.setImageResource(R.drawable.scene_wave_dark);
        play.setImageDrawable(tinted(playing(media) ? R.drawable.ic_pause : R.drawable.ic_play, 0xFF07243C));
        showProgress();
    }

    private void showProgress() {
        if (songBar == null) return;
        MediaMetadata m = media == null ? null : media.getMetadata();
        PlaybackState s = media == null ? null : media.getPlaybackState();
        long total = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (s == null || total <= 0) { songBar.set(0); return; }
        float at = s.getPosition();
        if (playing(media)) at += (SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed();
        songBar.set(at / total);
    }

    // ---- Building blocks ----

    private int px(float v) { return look.px(v); }

    private LinearLayout box(boolean vertical) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        l.setBaselineAligned(false);
        return l;
    }

    /** Sizes in design units; -1 fills, -2 wraps, 0 with a weight shares what is left. */
    private LinearLayout.LayoutParams size(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w > 0 ? px(w) : w, h > 0 ? px(h) : h, weight);
    }

    private void gap(LinearLayout l, int units) { l.addView(new Space(this), new LinearLayout.LayoutParams(px(units), px(units))); }

    private TextView text(String s, float size, int color, boolean strong) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(0, look.u * size);
        t.setTextColor(color);
        t.setTypeface(Look.face(this, strong));
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        return t;
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(radius));
        return g;
    }

    private Drawable ripple(int color, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(look.dark ? 0x40FFFFFF : 0x30000000), color == 0 ? null : round(color, radius), round(0xFFFFFFFF, radius));
    }

    private void press(View v, int color, float radius, View.OnClickListener l) {
        v.setBackground(ripple(color, radius));
        v.setOnClickListener(l);
    }

    private Drawable tinted(int res, int color) {
        Drawable d = getDrawable(res).mutate();
        d.setTint(color);
        return d;
    }

    private ImageView icon(int res, int color) {
        ImageView v = new ImageView(this);
        v.setImageDrawable(tinted(res, color));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return v;
    }

    private ImageView round(int res, String label, int size, int iconSize, int bg, int color, View.OnClickListener l) {
        ImageView v = icon(res, color);
        int pad = px((size - iconSize) / 2f);
        v.setPadding(pad, pad, pad, pad);
        v.setContentDescription(label);
        press(v, bg, size / 2f, l);
        return v;
    }

    private TextView pill(String s, int bg, int color, View.OnClickListener l) {
        TextView t = text(s, 21, color, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(28), 0, px(28), 0);
        press(t, bg, bg == look.accent || bg == 0 ? 24 : 34, l);
        return t;
    }

    private View cell(Drawable d, boolean tint, String name, int iconSize, int textSize, int color) {
        LinearLayout l = box(true);
        l.setGravity(Gravity.CENTER);
        l.setPadding(px(4), 0, px(4), 0);
        ImageView v = new ImageView(this);
        if (tint) { d = d.mutate(); d.setTint(color); }
        v.setImageDrawable(d);
        l.addView(v, size(iconSize, iconSize, 0));
        TextView t = text(name, textSize, color, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, px(iconSize > 50 ? 10 : 5), 0, 0);
        l.addView(t, size(-1, -2, 0));
        l.setContentDescription(name);
        return l;
    }

    private LinearLayout header(LinearLayout sheet, String title) {
        LinearLayout h = box(false);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.addView(text(title, 34, look.ink, true), size(0, -2, 1));
        TextView close = text(Lang.t("ปิด", "Close"), 22, look.ink, false);
        close.setGravity(Gravity.CENTER);
        backdrop.applyGlass(close, 34, 0);
        close.setOnClickListener(v -> go(HOME));
        h.addView(close, size(120, 68, 0));
        sheet.addView(h, size(-1, 68, 0));
        gap(sheet, 20);
        return h;
    }

    private View scroll(View v) {
        ScrollView s = new ScrollView(this);
        s.setVerticalFadingEdgeEnabled(true);
        s.addView(v, new FrameLayout.LayoutParams(-1, -2));
        scroller = s;
        return s;
    }

    private LinearLayout segmentBox() {
        LinearLayout l = box(false);
        l.setPadding(px(5), px(5), px(5), px(5));
        l.setBackground(round(look.soft, 33));
        return l;
    }

    private void segment(LinearLayout l, String name, boolean on, boolean stretch, View.OnClickListener act) {
        TextView t = text(name, 20, on ? look.onAccent : look.ink, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(stretch ? 4 : 26), 0, px(stretch ? 4 : 26), 0);
        t.setSelected(on);
        press(t, on ? look.accent : 0, 28, act);
        l.addView(t, stretch ? size(0, -1, 1) : size(-2, -1, 0));
    }

    /** options: value, label, value, label... saved under key. */
    private LinearLayout segments(String key, String fallback, boolean stretch, String... options) {
        LinearLayout l = segmentBox();
        String now = prefs.getString(key, fallback);
        for (int i = 0; i < options.length; i += 2) {
            String value = options[i];
            segment(l, options[i + 1], value.equals(now), stretch, v -> set(key, value));
        }
        return l;
    }

    private View toggle(String key) {
        boolean on = prefs.getBoolean(key, true);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(px(6), px(6), px(6), px(6));
        press(f, on ? look.accent : look.soft, 30, v -> set(key, !on));
        View knob = new View(this);
        knob.setBackground(round(0xFFFFFFFF, 24));
        f.addView(knob, new FrameLayout.LayoutParams(px(48), px(48), (on ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL));
        f.setStateDescription(on ? Lang.t("เปิด", "On") : Lang.t("ปิด", "Off"));
        return f;
    }

    private View stepper(String value, int width, View.OnClickListener type, IntConsumer by) {
        LinearLayout l = box(false);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.addView(round(R.drawable.ic_minus, Lang.t("ลด", "Decrease"), 58, 28, look.soft, look.ink, v -> by.accept(-1)), size(58, 58, 0));
        gap(l, 8);
        TextView t = text(value, 22, look.ink, true);
        t.setGravity(Gravity.CENTER);
        if (type != null) press(t, 0, 20, type);
        l.addView(t, size(width, 58, 0));
        gap(l, 8);
        l.addView(round(R.drawable.ic_plus, Lang.t("เพิ่ม", "Increase"), 58, 28, look.soft, look.ink, v -> by.accept(1)), size(58, 58, 0));
        return l;
    }

    private View sliderRow(String name, View slider) {
        LinearLayout r = box(false);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(text(name, 20, look.ink, false), size(150, -2, 0));
        slider.setContentDescription(name);
        r.addView(slider, size(0, -1, 1));
        return r;
    }

    private SeekBar slider(int max, int value, IntConsumer moved) {
        SeekBar s = new SeekBar(this);
        GradientDrawable track = round(look.soft, 4), done = round(look.accent, 4);
        LayerDrawable bar = new LayerDrawable(new Drawable[]{track, new ClipDrawable(done, Gravity.START, ClipDrawable.HORIZONTAL)});
        bar.setId(0, android.R.id.background);
        bar.setId(1, android.R.id.progress);
        for (int i = 0; i < 2; i++) { bar.setLayerHeight(i, px(8)); bar.setLayerGravity(i, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL); }
        s.setProgressDrawable(bar);
        GradientDrawable thumb = round(look.accent, 22);
        thumb.setStroke(px(4), 0xFFFFFFFF);
        thumb.setSize(px(44), px(44));
        s.setThumb(thumb);
        s.setThumbOffset(0);
        s.setSplitTrack(false);
        s.setPadding(0, 0, 0, 0);
        s.setBackground(null);
        s.setMax(max);
        s.setProgress(value);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int v, boolean user) { if (user) moved.accept(v); }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        return s;
    }

    private View glassSlider() {
        return slider(10, look.glassLevel, v -> {
            look.glassLevel = v;
            prefs.edit().putInt("glass", v).apply();
            backdrop.refresh();
        });
    }

    private boolean canBright() { return Settings.System.canWrite(this); }

    private View brightness() {
        int now = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 200);
        SeekBar s = slider(245, Math.max(0, Math.min(245, now - 10)), v -> { // Never below 10, so the screen cannot go black.
            if (!canBright()) return;
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, v + 10);
        });
        if (!canBright()) s.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_UP) open(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
            return true;
        });
        return s;
    }

    /** A thin rounded progress line. */
    private final class Bar extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int track, color;
        private float share;

        Bar(int track, int color) { super(MainActivity.this); this.track = track; this.color = color; }

        void set(float v) {
            v = Math.max(0, Math.min(1, v));
            if (v != share) { share = v; invalidate(); }
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float h = getHeight(), r = h / 2;
            p.setColor(track);
            c.drawRoundRect(0, 0, getWidth(), h, r, r, p);
            if (share <= 0) return;
            p.setColor(color);
            c.drawRoundRect(0, 0, Math.max(h, getWidth() * share), h, r, r, p);
        }
    }
}
