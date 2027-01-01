package jp.flipmusicjp.app;

import android.content.Context;
import android.content.SharedPreferences;

/** 自動表示＋見た目カスタマイズの設定保存。 */
final class Prefs {
    private static final String NAME = "flipmusicjp";
    private static final String KEY_AUTO_SHOW = "auto_show";
    private static final String KEY_ONLY_PLAYING = "only_playing";
    private static final String KEY_LAST_MANUAL_EXIT = "last_manual_exit_ms";

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    // ---- 機種モード ----
    /** 0=Flip5/6/7（大きいカバー画面） 1=Flip4以前（小さいカバー画面） 2=その他。 */
    static final int MODE_FLIP567 = 0;
    static final int MODE_FLIP4 = 1;
    static final int MODE_OTHER = 2;

    /** 保存済み設定が1つも無い＝新規インストール。 */
    static boolean hasAnyPrefs(Context c) {
        return !sp(c).getAll().isEmpty();
    }

    /** 機種モード。未選択なら -1。 */
    static int deviceMode(Context c) {
        return sp(c).getInt("device_mode", -1);
    }

    static void setDeviceMode(Context c, int v) {
        sp(c).edit().putInt("device_mode", v)
                .putBoolean("mode_selection_pending", false).apply();
    }

    /** 初回選択をまだ済ませていない（途中で閉じても次回また出す）。 */
    static boolean modeSelectionPending(Context c) {
        return sp(c).getBoolean("mode_selection_pending", false);
    }

    static boolean wizardDone(Context c) {
        return sp(c).getBoolean("wizard_done", false);
    }
    static void setWizardDone(Context c) {
        sp(c).edit().putBoolean("wizard_done", true).apply();
    }

    static void setModeSelectionPending(Context c) {
        sp(c).edit().putBoolean("mode_selection_pending", true).apply();
    }

    // ---- 自動表示 ----
    static boolean autoShow(Context c) {
        return sp(c).getBoolean(KEY_AUTO_SHOW, false);
    }

    static void setAutoShow(Context c, boolean v) {
        sp(c).edit().putBoolean(KEY_AUTO_SHOW, v).apply();
    }

    static boolean onlyPlaying(Context c) {
        return sp(c).getBoolean(KEY_ONLY_PLAYING, true);
    }

    static void setOnlyPlaying(Context c, boolean v) {
        sp(c).edit().putBoolean(KEY_ONLY_PLAYING, v).apply();
    }

    /** ユーザーが自分で画面を離れた時刻（自動表示のクールダウン用）。 */
    static long lastManualExit(Context c) {
        return sp(c).getLong(KEY_LAST_MANUAL_EXIT, 0L);
    }

    static void recordManualExit(Context c) {
        sp(c).edit().putLong(KEY_LAST_MANUAL_EXIT, System.currentTimeMillis()).apply();
    }

    // ---- 見た目カスタマイズ ----
    private static int getInt(Context c, String k, int def) {
        return sp(c).getInt(k, def);
    }

    private static void putInt(Context c, String k, int v) {
        sp(c).edit().putInt(k, v).apply();
    }

    private static boolean getBool(Context c, String k, boolean def) {
        return sp(c).getBoolean(k, def);
    }

    private static void putBool(Context c, String k, boolean v) {
        sp(c).edit().putBoolean(k, v).apply();
    }

    /** テーマプリセット番号。 */
    static int theme(Context c) { return getInt(c, "theme", 0); }
    static void setTheme(Context c, int v) { putInt(c, "theme", v); }

    /** アクセント色番号。-1 = テーマ既定。 */
    static int accent(Context c) { return getInt(c, "accent", -1); }
    static void setAccent(Context c, int v) { putInt(c, "accent", v); }

    /** ジャケット連動カラー（既定ON。抽出失敗時は手動アクセントにフォールバック）。 */
    static boolean artAccent(Context c) { return getBool(c, "art_accent", true); }
    static void setArtAccent(Context c, boolean v) { putBool(c, "art_accent", v); }

