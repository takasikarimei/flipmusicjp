package jp.flipmusicjp.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * ダイナミックアイランド風ピルのオーバーレイ表示ロジック（v5.2.5で共通化）。
 *
 * 通常はIslandServiceがTYPE_APPLICATION_OVERLAYで表示する。
 * 「ステータスバーより上に表示」がONのときは
 * IslandAccessibilityServiceがTYPE_ACCESSIBILITY_OVERLAYで表示し、
 * ステータスバー／メディアチップより上のレイヤーに描画する。
 * FlipMusicが前面のときはアプリ内アイランドと二重表示しないよう隠す。
 * 画面OFF中は隠し、アニメーションはイベント時のみ（電池配慮）。
 */
final class IslandController {
    /** 稼働中のコントローラー（前面変化を即時通知するため）。 */
    private static final Set<IslandController> INSTANCES =
            new CopyOnWriteArraySet<>();

    /** アプリ前面／設定表示の変化をポーリング待ちなしで即時反映する。 */
    static void refreshAll() {
        for (IslandController c : INSTANCES) {
            c.handler.post(c::refreshNow);
        }
    }

    private final Context context;
    private final int windowType;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private IslandView island;
    private WindowManager.LayoutParams islandLp;
    // v5.2.36: 見た目窓（常時カード寸法・タッチ不可）と透明な
    // タッチ窓（ピル寸法⇄カード寸法）を分ける。見た目窓を
    // リサイズすると瞬間移動するため、リサイズは透明窓だけ。
    private View touchView;
    private WindowManager.LayoutParams touchLp;
    private boolean touchAdded = false;
    private int lastTouchX = Integer.MIN_VALUE;
    private int lastTouchY = Integer.MIN_VALUE;
    private boolean islandAdded = false;
    private boolean islandShown = false;
    private int lastLpX = Integer.MIN_VALUE, lastLpY = Integer.MIN_VALUE;
    // 適用済みオフセット（dp）。自動認識の再適用で1dpだけ
    // 揺れる場合は無視して位置を固定する（若干動く対策）。
    private int appliedOffsetX = Integer.MIN_VALUE;
    private int appliedOffsetY = Integer.MIN_VALUE;
    private boolean appliedCover = false;
    private boolean receiverRegistered = false;
    private boolean destroyed = false;
    private MediaController watched;
    private String lastTitle = "";
    private boolean lastPlaying = false;
    private long lastManualSkipMs = 0L; // 自分で曲送りした時刻
    // 同一曲のジャケットBitmapを使い回す（メタデータ通知のたびに
    // 別コピーが届いてポップ／再生成が繰り返されるのを防ぐ）
    private android.graphics.Bitmap lastArt;
    private String lastArtKey = "";
    // URI/iTunesから取得したジャケット（プレースホルダー差し替え用）
    private android.graphics.Bitmap fetchedArt;
    private String fetchedArtKey = "";
    private String artFetchKey = ""; // 取得中／取得済みの曲キー
    /** ジャケット取得の診断（設定画面表示用）。 */
    static volatile String artDiag = "未取得";
    // ピル中心の画面x座標px（フレームリサイズ時の窓x補正用）
    private int centerXPx = Integer.MIN_VALUE;
    // 非表示のデバウンス（一瞬だけ判定が反転しても消えない）
    private final Runnable pendingHide = () -> {
        // 期限時点でもう一度判定し、本当に隠すべきときだけ隠す
        if (!desiredVisible()) applyIslandVisible(false);
    };
    private final Runnable collapseRunnable = () -> {
        if (island != null) island.collapse();
    };
    private final Runnable visibilityCheck = new Runnable() {
        @Override public void run() {
            if (destroyed) return;
            applyIslandLayout();
            // メタデータを読み直す（後から届くジャケットの反映と
            // 取得失敗時の再試行のため）
            refresh(false);
            updateVisibility();
            handler.postDelayed(this, 1500);
        }
    };

