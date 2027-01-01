package jp.flipmusicjp.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.WindowManager;

/**
 * ダイナミックアイランド風ピルの常時表示（オーバーレイ）サービス。
 *
 * 「他のアプリの上に表示」許可があるときだけ、画面上部に黒ピルを出す。
 * 表示ロジック本体はIslandController（v5.2.5でユーザー補助版と共通化）。
 * 「ステータスバーより上に表示」がONでユーザー補助が有効なときは、
 * そちらが表示を担当し、このサービス側は隠れる（二重表示防止）。
 * Samsung/One UIのカバー画面ではオーバーレイが制限される場合がある。
 */
public class IslandService extends Service {
    private static final String CHANNEL_ID = "island";
    private static final int NOTIF_ID = 1002;

    private IslandController controller;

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
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        controller = new IslandController(this, type);
        controller.start();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (Prefs.islandMode(this) != 2) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (controller != null) controller.refreshNow();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        if (controller != null) {
            controller.destroy();
            controller = null;
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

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
