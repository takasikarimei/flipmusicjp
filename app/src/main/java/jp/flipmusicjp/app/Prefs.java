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
     * アイランド自動位置認識（v5.2.22、メイン画面のみ）。
     * ONのとき検出したインカメ中心へ自動で合わせ続ける
     * （回転・画面切替でも再検出）。スライダーを手で動かすと
     * 自動でOFFになり、手動設定が優先される。
     * 未設定の既存ユーザーは、インカメプリセット使用中ならON扱い。
     */
    static boolean islandAutoPos(Context c) {
        if (sp(c).contains("island_auto_pos_main")) {
            return getBool(c, "island_auto_pos_main", false);
        }
        return islandCameraPill(c);
    }
    static void setIslandAutoPos(Context c, boolean v) {
        putBool(c, "island_auto_pos_main", v);
    }

    /** 実測したインカメ矩形を保存し、オーバーレイ側と共有する。 */
    static void saveDetectedCamera(Context c, IslandPosition.Result r) {
        if (r == null || r.rectPx == null || r.estimated) return;
        SharedPreferences s = sp(c);
        if (s.getInt("cam_rect_l", -1) == r.rectPx.left
                && s.getInt("cam_rect_t", -1) == r.rectPx.top
                && s.getInt("cam_rect_r", -1) == r.rectPx.right
                && s.getInt("cam_rect_b", -1) == r.rectPx.bottom
                && s.getInt("cam_screen_w", -1) == r.screenW
                && s.getInt("cam_screen_h", -1) == r.screenH) return;
        s.edit()
                .putInt("cam_rect_l", r.rectPx.left)
                .putInt("cam_rect_t", r.rectPx.top)
                .putInt("cam_rect_r", r.rectPx.right)
                .putInt("cam_rect_b", r.rectPx.bottom)
                .putString("cam_rect_source", r.source)
                .putInt("cam_rect_conf", r.confidence)
                .putInt("cam_screen_w", r.screenW)
                .putInt("cam_screen_h", r.screenH)
                .putFloat("cam_density", r.density)
                .putInt("cam_status_bar", r.statusBarPx)
                .apply();
    }

    static IslandPosition.Result loadDetectedCamera(Context c) {
        SharedPreferences s = sp(c);
        if (!s.contains("cam_rect_l")) return null;
        IslandPosition.Result r = new IslandPosition.Result();
        r.rectPx = new android.graphics.Rect(
                s.getInt("cam_rect_l", 0), s.getInt("cam_rect_t", 0),
                s.getInt("cam_rect_r", 0), s.getInt("cam_rect_b", 0));
        if (r.rectPx.width() <= 0 || r.rectPx.height() <= 0) return null;
        r.source = s.getString("cam_rect_source", "保存済み実測");
        r.confidence = s.getInt("cam_rect_conf", 0);
        r.screenW = s.getInt("cam_screen_w", 0);
        r.screenH = s.getInt("cam_screen_h", 0);
        r.density = s.getFloat("cam_density", 0f);
        r.statusBarPx = s.getInt("cam_status_bar", 0);
        r.estimated = false;
        if (r.density <= 0) return null;
        return r;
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

    /**
     * 曲がある間だけアイランドを表示（v5.2.28、既定ON）。
     * 一時停止中も表示を維持し、セッション終了・曲なし・停止状態
     * の場合のみ消す（v5.2.32）。OFFで曲が無くても表示する。
     */
    static boolean islandOnlyPlaying(Context c) {
        return getBool(c, "island_only_playing", true);
    }
    static void setIslandOnlyPlaying(Context c, boolean v) {
        putBool(c, "island_only_playing", v);
    }

    /** 曲がある間（一時停止中も含む）左側ステータスバー
     *  （時刻・メディアチップ）をShizukuで隠す（v5.2.31、既定ON）。
     *  セッション終了・曲なしで元に戻す。 */
    static boolean hideLeftStatusWhilePlaying(Context c) {
        return getBool(c, "hide_left_status_playing", true);
    }
    static void setHideLeftStatusWhilePlaying(Context c, boolean v) {
        putBool(c, "hide_left_status_playing", v);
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

    // ---- 歌詞表示（v5.2.24） ----
    /**
     * 歌詞ボタンを使うか（既定OFF）。
     * ONにすると上部に「歌詞」ボタンが出て、押したときだけ
     * LRCLIBから歌詞を取得してシート表示する（常時表示ではない）。
     */
    static boolean lyricsEnabled(Context c) {
        return getBool(c, "lyrics_enabled", false);
    }
    static void setLyricsEnabled(Context c, boolean v) {
        putBool(c, "lyrics_enabled", v);
    }

    /** 歌詞の文字サイズ: 0=小 1=中（既定） 2=大。 */
    static int lyricsTextSize(Context c) {
        return clampRange(getInt(c, "lyrics_text_size", 1), 0, 2);
    }
    static void setLyricsTextSize(Context c, int v) {
        putInt(c, "lyrics_text_size", clampRange(v, 0, 2));
    }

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

    // ---- 実験的機能: 他の折りたたみスマホ対応（v5.2.20） ----
    /**
     * 機種プロファイル: 0=Galaxy Z Flip系（既定・現行Flip6向け）
     * 1=Motorola razr系 2=Xiaomi Mix Flip系 3=OPPO・vivo系 4=カスタム。
     * プロファイル選択で下の手動調整値へ目安を流し込み、スライダーで
     * 個別に合わせられる。既定値はすべて従来のFlip6向け挙動と同一。
     * 他機種は実機未確認の実験的対応。
     */
    static int foldProfile(Context c) { return getInt(c, "fold_profile", 0); }
    static void setFoldProfile(Context c, int v) {
        putInt(c, "fold_profile", Math.max(0, Math.min(4, v)));
    }

    private static int clampRange(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** カバー画面レイアウト判定: ウィンドウ幅の上限（dp）。 */
    static int coverMaxWidthDp(Context c) {
        return clampRange(getInt(c, "exp_cover_max_w_dp", 460), 320, 640);
    }
    static void setCoverMaxWidthDp(Context c, int v) {
        putInt(c, "exp_cover_max_w_dp", clampRange(v, 320, 640));
    }
    /** カバー画面レイアウト判定: 縦横比（幅÷高さ）の下限（%）。 */
    static int coverRatioMinPct(Context c) {
        return clampRange(getInt(c, "exp_cover_ratio_min", 78), 40, 100);
    }
    static void setCoverRatioMinPct(Context c, int v) {
        putInt(c, "exp_cover_ratio_min", clampRange(v, 40, 100));
    }
    /** カバー画面レイアウト判定: 縦横比（幅÷高さ）の上限（%）。 */
    static int coverRatioMaxPct(Context c) {
        return clampRange(getInt(c, "exp_cover_ratio_max", 125), 100, 220);
    }
    static void setCoverRatioMaxPct(Context c, int v) {
        putInt(c, "exp_cover_ratio_max", clampRange(v, 100, 220));
    }
    /** カバー画面の左右余白（dp）。 */
    static int coverSidePadDp(Context c) {
        return clampRange(getInt(c, "exp_cover_side_pad", 14), 0, 40);
    }
    static void setCoverSidePadDp(Context c, int v) {
        putInt(c, "exp_cover_side_pad", clampRange(v, 0, 40));
    }
    /** カバー画面の上余白（dp）。 */
    static int coverTopPadDp(Context c) {
        return clampRange(getInt(c, "exp_cover_top_pad", 8), 0, 40);
    }
    static void setCoverTopPadDp(Context c, int v) {
        putInt(c, "exp_cover_top_pad", clampRange(v, 0, 40));
    }
    /** カバー画面の下余白（dp）。 */
    static int coverBottomPadDp(Context c) {
        return clampRange(getInt(c, "exp_cover_bottom_pad", 16), 0, 48);
    }
    static void setCoverBottomPadDp(Context c, int v) {
        putInt(c, "exp_cover_bottom_pad", clampRange(v, 0, 48));
    }
    /** 下段コントロール右側のカメラ回避余白（dp）。 */
    static int cameraInsetDp(Context c) {
        return clampRange(getInt(c, "exp_camera_inset", 54), 0, 90);
    }
    static void setCameraInsetDp(Context c, int v) {
        putInt(c, "exp_camera_inset", clampRange(v, 0, 90));
    }
    /** ヒンジ角度がこれ以下なら閉じている判定（度）。 */
    static int hingeClosedDeg(Context c) {
        return clampRange(getInt(c, "exp_hinge_closed", 50), 20, 70);
    }
    static void setHingeClosedDeg(Context c, int v) {
        putInt(c, "exp_hinge_closed", clampRange(v, 20, 70));
    }
    /** ヒンジ角度がこれ以上なら開いている判定（度）。 */
    static int hingeOpenDeg(Context c) {
        return clampRange(getInt(c, "exp_hinge_open", 80), 60, 120);
    }
    static void setHingeOpenDeg(Context c, int v) {
        putInt(c, "exp_hinge_open", clampRange(v, 60, 120));
    }
    /** 自動表示で折りたたみとみなすヒンジ角度の上限（度）。 */
    static int autoShowFoldDeg(Context c) {
        return clampRange(getInt(c, "exp_autoshow_fold", 45), 20, 70);
    }
    static void setAutoShowFoldDeg(Context c, int v) {
        putInt(c, "exp_autoshow_fold", clampRange(v, 20, 70));
    }
    /** カバー画面検出（ディスプレイ一覧）: 幅の上限（px）。 */
    static int coverDetectMaxWidthPx(Context c) {
        return clampRange(getInt(c, "exp_detect_max_w_px", 900), 600, 1600);
    }
    static void setCoverDetectMaxWidthPx(Context c, int v) {
        putInt(c, "exp_detect_max_w_px", clampRange(v, 600, 1600));
    }
    /** カバー画面検出: 高さ÷幅の上限（%）。 */
    static int coverDetectRatioPct(Context c) {
        return clampRange(getInt(c, "exp_detect_ratio", 140), 100, 240);
    }
    static void setCoverDetectRatioPct(Context c, int v) {
        putInt(c, "exp_detect_ratio", clampRange(v, 100, 240));
    }
    /**
     * 自動表示の判定方法: 0=標準（ヒンジ＋再生状態）
     * 1=ヒンジ角度のみ 2=カバー画面の点灯のみ 3=画面点灯のみ。
     */
    static int autoShowMode(Context c) {
        return clampRange(getInt(c, "exp_autoshow_mode", 0), 0, 3);
    }
    static void setAutoShowMode(Context c, int v) {
        putInt(c, "exp_autoshow_mode", clampRange(v, 0, 3));
    }

    /**
     * プロファイルの目安値を手動調整値へ流し込む。
     * 0=Galaxy（従来値） 1=razr 2=Mix Flip 3=OPPO・vivo 4=カスタム（値維持）。
     * 他機種の値はカバー画面の公称解像度からの目安で、実機未確認。
     */
    static void applyFoldProfile(Context c, int profile) {
        setFoldProfile(c, profile);
        switch (profile) {
            case 0: // Galaxy Z Flip5/6/7（720x748前後、右下カメラ）
                setCoverMaxWidthDp(c, 460); setCoverRatioMinPct(c, 78);
                setCoverRatioMaxPct(c, 125); setCoverSidePadDp(c, 14);
                setCoverTopPadDp(c, 8); setCoverBottomPadDp(c, 16);
                setCameraInsetDp(c, 54); setHingeClosedDeg(c, 50);
                setHingeOpenDeg(c, 80); setAutoShowFoldDeg(c, 45);
                setCoverDetectMaxWidthPx(c, 900);
                setCoverDetectRatioPct(c, 140);
                break;
            case 1: // Motorola razr系（ほぼ正方形の大画面カバー）
                setCoverMaxWidthDp(c, 520); setCoverRatioMinPct(c, 80);
                setCoverRatioMaxPct(c, 130); setCoverSidePadDp(c, 16);
                setCoverTopPadDp(c, 10); setCoverBottomPadDp(c, 20);
                setCameraInsetDp(c, 24); setHingeClosedDeg(c, 45);
                setHingeOpenDeg(c, 75); setAutoShowFoldDeg(c, 45);
                setCoverDetectMaxWidthPx(c, 1200);
                setCoverDetectRatioPct(c, 140);
                break;
            case 2: // Xiaomi Mix Flip系（横長・高解像度カバー）
                setCoverMaxWidthDp(c, 560); setCoverRatioMinPct(c, 85);
                setCoverRatioMaxPct(c, 150); setCoverSidePadDp(c, 18);
                setCoverTopPadDp(c, 10); setCoverBottomPadDp(c, 20);
                setCameraInsetDp(c, 0); setHingeClosedDeg(c, 45);
                setHingeOpenDeg(c, 75); setAutoShowFoldDeg(c, 45);
                setCoverDetectMaxWidthPx(c, 1500);
                setCoverDetectRatioPct(c, 140);
                break;
            case 3: // OPPO・vivo系（縦長／横長の小さいカバー）
                setCoverMaxWidthDp(c, 520); setCoverRatioMinPct(c, 45);
                setCoverRatioMaxPct(c, 180); setCoverSidePadDp(c, 12);
                setCoverTopPadDp(c, 8); setCoverBottomPadDp(c, 16);
                setCameraInsetDp(c, 0); setHingeClosedDeg(c, 45);
                setHingeOpenDeg(c, 75); setAutoShowFoldDeg(c, 45);
                setCoverDetectMaxWidthPx(c, 1100);
                setCoverDetectRatioPct(c, 220);
                break;
            default: // カスタム: 現在の手動調整値をそのまま使う
                break;
        }
    }
}
