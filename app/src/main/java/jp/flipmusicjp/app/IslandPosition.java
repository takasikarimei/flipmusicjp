package jp.flipmusicjp.app;

import android.content.Context;
import android.graphics.Rect;
import android.os.Build;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * アイランド自動位置認識（v5.2.22）。
 *
 * フロントカメラ（表示カットアウト）の位置を、複数の材料から検出する:
 *  1. WindowManager.getCurrentWindowMetrics の DisplayCutout（API 30+）
 *  2. 自ウィンドウ／オーバーレイの root WindowInsets の DisplayCutout
 *  3. DisplayCutout の上下左右バウンディング矩形
 *  4. 取れない場合はステータスバー高さ＋画面中央からの推定（低信頼度）
 *
 * 旧実装は「一番上にある矩形」を選んでいたため、ウォーターフォール
 * ノッチや安全領域の広い矩形を掴むことがあった。本実装は各矩形を
 * 「パンチホールらしさ」で採点する（上端付近・幅/高さがカメラらしい
 * 大きさ・縦横比・中心の近さ）。検出結果は Prefs に保存し、
 * カットアウト情報を直接取れない常時表示オーバーレイ側でも
 * 同じ位置を使えるようにする（画面サイズが一致するときだけ）。
 */
final class IslandPosition {
    private IslandPosition() {}

    /** 通常時ピルの高さdp（Widgets.IslandView.SMALL_H と一致させる）。 */
    static final float SMALL_H_DP = 37f;
    /** 配置の基準になる上端マージンdp（applyIslandLayout の 8dp）。 */
    static final float BASE_TOP_DP = 8f;

    static final class Result {
        Rect rectPx;          // カメラ矩形（画面座標px）
        String source;        // 根拠（診断表示用）
        int confidence;       // 0〜100
        int screenW, screenH; // 検出時の画面サイズpx
        float density;
        int statusBarPx;
        boolean estimated;    // 推定（カットアウト実測ではない）

        float centerXDp() { return rectPx.centerX() / density; }
        float centerYDp() { return rectPx.centerY() / density; }
        float widthDp() { return rectPx.width() / density; }
        float heightDp() { return rectPx.height() / density; }

        /** アイランド中心をカメラ中心へ合わせる横ずれdp。 */
        int offsetXDp() {
            return Math.round((rectPx.centerX() - screenW / 2f) / density);
        }

        /** アイランド中心をカメラ中心へ合わせる縦ずれdp。 */
        int offsetYDp(int scalePct) {
            float smallH = SMALL_H_DP * scalePct / 100f;
            return Math.round(centerYDp() - smallH / 2f - BASE_TOP_DP);
        }

        String diagnostics() {
            return String.format(Locale.JAPAN,
                    "自動検出: 中心(%.1f, %.1f)dp サイズ%.1f×%.1fdp"
                            + " 根拠=%s 信頼度%d%% 画面%d×%dpx density=%.2f"
                            + " ステータスバー%.1fdp%s",
                    centerXDp(), centerYDp(), widthDp(), heightDp(),
                    source, confidence, screenW, screenH, density,
                    statusBarPx / density,
                    estimated ? "（推定）" : "");
        }
    }

    private static class Candidate {
        Rect rect;
        String source;
        int score;
    }

