package jp.flipmusicjp.app;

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
import android.graphics.PixelFormat;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;

import java.util.List;

/**
 * ダイナミックアイランド風ピルの常時表示（オーバーレイ）サービス。
 *
 * 「他のアプリの上に表示」許可があるときだけ、画面上部に黒ピルを出す。
 * FlipMusicが前面のときはアプリ内アイランドと二重表示しないよう隠す。
 * 画面OFF中は隠し、アニメーションはイベント時のみ（電池配慮）。
 * Samsung/One UIのカバー画面ではオーバーレイが制限される場合がある。
 */
public class IslandService extends Service {
    private static final String CHANNEL_ID = "island";
    private static final int NOTIF_ID = 1002;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private IslandView island;
    private WindowManager.LayoutParams islandLp;
    private boolean islandAdded = false;
    private boolean receiverRegistered = false;
    private MediaController watched;
    private String lastTitle = "";
    private boolean lastPlaying = false;
    private final Runnable collapseRunnable = () -> {
        if (island != null) island.collapse();
    };
    private final Runnable visibilityCheck = new Runnable() {
        @Override public void run() {
            applyIslandLayout();
            updateVisibility();
            handler.postDelayed(this, 1500);
        }
    };

    private final MediaController.Callback mediaCb = new MediaController.Callback() {
        @Override public void onMetadataChanged(android.media.MediaMetadata m) {
            refresh(true);
        }

        @Override public void onPlaybackStateChanged(
                android.media.session.PlaybackState s) {
            refresh(false);
        }

        @Override public void onSessionDestroyed() { watch(); }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            list -> watch();

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                setIslandVisible(false);
            } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                updateVisibility();
                refresh(false);
            } else if ("android.media.VOLUME_CHANGED_ACTION".equals(action)) {
                showVolumeEvent();
            } else if (Intent.ACTION_POWER_CONNECTED.equals(action)) {
                showEvent("充電開始", -1f);
            }
        }
    };

    static void start(Context c) {
        if (Prefs.islandMode(c) != 2) return;
        try {
            if (!Settings.canDrawOverlays(c)) return;
        } catch (Exception e) {
            return;
        }
        Intent i = new Intent(c, IslandService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) {}
    }

    static void stop(Context c) {
        try { c.stopService(new Intent(c, IslandService.class)); }
        catch (Exception ignored) {}
    }

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        try {
            Notification notif = buildNotification();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, notif,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, notif);
            }
        } catch (Exception e) {
            stopSelf();
            return;
        }
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        island = new IslandView(this);
        island.setListener(new IslandView.Listener() {
            @Override public void onPlayPause() { MediaSessions.control(
                    IslandService.this, 1); }

            @Override public void onNext() { MediaSessions.control(
                    IslandService.this, 2); }

            @Override public void onOpenApp() {
                Intent i = new Intent(IslandService.this, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                try { startActivity(i); } catch (Exception ignored) {}
            }
        });
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        islandLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        // ステータスバー／インカメ領域まで上げられるように
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 28) {
            islandLp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams
                            .LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        islandLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        applyIslandLayout();

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        filter.addAction("android.media.VOLUME_CHANGED_ACTION");
        try {
            registerReceiver(receiver, filter);
            receiverRegistered = true;
        } catch (Exception ignored) {}

        try {
            MediaSessionManager msm = (MediaSessionManager)
                    getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm != null) {
                msm.addOnActiveSessionsChangedListener(sessionsListener,
                        MediaSessions.listenerComponent(this), handler);
            }
        } catch (Exception ignored) {}
        watch();
        handler.post(visibilityCheck);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (Prefs.islandMode(this) != 2) {
            stopSelf();
            return START_NOT_STICKY;
        }
        applyIslandLayout();
        refresh(false);
        updateVisibility();
        return START_STICKY;
    }

    /**
     * 保存済みの位置・サイズをオーバーレイへ反映する。
     * 画面判定はアプリ内と同じヒューリスティック
     * （ほぼ正方形の小さい画面＝カバー画面）。
     */
    private void applyIslandLayout() {
        if (island == null || islandLp == null) return;
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        boolean cover = dm.widthPixels > 0 && dm.widthPixels <= 900
                && dm.heightPixels <= dm.widthPixels * 1.35f;
        float density = dm.density;
        island.setUiScale(Prefs.islandScalePct(this, cover) / 100f);
        island.setCameraPill(!cover && Prefs.islandCameraPill(this));
        islandLp.x = Math.round(Prefs.islandOffsetX(this, cover) * density);
        islandLp.y = Math.round(
                (8 + Prefs.islandOffsetY(this, cover)) * density);
        if (islandAdded && wm != null) {
            try { wm.updateViewLayout(island, islandLp); }
            catch (Exception ignored) {}
        }
    }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        setIslandVisible(false);
        if (receiverRegistered) {
            try { unregisterReceiver(receiver); } catch (Exception ignored) {}
            receiverRegistered = false;
        }
        try {
            MediaSessionManager msm = (MediaSessionManager)
                    getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm != null) {
                msm.removeOnActiveSessionsChangedListener(sessionsListener);
            }
        } catch (Exception ignored) {}
        if (watched != null) {
            try { watched.unregisterCallback(mediaCb); }
            catch (Exception ignored) {}
            watched = null;
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    private void watch() {
        MediaController mc = MediaSessions.pick(this);
        if (mc == watched) {
            refresh(false);
            return;
        }
        if (watched != null) {
            try { watched.unregisterCallback(mediaCb); }
            catch (Exception ignored) {}
        }
        watched = mc;
        if (watched != null) {
            try { watched.registerCallback(mediaCb, handler); }
            catch (Exception ignored) {}
        }
        refresh(false);
    }

    private void refresh(boolean metadataChanged) {
        MediaController mc = watched != null ? watched : MediaSessions.pick(this);
        String title = MediaSessions.titleOf(mc);
        String artist = MediaSessions.artistOf(mc);
        boolean playing = MediaSessions.isPlaying(mc);
        int accent = Appearance.accent(this);
        if (island != null) {
            island.setTrack(MediaSessions.artOf(mc),
                    title != null ? title : "",
                    artist != null ? artist : "", playing, accent);
        }
        boolean titleChanged = title != null && !title.equals(lastTitle)
                && !lastTitle.isEmpty();
        if (metadataChanged && titleChanged) {
            showEvent("", -1f);
        } else if (playing != lastPlaying && title != null && !title.isEmpty()) {
            showEvent(playing ? "再生中" : "一時停止", -1f);
        }
        if (title != null) lastTitle = title;
        lastPlaying = playing;
        updateVisibility();
    }

    private void showVolumeEvent() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            float f = max <= 0 ? 0f : (float) cur / (float) max;
            showEvent("", f);
        } catch (Exception ignored) {}
    }

    private void showEvent(String text, float volFrac) {
        if (island == null || MainActivity.isForeground()
                || MainActivity.isSettingsOpen()) return;
        updateVisibility();
        island.showEvent(text, volFrac);
        handler.removeCallbacks(collapseRunnable);
        handler.postDelayed(collapseRunnable, 3200);
    }

    /** 前面がFlipMusic／画面OFFのときは隠す（二重表示・電池配慮）。 */
    private void updateVisibility() {
        boolean screenOn = true;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) screenOn = pm.isInteractive();
        } catch (Exception ignored) {}
        setIslandVisible(screenOn && !MainActivity.isForeground()
                && !MainActivity.isSettingsOpen()
                && Prefs.islandMode(this) == 2);
    }

    private void setIslandVisible(boolean visible) {
        if (wm == null || island == null) return;
        try {
            if (visible && !islandAdded) {
                wm.addView(island, islandLp);
                islandAdded = true;
            } else if (!visible && islandAdded) {
                wm.removeView(island);
                islandAdded = false;
            }
        } catch (Exception ignored) {}
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                "アイランド表示", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("ダイナミックアイランド風ピルの常時表示");
        nm.createNotificationChannel(ch);
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return b.setContentTitle("FlipMusic JP アイランド表示中")
                .setContentText("曲情報ピルを常時表示しています")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }
}
