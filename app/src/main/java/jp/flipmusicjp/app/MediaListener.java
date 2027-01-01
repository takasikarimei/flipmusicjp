package jp.flipmusicjp.app;

import android.app.Notification;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** メディアセッション取得のための通知アクセス用サービス。
 *  音楽アプリが閉じられた（メディア通知が消えた）判定にも使う。 */
public class MediaListener extends NotificationListenerService {
    private static volatile MediaListener instance;

    @Override public void onListenerConnected() {
        super.onListenerConnected();
        instance = this;
        // アイランド常時表示を事前に温めておく（出現を速くする）
        if (Prefs.islandMode(this) == 2) IslandService.start(this);
        IslandController.refreshAll();
    }

    @Override public void onListenerDisconnected() {
        if (instance == this) instance = null;
        super.onListenerDisconnected();
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        if (isMediaNotification(sbn)) IslandController.refreshAll();
    }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        // Spotify等を閉じてメディア通知が消えたら島を即座に消す
        if (isMediaNotification(sbn)) IslandController.refreshAll();
    }

    private static boolean isMediaNotification(StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) return false;
        Notification n = sbn.getNotification();
        return Notification.CATEGORY_TRANSPORT.equals(n.category)
                || (n.extras != null
                && n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION));
    }

    /**
     * 指定パッケージのメディア通知が今出ているか。
     * リスナー未接続で確認できない場合はnull（判定材料なし）。
     */
    static Boolean hasMediaNotification(String pkg) {
        MediaListener self = instance;
        if (self == null || pkg == null) return null;
        try {
            StatusBarNotification[] list = self.getActiveNotifications();
            if (list == null) return null;
            for (StatusBarNotification sbn : list) {
                if (pkg.equals(sbn.getPackageName())
                        && isMediaNotification(sbn)) {
                    return Boolean.TRUE;
                }
            }
            return Boolean.FALSE;
        } catch (Exception e) {
            return null;
        }
    }
}
