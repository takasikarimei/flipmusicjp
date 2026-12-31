package jp.flipmusicjp.app;

import android.content.Context;
import android.content.SharedPreferences;

/** 自動表示まわりの設定保存。 */
final class Prefs {
    private static final String NAME = "flipmusicjp";
    private static final String KEY_AUTO_SHOW = "auto_show";
    private static final String KEY_ONLY_PLAYING = "only_playing";
    private static final String KEY_LAST_MANUAL_EXIT = "last_manual_exit_ms";

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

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
}