    private final MediaController.Callback mediaCb = new MediaController.Callback() {
        @Override public void onMetadataChanged(android.media.MediaMetadata m) {
            refresh(true);
        }

        @Override public void onPlaybackStateChanged(
                android.media.session.PlaybackState s) {
            refresh(false);
        }

        @Override public void onSessionDestroyed() { watch(); }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            list -> watch();

    /** 開閉でメイン／カバー画面が切り替わったら即座に表示へ反映する。 */
    private final DisplayManager.DisplayListener displayListener =
            new DisplayManager.DisplayListener() {
                @Override public void onDisplayAdded(int displayId) {
                    refreshNow();
                }
                @Override public void onDisplayRemoved(int displayId) {
                    refreshNow();
                }
                @Override public void onDisplayChanged(int displayId) {
                    refreshNow();
                }
            };
    private boolean displayListenerRegistered = false;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                // 画面OFFだけは即座に隠す
                handler.removeCallbacks(pendingHide);
                applyIslandVisible(false);
            } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                updateVisibility();
                refresh(false);
            } else if (Intent.ACTION_POWER_CONNECTED.equals(action)) {
                showEvent("充電開始");
            }
        }
    };

    IslandController(Context context, int windowType) {
        this.context = context;
        this.windowType = windowType;
    }

    void start() {
        Displays.ensureStarted(context);
        wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        island = new IslandView(context);
        // フレーム寸法が変わる瞬間に窓サイズ＋xを一括更新（中心不変）
        island.setFrameListener(this::applyIslandLayout);
        island.setListener(new IslandView.Listener() {
            @Override public void onPrev() {
                lastManualSkipMs = SystemClock.uptimeMillis();
                MediaSessions.control(context, 0);
            }

            @Override public void onPlayPause() {
                MediaSessions.control(context, 1);
            }

            @Override public void onNext() {
                lastManualSkipMs = SystemClock.uptimeMillis();
                MediaSessions.control(context, 2);
            }

            @Override public void onInteract() {
                // 操作中は自動収束を先延ばしする
                handler.removeCallbacks(collapseRunnable);
                handler.postDelayed(collapseRunnable, 3200);
            }

            @Override public void onSeek(long positionMs) {
                MediaSessions.seekTo(context, positionMs);
            }

            @Override public boolean onOutput() {
                if (Build.VERSION.SDK_INT < 30) return false;
                try {
                    Intent i = new Intent(
                            "android.settings.panel.action.MEDIA_OUTPUT");
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(i);
                    return true;
                } catch (Exception e) { return false; }
            }

            @Override public void onOpenApp() {
                Intent i = new Intent(context, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                i.putExtra(MainActivity.EXTRA_FROM_ISLAND, true);
                try { context.startActivity(i); } catch (Exception ignored) {}
            }
        });
        islandLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        // 見た目専用。タッチは透明なタッチ窓が受ける
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        // ステータスバー／インカメ領域まで上げられるように
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 28) {
            islandLp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams
                            .LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            // WindowManagerにインセット分を二重に引かせない
            // （位置は画面座標で自前計算するため）
            islandLp.setFitInsetsTypes(0);
            islandLp.setFitInsetsSides(0);
        }
        // 左上基準で置き、中心xから窓xを自前計算する。フレーム
        // リサイズと同時にxを補正しないと中心がずれて横に動く。
        islandLp.gravity = Gravity.TOP | Gravity.LEFT;
        islandLp.windowAnimations = 0;
        // 透明なタッチ窓。イベントは見た目窓の座標へずらして転送する
        touchView = new View(context) {
            @Override public boolean onTouchEvent(MotionEvent e) {
                float dx = islandLp.x - touchLp.x;
                float dy = islandLp.y - touchLp.y;
                e.offsetLocation(dx, dy);
                boolean r = island.onTouchEvent(e);
                e.offsetLocation(-dx, -dy);
                return r;
            }
        };
        touchLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 28) {
            touchLp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams
                            .LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            touchLp.setFitInsetsTypes(0);
            touchLp.setFitInsetsSides(0);
        }
        touchLp.gravity = Gravity.TOP | Gravity.LEFT;
        touchLp.windowAnimations = 0;
        touchLp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        touchView.setVisibility(View.INVISIBLE);
        applyIslandLayout();
        // ウィンドウを事前に追加しておき、表示切替は可視性だけで行う
        // （addView/removeViewの遅延で出現が遅れるのを避ける）
        island.setVisibility(android.view.View.INVISIBLE);
        try {
            wm.addView(island, islandLp);
            islandAdded = true;
            wm.addView(touchView, touchLp);
            touchAdded = true;
        } catch (Exception ignored) {}
        INSTANCES.add(this);

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        try {
            context.registerReceiver(receiver, filter);
            receiverRegistered = true;
        } catch (Exception ignored) {}

        try {
            MediaSessionManager msm = (MediaSessionManager)
                    context.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm != null) {
                msm.addOnActiveSessionsChangedListener(sessionsListener,
                        MediaSessions.listenerComponent(context), handler);
            }
        } catch (Exception ignored) {}
        try {
            DisplayManager dm = (DisplayManager)
                    context.getSystemService(Context.DISPLAY_SERVICE);
            if (dm != null) {
                dm.registerDisplayListener(displayListener, handler);
                displayListenerRegistered = true;
            }
        } catch (Exception ignored) {}
        watch();
        handler.post(visibilityCheck);
    }

    void refreshNow() {
        applyIslandLayout();
        refresh(false);
        updateVisibility();
    }

    /**
     * 保存済みの位置・サイズをオーバーレイへ反映する。
     * 画面判定はアプリ内と同じヒューリスティック
     * （ほぼ正方形の小さい画面＝カバー画面）。
     */
    private void applyIslandLayout() {
        if (island == null || islandLp == null) return;
        android.util.DisplayMetrics dm =
                context.getResources().getDisplayMetrics();
        boolean cover = Displays.isCoverActive(context)
                || (dm.widthPixels > 0
                && dm.widthPixels <= Prefs.coverDetectMaxWidthPx(context)
                && dm.heightPixels <= dm.widthPixels
                        * ((Prefs.coverDetectRatioPct(context) - 5) / 100f));
        float density = dm.density;
        int scalePct = Prefs.islandScalePct(context, cover);
        island.setUiScale(scalePct / 100f);
        boolean autoPos = !cover && Prefs.islandAutoPos(context);
        island.setCameraPill(!cover
                && (Prefs.islandCameraPill(context) || autoPos));
        int offsetX = Prefs.islandOffsetX(context, cover);
        int offsetY = Prefs.islandOffsetY(context, cover);
        if (!cover) {
            // オーバーレイはカットアウト情報を直接取れないことがあるため、
            // アプリ側で実測して保存した結果も材料にする（IslandPosition）。
            IslandPosition.Result cam =
                    IslandPosition.detect(context, island);
            if (cam != null && cam.confidence >= 40) {
                island.setCameraBlankDp(cam.widthDp());
                if (autoPos) {
                    offsetX = cam.offsetXDp();
                    offsetY = cam.offsetYDp(scalePct);
                }
            }
        }
        if (appliedOffsetX != Integer.MIN_VALUE
                && appliedCover == cover
                && Math.abs(offsetX - appliedOffsetX) <= 1
                && Math.abs(offsetY - appliedOffsetY) <= 1) {
            offsetX = appliedOffsetX;
            offsetY = appliedOffsetY;
        } else {
            appliedOffsetX = offsetX;
            appliedOffsetY = offsetY;
            appliedCover = cover;
        }
        centerXPx = dm.widthPixels / 2 + Math.round(offsetX * density);
        int ny = Math.round((8 + offsetY) * density);
        // 見た目窓は常時カード寸法で固定（表示中リサイズしない）
        int nw = island.frameWidthPx(true);
        int nh = island.frameHeightPx(true);
        int nx = centerXPx - nw / 2;
        if (nx != lastLpX || ny != lastLpY
                || nw != islandLp.width || nh != islandLp.height) {
            lastLpX = nx;
            lastLpY = ny;
            islandLp.width = nw;
            islandLp.height = nh;
            islandLp.x = nx;
            islandLp.y = ny;
            if (islandAdded && wm != null) {
                try { wm.updateViewLayout(island, islandLp); }
                catch (Exception ignored) {}
            }
        }
        // タッチ窓だけピル寸法⇄カード寸法（透明なので瞬間移動しない）
        if (touchLp != null) {
            boolean exp = island.isFrameExpanded();
            int tw = island.frameWidthPx(exp);
            int th = island.frameHeightPx(exp);
            int tx = centerXPx - tw / 2;
            if (tx != lastTouchX || ny != lastTouchY
                    || tw != touchLp.width || th != touchLp.height) {
                lastTouchX = tx;
                lastTouchY = ny;
                touchLp.width = tw;
                touchLp.height = th;
                touchLp.x = tx;
                touchLp.y = ny;
                if (touchAdded && wm != null) {
                    try { wm.updateViewLayout(touchView, touchLp); }
                    catch (Exception ignored) {}
                }
            }
        }
    }

    void destroy() {
        destroyed = true;
        INSTANCES.remove(this);
        handler.removeCallbacksAndMessages(null);
        if (islandAdded && wm != null && island != null) {
            try { wm.removeView(island); } catch (Exception ignored) {}
            islandAdded = false;
            islandShown = false;
        }
        if (touchAdded && wm != null && touchView != null) {
            try { wm.removeView(touchView); } catch (Exception ignored) {}
            touchAdded = false;
        }
        if (displayListenerRegistered) {
            try {
                DisplayManager dm = (DisplayManager)
                        context.getSystemService(Context.DISPLAY_SERVICE);
                if (dm != null) dm.unregisterDisplayListener(displayListener);
            } catch (Exception ignored) {}
            displayListenerRegistered = false;
        }
        if (receiverRegistered) {
            try { context.unregisterReceiver(receiver); }
            catch (Exception ignored) {}
            receiverRegistered = false;
        }
        try {
            MediaSessionManager msm = (MediaSessionManager)
                    context.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm != null) {
                msm.removeOnActiveSessionsChangedListener(sessionsListener);
            }
        } catch (Exception ignored) {}
        if (watched != null) {
            try { watched.unregisterCallback(mediaCb); }
            catch (Exception ignored) {}
            watched = null;
        }
    }

    private void watch() {
        setWatched(MediaSessions.pick(context));
        refresh(false);
    }

    private void setWatched(MediaController mc) {
        boolean same = mc == watched || (mc != null && watched != null
                && mc.getSessionToken() != null
                && mc.getSessionToken().equals(watched.getSessionToken()));
        if (same) {
            watched = mc;
            return;
        }
        if (watched != null) {
            try { watched.unregisterCallback(mediaCb); }
            catch (Exception ignored) {}
        }
        watched = mc;
        if (watched != null) {
            try { watched.registerCallback(mediaCb, handler); }
            catch (Exception ignored) {}
        }
    }

    private void refresh(boolean metadataChanged) {
        // 古いセッションを掴んだままにしない（Spotifyを閉じたら
        // 曲情報が残っていても島を消すため、毎回引き直す）
        MediaController mc = MediaSessions.pick(context);
        setWatched(mc);
        String title = MediaSessions.titleOf(mc);
        String artist = MediaSessions.artistOf(mc);
        boolean playing = MediaSessions.isPlaying(mc);
        int accent = Appearance.accent(context);
        if (island != null) {
            String artKey = (title != null ? title : "") + "\n"
                    + (artist != null ? artist : "");
            // 同一曲でもメタデータを毎回読み直す。Spotifyが先に
            // プレースホルダーを渡し後から本物が届く場合があるため、
            // キャッシュ優先で固定しない。
            android.graphics.Bitmap art = MediaSessions.artOf(mc);
            if (artKey.equals(fetchedArtKey) && fetchedArt != null
                    && !fetchedArt.isRecycled()) {
                // URI/iTunes取得分を優先（プレースホルダー差し替え）
                art = fetchedArt;
            } else {
                maybeFetchArt(artKey, title, artist,
                        MediaSessions.artUriOf(mc));
                if (art == null && artKey.equals(lastArtKey)
                        && lastArt != null && !lastArt.isRecycled()) {
                    art = lastArt;
                }
            }
            if (art != null) {
                lastArt = art;
                lastArtKey = artKey;
            }
            island.setTrack(art,
                    title != null ? title : "",
                    artist != null ? artist : "", playing, accent);
            island.setProgress(MediaSessions.positionOf(mc),
                    MediaSessions.durationOf(mc));
        }
        boolean titleChanged = title != null && !title.equals(lastTitle)
                && !lastTitle.isEmpty();
        // 曲が自動で次へ変わっただけでは展開しない。自分で
        // 曲送りした直後（4秒以内）だけ従来どおり展開する。
        if (metadataChanged && titleChanged
                && SystemClock.uptimeMillis() - lastManualSkipMs < 4000L) {
            showEvent("");
        } else if (playing != lastPlaying && title != null && !title.isEmpty()) {
            showEvent(playing ? "再生中" : "一時停止");
        }
        if (title != null) lastTitle = title;
        lastPlaying = playing;
        // 曲がある間（一時停止中も含む）左側ステータスバーを隠す。
        // アプリを閉じたら（セッション・通知消滅）元に戻す。
        ShizukuHelper.setLeftStatusHiddenWhilePlaying(context,
                MediaSessions.hasLiveTrackSession(context, mc)
                        && Prefs.hideLeftStatusWhilePlaying(context));
        updateVisibility();
    }

    /** ジャケットをURI/iTunesから背景取得し、取れたら即反映する。
     *  失敗時は artFetchKey を戻し、定期チェックで再試行する。 */
    private void maybeFetchArt(String artKey, String title, String artist,
                               String uri) {
        if (artKey == null || artKey.trim().isEmpty()
                || artKey.equals(artFetchKey)) return;
        artFetchKey = artKey;
        new Thread(() -> {
            android.graphics.Bitmap b =
                    MediaSessions.fetchArt(context, title, artist, uri);
            handler.post(() -> {
                if (destroyed) return;
                if (b != null && !b.isRecycled()) {
                    artDiag = "取得OK " + b.getWidth() + "x"
                            + b.getHeight() + "（" + artKey.replace("\n", " / ") + "）";
                    fetchedArt = b;
                    fetchedArtKey = artKey;
                    refresh(false);
                } else if (artKey.equals(artFetchKey)) {
                    artDiag = "取得失敗・再試行中（"
                            + artKey.replace("\n", " / ") + "）";
                    artFetchKey = ""; // 次の定期チェックで再試行
                }
            });
        }).start();
    }

    private void showEvent(String text) {
        if (!playingGate()) return;
        if (island == null || MainActivity.isForeground()
                || MainActivity.isSettingsOpen()
                || Displays.islandHiddenOnCover(context)) return;
        updateVisibility();
        island.showEvent(text);
        handler.removeCallbacks(collapseRunnable);
        handler.postDelayed(collapseRunnable, 3200);
    }

    /**
     * 前面がFlipMusic／画面OFF／カバー画面（設定ON時）のときは隠す。
     * ユーザー補助側が表示を担当しているときは通常オーバーレイ側を隠す。
     */
    private void updateVisibility() {
        setIslandVisible(desiredVisible());
    }

    private boolean desiredVisible() {
        boolean screenOn = true;
        try {
            PowerManager pm = (PowerManager)
                    context.getSystemService(Context.POWER_SERVICE);
            if (pm != null) screenOn = pm.isInteractive();
        } catch (Exception ignored) {}
        boolean a11yHandles = windowType
                != WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                && Prefs.islandAboveStatusBar(context)
                && IslandAccessibilityService.isConnected();
        return screenOn && playingGate() && !MainActivity.isForeground()
                && !MainActivity.isSettingsOpen()
                && Prefs.islandMode(context) == 2
                && !Displays.islandHiddenOnCover(context)
                && !a11yHandles;
    }

    /** 曲がある間だけ表示（設定ON時）。一時停止中も消さないが、
     *  Spotify等を閉じた（セッション・メディア通知が消えた）ら隠す。 */
    private boolean playingGate() {
        if (!Prefs.islandOnlyPlaying(context)) return true;
        return MediaSessions.hasLiveTrackSession(context,
                MediaSessions.pick(context));
    }

    /**
     * 表示は即時、非表示は350ms安定してから。
     * 前面判定・カバー判定・ユーザー補助接続などが一瞬だけ
     * 反転しても、アイランドが消えて戻るちらつきを出さない。
     */
    private void setIslandVisible(boolean visible) {
        if (visible) {
            handler.removeCallbacks(pendingHide);
            applyIslandVisible(true);
        } else if (islandShown) {
            handler.removeCallbacks(pendingHide);
            handler.postDelayed(pendingHide, 350L);
        }
    }

    private void applyIslandVisible(boolean visible) {
        if (wm == null || island == null || visible == islandShown) return;
        islandShown = visible;
        try {
            if (!islandAdded) {
                wm.addView(island, islandLp);
                islandAdded = true;
            }
            if (!touchAdded && touchView != null) {
                wm.addView(touchView, touchLp);
                touchAdded = true;
            }
            if (visible) {
                island.setVisibility(android.view.View.VISIBLE);
                if (touchView != null) {
                    touchLp.flags &=
                            ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                    touchView.setVisibility(android.view.View.VISIBLE);
                    wm.updateViewLayout(touchView, touchLp);
                }
            } else {
                island.setVisibility(android.view.View.INVISIBLE);
                if (touchView != null) {
                    touchLp.flags |=
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                    touchView.setVisibility(android.view.View.INVISIBLE);
                    wm.updateViewLayout(touchView, touchLp);
                }
            }
        } catch (Exception ignored) {}
    }
}