    /**
     * カメラ位置を検出する。view があればその root insets も材料にする。
     * 実測が取れたら Prefs へ保存してオーバーレイと共有する。
     * 取れなければ保存済み（画面サイズ一致時）→ 推定の順で返す。
     */
    static Result detect(Context c, View view) {
        android.util.DisplayMetrics dm =
                c.getResources().getDisplayMetrics();
        List<Candidate> cands = new ArrayList<>();
        int statusBarPx = statusBarHeightPx(c);
        int safeTopPx = 0;

        // 材料1: 現在のウィンドウメトリクス（API 30+）
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                WindowManager wm = (WindowManager)
                        c.getSystemService(Context.WINDOW_SERVICE);
                if (wm != null) {
                    WindowInsets wi = wm.getCurrentWindowMetrics()
                            .getWindowInsets();
                    if (wi != null) {
                        collect(cands, wi.getDisplayCutout(),
                                "WindowMetrics", dm);
                        safeTopPx = Math.max(safeTopPx,
                                wi.getInsets(WindowInsets.Type.statusBars())
                                        .top);
                    }
                }
            } catch (Exception ignored) {}
        }
        // 材料2: Display.getCutout（API 30+、ディスプレイ座標）。
        // オーバーレイからでも取れることがある。
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                android.hardware.display.DisplayManager dman =
                        (android.hardware.display.DisplayManager)
                                c.getSystemService(Context.DISPLAY_SERVICE);
                if (dman != null) {
                    android.view.Display disp = dman.getDisplay(
                            android.view.Display.DEFAULT_DISPLAY);
                    if (disp != null) {
                        collect(cands, disp.getCutout(),
                                "Display.getCutout", dm);
                    }
                }
            } catch (Exception ignored) {}
        }
        // 材料3: 自ウィンドウ／オーバーレイの root insets
        if (view != null && Build.VERSION.SDK_INT >= 28) {
            try {
                WindowInsets wi = view.getRootWindowInsets();
                if (wi != null) {
                    collect(cands, wi.getDisplayCutout(),
                            "RootInsets", dm);
                    if (Build.VERSION.SDK_INT >= 30) {
                        safeTopPx = Math.max(safeTopPx,
                                wi.getInsets(WindowInsets.Type.statusBars())
                                        .top);
                    }
                }
            } catch (Exception ignored) {}
        }

        Candidate best = null;
        for (Candidate cand : cands) {
            if (best == null || cand.score > best.score) best = cand;
        }
        if (best != null && best.score >= 40) {
            Result r = new Result();
            r.rectPx = best.rect;
            r.source = best.source;
            r.confidence = Math.min(100, best.score);
            r.screenW = dm.widthPixels;
            r.screenH = dm.heightPixels;
            r.density = dm.density;
            r.statusBarPx = Math.max(statusBarPx, safeTopPx);
            r.estimated = false;
            // 小さいオーバーレイ由来の矩形は座標系が端末で揺れるため
            // 保存はしない（保存は全画面側の実測だけに任せる）
            boolean smallView = view != null
                    && view.getWidth() > 0
                    && view.getWidth() < dm.widthPixels * 0.5f
                    && "RootInsets".equals(best.source);
            // 安定化: 材料（WindowMetrics／Display.getCutout／
            // RootInsets）が回ごとに切り替わると、矩形が数pxずれて
            // アイランド位置が1dp単位で揺れることがある。保存済み
            // 実測とほぼ同じなら保存済みを返し、位置を固定する。
            Result prev = Prefs.loadDetectedCamera(c);
            if (prev != null
                    && prev.screenW == dm.widthPixels
                    && prev.screenH == dm.heightPixels
                    && Math.abs(prev.density - dm.density) < 0.01f
                    && Math.abs(prev.rectPx.centerX()
                            - r.rectPx.centerX()) <= 3f * dm.density
                    && Math.abs(prev.rectPx.centerY()
                            - r.rectPx.centerY()) <= 3f * dm.density
                    && Math.abs(prev.rectPx.width()
                            - r.rectPx.width()) <= 4f * dm.density) {
                prev.source = "保存済み実測（" + prev.source + "）";
                return prev;
            }
            if (!smallView) Prefs.saveDetectedCamera(c, r);
            return r;
        }

        // 実測が取れないときは、以前に実測して保存した結果を使う
        // （画面サイズ・densityが同じときだけ。回転・折りたたみで
        //  古い座標を使い回さない）
        Result saved = Prefs.loadDetectedCamera(c);
        if (saved != null
                && saved.screenW == dm.widthPixels
                && saved.screenH == dm.heightPixels
                && Math.abs(saved.density - dm.density) < 0.01f) {
            saved.source = "保存済み実測（" + saved.source + "）";
            return saved;
        }

        // 最後の手段: ステータスバー高さから推定する。
        // パンチホールは通常ステータスバー中央付近にあるため、
        // 中心x=画面中央、中心y=ステータスバー高さの約55% と置く。
        // 信頼度は低く、自動配置には使わず診断・プリセット補助のみ。
        int bar = Math.max(statusBarPx, safeTopPx);
        if (bar <= 0) bar = Math.round(28 * dm.density);
        int dia = Math.round(22 * dm.density);
        int cx = dm.widthPixels / 2;
        int cy = Math.round(bar * 0.55f);
        Result r = new Result();
        r.rectPx = new Rect(cx - dia / 2, Math.max(0, cy - dia / 2),
                cx + dia / 2, cy + dia / 2);
        r.source = "ステータスバー高さからの推定";
        r.confidence = 25;
        r.screenW = dm.widthPixels;
        r.screenH = dm.heightPixels;
        r.density = dm.density;
        r.statusBarPx = bar;
        r.estimated = true;
        return r;
    }

    /** DisplayCutout の矩形群を候補へ追加する（重複は除く）。 */
    private static void collect(List<Candidate> out, DisplayCutout cut,
                                String source,
                                android.util.DisplayMetrics dm) {
        if (cut == null || Build.VERSION.SDK_INT < 28) return;
        List<Rect> rects = new ArrayList<>();
        try {
            rects.addAll(cut.getBoundingRects());
        } catch (Exception ignored) {}
        // 上下左右のバウンディング矩形も材料にする
        // （getBoundingRects が空でもこちらに入っている端末がある）
        try {
            addIfValid(rects, cut.getBoundingRectTop());
            addIfValid(rects, cut.getBoundingRectLeft());
            addIfValid(rects, cut.getBoundingRectRight());
            addIfValid(rects, cut.getBoundingRectBottom());
        } catch (Exception ignored) {}
        for (Rect r : rects) {
            if (r == null || r.width() <= 0 || r.height() <= 0) continue;
            boolean dup = false;
            for (Candidate e : out) {
                if (e.rect.equals(r)) { dup = true; break; }
            }
            if (dup) continue;
            Candidate cand = new Candidate();
            cand.rect = new Rect(r);
            cand.source = source;
            cand.score = score(r, dm);
            out.add(cand);
        }
    }

    private static void addIfValid(List<Rect> rects, Rect r) {
        if (r != null && r.width() > 0 && r.height() > 0) rects.add(r);
    }

    /**
     * 「フロントカメラらしいか」の採点（0〜100目安）。
     * パンチホールは上端付近にあり、幅・高さとも十数〜数十dpで、
     * 縦横比が1に近い。画面幅いっぱいの安全領域や横長ノッチは減点する。
     */
    static int score(Rect r, android.util.DisplayMetrics dm) {
        float density = dm.density;
        float wDp = r.width() / density;
        float hDp = r.height() / density;
        float topDp = r.top / density;
        float centerYDp = r.centerY() / density;
        float centerXDp = r.centerX() / density;
        float screenWDp = dm.widthPixels / density;
        int s = 0;
        // 上端付近にあるか（カメラはステータスバー領域内）
        if (topDp <= 4) s += 25;
        else if (topDp <= 16) s += 18;
        else if (topDp <= 32) s += 8;
        else return 0; // 上部でない切り欠きは対象外
        if (centerYDp <= 36) s += 15;
        else if (centerYDp <= 56) s += 6;
        else return 0;
        // 大きさがカメラらしいか
        if (wDp >= 10 && wDp <= 48) s += 25;
        else if (wDp > 48 && wDp <= 80) s += 8;
        else if (wDp > 80) s -= 30; // 横長ノッチ／安全領域
        if (hDp >= 10 && hDp <= 48) s += 15;
        else if (hDp > 48 && hDp <= 72) s += 4;
        else if (hDp > 72) s -= 20;
        // 縦横比（パンチホールはほぼ円）
        float ratio = wDp / Math.max(1f, hDp);
        if (ratio >= 0.6f && ratio <= 1.7f) s += 12;
        else if (ratio > 3f) s -= 15;
        // 横位置: 中央付近なら加点（左寄りパンチもあり得るので減点は軽く）
        float dx = Math.abs(centerXDp - screenWDp / 2f);
        if (dx <= 24) s += 8;
        else if (dx <= screenWDp * 0.32f) s += 3;
        return Math.max(0, Math.min(100, s));
    }

    static int statusBarHeightPx(Context c) {
        try {
            int id = c.getResources().getIdentifier(
                    "status_bar_height", "dimen", "android");
            if (id > 0) {
                return c.getResources().getDimensionPixelSize(id);
            }
        } catch (Exception ignored) {}
        return 0;
    }
}