    /** 背景: 0=純黒 1=グラデーション 2=ジャケットぼかし 3=ジャケット全面。
     *  v0.3.1で全面を既定にしたためキーを変え、旧設定は引き継がない。 */
    static int bgStyle(Context c) { return getInt(c, "bg_style2", 3); }
    static void setBgStyle(Context c, int v) { putInt(c, "bg_style2", v); }

    /** ボタンスタイル: 0=標準 1=ガラス（屈折風） 2=リキッド（液体ガラス風）。
     *  v5.1でリキッドを既定にした。未保存ユーザーだけが既定値を使うため、
     *  明示的に標準/ガラスを選んで保存した人はそのまま維持される。 */
    static int btnStyle(Context c) { return getInt(c, "btn_style", 2); }
    static void setBtnStyle(Context c, int v) { putInt(c, "btn_style", v); }

    /** ボタン形: 0=丸 1=角丸四角。 */
    static int btnShape(Context c) { return getInt(c, "btn_shape", 0); }
    static void setBtnShape(Context c, int v) { putInt(c, "btn_shape", v); }

    /** ボタンサイズ: 0=小 1=中 2=大。 */
    static int btnSize(Context c) { return getInt(c, "btn_size", 1); }
    static void setBtnSize(Context c, int v) { putInt(c, "btn_size", v); }

    /** 曲名サイズ: 0=小 1=中 2=大。 */
    static int titleSize(Context c) { return getInt(c, "title_size", 1); }
    static void setTitleSize(Context c, int v) { putInt(c, "title_size", v); }

    static boolean showVolume(Context c) { return getBool(c, "show_volume", true); }
    static void setShowVolume(Context c, boolean v) { putBool(c, "show_volume", v); }

    static boolean showSeek(Context c) { return getBool(c, "show_seek", true); }
    static void setShowSeek(Context c, boolean v) { putBool(c, "show_seek", v); }

    static boolean showArtist(Context c) { return getBool(c, "show_artist", true); }
    static void setShowArtist(Context c, boolean v) { putBool(c, "show_artist", v); }

    static boolean showClock(Context c) { return getBool(c, "show_clock", true); }
    static void setShowClock(Context c, boolean v) { putBool(c, "show_clock", v); }

    /** 常時オン風モード（無操作で減光＋ピクセルシフト）。 */
    static boolean aodMode(Context c) { return getBool(c, "aod_mode", false); }
    static void setAodMode(Context c, boolean v) { putBool(c, "aod_mode", v); }

    /**
     * Shizuku常時オン補助（v5.2.4）。システムAOD設定の有効化と、
     * 再生中に画面が消えたら減光画面で即時復帰する導線。
     * Samsung AODそのものにアプリを表示するものではない。
     */
    static boolean aodShizuku(Context c) { return getBool(c, "aod_shizuku", false); }
    static void setAodShizuku(Context c, boolean v) { putBool(c, "aod_shizuku", v); }

    /** 進行バーのスタイル: 0=ウェーブ 1=シンプル。 */
    static int progressStyle(Context c) { return getInt(c, "progress_style", 0); }
    static void setProgressStyle(Context c, int v) { putInt(c, "progress_style", v); }

    // ---- オーディオビジュアライザー ----
    /** 表示するか（既定ON）。 */
    static boolean vizEnabled(Context c) { return getBool(c, "viz_enabled", true); }
    static void setVizEnabled(Context c, boolean v) { putBool(c, "viz_enabled", v); }

    /** スタイル: 0=バー 1=グロー 2=両方（既定）。 */
    static int vizStyle(Context c) { return getInt(c, "viz_style", 2); }
    static void setVizStyle(Context c, int v) { putInt(c, "viz_style", v); }

