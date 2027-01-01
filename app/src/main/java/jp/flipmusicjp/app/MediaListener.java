package jp.flipmusicjp.app;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** メディアセッション取得のための通知アクセス用サービス（通知自体は使わない）。 */
public class MediaListener extends NotificationListenerService {
    @Override public void onListenerConnected() {
        super.onListenerConnected();
        // アイランド常時表示を事前に温めておく（出現を速くする）
        if (Prefs.islandMode(this) == 2) IslandService.start(this);
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {}
    @Override public void onNotificationRemoved(StatusBarNotification sbn) {}
}
