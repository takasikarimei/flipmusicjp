package jp.flipmusicjp.app;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Display;

import java.util.List;

/**
 * 「自動表示」用フォアグラウンドサービス。
 * 画面点灯を検知し、閉じた状態（カバー画面）と推定できたら
 * MainActivityを前面に出す。Samsung側にブロックされる可能性があり
 * あくまでベストエフォート。
 */
public class AutoShowService extends Service implements SensorEventListener {
    static final String ACTION_STOP = "jp.flipmusicjp.app.AUTO_SHOW_STOP";
    private static final String CHANNEL_ID = "auto_show";
    private static final int NOTIF_ID = 1001;
    private static final long COOLDOWN_MS = 30_000L;
    private static final long LAUNCH_DEBOUNCE_MS = 2_500L;
    // 折りたたみ判定の角度しきい値は実験的機能の手動調整
    // （Prefs.autoShowFoldDeg、既定45度＝従来値）

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SensorManager sensorManager;
    private Sensor hingeSensor;
    /** ヒンジ角度。未取得ならNaN。 */
    private volatile float hingeAngle = Float.NaN;
    private float prevHingeAngle = Float.NaN;
    private DisplayManager displayManager;
    private final DisplayManager.DisplayListener displayListener =
            new DisplayManager.DisplayListener() {
                @Override public void onDisplayAdded(int displayId) {}
                @Override public void onDisplayRemoved(int displayId) {}
                @Override public void onDisplayChanged(int displayId) {
                    // カバー画面が点灯した瞬間に即判定（点灯イベント待ちを短縮）
                    if (displayId != Display.DEFAULT_DISPLAY) {
                        scheduleAutoShowChecks();
                    }
                }
            };
    private long lastLaunchAt = 0L;
    private boolean receiverRegistered = false;
    private boolean foregroundFailed = false;
    private MediaController watchedController;

    private final MediaController.Callback mediaCb = new MediaController.Callback() {
        @Override public void onMetadataChanged(android.media.MediaMetadata m) {
            MusicWidgetProvider.updateAll(AutoShowService.this);
        }
        @Override public void onPlaybackStateChanged(
                android.media.session.PlaybackState s) {
            MusicWidgetProvider.updateAll(AutoShowService.this);
        }
        @Override public void onSessionDestroyed() { watchController(); }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override public void onActiveSessionsChanged(List<MediaController> list) {
                    watchController();
                    MusicWidgetProvider.updateAll(AutoShowService.this);
                }
            };

    private final Runnable autoShowCheck = new Runnable() {
        @Override public void run() { maybeAutoShow(); }
    };

    /** 即時＋250/600/1200ms後の再判定（起動できたらデバウンスで止まる）。 */
    private void scheduleAutoShowChecks() {
        handler.removeCallbacks(autoShowCheck);
        handler.post(autoShowCheck);
        handler.postDelayed(autoShowCheck, 250L);
        handler.postDelayed(autoShowCheck, 600L);
        handler.postDelayed(autoShowCheck, 1200L);
    }