    /** 個人調整（%）: 高さ・太さ・感度・濃さ・速度。既定100。 */
    static int vizHeight(Context c) { return clampPct(getInt(c, "viz_height", 100)); }
    static void setVizHeight(Context c, int v) { putInt(c, "viz_height", clampPct(v)); }
    static int vizThick(Context c) { return clampPct(getInt(c, "viz_thick", 100)); }
    static void setVizThick(Context c, int v) { putInt(c, "viz_thick", clampPct(v)); }
    static int vizSens(Context c) { return clampPct(getInt(c, "viz_sens", 100)); }
    static void setVizSens(Context c, int v) { putInt(c, "viz_sens", clampPct(v)); }
    static int vizAlpha(Context c) { return clampPct(getInt(c, "viz_alpha", 100)); }
    static void setVizAlpha(Context c, int v) { putInt(c, "viz_alpha", clampPct(v)); }
    static int vizSpeed(Context c) { return clampPct(getInt(c, "viz_speed", 100)); }
    static void setVizSpeed(Context c, int v) { putInt(c, "viz_speed", clampPct(v)); }
    private static int clampPct(int v) { return Math.max(30, Math.min(200, v)); }

    /** 実音声に反応させる（RECORD_AUDIO権限が必要。既定OFFで、
     *  設定でONにしたときだけ権限を要求する）。 */
    static boolean vizReal(Context c) { return getBool(c, "viz_real", false); }
    static void setVizReal(Context c, boolean v) { putBool(c, "viz_real", v); }

    /** ビジュアライザーの音源（v5.2.2）: 0=シミュレーション
     *  1=実音声（マイク権限） 2=Shizuku経由（マイク権限不要）。
     *  未保存の既存ユーザーは旧viz_real設定から引き継ぐ。 */
    static int vizSource(Context c) {
        int v = getInt(c, "viz_source", -1);
        if (v < 0) return vizReal(c) ? 1 : 0;
        return Math.max(0, Math.min(2, v));
    }
    static void setVizSource(Context c, int v) {
        int clamped = Math.max(0, Math.min(2, v));
        putInt(c, "viz_source", clamped);
        setVizReal(c, clamped == 1);
    }

    // ---- v5.0 追加 ----
    /** ジェスチャー操作（ジャケット面スワイプ等。既定ON）。 */
    static boolean gestures(Context c) { return getBool(c, "gestures", true); }
    static void setGestures(Context c, boolean v) { putBool(c, "gestures", v); }

    /** 触覚フィードバック（既定ON）。 */
    static boolean haptics(Context c) { return getBool(c, "haptics", true); }
    static void setHaptics(Context c, boolean v) { putBool(c, "haptics", v); }

    /** 時計スタイル: 0=24時間 1=12時間 2=24時間+秒。 */
    static int clockStyle(Context c) { return getInt(c, "clock_style", 0); }
    static void setClockStyle(Context c, int v) { putInt(c, "clock_style", v); }

    /** スリープタイマー終了時刻（epoch ms、0=無効）。 */
    static long sleepEndMs(Context c) { return sp(c).getLong("sleep_end_ms", 0L); }
    static void setSleepEndMs(Context c, long v) {
        sp(c).edit().putLong("sleep_end_ms", v).apply();
    }

    /** 再生履歴（端末内のみ。1行=時刻\t曲名\tアーティスト、新しい順、最大50件）。 */
    static String historyRaw(Context c) { return sp(c).getString("play_history", ""); }

