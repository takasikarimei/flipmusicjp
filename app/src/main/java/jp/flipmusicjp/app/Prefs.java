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
}