    /** 常時オン補助で復帰させた時刻と、明示的に消された場合の抑制期限。 */
    private long lastAodWakeAt = 0L;
    private long aodWakeSuppressUntil = 0L;

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                maybeAodWake();
            } else if (Intent.ACTION_SCREEN_ON.equals(action)
                    || Intent.ACTION_USER_PRESENT.equals(action)) {
                // 点灯したら即判定し、角度・表示状態が安定するまで
                // 短い間隔で数回だけ再判定する（従来は600ms待っていた）
                scheduleAutoShowChecks();
            }
        }
    };

    static void start(Context c) {
        Intent i = new Intent(c, AutoShowService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) {}
    }

    static void stop(Context c) {
        try { c.stopService(new Intent(c, AutoShowService.class)); }
        catch (Exception ignored) {}
    }

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        Notification notif = buildNotification();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, notif,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, notif);
            }
        } catch (Exception e) {
            foregroundFailed = true;
            stopSelf();
            return;
        }

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        try {
            registerReceiver(screenReceiver, filter);
            receiverRegistered = true;
        } catch (Exception ignored) {}

        // ヒンジ角度センサー（API 30+、折りたたみ機のみ）
        try {
            sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
            if (sensorManager != null && Build.VERSION.SDK_INT >= 30) {
                hingeSensor = sensorManager.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE);
                if (hingeSensor != null) {
                    // 閉じ始めを早く掴むためUIより速い間隔で購読する
                    sensorManager.registerListener(this, hingeSensor,
                            SensorManager.SENSOR_DELAY_GAME);
                }
            }
        } catch (Exception ignored) {}

        try {
            displayManager = (DisplayManager)
                    getSystemService(Context.DISPLAY_SERVICE);
            if (displayManager != null) {
                displayManager.registerDisplayListener(displayListener, handler);
            }
        } catch (Exception ignored) {}

        // ウィジェット更新のためセッション変化を監視
        try {
            MediaSessionManager msm = (MediaSessionManager)
                    getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm != null) {
                msm.addOnActiveSessionsChangedListener(sessionsListener,
                        MediaSessions.listenerComponent(this), handler);
            }
        } catch (Exception ignored) {}
        watchController();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (foregroundFailed) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            Prefs.setAutoShow(this, false);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!Prefs.autoShow(this) && !Prefs.aodShizuku(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (receiverRegistered) {
            try { unregisterReceiver(screenReceiver); } catch (Exception ignored) {}
            receiverRegistered = false;
        }
        if (sensorManager != null) {
            try { sensorManager.unregisterListener(this); } catch (Exception ignored) {}
        }
        if (displayManager != null) {
            try { displayManager.unregisterDisplayListener(displayListener); }
            catch (Exception ignored) {}
            displayManager = null;
        }
        try {
            MediaSessionManager msm = (MediaSessionManager)
                    getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm != null) msm.removeOnActiveSessionsChangedListener(sessionsListener);
        } catch (Exception ignored) {}
        if (watchedController != null) {
            try { watchedController.unregisterCallback(mediaCb); }
            catch (Exception ignored) {}
            watchedController = null;
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    // ---------- ヒンジ角度 ----------
    @Override public void onSensorChanged(SensorEvent event) {
        if (event.values != null && event.values.length > 0) {
            float angle = event.values[0];
            hingeAngle = angle;
            Displays.noteHingeAngle(angle);
            // 閉じる動きで折りたたみ域（50度以下）へ入った瞬間に先回り判定。
            // カバー画面の点灯を待たずに判定を始め、点灯次第すぐ起動できる。
            // 開いている状態への誤発動は角度条件で防ぐ。
            float closedDeg = Prefs.hingeClosedDeg(this);
            if (!Float.isNaN(prevHingeAngle)
                    && prevHingeAngle > closedDeg && angle <= closedDeg) {
                scheduleAutoShowChecks();
            }
            prevHingeAngle = angle;
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    // ---------- 自動表示判定 ----------
    private void maybeAutoShow() {
        if (!Prefs.autoShow(this)) return;
        try {
            android.os.PowerManager pm = (android.os.PowerManager)
                    getSystemService(Context.POWER_SERVICE);
            // 画面が完全に消えているときは起こさない（ポケット内での暴発防止）。
            // ただしカバー画面が点灯していれば即起動する
            if (pm != null && !pm.isInteractive()
                    && findCoverDisplayId() == null) return;
        } catch (Exception ignored) {}
        if (MainActivity.isForeground()) return;
        long now = System.currentTimeMillis();
        if (now - lastLaunchAt < LAUNCH_DEBOUNCE_MS) return;
        // ユーザーが自分で離れた直後は邪魔しない
        if (now - Prefs.lastManualExit(this) < COOLDOWN_MS) return;

        boolean playing = MediaSessions.isAnythingPlaying(this);
        float angle = hingeAngle;
        float foldDeg = Prefs.autoShowFoldDeg(this);
        // 実験的機能: 自動表示の判定方法（既定0=標準で従来挙動）
        switch (Prefs.autoShowMode(this)) {
            case 1: // ヒンジ角度のみ（センサー無し機種では出さない）
                if (Float.isNaN(angle) || angle > foldDeg) return;
                if (Prefs.onlyPlaying(this) && !playing) return;
                break;
            case 2: // カバー画面の点灯のみ（ヒンジを見ない）
                if (findCoverDisplayIdAnyAngle() == null) return;
                if (Prefs.onlyPlaying(this) && !playing) return;
                break;
            case 3: // 画面点灯のみ（開閉を見ない。誤爆注意）
                if (Prefs.onlyPlaying(this) && !playing) return;
                break;
            default: // 標準: ヒンジ＋再生状態
                if (!Float.isNaN(angle)) {
                    // 開いている（メイン画面）なら出さない
                    if (angle > foldDeg) return;
                    // 閉じている＝カバー画面。「再生中のみ」設定を尊重
                    if (Prefs.onlyPlaying(this) && !playing) return;
                } else {
                    // 折りたたみ状態不明: 誤爆を避け、再生中のときだけ出す
                    if (!playing) return;
                }
                break;
        }
        launchMain();
    }

    /**
     * Shizuku常時オン補助: 再生中に画面が消えたら、減光画面
     * （常時オン風）で即時復帰させる。復帰直後にまた消された場合は
     * ユーザーが明示的に消したとみなし、10分間は復帰させない。
     */
    private void maybeAodWake() {
        if (!Prefs.aodShizuku(this) || !Prefs.aodMode(this)) return;
        long now = System.currentTimeMillis();
        if (now - lastAodWakeAt < 15_000L) {
            aodWakeSuppressUntil = now + 10 * 60_000L;
            return;
        }
        if (now < aodWakeSuppressUntil) return;
        if (!MediaSessions.isAnythingPlaying(this)) return;
        handler.postDelayed(() -> {
            if (!Prefs.aodShizuku(this) || !Prefs.aodMode(this)) return;
            try {
                android.os.PowerManager pm = (android.os.PowerManager)
                        getSystemService(Context.POWER_SERVICE);
                if (pm != null && pm.isInteractive()) return; // 既に点灯
            } catch (Exception ignored) {}
            if (!MediaSessions.isAnythingPlaying(this)) return;
            lastAodWakeAt = System.currentTimeMillis();
            launchMain(true);
        }, 900L);
    }

    private void launchMain() { launchMain(false); }

    private void launchMain(boolean aodWake) {
        lastLaunchAt = System.currentTimeMillis();
        // 閉じているときはカバー側ディスプレイへの起動を試みる。
        // Shizuku許可済みならシェル権限の am start --display を優先する
        // （Good Lockのカバーランチャー登録なしでも出せる場合がある。
        //  One UIの制限で効かない場合は通常起動へフォールバック）
        Integer coverDisplayId = findCoverDisplayId();
        int targetId = coverDisplayId != null ? coverDisplayId
                : Prefs.coverDisplayId(this);
        if (coverDisplayId != null) {
            Prefs.setCoverDisplayId(this, coverDisplayId);
        }
        float angle = hingeAngle;
        boolean folded = Float.isNaN(angle)
                || angle <= Prefs.autoShowFoldDeg(this);
        if (folded && targetId > 0 && ShizukuHelper.isGranted(this)) {
            ShizukuHelper.launchOnCoverDisplayFast(this, targetId, aodWake,
                    result -> {
                        if (!"ok".equals(result)) {
                            handler.post(() -> launchMainDirect(aodWake));
                        }
                    });
            return;
        }
        launchMainDirect(aodWake);
    }

    private void launchMainDirect(boolean aodWake) {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra(MainActivity.EXTRA_AUTO_SHOW, true);
        if (aodWake) i.putExtra(MainActivity.EXTRA_AOD_WAKE, true);

        Integer coverDisplayId = findCoverDisplayId();
        if (coverDisplayId != null) {
            try {
                ActivityOptions opts = ActivityOptions.makeBasic();
                opts.setLaunchDisplayId(coverDisplayId);
                startActivity(i, opts.toBundle());
                return;
            } catch (Exception ignored) {
                // フォールバックして通常起動
            }
        }
        try { startActivity(i); } catch (Exception ignored) {}
    }

    private Integer findCoverDisplayId() {
        float angle = hingeAngle;
        if (Float.isNaN(angle)
                || angle > Prefs.autoShowFoldDeg(this)) return null;
        return findCoverDisplayIdAnyAngle();
    }

    /** ヒンジ角度を見ずに、点灯中の小さい画面を探す（実験的判定用）。 */
    private Integer findCoverDisplayIdAnyAngle() {
        try {
            DisplayManager dm = (DisplayManager)
                    getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) return null;
            Display[] displays = dm.getDisplays();
            if (displays == null || displays.length < 2) return null;
            // 点灯中かつデフォルト以外で最も小さい画面＝カバー画面と推定
            Integer best = null;
            long bestArea = Long.MAX_VALUE;
            android.graphics.Point size = new android.graphics.Point();
            for (Display d : displays) {
                if (d.getDisplayId() == Display.DEFAULT_DISPLAY) continue;
                if (d.getState() != Display.STATE_ON) continue;
                d.getRealSize(size);
                long area = (long) size.x * size.y;
                if (area > 0 && area < bestArea) {
                    bestArea = area;
                    best = d.getDisplayId();
                }
            }
            return best;
        } catch (Exception ignored) {}
        return null;
    }

    // ---------- ウィジェット用セッション監視 ----------
    private void watchController() {
        MediaController pick = MediaSessions.pick(this);
        if (pick != null && watchedController != null) {
            try {
                if (pick.getSessionToken().equals(watchedController.getSessionToken())) {
                    return;
                }
            } catch (Exception ignored) {}
        } else if (pick == watchedController) {
            return;
        }
        if (watchedController != null) {
            try { watchedController.unregisterCallback(mediaCb); }
            catch (Exception ignored) {}
        }
        watchedController = pick;
        if (watchedController != null) {
            try { watchedController.registerCallback(mediaCb, handler); }
            catch (Exception e) { watchedController = null; }
        }
    }

    // ---------- 通知 ----------
    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    "自動表示", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("カバー画面を点けたときに自動表示するための待機通知");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        } catch (Exception ignored) {}
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stop = new Intent(this, AutoShowService.class);
        stop.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL_ID);
        else b = new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("FlipMusic JP 自動表示")
                .setContentText("カバー画面を点けたら自動で表示します（タップで開く）")
                .setOngoing(true)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel,
                        "自動表示を止める", stopPi).build())
                .build();
    }
}
