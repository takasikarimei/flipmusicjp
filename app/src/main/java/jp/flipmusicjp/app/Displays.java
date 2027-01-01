package jp.flipmusicjp.app;

import android.content.Context;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.view.Display;

/**
 * カバー画面（サブディスプレイ）が今アクティブかの判定（v5.2.7）。
 *
 * 閉じた状態ではメイン画面がOFF、カバー画面がONになる想定。
 * 保存済みcoverDisplayIdがON、またはデフォルト以外でカバー画面らしい
 * 小さい画面（ほぼ正方形〜横長、幅900px以下）がONで、かつ
 * メイン画面（デフォルト）がONでないとき、カバー画面アクティブとみなす。
 * 開いた状態（メインON）ではカバー画面が一覧に残っていてもfalse。
 * 判定できない場合はfalse（従来どおり表示）へ倒す。
 */
final class Displays {
    private Displays() {}

    static boolean isCoverActive(Context c) {
        try {
            DisplayManager dm = (DisplayManager)
                    c.getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) return false;
            Display[] displays = dm.getDisplays();
            if (displays == null || displays.length == 0) return false;
            int savedId = Prefs.coverDisplayId(c);
            boolean mainOn = false;
            boolean coverOn = false;
            Point size = new Point();
            for (Display d : displays) {
                boolean on;
                try { on = d.getState() == Display.STATE_ON; }
                catch (Exception e) { continue; }
                if (!on) continue;
                if (d.getDisplayId() == Display.DEFAULT_DISPLAY) {
                    mainOn = true;
                    continue;
                }
                if (savedId > 0 && d.getDisplayId() == savedId) {
                    coverOn = true;
                    continue;
                }
                try { d.getRealSize(size); } catch (Exception e) { continue; }
                // カバー画面はほぼ正方形〜横長の小さい画面
                // （Flip6: 720x748、Flip4以前: 512x260）
                if (size.x > 0 && size.x <= 900 && size.y > 0
                        && size.y <= size.x * 1.4f) {
                    coverOn = true;
                }
            }
            return coverOn && !mainOn;
        } catch (Exception e) {
            return false;
        }
    }

    /** 設定ONかつカバー画面アクティブならアイランドを隠すべき。 */
    static boolean islandHiddenOnCover(Context c) {
        return Prefs.islandHideOnCover(c) && isCoverActive(c);
    }
}
