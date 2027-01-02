package jp.flipmusicjp.app;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * FlipMusic JP - Galaxy Z Flip6 カバー画面（720x748のほぼ正方形）向け
 * 音楽コントローラー。再生中のメディアセッション（Spotify等）を操作する。
 * v0.3.0: テーマ／アクセント／背景などのカスタマイズと、
 * カバー画面（カメラ部を避ける非対称レイアウト）への最適化。
 */
public class MainActivity extends Activity {
    static final String EXTRA_AUTO_SHOW = "auto_show";
    static final String EXTRA_FROM_ISLAND = "from_island";
    static final String EXTRA_AOD_WAKE = "aod_wake";
    private static volatile boolean foreground = false;
    private static volatile boolean settingsOpen = false;

    static boolean isForeground() { return foreground; }

    /** 設定シート表示中か（常時表示アイランドを隠す判定用）。 */
    static boolean isSettingsOpen() { return settingsOpen; }

    private interface IntCallback { void run(int i); }
    private interface BoolCallback { void run(boolean b); }

    // メインUI
    private FrameLayout root;
    private ImageView bgView;
    private View aodDim;
    private View dimView;
    private LinearLayout content;
    private LiquidCapsuleLayout transportRow;
    private LinearLayout volumeRow, seekBox, topRow;
    private IslandView island;
    private boolean islandPreviewing = false;
    /** 曲がある間だけ表示（設定ON時）。一時停止中も消さない。
     *  セッション終了・曲なしの場合のみ隠す。位置プレビュー中は例外。 */
    private boolean islandPlayingGate() {
        if (islandPreviewing || !Prefs.islandOnlyPlaying(this)) return true;
        // Spotify等を閉じたら（セッション・通知消滅）島を消す
        return MediaSessions.hasLiveTrackSession(this,
                MediaSessions.pick(this));
    }
    private final Runnable collapseIslandRunnable = this::collapseIsland;

    private void collapseIsland() {
        if (island != null) island.collapse();
        // 位置プレビューが終わったら、設定シート表示中は再び隠して
        // シートを最前面へ戻す（プレビューで前に出したままにしない）
        islandPreviewing = false;
        if (sheet != null && sheet.getVisibility() == View.VISIBLE) {
            if (island != null) island.setVisibility(View.GONE);
            if (root != null) root.bringChildToFront(sheet);
        }
    }
    private FrameLayout artWrap;
    private TextView sourceLabel, title, artist, elapsed, total, volLabel, status, clock;
    private WaveProgressView progress;
    private VisualizerView visualizer;
    private String lastTrackKey = "";
    private long lastManualSkipMs = 0L; // 自分で曲送りした時刻
    private TransportButton shuffleBtn, prevBtn, playBtn, nextBtn, plusBtn;
    private GlassButton volDownBtn, volUpBtn, gearBtn, lyricsBtn;
    private LiquidTextButton actionBtn;
    private LinearLayout statusBox;
    private boolean coverMode = false;
    private boolean titleAtTop = false; // カバー画面ではタイトル帯を上部へ移す
    private boolean compactMode = false; // Flip4以前（小さいカバー画面）モード
    private FrameLayout modeOverlay;
    private int modeSelection = 0;
    private int insetL = 0, insetT = 0, insetR = 0, insetB = 0;
    private int lastW = 0, lastH = 0;
    private Bitmap currentArt = null;
    // ジャケット高解像度化（曲ごとに背景スレッドで処理しキャッシュ）
    // v5.2.17: 単一スレッドだと前の曲の取得が次の曲を塞ぐため小さい
    // プールにし、古いリクエストは段階ごとに打ち切る
    private final java.util.concurrent.ExecutorService artExecutor =
            java.util.concurrent.Executors.newFixedThreadPool(4);
    private String artCacheKey = "";
    private Bitmap artCacheBmp = null;
    // 曲単位のLRU（バイト数上限）。スキップで戻った曲は即表示できる
    private final android.util.LruCache<String, Bitmap> artLru =
            new android.util.LruCache<String, Bitmap>(24 * 1024 * 1024) {
                @Override protected int sizeOf(String key, Bitmap b) {
                    return b.getByteCount();
                }
            };
    private volatile int artRequestSeq = 0;
    private volatile int glassSeq = 0;
    private volatile String artDiag = "ジャケット取得: まだ試していません";
    private final GlassBackdrop glassBackdrop = new GlassBackdrop();
    private Bitmap glassArtSource = null; // ぼかしキャッシュの元ジャケット
    // ジャケット連動カラー（抽出はジャケットごとに1回だけ）
    private Bitmap artAccentSource = null;
    private int artAccentColor = 0; // 0=抽出失敗（手動色にフォールバック）
    private int displayedAccent = 0; // 色遷移アニメーション中の現在色
    private ValueAnimator accentAnim;
    private long lastAccentChangeMs = 0;
    // 独自音量オーバーレイ
    private VolumeOverlayView volumeOverlay;
    private TextView sleepLabel;
    private LinearLayout aodOverlay;
    private TextView aodClock, aodSub;
    private GestureDetector gestureDetector;
    private long lastGestureSkipMs = 0;
    private float gestureVolAccum = 0f;
    // スワイプ曲送りの方向（-1=次へ/左, +1=前へ/右）。
    // 曲変更アニメーションをスワイプ方向に合わせるために使う。
    private int pendingTrackDir = 0;
    private long pendingTrackDirAtMs = 0L;
    // アイランド適用済みオフセット（自動認識の1dp揺れ対策）
    private int islandAppliedX = Integer.MIN_VALUE;
    private int islandAppliedY = Integer.MIN_VALUE;
    private boolean islandAppliedCover = false;
    private boolean wakeTouchSuppress = false; // 減光から起こした指では操作しない
    private String currentTitle = "", currentArtist = "", currentAlbum = "";
    // 歌詞シート（歌詞ボタンで開いたときだけ表示・取得する）
    private FrameLayout lyricsSheet;
    private LinearLayout lyricsPanel, lyricsContent;
    private ScrollView lyricsScroll;
    private TextView lyricsHead, lyricsStatus;
    private boolean lyricsOpen = false;
    private Lyrics.Result lyricsData = null;
    private String lyricsTrackKey = "";
    private final java.util.List<TextView> lyricsLineViews =
            new java.util.ArrayList<>();
    private int lyricsCurrentIndex = -2;
    private long lyricsLastTouchMs = 0;
    private volatile int lyricsSeq = 0;
    private final java.util.concurrent.ExecutorService lyricsExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private final Runnable hideVolumeRunnable = this::hideVolumeOverlay;

    // 設定シート
    private FrameLayout sheet;
    private ScrollView sheetScroll;
    private LinearLayout sheetContent;
    private CheckBox autoShowCheck, onlyPlayingCheck;
    private Button overlayBtn;
    private TextView settingsNote;
    private boolean suppressToggleEvents = false;


    private MediaSessionManager msm;
    private MediaController controller;
    private AudioManager audio;
    private boolean seeking = false;
    private boolean resumed = false;
    private boolean playing = false;
    private long durationMs = 0;
    private long lastElapsedSec = -1;

    // 常時オン風モード
    private boolean aodDimmed = false;
    private int aodShiftStep = 0;
    private final Runnable aodIdleRunnable = this::enterAodDim;
    private final Runnable aodShiftRunnable = new Runnable() {
        @Override public void run() {
            if (!aodDimmed) return;
            applyAodShift();
            handler.postDelayed(this, 60000);
        }
    };

    // アプリ内アップデート
    private TextView updateStatus;
    private Button updateBtn;
    private Updater.Release pendingRelease;
    private File pendingInstallFile;
    private boolean updateChecking = false;
    private boolean autoCheckedThisLaunch = false;

    // 再生中の進行バーを滑らかに進めるフレームコールバック
    private boolean frameLoopOn = false;
    private final Choreographer.FrameCallback frameCb =
            new Choreographer.FrameCallback() {
                @Override public void doFrame(long frameTimeNanos) {
                    if (!frameLoopOn) return;
                    updateProgress();
                    Choreographer.getInstance().postFrameCallback(this);
                }
            };