    static void recordHistory(Context c, String title, String artist) {
        if (title == null || title.isEmpty()) return;
        String cleanT = title.replace('\t', ' ').replace('\n', ' ');
        String cleanA = (artist != null ? artist : "").replace('\t', ' ').replace('\n', ' ');
        String[] lines = historyRaw(c).split("\n");
        // 直近10分以内に同じ曲が記録済みなら二重記録しない
        long now = System.currentTimeMillis();
        for (String line : lines) {
            String[] f = line.split("\t", -1);
            if (f.length >= 3 && f[1].equals(cleanT) && f[2].equals(cleanA)) {
                try {
                    if (now - Long.parseLong(f[0]) < 10 * 60 * 1000L) return;
                } catch (Exception ignored) {}
                break;
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append(now).append('\t').append(cleanT).append('\t').append(cleanA);
        int kept = 1;
        for (String line : lines) {
            if (line.isEmpty() || kept >= 50) continue;
            sb.append('\n').append(line);
            kept++;
        }
        sp(c).edit().putString("play_history", sb.toString()).apply();
    }

    static void clearHistory(Context c) {
        sp(c).edit().remove("play_history").apply();
    }

    // ---- v5.2 追加 ----
    /** アイランド表示: 0=オフ 1=アプリ内のみ（既定） 2=常時表示（他アプリ上表示の許可が必要）。 */
    static int islandMode(Context c) { return getInt(c, "island_mode", 1); }
    static void setIslandMode(Context c, int v) { putInt(c, "island_mode", v); }

    /**
     * アイランドの位置・サイズ調節（v5.2.1）。
     * カバー画面とメイン画面で最適位置が違うため画面ごとに保存する。
     * 横位置: 中央からのずれdp（-220〜220）、縦位置: 上端からの追加dp
     * （-40〜400。負値でステータスバー／インカメ領域まで上げられる）、
     * サイズ: 40〜140%（インカメを覆う程度まで小さくできる）。
     */
    private static String islandKey(boolean cover, String kind) {
        return "island_" + kind + (cover ? "_cover" : "_main");
    }
    static int islandOffsetX(Context c, boolean cover) {
        return getInt(c, islandKey(cover, "x"), 0);
    }
    static void setIslandOffsetX(Context c, boolean cover, int v) {
        putInt(c, islandKey(cover, "x"), Math.max(-220, Math.min(220, v)));
    }
    static int islandOffsetY(Context c, boolean cover) {
        return getInt(c, islandKey(cover, "y"), 0);
    }
    static void setIslandOffsetY(Context c, boolean cover, int v) {
        putInt(c, islandKey(cover, "y"), Math.max(-40, Math.min(400, v)));
    }
    static int islandScalePct(Context c, boolean cover) {
        return getInt(c, islandKey(cover, "scale"), 100);
    }
    static void setIslandScalePct(Context c, boolean cover, int v) {
        putInt(c, islandKey(cover, "scale"), Math.max(40, Math.min(140, v)));
    }
    static void resetIslandLayout(Context c, boolean cover) {
        setIslandOffsetX(c, cover, 0);
        setIslandOffsetY(c, cover, 0);
        setIslandScalePct(c, cover, 100);
        if (!cover) setIslandCameraPill(c, false);
    }

    /**
     * インカメ位置プリセット（v5.2.4、メイン画面のみ）。
     * ONのとき通常時ピルを小さく（カメラと一体化するサイズ）し、
     * イベント時だけモーフィング拡大する。
     */
    static boolean islandCameraPill(Context c) {
        return getBool(c, "island_camera_pill_main", false);
    }
    static void setIslandCameraPill(Context c, boolean v) {
        putBool(c, "island_camera_pill_main", v);
    }

    /**
     * ステータスバーのメディアチップ（Now Bar）を隠す（v5.2.5、Shizuku）。
     * icon_blacklistへongoing_activityを追加する方式。OFFで元の値へ戻すため、
     * 変更前の値を保存しておく（未保存はnull）。
     */
    static boolean hideStatusMedia(Context c) {
        return getBool(c, "hide_status_media", false);
    }
    static void setHideStatusMedia(Context c, boolean v) {
        putBool(c, "hide_status_media", v);
    }
    static String iconBlacklistPrev(Context c) {
        return sp(c).getString("icon_blacklist_prev", null);
    }
    static void setIconBlacklistPrev(Context c, String v) {
        if (v == null) {
            sp(c).edit().remove("icon_blacklist_prev").apply();
        } else {
            sp(c).edit().putString("icon_blacklist_prev", v).apply();
        }
    }

    /**
     * アイランドをステータスバーより上に表示（v5.2.5、ユーザー補助）。
     * TYPE_ACCESSIBILITY_OVERLAYはステータスバーより上のレイヤーのため、
     * メディアチップやステータスアイコンに隠れない。
     */
    static boolean islandAboveStatusBar(Context c) {
        return getBool(c, "island_above_status_bar", false);
    }
    static void setIslandAboveStatusBar(Context c, boolean v) {
        putBool(c, "island_above_status_bar", v);
    }

    /**
     * サブディスプレイ（カバー画面）ではアイランドを出さない（v5.2.7、既定ON）。
     * アプリ内・常時表示・ユーザー補助オーバーレイすべて対象。
     * OFFにすると従来どおりカバー画面でも表示する。
     */
    static boolean islandHideOnCover(Context c) {
        return getBool(c, "island_hide_on_cover", true);
    }
    static void setIslandHideOnCover(Context c, boolean v) {
        putBool(c, "island_hide_on_cover", v);
    }

    /**
     * アプリ内（フォアグラウンド）ではアイランドを出さない（v5.2.14、既定ON）。
     * 常時表示オーバーレイ（他アプリ使用時）は従来どおり。
     * OFFにするとアプリ内でも表示する。位置プレビュー中は例外で出す。
     */
    static boolean islandHideInApp(Context c) {
        return getBool(c, "island_hide_in_app", true);
    }
    static void setIslandHideInApp(Context c, boolean v) {
        putBool(c, "island_hide_in_app", v);
    }

    /** シェイクで次の曲（既定OFF。誤爆防止のため明示ONのみ）。 */
    static boolean shakeNext(Context c) { return getBool(c, "shake_next", false); }
    static void setShakeNext(Context c, boolean v) { putBool(c, "shake_next", v); }

    /** スリープタイマー終了前のフェードアウト（既定ON）。 */
    static boolean sleepFade(Context c) { return getBool(c, "sleep_fade", true); }
    static void setSleepFade(Context c, boolean v) { putBool(c, "sleep_fade", v); }

    /** ビジュアライザーの形: 0=バー 1=円形。 */
    static int vizShape(Context c) { return getInt(c, "viz_shape", 0); }
    static void setVizShape(Context c, int v) { putInt(c, "viz_shape", v); }

    /** スリープフェードで下げた元の音量（復元用、-1=なし）。 */
    static int sleepFadeOrigVol(Context c) { return getInt(c, "sleep_fade_orig_vol", -1); }
    static void setSleepFadeOrigVol(Context c, int v) { putInt(c, "sleep_fade_orig_vol", v); }

    // ---- Shizukuカバーディスプレイ検出 ----
    /** 一度検出できたカバーディスプレイのdisplayId（-1=未検出）。 */
    static int coverDisplayId(Context c) {
        return getInt(c, "cover_display_id", -1);
    }

    static void setCoverDisplayId(Context c, int v) {
        putInt(c, "cover_display_id", v);
    }

    /** 最後のディスプレイ検出診断（設定表示用、無ければ空文字）。 */
    static String displayDiag(Context c) {
        return sp(c).getString("display_diag", "");
    }

    static void setDisplayDiag(Context c, String v) {
        String s = v != null ? v : "";
        if (s.length() > 800) s = s.substring(0, 800);
        sp(c).edit().putString("display_diag", s).apply();
    }

    // ---- アプリ内アップデート ----
    /** 最後に自動で更新確認した時刻（ms）。 */
    static long lastUpdateCheck(Context c) {
        return sp(c).getLong("last_update_check_ms", 0L);
    }

    static void setLastUpdateCheck(Context c, long v) {
        sp(c).edit().putLong("last_update_check_ms", v).apply();
    }

    /** 確認済みの新しいバージョン（バッジ表示用。無ければ空文字）。 */
    static String knownUpdateVersion(Context c) {
        return sp(c).getString("known_update_version", "");
    }

    static String knownUpdateUrl(Context c) {
        return sp(c).getString("known_update_url", "");
    }

    static long knownUpdateSize(Context c) {
        return sp(c).getLong("known_update_size", 0L);
    }

    static void setKnownUpdate(Context c, String version, String url, long size) {
        sp(c).edit()
                .putString("known_update_version", version != null ? version : "")
                .putString("known_update_url", url != null ? url : "")
                .putLong("known_update_size", size)
                .apply();
    }

    static void clearKnownUpdate(Context c) {
        setKnownUpdate(c, "", "", 0L);
    }
}
