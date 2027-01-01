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

    /** 背景: 0=純黒 1=グラデーション 2=ジャケットぼかし 3=ジャケット全面。
     *  v0.3.1で全面を既定にしたためキーを変え、旧設定は引き継がない。 */
    static int bgStyle(Context c) { return getInt(c, "bg_style2", 3); }
    static void setBgStyle(Context c, int v) { putInt(c, "bg_style2", v); }

    /** ボタンスタイル: 0=標準 1=ガラス（屈折風）。既定はガラス。 */
    static int btnStyle(Context c) { return getInt(c, "btn_style", 1); }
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

    /** 実音声に反応させる（RECORD_AUDIO権限が必要。既定OFFで、
     *  設定でONにしたときだけ権限を要求する）。 */
    static boolean vizReal(Context c) { return getBool(c, "viz_real", false); }
    static void setVizReal(Context c, boolean v) { putBool(c, "viz_real", v); }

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