    // 傾きスペキュラ＋シェイク検知（表示中のみ登録）
    private SensorManager sensorManager;
    private Sensor accelSensor;
    private boolean sensorRegistered = false;
    private float tiltSmoothX = 0f, tiltSmoothY = 0f;
    private long lastShakeMs = 0L;
    private int shakePeaks = 0;
    private long shakeWindowStartMs = 0L;
    private final SensorEventListener accelListener = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent e) {
            if (e.values == null || e.values.length < 3) return;
            float ax = e.values[0], ay = e.values[1], az = e.values[2];
            // 傾き: 重力方向からスペキュラ移動量を作る（ローパス＋閾値）
            float tx = Math.max(-1f, Math.min(1f, -ax / 6f));
            float ty = Math.max(-1f, Math.min(1f, (ay - 6f) / 6f));
            tiltSmoothX += (tx - tiltSmoothX) * 0.15f;
            tiltSmoothY += (ty - tiltSmoothY) * 0.15f;
            if (Math.abs(tiltSmoothX - Glass.tiltX) > 0.03f
                    || Math.abs(tiltSmoothY - Glass.tiltY) > 0.03f) {
                Glass.tiltX = tiltSmoothX;
                Glass.tiltY = tiltSmoothY;
                if (transportRow != null) transportRow.invalidate();
                if (gearBtn != null) gearBtn.invalidate();
                if (volDownBtn != null) volDownBtn.invalidate();
                if (volUpBtn != null) volUpBtn.invalidate();
            }
            // シェイクで次の曲（設定ON時のみ。強い振りを短時間に2回で発火）
            if (Prefs.shakeNext(MainActivity.this) && playing && !aodDimmed
                    && (sheet == null || sheet.getVisibility() != View.VISIBLE)) {
                double g = Math.sqrt(ax * ax + ay * ay + az * az) / 9.81;
                long now = SystemClock.uptimeMillis();
                if (g > 2.4) {
                    if (now - shakeWindowStartMs > 900) {
                        shakeWindowStartMs = now;
                        shakePeaks = 0;
                    }
                    shakePeaks++;
                    if (shakePeaks >= 2 && now - lastShakeMs > 2500) {
                        lastShakeMs = now;
                        shakePeaks = 0;
                        haptic(playBtn);
                        cmd(2);
                        islandEvent("シェイクで次の曲");
                    }
                }
            }
        }
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    private void registerAccel() {
        if (sensorRegistered || aodDimmed) return;
        try {
            if (sensorManager == null) {
                sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
            }
            if (sensorManager == null) return;
            if (accelSensor == null) {
                accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            }
            if (accelSensor != null) {
                // 10Hz相当。表示中のみ・減光で解除して電池配慮
                sensorManager.registerListener(accelListener, accelSensor, 100_000);
                sensorRegistered = true;
            }
        } catch (Exception ignored) {}
    }

    private void unregisterAccel() {
        if (!sensorRegistered) return;
        try {
            if (sensorManager != null) sensorManager.unregisterListener(accelListener);
        } catch (Exception ignored) {}
        sensorRegistered = false;
        Glass.tiltX = 0f;
        Glass.tiltY = 0f;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            if (controller == null) refreshController();
            else maybeSwitchToPlaying();
            updateProgress();
            // アイランド表示モードに関係なく左側ステータスバーを判定
            ShizukuHelper.setLeftStatusHiddenWhilePlaying(MainActivity.this,
                    MediaSessions.hasLiveTrackSession(MainActivity.this, controller)
                            && Prefs.hideLeftStatusWhilePlaying(MainActivity.this));
            updateVolLabel();
            updateClock();
            updateSleepLabel();
            maybeSleepFade();
            if (aodDimmed) updateAodOverlay();
            handler.postDelayed(this, 1000);
        }
    };

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata m) { showMetadata(m); }
        @Override public void onPlaybackStateChanged(PlaybackState s) { showState(s); }
        @Override public void onSessionDestroyed() { refreshController(); }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override public void onActiveSessionsChanged(List<MediaController> list) {
                    refreshController();
                }
            };

    /**
     * エッジツーエッジ表示。カバー画面下部のジェスチャーバー領域まで
     * 背景（ジャケット＋スクリム）を伸ばし、白い帯をなくす。
     * システムバーは透明化して没入表示（スワイプで一時表示）にし、
     * 操作部はインセット分だけ避けてタップ可能に保つ。
     */
    private void applyEdgeToEdge() {
        Window w = getWindow();
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.BLACK));
        w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            w.setStatusBarContrastEnforced(false);
            w.setNavigationBarContrastEnforced(false);
        }
        WindowManager.LayoutParams attrs = w.getAttributes();
        if (Build.VERSION.SDK_INT >= 30) {
            attrs.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } else if (Build.VERSION.SDK_INT >= 28) {
            attrs.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        w.setAttributes(attrs);
        View decor = w.getDecorView();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController c = decor.getWindowInsetsController();
            if (c != null) {
                c.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.systemBars());
            }
        } else {
            decor.setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyEdgeToEdge();
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        applyEdgeToEdge();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
        audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        // 機種モード: 新規インストール時だけ初回選択を出す。
        // 既存ユーザーのアップデートでは従来レイアウトのまま（設定で変更可）。
        boolean firstLaunchSelection = false;
        if (Prefs.deviceMode(this) < 0) {
            if (!Prefs.hasAnyPrefs(this) || Prefs.modeSelectionPending(this)) {
                Prefs.setModeSelectionPending(this);
                firstLaunchSelection = true;
            } else {
                Prefs.setDeviceMode(this, Prefs.MODE_FLIP567);
            }
        }
        compactMode = Prefs.deviceMode(this) == Prefs.MODE_FLIP4;
        // Shizukuのbinder受信・許可結果を監視し、設定表示を即時更新
        ShizukuHelper.init(msg -> runOnUiThread(() -> {
            if (msg != null) toast(msg);
            applyAppearance();
            if (sheet != null && sheet.getVisibility() == View.VISIBLE) {
                rebuildSettingsKeepingScroll();
            }
        }));
        buildUi();
        applyAppearance();
        if (firstLaunchSelection) {
            // レイアウト確定後に出す（画面サイズからおすすめを判定するため）
            root.post(this::showModeSelection);
        }
    }

    private int dp(float v) { return Appearance.dp(this, v); }

    // ---------- UI構築 ----------
    private TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        bgView = new ImageView(this);
        bgView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(bgView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        dimView = new View(this);
        root.addView(dimView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        content = new LinearLayout(this);
        content.setClipChildren(false);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 上段: 時計＋歯車
        topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        sourceLabel = tv("このデバイス", 13, 0xE6FFFFFF, false);
        sourceLabel.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        sourceLabel.setSingleLine(true);
        sourceLabel.setEllipsize(TextUtils.TruncateAt.END);
        sourceLabel.setLetterSpacing(0.06f);
        sourceLabel.setShadowLayer(dp(4), 0, dp(1), 0x66000000);
        topRow.addView(sourceLabel, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        sleepLabel = tv("", 11, 0xCCFFFFFF, false);
        sleepLabel.setFontFeatureSettings("tnum");
        sleepLabel.setShadowLayer(dp(4), 0, dp(1), 0x66000000);
        sleepLabel.setVisibility(View.GONE);
        topRow.addView(sleepLabel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        clock = tv("", 15, Color.WHITE, true);
        clock.setGravity(Gravity.CENTER);
        clock.setLetterSpacing(0.04f);
        clock.setFontFeatureSettings("tnum");
        clock.setShadowLayer(dp(4), 0, dp(1), 0x66000000);
        topRow.addView(clock, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        lyricsBtn = new GlassButton(this);
        lyricsBtn.setText("歌詞");
        lyricsBtn.setTextSize(13);
        lyricsBtn.setContentDescription("歌詞を開く");
        lyricsBtn.setOnClickListener(v -> { pop(lyricsBtn, 0.9f); openLyrics(); });
        lyricsBtn.setVisibility(View.GONE);
        topRow.addView(lyricsBtn, new LinearLayout.LayoutParams(dp(64), dp(34)));
        gearBtn = new GlassButton(this);
        gearBtn.setText("設定");
        gearBtn.setTextSize(13);
        gearBtn.setContentDescription("設定");
        gearBtn.setOnClickListener(v -> { pop(gearBtn, 0.9f); toggleSheet(); });
        topRow.addView(gearBtn, new LinearLayout.LayoutParams(dp(72), dp(34)));
        content.addView(topRow);

        // ジャケットは背景に全面表示するので、ここは余白（ステータス表示場所）
        artWrap = new FrameLayout(this);
        artWrap.setClipChildren(false);
        LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        content.addView(artWrap, wrapLp);
        setupGestures();

        title = tv("再生中の曲なし", 27, Color.WHITE, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        title.setMarqueeRepeatLimit(-1);
        title.setSelected(true);
        title.setLetterSpacing(-0.01f);
        title.setShadowLayer(dp(6), 0, dp(2), 0x80000000);
        title.setOnLongClickListener(v -> { shareNowPlaying(); return true; });
        content.addView(title);

        artist = tv("", 15, 0xE6FFFFFF, false);
        artist.setSingleLine(true);
        artist.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        artist.setMarqueeRepeatLimit(-1);
        artist.setSelected(true);
        artist.setLetterSpacing(0.05f);
        artist.setShadowLayer(dp(4), 0, dp(1), 0x66000000);
        content.addView(artist);

        // オーディオビジュアライザー（進行バーの上）
        visualizer = new VisualizerView(this);
        visualizer.setLevelListener(level -> {
            int style = Prefs.vizStyle(this);
            boolean glow = Prefs.vizEnabled(this) && style != 0 && !compactMode;
            playBtn.setGlowLevel(glow ? level : 0f);
            if (island != null) island.setLevel(level);
        });
        LinearLayout.LayoutParams vizLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(34));
        vizLp.setMargins(0, dp(6), 0, 0);
        content.addView(visualizer, vizLp);

        // 進捗バー＋時間
        seekBox = new LinearLayout(this);
        seekBox.setOrientation(LinearLayout.VERTICAL);
        progress = new WaveProgressView(this);
        progress.setListener(new WaveProgressView.Listener() {
            @Override public void onScrub(float f) {
                seeking = true;
                if (durationMs > 0) elapsed.setText(fmt((long) (durationMs * f)));
            }
            @Override public void onSeek(float f) {
                seeking = false;
                if (controller == null || durationMs <= 0) return;
                PlaybackState st = controller.getPlaybackState();
                if (st != null && (st.getActions() & PlaybackState.ACTION_SEEK_TO) != 0) {
                    controller.getTransportControls().seekTo((long) (durationMs * f));
                } else {
                    toast("このアプリはシークに対応していません");
                    updateProgress();
                }
            }
            @Override public void onCancel() {
                seeking = false;
                updateProgress();
            }
        });
        seekBox.addView(progress, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46)));
        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        elapsed = tv("0:00", 12, 0xB3FFFFFF, false);
        elapsed.setGravity(Gravity.LEFT);
        elapsed.setFontFeatureSettings("tnum");
        total = tv("0:00", 12, 0xB3FFFFFF, false);
        total.setGravity(Gravity.RIGHT);
        total.setFontFeatureSettings("tnum");
        timeRow.addView(elapsed, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        timeRow.addView(total, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        timeRow.setPadding(dp(4), 0, dp(4), 0);
        seekBox.addView(timeRow);
        content.addView(seekBox);

        // 状態メッセージ＋アクションボタン（アート上のオーバーレイ。
        // カバー画面で下段コントロールを押し下げて見切れさせないため）
        LinearLayout statusBox = new LinearLayout(this);
        statusBox.setOrientation(LinearLayout.VERTICAL);
        statusBox.setPadding(dp(12), dp(8), dp(12), dp(10));
        statusBox.setBackground(Appearance.rounded(0xD914141C, dp(18)));
        status = tv("", 14, 0xFFFFC85A, false);
        status.setMaxLines(3);
        status.setEllipsize(TextUtils.TruncateAt.END);
        statusBox.addView(status);
        actionBtn = new LiquidTextButton(this);
        actionBtn.setTextSize(16);
        actionBtn.setAllCaps(false);
        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        actLp.setMargins(0, dp(6), 0, 0);
        statusBox.addView(actionBtn, actLp);
        statusBox.setVisibility(View.GONE);
        FrameLayout.LayoutParams sbLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        sbLp.setMargins(dp(10), 0, dp(10), dp(10));
        artWrap.addView(statusBox, sbLp);
        this.statusBox = statusBox;

        // トランスポート
        transportRow = new LiquidCapsuleLayout(this);
        transportRow.setClipChildren(false);
        transportRow.setClipToPadding(false);
        transportRow.setOrientation(LinearLayout.HORIZONTAL);
        transportRow.setGravity(Gravity.CENTER);
        shuffleBtn = new TransportButton(this, 3, "シャッフル");
        shuffleBtn.setOnClickListener(v -> onShuffle());
        prevBtn = new TransportButton(this, 0, "前の曲");
        prevBtn.setOnClickListener(v -> cmd(0));
        playBtn = new TransportButton(this, 1, "再生");
        playBtn.setOnClickListener(v -> cmd(1));
        nextBtn = new TransportButton(this, 2, "次の曲");
        nextBtn.setOnClickListener(v -> cmd(2));
        plusBtn = new TransportButton(this, 4, "ライブラリに追加");
        plusBtn.setOnClickListener(v -> onPlus());
        transportRow.addView(shuffleBtn, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 0.8f));
        transportRow.addView(prevBtn, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        transportRow.addView(playBtn, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1.3f));
        transportRow.addView(nextBtn, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        transportRow.addView(plusBtn, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 0.8f));
        content.addView(transportRow);

        // 音量
        volumeRow = new LinearLayout(this);
        volumeRow.setOrientation(LinearLayout.HORIZONTAL);
        volumeRow.setGravity(Gravity.CENTER_VERTICAL);
        volDownBtn = pillButton("−", v -> volume(false));
        volDownBtn.setContentDescription("音量を下げる");
        volUpBtn = pillButton("＋", v -> volume(true));
        volUpBtn.setContentDescription("音量を上げる");
        volLabel = tv("", 13, 0xCCFFFFFF, false);
        volLabel.setFontFeatureSettings("tnum");
        volumeRow.addView(volDownBtn, new LinearLayout.LayoutParams(0, dp(32), 1f));
        volumeRow.addView(volLabel, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1.1f));
        volumeRow.addView(volUpBtn, new LinearLayout.LayoutParams(0, dp(32), 1f));
        LinearLayout.LayoutParams volLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        volLp.setMargins(0, dp(4), 0, 0);
        content.addView(volumeRow, volLp);

        // 独自音量オーバーレイ（右端の縦ピル。タッチ透過、自動で消える）
        volumeOverlay = new VolumeOverlayView(this);
        volumeOverlay.setVisibility(View.GONE);
        volumeOverlay.setAlpha(0f);
        FrameLayout.LayoutParams voLp = new FrameLayout.LayoutParams(
                dp(52), dp(220), Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        voLp.setMargins(0, 0, dp(10), 0);
        root.addView(volumeOverlay, voLp);

        // ダイナミックアイランド風ピル（アプリ内表示。上部中央に浮かぶ）
        island = new IslandView(this);
        island.setListener(new IslandView.Listener() {
            @Override public void onPrev() { cmd(0); }
            @Override public void onPlayPause() { cmd(1); }
            @Override public void onNext() { cmd(2); }
            @Override public void onOpenApp() { /* 既にアプリ内 */ }
            @Override public boolean onOutput() {
                if (Build.VERSION.SDK_INT < 30) return false;
                try {
                    startActivity(new Intent(
                            "android.settings.panel.action.MEDIA_OUTPUT"));
                    return true;
                } catch (Exception e) { return false; }
            }
            @Override public void onInteract() {
                handler.removeCallbacks(collapseIslandRunnable);
                handler.postDelayed(collapseIslandRunnable, 3200);
            }
            @Override public void onSeek(long positionMs) {
                if (controller == null) refreshController();
                try {
                    if (controller != null) {
                        controller.getTransportControls()
                                .seekTo(positionMs);
                    }
                } catch (Exception ignored) {}
                handler.postDelayed(
                        MainActivity.this::updateProgress, 250L);
            }
        });
        FrameLayout.LayoutParams islLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        islLp.setMargins(0, dp(8), 0, 0);
        root.addView(island, islLp);
        applyIslandLayout();

        // 常時オン風モードの減光スクリム（タッチは透過）
        aodDim = new View(this);
        aodDim.setBackgroundColor(0xB3000000);
        aodDim.setVisibility(View.GONE);
        aodDim.setClickable(false);
        aodDim.setFocusable(false);
        root.addView(aodDim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        // 常時オン風の減光中だけ出す大型時計＋バッテリー＋曲名
        aodOverlay = new LinearLayout(this);
        aodOverlay.setOrientation(LinearLayout.VERTICAL);
        aodOverlay.setGravity(Gravity.CENTER);
        aodOverlay.setVisibility(View.GONE);
        aodOverlay.setClickable(false);
        aodClock = tv("", 64, 0xE6FFFFFF, false);
        aodClock.setTypeface(android.graphics.Typeface.create(
                "sans-serif-light", android.graphics.Typeface.NORMAL));
        aodClock.setFontFeatureSettings("tnum");
        aodOverlay.addView(aodClock);
        aodSub = tv("", 14, 0x99FFFFFF, false);
        aodSub.setSingleLine(true);
        aodSub.setEllipsize(TextUtils.TruncateAt.END);
        aodSub.setPadding(dp(24), dp(2), dp(24), 0);
        aodOverlay.addView(aodSub);
        root.addView(aodOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        buildSheet();
        buildLyricsSheet();
        // 初回機種モード選択（最前面。内容は showModeSelection で構築）
        modeOverlay = new FrameLayout(this);
        modeOverlay.setVisibility(View.GONE);
        modeOverlay.setClickable(true);
        root.addView(modeOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);

        // ウィンドウサイズでカバー画面判定＋余白調整
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
            int w = r - l, h = b - t;
            if (w > 0 && h > 0) { applyWindowShape(w, h); updateBgMatrix(); }
        });
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars()
                                | WindowInsets.Type.displayCutout());
                insetL = bars.left; insetT = bars.top;
                insetR = bars.right; insetB = bars.bottom;
            } else {
                insetL = insets.getSystemWindowInsetLeft();
                insetT = insets.getSystemWindowInsetTop();
                insetR = insets.getSystemWindowInsetRight();
                insetB = insets.getSystemWindowInsetBottom();
            }
            if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                android.view.DisplayCutout cut = insets.getDisplayCutout();
                // インカメ位置を再検出して自動配置へ反映する
                // （回転・折りたたみで古い座標を使い回さない）
                if (island != null && Prefs.islandAutoPos(this)) {
                    island.post(this::applyIslandLayout);
                }
                insetL = Math.max(insetL, cut.getSafeInsetLeft());
                insetT = Math.max(insetT, cut.getSafeInsetTop());
                insetR = Math.max(insetR, cut.getSafeInsetRight());
                insetB = Math.max(insetB, cut.getSafeInsetBottom());
            }
            if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
            return insets;
        });
        updateVolLabel();
        updateClock();
    }

    private GlassButton pillButton(String label, View.OnClickListener l) {
        GlassButton btn = new GlassButton(this);
        btn.setText(label);
        btn.setTextSize(20);
        btn.setTextColor(Color.WHITE);
        btn.setOnClickListener(l);
        return btn;
    }

    /**
     * カバー画面（720x748・ほぼ正方形の小窓）判定と余白調整。
     * Flip6のカバー画面は右下にカメラ部があり表示が欠けるため、
     * 下段コントロール（トランスポート／音量）は右に余白を入れて
     * カメラ領域に掛からないようにする。
     */
    private void applyWindowShape(int w, int h) {
        lastW = w; lastH = h;
        Displays.noteOwnWindow(w, h);
        float ratio = (float) w / (float) h;
        // 判定しきい値は実験的機能の手動調整（既定は従来のFlip6向け値）
        boolean cover = w <= dp(Prefs.coverMaxWidthDp(this))
                && ratio > Prefs.coverRatioMinPct(this) / 100f
                && ratio < Prefs.coverRatioMaxPct(this) / 100f;
        if (cover != coverMode) {
            coverMode = cover;
            // カバー画面ではアイランドが出ない分、上部の空きに
            // タイトル／アーティストを大きく置く（メイン画面は従来配置）
            applyTitlePlacement();
            applyAppearance();
        }
        int side = compactMode ? dp(10)
                : (cover ? dp(Prefs.coverSidePadDp(this))
                        : (w > dp(560) ? dp(56) : dp(20)));
        // エッジツーエッジ: 背景は画面最下部まで伸ばし、操作部だけ
        // ジェスチャーハンドルに被らないようインセット分（上限付き）避ける。
        // 増えた高さは artWrap（weight=1）が吸収し、下段が下がって余白が増える。
        int top = (compactMode ? dp(4)
                : (cover ? dp(Prefs.coverTopPadDp(this)) : dp(14)))
                + Math.min(insetT, dp(28));
        int bottom = (compactMode ? dp(8)
                : (cover ? dp(Prefs.coverBottomPadDp(this)) : dp(20)))
                + Math.min(insetB, compactMode ? dp(20) : dp(28));
        int left = side + insetL;
        int right = side + insetR;
        if (content.getPaddingLeft() != left || content.getPaddingTop() != top
                || content.getPaddingRight() != right
                || content.getPaddingBottom() != bottom) {
            content.setPadding(left, top, right, bottom);
        }
        int camInset = (cover && !compactMode)
                ? dp(Prefs.cameraInsetDp(this)) : 0;
        if (transportRow.getPaddingRight() != camInset) {
            transportRow.setPadding(0, 0, camInset, 0);
            volumeRow.setPadding(0, 0, camInset, 0);
        }
        // 設定シートも右下カメラ部と下部ジェスチャー領域を避ける
        if (sheetContent != null) {
            int sheetRight = dp(18) + camInset;
            int sheetBottom = dp(20) + Math.min(insetB, dp(28));
            if (sheetContent.getPaddingRight() != sheetRight
                    || sheetContent.getPaddingBottom() != sheetBottom) {
                sheetContent.setPadding(dp(18), dp(4), sheetRight, sheetBottom);
            }
        }
        if (compactMode) applyCompactSizing(w, h);
    }

    /**
     * タイトル／アーティスト帯の配置。
     * カバー画面（コンパクト以外）ではアイランドが表示されないため、
     * 空いた上部（時計行の直下）にタイトルとアーティストを大きく置く。
     * メイン画面とコンパクトモードでは従来どおりジャケット余白の下に置く。
     * ビュー自体を移動するので、曲名更新・長押し共有・ウェル表示はそのまま効く。
     */
    private void applyTitlePlacement() {
        if (content == null || title == null || artist == null
                || artWrap == null || topRow == null) return;
        boolean wantTop = coverMode && !compactMode;
        if (wantTop != titleAtTop) {
            titleAtTop = wantTop;
            content.removeView(title);
            content.removeView(artist);
            int insertAt = wantTop
                    ? content.indexOfChild(topRow) + 1
                    : content.indexOfChild(artWrap) + 1;
            if (insertAt < 0) insertAt = content.getChildCount();
            content.addView(artist, insertAt);
            content.addView(title, insertAt);
        }
        // カバー画面では上部の空きに小さく収め、ジャケットを見せる
        float[] titleSp = {22f, 27f, 32f};
        float base = titleSp[Math.max(0, Math.min(2, Prefs.titleSize(this)))];
        if (wantTop) {
            float[] coverTitleSp = {17f, 20f, 23f};
            title.setTextSize(coverTitleSp[
                    Math.max(0, Math.min(2, Prefs.titleSize(this)))]);
            artist.setTextSize(13f);
            title.setGravity(Gravity.CENTER);
            artist.setGravity(Gravity.CENTER);
        } else if (!compactMode) {
            title.setTextSize(base);
            artist.setTextSize(15f);
        }
    }

    /**
     * Flip4以前モード（512x260程度の横長・低背カバー画面）向けの
     * ウィンドウ高さ比例サイズ調整。dp固定だと収まらないためpxで決める。
     */
    private void applyCompactSizing(int w, int h) {
        if (w <= 0 || h <= 0) return;
        // トランスポートは画面高さの約40%（大きなタップ領域を確保）
        LinearLayout.LayoutParams tLp =
                (LinearLayout.LayoutParams) transportRow.getLayoutParams();
        if (tLp != null) {
            tLp.height = Math.max(dp(44), (int) (h * 0.40f));
            tLp.setMargins(0, (int) (h * 0.015f), 0, 0);
            transportRow.setLayoutParams(tLp);
        }
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                Math.max(dp(13), h * 0.115f));
        // 進行バーは細く、時間表示も小さく
        LinearLayout.LayoutParams pLp =
                (LinearLayout.LayoutParams) progress.getLayoutParams();
        if (pLp != null) {
            pLp.height = Math.max(dp(18), (int) (h * 0.13f));
            progress.setLayoutParams(pLp);
        }
        elapsed.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.max(dp(9), h * 0.062f));
        total.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.max(dp(9), h * 0.062f));
        // 設定ボタンは小さく右上に
        LinearLayout.LayoutParams gLp =
                (LinearLayout.LayoutParams) gearBtn.getLayoutParams();
        if (gLp != null) {
            gLp.width = dp(52);
            gLp.height = Math.max(dp(24), (int) (h * 0.13f));
            gearBtn.setLayoutParams(gLp);
        }
        gearBtn.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.max(dp(10), h * 0.062f));
        LinearLayout.LayoutParams lLp =
                (LinearLayout.LayoutParams) lyricsBtn.getLayoutParams();
        if (lLp != null) {
            lLp.width = dp(52);
            lLp.height = Math.max(dp(24), (int) (h * 0.13f));
            lyricsBtn.setLayoutParams(lLp);
        }
        lyricsBtn.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                Math.max(dp(10), h * 0.062f));
        // 状態メッセージのボタンも低背に
        LinearLayout.LayoutParams aLp =
                (LinearLayout.LayoutParams) actionBtn.getLayoutParams();
        if (aLp != null) {
            aLp.height = Math.max(dp(30), (int) (h * 0.16f));
            actionBtn.setLayoutParams(aLp);
        }
        status.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.max(dp(10), h * 0.065f));
    }

    // ---------- 初回機種モード選択 ----------
    /** 型番と画面形状からおすすめモードを推定する。 */
    private int suggestedMode() {
        String model = Build.MODEL != null ? Build.MODEL.toUpperCase(Locale.ROOT) : "";
        // Flip4=SM-F721 / Flip3=SM-F711 / 初代Flip=SM-F700系
        if (model.contains("F721") || model.contains("F711") || model.contains("F700")) {
            return Prefs.MODE_FLIP4;
        }
        if (model.contains("F731") || model.contains("F741") || model.contains("F761")) {
            return Prefs.MODE_FLIP567;
        }
        int w = lastW > 0 ? lastW : getResources().getDisplayMetrics().widthPixels;
        int h = lastH > 0 ? lastH : getResources().getDisplayMetrics().heightPixels;
        // 横長で背の低い小窓（512x260程度）ならFlip4以前のカバー画面
        if (h > 0 && (float) w / (float) h > 1.4f && h <= dp(360)) {
            return Prefs.MODE_FLIP4;
        }
        return Prefs.MODE_FLIP567;
    }

    private void showModeSelection() {
        if (Prefs.deviceMode(this) >= 0) return;
        modeSelection = suggestedMode();
        buildModeOverlay();
        modeOverlay.setVisibility(View.VISIBLE);
    }

    private void buildModeOverlay() {
        modeOverlay.removeAllViews();
        int accent = Appearance.accent(this);
        boolean small = lastH > 0 && lastH <= dp(360);
        modeOverlay.setBackgroundColor(0xF2050508);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), small ? dp(8) : dp(20), dp(18), dp(14));
        modeOverlay.addView(panel, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        TextView heading = tv("お使いの機種を選んでください", small ? 16 : 20, Color.WHITE, true);
        heading.setGravity(Gravity.LEFT);
        panel.addView(heading);
        TextView sub = tv("画面サイズに合ったレイアウトで表示します。あとから設定で変更できます。",
                small ? 11 : 13, 0xB3FFFFFF, false);
        sub.setGravity(Gravity.LEFT);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.setMargins(0, dp(4), 0, dp(10));
        panel.addView(sub, subLp);

        ScrollView scroll = new ScrollView(this);
        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(options);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        String[][] defs = {
                {"Galaxy Z Flip5 / 6 / 7", "カバー画面が大きい機種（通常レイアウト）"},
                {"Galaxy Z Flip4 以前", "カバー画面が小さい機種（1.9インチ・コンパクトレイアウト）"},
                {"その他のAndroid", "メイン画面で使う（通常レイアウト）"},
        };
        for (int i = 0; i < defs.length; i++) {
            final int idx = i;
            boolean sel = modeSelection == idx;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(14), small ? dp(7) : dp(12), dp(14), small ? dp(7) : dp(12));
            GradientDrawable cardBg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    sel ? new int[]{0x40FFFFFF, 0x1AFFFFFF}
                            : new int[]{0x26FFFFFF, 0x0FFFFFFF});
            cardBg.setCornerRadius(dp(16));
            cardBg.setStroke(sel ? dp(2) : Math.max(1, dp(1)),
                    sel ? accent : 0x59FFFFFF);
            card.setBackground(cardBg);
            TextView t = tv((sel ? "● " : "○ ") + defs[i][0],
                    small ? 14 : 16, Color.WHITE, true);
            t.setGravity(Gravity.LEFT);
            card.addView(t);
            TextView d = tv(defs[i][1], small ? 11 : 12, 0xB3FFFFFF, false);
            d.setGravity(Gravity.LEFT);
            card.addView(d);
            card.setOnClickListener(v -> {
                modeSelection = idx;
                buildModeOverlay();
            });
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            cLp.setMargins(0, 0, 0, dp(8));
            options.addView(card, cLp);
        }

        LiquidTextButton confirm = new LiquidTextButton(this);
        confirm.setText("このモードで始める");
        confirm.setTextSize(small ? 14 : 16);
        confirm.setAllCaps(false);
        confirm.setTextColor(Color.WHITE);
        confirm.setLiquidStyle(Prefs.btnStyle(this), glassBackdrop, accent, true);
        confirm.setOnClickListener(v -> {
            Prefs.setDeviceMode(this, modeSelection);
            compactMode = modeSelection == Prefs.MODE_FLIP4;
            applyAppearance();
            if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
            resetAodIdleTimer();
            // 新規インストールは続けて初回セットアップウィザードへ
            if (!Prefs.wizardDone(this)) {
                startWizard(0);
            } else {
                modeOverlay.setVisibility(View.GONE);
            }
        });
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, small ? dp(38) : dp(50));
        bLp.setMargins(0, dp(6), 0, 0);
        panel.addView(confirm, bLp);
    }


    // ---------- 初回セットアップウィザード ----------
    private int wizardStep = 0;
    private ScrollView wizardScroll;

    /** 新規インストール時に権限・初期設定を順番に案内する（全てスキップ可）。 */
    private void startWizard(int step) {
        wizardStep = step;
        buildWizardStep();
        modeOverlay.setVisibility(View.VISIBLE);
        if (root != null) root.bringChildToFront(modeOverlay);
    }

    private void buildWizardStep() {
        modeOverlay.removeAllViews();
        int accent = Appearance.accent(this);
        boolean small = lastH > 0 && lastH <= dp(360);
        modeOverlay.setBackgroundColor(0xF2050508);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), small ? dp(8) : dp(20), dp(18), dp(14));
        modeOverlay.addView(panel, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        String[] titles = {
                "1. 通知アクセスを許可",
                "2. 制限付き設定の許可（必要な場合）",
                "3. Shizuku連携（任意・Good Lockの代替）",
                "4. カバー画面で開く方法（Good Lock）",
                "5. 自動表示と重ねて表示",
                "6. ダイナミックアイランド風表示",
                "7. ビジュアライザーの音の取り方",
                "8. テーマを選ぶ",
                "9. 見た目のオプション全部",
                "10. 表示・歌詞・ビジュアライザー",
                "11. 操作・常時オン・スリープ",
                "12. アイランド・自動表示の詳細",
                "13. 実験的機能（他の折りたたみスマホ）",
                "セットアップ完了",
        };
        String[] descs = {
                "再生中の曲を読み取るために必要です。設定画面で FlipMusic JP をONにしてください。",
                "通知アクセスがグレーアウトしている場合は、設定 → アプリ → FlipMusic JP → 右上メニュー →「制限付き設定を許可」を先に行ってください。",
                "Shizukuがあれば、権限の一括付与やマイク不要の実音声に加えて、カバー画面への直接起動と自動表示でGood Lockなしの運用を試せます。ただし端末再起動のたびにShizukuの再開が必要で、One UIの制限でカバー画面に出ない場合もあります（実機・機種依存）。無くても基本機能は使えます。",
                "カバー画面のホームから手動で開く／ウィジェットとして置くには Good Lock → MultiStar → I ♡ Galaxy Foldable → カバーランチャーウィジェットで FlipMusic JP を選んでください（One UI 9以前）。Shizuku＋自動表示で足りる場合はこのステップはスキップできます。手動起動もしたい場合はGood Lockが確実です。",
                "閉じた状態でカバー画面を点けたら自動で表示できます。「他のアプリの上に表示」許可が必要です。Shizuku許可済みならシェル権限でカバー画面へ直接起動を試みます（Good Lockなし運用の要です）。",
                "他アプリ使用中に上部へ黒いピルを表示できます。常時表示には重ねて表示の許可が必要です。",
                "既定はシミュレーションです。実音声に反応させたい場合は Shizuku（マイク不要）かマイク許可を選べます。あとから設定でも変えられます。",
                "見た目のテーマを選んでください。次の画面から、設定にあるオプションを全部まとめて選べます。",
                "アクセントカラー、背景、ボタンの質感・形・サイズ、曲名の大きさ、進行バーをまとめて選べます。全部スキップしても既定のまま使えます。",
                "表示項目、歌詞ボタン、ビジュアライザーの形と個人調整、時計の表示をまとめて選べます。",
                "ジェスチャー、触覚、常時オン風モード、スリープタイマー、シェイクで次の曲などをまとめて選べます。",
                "アイランドの詳細（出す場所・位置・サイズ）と自動表示の詳細をまとめて選べます。",
                "Galaxy Z Flip以外の折りたたみスマホ向けの実験的な設定です（実機未確認）。Flipの人は既定のまま次へ進んでください。",
                "おつかれさまでした。設定はあとからいつでも変更できます。初回セットアップは設定から再実行もできます。",
        };
        int total = titles.length;
        TextView prog = tv("初回セットアップ  " + (wizardStep + 1) + " / " + total,
                12, 0x99FFFFFF, false);
        prog.setGravity(Gravity.LEFT);
        panel.addView(prog);
        TextView heading = tv(titles[wizardStep], small ? 16 : 20, Color.WHITE, true);
        heading.setGravity(Gravity.LEFT);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        hLp.setMargins(0, dp(6), 0, dp(6));
        panel.addView(heading, hLp);
        TextView desc = tv(descs[wizardStep], small ? 12 : 14, 0xD9FFFFFF, false);
        desc.setGravity(Gravity.LEFT);
        panel.addView(desc);

        // 状態表示
        String state = "";
        if (wizardStep == 0) state = hasListenerPermission()
                ? "現在の状態: 許可済み ✓" : "現在の状態: 未許可";
        else if (wizardStep == 4) state = "自動表示: "
                + (Prefs.autoShow(this) ? "ON" : "OFF")
                + " / 重ねて表示: " + (canDrawOverlays() ? "許可済み ✓" : "未許可");
        else if (wizardStep == 2) state = ShizukuHelper.isGranted(this)
                ? "現在の状態: Shizuku許可済み ✓" : "現在の状態: 未許可（任意）";
        if (!state.isEmpty()) {
            TextView st = tv(state, 13, accent, true);
            st.setGravity(Gravity.LEFT);
            LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            stLp.setMargins(0, dp(10), 0, 0);
            panel.addView(st, stLp);
        }

        ScrollView scroll = new ScrollView(this);
        wizardScroll = scroll;
        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.VERTICAL);
        options.setPadding(0, 0, 0, dp(12));
        scroll.addView(options);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // ステップごとのアクション/選択肢
        if (wizardStep == 0) {
            addWizardAction(options, "通知アクセス設定を開く", () -> {
                try {
                    startActivity(new Intent(
                            Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } catch (Exception e) { toast("設定を開けませんでした"); }
            });
        } else if (wizardStep == 3) {
            addWizardAction(options, "Good Lockを開く（入っている場合）", () -> {
                try {
                    Intent i = getPackageManager()
                            .getLaunchIntentForPackage("com.samsung.android.goodlock");
                    if (i != null) startActivity(i);
                    else toast("Good Lockが見つかりません。Galaxy Storeから入れてください");
                } catch (Exception e) { toast("開けませんでした"); }
            });
        } else if (wizardStep == 4) {
            addWizardAction(options, "自動表示をONにする", () -> {
                onAutoShowToggled(true);
                buildWizardStep();
            });
            addWizardAction(options, "「他のアプリの上に表示」を許可する",
                    this::openOverlaySettings);
        } else if (wizardStep == 5) {
            String[] names = {"オフ", "アプリ内のみ", "常時表示（許可が必要）"};
            for (int i = 0; i < names.length; i++) {
                final int idx = i;
                addWizardChoice(options, names[i],
                        Prefs.islandMode(this) == idx, () -> {
                            Prefs.setIslandMode(this, idx);
                            if (idx == 2 && !canDrawOverlays()) {
                                openOverlaySettings();
                            }
                            applyAppearance();
                            buildWizardStep();
                        });
            }
            addToggle(options, "曲がある間だけアイランドを表示（一時停止中も表示）",
                    Prefs.islandOnlyPlaying(this), c -> {
                        Prefs.setIslandOnlyPlaying(this, c);
                        applyAppearance();
                        IslandController.refreshAll();
                    });
        } else if (wizardStep == 2) {
            addWizardAction(options, "Shizukuの許可を求める", () ->
                    ShizukuHelper.requestPermission(this,
                            msg -> runOnUiThread(this::buildWizardStep)));
            addWizardAction(options, "必要な権限をまとめて付与（Shizuku）", () -> {
                if (ShizukuHelper.isGranted(this)) {
                    ShizukuHelper.grantSetupPermissions(this,
                            msg -> runOnUiThread(() -> { toast(msg); buildWizardStep(); }));
                } else {
                    toast("先にShizukuの許可が必要です");
                }
            });
            addWizardAction(options, "カバー画面へ表示テスト（Shizuku）", () -> {
                if (ShizukuHelper.isGranted(this)) {
                    ShizukuHelper.launchOnCoverDisplay(this,
                            msg -> runOnUiThread(() -> toast(msg)));
                } else {
                    toast("先にShizukuの許可が必要です");
                }
            });
        } else if (wizardStep == 6) {
            String[] names = {"シミュレーション", "実音声（マイク）",
                    "Shizuku（マイク不要）"};
            for (int i = 0; i < names.length; i++) {
                final int idx = i;
                addWizardChoice(options, names[i],
                        Prefs.vizSource(this) == idx, () -> {
                            onVizSourceSelected(idx);
                            buildWizardStep();
                        });
            }
        } else if (wizardStep == 7) {
            for (int i = 0; i < Appearance.THEMES.length; i++) {
                final int idx = i;
                addWizardChoice(options, Appearance.THEMES[i].name,
                        Prefs.theme(this) == idx, () -> {
                            Prefs.setTheme(this, idx);
                            Prefs.setAccent(this, -1);
                            applyAppearance();
                            buildWizardStep();
                        });
            }
        } else if (wizardStep == 8) {
            buildWizardAppearanceOptions(options);
        } else if (wizardStep == 9) {
            buildWizardDisplayOptions(options);
        } else if (wizardStep == 10) {
            buildWizardOperationOptions(options);
        } else if (wizardStep == 11) {
            buildWizardIslandAutoOptions(options);
        } else if (wizardStep == 12) {
            buildWizardExperimentalOptions(options);
        }

        // 次へ / スキップ / 戻る
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        if (wizardStep > 0) {
            LiquidTextButton back = new LiquidTextButton(this);
            back.setText("戻る");
            back.setTextSize(14); back.setAllCaps(false);
            back.setTextColor(Color.WHITE);
            back.setLiquidStyle(Prefs.btnStyle(this), glassBackdrop, accent, false);
            back.setOnClickListener(v -> startWizard(wizardStep - 1));
            nav.addView(back, new LinearLayout.LayoutParams(0, dp(48), 1f));
        }
        LiquidTextButton next = new LiquidTextButton(this);
        boolean last = wizardStep >= total - 1;
        next.setText(last ? "はじめる" : "次へ（スキップ可）");
        next.setTextSize(15); next.setAllCaps(false);
        next.setTextColor(Color.WHITE);
        next.setLiquidStyle(Prefs.btnStyle(this), glassBackdrop, accent, true);
        next.setOnClickListener(v -> {
            if (last) {
                Prefs.setWizardDone(this);
                modeOverlay.setVisibility(View.GONE);
                applyAppearance();
                resetAodIdleTimer();
            } else {
                startWizard(wizardStep + 1);
            }
        });
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(0, dp(48), 2f);
        nLp.setMargins(dp(8), 0, 0, 0);
        nav.addView(next, nLp);
        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        navLp.setMargins(0, dp(10), 0, 0);
        panel.addView(nav, navLp);
    }

    private void addWizardAction(LinearLayout parent, String label, Runnable action) {
        LiquidTextButton b = new LiquidTextButton(this);
        b.setText(label);
        b.setTextSize(14); b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setLiquidStyle(Prefs.btnStyle(this), glassBackdrop,
                Appearance.accent(this), true);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        lp.setMargins(0, dp(10), 0, 0);
        parent.addView(b, lp);
    }

    private void addWizardChoice(LinearLayout parent, String label,
                                 boolean selected, Runnable action) {
        LiquidTextButton b = new LiquidTextButton(this);
        b.setText((selected ? "✓ " : "") + label);
        b.setTextSize(14); b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setLiquidStyle(Prefs.btnStyle(this), glassBackdrop,
                Appearance.accent(this), selected);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        lp.setMargins(0, dp(8), 0, 0);
        parent.addView(b, lp);
    }

    /** ウィザードのオプション画面をスクロール位置を保って再構築する。 */
    private void rebuildWizardKeepingScroll() {
        int y = wizardScroll != null ? wizardScroll.getScrollY() : 0;
        buildWizardStep();
        if (wizardScroll != null) wizardScroll.post(() -> wizardScroll.scrollTo(0, y));
    }

    private void wizardNote(LinearLayout parent, String text) {
        TextView t = tv(text, 11, 0xCCFFFFFF, false);
        t.setGravity(Gravity.LEFT);
        parent.addView(t);
    }

    /** 9. 見た目のオプション全部（機種モード・テーマ・色・背景・ボタン等）。 */
    private void buildWizardAppearanceOptions(LinearLayout options) {
        options.addView(sectionLabel("機種モード"));
        int curMode = Prefs.deviceMode(this);
        addChips(options, new String[]{"Flip5/6/7", "Flip4以前", "その他"},
                curMode < 0 ? 0 : curMode, idx -> {
                    Prefs.setDeviceMode(this, idx);
                    compactMode = idx == Prefs.MODE_FLIP4;
                    applyAppearance();
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                    rebuildWizardKeepingScroll();
                });
        options.addView(sectionLabel("テーマ"));
        String[] themeNames = new String[Appearance.THEMES.length];
        for (int i = 0; i < themeNames.length; i++) {
            themeNames[i] = Appearance.THEMES[i].name;
        }
        addChips(options, themeNames, Prefs.theme(this), idx -> {
            Prefs.setTheme(this, idx);
            Prefs.setAccent(this, -1);
            applyAppearance();
            rebuildWizardKeepingScroll();
        });
        options.addView(sectionLabel("アクセントカラー"));
        addToggle(options, "ジャケット連動カラー", Prefs.artAccent(this), c -> {
            Prefs.setArtAccent(this, c);
            applyAppearance();
            rebuildWizardKeepingScroll();
        });
        LinearLayout swRow = new LinearLayout(this);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setGravity(Gravity.CENTER);
        for (int i = 0; i < Appearance.ACCENTS.length; i++) {
            final int idx = i;
            FrameLayout cell = new FrameLayout(this);
            View dot = new View(this);
            boolean sel = Prefs.accent(this) == idx;
            dot.setBackground(Appearance.oval(Appearance.ACCENTS[i],
                    sel ? dp(3) : dp(1), sel ? Color.WHITE : 0x44FFFFFF));
            FrameLayout.LayoutParams dLp =
                    new FrameLayout.LayoutParams(dp(36), dp(36));
            dLp.gravity = Gravity.CENTER;
            cell.addView(dot, dLp);
            if (sel) {
                TextView check = tv("✓", 16, Color.WHITE, true);
                check.setShadowLayer(dp(2), 0, dp(1), 0xB3000000);
                cell.addView(check, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
            }
            cell.setContentDescription(Appearance.ACCENT_NAMES[i]);
            cell.setAlpha(Prefs.artAccent(this) ? 0.38f : 1f);
            cell.setOnClickListener(v -> {
                Prefs.setArtAccent(this, false);
                Prefs.setAccent(this, idx);
                applyAppearance();
                rebuildWizardKeepingScroll();
            });
            swRow.addView(cell, new LinearLayout.LayoutParams(0, dp(46), 1f));
        }
        options.addView(swRow);
        wizardNote(options, Prefs.artAccent(this)
                ? "曲のジャケットから色を自動で合わせます。下の色を選ぶと連動はOFFになります。"
                : "テーマ既定に戻すにはテーマを選び直してください。");
        options.addView(sectionLabel("背景"));
        addChips(options,
                new String[]{"ジャケット全面", "ジャケットぼかし", "グラデーション", "純黒"},
                bgChipIndex(), idx -> {
                    int[] styles = {3, 2, 1, 0};
                    Prefs.setBgStyle(this, styles[idx]);
                    applyAppearance();
                    rebuildWizardKeepingScroll();
                });
        options.addView(sectionLabel("ボタンスタイル"));
        addChips(options, new String[]{"標準", "ガラス", "リキッド"},
                Prefs.btnStyle(this), idx -> {
                    Prefs.setBtnStyle(this, idx);
                    applyAppearance();
                    rebuildWizardKeepingScroll();
                });
        options.addView(sectionLabel("ボタンの形"));
        addChips(options, new String[]{"丸", "角丸四角"}, Prefs.btnShape(this), idx -> {
            Prefs.setBtnShape(this, idx);
            applyAppearance();
            rebuildWizardKeepingScroll();
        });
        options.addView(sectionLabel("ボタンサイズ"));
        addChips(options, new String[]{"小", "中", "大"}, Prefs.btnSize(this), idx -> {
            Prefs.setBtnSize(this, idx);
            applyAppearance();
            rebuildWizardKeepingScroll();
        });
        options.addView(sectionLabel("曲名の大きさ"));
        addChips(options, new String[]{"小", "中", "大"}, Prefs.titleSize(this), idx -> {
            Prefs.setTitleSize(this, idx);
            applyAppearance();
            rebuildWizardKeepingScroll();
        });
        options.addView(sectionLabel("進行バーのスタイル"));
        addChips(options, new String[]{"ウェーブ", "シンプル"},
                Prefs.progressStyle(this), idx -> {
                    Prefs.setProgressStyle(this, idx);
                    applyAppearance();
                    rebuildWizardKeepingScroll();
                });
    }

    /** 10. 表示・歌詞・ビジュアライザーのオプション全部。 */
    private void buildWizardDisplayOptions(LinearLayout options) {
        options.addView(sectionLabel("表示項目"));
        addToggle(options, "時計", Prefs.showClock(this), c -> {
            Prefs.setShowClock(this, c); applyAppearance();
        });
        addToggle(options, "アーティスト名", Prefs.showArtist(this), c -> {
            Prefs.setShowArtist(this, c); applyAppearance();
        });
        addToggle(options, "進行バー", Prefs.showSeek(this), c -> {
            Prefs.setShowSeek(this, c); applyAppearance();
        });
        addToggle(options, "音量ボタン", Prefs.showVolume(this), c -> {
            Prefs.setShowVolume(this, c); applyAppearance();
        });
        options.addView(sectionLabel("時計の表示"));
        addChips(options, new String[]{"24時間", "12時間", "秒付き"},
                Prefs.clockStyle(this), idx -> {
                    Prefs.setClockStyle(this, idx);
                    updateClock();
                    rebuildWizardKeepingScroll();
                });
        options.addView(sectionLabel("歌詞"));
        addToggle(options, "歌詞ボタンを使う", Prefs.lyricsEnabled(this), c -> {
            Prefs.setLyricsEnabled(this, c);
            applyAppearance();
            rebuildWizardKeepingScroll();
        });
        if (Prefs.lyricsEnabled(this)) {
            options.addView(tv("歌詞の文字サイズ", 13, 0xE6FFFFFF, false));
            addChips(options, new String[]{"小", "中", "大"},
                    Prefs.lyricsTextSize(this), idx -> {
                        Prefs.setLyricsTextSize(this, idx);
                        if (lyricsOpen) renderLyrics();
                        rebuildWizardKeepingScroll();
                    });
        }
        wizardNote(options, "上部の「歌詞」ボタンを押したときだけ、再生中の曲の歌詞を"
                + "LRCLIB（lrclib.net）から取得して表示します。"
                + "歌詞が登録されていない曲では見つかりません。");
        options.addView(sectionLabel("オーディオビジュアライザー"));
        addToggle(options, "ビジュアライザーを表示", Prefs.vizEnabled(this), c -> {
            Prefs.setVizEnabled(this, c);
            applyAppearance();
            rebuildWizardKeepingScroll();
        });
        addChips(options, new String[]{"バー", "グロー", "両方"},
                Prefs.vizStyle(this), idx -> {
                    Prefs.setVizStyle(this, idx);
                    applyAppearance();
                    rebuildWizardKeepingScroll();
                });
        options.addView(sectionLabel("ビジュアライザーの形"));
        addChips(options, new String[]{"バー", "円形"}, Prefs.vizShape(this), idx -> {
            Prefs.setVizShape(this, idx);
            applyAppearance();
            rebuildWizardKeepingScroll();
        });
        options.addView(tv("音の取り方", 13, 0xE6FFFFFF, false));
        addChips(options,
                new String[]{"シミュレーション", "実音声（マイク）", "Shizuku（マイク不要）"},
                Prefs.vizSource(this), idx -> {
                    onVizSourceSelected(idx);
                    rebuildWizardKeepingScroll();
                });
        addSliderRow(options, "ビジュアライザーの高さ", 30, 200,
                Prefs.vizHeight(this), "%", v -> {
                    Prefs.setVizHeight(this, v); applyAppearance();
                });
        addSliderRow(options, "ビジュアライザーの太さ", 30, 200,
                Prefs.vizThick(this), "%", v -> {
                    Prefs.setVizThick(this, v); applyAppearance();
                });
        addSliderRow(options, "ビジュアライザーの感度", 30, 200,
                Prefs.vizSens(this), "%", v -> {
                    Prefs.setVizSens(this, v); applyAppearance();
                });
        addSliderRow(options, "ビジュアライザーの濃さ", 30, 200,
                Prefs.vizAlpha(this), "%", v -> {
                    Prefs.setVizAlpha(this, v); applyAppearance();
                });
        addSliderRow(options, "ビジュアライザーの速度", 30, 200,
                Prefs.vizSpeed(this), "%", v -> {
                    Prefs.setVizSpeed(this, v); applyAppearance();
                });
    }

    /** 11. 操作・常時オン・スリープ・おもろい機能のオプション全部。 */
    private void buildWizardOperationOptions(LinearLayout options) {
        options.addView(sectionLabel("操作"));
        addToggle(options, "ジェスチャー操作", Prefs.gestures(this), c ->
                Prefs.setGestures(this, c));
        wizardNote(options, "ジャケット面を左スワイプで次の曲、右スワイプで前の曲、"
                + "上下スワイプで音量、ダブルタップで再生／一時停止。");
        addToggle(options, "触覚フィードバック", Prefs.haptics(this), c ->
                Prefs.setHaptics(this, c));
        options.addView(sectionLabel("常時オン風モード"));
        addToggle(options, "無操作15秒で減光して常時表示", Prefs.aodMode(this), c -> {
            Prefs.setAodMode(this, c);
            if (c) resetAodIdleTimer();
            else exitAodDim();
        });
        wizardNote(options, "SamsungのAODそのものではありません。この画面を表示中、"
                + "無操作で暗くなり、焼き付き対策に表示位置が少しずつずれます。"
                + "電池消費は増えます。");
        addToggle(options, "Shizukuで常時オンを補助", Prefs.aodShizuku(this), c -> {
            Prefs.setAodShizuku(this, c);
            if (c) {
                if (!Prefs.aodMode(this)) {
                    Prefs.setAodMode(this, true);
                    resetAodIdleTimer();
                }
                AutoShowService.start(this);
                if (ShizukuHelper.isGranted(this)) {
                    ShizukuHelper.applyAodAssist(this, msg ->
                            runOnUiThread(() -> {
                                toast(msg);
                                rebuildWizardKeepingScroll();
                            }));
                } else {
                    toast("Shizukuの許可が必要です");
                    ShizukuHelper.requestPermission(this, msg ->
                            runOnUiThread(() -> {
                                if (ShizukuHelper.isGranted(this)) {
                                    ShizukuHelper.applyAodAssist(this,
                                            m2 -> runOnUiThread(() -> toast(m2)));
                                } else {
                                    toast(msg);
                                }
                                rebuildWizardKeepingScroll();
                            }));
                }
            } else {
                toast("常時オン補助をOFFにしました（システムAOD設定は戻しません）");
            }
            rebuildWizardKeepingScroll();
        });
        options.addView(sectionLabel("スリープタイマー"));
        int[] sleepMins = {0, 15, 30, 45, 60};
        long sleepRemain = Prefs.sleepEndMs(this) - System.currentTimeMillis();
        int sleepSel = 0;
        if (sleepRemain > 0) {
            long remainMin = (sleepRemain + 59_999L) / 60_000L;
            sleepSel = sleepMins.length - 1;
            for (int i = 1; i < sleepMins.length; i++) {
                if (remainMin <= sleepMins[i]) { sleepSel = i; break; }
            }
        }
        addChips(options, new String[]{"OFF", "15分", "30分", "45分", "60分"},
                sleepSel, idx -> {
                    setSleepTimer(sleepMins[idx]);
                    rebuildWizardKeepingScroll();
                });
        addToggle(options, "スリープ終了前にフェードアウト",
                Prefs.sleepFade(this), c -> Prefs.setSleepFade(this, c));
        options.addView(sectionLabel("おもろい機能"));
        addToggle(options, "シェイクで次の曲", Prefs.shakeNext(this), c -> {
            Prefs.setShakeNext(this, c);
            toast(c ? "強く2回振ると次の曲へ（表示中のみ）"
                    : "シェイク操作をOFFにしました");
        });
        wizardNote(options, "シェイクは誤爆防止のため強く2回振ったときだけ反応し、"
                + "アプリ表示中のみ有効です。");
        options.addView(sectionLabel("ナウプレ・リピート"));
        addWizardAction(options, "ナウプレを共有（カード画像）",
                this::shareNowPlaying);
        addWizardAction(options, "リピートを切り替える", this::onRepeat);
        wizardNote(options, "リピートは再生アプリ側が対応している場合のみ動作します。");
    }

    /** 12. アイランド・自動表示・Shizukuのオプション全部。 */
    private void buildWizardIslandAutoOptions(LinearLayout options) {
        options.addView(sectionLabel("アイランド表示"));
        addChips(options, new String[]{"オフ", "アプリ内のみ", "常時表示"},
                Prefs.islandMode(this), idx -> {
                    Prefs.setIslandMode(this, idx);
                    if (idx == 2) {
                        if (canDrawOverlays()) {
                            IslandService.start(this);
                            toast("常時表示アイランドを有効にしました");
                        } else {
                            toast("「他のアプリの上に表示」の許可が必要です");
                            openOverlaySettings();
                        }
                    } else {
                        IslandService.stop(this);
                    }
                    applyAppearance();
                    rebuildWizardKeepingScroll();
                });
        addToggle(options, "サブディスプレイではアイランドを出さない",
                Prefs.islandHideOnCover(this), c -> {
                    Prefs.setIslandHideOnCover(this, c);
                    applyAppearance();
                    IslandController.refreshAll();
                });
        addToggle(options, "アプリ内ではアイランドを出さない",
                Prefs.islandHideInApp(this), c -> {
                    Prefs.setIslandHideInApp(this, c);
                    applyAppearance();
                });
        addToggle(options, "曲がある間だけアイランドを表示（一時停止中も表示）",
                Prefs.islandOnlyPlaying(this), c -> {
                    Prefs.setIslandOnlyPlaying(this, c);
                    applyAppearance();
                    IslandController.refreshAll();
                });
        addToggle(options, "ステータスバーのメディア表示を隠す（Shizuku）",
                Prefs.hideStatusMedia(this), c -> {
                    Prefs.setHideStatusMedia(this, c);
                    if (ShizukuHelper.isGranted(this)) {
                        ShizukuHelper.setStatusMediaChipHidden(this, c,
                                msg -> runOnUiThread(() -> toast(msg)));
                    } else {
                        toast("Shizukuの許可が必要です");
                        ShizukuHelper.requestPermission(this, msg -> {
                            if (ShizukuHelper.isGranted(this)) {
                                ShizukuHelper.setStatusMediaChipHidden(
                                        this, c,
                                        m2 -> runOnUiThread(() -> toast(m2)));
                            } else {
                                runOnUiThread(() -> toast(msg));
                            }
                        });
                    }
                });
        addToggle(options, "ステータスバーより上に表示（ユーザー補助）",
                Prefs.islandAboveStatusBar(this), c -> {
                    Prefs.setIslandAboveStatusBar(this, c);
                    if (c && !IslandAccessibilityService.isConnected()) {
                        if (ShizukuHelper.isGranted(this)) {
                            ShizukuHelper.enableIslandAccessibility(this,
                                    msg -> runOnUiThread(() -> toast(msg)));
                        } else {
                            toast("ユーザー補助で「FlipMusic JP "
                                    + "アイランド表示」を有効化してください");
                            try {
                                startActivity(new Intent(
                                        Settings.ACTION_ACCESSIBILITY_SETTINGS));
                            } catch (Exception ignored) {}
                        }
                    }
                });
        boolean coverScreen = isCoverScreen();
        options.addView(sectionLabel("アイランドの位置・サイズ（"
                + (coverScreen ? "カバー画面" : "メイン画面") + "用）"));
        addWizardAction(options, "インカメ位置に合わせる", () -> {
            applyCameraPreset();
            rebuildWizardKeepingScroll();
        });
        addToggle(options, "インカメ位置を自動認識する",
                !coverScreen && Prefs.islandAutoPos(this), c -> {
                    if (coverScreen) {
                        toast("自動認識はメイン画面で設定してください");
                        return;
                    }
                    Prefs.setIslandAutoPos(this, c);
                    if (c) Prefs.setIslandCameraPill(this, true);
                    applyIslandLayout();
                    IslandController.refreshAll();
                    previewIslandLayout();
                    rebuildWizardKeepingScroll();
                });
        addSliderRow(options, "横位置", -220, 220,
                Prefs.islandOffsetX(this, coverScreen), "", v -> {
                    if (!coverScreen) Prefs.setIslandAutoPos(this, false);
                    Prefs.setIslandOffsetX(this, coverScreen, v);
                    applyIslandLayout();
                    previewIslandLayout();
                });
        addSliderRow(options, "縦位置", -40, 400,
                Prefs.islandOffsetY(this, coverScreen), "", v -> {
                    if (!coverScreen) Prefs.setIslandAutoPos(this, false);
                    Prefs.setIslandOffsetY(this, coverScreen, v);
                    applyIslandLayout();
                    previewIslandLayout();
                });
        addSliderRow(options, "サイズ", 40, 140,
                Prefs.islandScalePct(this, coverScreen), "%", v -> {
                    Prefs.setIslandScalePct(this, coverScreen, v);
                    applyIslandLayout();
                    previewIslandLayout();
                });
        addWizardAction(options, "アイランドの位置をリセット", () -> {
            Prefs.resetIslandLayout(this, coverScreen);
            if (!coverScreen) Prefs.setIslandAutoPos(this, false);
            applyIslandLayout();
            IslandController.refreshAll();
            previewIslandLayout();
            rebuildWizardKeepingScroll();
        });
        options.addView(sectionLabel("自動表示"));
        addToggle(options, "カバー画面を点けたら自動で表示",
                Prefs.autoShow(this), c -> {
                    onAutoShowToggled(c);
                    rebuildWizardKeepingScroll();
                });
        addToggle(options, "再生中のみ表示（おすすめ）",
                Prefs.onlyPlaying(this), c -> Prefs.setOnlyPlaying(this, c));
        addWizardAction(options, "「他のアプリの上に表示」を許可する",
                this::openOverlaySettings);
        options.addView(sectionLabel("Shizuku連携（任意）"));
        TextView shizukuStatus = tv(ShizukuHelper.statusText(this),
                13, 0xE6FFFFFF, false);
        shizukuStatus.setGravity(Gravity.LEFT);
        options.addView(shizukuStatus);
        addWizardAction(options, ShizukuHelper.isGranted(this)
                ? "カバー画面へ表示テスト" : "Shizukuの許可を求める", () -> {
            if (ShizukuHelper.isGranted(this)) {
                ShizukuHelper.launchOnCoverDisplay(this,
                        msg -> runOnUiThread(() -> toast(msg)));
            } else {
                ShizukuHelper.requestPermission(this,
                        msg -> runOnUiThread(() -> {
                            toast(msg);
                            rebuildWizardKeepingScroll();
                        }));
            }
        });
        if (ShizukuHelper.isGranted(this)) {
            addWizardAction(options, "必要な権限をまとめて付与", () ->
                    ShizukuHelper.grantSetupPermissions(this,
                            msg -> runOnUiThread(() -> toast(msg))));
        }
    }

    /** 13. 実験的機能（他の折りたたみスマホ）のオプション全部。 */
    private void buildWizardExperimentalOptions(LinearLayout options) {
        wizardNote(options, "Galaxy Z Flip以外の折りたたみスマホ向けです（実機未確認）。"
                + "既定はFlip6向けのままです。スライダーを動かすと"
                + "プロファイルは「カスタム」になります。");
        options.addView(sectionLabel("機種プロファイル"));
        addChips(options,
                new String[]{"Galaxy Z Flip", "razr", "Mix Flip", "OPPO・vivo", "カスタム"},
                Prefs.foldProfile(this), idx -> {
                    Prefs.applyFoldProfile(this, idx);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                    IslandController.refreshAll();
                    rebuildWizardKeepingScroll();
                });
        addSliderRow(options, "カバー判定の最大幅", 320, 640,
                Prefs.coverMaxWidthDp(this), "dp", v -> {
                    Prefs.setCoverMaxWidthDp(this, v);
                    Prefs.setFoldProfile(this, 4);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                });
        addSliderRow(options, "カバー判定の縦横比・下限", 40, 100,
                Prefs.coverRatioMinPct(this), "%", v -> {
                    Prefs.setCoverRatioMinPct(this, v);
                    Prefs.setFoldProfile(this, 4);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                });
        addSliderRow(options, "カバー判定の縦横比・上限", 100, 220,
                Prefs.coverRatioMaxPct(this), "%", v -> {
                    Prefs.setCoverRatioMaxPct(this, v);
                    Prefs.setFoldProfile(this, 4);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                });
        addSliderRow(options, "カバー画面の左右余白", 0, 40,
                Prefs.coverSidePadDp(this), "dp", v -> {
                    Prefs.setCoverSidePadDp(this, v);
                    Prefs.setFoldProfile(this, 4);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                });
        addSliderRow(options, "カバー画面の上余白", 0, 40,
                Prefs.coverTopPadDp(this), "dp", v -> {
                    Prefs.setCoverTopPadDp(this, v);
                    Prefs.setFoldProfile(this, 4);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                });
        addSliderRow(options, "カバー画面の下余白", 0, 48,
                Prefs.coverBottomPadDp(this), "dp", v -> {
                    Prefs.setCoverBottomPadDp(this, v);
                    Prefs.setFoldProfile(this, 4);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                });
        addSliderRow(options, "カメラ回避の右余白", 0, 90,
                Prefs.cameraInsetDp(this), "dp", v -> {
                    Prefs.setCameraInsetDp(this, v);
                    Prefs.setFoldProfile(this, 4);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                });
        addSliderRow(options, "閉じた判定のヒンジ角度", 20, 70,
                Prefs.hingeClosedDeg(this), "度", v -> {
                    Prefs.setHingeClosedDeg(this, v);
                    Prefs.setFoldProfile(this, 4);
                    IslandController.refreshAll();
                });
        addSliderRow(options, "開いた判定のヒンジ角度", 60, 120,
                Prefs.hingeOpenDeg(this), "度", v -> {
                    Prefs.setHingeOpenDeg(this, v);
                    Prefs.setFoldProfile(this, 4);
                    IslandController.refreshAll();
                });
        addSliderRow(options, "自動表示の折りたたみ角度", 20, 70,
                Prefs.autoShowFoldDeg(this), "度", v -> {
                    Prefs.setAutoShowFoldDeg(this, v);
                    Prefs.setFoldProfile(this, 4);
                });
        addSliderRow(options, "カバー画面検出の最大幅", 600, 1600,
                Prefs.coverDetectMaxWidthPx(this), "px", v -> {
                    Prefs.setCoverDetectMaxWidthPx(this, v);
                    Prefs.setFoldProfile(this, 4);
                    IslandController.refreshAll();
                });
        addSliderRow(options, "カバー画面検出の縦横比上限", 100, 240,
                Prefs.coverDetectRatioPct(this), "%", v -> {
                    Prefs.setCoverDetectRatioPct(this, v);
                    Prefs.setFoldProfile(this, 4);
                    IslandController.refreshAll();
                });
        options.addView(sectionLabel("自動表示の判定方法"));
        addChips(options,
                new String[]{"標準", "ヒンジのみ", "カバー点灯のみ", "画面点灯のみ"},
                Prefs.autoShowMode(this), idx -> {
                    Prefs.setAutoShowMode(this, idx);
                    rebuildWizardKeepingScroll();
                });
        addWizardAction(options, "実験的機能をFlip6向け既定に戻す", () -> {
            Prefs.applyFoldProfile(this, 0);
            Prefs.setAutoShowMode(this, 0);
            if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
            IslandController.refreshAll();
            rebuildWizardKeepingScroll();
        });
    }

    // ---------- 見た目適用 ----------
    /**
     * メイン画面の実効アクセント色。ジャケット連動ONで全面/ぼかし背景の
     * ときだけ抽出色を使い、それ以外（グラデーション/純黒/抽出失敗）は
     * 手動アクセントにフォールバックする。設定シートは染めない。
     */
    private int targetAccent() {
        int manual = Appearance.accent(this);
        if (!Prefs.artAccent(this) || Prefs.bgStyle(this) < 2) return manual;
        if (currentArt != null && artAccentSource != currentArt) {
            artAccentColor = Appearance.extractAccent(currentArt);
            artAccentSource = currentArt;
        }
        return artAccentColor != 0 ? artAccentColor : manual;
    }

    /** アクセント色だけを各UIへ反映（色遷移アニメーション用）。 */
    private void applyAccentOnly(int accent) {
        displayedAccent = accent;
        if (visualizer != null) visualizer.setAccent(accent);
        if (progress != null) progress.setAccent(accent);
        int shape = Prefs.btnShape(this);
        int glassStyle = Prefs.btnStyle(this);
        if (shuffleBtn != null) {
            shuffleBtn.setStyle(accent, shape, false, glassStyle, glassBackdrop);
            prevBtn.setStyle(accent, shape, false, glassStyle, glassBackdrop);
            playBtn.setStyle(accent, shape, true, glassStyle, glassBackdrop);
            nextBtn.setStyle(accent, shape, false, glassStyle, glassBackdrop);
            plusBtn.setStyle(accent, shape, false, glassStyle, glassBackdrop);
        }
        if (actionBtn != null) {
            actionBtn.setTextColor(Color.WHITE);
            actionBtn.setLiquidStyle(glassStyle, glassBackdrop, accent, true);
        }
        if (transportRow != null) {
            transportRow.setCapsuleStyle(glassStyle, glassBackdrop, accent);
        }
        boolean capsule = glassStyle == Glass.MODE_LIQUID;
        if (shuffleBtn != null) {
            shuffleBtn.setInCapsule(capsule);
            prevBtn.setInCapsule(capsule);
            playBtn.setInCapsule(capsule);
            nextBtn.setInCapsule(capsule);
            plusBtn.setInCapsule(capsule);
        }
        if (island != null) {
            island.setTrack(currentArt, currentTitle, currentArtist,
                    playing, accent);
        }
        if (volumeOverlay != null) {
            volumeOverlay.setStyle(accent, glassStyle, glassBackdrop);
        }
    }

    /** 目標色へ滑らかに遷移（連続スキップ時は即切り替え）。 */
    private void animateAccentTo(int target) {
        if (displayedAccent == 0 || displayedAccent == target) {
            if (accentAnim != null) accentAnim.cancel();
            applyAccentOnly(target);
            return;
        }
        long now = SystemClock.uptimeMillis();
        boolean rapid = now - lastAccentChangeMs < 200;
        lastAccentChangeMs = now;
        if (accentAnim != null) accentAnim.cancel();
        if (rapid || aodDimmed) {
            applyAccentOnly(target);
            return;
        }
        accentAnim = ValueAnimator.ofObject(new ArgbEvaluator(),
                displayedAccent, target);
        accentAnim.setDuration(350);
        accentAnim.addUpdateListener(a -> applyAccentOnly((int) a.getAnimatedValue()));
        accentAnim.start();
    }

    private void applyAppearance() {
        Appearance.Theme theme = Appearance.theme(this);
        int accent = targetAccent();
        int bgStyle = Prefs.bgStyle(this);

        // 背景
        if (bgStyle == 3 && currentArt != null) {
            // ジャケット全面: 画面いっぱいに敷き、下部スクリムで文字を読ませる
            bgView.setBackgroundColor(Color.BLACK);
            bgView.setScaleType(ImageView.ScaleType.MATRIX);
            bgView.setImageBitmap(currentArt);
            bgView.setColorFilter(null);
            updateBgMatrix();
            dimView.setBackground(scrim(accent));
        } else if (bgStyle == 2 && currentArt != null) {
            bgView.setBackgroundColor(Color.BLACK);
            bgView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            bgView.setImageBitmap(blurred(currentArt));
            // ぼかし背景は彩度を落として暗くし、文字とボタンを立たせる
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(0.92f);
            ColorMatrix dim = new ColorMatrix(new float[]{
                    0.93f, 0, 0, 0, 0, 0, 0.93f, 0, 0, 0,
                    0, 0, 0.93f, 0, 0, 0, 0, 0, 1, 0});
            cm.postConcat(dim);
            bgView.setColorFilter(new ColorMatrixColorFilter(cm));
            dimView.setBackground(scrim(accent));
        } else if (bgStyle == 0) {
            bgView.setColorFilter(null);
            bgView.setImageDrawable(null);
            bgView.setBackgroundColor(Color.BLACK);
            dimView.setBackgroundColor(Color.TRANSPARENT);
        } else {
            bgView.setColorFilter(null);
            bgView.setImageDrawable(null);
            bgView.setBackground(Appearance.gradient(theme.bgTop, theme.bgBottom, 0));
            dimView.setBackgroundColor(Color.TRANSPARENT);
        }

        // テキスト
        float[] titleSp = {22f, 27f, 32f};
        title.setTextSize(titleSp[Math.max(0, Math.min(2, Prefs.titleSize(this)))]);
        // カバー画面では上部主表示の配置・サイズを優先する
        applyTitlePlacement();
        // Flip4以前モードでは小さい画面に収めるため要素を絞る
        artist.setVisibility(!compactMode && Prefs.showArtist(this)
                ? View.VISIBLE : View.GONE);
        clock.setVisibility(!compactMode && Prefs.showClock(this)
                ? View.VISIBLE : (compactMode ? View.GONE : View.INVISIBLE));
        // INVISIBLEにして重み分の余白を保ち、設定ボタンを右上に残す
        sourceLabel.setVisibility(compactMode ? View.INVISIBLE : View.VISIBLE);
        if (lyricsBtn != null) {
            boolean lyricsOn = Prefs.lyricsEnabled(this);
            lyricsBtn.setVisibility(lyricsOn ? View.VISIBLE : View.GONE);
            if (!lyricsOn && lyricsOpen) closeLyrics();
        }
        shuffleBtn.setVisibility(compactMode ? View.GONE : View.VISIBLE);
        plusBtn.setVisibility(compactMode ? View.GONE : View.VISIBLE);
        seekBox.setVisibility(Prefs.showSeek(this) ? View.VISIBLE : View.GONE);
        volumeRow.setVisibility(!compactMode && Prefs.showVolume(this)
                ? View.VISIBLE : View.GONE);

        // ビジュアライザー（バー／グロー／両方。コンパクトはバーのみ簡略表示）
        boolean vizOn = Prefs.vizEnabled(this);
        int vizStyle = Prefs.vizStyle(this);
        visualizer.setEnabledViz(vizOn);
        visualizer.setBarsVisible(vizOn && vizStyle != 1);
        visualizer.setCircular(Prefs.vizShape(this) == 1);
        visualizer.setTuning(Prefs.vizHeight(this) / 100f,
                Prefs.vizThick(this) / 100f, Prefs.vizSens(this) / 100f,
                Prefs.vizAlpha(this) / 100f, Prefs.vizSpeed(this) / 100f);
        if (island != null) {
            // 設定シート表示中はアイランドを隠す（位置プレビュー中を除く）
            boolean sheetOpen = sheet != null
                    && sheet.getVisibility() == View.VISIBLE;
            boolean hideOnCover = Prefs.islandHideOnCover(this)
                    && isCoverScreen() && !islandPreviewing;
            boolean hideInApp = Prefs.islandHideInApp(this)
                    && !islandPreviewing;
            island.setVisibility(Prefs.islandMode(this) == 0 || aodDimmed
                    || hideOnCover || hideInApp || !islandPlayingGate()
                    || (sheetOpen && !islandPreviewing)
                    ? View.GONE : View.VISIBLE);
        }
        int vizSource = Prefs.vizSource(this);
        visualizer.setShizukuWanted(vizOn && vizSource == 2
                && ShizukuHelper.isGranted(this));
        visualizer.setRealWanted(vizOn && vizSource == 1
                && hasRecordPermission());
        if (!vizOn || vizStyle == 0 || compactMode) playBtn.setGlowLevel(0f);
        LinearLayout.LayoutParams vizLp =
                (LinearLayout.LayoutParams) visualizer.getLayoutParams();
        if (vizLp != null) {
            int vh = compactMode
                    ? Math.max(dp(14), (int) (lastH * 0.09f)) : dp(44);
            if (vizLp.height != vh) {
                vizLp.height = vh;
                visualizer.setLayoutParams(vizLp);
            }
        }

        // 進行バー（ウェーブ／シンプル＋光るつまみ）
        progress.setStyle(Prefs.progressStyle(this) == 1
                ? WaveProgressView.STYLE_SIMPLE : WaveProgressView.STYLE_WAVE);

        // ボタン（標準／ガラス／リキッド）
        int shape = Prefs.btnShape(this);
        int glassStyle = Prefs.btnStyle(this);
        progress.setLiquid(glassStyle == Glass.MODE_LIQUID);
        applyTitleWell(glassStyle == Glass.MODE_LIQUID);
        updateGlassBackdrop(theme);
        float[] btnH = {62f, 78f, 94f};
        int th = dp(btnH[Math.max(0, Math.min(2, Prefs.btnSize(this)))]);
        LinearLayout.LayoutParams tLp = (LinearLayout.LayoutParams) transportRow.getLayoutParams();
        if (tLp == null) tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, th);
        tLp.height = th;
        tLp.setMargins(0, dp(6), 0, 0);
        transportRow.setLayoutParams(tLp);

        float pillRadius = shape == 0 ? -1 : dp(14);
        volDownBtn.setGlassStyle(glassStyle, glassBackdrop, pillRadius);
        volUpBtn.setGlassStyle(glassStyle, glassBackdrop, pillRadius);
        gearBtn.setTextColor(0xE6FFFFFF);
        gearBtn.setGlassStyle(glassStyle, glassBackdrop, -1);
        if (lyricsBtn != null) {
            lyricsBtn.setTextColor(0xE6FFFFFF);
            lyricsBtn.setGlassStyle(glassStyle, glassBackdrop, -1);
        }
        // アクセントは1本の補間で全UIに反映する（曲切替で色が滑らかに移る）
        animateAccentTo(accent);

        if (compactMode) {
            if (lastW > 0 && lastH > 0) applyCompactSizing(lastW, lastH);
        } else {
            // コンパクトモードから戻したときのサイズ復元
            LinearLayout.LayoutParams gLp =
                    (LinearLayout.LayoutParams) gearBtn.getLayoutParams();
            if (gLp != null && (gLp.width != dp(72) || gLp.height != dp(34))) {
                gLp.width = dp(72);
                gLp.height = dp(34);
                gearBtn.setLayoutParams(gLp);
            }
            gearBtn.setTextSize(13);
            if (lyricsBtn != null) {
                LinearLayout.LayoutParams lLp2 =
                        (LinearLayout.LayoutParams) lyricsBtn.getLayoutParams();
                if (lLp2 != null && (lLp2.width != dp(64) || lLp2.height != dp(34))) {
                    lLp2.width = dp(64);
                    lLp2.height = dp(34);
                    lyricsBtn.setLayoutParams(lLp2);
                }
                lyricsBtn.setTextSize(13);
            }
            LinearLayout.LayoutParams pLp =
                    (LinearLayout.LayoutParams) progress.getLayoutParams();
            if (pLp != null && pLp.height != dp(46)) {
                pLp.height = dp(46);
                progress.setLayoutParams(pLp);
            }
            elapsed.setTextSize(12);
            total.setTextSize(12);
            status.setTextSize(14);
            LinearLayout.LayoutParams aLp =
                    (LinearLayout.LayoutParams) actionBtn.getLayoutParams();
            if (aLp != null && aLp.height != dp(44)) {
                aLp.height = dp(44);
                actionBtn.setLayoutParams(aLp);
            }
        }
    }

    /** ぼかし背景用: 縮小して引き伸ばす（フィルタ補間でぼける）。 */
    private Bitmap blurred(Bitmap src) {
        try {
            int w = 256;
            int h = Math.max(1, Math.round(256f * src.getHeight() / src.getWidth()));
            return Bitmap.createScaledBitmap(src, w, h, true);
        } catch (Exception e) {
            return src;
        }
    }

    /**
     * ガラス屈折素材を高解像度のまま軽くぼかす。
     * 従来は64pxへ縮小して320pxへ引き伸ばしていたため、実効解像度が
     * 画面全体で64pxしかなく、ボタン内が粗くぼやけて見えた。
     * ここではジャケットの実解像度（上限1440px）を保ち、ボックスぼかし
     * 2回でガウス近似する。曲が変わったときだけ実行する。
     */
    private Bitmap glassArt(Bitmap src) {
        int maxW = 1080;
        Bitmap base = src;
        if (src.getWidth() > maxW) {
            int h = Math.max(1, Math.round((float) maxW * src.getHeight()
                    / src.getWidth()));
            base = Bitmap.createScaledBitmap(src, maxW, h, true);
        }
        int w = base.getWidth(), h = base.getHeight();
        int[] px = new int[w * h];
        base.getPixels(px, 0, w, 0, 0, w, h);
        // ぼかしすぎると滲んで見えるため弱めに（透明感優先）
        int radius = Math.max(1, Math.round(w / 720f));
        boxBlur(px, w, h, radius);
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, w, 0, 0, w, h);
        return out;
    }

    /** スライディングウィンドウ式ボックスぼかし（横→縦、RGBのみ）。並列。 */
    private static void boxBlur(int[] px, int w, int h, int r) {
        int[] tmp = new int[px.length];
        int div = r * 2 + 1;
        runBands(h, (y0, y1) -> {
            for (int y = y0; y < y1; y++) {
                int row = y * w;
                int sr = 0, sg = 0, sb = 0;
                for (int i = -r; i <= r; i++) {
                    int c = px[row + clamp(i, 0, w - 1)];
                    sr += (c >> 16) & 0xFF;
                    sg += (c >> 8) & 0xFF;
                    sb += c & 0xFF;
                }
                for (int x = 0; x < w; x++) {
                    tmp[row + x] = (px[row + x] & 0xFF000000)
                            | ((sr / div) << 16) | ((sg / div) << 8)
                            | (sb / div);
                    int co = px[row + clamp(x - r, 0, w - 1)];
                    int ci = px[row + clamp(x + r + 1, 0, w - 1)];
                    sr += ((ci >> 16) & 0xFF) - ((co >> 16) & 0xFF);
                    sg += ((ci >> 8) & 0xFF) - ((co >> 8) & 0xFF);
                    sb += (ci & 0xFF) - (co & 0xFF);
                }
            }
        });
        runBands(w, (x0, x1) -> {
            for (int x = x0; x < x1; x++) {
                int sr = 0, sg = 0, sb = 0;
                for (int i = -r; i <= r; i++) {
                    int c = tmp[clamp(i, 0, h - 1) * w + x];
                    sr += (c >> 16) & 0xFF;
                    sg += (c >> 8) & 0xFF;
                    sb += c & 0xFF;
                }
                for (int y = 0; y < h; y++) {
                    px[y * w + x] = (tmp[y * w + x] & 0xFF000000)
                            | ((sr / div) << 16) | ((sg / div) << 8)
                            | (sb / div);
                    int co = tmp[clamp(y - r, 0, h - 1) * w + x];
                    int ci = tmp[clamp(y + r + 1, 0, h - 1) * w + x];
                    sr += ((ci >> 16) & 0xFF) - ((co >> 16) & 0xFF);
                    sg += ((ci >> 8) & 0xFF) - ((co >> 8) & 0xFF);
                    sb += (ci & 0xFF) - (co & 0xFF);
                }
            }
        });
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }


    /**
     * ガラスボタンの屈折素材を更新する。
     * ぼかしジャケットは曲が変わったときだけ作り直す（毎描画では作らない）。
     */
    private void updateGlassBackdrop(Appearance.Theme theme) {
        glassBackdrop.gradTop = theme.bgTop;
        glassBackdrop.gradBottom = theme.bgBottom;
        if (currentArt == null) {
            glassBackdrop.blurredArt = null;
            glassBackdrop.artLuminance = 0.2f;
            glassArtSource = null;
            glassSeq++;
            return;
        }
        if (glassArtSource == currentArt) return;
        // まずジャケットそのものを素材にして即表示し、ぼかし版は
        // 背景スレッドで作って差し替える（UIスレッドで全画素ぼかしを
        // しない。曲変更の瞬間に引っかからないため）
        final Bitmap src = currentArt;
        final int seq = ++glassSeq;
        glassArtSource = src;
        glassBackdrop.blurredArt = src;
        try {
            int sw = 64;
            int sh = Math.max(1, Math.round(64f * src.getHeight()
                    / src.getWidth()));
            Bitmap tiny = Bitmap.createScaledBitmap(src, sw, sh, true);
            double lumSum = 0;
            int lumCount = 0;
            int[] tinyPx = new int[tiny.getWidth() * tiny.getHeight()];
            tiny.getPixels(tinyPx, 0, tiny.getWidth(), 0, 0,
                    tiny.getWidth(), tiny.getHeight());
            for (int px : tinyPx) {
                lumSum += (0.299 * ((px >> 16) & 0xFF)
                        + 0.587 * ((px >> 8) & 0xFF)
                        + 0.114 * (px & 0xFF)) / 255.0;
                lumCount++;
            }
            glassBackdrop.artLuminance = lumCount > 0
                    ? (float) (lumSum / lumCount) : 0.2f;
        } catch (Exception ignored) {}
        artExecutor.execute(() -> {
            try {
                Bitmap blurredArt = glassArt(src);
                runOnUiThread(() -> {
                    if (seq != glassSeq || glassArtSource != src) return;
                    glassBackdrop.blurredArt = blurredArt;
                    if (transportRow != null) transportRow.invalidate();
                    if (gearBtn != null) gearBtn.invalidate();
                        if (volDownBtn != null) volDownBtn.invalidate();
                    if (volUpBtn != null) volUpBtn.invalidate();
                    if (displayedAccent != 0) {
                        applyAccentOnly(displayedAccent);
                    }
                });
            } catch (Exception ignored) {}
        });
    }

    /**
     * リキッド時のタイトル／アーティスト帯。屈折ガラスにはせず、
     * 文字直下に局所的な暗いウェル（角丸の薄い暗幕＋上辺ハイライト）を
     * 敷いて可読性を確保する。ガラスは触れるものに限る。
     */
    private void applyTitleWell(boolean liquid) {
        if (title == null || artist == null) return;
        if (liquid) {
            boolean compactTop = titleAtTop;
            float rad = dp(compactTop ? 12 : 18);
            GradientDrawable well = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{compactTop ? 0x33000000 : 0x47000000,
                            compactTop ? 0x47000000 : 0x59000000});
            well.setCornerRadius(rad);
            well.setStroke(Math.max(1, dp(1)), 0x2EFFFFFF);
            title.setBackground(well);
            title.setPadding(dp(compactTop ? 10 : 14),
                    dp(compactTop ? 3 : 6), dp(compactTop ? 10 : 14), dp(0));
            GradientDrawable well2 = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{compactTop ? 0x47000000 : 0x59000000,
                            compactTop ? 0x33000000 : 0x47000000});
            well2.setCornerRadii(new float[]{0, 0, 0, 0,
                    rad, rad, rad, rad});
            well2.setStroke(Math.max(1, dp(1)), 0x1FFFFFFF);
            artist.setBackground(well2);
            artist.setPadding(dp(compactTop ? 10 : 14), dp(0),
                    dp(compactTop ? 10 : 14), dp(compactTop ? 4 : 7));
        } else {
            title.setBackground(null);
            title.setPadding(0, 0, 0, 0);
            artist.setBackground(null);
            artist.setPadding(0, 0, 0, 0);
        }
    }

    /** 下部ほど濃いスクリム。最下段だけ抽出色を暗くして僅かに混ぜる。 */
    private GradientDrawable scrim(int accent) {
        boolean cover = coverMode && !compactMode;
        int tinted = Appearance.withAlpha(
                Appearance.mix(Color.BLACK, accent, 0.16f),
                cover ? 0x8C : 0xA6);
        // カバー画面はジャケットをなるべく見せるためスクリムを薄くする
        // （タイトル帯と操作部が読める最低限だけ残す）
        int topScrim = cover ? 0x33000000 : 0x2E000000;
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                cover ? new int[]{topScrim, 0x08000000, 0x0D000000,
                        0x40000000, 0x73000000, tinted}
                      : new int[]{topScrim, 0x14000000, 0x1A000000,
                        0x59000000, 0x8C000000, tinted});
        g.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        return g;
    }

    /** 全面ジャケットの配置: 画面を覆い、顔が切れにくいよう上寄せでクロップ。 */
    private void updateBgMatrix() {
        if (bgView == null || currentArt == null
                || Prefs.bgStyle(this) != 3) return;
        int w = bgView.getWidth(), h = bgView.getHeight();
        if (w <= 0 || h <= 0) return;
        float bw = currentArt.getWidth(), bh = currentArt.getHeight();
        if (bw <= 0 || bh <= 0) return;
        float scale = Math.max(w / bw, h / bh);
        float dx = (w - bw * scale) / 2f;
        float dy = -(bh * scale - h) * 0.22f; // 上寄せ（顔を残す）
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        m.postTranslate(dx, dy);
        bgView.setImageMatrix(m);
    }

    private void updateSourceLabel() {
        if (sourceLabel == null) return;
        String label = "このデバイス";
        if (controller != null) {
            try {
                String pkg = controller.getPackageName();
                CharSequence l = getPackageManager()
                        .getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0));
                if (l != null && l.length() > 0) label = l.toString();
            } catch (Exception ignored) {}
        }
        if (!label.equals(sourceLabel.getText().toString())) {
            sourceLabel.setText(label);
            if (resumed) floatIn(sourceLabel);
        }
    }

    /** セッションのカスタムアクションからキーワード一致を探して実行。 */
    private boolean invokeCustomAction(String[] keywords) {
        if (controller == null) return false;
        try {
            PlaybackState s = controller.getPlaybackState();
            if (s == null || s.getCustomActions() == null) return false;
            for (PlaybackState.CustomAction a : s.getCustomActions()) {
                String hay = ((a.getAction() != null ? a.getAction() : "") + " "
                        + (a.getName() != null ? a.getName() : ""))
                        .toLowerCase(Locale.ROOT);
                if (hay.contains("dislike") || hay.contains("unlike")
                        || hay.contains("remove")) continue;
                for (String k : keywords) {
                    if (hay.contains(k)) {
                        controller.getTransportControls().sendCustomAction(a, null);
                        return true;
                    }
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    private void onShuffle() {
        if (controller == null) { refreshController(); return; }
        // フレームワークにはシャッフルAPIがないためカスタムアクション経由のみ
        if (invokeCustomAction(new String[]{"shuffle", "シャッフル"})) {
            haptic(shuffleBtn);
            shuffleBtn.setActive(!shuffleBtn.isActive());
            pop(shuffleBtn, 0.82f);
        } else {
            toast("このアプリではシャッフルを使えません");
        }
    }

    private void onPlus() {
        if (controller == null) { refreshController(); return; }
        if (invokeCustomAction(new String[]{"like", "favorite", "favourite",
                "add_to", "add to", "library", "heart", "いいね", "お気に入り", "追加"})) {
            pop(plusBtn, 0.82f);
            toast("追加しました");
        } else {
            toast("このアプリでは使えません");
        }
    }

    private void updateClock() {
        if (clock == null) return;
        int style = Prefs.clockStyle(this);
        String pattern = style == 1 ? "h:mm a" : (style == 2 ? "H:mm:ss" : "H:mm");
        String text = new SimpleDateFormat(pattern, Locale.JAPAN).format(new Date());
        if (!text.equals(clock.getText().toString())) {
            clock.setText(text);
            if (resumed) pop(clock, 1.14f);
        }
    }

    /** 小さく弾んで戻るポップ（全要素共通のマイクロアニメーション）。 */
    private void pop(View v, float from) {
        if (v == null || aodDimmed) return;
        v.setScaleX(from);
        v.setScaleY(from);
        Springs.scale(v, 1f, 0.42f, 0.62f);
    }

    /** 下から浮かび上がる出現（ステータス・ラベル等の切り替え用）。 */
    private void floatIn(View v) {
        if (v == null || aodDimmed) return;
        v.setAlpha(0f);
        v.setTranslationY(dp(10));
        v.setScaleX(0.97f);
        v.setScaleY(0.97f);
        Springs.viewIn(v, 0L, 0.48f, 0.82f);
    }

    private void haptic(View v) {
        if (!Prefs.haptics(this) || aodDimmed || v == null) return;
        try { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); }
        catch (Exception ignored) {}
    }

    // ---------- ジェスチャー ----------
    private void setupGestures() {
        gestureDetector = new GestureDetector(this,
                new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }

            @Override public boolean onDoubleTap(MotionEvent e) {
                if (!gestureAllowed()) return false;
                haptic(artWrap);
                // ダブルタップの波紋ポップ: ジャケットが沈んで跳ね戻り、
                // 曲名も小さく弾む（再生/一時停止の合図）
                if (bgView != null) {
                    bgView.setScaleX(0.965f);
                    bgView.setScaleY(0.965f);
                    Springs.scale(bgView, 1f, 0.5f, 0.55f);
                }
                pop(title, 1.05f);
                pop(transportRow, 0.94f);
                cmd(1);
                return true;
            }

            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2,
                    float distanceX, float distanceY) {
                if (!gestureAllowed() || e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                // 縦方向が優勢なときだけ音量（横はフリックで曲送り）
                if (Math.abs(dy) > Math.abs(dx) * 1.4f) {
                    // 指の動きにジャケットがわずかに付いてくる
                    // （離すとバネで戻る。音量オーバーレイも連動表示）
                    if (bgView != null) {
                        float ty = Math.max(-dp(26),
                                Math.min(dp(26), dy * 0.12f));
                        bgView.setTranslationY(ty);
                        float sc = 1f + Math.min(0.03f,
                                Math.abs(dy) / dp(900));
                        bgView.setScaleX(sc);
                        bgView.setScaleY(sc);
                    }
                    gestureVolAccum += distanceY;
                    float step = dp(36);
                    while (gestureVolAccum > step) {
                        gestureVolAccum -= step;
                        volume(true);
                    }
                    while (gestureVolAccum < -step) {
                        gestureVolAccum += step;
                        volume(false);
                    }
                    return true;
                }
                return false;
            }

            @Override public boolean onFling(MotionEvent e1, MotionEvent e2,
                    float velocityX, float velocityY) {
                if (!gestureAllowed() || e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) < dp(56) || Math.abs(dx) < Math.abs(dy) * 1.4f
                        || Math.abs(velocityX) < 600f) return false;
                long now = SystemClock.uptimeMillis();
                if (now - lastGestureSkipMs < 400) return true;
                lastGestureSkipMs = now;
                haptic(artWrap);
                // スワイプ方向へジャケット・曲名が流れて消え、
                // 新しい曲が反対側から滑り込んでくる（crossfadeTrack）
                int dir = dx < 0 ? -1 : 1;
                pendingTrackDir = dir;
                pendingTrackDirAtMs = now;
                slideOutForSkip(dir);
                cmd(dx < 0 ? 2 : 0); // 左スワイプ=次の曲 / 右=前の曲
                return true;
            }
        });
        artWrap.setOnTouchListener((v, e) -> {
            if (e.getPointerCount() > 1) return true; // 複数指は誤爆防止で無視
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                gestureVolAccum = 0f;
            }
            if ((e.getActionMasked() == MotionEvent.ACTION_UP
                    || e.getActionMasked() == MotionEvent.ACTION_CANCEL)
                    && bgView != null
                    && bgView.getTranslationY() != 0f) {
                // 縦スワイプ音量で付いてきたジャケットをバネで戻す
                Springs.translationY(bgView, 0f, 0.55f, 0.68f);
                Springs.scale(bgView, 1f, 0.55f, 0.68f);
            }
            return gestureDetector.onTouchEvent(e);
        });
    }

    private boolean gestureAllowed() {
        return Prefs.gestures(this) && !aodDimmed && !wakeTouchSuppress
                && (sheet == null || sheet.getVisibility() != View.VISIBLE)
                && (modeOverlay == null
                        || modeOverlay.getVisibility() != View.VISIBLE);
    }

    // ---------- スリープタイマー ----------
    private void setSleepTimer(int minutes) {
        AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        Intent i = new Intent(this, SleepReceiver.class);
        PendingIntent pi = PendingIntent.getBroadcast(this, 77, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (minutes <= 0) {
            Prefs.setSleepEndMs(this, 0L);
            if (am != null) am.cancel(pi);
            toast("スリープタイマーを解除しました");
        } else {
            long end = System.currentTimeMillis() + minutes * 60_000L;
            Prefs.setSleepEndMs(this, end);
            if (am != null) {
                // 正確アラームの特別許可は取らず、分単位のずれを許容する
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, pi);
            }
            toast(minutes + "分後に再生を止めます");
            islandEvent("スリープ " + minutes + "分");
        }
        haptic(gearBtn);
        updateSleepLabel();
    }

    private void updateSleepLabel() {
        if (sleepLabel == null) return;
        long end = Prefs.sleepEndMs(this);
        long remain = end - System.currentTimeMillis();
        if (end <= 0 || remain <= 0) {
            if (end > 0) Prefs.setSleepEndMs(this, 0L);
            sleepLabel.setVisibility(View.GONE);
            return;
        }
        long min = (remain + 59_999L) / 60_000L;
        String sleepText = "スリープ " + min + "分  ";
        boolean sleepChanged = !sleepText.equals(sleepLabel.getText().toString())
                || sleepLabel.getVisibility() != View.VISIBLE;
        sleepLabel.setText(sleepText);
        sleepLabel.setVisibility(compactMode ? View.GONE : View.VISIBLE);
        if (sleepChanged && resumed && !compactMode) pop(sleepLabel, 1.18f);
    }

    /**
     * スリープ終了30秒前から音量を徐々に下げる（フェードアウト）。
     * 元の音量は保存し、SleepReceiverが一時停止後に復元する。
     * アプリ表示中のみ動作する（画面OFF中は通常どおり停止のみ）。
     */
    private void maybeSleepFade() {
        if (!Prefs.sleepFade(this) || audio == null || !playing) return;
        long end = Prefs.sleepEndMs(this);
        if (end <= 0) return;
        long remain = end - System.currentTimeMillis();
        if (remain > 30_000L || remain <= 0) return;
        try {
            int cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            int orig = Prefs.sleepFadeOrigVol(this);
            if (orig < 0) {
                Prefs.setSleepFadeOrigVol(this, cur);
                orig = cur;
            }
            if (orig <= 1) return;
            float frac = remain / 30_000f; // 1→0
            int target = Math.max(1, Math.round(orig * (0.15f + 0.85f * frac)));
            if (target < cur) {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
                updateVolLabel();
            }
        } catch (Exception ignored) {}
    }

    // ---------- リピート ----------
    private void onRepeat() {
        if (controller == null) { refreshController(); return; }
        if (invokeCustomAction(new String[]{"repeat", "リピート"})) {
            haptic(gearBtn);
            toast("リピートを切り替えました");
        } else {
            toast("このアプリではリピートを使えません");
        }
    }

    // ---------- ナウプレ共有 ----------
    private void shareNowPlaying() {
        if (currentTitle == null || currentTitle.isEmpty()) {
            toast("再生中の曲がありません");
            return;
        }
        String text = "♪ " + currentTitle
                + (currentArtist != null && !currentArtist.isEmpty()
                        ? " / " + currentArtist : "")
                + " #NowPlaying";
        Intent send = new Intent(Intent.ACTION_SEND);
        File card = buildShareCard();
        if (card != null) {
            Uri uri = UpdateFileProvider.shareUriFor(card);
            send.setType("image/png");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_TEXT, text);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newRawUri("", uri));
        } else {
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, text);
        }
        try {
            startActivity(Intent.createChooser(send, "ナウプレを共有"));
        } catch (Exception e) {
            toast("共有できませんでした");
        }
    }

    /** ジャケット＋曲名の正方形共有カード画像を生成する（失敗時null）。 */
    private File buildShareCard() {
        try {
            int size = 1080;
            Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);
            android.graphics.Paint paint =
                    new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            paint.setColor(Color.BLACK);
            canvas.drawRect(0, 0, size, size, paint);
            if (currentArt != null && !currentArt.isRecycled()) {
                float scale = Math.max((float) size / currentArt.getWidth(),
                        (float) size / currentArt.getHeight());
                float w = currentArt.getWidth() * scale;
                float h = currentArt.getHeight() * scale;
                android.graphics.RectF dst = new android.graphics.RectF(
                        (size - w) / 2f, (size - h) * 0.22f,
                        (size + w) / 2f, (size - h) * 0.22f + h);
                paint.setFilterBitmap(true);
                canvas.drawBitmap(currentArt, null, dst, paint);
                paint.setFilterBitmap(false);
            }
            // 下部スクリム
            paint.setShader(new android.graphics.LinearGradient(0, size * 0.45f,
                    0, size, 0x00000000, 0xE6000000,
                    android.graphics.Shader.TileMode.CLAMP));
            canvas.drawRect(0, size * 0.45f, size, size, paint);
            paint.setShader(null);
            int accent = displayedAccent != 0 ? displayedAccent : targetAccent();
            paint.setColor(accent);
            canvas.drawRoundRect(new android.graphics.RectF(64, size - 300, 176, size - 288),
                    6, 6, paint);
            paint.setColor(Color.WHITE);
            paint.setFakeBoldText(true);
            paint.setTextSize(64);
            canvas.drawText(ellipsize(currentTitle, paint, size - 128),
                    64, size - 210, paint);
            paint.setFakeBoldText(false);
            paint.setTextSize(44);
            paint.setColor(0xD9FFFFFF);
            if (currentArtist != null && !currentArtist.isEmpty()) {
                canvas.drawText(ellipsize(currentArtist, paint, size - 128),
                        64, size - 140, paint);
            }
            paint.setTextSize(34);
            paint.setColor(0x99FFFFFF);
            canvas.drawText("FlipMusic JP", 64, size - 72, paint);
            File dir = new File(getCacheDir(), "share");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "nowplaying.png");
            try (FileOutputStream out = new FileOutputStream(f)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    private String ellipsize(String text, android.graphics.Paint paint, float maxW) {
        if (text == null) return "";
        if (paint.measureText(text) <= maxW) return text;
        String t = text;
        while (t.length() > 1 && paint.measureText(t + "…") > maxW) {
            t = t.substring(0, t.length() - 1);
        }
        return t + "…";
    }

    // ---------- 常時オン風オーバーレイ ----------
    private String batteryText() {
        try {
            Intent i = registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i == null) return "";
            int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            if (level < 0 || scale <= 0) return "";
            int pct = level * 100 / scale;
            boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;
            return "バッテリー " + pct + "%" + (charging ? "（充電中）" : "");
        } catch (Exception e) {
            return "";
        }
    }

    private void updateAodOverlay() {
        if (aodClock == null) return;
        aodClock.setText(new SimpleDateFormat("H:mm", Locale.JAPAN)
                .format(new Date()));
        String track = currentTitle != null && !currentTitle.isEmpty()
                ? currentTitle
                        + (currentArtist != null && !currentArtist.isEmpty()
                                ? " / " + currentArtist : "")
                : "";
        String batt = batteryText();
        aodSub.setText(track.isEmpty() ? batt
                : (batt.isEmpty() ? track : track + "　・　" + batt));
    }


    // ---------- 歌詞シート（ボタンで開いたときだけ表示） ----------
    private void buildLyricsSheet() {
        lyricsSheet = new FrameLayout(this);
        lyricsSheet.setVisibility(View.GONE);
        View scrim = new View(this);
        scrim.setBackgroundColor(0x80000000);
        scrim.setOnClickListener(v -> closeLyrics());
        lyricsSheet.addView(scrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        lyricsPanel = new LinearLayout(this);
        lyricsPanel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable panelBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xF71E1E28, 0xF70E0E14});
        panelBg.setShape(GradientDrawable.RECTANGLE);
        float pr = dp(28);
        panelBg.setCornerRadii(new float[]{pr, pr, pr, pr, 0, 0, 0, 0});
        panelBg.setStroke(Math.max(1, dp(1)), 0x59FFFFFF);
        lyricsPanel.setBackground(panelBg);
        FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        lyricsSheet.addView(lyricsPanel, pLp);

        View handle = new View(this);
        handle.setBackground(Appearance.rounded(0x55FFFFFF, dp(999)));
        LinearLayout.LayoutParams hLp =
                new LinearLayout.LayoutParams(dp(44), dp(5));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.setMargins(0, dp(10), 0, dp(4));
        lyricsPanel.addView(handle, hLp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(18), dp(2), dp(10), dp(2));
        lyricsHead = tv("歌詞", 17, Color.WHITE, true);
        lyricsHead.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        lyricsHead.setSingleLine(true);
        lyricsHead.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(lyricsHead, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LiquidTextButton close = new LiquidTextButton(this);
        close.setText("✕");
        close.setTextSize(15);
        close.setAllCaps(false);
        close.setMinWidth(0); close.setMinimumWidth(0);
        close.setMinHeight(0); close.setMinimumHeight(0);
        close.setPadding(0, 0, 0, 0);
        close.setTextColor(Color.WHITE);
        styleLiquid(close, false);
        close.setContentDescription("歌詞を閉じる");
        close.setOnClickListener(v -> closeLyrics());
        head.addView(close, new LinearLayout.LayoutParams(dp(38), dp(38)));
        lyricsPanel.addView(head);

        lyricsStatus = tv("", 13, 0xE6FFFFFF, false);
        lyricsStatus.setGravity(Gravity.LEFT);
        lyricsStatus.setPadding(dp(18), dp(2), dp(18), dp(6));
        lyricsPanel.addView(lyricsStatus);

        lyricsScroll = new ScrollView(this);
        lyricsScroll.setFillViewport(false);
        lyricsScroll.setOnTouchListener((v, e) -> {
            // 手でスクロールしたらしばらく自動スクロールを止める
            lyricsLastTouchMs = SystemClock.uptimeMillis();
            return false;
        });
        lyricsContent = new LinearLayout(this);
        lyricsContent.setOrientation(LinearLayout.VERTICAL);
        lyricsContent.setPadding(dp(18), dp(4), dp(18), dp(28));
        lyricsScroll.addView(lyricsContent);
        lyricsPanel.addView(lyricsScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView source = tv("歌詞データ: LRCLIB（lrclib.net）",
                11, 0x99FFFFFF, false);
        source.setGravity(Gravity.CENTER);
        source.setPadding(0, dp(4), 0, dp(10));
        lyricsPanel.addView(source);

        root.addView(lyricsSheet, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void openLyrics() {
        if (!Prefs.lyricsEnabled(this) || lyricsSheet == null) return;
        haptic(lyricsBtn);
        lyricsOpen = true;
        // カバー画面でも読める高さ（画面の約80%）
        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) lyricsPanel.getLayoutParams();
        int rh = root.getHeight();
        lp.height = rh > 0 ? (int) (rh * (compactMode ? 0.92f : 0.80f))
                : FrameLayout.LayoutParams.WRAP_CONTENT;
        lyricsPanel.setLayoutParams(lp);
        lyricsSheet.setVisibility(View.VISIBLE);
        root.bringChildToFront(lyricsSheet);
        lyricsSheet.setAlpha(0f);
        lyricsPanel.setPivotX(lyricsPanel.getWidth() > 0
                ? lyricsPanel.getWidth() / 2f : root.getWidth() / 2f);
        lyricsPanel.setPivotY(lyricsPanel.getHeight() > 0
                ? lyricsPanel.getHeight() : root.getHeight());
        lyricsPanel.setScaleX(0.92f);
        lyricsPanel.setScaleY(0.94f);
        lyricsPanel.setTranslationY(dp(24));
        Springs.alpha(lyricsSheet, 1f, 0.35f, 1f, null);
        Springs.viewIn(lyricsPanel, 0L, 0.5f, 0.84f);
        floatIn(lyricsHead);
        fetchLyrics();
    }

    private void closeLyrics() {
        if (!lyricsOpen) return;
        lyricsOpen = false;
        lyricsSeq++; // 取得中なら結果を捨てる
        Springs.alpha(lyricsSheet, 0f, 0.32f, 1f,
                () -> { if (!lyricsOpen) lyricsSheet.setVisibility(View.GONE); });
        Springs.scale(lyricsPanel, 0.96f, 0.38f, 0.9f);
        Springs.translationY(lyricsPanel, dp(28), 0.38f, 0.92f);
        resetAodIdleTimer();
    }

    private String lyricsKey() {
        return currentTitle + "\n" + currentArtist + "\n" + durationMs;
    }

    /** 開いている間だけ取得する。同じ曲なら表示済みデータを再利用。 */
    private void fetchLyrics() {
        if (!lyricsOpen) return;
        lyricsHead.setText(currentTitle.isEmpty() ? "歌詞"
                : currentTitle + (currentArtist.isEmpty()
                        ? "" : " / " + currentArtist));
        if (currentTitle.isEmpty()) {
            lyricsData = null;
            lyricsTrackKey = "";
            renderLyrics();
            return;
        }
        String key = lyricsKey();
        if (key.equals(lyricsTrackKey) && lyricsData != null) {
            renderLyrics();
            return;
        }
        lyricsTrackKey = key;
        lyricsData = null;
        lyricsStatus.setText("歌詞を読み込み中…");
        lyricsContent.removeAllViews();
        lyricsLineViews.clear();
        lyricsCurrentIndex = -2;
        final int seq = ++lyricsSeq;
        final String t = currentTitle, a = currentArtist, alb = currentAlbum;
        final long dur = durationMs;
        lyricsExecutor.execute(() -> {
            Lyrics.Result r = Lyrics.fetch(this, t, a, alb, dur);
            runOnUiThread(() -> {
                if (seq != lyricsSeq || !lyricsOpen) return;
                if (!key.equals(lyricsKey())) return;
                lyricsData = r;
                renderLyrics();
            });
        });
    }

    private void renderLyrics() {
        if (lyricsContent == null) return;
        if (lyricsOpen) floatIn(lyricsStatus);
        lyricsContent.removeAllViews();
        lyricsLineViews.clear();
        lyricsCurrentIndex = -2;
        if (currentTitle.isEmpty()) {
            lyricsStatus.setText("再生中の曲がありません");
            return;
        }
        if (lyricsData == null) {
            lyricsStatus.setText("歌詞を読み込み中…");
            return;
        }
        float[] sizes = {15f, 18f, 21f};
        float sp = sizes[Prefs.lyricsTextSize(this)];
        if (coverMode) sp -= 1f;
        if (!lyricsData.synced.isEmpty()) {
            lyricsStatus.setText("同期歌詞（現在行をハイライトします）");
            int li = 0;
            for (Lyrics.Line line : lyricsData.synced) {
                TextView tv = lyricsLineView(
                        line.text.isEmpty() ? "♪" : line.text, sp);
                lyricsContent.addView(tv);
                lyricsLineViews.add(tv);
                if (li < 16) {
                    tv.setAlpha(0f);
                    tv.setTranslationY(dp(14));
                    Springs.viewIn(tv, li * 28L, 0.5f, 0.84f);
                }
                li++;
            }
            lyricsScroll.post(() -> {
                updateProgress();
                if (lyricsCurrentIndex < 0) lyricsScroll.scrollTo(0, 0);
            });
        } else if (lyricsData.plain != null) {
            lyricsStatus.setText("歌詞（同期なし）");
            int li = 0;
            for (String line : lyricsData.plain.split("\n")) {
                TextView tv = lyricsLineView(
                        line.trim().isEmpty() ? " " : line, sp);
                tv.setTextColor(0xE6FFFFFF);
                lyricsContent.addView(tv);
                if (li < 16) {
                    tv.setAlpha(0f);
                    tv.setTranslationY(dp(14));
                    Springs.viewIn(tv, li * 28L, 0.5f, 0.84f);
                }
                li++;
            }
            lyricsScroll.post(() -> lyricsScroll.scrollTo(0, 0));
        } else if (lyricsData.instrumental) {
            lyricsStatus.setText("インストゥルメンタル曲のため歌詞はありません");
        } else if (lyricsData.rateLimited) {
            lyricsStatus.setText("取得が混み合っています。少し待ってから"
                    + "もう一度開いてください");
        } else if (lyricsData.error != null) {
            lyricsStatus.setText(lyricsData.error);
        } else {
            lyricsStatus.setText("歌詞が見つかりませんでした");
        }
    }

    private TextView lyricsLineView(String text, float sp) {
        TextView tv = tv(text, sp, 0x8CFFFFFF, false);
        tv.setGravity(Gravity.CENTER);
        tv.setLineSpacing(dp(4), 1.15f);
        tv.setPadding(dp(10), dp(7), dp(10), dp(7));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(2), 0, dp(2));
        tv.setLayoutParams(lp);
        return tv;
    }

    /** 同期歌詞の現在行ハイライト＋自動スクロール。 */
    private void updateLyricsPosition(long posMs) {
        if (lyricsData == null || lyricsData.synced.isEmpty()
                || lyricsLineViews.isEmpty()) return;
        int lo = 0, hi = lyricsData.synced.size() - 1, idx = -1;
        while (lo <= hi) {
            int mid = (lo + hi) / 2;
            if (lyricsData.synced.get(mid).timeMs <= posMs) {
                idx = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        if (idx == lyricsCurrentIndex) return;
        int accent = displayedAccent != 0
                ? displayedAccent : Appearance.accent(this);
        if (lyricsCurrentIndex >= 0
                && lyricsCurrentIndex < lyricsLineViews.size()) {
            TextView old = lyricsLineViews.get(lyricsCurrentIndex);
            old.setTextColor(0x8CFFFFFF);
            old.setTypeface(android.graphics.Typeface.DEFAULT);
            old.setBackground(null);
            Springs.scale(old, 1f, 0.45f, 0.85f);
            Springs.alpha(old, 1f, 0.4f, 1f, null);
            for (int d = -1; d <= 1; d += 2) {
                int n = lyricsCurrentIndex + d;
                if (n >= 0 && n < lyricsLineViews.size() && n != idx) {
                    TextView nb = lyricsLineViews.get(n);
                    nb.setTextColor(0x8CFFFFFF);
                    Springs.scale(nb, 1f, 0.45f, 0.85f);
                }
            }
        }
        lyricsCurrentIndex = idx;
        if (idx < 0 || idx >= lyricsLineViews.size()) return;
        TextView cur = lyricsLineViews.get(idx);
        cur.setTextColor(Color.WHITE);
        cur.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        cur.setBackground(Appearance.rounded(
                Appearance.withAlpha(accent, 0x59), dp(14)));
        // 現在行は小さく膨らんで弾み、前後行は少しだけ明るくする
        cur.setScaleX(0.96f);
        cur.setScaleY(0.96f);
        Springs.scale(cur, 1.04f, 0.48f, 0.68f);
        for (int d = -1; d <= 1; d += 2) {
            int n = idx + d;
            if (n >= 0 && n < lyricsLineViews.size()) {
                TextView nb = lyricsLineViews.get(n);
                nb.setTextColor(0xC7FFFFFF);
                Springs.scale(nb, 1.01f, 0.45f, 0.85f);
            }
        }
        // 手でスクロールした直後は自動スクロールしない
        if (SystemClock.uptimeMillis() - lyricsLastTouchMs < 4000) return;
        lyricsScroll.post(() -> {
            if (!lyricsOpen) return;
            int y = cur.getTop() - lyricsScroll.getHeight() / 2
                    + cur.getHeight() / 2;
            lyricsScroll.smoothScrollTo(0, Math.max(0, y));
        });
    }

    // ---------- 設定シート ----------
    private void buildSheet() {
        sheet = new FrameLayout(this);
        sheet.setVisibility(View.GONE);
        View scrim = new View(this);
        scrim.setBackgroundColor(0x66000000);
        scrim.setOnClickListener(v -> toggleSheet());
        sheet.addView(scrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        // 設定シートは不透明度を上げたガラス（上辺ハイライトのみ効かせる）
        GradientDrawable panelBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xF71E1E28, 0xF70E0E14});
        panelBg.setShape(GradientDrawable.RECTANGLE);
        float pr = dp(28);
        panelBg.setCornerRadii(new float[]{pr, pr, pr, pr, 0, 0, 0, 0});
        panelBg.setStroke(Math.max(1, dp(1)), 0x59FFFFFF);
        panel.setBackground(panelBg);
        FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        sheet.addView(panel, pLp);

        // ハンドル＋タイトル
        View handle = new View(this);
        handle.setBackground(Appearance.rounded(0x55FFFFFF, dp(999)));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(44), dp(5));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.setMargins(0, dp(10), 0, dp(4));
        panel.addView(handle, hLp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(18), dp(2), dp(10), dp(2));
        TextView headTitle = tv("カスタマイズ", 18, Color.WHITE, true);
        headTitle.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        head.addView(headTitle, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LiquidTextButton close = new LiquidTextButton(this);
        close.setText("✕");
        close.setTextSize(15);
        close.setAllCaps(false);
        close.setMinWidth(0); close.setMinimumWidth(0);
        close.setMinHeight(0); close.setMinimumHeight(0);
        close.setPadding(0, 0, 0, 0);
        close.setTextColor(Color.WHITE);
        styleLiquid(close, false);
        close.setContentDescription("閉じる");
        close.setOnClickListener(v -> toggleSheet());
        head.addView(close, new LinearLayout.LayoutParams(dp(38), dp(38)));
        panel.addView(head);

        sheetScroll = new ScrollView(this);
        sheetScroll.setFillViewport(false);
        sheetContent = new LinearLayout(this);
        sheetContent.setOrientation(LinearLayout.VERTICAL);
        sheetContent.setPadding(dp(18), dp(4), dp(18), dp(20));
        sheetScroll.addView(sheetContent);
        panel.addView(sheetScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(sheet, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void toggleSheet() {
        boolean show = sheet.getVisibility() != View.VISIBLE;
        settingsOpen = show;
        IslandController.refreshAll();
        if (show) {
            // 設定シート表示中はアイランドを隠す（重なって読みにくいため）
            islandPreviewing = false;
            handler.removeCallbacks(collapseIslandRunnable);
            if (island != null) {
                island.collapse();
                island.setVisibility(View.GONE);
            }
            buildSettingsContent();
            // 上部にプレビューが見える高さ（画面の約68%）
            LinearLayout panel = (LinearLayout) sheet.getChildAt(1);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) panel.getLayoutParams();
            int rh = root.getHeight();
            lp.height = rh > 0 ? (int) (rh * 0.68f)
                    : FrameLayout.LayoutParams.WRAP_CONTENT;
            panel.setLayoutParams(lp);
            sheet.setVisibility(View.VISIBLE);
            if (root != null) root.bringChildToFront(sheet);
            sheet.setAlpha(0f);
            // 小さいピルから膨らむ出現モーフ
            panel.setPivotX(panel.getWidth() > 0 ? panel.getWidth() / 2f
                    : root.getWidth() / 2f);
            panel.setPivotY(panel.getHeight() > 0 ? panel.getHeight()
                    : root.getHeight());
            panel.setScaleX(0.92f);
            panel.setScaleY(0.94f);
            panel.setTranslationY(dp(24));
            Springs.alpha(sheet, 1f, 0.35f, 1f, null);
            Springs.viewIn(panel, 0L, 0.5f, 0.84f);
            // 中身も上から順にわずかに遅れて浮かび上がる
            if (sheetContent != null) {
                int n = Math.min(sheetContent.getChildCount(), 16);
                for (int i = 0; i < n; i++) {
                    View child = sheetContent.getChildAt(i);
                    child.setAlpha(0f);
                    child.setTranslationY(dp(12));
                    Springs.viewIn(child, 30L + i * 22L, 0.48f, 0.88f);
                }
            }
        } else {
            islandPreviewing = false;
            // 閉じるときも小さく沈んで消える（出現モーフの逆再生）
            LinearLayout panel = (LinearLayout) sheet.getChildAt(1);
            Springs.alpha(sheet, 0f, 0.32f, 1f,
                    () -> { if (!settingsOpen) sheet.setVisibility(View.GONE); });
            Springs.scale(panel, 0.96f, 0.38f, 0.9f);
            Springs.translationY(panel, dp(28), 0.38f, 0.92f);
            applyAppearance(); // アイランド表示を戻す
            resetAodIdleTimer();
        }
    }

    /** ボタン類すべてを現在のボタンスタイル（既定リキッド）で統一する。 */
    private void styleLiquid(LiquidTextButton btn, boolean selected) {
        if (btn == null) return;
        btn.setLiquidStyle(Prefs.btnStyle(this), glassBackdrop,
                displayedAccent != 0 ? displayedAccent : Appearance.accent(this),
                selected);
    }

    private TextView sectionLabel(String s) {
        TextView t = tv(s, 12, 0xE6FFFFFF, true);
        t.setGravity(Gravity.LEFT);
        t.setLetterSpacing(0.12f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(16), 0, dp(8));
        t.setLayoutParams(lp);
        return t;
    }

    /** チップ（選択肢ボタン）の行を3個ずつ並べる。 */
    private void addChips(LinearLayout parent, String[] labels, int selected,
                          IntCallback onPick) {
        LinearLayout row = null;
        for (int i = 0; i < labels.length; i++) {
            if (i % 3 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                parent.addView(row);
            }
            final int idx = i;
            LiquidTextButton chip = new LiquidTextButton(this);
            boolean sel = i == selected;
            chip.setText(sel ? "✓ " + labels[i] : labels[i]);
            chip.setTextSize(sel ? 13.5f : 13f);
            if (sel) {
                chip.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            }
            chip.setAllCaps(false);
            chip.setMinHeight(0); chip.setMinimumHeight(0);
            chip.setMinWidth(0); chip.setMinimumWidth(0);
            chip.setPadding(dp(2), dp(8), dp(2), dp(8));
            chip.setSingleLine(true);
            int accent = Appearance.accent(this);
            chip.setTextColor(sel ? Color.WHITE : 0xE6FFFFFF);
            chip.setContentDescription(labels[i]
                    + (sel ? "（選択中）" : ""));
            styleLiquid(chip, sel);
            chip.setOnClickListener(v -> { pop(chip, 0.9f); onPick.run(idx); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            row.addView(chip, lp);
        }
        // 端数行の余白埋め
        if (row != null && labels.length % 3 != 0) {
            for (int i = labels.length % 3; i < 3; i++) {
                View sp = new View(this);
                row.addView(sp, new LinearLayout.LayoutParams(0, dp(42), 1f));
            }
        }
    }

    private void addToggle(LinearLayout parent, String label, boolean checked,
                           BoolCallback onChange) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(6), dp(2), dp(6));
        TextView t = tv(label, 15, Color.WHITE, false);
        t.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        row.addView(t, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(checked);
        int accent = Appearance.accent(this);
        // つまみはガラス球風、トラックは溝（リキッド素材に統一）
        GradientDrawable thumb = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFFFFFFFF, 0xE6FFFFFF, 0x99FFFFFF});
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setStroke(Math.max(1, dp(1)), 0x8CFFFFFF);
        sw.setThumbDrawable(thumb);
        GradientDrawable trackOn = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Appearance.withAlpha(accent, 0xCC),
                        Appearance.withAlpha(accent, 0x73)});
        trackOn.setCornerRadius(dp(999));
        trackOn.setStroke(Math.max(1, dp(1)), 0x59FFFFFF);
        GradientDrawable trackOff = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x33FFFFFF, 0x14FFFFFF});
        trackOff.setCornerRadius(dp(999));
        trackOff.setStroke(Math.max(1, dp(1)), 0x33FFFFFF);
        android.graphics.drawable.StateListDrawable track =
                new android.graphics.drawable.StateListDrawable();
        track.addState(new int[]{android.R.attr.state_checked}, trackOn);
        track.addState(new int[]{}, trackOff);
        sw.setTrackDrawable(track);
        sw.setThumbTintList(null);
        sw.setTrackTintList(null);
        sw.setOnCheckedChangeListener((v, c) -> { pop(sw, 1.18f); onChange.run(c); });
        row.addView(sw);
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        parent.addView(row);
    }

    /** ラベル＋現在値＋スライダーの行（アイランド位置調節用）。 */
    private void addSliderRow(LinearLayout parent, String label,
                              int min, int max, int value, String unit,
                              IntCallback onChange) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(2), dp(6), dp(2), 0);
        TextView t = tv(label, 15, Color.WHITE, false);
        t.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        head.addView(t, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = tv(value + unit, 13, 0xE6FFFFFF, false);
        val.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        head.addView(val);
        parent.addView(head);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min);
        bar.setProgress(value - min);
        int accent = Appearance.accent(this);
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p,
                                                    boolean fromUser) {
                if (!fromUser) return;
                int v = min + p;
                if (!(v + unit).equals(val.getText().toString())) {
                    val.setText(v + unit);
                    pop(val, 1.12f);
                }
                onChange.run(v);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        parent.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private void rebuildSettingsKeepingScroll() {
        int y = sheetScroll != null ? sheetScroll.getScrollY() : 0;
        buildSettingsContent();
        if (sheetScroll != null) sheetScroll.post(() -> sheetScroll.scrollTo(0, y));
    }

    /** 最近聴いた曲＋よく聴く曲（端末内保存のみ、外部送信なし）。 */
    private void addHistoryViews(LinearLayout parent) {
        String raw = Prefs.historyRaw(this);
        java.util.List<String[]> entries = new java.util.ArrayList<>();
        if (!raw.isEmpty()) {
            for (String line : raw.split("\n")) {
                String[] f = line.split("\t", -1);
                if (f.length >= 3) entries.add(f);
            }
        }
        if (entries.isEmpty()) {
            TextView none = tv("まだ履歴がありません。曲を再生するとここに残ります。",
                    12, 0xCCFFFFFF, false);
            none.setGravity(Gravity.LEFT);
            parent.addView(none);
            return;
        }
        int shown = 0;
        for (String[] f : entries) {
            if (shown >= 8) break;
            TextView row = tv("・" + f[1]
                    + (f[2].isEmpty() ? "" : " / " + f[2]), 13, 0xE6FFFFFF, false);
            row.setGravity(Gravity.LEFT);
            row.setSingleLine(true);
            row.setEllipsize(TextUtils.TruncateAt.END);
            row.setPadding(0, dp(3), 0, dp(3));
            parent.addView(row);
            shown++;
        }
        // よく聴く曲（履歴内の出現回数順）
        java.util.Map<String, Integer> counts = new java.util.HashMap<>();
        for (String[] f : entries) {
            String key = f[1] + (f[2].isEmpty() ? "" : " / " + f[2]);
            Integer c = counts.get(key);
            counts.put(key, c != null ? c + 1 : 1);
        }
        java.util.List<java.util.Map.Entry<String, Integer>> sorted =
                new java.util.ArrayList<>(counts.entrySet());
        java.util.Collections.sort(sorted,
                (a, b) -> Integer.compare(b.getValue(), a.getValue()));
        if (!sorted.isEmpty() && sorted.get(0).getValue() >= 2) {
            TextView head = tv("よく聴く曲", 12, 0xBFFFFFFF, true);
            head.setGravity(Gravity.LEFT);
            head.setLetterSpacing(0.12f);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            hLp.setMargins(0, dp(12), 0, dp(4));
            head.setLayoutParams(hLp);
            parent.addView(head);
            int n = 0;
            for (java.util.Map.Entry<String, Integer> e : sorted) {
                if (n >= 5 || e.getValue() < 2) break;
                TextView row = tv((n + 1) + ". " + e.getKey()
                        + "（" + e.getValue() + "回）", 13, 0xE6FFFFFF, false);
                row.setGravity(Gravity.LEFT);
                row.setSingleLine(true);
                row.setEllipsize(TextUtils.TruncateAt.END);
                row.setPadding(0, dp(3), 0, dp(3));
                parent.addView(row);
                n++;
            }
        }
        LiquidTextButton clearBtn = new LiquidTextButton(this);
        clearBtn.setText("履歴を消す");
        clearBtn.setTextSize(13);
        clearBtn.setAllCaps(false);
        clearBtn.setTextColor(0xE6FFFFFF);
        styleLiquid(clearBtn, false);
        clearBtn.setOnClickListener(v -> {
            Prefs.clearHistory(this);
            rebuildSettingsKeepingScroll();
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42));
        cLp.setMargins(0, dp(8), 0, 0);
        parent.addView(clearBtn, cLp);
        TextView histNote = tv("履歴はこの端末の中だけに保存されます。",
                11, 0xCCFFFFFF, false);
        histNote.setGravity(Gravity.LEFT);
        parent.addView(histNote);
    }

    private void buildSettingsContent() {
        sheetContent.removeAllViews();
        int accent = Appearance.accent(this);

        // 機種モード（初回選択はここでいつでも変更できる）
        sheetContent.addView(sectionLabel("機種モード"));
        int curMode = Prefs.deviceMode(this);
        addChips(sheetContent,
                new String[]{"Flip5/6/7", "Flip4以前", "その他"},
                curMode < 0 ? 0 : curMode, idx -> {
                    Prefs.setDeviceMode(this, idx);
                    compactMode = idx == Prefs.MODE_FLIP4;
                    applyAppearance();
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                    rebuildSettingsKeepingScroll();
                });
        TextView modeNote = tv("Flip4以前は小さいカバー画面（1.9インチ）向けの"
                + "コンパクトレイアウトになります。",
                11, 0xCCFFFFFF, false);
        modeNote.setGravity(Gravity.LEFT);
        sheetContent.addView(modeNote);
        LiquidTextButton wizardBtn = new LiquidTextButton(this);
        wizardBtn.setText("初回セットアップをもう一度やる");
        wizardBtn.setTextSize(14);
        wizardBtn.setAllCaps(false);
        wizardBtn.setTextColor(Color.WHITE);
        styleLiquid(wizardBtn, false);
        wizardBtn.setOnClickListener(v -> {
            toggleSheet();
            startWizard(0);
        });
        LinearLayout.LayoutParams wLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        wLp.setMargins(0, dp(6), 0, 0);
        sheetContent.addView(wizardBtn, wLp);

        // テーマ
        sheetContent.addView(sectionLabel("テーマ"));
        String[] themeNames = new String[Appearance.THEMES.length];
        for (int i = 0; i < themeNames.length; i++) themeNames[i] = Appearance.THEMES[i].name;
        addChips(sheetContent, themeNames, Prefs.theme(this), idx -> {
            Prefs.setTheme(this, idx);
            Prefs.setAccent(this, -1);
            applyAppearance();
            rebuildSettingsKeepingScroll();
        });

        // アクセントカラー
        sheetContent.addView(sectionLabel("アクセントカラー"));
        addToggle(sheetContent, "ジャケット連動カラー", Prefs.artAccent(this), c -> {
            Prefs.setArtAccent(this, c);
            applyAppearance();
            rebuildSettingsKeepingScroll();
        });
        LinearLayout swRow = new LinearLayout(this);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setGravity(Gravity.CENTER);
        for (int i = 0; i < Appearance.ACCENTS.length; i++) {
            final int idx = i;
            FrameLayout cell = new FrameLayout(this);
            View dot = new View(this);
            boolean sel = Prefs.accent(this) == idx;
            dot.setBackground(Appearance.oval(Appearance.ACCENTS[i],
                    sel ? dp(3) : dp(1), sel ? Color.WHITE : 0x44FFFFFF));
            FrameLayout.LayoutParams dLp = new FrameLayout.LayoutParams(dp(36), dp(36));
            dLp.gravity = Gravity.CENTER;
            cell.addView(dot, dLp);
            if (sel) {
                TextView check = tv("✓", 16, Color.WHITE, true);
            check.setShadowLayer(dp(2), 0, dp(1), 0xB3000000);
                cell.addView(check, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
            }
            cell.setContentDescription(Appearance.ACCENT_NAMES[i]);
            // 連動ONの間は手動色を淡く表示。タップしたら連動を切ってその色にする
            cell.setAlpha(Prefs.artAccent(this) ? 0.38f : 1f);
            cell.setOnClickListener(v -> {
                Prefs.setArtAccent(this, false);
                Prefs.setAccent(this, idx);
                applyAppearance();
                rebuildSettingsKeepingScroll();
            });
            swRow.addView(cell, new LinearLayout.LayoutParams(0, dp(46), 1f));
        }
        sheetContent.addView(swRow);
        TextView accentNote = tv(Prefs.artAccent(this)
                        ? "曲のジャケットから色を自動で合わせます（色味の薄いジャケットでは"
                                + "手動色のまま）。下の色を選ぶと連動はOFFになります。"
                        : "テーマ既定に戻すにはテーマを選び直してください",
                11, 0xCCFFFFFF, false);
        accentNote.setGravity(Gravity.LEFT);
        sheetContent.addView(accentNote);

        // 背景
        sheetContent.addView(sectionLabel("背景"));
        addChips(sheetContent,
                new String[]{"ジャケット全面", "ジャケットぼかし", "グラデーション", "純黒"},
                bgChipIndex(), idx -> {
                    int[] styles = {3, 2, 1, 0};
                    Prefs.setBgStyle(this, styles[idx]);
                    applyAppearance();
                    rebuildSettingsKeepingScroll();
                });

        TextView artNote = tv("ジャケットは曲ごとに自動で高解像度化します"
                + "（大きい画像が取得できる場合はそちらを使い、"
                + "アップスケーリング＋シャープニングも行います）。"
                + "元画像自体の解像度が低い場合は、処理しても"
                + "本来無い細部までは復元できません。",
                11, 0xCCFFFFFF, false);
        artNote.setGravity(Gravity.LEFT);
        sheetContent.addView(artNote);
        TextView artDiagView = tv(artDiag, 11, 0x99FFFFFF, false);
        artDiagView.setGravity(Gravity.LEFT);
        sheetContent.addView(artDiagView);

        // ボタン
        sheetContent.addView(sectionLabel("ボタンスタイル"));
        addChips(sheetContent, new String[]{"標準", "ガラス", "リキッド"},
                Prefs.btnStyle(this), idx -> {
            Prefs.setBtnStyle(this, idx);
            applyAppearance();
            rebuildSettingsKeepingScroll();
        });
        TextView btnStyleNote = tv("リキッドは液体ガラス風の質感です。中心はほぼ等倍で、"
                + "縁だけが強く屈折し、下地の明るさでガラスの色が反転します。"
                + "進行バー・音量オーバーレイ・設定シートも同じ素材にそろいます。",
                11, 0xCCFFFFFF, false);
        btnStyleNote.setGravity(Gravity.LEFT);
        sheetContent.addView(btnStyleNote);
        sheetContent.addView(sectionLabel("ボタンの形"));
        addChips(sheetContent, new String[]{"丸", "角丸四角"}, Prefs.btnShape(this), idx -> {
            Prefs.setBtnShape(this, idx);
            applyAppearance();
            rebuildSettingsKeepingScroll();
        });
        sheetContent.addView(sectionLabel("ボタンサイズ"));
        addChips(sheetContent, new String[]{"小", "中", "大"}, Prefs.btnSize(this), idx -> {
            Prefs.setBtnSize(this, idx);
            applyAppearance();
            rebuildSettingsKeepingScroll();
        });
        sheetContent.addView(sectionLabel("曲名の大きさ"));
        addChips(sheetContent, new String[]{"小", "中", "大"}, Prefs.titleSize(this), idx -> {
            Prefs.setTitleSize(this, idx);
            applyAppearance();
            rebuildSettingsKeepingScroll();
        });

        sheetContent.addView(sectionLabel("進行バーのスタイル"));
        addChips(sheetContent, new String[]{"ウェーブ", "シンプル"},
                Prefs.progressStyle(this), idx -> {
                    Prefs.setProgressStyle(this, idx);
                    applyAppearance();
                    rebuildSettingsKeepingScroll();
                });

        // 表示項目
        sheetContent.addView(sectionLabel("表示項目"));
        addToggle(sheetContent, "時計", Prefs.showClock(this), c -> {
            Prefs.setShowClock(this, c); applyAppearance();
        });
        addToggle(sheetContent, "アーティスト名", Prefs.showArtist(this), c -> {
            Prefs.setShowArtist(this, c); applyAppearance();
        });
        addToggle(sheetContent, "進行バー", Prefs.showSeek(this), c -> {
            Prefs.setShowSeek(this, c); applyAppearance();
        });
        addToggle(sheetContent, "音量ボタン", Prefs.showVolume(this), c -> {
            Prefs.setShowVolume(this, c); applyAppearance();
        });

        // 歌詞（オプション。既定OFF、歌詞ボタンで開いたときだけ取得・表示）
        sheetContent.addView(sectionLabel("歌詞"));
        addToggle(sheetContent, "歌詞ボタンを使う",
                Prefs.lyricsEnabled(this), c -> {
                    Prefs.setLyricsEnabled(this, c);
                    applyAppearance();
                    rebuildSettingsKeepingScroll();
                });
        if (Prefs.lyricsEnabled(this)) {
            sheetContent.addView(tv("歌詞の文字サイズ", 13, 0xE6FFFFFF, false));
            addChips(sheetContent, new String[]{"小", "中", "大"},
                    Prefs.lyricsTextSize(this), idx -> {
                        Prefs.setLyricsTextSize(this, idx);
                        if (lyricsOpen) renderLyrics();
                        rebuildSettingsKeepingScroll();
                    });
        }
        TextView lyricsNote = tv("上部の「歌詞」ボタンを押したときだけ、"
                + "再生中の曲の歌詞をLRCLIB（lrclib.net）から取得して表示します。"
                + "同期歌詞がある曲は現在行がハイライトされ自動でスクロールします。"
                + "歌詞が登録されていない曲では見つかりません。"
                + "取得した歌詞は端末内にキャッシュされます。",
                11, 0xCCFFFFFF, false);
        lyricsNote.setGravity(Gravity.LEFT);
        sheetContent.addView(lyricsNote);
        if (Prefs.lyricsEnabled(this)) {
            LiquidTextButton lyricsCacheBtn = new LiquidTextButton(this);
            lyricsCacheBtn.setText("歌詞キャッシュを消す");
            lyricsCacheBtn.setTextSize(13);
            lyricsCacheBtn.setAllCaps(false);
            lyricsCacheBtn.setTextColor(0xE6FFFFFF);
            styleLiquid(lyricsCacheBtn, false);
            lyricsCacheBtn.setOnClickListener(v -> {
                Lyrics.clearCache(this);
                lyricsData = null;
                lyricsTrackKey = "";
                toast("歌詞キャッシュを消しました");
            });
            LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(42));
            lcLp.setMargins(0, dp(8), 0, 0);
            sheetContent.addView(lyricsCacheBtn, lcLp);
        }

        sheetContent.addView(sectionLabel("オーディオビジュアライザー"));
        addToggle(sheetContent, "ビジュアライザーを表示", Prefs.vizEnabled(this), c -> {
            Prefs.setVizEnabled(this, c);
            applyAppearance();
            rebuildSettingsKeepingScroll();
        });
        addChips(sheetContent, new String[]{"バー", "グロー", "両方"},
                Prefs.vizStyle(this), idx -> {
                    Prefs.setVizStyle(this, idx);
                    applyAppearance();
                    rebuildSettingsKeepingScroll();
                });
        sheetContent.addView(tv("音の取り方", 13, 0xE6FFFFFF, false));
        addChips(sheetContent,
                new String[]{"シミュレーション", "実音声（マイク）",
                        "Shizuku（マイク不要）"},
                Prefs.vizSource(this), this::onVizSourceSelected);
        String vizState;
        if (visualizer.isShizukuActive()) {
            vizState = "現在: Shizuku経由の実音声で動いています"
                    + "（アプリにマイク権限は不要、録音・保存はしません）。";
        } else if (visualizer.isRealActive()) {
            vizState = "現在: 実音声の波形で動いています（録音・保存はしません）。";
        } else if (Prefs.vizSource(this) == 2
                && !ShizukuHelper.isGranted(this)) {
            vizState = "現在: Shizukuが未許可のためシミュレーション表示です。"
                    + "下の「Shizuku連携」で許可すると、マイク権限なしで"
                    + "実音声に反応します。";
        } else if (Prefs.vizSource(this) == 2
                && visualizer.shizukuError() != null) {
            vizState = "現在: Shizuku経由で波形が取れずシミュレーション表示です"
                    + "（" + visualizer.shizukuError() + "）。";
        } else {
            vizState = "現在: 再生状態に連動するシミュレーション表示です"
                    + "（実際の音声解析ではありません）。"
                    + "実音声モードでも、端末によっては波形が取れず"
                    + "シミュレーションになることがあります。";
        }
        TextView vizNote = tv(vizState, 11, 0xCCFFFFFF, false);
        vizNote.setGravity(Gravity.LEFT);
        sheetContent.addView(vizNote);
        // 個人調整スライダー（動かすと即反映・保存）
        addSliderRow(sheetContent, "ビジュアライザーの高さ", 30, 200,
                Prefs.vizHeight(this), "%", v -> {
                    Prefs.setVizHeight(this, v); applyAppearance();
                });
        addSliderRow(sheetContent, "ビジュアライザーの太さ", 30, 200,
                Prefs.vizThick(this), "%", v -> {
                    Prefs.setVizThick(this, v); applyAppearance();
                });
        addSliderRow(sheetContent, "ビジュアライザーの感度", 30, 200,
                Prefs.vizSens(this), "%", v -> {
                    Prefs.setVizSens(this, v); applyAppearance();
                });
        addSliderRow(sheetContent, "ビジュアライザーの濃さ", 30, 200,
                Prefs.vizAlpha(this), "%", v -> {
                    Prefs.setVizAlpha(this, v); applyAppearance();
                });
        addSliderRow(sheetContent, "ビジュアライザーの速度", 30, 200,
                Prefs.vizSpeed(this), "%", v -> {
                    Prefs.setVizSpeed(this, v); applyAppearance();
                });

        sheetContent.addView(sectionLabel("常時オン風モード"));
        addToggle(sheetContent, "無操作15秒で減光して常時表示", Prefs.aodMode(this), c -> {
            Prefs.setAodMode(this, c);
            if (c) resetAodIdleTimer();
            else exitAodDim();
        });
        TextView aodNote = tv("SamsungのAODそのものではありません（他社アプリはAODに出せないため）。"
                + "この画面を表示中、無操作で暗くなり、焼き付き対策に表示位置が少しずつずれます。"
                + "タッチで元に戻ります。電池消費は増えます。",
                11, 0xCCFFFFFF, false);
        aodNote.setGravity(Gravity.LEFT);
        sheetContent.addView(aodNote);
        addToggle(sheetContent, "Shizukuで常時オンを補助",
                Prefs.aodShizuku(this), c -> {
                    Prefs.setAodShizuku(this, c);
                    if (c) {
                        if (!Prefs.aodMode(this)) {
                            Prefs.setAodMode(this, true);
                            resetAodIdleTimer();
                        }
                        AutoShowService.start(this);
                        if (ShizukuHelper.isGranted(this)) {
                            ShizukuHelper.applyAodAssist(this, msg -> {
                                toast(msg);
                                rebuildSettingsKeepingScroll();
                            });
                        } else {
                            toast("Shizukuの許可が必要です");
                            ShizukuHelper.requestPermission(this, msg -> {
                                if (ShizukuHelper.isGranted(this)) {
                                    ShizukuHelper.applyAodAssist(this,
                                            m2 -> toast(m2));
                                } else {
                                    toast(msg);
                                }
                                rebuildSettingsKeepingScroll();
                            });
                        }
                    } else {
                        toast("常時オン補助をOFFにしました"
                                + "（システムAOD設定は戻しません）");
                    }
                    rebuildSettingsKeepingScroll();
                });
        TextView aodShizukuNote = tv("Shizuku許可済みのときだけ、システムの"
                + "AOD／ambient表示設定を有効化し、再生中に画面が消えたら"
                + "減光画面（時刻・曲名・バッテリー）で即時復帰します。"
                + "Samsung AODそのものにこのアプリを表示するものではなく、"
                + "カバー画面のAODにも曲情報は出せません。復帰直後に電源で"
                + "消すと10分間は復帰しません。電池消費は増えます。",
                11, 0xCCFFFFFF, false);
        aodShizukuNote.setGravity(Gravity.LEFT);
        sheetContent.addView(aodShizukuNote);

        // スリープタイマー
        sheetContent.addView(sectionLabel("スリープタイマー"));
        int[] sleepMins = {0, 15, 30, 45, 60};
        long sleepRemain = Prefs.sleepEndMs(this) - System.currentTimeMillis();
        int sleepSel = 0;
        if (sleepRemain > 0) {
            long remainMin = (sleepRemain + 59_999L) / 60_000L;
            sleepSel = sleepMins.length - 1;
            for (int i = 1; i < sleepMins.length; i++) {
                if (remainMin <= sleepMins[i]) { sleepSel = i; break; }
            }
        }
        addChips(sheetContent,
                new String[]{"OFF", "15分", "30分", "45分", "60分"},
                sleepSel, idx -> {
                    setSleepTimer(sleepMins[idx]);
                    rebuildSettingsKeepingScroll();
                });
        TextView sleepNote = tv(sleepRemain > 0
                        ? "あと約" + ((sleepRemain + 59_999L) / 60_000L)
                                + "分で再生を一時停止します。"
                        : "設定した時間が過ぎると再生を一時停止します"
                                + "（画面を消していても動作します）。",
                11, 0xCCFFFFFF, false);
        sleepNote.setGravity(Gravity.LEFT);
        sheetContent.addView(sleepNote);

        // 操作
        sheetContent.addView(sectionLabel("操作"));
        addToggle(sheetContent, "ジェスチャー操作", Prefs.gestures(this), c -> {
            Prefs.setGestures(this, c);
        });
        TextView gestureNote = tv("ジャケット面を左スワイプで次の曲、右スワイプで前の曲、"
                + "上下スワイプで音量、ダブルタップで再生／一時停止。",
                11, 0xCCFFFFFF, false);
        gestureNote.setGravity(Gravity.LEFT);
        sheetContent.addView(gestureNote);
        addToggle(sheetContent, "触覚フィードバック", Prefs.haptics(this), c -> {
            Prefs.setHaptics(this, c);
        });
        sheetContent.addView(sectionLabel("時計の表示"));
        addChips(sheetContent, new String[]{"24時間", "12時間", "秒付き"},
                Prefs.clockStyle(this), idx -> {
                    Prefs.setClockStyle(this, idx);
                    updateClock();
                    rebuildSettingsKeepingScroll();
                });

        // 共有・リピート
        sheetContent.addView(sectionLabel("ナウプレ・リピート"));
        LiquidTextButton shareBtn = new LiquidTextButton(this);
        shareBtn.setText("ナウプレを共有（カード画像）");
        shareBtn.setTextSize(15);
        shareBtn.setAllCaps(false);
        shareBtn.setTextColor(Color.WHITE);
        styleLiquid(shareBtn, true);
        shareBtn.setOnClickListener(v -> shareNowPlaying());
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        shLp.setMargins(0, dp(2), 0, dp(8));
        sheetContent.addView(shareBtn, shLp);
        LiquidTextButton repeatBtn = new LiquidTextButton(this);
        repeatBtn.setText("リピートを切り替える");
        repeatBtn.setTextSize(15);
        repeatBtn.setAllCaps(false);
        repeatBtn.setTextColor(0xE6FFFFFF);
        styleLiquid(repeatBtn, false);
        repeatBtn.setOnClickListener(v -> onRepeat());
        sheetContent.addView(repeatBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46)));
        TextView repeatNote = tv("リピートは再生アプリ側が対応している場合のみ動作します。"
                + "曲名の長押しでもナウプレを共有できます。",
                11, 0xCCFFFFFF, false);
        repeatNote.setGravity(Gravity.LEFT);
        sheetContent.addView(repeatNote);

        // 再生履歴（端末内のみ）
        sheetContent.addView(sectionLabel("最近聴いた曲"));
        addHistoryViews(sheetContent);

        // アイランド（ダイナミックアイランド風ピル）
        sheetContent.addView(sectionLabel("アイランド表示"));
        addChips(sheetContent,
                new String[]{"オフ", "アプリ内のみ", "常時表示"},
                Prefs.islandMode(this), idx -> {
                    Prefs.setIslandMode(this, idx);
                    if (idx == 2) {
                        if (canDrawOverlays()) {
                            IslandService.start(this);
                            toast("常時表示アイランドを有効にしました");
                        } else {
                            toast("「他のアプリの上に表示」の許可が必要です");
                            openOverlaySettings();
                        }
                    } else {
                        IslandService.stop(this);
                    }
                    applyAppearance();
                    rebuildSettingsKeepingScroll();
                });
        TextView islandNote = tv("上部の黒いピルが曲変更・音量・再生状態で"
                + "モーフィング拡大します。タップで展開、展開時は再生／次曲も"
                + "操作できます。「常時表示」は他アプリの上にも出すため"
                + "「他のアプリの上に表示」の許可が必要です（有効化したときだけ"
                + "要求します）。カバー画面ではOne UIの制限で出ない場合があります。",
                11, 0xCCFFFFFF, false);
        islandNote.setGravity(Gravity.LEFT);
        sheetContent.addView(islandNote);
        addToggle(sheetContent, "サブディスプレイではアイランドを出さない",
                Prefs.islandHideOnCover(this), c -> {
                    Prefs.setIslandHideOnCover(this, c);
                    applyAppearance();
                    IslandController.refreshAll();
                    toast(c ? "カバー画面ではアイランドを出しません"
                            : "カバー画面でもアイランドを出します");
                });
        addToggle(sheetContent, "アプリ内ではアイランドを出さない",
                Prefs.islandHideInApp(this), c -> {
                    Prefs.setIslandHideInApp(this, c);
                    applyAppearance();
                    toast(c ? "アプリ内ではアイランドを出しません"
                            : "アプリ内でもアイランドを出します");
                });
        addToggle(sheetContent, "曲がある間だけアイランドを表示（一時停止中も表示）",
                Prefs.islandOnlyPlaying(this), c -> {
                    Prefs.setIslandOnlyPlaying(this, c);
                    applyAppearance();
                    IslandController.refreshAll();
                    toast(c ? "曲がある間だけアイランドを出します（一時停止中も表示）"
                            : "曲が無くてもアイランドを出します");
                });
        TextView coverDiag = tv(Displays.diagnostics(this),
                11, 0xCCFFFFFF, false);
        coverDiag.setGravity(Gravity.LEFT);
        sheetContent.addView(coverDiag);
        // ステータスバーのメディアチップ（Now Bar）とアイランドの重なり対策
        addToggle(sheetContent,
                "曲がある間は左側ステータスバーを消す（Shizuku）",
                Prefs.hideLeftStatusWhilePlaying(this), c -> {
                    Prefs.setHideLeftStatusWhilePlaying(this, c);
                    IslandController.refreshAll();
                    ShizukuHelper.setLeftStatusHiddenWhilePlaying(this,
                            c && MediaSessions.hasLiveTrackSession(
                                    this, controller));
                    toast(c ? "曲がある間は左側ステータスバーを消します"
                            : "左側ステータスバーを消しません");
                });
        TextView leftStatusDiagView = tv("左側ステータスバー診断: "
                + ShizukuHelper.leftStatusDiag, 11, 0xCCFFFFFF, false);
        leftStatusDiagView.setGravity(Gravity.LEFT);
        sheetContent.addView(leftStatusDiagView);
        TextView islandArtDiagView = tv("ジャケット取得診断: "
                + IslandController.artDiag, 11, 0xCCFFFFFF, false);
        islandArtDiagView.setGravity(Gravity.LEFT);
        sheetContent.addView(islandArtDiagView);
        addToggle(sheetContent, "ステータスバーのメディア表示を隠す（Shizuku）",
                Prefs.hideStatusMedia(this), c -> {
                    Prefs.setHideStatusMedia(this, c);
                    if (ShizukuHelper.isGranted(this)) {
                        ShizukuHelper.setStatusMediaChipHidden(this, c,
                                msg -> runOnUiThread(() -> toast(msg)));
                    } else {
                        toast("Shizukuの許可が必要です");
                        ShizukuHelper.requestPermission(this, msg -> {
                            if (ShizukuHelper.isGranted(this)) {
                                ShizukuHelper.setStatusMediaChipHidden(
                                        this, c,
                                        m2 -> runOnUiThread(() -> toast(m2)));
                            } else {
                                runOnUiThread(() -> toast(msg));
                            }
                        });
                    }
                });
        addToggle(sheetContent, "ステータスバーより上に表示（ユーザー補助）",
                Prefs.islandAboveStatusBar(this), c -> {
                    Prefs.setIslandAboveStatusBar(this, c);
                    if (c && !IslandAccessibilityService.isConnected()) {
                        if (ShizukuHelper.isGranted(this)) {
                            ShizukuHelper.enableIslandAccessibility(this,
                                    msg -> runOnUiThread(() -> toast(msg)));
                        } else {
                            toast("ユーザー補助で「FlipMusic JP "
                                    + "アイランド表示」を有効化してください");
                            try {
                                startActivity(new Intent(
                                        Settings.ACTION_ACCESSIBILITY_SETTINGS));
                            } catch (Exception ignored) {}
                        }
                    } else {
                        toast(c ? "ステータスバーより上に表示します"
                                : "通常のオーバーレイ表示に戻しました");
                    }
                });
        TextView overlapNote = tv("アイランドがステータスバーのメディア表示"
                + "（Now Barチップ）と重なる場合の対策です。"
                + "「メディア表示を隠す」はShizuku許可済みのとき、"
                + "ステータスバーのチップだけを消します（ロック画面／AODの"
                + "Now Barは残りますが、通知シェード内のメディアプレイヤーも"
                + "消える場合があります。反映に再起動が必要な場合があります）。"
                + "「ステータスバーより上に表示」はユーザー補助サービスで"
                + "アイランドをステータスバーより上のレイヤーに描きます"
                + "（画面内容は読み取りません。Shizuku許可済みなら自動で"
                + "有効化し、無ければユーザー補助設定を開きます）。"
                + "どちらも常時表示アイランド向けで、効き方は端末・One UIで"
                + "変わる場合があります（実機未確認）。",
                11, 0xCCFFFFFF, false);
        overlapNote.setGravity(Gravity.LEFT);
        sheetContent.addView(overlapNote);
        // アイランド位置・サイズ調節（今の画面用に保存。動かすとプレビュー）
        boolean coverScreen = isCoverScreen();
        TextView islandPosLabel = tv("アイランドの位置・サイズ（"
                + (coverScreen ? "カバー画面" : "メイン画面")
                + "用に保存されます）", 13, 0xE6FFFFFF, true);
        islandPosLabel.setGravity(Gravity.LEFT);
        LinearLayout.LayoutParams iplLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        iplLp.setMargins(0, dp(10), 0, 0);
        sheetContent.addView(islandPosLabel, iplLp);
        // インカメ位置プリセット（メイン画面のみ。カバー画面では案内のみ）
        LiquidTextButton cameraPresetBtn = new LiquidTextButton(this);
        cameraPresetBtn.setText("インカメ位置に合わせる");
        cameraPresetBtn.setTextSize(14);
        cameraPresetBtn.setAllCaps(false);
        cameraPresetBtn.setTextColor(0xE6FFFFFF);
        styleLiquid(cameraPresetBtn, !coverScreen
                && Prefs.islandCameraPill(this));
        cameraPresetBtn.setOnClickListener(v -> applyCameraPreset());
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42));
        cpLp.setMargins(0, dp(6), 0, 0);
        sheetContent.addView(cameraPresetBtn, cpLp);
        TextView cameraNote = tv("メイン画面のフロントカメラ位置を検出して、"
                + "通常時のピルがカメラに重なるよう自動で合わせます。"
                + "検出できない端末ではスライダーで手動で合わせてください"
                + "（縦位置をマイナスにするとステータスバー領域まで"
                + "上げられます）。常時表示ではステータスバーの上に"
                + "重ねて表示しますが、端末やOne UIによっては"
                + "ステータスバー領域のタップが効かない場合があります。",
                11, 0xCCFFFFFF, false);
        cameraNote.setGravity(Gravity.LEFT);
        sheetContent.addView(cameraNote);
        addToggle(sheetContent, "インカメ位置を自動認識する",
                !coverScreen && Prefs.islandAutoPos(this), c -> {
                    if (coverScreen) {
                        toast("自動認識はメイン画面で設定してください");
                        return;
                    }
                    Prefs.setIslandAutoPos(this, c);
                    if (c) Prefs.setIslandCameraPill(this, true);
                    applyIslandLayout();
                    IslandController.refreshAll();
                    previewIslandLayout();
                    rebuildSettingsKeepingScroll();
                });
        // 自動検出の診断（ずれ確認用。実機で見てほしい情報）
        String camDiag;
        if (coverScreen) {
            camDiag = "自動検出診断: カバー画面では検出しません"
                    + "（メイン画面で開くと表示されます）";
        } else {
            IslandPosition.Result cam =
                    IslandPosition.detect(this, island);
            camDiag = "自動検出診断: " + cam.diagnostics()
                    + "\n適用: " + (Prefs.islandAutoPos(this)
                            ? "自動認識（横" + cam.offsetXDp()
                                    + " / 縦" + cam.offsetYDp(
                                            Prefs.islandScalePct(this, false))
                                    + "dp）"
                            : "手動設定（横"
                                    + Prefs.islandOffsetX(this, false)
                                    + " / 縦"
                                    + Prefs.islandOffsetY(this, false)
                                    + "dp）");
        }
        TextView camDiagView = tv(camDiag, 11, 0xCCFFFFFF, false);
        camDiagView.setGravity(Gravity.LEFT);
        sheetContent.addView(camDiagView);
        addSliderRow(sheetContent, "横位置", -220, 220,
                Prefs.islandOffsetX(this, coverScreen), "", v -> {
                    if (!coverScreen) Prefs.setIslandAutoPos(this, false);
                    Prefs.setIslandOffsetX(this, coverScreen, v);
                    applyIslandLayout();
                    previewIslandLayout();
                });
        addSliderRow(sheetContent, "縦位置", -40, 400,
                Prefs.islandOffsetY(this, coverScreen), "", v -> {
                    if (!coverScreen) Prefs.setIslandAutoPos(this, false);
                    Prefs.setIslandOffsetY(this, coverScreen, v);
                    applyIslandLayout();
                    previewIslandLayout();
                });
        addSliderRow(sheetContent, "サイズ", 40, 140,
                Prefs.islandScalePct(this, coverScreen), "%", v -> {
                    Prefs.setIslandScalePct(this, coverScreen, v);
                    applyIslandLayout();
                    previewIslandLayout();
                });
        LiquidTextButton islandResetBtn = new LiquidTextButton(this);
        islandResetBtn.setText("アイランドの位置をリセット");
        islandResetBtn.setTextSize(14);
        islandResetBtn.setAllCaps(false);
        islandResetBtn.setTextColor(0xE6FFFFFF);
        styleLiquid(islandResetBtn, false);
        islandResetBtn.setOnClickListener(v -> {
            Prefs.resetIslandLayout(this, coverScreen);
            if (!coverScreen) Prefs.setIslandAutoPos(this, false);
            applyIslandLayout();
            IslandController.refreshAll();
            previewIslandLayout();
            rebuildSettingsKeepingScroll();
        });
        LinearLayout.LayoutParams irLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42));
        irLp.setMargins(0, dp(6), 0, 0);
        sheetContent.addView(islandResetBtn, irLp);

        // おもろい機能
        sheetContent.addView(sectionLabel("おもろい機能"));
        addToggle(sheetContent, "シェイクで次の曲", Prefs.shakeNext(this), c -> {
            Prefs.setShakeNext(this, c);
            toast(c ? "強く2回振ると次の曲へ（表示中のみ）"
                    : "シェイク操作をOFFにしました");
        });
        addToggle(sheetContent, "スリープ終了前にフェードアウト",
                Prefs.sleepFade(this), c -> Prefs.setSleepFade(this, c));
        sheetContent.addView(sectionLabel("ビジュアライザーの形"));
        addChips(sheetContent, new String[]{"バー", "円形"},
                Prefs.vizShape(this), idx -> {
                    Prefs.setVizShape(this, idx);
                    applyAppearance();
                    rebuildSettingsKeepingScroll();
                });
        TextView funNote = tv("シェイクは誤爆防止のため強く2回振ったときだけ"
                + "反応し、アプリ表示中のみ有効です。フェードアウトは終了30秒前から"
                + "音量を下げ、停止後に元の音量へ戻します（表示中のみ）。",
                11, 0xCCFFFFFF, false);
        funNote.setGravity(Gravity.LEFT);
        sheetContent.addView(funNote);

        // Shizuku連携（任意）
        sheetContent.addView(sectionLabel("Shizuku連携（任意）"));
        TextView shizukuStatus = tv(ShizukuHelper.statusText(this),
                13, 0xE6FFFFFF, false);
        shizukuStatus.setGravity(Gravity.LEFT);
        sheetContent.addView(shizukuStatus);
        LiquidTextButton shizukuBtn = new LiquidTextButton(this);
        shizukuBtn.setText(ShizukuHelper.isGranted(this)
                ? "カバー画面へ表示テスト" : "Shizukuの許可を求める");
        shizukuBtn.setTextSize(15);
        shizukuBtn.setAllCaps(false);
        shizukuBtn.setTextColor(0xE6FFFFFF);
        styleLiquid(shizukuBtn, false);
        shizukuBtn.setOnClickListener(v -> {
            if (ShizukuHelper.isGranted(this)) {
                ShizukuHelper.launchOnCoverDisplay(this,
                        msg -> runOnUiThread(() -> {
                            toast(msg);
                            rebuildSettingsKeepingScroll();
                        }));
            } else {
                ShizukuHelper.requestPermission(this,
                        msg -> runOnUiThread(() -> {
                            toast(msg);
                            rebuildSettingsKeepingScroll();
                        }));
            }
        });
        LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        skLp.setMargins(0, dp(8), 0, 0);
        sheetContent.addView(shizukuBtn, skLp);
        if (ShizukuHelper.isGranted(this)) {
            LiquidTextButton grantBtn = new LiquidTextButton(this);
            grantBtn.setText("必要な権限をまとめて付与");
            grantBtn.setTextSize(15);
            grantBtn.setAllCaps(false);
            grantBtn.setTextColor(0xE6FFFFFF);
            styleLiquid(grantBtn, false);
            grantBtn.setOnClickListener(v ->
                    ShizukuHelper.grantSetupPermissions(this,
                            msg -> runOnUiThread(() -> toast(msg))));
            LinearLayout.LayoutParams gLp2 = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
            gLp2.setMargins(0, dp(8), 0, 0);
            sheetContent.addView(grantBtn, gLp2);
        }
        TextView shizukuNote = tv("Shizukuが入っていて許可された場合だけ、"
                + "シェル権限でカバー画面へ直接起動したり、通知アクセス等の"
                + "権限付与を簡略化できます。自動表示と組み合わせると"
                + "Good Lockなしでカバー画面に出す運用を試せますが、"
                + "端末再起動のたびにShizukuの再開が必要で、カバー画面の"
                + "ホームから手動で開く／ウィジェットとして置くには"
                + "Good Lockが必要です。One UIの制限でカバー画面に出ない"
                + "場合もあります（実機未確認）。無くても従来どおり使えます。",
                11, 0xCCFFFFFF, false);
        shizukuNote.setGravity(Gravity.LEFT);
        sheetContent.addView(shizukuNote);

        // 自動表示
        sheetContent.addView(sectionLabel("自動表示"));
        autoShowCheck = new CheckBox(this);
        autoShowCheck.setText("カバー画面を点けたら自動で表示");
        autoShowCheck.setTextColor(Color.WHITE);
        autoShowCheck.setTextSize(15);
        autoShowCheck.setButtonTintList(ColorStateList.valueOf(accent));
        GradientDrawable autoShowCheckBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0x26FFFFFF, 0x0DFFFFFF});
        autoShowCheckBg.setCornerRadius(dp(999));
        autoShowCheckBg.setStroke(Math.max(1, dp(1)), 0x59FFFFFF);
        autoShowCheck.setBackground(autoShowCheckBg);
        autoShowCheck.setPadding(dp(12), dp(8), dp(12), dp(8));
        autoShowCheck.setChecked(Prefs.autoShow(this));
        autoShowCheck.setOnCheckedChangeListener((v, checked) -> {
            if (!suppressToggleEvents) onAutoShowToggled(checked);
        });
        sheetContent.addView(autoShowCheck);

        onlyPlayingCheck = new CheckBox(this);
        onlyPlayingCheck.setText("再生中のみ表示（おすすめ）");
        onlyPlayingCheck.setTextColor(Color.WHITE);
        onlyPlayingCheck.setTextSize(15);
        onlyPlayingCheck.setButtonTintList(ColorStateList.valueOf(accent));
        GradientDrawable onlyPlayingCheckBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0x26FFFFFF, 0x0DFFFFFF});
        onlyPlayingCheckBg.setCornerRadius(dp(999));
        onlyPlayingCheckBg.setStroke(Math.max(1, dp(1)), 0x59FFFFFF);
        onlyPlayingCheck.setBackground(onlyPlayingCheckBg);
        onlyPlayingCheck.setPadding(dp(12), dp(8), dp(12), dp(8));
        onlyPlayingCheck.setChecked(Prefs.onlyPlaying(this));
        onlyPlayingCheck.setOnCheckedChangeListener((v, checked) -> {
            if (!suppressToggleEvents) Prefs.setOnlyPlaying(this, checked);
        });
        sheetContent.addView(onlyPlayingCheck);

        settingsNote = tv("", 13, 0xFFFFC85A, false);
        settingsNote.setGravity(Gravity.LEFT);
        sheetContent.addView(settingsNote);

        overlayBtn = new LiquidTextButton(this);
        overlayBtn.setText("「他のアプリの上に表示」を許可する");
        overlayBtn.setTextSize(15);
        overlayBtn.setAllCaps(false);
        overlayBtn.setTextColor(Color.WHITE);
        styleLiquid((LiquidTextButton) overlayBtn, true);
        overlayBtn.setOnClickListener(v -> openOverlaySettings());
        LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        oLp.setMargins(0, dp(8), 0, 0);
        sheetContent.addView(overlayBtn, oLp);

        // 実験的機能: 他の折りたたみスマホ対応（v5.2.20）
        sheetContent.addView(sectionLabel("実験的機能（他の折りたたみスマホ）"));
        TextView expNote = tv("Galaxy Z Flip以外の折りたたみスマホ向けの"
                + "実験的な設定です（実機未確認）。機種プロファイルで目安を"
                + "流し込み、下のスライダーでカバー画面の余白・カメラ回避・"
                + "判定しきい値を手動調整できます。既定はFlip6向けのままです。"
                + "スライダーを動かすとプロファイルは「カスタム」になります。",
                11, 0xCCFFFFFF, false);
        expNote.setGravity(Gravity.LEFT);
        sheetContent.addView(expNote);
        addChips(sheetContent,
                new String[]{"Galaxy Z Flip", "razr", "Mix Flip",
                        "OPPO・vivo", "カスタム"},
                Prefs.foldProfile(this), idx -> {
                    Prefs.applyFoldProfile(this, idx);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                    IslandController.refreshAll();
                    rebuildSettingsKeepingScroll();
                });
        // スライダー変更時はカスタム扱いにして即反映する
        addSliderRow(sheetContent, "カバー判定の最大幅", 320, 640,
                Prefs.coverMaxWidthDp(this), "dp", v -> {
                    Prefs.setCoverMaxWidthDp(this, v);
                    Prefs.setFoldProfile(this, 4);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                });
        addSliderRow(sheetContent, "カバー判定の縦横比・下限", 40, 100,
                Prefs.coverRatioMinPct(this), "%", v -> {
                    Prefs.setCoverRatioMinPct(this, v);
                    Prefs.setFoldProfile(this, 4);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                });
        addSliderRow(sheetContent, "カバー判定の縦横比・上限", 100, 220,
                Prefs.coverRatioMaxPct(this), "%", v -> {
                    Prefs.setCoverRatioMaxPct(this, v);
                    Prefs.setFoldProfile(this, 4);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                });
        addSliderRow(sheetContent, "カバー画面の左右余白", 0, 40,
                Prefs.coverSidePadDp(this), "dp", v -> {
                    Prefs.setCoverSidePadDp(this, v);
                    Prefs.setFoldProfile(this, 4);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                });
        addSliderRow(sheetContent, "カバー画面の上余白", 0, 40,
                Prefs.coverTopPadDp(this), "dp", v -> {
                    Prefs.setCoverTopPadDp(this, v);
                    Prefs.setFoldProfile(this, 4);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                });
        addSliderRow(sheetContent, "カバー画面の下余白", 0, 48,
                Prefs.coverBottomPadDp(this), "dp", v -> {
                    Prefs.setCoverBottomPadDp(this, v);
                    Prefs.setFoldProfile(this, 4);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                });
        addSliderRow(sheetContent, "カメラ回避の右余白", 0, 90,
                Prefs.cameraInsetDp(this), "dp", v -> {
                    Prefs.setCameraInsetDp(this, v);
                    Prefs.setFoldProfile(this, 4);
                    if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
                });
        addSliderRow(sheetContent, "閉じた判定のヒンジ角度", 20, 70,
                Prefs.hingeClosedDeg(this), "度", v -> {
                    Prefs.setHingeClosedDeg(this, v);
                    Prefs.setFoldProfile(this, 4);
                    IslandController.refreshAll();
                });
        addSliderRow(sheetContent, "開いた判定のヒンジ角度", 60, 120,
                Prefs.hingeOpenDeg(this), "度", v -> {
                    Prefs.setHingeOpenDeg(this, v);
                    Prefs.setFoldProfile(this, 4);
                    IslandController.refreshAll();
                });
        addSliderRow(sheetContent, "自動表示の折りたたみ角度", 20, 70,
                Prefs.autoShowFoldDeg(this), "度", v -> {
                    Prefs.setAutoShowFoldDeg(this, v);
                    Prefs.setFoldProfile(this, 4);
                });
        addSliderRow(sheetContent, "カバー画面検出の最大幅", 600, 1600,
                Prefs.coverDetectMaxWidthPx(this), "px", v -> {
                    Prefs.setCoverDetectMaxWidthPx(this, v);
                    Prefs.setFoldProfile(this, 4);
                    IslandController.refreshAll();
                });
        addSliderRow(sheetContent, "カバー画面検出の縦横比上限", 100, 240,
                Prefs.coverDetectRatioPct(this), "%", v -> {
                    Prefs.setCoverDetectRatioPct(this, v);
                    Prefs.setFoldProfile(this, 4);
                    IslandController.refreshAll();
                });
        TextView autoModeLabel = tv("自動表示の判定方法", 15, Color.WHITE, false);
        autoModeLabel.setGravity(Gravity.LEFT);
        autoModeLabel.setPadding(dp(2), dp(10), dp(2), dp(2));
        sheetContent.addView(autoModeLabel);
        addChips(sheetContent,
                new String[]{"標準", "ヒンジのみ", "カバー点灯のみ",
                        "画面点灯のみ"},
                Prefs.autoShowMode(this), idx -> {
                    Prefs.setAutoShowMode(this, idx);
                    rebuildSettingsKeepingScroll();
                });
        TextView autoModeNote = tv("標準はヒンジ角度と再生状態で判定します。"
                + "ヒンジセンサーが無い／効かない機種では「カバー点灯のみ」、"
                + "カバー画面が一覧に出ない機種では「画面点灯のみ」を試して"
                + "ください（画面点灯のみは開いたときにも出る場合があります）。",
                11, 0xCCFFFFFF, false);
        autoModeNote.setGravity(Gravity.LEFT);
        sheetContent.addView(autoModeNote);
        LiquidTextButton expResetBtn = new LiquidTextButton(this);
        expResetBtn.setText("実験的機能をFlip6向け既定に戻す");
        expResetBtn.setTextSize(14);
        expResetBtn.setAllCaps(false);
        expResetBtn.setTextColor(0xE6FFFFFF);
        styleLiquid(expResetBtn, false);
        expResetBtn.setOnClickListener(v -> {
            Prefs.applyFoldProfile(this, 0);
            Prefs.setAutoShowMode(this, 0);
            if (lastW > 0 && lastH > 0) applyWindowShape(lastW, lastH);
            IslandController.refreshAll();
            rebuildSettingsKeepingScroll();
        });
        LinearLayout.LayoutParams erLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        erLp.setMargins(0, dp(8), 0, 0);
        sheetContent.addView(expResetBtn, erLp);
        TextView expDiag = tv(Displays.diagnostics(this), 11, 0xCCFFFFFF, false);
        expDiag.setGravity(Gravity.LEFT);
        expDiag.setPadding(0, dp(8), 0, 0);
        sheetContent.addView(expDiag);

        // アップデート
        sheetContent.addView(sectionLabel("アップデート"));
        TextView verLabel = tv("現在のバージョン: v" + Updater.currentVersion(this),
                14, 0xCCFFFFFF, false);
        verLabel.setGravity(Gravity.LEFT);
        sheetContent.addView(verLabel);
        updateStatus = tv("", 13, 0xBFFFFFFF, false);
        updateStatus.setGravity(Gravity.LEFT);
        sheetContent.addView(updateStatus);
        updateBtn = new LiquidTextButton(this);
        updateBtn.setTextSize(15);
        updateBtn.setAllCaps(false);
        updateBtn.setTextColor(Color.WHITE);
        styleLiquid((LiquidTextButton) updateBtn, true);
        updateBtn.setOnClickListener(v -> onUpdateButton());
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        uLp.setMargins(0, dp(8), 0, 0);
        sheetContent.addView(updateBtn, uLp);
        refreshUpdateUi();

        refreshSettingsUi();
    }

    private int bgChipIndex() {
        int s = Prefs.bgStyle(this);
        return s == 3 ? 0 : (s == 2 ? 1 : (s == 1 ? 2 : 3));
    }

    // ---------- セッション管理 ----------
    private boolean hasListenerPermission() {
        try {
            String flat = Settings.Secure.getString(getContentResolver(),
                    "enabled_notification_listeners");
            if (flat == null) return false;
            ComponentName me = new ComponentName(this, MediaListener.class);
            for (String part : flat.split(":")) {
                if (part.equals(me.flattenToString())
                        || part.equals(me.flattenToShortString())) return true;
            }
            return false;
        } catch (Exception e) { return false; }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // アイランドのダブルタップから戻ったときは入場モーションでつなぐ
        if (intent != null
                && intent.getBooleanExtra(EXTRA_FROM_ISLAND, false)) {
            intent.removeExtra(EXTRA_FROM_ISLAND);
            if (root != null) {
                root.setPivotX(root.getWidth() / 2f);
                root.setPivotY(0f);
                root.setScaleX(0.94f);
                root.setScaleY(0.94f);
                Springs.scale(root, 1f, 0.55f, 0.78f);
            }
        }
    }

    @Override protected void onResume() {
        super.onResume();
        applyEdgeToEdge();
        resumed = true;
        foreground = true;
        Displays.ensureStarted(this);
        IslandController.refreshAll();
        settingsOpen = sheet != null
                && sheet.getVisibility() == View.VISIBLE;
        // カバー画面で表示できているときはdisplayIdを覚えておく
        // （開いた状態でのShizuku起動テストに使う）
        ShizukuHelper.rememberCoverDisplayIfCurrent(this, isCoverScreen());
        applyAppearance();
        if (Prefs.autoShow(this) || Prefs.aodShizuku(this)) {
            AutoShowService.start(this);
        }
        // Shizuku常時オン補助で復帰した場合は即座に減光画面へ
        if (getIntent() != null
                && getIntent().getBooleanExtra(EXTRA_AOD_WAKE, false)) {
            getIntent().removeExtra(EXTRA_AOD_WAKE);
            handler.postDelayed(this::enterAodDim, 350L);
        }
        if (sheet != null && sheet.getVisibility() == View.VISIBLE) {
            refreshSettingsUi();
        }
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener,
                    new ComponentName(this, MediaListener.class), handler);
        } catch (Exception ignored) {}
        refreshController();
        handler.post(tick);
        registerAccel();
        if (Prefs.islandMode(this) == 2) IslandService.start(this);
        visualizer.resume();
        visualizer.setPlaying(playing);
        animateEntrance();
        updateFrameLoop();
        resetAodIdleTimer();
        refreshUpdateBadge();
        maybeAutoCheckUpdate();
        // 「不明なアプリのインストール」許可から戻ってきたら続きを実行
        if (pendingInstallFile != null && canInstallPackages()) {
            File f = pendingInstallFile;
            pendingInstallFile = null;
            launchInstaller(f);
        }
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        foreground = false;
        settingsOpen = false;
        // 背面に回った瞬間にオーバーレイ側アイランドを出す（ポーリング待ちなし）
        IslandController.refreshAll();
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && pm.isInteractive() && !isChangingConfigurations()) {
                Prefs.recordManualExit(this);
            }
        } catch (Exception ignored) {}
        stopFrameLoop();
        unregisterAccel();
        visualizer.suspend();
        exitAodDim();
        handler.removeCallbacksAndMessages(null);
        try { msm.removeOnActiveSessionsChangedListener(sessionsListener); }
        catch (Exception ignored) {}
        setController(null);
    }

    @Override public void onBackPressed() {
        if (modeOverlay != null && modeOverlay.getVisibility() == View.VISIBLE) {
            return; // 初回機種モード選択は選んでから進む
        }
        if (lyricsOpen) {
            closeLyrics();
            return;
        }
        if (sheet != null && sheet.getVisibility() == View.VISIBLE) {
            toggleSheet();
            return;
        }
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        setController(null);
        super.onDestroy();
    }

    private void setController(MediaController c) {
        if (controller == c) return;
        if (controller != null) {
            try { controller.unregisterCallback(cb); } catch (Exception ignored) {}
        }
        controller = c;
        if (shuffleBtn != null) shuffleBtn.setActive(false);
        updateSourceLabel();
        if (controller != null) {
            try {
                controller.registerCallback(cb, handler);
            } catch (Exception e) {
                controller = null;
                clearTrackUi();
                return;
            }
            try {
                showMetadata(controller.getMetadata());
                showState(controller.getPlaybackState());
            } catch (Exception e) {
                clearTrackUi();
            }
        }
    }

    private void clearTrackUi() {
        title.setText("再生中の曲なし");
        artist.setText("");
        currentTitle = "";
        currentArtist = "";
        currentAlbum = "";
        if (lyricsOpen) renderLyrics();
        currentArt = null;
        applyAppearance();
        durationMs = 0;
        playing = false;
        visualizer.setPlaying(false);
        progress.setFraction(0f);
        elapsed.setText("0:00"); total.setText("0:00");
        playBtn.setPlaying(false);
    }

    private void maybeSwitchToPlaying() {
        try {
            PlaybackState cur = controller.getPlaybackState();
            if (cur != null && cur.getState() == PlaybackState.STATE_PLAYING) return;
            List<MediaController> list = msm.getActiveSessions(
                    new ComponentName(this, MediaListener.class));
            if (list == null) return;
            for (MediaController c : list) {
                try {
                    PlaybackState s = c.getPlaybackState();
                    if (s != null && s.getState() == PlaybackState.STATE_PLAYING
                            && c != controller) {
                        statusBox.setVisibility(View.GONE);
                        setController(c);
                        return;
                    }
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    private void refreshController() {
        if (!resumed) return;
        if (!hasListenerPermission()) {
            setController(null);
            clearTrackUi();
            showStatus("再生中の曲を操作するには「通知へのアクセス」許可が必要です"
                            + "（許可できない場合はアプリ情報→制限付き設定を許可）",
                    "許可設定を開く", v -> {
                        try {
                            startActivity(new Intent(
                                    Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                        } catch (Exception e) { toast("設定を開けませんでした"); }
                    });
            return;
        }
        List<MediaController> list = null;
        try {
            list = msm.getActiveSessions(new ComponentName(this, MediaListener.class));
        } catch (SecurityException e) {
            setController(null);
            clearTrackUi();
            showStatus("許可を確認中です。少し待っても表示されない場合は設定を開いてください",
                    "許可設定を開く", v -> {
                        try {
                            startActivity(new Intent(
                                    Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                        } catch (Exception ex) { toast("設定を開けませんでした"); }
                    });
            return;
        } catch (Exception ignored) {}
        MediaController pick = null;
        if (list != null) {
            for (MediaController c : list) {
                try {
                    PlaybackState s = c.getPlaybackState();
                    if (s != null && s.getState() == PlaybackState.STATE_PLAYING) {
                        pick = c; break;
                    }
                } catch (Exception ignored) {}
            }
            if (pick == null && !list.isEmpty()) pick = list.get(0);
        }
        if (pick == null) {
            setController(null);
            clearTrackUi();
            showStatus("音楽アプリで再生を始めると、ここで操作できます",
                    "Spotifyを開く", v -> launchMusic());
        } else {
            statusBox.setVisibility(View.GONE);
            setController(pick);
        }
    }

    private void showStatus(String msg, String btnLabel, View.OnClickListener l) {
        boolean changed = statusBox.getVisibility() != View.VISIBLE
                || !msg.equals(status.getText().toString());
        status.setText(msg);
        actionBtn.setText(btnLabel);
        actionBtn.setOnClickListener(l);
        statusBox.setVisibility(View.VISIBLE);
        if (changed && resumed) floatIn(statusBox);
    }

    private void launchMusic() {
        String[] pkgs = {"com.spotify.music",
                "com.google.android.apps.youtube.music",
                "com.amazon.mp3",
                "com.google.android.youtube"};
        for (String p : pkgs) {
            Intent i = getPackageManager().getLaunchIntentForPackage(p);
            if (i != null) {
                try { startActivity(i); return; } catch (Exception ignored) {}
            }
        }
        toast("音楽アプリが見つかりません");
    }

    // ---------- 表示更新 ----------
    private void showMetadata(MediaMetadata m) {
        if (m == null) { clearTrackUi(); return; }
        String t = m.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (t == null) t = m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        String a = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
        if (a == null) a = m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        title.setText(t != null ? t : "（タイトルなし）");
        artist.setText(a != null ? a : "");
        currentTitle = t != null ? t : "";
        currentArtist = a != null ? a : "";
        String alb = m.getString(MediaMetadata.METADATA_KEY_ALBUM);
        currentAlbum = alb != null ? alb : "";
        String trackKey = (t != null ? t : "") + "\n" + (a != null ? a : "");
        progress.setSeed(trackKey);
        visualizer.setSeed(trackKey);
        boolean trackChanged = !trackKey.equals(lastTrackKey);
        if (trackChanged) {
            if (!lastTrackKey.isEmpty()) crossfadeTrack();
            PlaybackState ps = controller != null
                    ? controller.getPlaybackState() : null;
            if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                Prefs.recordHistory(this, currentTitle, currentArtist);
            }
        }
        lastTrackKey = trackKey;
        durationMs = m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (durationMs < 0) durationMs = 0;
        total.setText(fmt(durationMs));
        Bitmap bmp = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (bmp == null) bmp = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (bmp == null) bmp = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        if (bmp != null && bmp.isRecycled()) bmp = null;
        String artUri = m.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI);
        if (artUri == null) artUri = m.getString(MediaMetadata.METADATA_KEY_ART_URI);
        if (artUri == null) {
            artUri = m.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
        }
        String artKey = trackKey + "\n" + (artUri != null ? artUri : "")
                + "\n" + (bmp != null ? bmp.getWidth() + "x" + bmp.getHeight() : "");
        Bitmap lruHit = artLru.get(artKey);
        if (lruHit != null && !lruHit.isRecycled()) {
            // 処理済みキャッシュがあれば即表示（再取得・再処理なし）
            artRequestSeq++;
            artCacheKey = artKey;
            artCacheBmp = lruHit;
            currentArt = lruHit;
        } else if (artKey.equals(artCacheKey) && artCacheBmp != null
                && !artCacheBmp.isRecycled()) {
            currentArt = artCacheBmp;
        } else {
            // まずは取得できた画像をそのまま出し（720pxへの縮小は廃止）、
            // 背景スレッドで高解像度化して差し替える
            currentArt = bmp;
            requestEnhancedArt(artKey, artUri, bmp);
        }
        applyAppearance();
        updateProgress();
        MusicWidgetProvider.updateAll(this);
        if (trackChanged && lyricsOpen) fetchLyrics();
        // 曲が自動で次へ変わっただけではアイランドを展開しない。
        // 自分で曲送りした直後（4秒以内）だけ従来どおり展開する。
        if (trackChanged && !currentTitle.isEmpty() && resumed
                && SystemClock.uptimeMillis() - lastManualSkipMs < 4000L) {
            islandEvent("");
        }
    }


    /**
     * ジャケット高解像度化を背景スレッドで実行する。
     * URIから大きい画像が取れればそちらを使い、取得ビットマップへ
     * アップスケーリング＋アンシャープマスクを適用する。結果は
     * 曲単位でキャッシュし、同じ曲の間は再処理しない。
     * 元画像の解像度自体が低い場合、本来無い細部は復元できない。
     */
    private void requestEnhancedArt(String artKey, String artUri, Bitmap fallback) {
        final int seq = ++artRequestSeq;
        final String title0 = currentTitle;
        final String artist0 = currentArtist;
        artExecutor.execute(() -> {
            long t0 = System.currentTimeMillis();
            StringBuilder diag = new StringBuilder("ジャケット取得: ");
            diag.append(artUri == null ? "URIなし"
                    : artUri.contains("scdn.co") ? "Spotify URIあり"
                    : artUri.startsWith("content://") ? "content URI"
                    : "http URI");
            // Spotify高解像度候補→元URI の取得を背景で走らせる。
            // 900ms待って十分な画像が来なければ iTunes検索も並行で走らせ、
            // 先に十分な解像度が取れた方を即表示する（直列待ちをなくす）。
            java.util.concurrent.Future<Bitmap> uriFuture =
                    artExecutor.submit(() -> {
                        Bitmap found = null;
                        for (String cand : spotifyHiResCandidates(artUri)) {
                            Bitmap b = loadArtUri(cand);
                            if (b != null && (found == null
                                    || Math.max(b.getWidth(), b.getHeight())
                                            > Math.max(found.getWidth(),
                                                    found.getHeight()))) {
                                found = b;
                            }
                            if (found != null && Math.max(found.getWidth(),
                                    found.getHeight()) >= 640) return found;
                        }
                        if (found == null) found = loadArtUri(artUri);
                        return found;
                    });
            java.util.concurrent.Future<Bitmap> itunesFuture = null;
            Bitmap fromUri = null;
            Bitmap fromItunes = null;
            long deadline = t0 + 7000L;
            long itunesAt = t0 + 900L;
            while (System.currentTimeMillis() < deadline) {
                if (seq != artRequestSeq) {
                    uriFuture.cancel(true);
                    if (itunesFuture != null) itunesFuture.cancel(true);
                    return; // 曲が変わった。古い処理は捨てる
                }
                try {
                    if (fromUri == null && uriFuture.isDone()) {
                        fromUri = uriFuture.get();
                    }
                    if (itunesFuture != null && fromItunes == null
                            && itunesFuture.isDone()) {
                        fromItunes = itunesFuture.get();
                    }
                } catch (Exception ignored) {}
                Bitmap bestSoFar = pickBigger(fromUri, fromItunes);
                if (bestSoFar != null && Math.max(bestSoFar.getWidth(),
                        bestSoFar.getHeight()) >= 600) {
                    break; // 十分な解像度が取れたら待たない
                }
                boolean uriDone = uriFuture.isDone();
                boolean itunesDone = itunesFuture == null
                        || itunesFuture.isDone();
                if (uriDone && itunesFuture == null
                        && title0 != null && !title0.isEmpty()
                        && (fromUri == null || Math.max(fromUri.getWidth(),
                                fromUri.getHeight()) < 600)) {
                    // URI側が小さい/無いと分かったら即iTunesへ
                    itunesFuture = artExecutor.submit(
                            () -> loadItunesArt(title0, artist0));
                    continue;
                }
                if (uriDone && itunesDone) break;
                if (itunesFuture == null
                        && System.currentTimeMillis() >= itunesAt
                        && title0 != null && !title0.isEmpty()) {
                    itunesFuture = artExecutor.submit(
                            () -> loadItunesArt(title0, artist0));
                    continue;
                }
                try { Thread.sleep(25L); } catch (InterruptedException e) {
                    return;
                }
            }
            if (seq != artRequestSeq) return;
            Bitmap best = fallback;
            Bitmap fetched = pickBigger(fromUri, fromItunes);
            if (fromUri != null) {
                diag.append(" → URIから").append(fromUri.getWidth())
                        .append("px取得");
            }
            if (fromItunes != null) {
                diag.append(" → iTunesから").append(fromItunes.getWidth())
                        .append("px取得");
            }
            if (fetched != null && (best == null
                    || Math.max(fetched.getWidth(), fetched.getHeight())
                            > Math.max(best.getWidth(), best.getHeight()))) {
                best = fetched;
                // 段階表示: 高解像度版を先に出し、処理後に差し替える
                final Bitmap stage = best;
                runOnUiThread(() -> {
                    if (seq == artRequestSeq && currentArt != stage) {
                        currentArt = stage;
                        applyAppearance();
                    }
                });
            }
            if (seq != artRequestSeq) return;
            Bitmap enhanced = enhanceArt(best);
            diag.append("（").append(System.currentTimeMillis() - t0)
                    .append("ms）");
            artDiag = diag.toString();
            if (enhanced == null) return;
            artLru.put(artKey, enhanced);
            runOnUiThread(() -> {
                if (seq != artRequestSeq) return;
                artCacheKey = artKey;
                artCacheBmp = enhanced;
                if (currentArt != enhanced) {
                    currentArt = enhanced;
                    applyAppearance();
                    updateProgress();
                }
            });
        });
    }

    private static Bitmap pickBigger(Bitmap a, Bitmap b) {
        if (a == null) return b;
        if (b == null) return a;
        return Math.max(a.getWidth(), a.getHeight())
                >= Math.max(b.getWidth(), b.getHeight()) ? a : b;
    }

    /**
     * Spotify画像CDN（i.scdn.co/image/ab67616d…）の高解像度候補URL。
     * ab67616d の直後8文字がサイズコードで、0000b273 が640px版。
     * 存在しない場合は404になるだけなので、失敗時は従来動作へ戻る。
     * ログイン・認証は使わない。
     */
    private java.util.List<String> spotifyHiResCandidates(String uriStr) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (uriStr == null) return out;
        int idx = uriStr.indexOf("ab67616d");
        if (idx < 0 || !uriStr.contains("scdn.co")) return out;
        int sizeStart = idx + "ab67616d".length();
        if (uriStr.length() < sizeStart + 8) return out;
        String cur = uriStr.substring(sizeStart, sizeStart + 8);
        for (String code : new String[]{"0000b273", "00001e02"}) {
            if (!code.equals(cur)) {
                out.add(uriStr.substring(0, sizeStart) + code
                        + uriStr.substring(sizeStart + 8));
            }
        }
        return out;
    }

    /**
     * iTunes Search API（認証不要）で曲名+アーティストから
     * 高解像度ジャケット（800px）を探す。見つからなければnull。
     */
    private Bitmap loadItunesArt(String title, String artist) {
        try {
            String term = title + (artist != null && !artist.isEmpty()
                    ? " " + artist.split(",")[0].trim() : "");
            String url = "https://itunes.apple.com/search?media=music"
                    + "&entity=song&limit=1&term="
                    + java.net.URLEncoder.encode(term, "UTF-8");
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                    new java.net.URL(url).openConnection();
            conn.setConnectTimeout(2500);
            conn.setReadTimeout(4000);
            if (conn.getResponseCode() != 200) return null;
            String json;
            try (java.io.InputStream in = conn.getInputStream();
                 java.io.ByteArrayOutputStream bos =
                         new java.io.ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                json = bos.toString("UTF-8");
            }
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("\"artworkUrl100\"\\s*:\\s*\"([^\"]+)\"")
                    .matcher(json);
            if (!m.find()) return null;
            String art = m.group(1).replace("100x100bb", "800x800bb");
            return loadArtUri(art);
        } catch (Exception e) {
            return null;
        }
    }

    /** メタデータURI（content:// または http(s)://）から画像を読む。 */
    private Bitmap loadArtUri(String uriStr) {
        if (uriStr == null || uriStr.isEmpty()) return null;
        try {
            java.io.InputStream in;
            if (uriStr.startsWith("content://")) {
                in = getContentResolver().openInputStream(Uri.parse(uriStr));
            } else if (uriStr.startsWith("http://")
                    || uriStr.startsWith("https://")) {
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                        new java.net.URL(uriStr).openConnection();
                conn.setConnectTimeout(2500);
                conn.setReadTimeout(4000);
                conn.setInstanceFollowRedirects(true);
                if (conn.getResponseCode() != 200) return null;
                in = conn.getInputStream();
            } else {
                return null;
            }
            if (in == null) return null;
            byte[] data;
            try (java.io.InputStream src = in;
                 java.io.ByteArrayOutputStream bos =
                         new java.io.ByteArrayOutputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = src.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                    if (bos.size() > 16 * 1024 * 1024) return null;
                }
                data = bos.toByteArray();
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2)
                    >= 2400) {
                sample *= 2;
            }
            opts.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * アップスケーリング（表示サイズ連動）＋アンシャープマスク。
     * ハローが出ないよう補正量に上限を付ける。
     */
    private Bitmap enhanceArt(Bitmap src) {
        if (src == null || src.isRecycled()) return null;
        try {
            int maxDim = Math.max(src.getWidth(), src.getHeight());
            // 表示サイズに合わせた上限（カバー720px幅なら960pxで十分）。
            // 処理画素数を減らして、曲が変わった瞬間に間に合わせる
            int displayW = lastW > 0 ? lastW : 720;
            int cap = displayW <= 820 ? 960 : 1280;
            int target = maxDim >= cap ? cap
                    : Math.min(cap, maxDim * 2);
            Bitmap scaled = src;
            if (target != maxDim) {
                float sc = (float) target / maxDim;
                scaled = Bitmap.createScaledBitmap(src,
                        Math.max(1, Math.round(src.getWidth() * sc)),
                        Math.max(1, Math.round(src.getHeight() * sc)), true);
            }
            int w = scaled.getWidth(), h = scaled.getHeight();
            int[] px = new int[w * h];
            scaled.getPixels(px, 0, w, 0, 0, w, h);
            // 高速化のため1段だけ（半径1・補正±24まででハローを抑える）
            unsharp(px, w, h, 1, 0.7f, 24);
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            out.setPixels(px, 0, w, 0, 0, w, h);
            return out;
        } catch (Exception e) {
            return src;
        }
    }

    /** アンシャープマスク（amount倍、補正量は±limitまで）。行バンド並列。 */
    private void unsharp(int[] px, int w, int h, int radius,
                         float amount, int limit) {
        int[] blur = px.clone();
        boxBlur(blur, w, h, radius);
        runBands(h, (y0, y1) -> {
            for (int y = y0; y < y1; y++) {
                int row = y * w;
                for (int x = 0; x < w; x++) {
                    int i = row + x;
                    int c = px[i], b = blur[i];
                    int r = ((c >> 16) & 0xFF)
                            + clamp(Math.round((((c >> 16) & 0xFF)
                                    - ((b >> 16) & 0xFF)) * amount),
                                    -limit, limit);
                    int g = ((c >> 8) & 0xFF)
                            + clamp(Math.round((((c >> 8) & 0xFF)
                                    - ((b >> 8) & 0xFF)) * amount),
                                    -limit, limit);
                    int bl = (c & 0xFF)
                            + clamp(Math.round(((c & 0xFF)
                                    - (b & 0xFF)) * amount),
                                    -limit, limit);
                    px[i] = (c & 0xFF000000)
                            | (clamp(r, 0, 255) << 16)
                            | (clamp(g, 0, 255) << 8)
                            | clamp(bl, 0, 255);
                }
            }
        });
    }

    private interface BandTask { void run(int from, int to); }

    /** 行（列）範囲を最大4バンドに分けて並列実行し、完了まで待つ。 */
    private static void runBands(int n, BandTask task) {
        int threads = Math.min(4,
                Runtime.getRuntime().availableProcessors());
        if (threads <= 1 || n < 128) {
            task.run(0, n);
            return;
        }
        Thread[] pool = new Thread[threads];
        int chunk = (n + threads - 1) / threads;
        for (int t = 0; t < threads; t++) {
            final int from = t * chunk;
            final int to = Math.min(n, from + chunk);
            if (from >= to) break;
            pool[t] = new Thread(() -> task.run(from, to));
            pool[t].start();
        }
        for (Thread th : pool) {
            if (th == null) continue;
            try { th.join(); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * 表示開始時の入場モーション。上段→タイトル→操作カプセルの順に
     * わずかに遅らせて浮かび上がらせる（減光中・設定表示中はしない）。
     */
    private void animateEntrance() {
        if (aodDimmed || content == null) return;
        if (sheet != null && sheet.getVisibility() == View.VISIBLE) return;
        // 自動表示で開いたときは短く速い入場モーションにする
        boolean auto = getIntent() != null
                && getIntent().getBooleanExtra(EXTRA_AUTO_SHOW, false);
        View[] views = {topRow, title, artist, visualizer, seekBox,
                transportRow, volumeRow};
        for (int i = 0; i < views.length; i++) {
            View v = views[i];
            if (v == null || v.getVisibility() != View.VISIBLE) continue;
            v.setAlpha(0f);
            v.setTranslationY(dp(auto ? 8 : 16));
            v.setScaleX(auto ? 0.985f : 0.965f);
            v.setScaleY(auto ? 0.985f : 0.965f);
            // iOS風: 間隔を詰めたスタッガー＋跳ねすぎないバネ
            Springs.viewIn(v, auto ? i * 18L : i * 45L,
                    auto ? 0.4f : 0.52f, 0.86f);
        }
    }

    /**
     * スワイプ曲送りの送り出し: ジャケット・曲名・アーティストが
     * スワイプ方向へ滑って薄くなり、新曲が反対側から入ってくる。
     */
    private void slideOutForSkip(int dir) {
        if (aodDimmed) return;
        float out = dir * dp(72);
        if (bgView != null) {
            Springs.translationX(bgView, out, 0.34f, 0.9f);
            Springs.alpha(bgView, 0.35f, 0.34f, 1f, null);
        }
        if (title != null) {
            Springs.translationX(title, out * 1.25f, 0.32f, 0.9f);
            Springs.alpha(title, 0f, 0.3f, 1f, null);
        }
        if (artist != null) {
            Springs.translationX(artist, out * 1.1f, 0.36f, 0.9f);
            Springs.alpha(artist, 0f, 0.32f, 1f, null);
        }
        // 曲が変わらなかった場合（末尾等）に備えて少し待って戻す。
        // 曲変更が来れば crossfadeTrack 側が位置を引き継ぐ。
        handler.postDelayed(() -> {
            if (pendingTrackDir != 0
                    && SystemClock.uptimeMillis()
                            - pendingTrackDirAtMs > 700L) {
                pendingTrackDir = 0;
                if (bgView != null) {
                    Springs.translationX(bgView, 0f, 0.5f, 0.8f);
                    Springs.alpha(bgView, 1f, 0.45f, 1f, null);
                }
                if (title != null) {
                    Springs.translationX(title, 0f, 0.5f, 0.8f);
                    Springs.alpha(title, 1f, 0.45f, 1f, null);
                }
                if (artist != null) {
                    Springs.translationX(artist, 0f, 0.5f, 0.8f);
                    Springs.alpha(artist, 1f, 0.45f, 1f, null);
                }
            }
        }, 750L);
    }

    /** 曲が変わったときの小さなクロスフェード（ジャケット＋曲名）。 */
    private void crossfadeTrack() {
        // スワイプで変えたときは、送り出した方向と反対側から
        // 新しいジャケット・曲名が滑り込んでくる
        int dir = (pendingTrackDir != 0
                && SystemClock.uptimeMillis() - pendingTrackDirAtMs < 1500L)
                ? pendingTrackDir : 0;
        pendingTrackDir = 0;
        if (dir != 0 && !aodDimmed) {
            float in = -dir * dp(72);
            if (bgView != null) {
                bgView.setTranslationX(in);
                Springs.translationX(bgView, 0f, 0.55f, 0.78f);
            }
            if (title != null) {
                title.setTranslationX(in * 1.25f);
                Springs.translationX(title, 0f, 0.58f, 0.76f);
            }
            if (artist != null) {
                artist.setTranslationX(in * 1.1f);
                Springs.translationX(artist, 0f, 0.6f, 0.78f);
            }
        } else {
            if (bgView != null) bgView.setTranslationX(0f);
            if (title != null) title.setTranslationX(0f);
            if (artist != null) artist.setTranslationX(0f);
        }
        bgView.setAlpha(aodDimmed ? 1f : 0.45f);
        // 顔が沈まないよう上寄りを軸に、ほんの少しだけ寄って戻る
        bgView.setPivotX(bgView.getWidth() / 2f);
        bgView.setPivotY(bgView.getHeight() * 0.22f);
        float from = aodDimmed ? 1f : 1.03f;
        bgView.setScaleX(from);
        bgView.setScaleY(from);
        Springs.viewIn(bgView, 0L, 0.38f, 1f);
        if (aodDimmed) return;
        title.setAlpha(0f);
        title.setTranslationY(dp(18));
        title.setScaleX(0.96f);
        title.setScaleY(0.96f);
        Springs.viewIn(title, 40L, 0.55f, 0.8f);
        artist.setAlpha(0f);
        artist.setTranslationY(dp(14));
        Springs.viewIn(artist, 120L, 0.55f, 0.85f);
        // 操作カプセルはスカッシュ＆ストレッチで跳ねて曲変更を知らせる
        if (transportRow != null) {
            transportRow.setScaleX(0.955f);
            transportRow.setScaleY(1.045f);
            Springs.scaleXY(transportRow, 1f, 1f, 0.5f, 0.6f);
        }
        // ビジュアライザーと進行バーも遅れて浮かび上がる
        if (visualizer != null
                && visualizer.getVisibility() == View.VISIBLE) {
            visualizer.setAlpha(0f);
            visualizer.setTranslationY(dp(10));
            Springs.viewIn(visualizer, 160L, 0.5f, 0.88f);
        }
        if (seekBox != null && seekBox.getVisibility() == View.VISIBLE) {
            seekBox.setAlpha(0f);
            seekBox.setTranslationY(dp(8));
            Springs.viewIn(seekBox, 200L, 0.5f, 0.88f);
        }
    }

    private void showState(PlaybackState s) {
        boolean wasPlaying = playing;
        playing = s != null && s.getState() == PlaybackState.STATE_PLAYING;
        playBtn.setPlaying(playing);
        if (island != null) island.setPlaying(playing);
        if (wasPlaying != playing && resumed && !currentTitle.isEmpty()) {
            islandEvent(playing ? "再生中" : "一時停止");
        }
        if (wasPlaying != playing && resumed && !aodDimmed) {
            // 再生/一時停止で操作まわり全体が小さく弾む
            if (transportRow != null) {
                transportRow.setScaleX(playing ? 0.985f : 1.015f);
                transportRow.setScaleY(playing ? 1.02f : 0.99f);
                Springs.scaleXY(transportRow, 1f, 1f, 0.45f, 0.62f);
            }
            pop(title, playing ? 1.03f : 0.985f);
            if (seekBox != null) pop(seekBox, 1.015f);
            if (volumeRow != null
                    && volumeRow.getVisibility() == View.VISIBLE) {
                pop(volumeRow, 1.02f);
            }
        }
        visualizer.setPlaying(playing);
        updateFrameLoop();
        updateProgress();
        MusicWidgetProvider.updateAll(this);
    }

    private void updateProgress() {
        if (controller == null || seeking) return;
        PlaybackState s;
        try {
            s = controller.getPlaybackState();
        } catch (Exception e) {
            setController(null);
            refreshController();
            return;
        }
        if (s == null) return;
        long pos = s.getPosition();
        if (s.getState() == PlaybackState.STATE_PLAYING
                && s.getLastPositionUpdateTime() > 0) {
            long dt = SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime();
            if (dt > 0) pos += (long) (dt * s.getPlaybackSpeed());
        }
        if (pos < 0) pos = 0;
        if (island != null) island.setProgress(pos, durationMs);
        if (lyricsOpen) updateLyricsPosition(pos);
        if (durationMs <= 0) {
            progress.setFraction(0f);
            elapsed.setText(fmt(pos));
            total.setText("--:--");
            return;
        }
        if (pos > durationMs) pos = durationMs;
        progress.setFraction((float) pos / (float) durationMs);
        long sec = pos / 1000;
        if (sec != lastElapsedSec) {
            lastElapsedSec = sec;
            elapsed.setText(fmt(pos));
        }
    }

    private String fmt(long ms) {
        long sec = ms / 1000;
        return String.format(Locale.JAPAN, "%d:%02d", sec / 60, sec % 60);
    }

    // ---------- 操作 ----------
    private void cmd(int which) {
        if (which == 0 || which == 2) {
            lastManualSkipMs = SystemClock.uptimeMillis();
        }
        if (controller == null) { refreshController(); return; }
        haptic(playBtn);
        try {
            MediaController.TransportControls tc = controller.getTransportControls();
            if (which == 0) tc.skipToPrevious();
            else if (which == 2) tc.skipToNext();
            else {
                PlaybackState s = controller.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) tc.pause();
                else tc.play();
            }
        } catch (Exception e) {
            toast("操作できませんでした");
            refreshController();
        }
    }

    private void volume(boolean up) {
        try {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
        } catch (Exception ignored) {}
        pop(up ? volUpBtn : volDownBtn, 0.88f);
        updateVolLabel();
        showVolumeOverlay();
    }

    /**
     * 今の画面がカバー画面らしいか（ほぼ正方形の小さい画面）。
     * アイランド位置・サイズを画面ごとに保存するための判定。
     */
    private boolean isCoverScreen() {
        // 自分のウィンドウが小さいほぼ正方形ならカバー画面。
        // ヒンジ角度等による判定（Displays）でも閉じていればカバー画面。
        if (Displays.looksLikeCoverSize(this, lastW, lastH)) return true;
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        if (Displays.looksLikeCoverSize(this, dm.widthPixels, dm.heightPixels)) {
            return true;
        }
        return Displays.isCoverActive(this);
    }

    /** 保存済みのアイランド位置・サイズをアプリ内アイランドへ反映。 */
    private void applyIslandLayout() {
        if (island == null) return;
        boolean cover = isCoverScreen();
        int scalePct = Prefs.islandScalePct(this, cover);
        island.setUiScale(scalePct / 100f);
        boolean autoPos = !cover && Prefs.islandAutoPos(this);
        island.setCameraPill(!cover
                && (Prefs.islandCameraPill(this) || autoPos));
        int offsetX = Prefs.islandOffsetX(this, cover);
        int offsetY = Prefs.islandOffsetY(this, cover);
        if (!cover) {
            IslandPosition.Result cam = IslandPosition.detect(this, island);
            if (cam != null && cam.confidence >= 40) {
                island.setCameraBlankDp(cam.widthDp());
                if (autoPos) {
                    // 手動設定より自動認識を優先するのは自動ONのときだけ。
                    // スライダーを手で動かすと自動はOFFになる。
                    offsetX = cam.offsetXDp();
                    offsetY = cam.offsetYDp(scalePct);
                }
            }
        }
        // 自動認識の再適用で1dpだけ揺れる場合は無視して固定する
        // （島が若干動いて見える対策）
        if (islandAppliedX != Integer.MIN_VALUE
                && islandAppliedCover == cover
                && Math.abs(offsetX - islandAppliedX) <= 1
                && Math.abs(offsetY - islandAppliedY) <= 1) {
            offsetX = islandAppliedX;
            offsetY = islandAppliedY;
        } else {
            islandAppliedX = offsetX;
            islandAppliedY = offsetY;
            islandAppliedCover = cover;
        }
        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) island.getLayoutParams();
        if (lp == null) return;
        // 変化がないときは再レイアウトしない（フレーム再配置で
        // 中心が数pxずれて見えるのを防ぐ）
        int topMargin = dp(8 + offsetY);
        if (lp.topMargin != topMargin || lp.leftMargin != 0
                || lp.gravity != (Gravity.TOP
                        | Gravity.CENTER_HORIZONTAL)) {
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            // 横ずれはmarginではなくtranslationで（中央寄せの計算に
            // 引きずられず、指定dpぶん正確にずらすため）
            lp.leftMargin = 0;
            lp.topMargin = topMargin;
            island.setLayoutParams(lp);
        }
        float tx = dp(offsetX);
        if (island.getTranslationX() != tx) island.setTranslationX(tx);
    }

    /**
     * インカメ位置プリセット（メイン画面のみ）。
     * アイランド中心がフロントカメラ中心に合うよう位置を自動設定し、
     * 通常時ピルを小さくしてカメラと一体化させる。
     * 以後は自動位置認識が回転・画面切替でも合わせ直す。
     */
    private void applyCameraPreset() {
        if (isCoverScreen()) {
            toast("インカメ位置はメイン画面で設定してください");
            return;
        }
        IslandPosition.Result cam = IslandPosition.detect(this, island);
        if (cam == null || cam.confidence < 40) {
            toast("インカメ位置を検出できませんでした。"
                    + "スライダーで手動で合わせてください");
            return;
        }
        int scalePct = 90;
        Prefs.setIslandScalePct(this, false, scalePct);
        Prefs.setIslandOffsetX(this, false, cam.offsetXDp());
        Prefs.setIslandOffsetY(this, false, cam.offsetYDp(scalePct));
        Prefs.setIslandCameraPill(this, true);
        Prefs.setIslandAutoPos(this, true);
        applyIslandLayout();
        IslandController.refreshAll();
        previewIslandLayout();
        toast("インカメ位置に合わせました（信頼度"
                + cam.confidence + "%）");
        rebuildSettingsKeepingScroll();
    }

    /** 位置調節中のプレビュー（設定シートの上に出して拡大表示）。 */
    private void previewIslandLayout() {
        if (island == null) return;
        islandPreviewing = true;
        if (root != null) root.bringChildToFront(island);
        island.setVisibility(View.VISIBLE);
        // オフ設定でも調節中は見えるよう直接表示する
        island.setTrack(currentArt, currentTitle, currentArtist, playing,
                displayedAccent != 0 ? displayedAccent : targetAccent());
        island.showEvent("位置プレビュー");
        handler.removeCallbacks(collapseIslandRunnable);
        handler.postDelayed(collapseIslandRunnable, 3200);
    }

    /** 独自音量オーバーレイを表示し、1.6秒後にフェードアウトする。 */
    /** アイランドにイベント表示（数秒で収束）。アプリ内アイランド有効時のみ。 */
    private void islandEvent(String text) {
        if (island == null || Prefs.islandMode(this) == 0 || aodDimmed) return;
        if (!islandPlayingGate()) return;
        // アプリ内ではアイランドを出さない（設定ON時、既定ON）
        if (Prefs.islandHideInApp(this) && !islandPreviewing) return;
        // サブディスプレイではアイランドを出さない（設定ON時、既定ON）
        if (Prefs.islandHideOnCover(this) && isCoverScreen()
                && !islandPreviewing) return;
        // 設定シート表示中はイベントでも出さない（位置プレビューを除く）
        if (sheet != null && sheet.getVisibility() == View.VISIBLE
                && !islandPreviewing) return;
        island.setVisibility(View.VISIBLE);
        island.setTrack(currentArt, currentTitle, currentArtist, playing,
                displayedAccent != 0 ? displayedAccent : targetAccent());
        island.showEvent(text);
        handler.removeCallbacks(collapseIslandRunnable);
        handler.postDelayed(collapseIslandRunnable, 3200);
    }

    private void showVolumeOverlay() {
        if (volumeOverlay == null || audio == null) return;
        // 音量はアイランドに出さず、独自オーバーレイだけで見せる
        int cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        boolean muted = false;
        try { muted = audio.isStreamMute(AudioManager.STREAM_MUSIC); }
        catch (Exception ignored) {}
        float f = muted || max <= 0 ? 0f : (float) cur / (float) max;
        volumeOverlay.setStyle(displayedAccent != 0 ? displayedAccent
                : targetAccent(), Prefs.btnStyle(this), glassBackdrop);
        volumeOverlay.setFraction(f);
        // コンパクトモードでは小さく（右端・中央寄せのまま）
        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) volumeOverlay.getLayoutParams();
        int wantW = compactMode ? dp(42) : dp(52);
        int wantH = compactMode ? dp(150) : dp(220);
        if (lastH > 0) wantH = Math.min(wantH, (int) (lastH * 0.72f));
        if (lp.width != wantW || lp.height != wantH) {
            lp.width = wantW;
            lp.height = wantH;
            lp.setMargins(0, 0, compactMode ? dp(6) : dp(10), 0);
            volumeOverlay.setLayoutParams(lp);
        }
        handler.removeCallbacks(hideVolumeRunnable);
        boolean wasHidden = volumeOverlay.getVisibility() != View.VISIBLE;
        volumeOverlay.setVisibility(View.VISIBLE);
        if (wasHidden) {
            // 小さいピルから膨らむ出現モーフ
            volumeOverlay.setPivotX(volumeOverlay.getWidth());
            volumeOverlay.setPivotY(volumeOverlay.getHeight() / 2f);
            volumeOverlay.setScaleX(0.45f);
            volumeOverlay.setScaleY(0.7f);
            volumeOverlay.setAlpha(0f);
            Springs.viewIn(volumeOverlay, 0L, 0.42f, 0.74f);
        } else {
            Springs.alpha(volumeOverlay, 1f, 0.25f, 1f, null);
        }
        handler.postDelayed(hideVolumeRunnable, 1600);
    }

    private void hideVolumeOverlay() {
        if (volumeOverlay == null) return;
        // 右端へ吸い込まれるように縮んで消える
        volumeOverlay.setPivotX(volumeOverlay.getWidth());
        volumeOverlay.setPivotY(volumeOverlay.getHeight() / 2f);
        Springs.scaleXY(volumeOverlay, 0.6f, 0.75f, 0.34f, 0.9f);
        Springs.alpha(volumeOverlay, 0f, 0.3f, 1f,
                () -> volumeOverlay.setVisibility(View.GONE));
    }

    /**
     * ハードウェア音量キーはシステムパネルを出さず、自前で音量を変えて
     * 独自オーバーレイを出す（この画面が表示中のときだけ）。
     */
    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP
                || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
                || keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) {
            try {
                int dir = keyCode == KeyEvent.KEYCODE_VOLUME_UP
                        ? AudioManager.ADJUST_RAISE
                        : keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
                                ? AudioManager.ADJUST_LOWER
                                : AudioManager.ADJUST_TOGGLE_MUTE;
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0);
            } catch (Exception ignored) {}
            updateVolLabel();
            showVolumeOverlay();
            resetAodIdleTimer();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void updateVolLabel() {
        if (volLabel == null) return;
        try {
            int cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            String volText = max > 0 ? "音量 " + (cur * 100 / max) + "%" : "";
            if (!volText.equals(volLabel.getText().toString())) {
                volLabel.setText(volText);
                if (resumed) pop(volLabel, 1.16f);
            }
        } catch (Exception ignored) {}
    }

    // ---------- ビジュアライザー権限 ----------
    private boolean hasRecordPermission() {
        return checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    /** 音の取り方: 0=シミュレーション 1=実音声（マイク） 2=Shizuku経由。 */
    private void onVizSourceSelected(int idx) {
        if (idx == 0) {
            Prefs.setVizSource(this, 0);
            applyAppearance();
            rebuildSettingsKeepingScroll();
            return;
        }
        if (idx == 2) {
            if (ShizukuHelper.isGranted(this)) {
                Prefs.setVizSource(this, 2);
                toast("Shizuku経由で実音声に反応します（マイク権限は不要）");
                applyAppearance();
                rebuildSettingsKeepingScroll();
            } else {
                // まずShizukuの許可を求め、許可されたらこのモードにする
                ShizukuHelper.requestPermission(this, msg ->
                        runOnUiThread(() -> {
                            if (ShizukuHelper.isGranted(this)) {
                                Prefs.setVizSource(this, 2);
                            }
                            toast(msg);
                            applyAppearance();
                            rebuildSettingsKeepingScroll();
                        }));
            }
            return;
        }
        // 実音声（マイク）: Shizuku許可済みなら権限を自動付与して済ませる
        if (hasRecordPermission()) {
            Prefs.setVizSource(this, 1);
            applyAppearance();
            rebuildSettingsKeepingScroll();
            return;
        }
        if (ShizukuHelper.isGranted(this)) {
            ShizukuHelper.grantSetupPermissions(this, msg ->
                    runOnUiThread(() -> {
                        if (hasRecordPermission()) {
                            Prefs.setVizSource(this, 1);
                            toast("Shizukuでマイク権限を付与しました");
                        } else {
                            toast("権限付与に失敗しました: " + msg);
                        }
                        applyAppearance();
                        rebuildSettingsKeepingScroll();
                    }));
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("実音声に反応させるには")
                .setMessage("再生中の音の波形を取るために「マイク」権限が必要です。"
                        + "録音や保存はしません。音の大きさの変化だけを"
                        + "ビジュアライザーの表示に使います。\n\n"
                        + "許可しなくても、再生状態に連動する"
                        + "シミュレーション表示でそのまま使えます。")
                .setPositiveButton("権限を許可する", (d, w) -> {
                    try {
                        requestPermissions(new String[]{
                                android.Manifest.permission.RECORD_AUDIO}, 3);
                    } catch (Exception e) {
                        toast("権限を要求できませんでした");
                        rebuildSettingsKeepingScroll();
                    }
                })
                .setNegativeButton("やめる", (d, w) -> rebuildSettingsKeepingScroll())
                .show();
    }

    @Override public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 3) {
            boolean granted = grantResults.length > 0
                    && grantResults[0]
                            == android.content.pm.PackageManager.PERMISSION_GRANTED;
            Prefs.setVizSource(this, granted ? 1 : 0);
            toast(granted ? "実音声に反応します"
                    : "許可されなかったためシミュレーション表示にします");
            applyAppearance();
            if (sheet != null && sheet.getVisibility() == View.VISIBLE) {
                rebuildSettingsKeepingScroll();
            }
        }
    }

    // ---------- 自動表示設定 ----------
    private boolean canDrawOverlays() {
        try { return Settings.canDrawOverlays(this); }
        catch (Exception e) { return false; }
    }

    private void refreshSettingsUi() {
        if (autoShowCheck == null || settingsNote == null) return;
        suppressToggleEvents = true;
        autoShowCheck.setChecked(Prefs.autoShow(this));
        if (onlyPlayingCheck != null) onlyPlayingCheck.setChecked(Prefs.onlyPlaying(this));
        suppressToggleEvents = false;
        boolean overlay = canDrawOverlays();
        if (overlayBtn != null) overlayBtn.setVisibility(overlay ? View.GONE : View.VISIBLE);
        if (Prefs.autoShow(this) && !overlay) {
            settingsNote.setText("自動表示には「他のアプリの上に表示」許可が必要です。"
                    + "下のボタンから許可してください。");
        } else if (Prefs.autoShow(this)) {
            settingsNote.setText("自動表示ON: 閉じた状態で画面を点けると表示します。"
                    + "自分で閉じた直後30秒は表示しません。");
        } else {
            settingsNote.setText("ONにすると、閉じた状態でカバー画面を点けたときに"
                    + "自動でこの画面が出ます。待機中は通知が1つ表示されます。");
        }
    }

    private void onAutoShowToggled(boolean checked) {
        Prefs.setAutoShow(this, checked);
        if (checked) {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                try {
                    requestPermissions(new String[]{
                            android.Manifest.permission.POST_NOTIFICATIONS}, 2);
                } catch (Exception ignored) {}
            }
            AutoShowService.start(this);
            if (!canDrawOverlays()) {
                toast("「他のアプリの上に表示」許可が必要です");
            } else {
                toast("自動表示をONにしました");
            }
        } else {
            AutoShowService.stop(this);
            toast("自動表示をOFFにしました");
        }
        refreshSettingsUi();
    }

    private void openOverlaySettings() {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
            } catch (Exception ex) {
                toast("設定を開けませんでした");
            }
        }
    }


    // ---------- 進行バーの滑らか更新 ----------
    private void updateFrameLoop() {
        boolean want = resumed && playing && Prefs.showSeek(this);
        if (want && !frameLoopOn) {
            frameLoopOn = true;
            Choreographer.getInstance().postFrameCallback(frameCb);
        } else if (!want) {
            stopFrameLoop();
        }
    }

    private void stopFrameLoop() {
        if (frameLoopOn) {
            frameLoopOn = false;
            try {
                Choreographer.getInstance().removeFrameCallback(frameCb);
            } catch (Exception ignored) {}
        }
    }

    // ---------- アプリ内アップデート ----------
    private boolean canInstallPackages() {
        try {
            return getPackageManager().canRequestPackageInstalls();
        } catch (Exception e) {
            return false;
        }
    }

    /** 設定ボタンのバッジ（新しいバージョンがあるときだけ ●）。 */
    private void refreshUpdateBadge() {
        if (gearBtn == null) return;
        String known = Prefs.knownUpdateVersion(this);
        boolean has = !known.isEmpty()
                && Updater.isNewer(known, Updater.currentVersion(this));
        if (!has && !known.isEmpty()) Prefs.clearKnownUpdate(this);
        gearBtn.setText(has ? "設定 ●" : "設定");
    }

    private void refreshUpdateUi() {
        if (updateBtn == null || updateStatus == null) return;
        String known = Prefs.knownUpdateVersion(this);
        boolean has = pendingRelease != null
                || (!known.isEmpty()
                    && Updater.isNewer(known, Updater.currentVersion(this)));
        if (updateChecking) {
            updateBtn.setText("確認中…");
            updateBtn.setEnabled(false);
            updateStatus.setText("");
        } else if (has) {
            String v = pendingRelease != null ? pendingRelease.version : known;
            updateBtn.setText("v" + v + " に更新する");
            updateBtn.setEnabled(true);
            updateStatus.setText("新しいバージョン v" + v + " があります");
        } else {
            updateBtn.setText("更新を確認");
            updateBtn.setEnabled(true);
            updateStatus.setText("1日1回、起動時に自動で確認します");
        }
    }

    private void onUpdateButton() {
        if (pendingRelease != null) {
            showUpdateDialog(pendingRelease);
            return;
        }
        String known = Prefs.knownUpdateVersion(this);
        if (!known.isEmpty()
                && Updater.isNewer(known, Updater.currentVersion(this))) {
            Updater.Release rel = new Updater.Release();
            rel.version = known;
            rel.apkUrl = Prefs.knownUpdateUrl(this);
            rel.size = Prefs.knownUpdateSize(this);
            rel.notes = "";
            if (rel.apkUrl != null && !rel.apkUrl.isEmpty()) {
                pendingRelease = rel;
                showUpdateDialog(rel);
                return;
            }
        }
        checkUpdate(true);
    }

    /** 起動時の自動確認は1日1回まで。見つかってもバッジだけ出す。 */
    private void maybeAutoCheckUpdate() {
        if (autoCheckedThisLaunch) return;
        autoCheckedThisLaunch = true;
        long last = Prefs.lastUpdateCheck(this);
        if (System.currentTimeMillis() - last < 24L * 60 * 60 * 1000) return;
        checkUpdate(false);
    }

    private void checkUpdate(boolean manual) {
        if (updateChecking) return;
        updateChecking = true;
        refreshUpdateUi();
        Updater.check(this, (rel, error) -> {
            updateChecking = false;
            if (isFinishing() || isDestroyed()) return;
            Prefs.setLastUpdateCheck(this, System.currentTimeMillis());
            if (error != null) {
                if (manual) toast(error);
            } else if (rel != null) {
                pendingRelease = rel;
                Prefs.setKnownUpdate(this, rel.version, rel.apkUrl, rel.size);
                if (manual) showUpdateDialog(rel);
            } else {
                pendingRelease = null;
                Prefs.clearKnownUpdate(this);
                if (manual) toast("最新バージョンです");
            }
            refreshUpdateBadge();
            refreshUpdateUi();
        });
    }

    private void showUpdateDialog(Updater.Release rel) {
        StringBuilder msg = new StringBuilder();
        msg.append("新しいバージョン v").append(rel.version).append(" があります。");
        if (rel.size > 0) {
            msg.append("\nサイズ: 約")
               .append(String.format(Locale.JAPAN, "%.1f MB",
                       rel.size / 1024.0 / 1024.0));
        }
        if (rel.notes != null && !rel.notes.trim().isEmpty()) {
            String notes = rel.notes.trim();
            if (notes.length() > 600) notes = notes.substring(0, 600) + "…";
            msg.append("\n\n").append(notes);
        }
        new AlertDialog.Builder(this)
                .setTitle("アップデート")
                .setMessage(msg.toString())
                .setPositiveButton("ダウンロードして更新",
                        (d, w) -> downloadUpdate(rel))
                .setNegativeButton("あとで", null)
                .show();
    }

    private void downloadUpdate(Updater.Release rel) {
        ProgressBar bar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setPadding(dp(24), dp(16), dp(24), dp(8));
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("v" + rel.version + " をダウンロード中")
                .setView(bar)
                .setCancelable(false)
                .create();
        dlg.show();
        Updater.download(this, rel, new Updater.DownloadCallback() {
            @Override public void onProgress(int percent) {
                bar.setProgress(percent);
            }
            @Override public void onDone(File file, String error) {
                try { dlg.dismiss(); } catch (Exception ignored) {}
                if (isFinishing() || isDestroyed()) return;
                if (error != null || file == null) {
                    toast(error != null ? error : "ダウンロードに失敗しました");
                    return;
                }
                if (!verifyUpdateApk(file)) {
                    //noinspection ResultOfMethodCallIgnored
                    file.delete();
                    toast("更新ファイルの確認に失敗しました");
                    return;
                }
                installApk(file);
            }
        });
    }

    /** ダウンロードしたAPKが自アプリの新しい版で署名も一致するか確認。 */
    @SuppressWarnings("deprecation")
    private boolean verifyUpdateApk(File file) {
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            int flags = Build.VERSION.SDK_INT >= 28
                    ? android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
                    : android.content.pm.PackageManager.GET_SIGNATURES;
            android.content.pm.PackageInfo info =
                    pm.getPackageArchiveInfo(file.getAbsolutePath(), flags);
            if (info == null || !getPackageName().equals(info.packageName)) {
                return false;
            }
            android.content.pm.PackageInfo cur =
                    pm.getPackageInfo(getPackageName(), flags);
            long newCode = Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
            long curCode = Build.VERSION.SDK_INT >= 28
                    ? cur.getLongVersionCode() : cur.versionCode;
            if (newCode <= curCode) return false;
            android.content.pm.Signature[] a;
            android.content.pm.Signature[] b;
            if (Build.VERSION.SDK_INT >= 28) {
                if (cur.signingInfo == null || info.signingInfo == null) return false;
                a = cur.signingInfo.getApkContentsSigners();
                b = info.signingInfo.getApkContentsSigners();
            } else {
                a = cur.signatures;
                b = info.signatures;
            }
            if (a == null || b == null || a.length != b.length) return false;
            java.util.Set<String> setA = new java.util.HashSet<>();
            for (android.content.pm.Signature sig : a) setA.add(sig.toCharsString());
            for (android.content.pm.Signature sig : b) {
                if (!setA.contains(sig.toCharsString())) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void installApk(File file) {
        if (!canInstallPackages()) {
            pendingInstallFile = file;
            new AlertDialog.Builder(this)
                    .setTitle("インストールの許可が必要です")
                    .setMessage("更新をインストールするには、このアプリに"
                            + "「不明なアプリのインストール」を許可してください。"
                            + "設定画面を開きます。許可して戻ると続きが始まります。")
                    .setPositiveButton("設定を開く", (d, w) -> {
                        try {
                            startActivity(new Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Exception e) {
                            toast("設定を開けませんでした");
                        }
                    })
                    .setNegativeButton("あとで", (d, w) -> pendingInstallFile = null)
                    .show();
            return;
        }
        launchInstaller(file);
    }

    private void launchInstaller(File file) {
        try {
            Uri uri = UpdateFileProvider.uriFor(file);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
            i.setClipData(ClipData.newRawUri("", uri));
            startActivity(i);
        } catch (Exception e) {
            toast("インストーラーを開けませんでした");
        }
    }


    // ---------- 常時オン風モード ----------
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (aodDimmed) exitAodDim();
            resetAodIdleTimer();
        }
        return super.dispatchTouchEvent(e);
    }

    private void resetAodIdleTimer() {
        handler.removeCallbacks(aodIdleRunnable);
        if (resumed && Prefs.aodMode(this)
                && (sheet == null || sheet.getVisibility() != View.VISIBLE)) {
            handler.postDelayed(aodIdleRunnable, 15000);
        }
    }

    private void enterAodDim() {
        if (!resumed || !Prefs.aodMode(this) || aodDimmed) return;
        if ((sheet != null && sheet.getVisibility() == View.VISIBLE)
                || (modeOverlay != null
                && modeOverlay.getVisibility() == View.VISIBLE)) {
            resetAodIdleTimer();
            return;
        }
        aodDimmed = true;
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = 0.03f;
            getWindow().setAttributes(lp);
        } catch (Exception ignored) {}
        if (aodDim != null) aodDim.setVisibility(View.VISIBLE);
        updateAodOverlay();
        if (aodOverlay != null) aodOverlay.setVisibility(View.VISIBLE);
        if (content != null) content.setAlpha(0.55f);
        visualizer.setDimmed(true);
        unregisterAccel();
        if (island != null) island.setVisibility(View.GONE);
        if (playBtn != null) playBtn.setMorphEnabled(false);
        aodShiftStep = 0;
        applyAodShift();
        handler.removeCallbacks(aodShiftRunnable);
        handler.postDelayed(aodShiftRunnable, 60000);
    }

    private void exitAodDim() {
        handler.removeCallbacks(aodIdleRunnable);
        handler.removeCallbacks(aodShiftRunnable);
        if (!aodDimmed) return;
        aodDimmed = false;
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            getWindow().setAttributes(lp);
        } catch (Exception ignored) {}
        if (aodDim != null) aodDim.setVisibility(View.GONE);
        if (aodOverlay != null) aodOverlay.setVisibility(View.GONE);
        visualizer.setDimmed(false);
        if (resumed) registerAccel();
        if (island != null && Prefs.islandMode(this) != 0
                && islandPlayingGate()
                && !Displays.islandHiddenOnCover(this)) {
            island.setVisibility(View.VISIBLE);
        }
        if (playBtn != null) playBtn.setMorphEnabled(true);
        if (content != null) {
            content.setAlpha(1f);
            content.setTranslationX(0f);
            content.setTranslationY(0f);
        }
    }

    /** 焼き付き対策: 表示位置を数pxずつずらす。 */
    private void applyAodShift() {
        if (content == null) return;
        float[][] offsets = {{0, 0}, {2, 1}, {-2, 2}, {1, -2}, {-1, -1}};
        float[] o = offsets[aodShiftStep % offsets.length];
        aodShiftStep++;
        content.setTranslationX(dp(o[0]));
        content.setTranslationY(dp(o[1]));
        if (aodOverlay != null) {
            aodOverlay.setTranslationX(dp(o[0]));
            aodOverlay.setTranslationY(dp(o[1]));
        }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
