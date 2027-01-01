package jp.flipmusicjp.app;

import android.accessibilityservice.AccessibilityService;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/**
 * アイランドをステータスバーより上に表示するためのユーザー補助サービス
 * （v5.2.5、任意機能）。
 *
 * TYPE_ACCESSIBILITY_OVERLAYはステータスバーより上のウィンドウレイヤーの
 * ため、Samsungのメディアチップ（Now Bar）やステータスアイコンに
 * 隠れずにアイランドを描画できる。タップ操作もこのレイヤーで受けられる。
 *
 * 画面内容の読み取りは一切しない（canRetrieveWindowContent=false、
 * イベントも購読しない）。用途はアイランド描画だけ。
 * 設定で「ステータスバーより上に表示」をONにしたときだけ使う。
 */
public class IslandAccessibilityService extends AccessibilityService {
    private static volatile boolean connected = false;

    private IslandController controller;

    static boolean isConnected() { return connected; }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        connected = true;
        if (controller == null) {
            controller = new IslandController(this,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY);
            controller.start();
        } else {
            controller.refreshNow();
        }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        // 画面内容は読まない。描画専用。
    }

    @Override public void onInterrupt() {}

    @Override public boolean onUnbind(android.content.Intent intent) {
        connected = false;
        if (controller != null) {
            controller.destroy();
            controller = null;
        }
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        connected = false;
        if (controller != null) {
            controller.destroy();
            controller = null;
        }
        super.onDestroy();
    }
}
