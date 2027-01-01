package jp.flipmusicjp.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.view.View;

final class GlassBackdrop {
    Bitmap blurredArt; // null可
    int gradTop = 0xFF141B3D;
    int gradBottom = 0xFF05060F;
    /** ジャケットの平均輝度 0..1（リキッドのティント反転用）。 */
    float artLuminance = 0.2f;
}

/**
 * ガラス／リキッド（液体ガラス風）ボタンの描画ヘルパー。
 *
 * Android Canvasには本物の backdrop blur / 屈折が無いため、
 * ぼかしたジャケットをボタン内でサンプリングして再現する。
 * - ガラス（mode=1）: 全面を少し拡大＋ずらす従来の屈折風。
 * - リキッド（mode=2）: 中心はほぼ等倍、外周10%だけ強く屈折させる
 *   レンズの縁、方向性のある細いスペキュラ帯と反対側の暗いリム、
 *   下地輝度で反転するティント、直下の短い接触影で厚みと浮遊感を出す。
 *   均一な白ストロークや強いすりガラス、目立つ色収差は使わない。
 */
final class Glass {
    private Glass() {}

    static final int MODE_STANDARD = 0;
    static final int MODE_GLASS = 1;
    static final int MODE_LIQUID = 2;

    /** 端末の傾き -1..1（スペキュラ方向の微移動用。表示中のみ更新）。 */
    static float tiltX = 0f, tiltY = 0f;

    private static final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path clip = new Path();
    private static final Matrix artMatrix = new Matrix();
    private static final int[] loc = new int[2];

    static Path shapePath(RectF b, float radius) {
        Path path = new Path();
        path.addRoundRect(b, radius, radius, Path.Direction.CW);
        return path;
    }

    /** 従来互換（ガラス、押下点なし）。 */
    static void draw(Canvas canvas, View host, RectF b, float radius,
                     GlassBackdrop bd, int tintAccent, boolean active,
                     boolean pressed) {
        draw(canvas, host, b, radius, bd, tintAccent, active, pressed,
                MODE_GLASS, 0.5f, 0.5f);
    }

    /**
     * ガラス面を描く。bounds はこのViewのローカル座標。
     * host はウィンドウ内の位置取得用（屈折サンプリングの基準）。
     * tintAccent: 0で無色、それ以外はアクセント色で薄く染める（再生ボタン用）。
     * pressFx/pressFy: 押下点の相対位置 0..1（スペキュラを寄せる用）。
     */
    static void draw(Canvas canvas, View host, RectF b, float radius,
                     GlassBackdrop bd, int tintAccent, boolean active,
                     boolean pressed, int mode, float pressFx, float pressFy) {
        if (mode == MODE_LIQUID) {
            drawLiquid(canvas, host, b, radius, bd, tintAccent, active,
                    pressed, pressFx, pressFy);
            return;
        }
        Context ctx = host.getContext();
        float dp = ctx.getResources().getDisplayMetrics().density;
        Path path = shapePath(b, radius);

        // 落ち影（オフセット付きの中立な影。色付きグローは使わない）
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x59000000);
        canvas.save();
        canvas.translate(0, 2.2f * dp);
        canvas.drawPath(path, p);
        canvas.restore();

        canvas.save();
        clip.set(path);
        canvas.clipPath(clip);

        if (!drawArt(canvas, host, b, bd, 1.35f, 0.045f)) {
            drawGradientBase(canvas, b, bd);
        }

        // 暗いティント（明るい背景でも白アイコンのコントラストを確保）
        p.setColor(pressed ? 0x2E000000 : 0x47000000);
        canvas.drawRect(b, p);
        if (tintAccent != 0) {
            p.setColor(Appearance.withAlpha(tintAccent, active ? 70 : 95));
            canvas.drawRect(b, p);
        }
        if (pressed) {
            p.setColor(0x2EFFFFFF);
            canvas.drawRect(b, p);
        }

        // 上部の鏡面ハイライト（楕円の放射グラデーション）
        float hx = b.centerX() - b.width() * 0.12f;
        float hy = b.top + b.height() * 0.16f;
        float hr = Math.max(b.width(), b.height()) * 0.62f;
        p.setShader(new RadialGradient(hx, hy, hr,
                new int[]{0x59FFFFFF, 0x14FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(b, p);
        p.setShader(null);

        // 上から下への光の減衰＋下辺の内側シャドウ
        p.setShader(new LinearGradient(0, b.top, 0, b.bottom,
                new int[]{0x2EFFFFFF, 0x00FFFFFF, 0x00000000, 0x33000000},
                new float[]{0f, 0.38f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(b, p);
        p.setShader(null);

        canvas.restore();

        // 色収差っぽい縁（シアン／マゼンタを1pxずらす）
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, 0.8f * dp));
        RectF rim = new RectF(b);
        rim.inset(0.6f * dp, 0.6f * dp);
        canvas.save();
        canvas.translate(-0.9f * dp, -0.9f * dp);
        p.setColor(0x4D7FE7FF);
        canvas.drawPath(shapePath(rim, Math.max(0, radius - 0.6f * dp)), p);
        canvas.restore();
        canvas.save();
        canvas.translate(0.9f * dp, 0.9f * dp);
        p.setColor(0x40FF8FD8);
        canvas.drawPath(shapePath(rim, Math.max(0, radius - 0.6f * dp)), p);
        canvas.restore();

        // リム: 上が明るく下が少し戻る光の方向
        p.setStrokeWidth(Math.max(1f, 1.1f * dp));
        p.setShader(new LinearGradient(0, b.top, 0, b.bottom,
                new int[]{0xB3FFFFFF, 0x33FFFFFF, 0x1AFFFFFF, 0x59FFFFFF},
                new float[]{0f, 0.35f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(shapePath(rim, Math.max(0, radius - 0.6f * dp)), p);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
    }

    /** リキッド（液体ガラス風）描画。 */
    private static void drawLiquid(Canvas canvas, View host, RectF b, float radius,
                                   GlassBackdrop bd, int tintAccent, boolean active,
                                   boolean pressed, float pressFx, float pressFy) {
        Context ctx = host.getContext();
        float dp = ctx.getResources().getDisplayMetrics().density;
        Path path = shapePath(b, radius);
        // 縦長ピル（音量オーバーレイ）はレンズ強度を落とす
        boolean tallPill = b.height() > b.width() * 1.8f;

        // 接触影: 直下に短く薄く。押下中は短く濃く（浮きが減る）
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        int[] shadowAlphas = pressed
                ? new int[]{0x2E, 0x2A, 0x24, 0x1D, 0x14}
                : new int[]{0x1F, 0x1B, 0x16, 0x11, 0x0B};
        float shadowBase = pressed ? 0.8f : 1.6f;
        for (int i = 0; i < shadowAlphas.length; i++) {
            p.setColor(shadowAlphas[i] << 24);
            canvas.save();
            canvas.translate(0, (shadowBase + i * 0.7f) * dp);
            // 下の層ほど少し縮めて影の縁を柔らかくする（段差防止）
            RectF sh = new RectF(b);
            sh.inset(i * 0.9f * dp, i * 0.5f * dp);
            canvas.drawPath(shapePath(sh, Math.max(0, radius - i * 0.9f * dp)), p);
            canvas.restore();
        }

        // API33+ は AGSL の連続屈折（段リングの段差が無い）。
        // ティントは下地輝度で反転し、アクセント染めは薄く混ぜる
        if (bd != null && bd.blurredArt != null) {
            float lum0 = bd.artLuminance;
            int tint = lum0 > 0.55f ? 0x1A000000
                    : lum0 > 0.38f ? 0x10000000 : 0x08FFFFFF;
            if (tintAccent != 0) {
                boolean wide = b.width() > b.height() * 2f;
                tint = Appearance.withAlpha(tintAccent,
                        wide ? 10 : (active ? 18 : 26));
            }
            if (LiquidShader.draw(canvas, host, b, radius, bd, tint,
                    pressed, pressFx, pressFy, dp)) {
                return;
            }
        }

        canvas.save();
        clip.set(path);
        canvas.clipPath(clip);

        // 中心はほぼ等倍（レンズ越しでも像が暴れない）
        boolean drewArt = drawArt(canvas, host, b, bd, 1.03f, 0.015f);
        if (!drewArt) drawGradientBase(canvas, b, bd);

        // 外周の縁リングを多段で屈折させる（厚いガラスの縁）。
        // 外側ほど強く、内側へ向けて段階的に等倍へ戻すと
        // レンズの曲面らしく像が流れる。
        if (drewArt) {
            float minSide = Math.min(b.width(), b.height());
            // 段階を細かくして屈折の段差（バンディング）を減らす
            // 段を細かくして屈折の段差（バンディング）を目立たなくする
            float[] ringInsets = {0.20f, 0.185f, 0.17f, 0.155f, 0.14f,
                    0.125f, 0.11f, 0.095f, 0.08f, 0.065f, 0.05f, 0.035f};
            float[] ringLens = tallPill
                    ? new float[]{1.03f, 1.05f, 1.07f, 1.09f, 1.11f, 1.13f,
                            1.15f, 1.18f, 1.20f, 1.23f, 1.26f, 1.30f}
                    : new float[]{1.04f, 1.07f, 1.10f, 1.14f, 1.18f, 1.22f,
                            1.27f, 1.32f, 1.37f, 1.43f, 1.49f, 1.56f};
            float[] ringShift = {0.012f, 0.02f, 0.028f, 0.036f, 0.045f,
                    0.054f, 0.063f, 0.072f, 0.082f, 0.092f, 0.102f, 0.112f};
            for (int i = 0; i < ringInsets.length; i++) {
                float inset = minSide * ringInsets[i];
                RectF inner = new RectF(b);
                inner.inset(inset, inset);
                if (inner.width() <= 4 || inner.height() <= 4) continue;
                canvas.save();
                canvas.clipOutPath(shapePath(inner,
                        Math.max(0, radius - inset)));
                drawArt(canvas, host, b, bd, ringLens[i], ringShift[i]);
                canvas.restore();
            }
        }

        // ティントは下地輝度で反転: 明るいジャケットでは暗いガラス、
        // 暗いジャケットでは明るいガラス。中間グレーの固定ティントは使わない
        float lum = bd != null ? bd.artLuminance : 0.2f;
        if (!drewArt) lum = 0.15f;
        // ティントは薄くして透明感を出す（濃いと滲んで見える）
        if (lum > 0.55f) {
            p.setColor(pressed ? 0x1F000000 : 0x2E000000);
            canvas.drawRect(b, p);
        } else if (lum > 0.38f) {
            p.setColor(pressed ? 0x14000000 : 0x1F000000);
            canvas.drawRect(b, p);
        } else {
            p.setColor(0x0AFFFFFF);
            canvas.drawRect(b, p);
            p.setColor(pressed ? 0x0A000000 : 0x14000000);
            canvas.drawRect(b, p);
        }
        if (tintAccent != 0) {
            // 横長カプセル全面を染めると色が滲むため面積で弱める
            boolean widePlate = b.width() > b.height() * 2f;
            int tintAlpha = widePlate ? 10 : (active ? 20 : 30);
            p.setColor(Appearance.withAlpha(tintAccent, tintAlpha));
            canvas.drawRect(b, p);
        }
        if (pressed) {
            p.setColor(0x14FFFFFF);
            canvas.drawRect(b, p);
        }

        // 方向性スペキュラ: 左上から入る極細の帯。
        // 端末の傾きで光源方向がわずかに動く（±8%まで）。
        float tx = tiltX * b.width() * 0.08f;
        float ty = tiltY * b.height() * 0.06f;
        int specMid = tintAccent != 0
                ? Appearance.withAlpha(tintAccent, 0x1F) : 0x0FFFFFFF;
        p.setShader(new LinearGradient(b.left + tx, b.top + ty,
                b.left + b.width() * 0.75f + tx, b.top + b.height() * 0.75f + ty,
                new int[]{0x99FFFFFF, 0x40FFFFFF, specMid, 0x00FFFFFF},
                new float[]{0f, 0.06f, 0.16f, 0.30f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(b, p);
        p.setShader(null);

        // 押下点（未押下時は左上寄り＋傾き）へ寄る小さな鏡面ハイライト
        float hx = b.left + b.width() * (pressed ? pressFx : 0.32f)
                + (pressed ? 0 : tx);
        float hy = b.top + b.height() * (pressed ? pressFy : 0.18f)
                + (pressed ? 0 : ty);
        float hr = Math.max(b.width(), b.height()) * (pressed ? 0.34f : 0.38f);
        p.setShader(new RadialGradient(hx, hy, hr,
                new int[]{pressed ? 0x40FFFFFF : 0x1FFFFFFF, 0x00FFFFFF},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(b, p);
        p.setShader(null);

        // 下辺の内側シャドウ（厚み）
        p.setShader(new LinearGradient(0, b.top, 0, b.bottom,
                new int[]{0x00FFFFFF, 0x00000000, 0x2E000000},
                new float[]{0f, 0.78f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(b, p);
        p.setShader(null);

        canvas.restore();

        // 色収差リムは安っぽく見えるため廃止（AGSL側も縁だけ極弱）
        p.setStyle(Paint.Style.STROKE);
        RectF rim = new RectF(b);
        rim.inset(0.8f * dp, 0.8f * dp);
        float rimRadius = Math.max(0, radius - 0.8f * dp);

        // リム: 左上が明るく右下は暗い（全周均一の白線にしない）。
        // アクセント色を縁の内部反射として薄く混ぜる。
        int rimBright = tintAccent != 0
                ? Appearance.mix(0xFFFFFFFF, tintAccent, 0.22f) : 0xFFFFFFFF;
        int rimDark = tintAccent != 0
                ? Appearance.withAlpha(
                        Appearance.mix(0xFF000000, tintAccent, 0.18f), 0x66)
                : 0x66000000;
        p.setStrokeWidth(Math.max(1f, 1.2f * dp));
        p.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                new int[]{Appearance.withAlpha(rimBright, 0xF2),
                        0x40FFFFFF, 0x14FFFFFF, rimDark},
                new float[]{0f, 0.35f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(shapePath(rim, rimRadius), p);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
    }

    /**
     * ぼかしジャケットを屈折サンプリングして描く。
     * lens: 拡大率（大きいほど歪む）。shiftFactor: 画面中心からのずれ量。
     * 描けたらtrue。
     */
    private static boolean drawArt(Canvas canvas, View host, RectF b,
                                   GlassBackdrop bd, float lens, float shiftFactor) {
        if (bd == null || bd.blurredArt == null || bd.blurredArt.isRecycled()) {
            return false;
        }
        View root = host.getRootView();
        int winW = root != null ? root.getWidth() : 0;
        int winH = root != null ? root.getHeight() : 0;
        if (winW <= 0 || winH <= 0) return false;
        host.getLocationInWindow(loc);
        float btnCx = loc[0] + b.centerX();
        float btnCy = loc[1] + b.centerY();
        root.getLocationInWindow(loc);
        btnCx -= loc[0];
        btnCy -= loc[1];
        Bitmap art = bd.blurredArt;
        float cover = Math.max((float) winW / art.getWidth(),
                (float) winH / art.getHeight());
        float shiftX = (btnCx - winW / 2f) * shiftFactor / cover;
        float shiftY = (btnCy - winH / 2f) * shiftFactor / cover;
        float scx = btnCx / cover + shiftX
                - (winW / cover - art.getWidth()) / 2f;
        float scy = btnCy / cover + shiftY
                - (winH / cover - art.getHeight()) / 2f;
        // 整数Rectの切り取りだとサンプリング位置が1px単位で跳び、
        // 素材解像度が上がるほど粗さ・ちらつきになる。
        // Matrixでサブピクセル位置のまま描く（呼び出し側でクリップ済み）。
        float scale = cover * lens;
        artMatrix.setScale(scale, scale);
        artMatrix.postTranslate(b.centerX() - scx * scale,
                b.centerY() - scy * scale);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.WHITE);
        p.setFilterBitmap(true);
        p.setDither(true);
        canvas.drawBitmap(art, artMatrix, p);
        p.setFilterBitmap(false);
        p.setDither(false);
        return true;
    }

    private static void drawGradientBase(Canvas canvas, RectF b, GlassBackdrop bd) {
        int top = bd != null ? bd.gradTop : 0xFF141B3D;
        int bottom = bd != null ? bd.gradBottom : 0xFF05060F;
        p.setShader(new LinearGradient(b.left, b.top - b.height() * 0.3f,
                b.right, b.bottom + b.height() * 0.3f,
                lighten(top, 0.25f), bottom, Shader.TileMode.CLAMP));
        canvas.drawRect(b, p);
        p.setShader(null);
    }

    private static int lighten(int color, float f) {
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);
        r += (255 - r) * f; g += (255 - g) * f; b += (255 - b) * f;
        return Color.rgb(r, g, b);
    }
}

/**
 * Canvas描画のトランスポートボタン。
 * 絵文字グリフに依存せず、Samsung端末でもシャープに描画される。
 * type: 0=前へ 1=再生/一時停止 2=次へ 3=シャッフル 4=追加（＋）
 */
final class TransportButton extends View {
    private final int type;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int accent = Color.WHITE;
    private int shape = 0; // 0=丸 1=角丸四角
    private boolean primary = false;
    private boolean playing = false;
    private boolean active = false; // シャッフルON等の状態表示
    private int glassStyle = Glass.MODE_GLASS;
    private GlassBackdrop backdrop;
    private boolean pressedVisual = false;
    private float pressFx = 0.5f, pressFy = 0.5f;
    private float glowLevel = 0f; // ビジュアライザー連動のグロー強さ 0..1
    private float morph = 0f; // 0=再生三角 1=一時停止バー（頂点補間）
    private float iconPop = 1f; // 再生切替時のアイコンの跳ね
    private final Object morphKey = new Object();
    private final Object popKey = new Object();
    private boolean morphEnabled = true;
    private boolean inCapsule = false;
    private float lastTouchX, lastTouchY;
    private long lastTouchMs;

    /** カプセル統合時: 自前のガラス面を描かずアイコンだけ載せる。 */
    void setInCapsule(boolean v) { if (inCapsule != v) { inCapsule = v; invalidate(); } }

    /** 常時オン風の減光中など、動きを止めたいときに使う。 */
    void setMorphEnabled(boolean enabled) {
        morphEnabled = enabled;
        if (!enabled) Springs.cancel(morphKey);
    }

    /** 再生ボタン背後の淡いグロー（ビジュアライザーの全体レベル）。 */
    void setGlowLevel(float v) {
        float nv = Math.max(0f, Math.min(1f, v));
        if (Math.abs(nv - glowLevel) > 0.02f) {
            glowLevel = nv;
            invalidate();
        }
    }

    void setActive(boolean active) {
        if (this.active != active) { this.active = active; invalidate(); }
    }

    boolean isActive() { return active; }

    TransportButton(Context c, int type, String description) {
        super(c);
        this.type = type;
        setClickable(true);
        setFocusable(true);
        setContentDescription(description);
    }

    void setStyle(int accent, int shape, boolean primary) {
        setStyle(accent, shape, primary, glassStyle, backdrop);
    }

    /** glassStyle: 0=標準 1=ガラス 2=リキッド。 */
    void setStyle(int accent, int shape, boolean primary,
                  int glassStyle, GlassBackdrop backdrop) {
        this.accent = accent;
        this.shape = shape;
        this.primary = primary;
        this.glassStyle = glassStyle;
        this.backdrop = backdrop;
        invalidate();
    }

    void setPlaying(boolean playing) {
        if (this.playing != playing) {
            this.playing = playing;
            setContentDescription(playing ? "一時停止" : "再生");
            float target = playing ? 1f : 0f;
            if (!morphEnabled) {
                Springs.cancel(morphKey);
                morph = target;
                invalidate();
                return;
            }
            // バネ物理: 途中切り返しでも速度を引き継いで自然に反転する
            Springs.animate(morphKey, morph, target, 0.28f, 0.68f,
                    val -> {
                        morph = Math.max(-0.12f, Math.min(1.12f, val));
                        invalidate();
                    }, null);
            iconPop = 0.72f;
            Springs.animate(popKey, iconPop, 1f, 0.42f, 0.58f,
                    val -> { iconPop = val; invalidate(); }, null);
        }
    }

    boolean isPlaying() { return playing; }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressedVisual = true;
                lastTouchX = e.getX(); lastTouchY = e.getY();
                lastTouchMs = e.getEventTime();
                if (getWidth() > 0) pressFx = e.getX() / getWidth();
                if (getHeight() > 0) pressFy = e.getY() / getHeight();
                invalidate();
                // リキッドはたわむように約0.96まで、入りは速く
                float downScale = glassStyle == Glass.MODE_LIQUID ? 0.92f : 0.90f;
                Springs.scale(this, downScale, 0.16f, 0.9f);
                break;
            case MotionEvent.ACTION_MOVE:
                if (pressedVisual && glassStyle == Glass.MODE_LIQUID) {
                    if (getWidth() > 0) pressFx = e.getX() / getWidth();
                    if (getHeight() > 0) pressFy = e.getY() / getHeight();
                    // 速度連動の非対称な伸び（液体のたわみ）
                    long now = e.getEventTime();
                    long dt = Math.max(1, now - lastTouchMs);
                    float vx = (e.getX() - lastTouchX) / dt * 1000f;
                    float vy = (e.getY() - lastTouchY) / dt * 1000f;
                    float sx = 0.97f + Math.max(-0.04f,
                            Math.min(0.06f, Math.abs(vx) / 1800f * 0.06f));
                    float sy = 0.97f + Math.max(-0.04f,
                            Math.min(0.06f, Math.abs(vy) / 1800f * 0.06f));
                    setScaleX(sx); setScaleY(sy);
                    lastTouchX = e.getX(); lastTouchY = e.getY();
                    lastTouchMs = now;
                    invalidate();
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                pressedVisual = false;
                invalidate();
                // 戻りはバネで液体らしく（押下の速度を引き継ぐ）
                Springs.scale(this, 1f,
                        glassStyle == Glass.MODE_LIQUID ? 0.45f : 0.3f,
                        glassStyle == Glass.MODE_LIQUID ? 0.55f : 0.85f);
                break;
        }
        return super.onTouchEvent(e);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float size = Math.min(w, h);
        float pad = Appearance.dp(getContext(), 3);
        float r = size / 2f - pad;
        RectF bounds = new RectF(cx - r, cy - r, cx + r, cy + r);
        float radius = shape == 0 ? r : r * 0.42f;

        // ビジュアライザー連動グロー（再生ボタンの背後、淡く）
        if (primary && glowLevel > 0.01f) {
            float gr = r * (1.25f + 0.55f * glowLevel);
            int a = (int) (28 + 95 * glowLevel);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(cx, cy, gr,
                    new int[]{Appearance.withAlpha(accent, a),
                            Appearance.withAlpha(accent, a / 3),
                            Appearance.withAlpha(accent, 0)},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, gr, paint);
            paint.setShader(null);
        }

        int iconColor;
        if (inCapsule && glassStyle == Glass.MODE_LIQUID) {
            // カプセル板の上にアイコンだけ。再生はアクセントの淡い円盤＋リング
            if (primary) {
                // 円盤は薄く、リングと上辺ハイライトで輪郭をシャープに
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Appearance.withAlpha(accent, pressedVisual ? 0x40 : 0x24));
                canvas.drawCircle(cx, cy, r * 0.92f, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, Appearance.dp(getContext(), 1.6f)));
                paint.setColor(Appearance.withAlpha(accent, 0xB3));
                canvas.drawCircle(cx, cy, r * 0.92f, paint);
                paint.setStrokeWidth(Math.max(1f, Appearance.dp(getContext(), 1.2f)));
                paint.setColor(0x99FFFFFF);
                float rr = r * 0.92f;
                canvas.drawArc(new RectF(cx - rr, cy - rr, cx + rr, cy + rr),
                        195f, 95f, false, paint);
                paint.setStyle(Paint.Style.FILL);
            } else if (active) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Appearance.withAlpha(accent, 0x2E));
                canvas.drawCircle(cx, cy, r * 0.82f, paint);
            }
            if (pressedVisual) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0x1FFFFFFF);
                canvas.drawCircle(cx, cy, r * 0.88f, paint);
            }
            iconColor = active && !primary ? accent : Color.WHITE;
        } else if (glassStyle != Glass.MODE_STANDARD) {
            Glass.draw(canvas, this, bounds, radius, backdrop,
                    primary || active ? accent : 0, active, pressedVisual,
                    glassStyle, pressFx, pressFy);
            iconColor = active && !primary ? accent : Color.WHITE;
        } else {
            // 背景（標準スタイル）
            paint.setStyle(Paint.Style.FILL);
            if (primary) {
                paint.setColor(Appearance.withAlpha(accent, 70));
                drawShape(canvas, cx, cy, r + Appearance.dp(getContext(), 4));
                paint.setColor(accent);
            } else if (active) {
                paint.setColor(Appearance.withAlpha(accent, 90));
            } else {
                paint.setColor(pressedVisual ? 0x40FFFFFF : 0x26FFFFFF);
            }
            drawShape(canvas, cx, cy, r);
            if (!primary) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Appearance.dp(getContext(), 1));
                paint.setColor(0x33FFFFFF);
                drawShape(canvas, cx, cy, r - 0.5f);
                paint.setStyle(Paint.Style.FILL);
            }
            iconColor = primary ? Appearance.onColor(accent)
                    : (active ? accent : Color.WHITE);
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(iconColor);
        if (glassStyle != Glass.MODE_STANDARD) {
            // 明るいジャケットの上でも読めるようアイコンに影
            float dp = getContext().getResources().getDisplayMetrics().density;
            paint.setShadowLayer(2.2f * dp, 0, 1.2f * dp, 0x99000000);
        }
        float s = r * (type >= 3 ? 0.44f : 0.52f)
                * (type == 1 ? iconPop : 1f); // アイコンの半サイズ
        Path p = new Path();
        if (type == 4) {
            // ＋
            float bw = s * 0.34f;
            canvas.drawRoundRect(new RectF(cx - bw / 2f, cy - s, cx + bw / 2f, cy + s),
                    bw * 0.4f, bw * 0.4f, paint);
            canvas.drawRoundRect(new RectF(cx - s, cy - bw / 2f, cx + s, cy + bw / 2f),
                    bw * 0.4f, bw * 0.4f, paint);
            paint.clearShadowLayer();
            return;
        }
        if (type == 3) {
            // シャッフル: 交差する2本の矢印
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, s * 0.22f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            float x0 = cx - s, x1 = cx + s * 0.55f;
            float yT = cy - s * 0.62f, yB = cy + s * 0.62f;
            p.moveTo(x0, yT);
            p.cubicTo(cx - s * 0.2f, yT, cx - s * 0.2f, yB, x1, yB);
            canvas.drawPath(p, paint);
            p.reset();
            p.moveTo(x0, yB);
            p.cubicTo(cx - s * 0.2f, yB, cx - s * 0.2f, yT, x1, yT);
            canvas.drawPath(p, paint);
            paint.setStyle(Paint.Style.FILL);
            float ah = s * 0.42f;
            p.reset();
            p.moveTo(cx + s, yT);
            p.lineTo(x1 - ah * 0.4f, yT - ah * 0.62f);
            p.lineTo(x1 - ah * 0.4f, yT + ah * 0.62f);
            p.close();
            canvas.drawPath(p, paint);
            p.reset();
            p.moveTo(cx + s, yB);
            p.lineTo(x1 - ah * 0.4f, yB - ah * 0.62f);
            p.lineTo(x1 - ah * 0.4f, yB + ah * 0.62f);
            p.close();
            canvas.drawPath(p, paint);
            if (active) {
                canvas.drawCircle(cx, cy + r * 0.78f, Math.max(2.5f, s * 0.13f), paint);
            }
            paint.clearShadowLayer();
            return;
        }
        if (type == 1) {
            // 三角を2つの四角形に分解し、一時停止の2本バーへ頂点補間する
            float t = morph;
            // 左片: 三角の左スライス → 左バー
            float[][] quadL = {
                    {-0.62f, -1f, -0.76f, -1f},
                    {-0.05f, -0.55f, -0.34f, -1f},
                    {-0.05f, 0.55f, -0.34f, 1f},
                    {-0.62f, 1f, -0.76f, 1f}};
            // 右片: 三角の先端 → 右バー
            float[][] quadR = {
                    {-0.05f, -0.55f, 0.34f, -1f},
                    {0.95f, 0f, 0.76f, -1f},
                    {0.95f, 0f, 0.76f, 1f},
                    {-0.05f, 0.55f, 0.34f, 1f}};
            for (float[][] quad : new float[][][]{quadL, quadR}) {
                p.reset();
                for (int i = 0; i < 4; i++) {
                    float x = cx + s * (quad[i][0] + (quad[i][2] - quad[i][0]) * t);
                    float y = cy + s * (quad[i][1] + (quad[i][3] - quad[i][1]) * t);
                    if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
                }
                p.close();
                canvas.drawPath(p, paint);
            }
        } else {
            boolean prev = type == 0;
            float dir = prev ? -1f : 1f;
            // バー
            float barX = cx + dir * s * 0.92f;
            float bw = s * 0.30f;
            canvas.drawRoundRect(new RectF(barX - bw / 2f, cy - s, barX + bw / 2f, cy + s),
                    bw * 0.35f, bw * 0.35f, paint);
            // 三角形
            float tipX = cx + dir * s * 0.55f;
            float baseX = cx - dir * s * 0.85f;
            p.moveTo(tipX, cy);
            p.lineTo(baseX, cy - s);
            p.lineTo(baseX, cy + s);
            p.close();
            canvas.drawPath(p, paint);
        }
        paint.clearShadowLayer();
    }

    private void drawShape(Canvas canvas, float cx, float cy, float r) {
        if (shape == 0) {
            canvas.drawCircle(cx, cy, r, paint);
        } else {
            float rad = r * 0.42f;
            canvas.drawRoundRect(new RectF(cx - r, cy - r, cx + r, cy + r), rad, rad, paint);
        }
    }
}

/**
 * テキスト入りのピルボタン（音量−／＋、設定）。
 * 標準スタイルでは従来の半透明ピル、ガラスでは屈折風ガラスで描く。
 */
final class GlassButton extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String text = "";
    private float textSizePx;
    private int textColor = Color.WHITE;
    private int glassStyle = Glass.MODE_GLASS;
    private GlassBackdrop backdrop;
    private float pressFx = 0.5f, pressFy = 0.5f;
    private float radiusPx = -1; // -1 = 高さの半分（ピル）
    private boolean pressedVisual = false;

    GlassButton(Context c) {
        super(c);
        setClickable(true);
        setFocusable(true);
        textSizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14,
                c.getResources().getDisplayMetrics());
    }

    void setText(String t) {
        text = t != null ? t : "";
        invalidate();
    }

    void setTextSize(float sp) {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
    }

    void setTextSize(int unit, float size) {
        textSizePx = TypedValue.applyDimension(unit, size,
                getResources().getDisplayMetrics());
        invalidate();
    }

    void setTextColor(int color) {
        textColor = color;
        invalidate();
    }

    /** glassStyle: 0=標準 1=ガラス 2=リキッド。 */
    void setGlassStyle(int glassStyle, GlassBackdrop backdrop, float radiusPx) {
        this.glassStyle = glassStyle;
        this.backdrop = backdrop;
        this.radiusPx = radiusPx;
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressedVisual = true;
                if (getWidth() > 0) pressFx = e.getX() / getWidth();
                if (getHeight() > 0) pressFy = e.getY() / getHeight();
                invalidate();
                Springs.scale(this, 0.96f, 0.2f, 0.9f);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                pressedVisual = false;
                invalidate();
                Springs.scale(this, 1f,
                        glassStyle == Glass.MODE_LIQUID ? 0.38f : 0.28f,
                        glassStyle == Glass.MODE_LIQUID ? 0.65f : 0.85f);
                break;
        }
        return super.onTouchEvent(e);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float inset = Appearance.dp(getContext(), 1);
        RectF bounds = new RectF(inset, inset, w - inset, h - inset);
        float radius = radiusPx >= 0 ? Math.min(radiusPx, h / 2f) : h / 2f;

        if (glassStyle != Glass.MODE_STANDARD) {
            Glass.draw(canvas, this, bounds, radius, backdrop, 0, false,
                    pressedVisual, glassStyle, pressFx, pressFy);
        } else {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(pressedVisual ? 0x40FFFFFF : 0x26FFFFFF);
            canvas.drawPath(Glass.shapePath(bounds, radius), paint);
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(textColor);
        paint.setTextSize(textSizePx);
        paint.setTextAlign(Paint.Align.CENTER);
        if (glassStyle != Glass.MODE_STANDARD) {
            float dp = getContext().getResources().getDisplayMetrics().density;
            paint.setShadowLayer(2f * dp, 0, 1f * dp, 0x99000000);
        }
        Paint.FontMetrics fm = paint.getFontMetrics();
        float baseline = h / 2f - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, w / 2f, baseline, paint);
        paint.clearShadowLayer();
    }
}

/**
 * 独自の音量オーバーレイ。右端にガラス風の縦ピルで、
 * スピーカーアイコン＋縦バー＋パーセントを表示する。
 * タッチは透過し、操作を邪魔しない。
 */
final class VolumeOverlayView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int accent = Color.WHITE;
    private float fraction = 0f; // 目標値 0..1
    private float displayFraction = 0f; // バネで追う表示値
    private final Object fractionKey = new Object();
    private GlassBackdrop backdrop;
    private int glassStyle = Glass.MODE_GLASS;

    VolumeOverlayView(Context c) {
        super(c);
        setClickable(false);
        setFocusable(false);
    }

    /** glassStyle: 0=標準 1=ガラス 2=リキッド（縦長のためレンズは弱め）。 */
    void setStyle(int accent, int glassStyle, GlassBackdrop backdrop) {
        this.accent = accent;
        this.glassStyle = glassStyle;
        this.backdrop = backdrop;
        invalidate();
    }

    void setFraction(float f) {
        fraction = Math.max(0f, Math.min(1f, f));
        // バーと％がバネで滑らかに追う（連打でも速度を引き継ぐ）
        Springs.animate(fractionKey, displayFraction, fraction,
                0.32f, 0.82f,
                val -> {
                    displayFraction = Math.max(0f, Math.min(1f, val));
                    invalidate();
                }, null);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float dp = getContext().getResources().getDisplayMetrics().density;
        RectF bounds = new RectF(1.5f * dp, 1.5f * dp, w - 1.5f * dp, h - 1.5f * dp);
        float radius = w / 2f;
        if (glassStyle != Glass.MODE_STANDARD) {
            Glass.draw(canvas, this, bounds, radius, backdrop, 0, false, false,
                    glassStyle, 0.5f, 0.5f);
        } else {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xD914141C);
            canvas.drawPath(Glass.shapePath(bounds, radius), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp));
            paint.setColor(0x33FFFFFF);
            canvas.drawPath(Glass.shapePath(bounds, radius), paint);
            paint.setStyle(Paint.Style.FILL);
        }
        float cx = w / 2f;
        // パーセント（上部）
        int pct = Math.round(displayFraction * 100f);
        paint.setColor(Color.WHITE);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFakeBoldText(true);
        paint.setTextSize(13f * dp);
        paint.setShadowLayer(2f * dp, 0, 1f * dp, 0x99000000);
        canvas.drawText(pct + "%", cx, 24f * dp, paint);
        paint.clearShadowLayer();
        paint.setFakeBoldText(false);
        // 縦バー（中央）
        float barW = 6f * dp;
        float barTop = 34f * dp;
        float barBottom = h - 40f * dp;
        if (barBottom > barTop + 8f * dp) {
            RectF track = new RectF(cx - barW / 2f, barTop, cx + barW / 2f, barBottom);
            paint.setColor(0x40FFFFFF);
            canvas.drawRoundRect(track, barW / 2f, barW / 2f, paint);
            float fillTop = barBottom - (barBottom - barTop) * displayFraction;
            if (displayFraction > 0f) {
                RectF fill = new RectF(cx - barW / 2f, fillTop,
                        cx + barW / 2f, barBottom);
                paint.setColor(accent);
                canvas.drawRoundRect(fill, barW / 2f, barW / 2f, paint);
            }
            // つまみ（リキッドではガラス球: 左上ハイライト＋縁のリム）
            if (glassStyle == Glass.MODE_LIQUID) {
                float tr = 6.5f * dp;
                paint.setColor(0x59000000);
                canvas.drawCircle(cx, fillTop + 1.5f * dp, tr * 0.92f, paint);
                paint.setShader(new android.graphics.RadialGradient(
                        cx - tr * 0.35f, fillTop - tr * 0.4f, tr * 1.25f,
                        new int[]{0xF2FFFFFF, 0x99FFFFFF, 0x40FFFFFF},
                        new float[]{0f, 0.55f, 1f},
                        android.graphics.Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, fillTop, tr, paint);
                paint.setShader(null);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, dp));
                paint.setShader(new android.graphics.LinearGradient(
                        cx - tr, fillTop - tr, cx + tr, fillTop + tr,
                        new int[]{0xD9FFFFFF, 0x26FFFFFF, 0x66000000},
                        new float[]{0f, 0.6f, 1f},
                        android.graphics.Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, fillTop, tr - 0.5f * dp, paint);
                paint.setShader(null);
                paint.setStyle(Paint.Style.FILL);
            } else {
                paint.setColor(Color.WHITE);
                paint.setShadowLayer(2f * dp, 0, 1f * dp, 0x80000000);
                canvas.drawCircle(cx, fillTop, 5.5f * dp, paint);
                paint.clearShadowLayer();
            }
        }
        // スピーカーアイコン（下部）。0%はミュート表示に切り替える
        float iy = h - 20f * dp;
        float u = 7f * dp; // アイコンの半サイズ基準
        paint.setColor(Color.WHITE);
        paint.setShadowLayer(2f * dp, 0, 1f * dp, 0x99000000);
        Path sp = new Path();
        sp.moveTo(cx - u, iy - u * 0.38f);
        sp.lineTo(cx - u * 0.35f, iy - u * 0.38f);
        sp.lineTo(cx + u * 0.25f, iy - u * 0.95f);
        sp.lineTo(cx + u * 0.25f, iy + u * 0.95f);
        sp.lineTo(cx - u * 0.35f, iy + u * 0.38f);
        sp.lineTo(cx - u, iy + u * 0.38f);
        sp.close();
        canvas.drawPath(sp, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        if (pct <= 0) {
            // ×マーク
            paint.setStrokeWidth(2f * dp);
            float mx = cx + u * 0.72f, mr = u * 0.42f;
            canvas.drawLine(mx - mr, iy - mr, mx + mr, iy + mr, paint);
            canvas.drawLine(mx - mr, iy + mr, mx + mr, iy - mr, paint);
        } else {
            // 音波アーク（音量に応じて本数が増える）
            paint.setStrokeWidth(1.8f * dp);
            int arcs = pct < 34 ? 1 : (pct < 67 ? 2 : 3);
            for (int i = 0; i < arcs; i++) {
                float ar = u * (0.55f + 0.42f * i);
                RectF arc = new RectF(cx + u * 0.1f - ar, iy - ar,
                        cx + u * 0.1f + ar, iy + ar);
                canvas.drawArc(arc, -42f, 84f, false, paint);
            }
        }
        paint.setStyle(Paint.Style.FILL);
        paint.clearShadowLayer();
    }
}

/**
 * トランスポート行を1枚の浮遊ガラスカプセルとして描くレイアウト。
 * リキッド時のみ板を描き、中のボタンはアイコンだけになる。
 * タップ領域は子ボタンのまま変えない。
 */
final class LiquidCapsuleLayout extends LinearLayout {
    private int glassStyle = Glass.MODE_STANDARD;
    private GlassBackdrop backdrop;
    private int accent = Color.WHITE;
    private boolean pressed = false;
    private float pressFx = 0.5f, pressFy = 0.5f;

    LiquidCapsuleLayout(Context c) {
        super(c);
        setWillNotDraw(false);
    }

    void setCapsuleStyle(int glassStyle, GlassBackdrop backdrop, int accent) {
        this.glassStyle = glassStyle;
        this.backdrop = backdrop;
        this.accent = accent;
        invalidate();
    }

    boolean isCapsuleActive() { return glassStyle == Glass.MODE_LIQUID; }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (isCapsuleActive()) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    pressed = true;
                    pressFx = getWidth() > 0 ? e.getX() / getWidth() : 0.5f;
                    pressFy = getHeight() > 0 ? e.getY() / getHeight() : 0.5f;
                    Springs.scale(this, 0.985f, 0.2f, 0.9f);
                    invalidate();
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (pressed) {
                        pressFx = getWidth() > 0 ? e.getX() / getWidth() : 0.5f;
                        pressFy = getHeight() > 0 ? e.getY() / getHeight() : 0.5f;
                        invalidate();
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    pressed = false;
                    Springs.scale(this, 1f, 0.42f, 0.68f);
                    invalidate();
                    break;
            }
        }
        return super.dispatchTouchEvent(e);
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        if (isCapsuleActive() && getWidth() > 0 && getHeight() > 0) {
            float dp = getResources().getDisplayMetrics().density;
            // 右側カメラ回避パディング分は板を伸ばさない
            RectF b = new RectF(2f * dp, 2f * dp,
                    getWidth() - getPaddingRight() - 2f * dp,
                    getHeight() - 2f * dp);
            float radius = b.height() / 2f;
            Glass.draw(canvas, this, b, radius, backdrop, accent, false,
                    pressed, Glass.MODE_LIQUID, pressFx, pressFy);
        }
        super.dispatchDraw(canvas);
    }
}

/**
 * 設定シート等のテキストボタン。リキッド時はガラス面を描いてから
 * テキストを重ねる（ボタン類すべて液体ガラス風に統一するため）。
 * selected=true のチップはアクセントで染める。
 */
final class LiquidTextButton extends Button {
    private int glassStyle = Glass.MODE_STANDARD;
    private GlassBackdrop backdrop;
    private int accent = Color.WHITE;
    private boolean selectedChip = false;
    private boolean pressedVisual = false;
    private float pressFx = 0.5f, pressFy = 0.5f;

    LiquidTextButton(Context c) {
        super(c);
        setBackgroundColor(Color.TRANSPARENT);
        setStateListAnimator(null);
    }

    void setLiquidStyle(int glassStyle, GlassBackdrop backdrop,
                        int accent, boolean selectedChip) {
        this.glassStyle = glassStyle;
        this.backdrop = backdrop;
        this.accent = accent;
        this.selectedChip = selectedChip;
        // 選択中はアクセントを白文字が読める濃さまで落として塗り、
        // 文字は常に白（明るいアクセントで黒文字が沈むのを防ぐ）
        if (selectedChip) setTextColor(Color.WHITE);
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressedVisual = true;
                if (getWidth() > 0) pressFx = e.getX() / getWidth();
                if (getHeight() > 0) pressFy = e.getY() / getHeight();
                Springs.scale(this, 0.97f, 0.2f, 0.9f);
                invalidate();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                pressedVisual = false;
                Springs.scale(this, 1f,
                        glassStyle == Glass.MODE_LIQUID ? 0.4f : 0.28f,
                        glassStyle == Glass.MODE_LIQUID ? 0.68f : 0.85f);
                invalidate();
                break;
        }
        return super.onTouchEvent(e);
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w > 0 && h > 0 && glassStyle != Glass.MODE_STANDARD) {
            float dp = getResources().getDisplayMetrics().density;
            RectF b = new RectF(1.5f * dp, 1.5f * dp, w - 1.5f * dp, h - 1.5f * dp);
            float radius = Math.min(h / 2f, 999f);
            Glass.draw(canvas, this, b, radius, backdrop,
                    selectedChip ? accent : 0, selectedChip, pressedVisual,
                    glassStyle, pressFx, pressFy);
            // 文字コントラスト確保: ガラスの輝度適応ティントは
            // ジャケットの明暗で反転するため、そのままでは暗いシート上で
            // 文字が沈む。選択中はアクセントをほぼ不透明に塗り、
            // 未選択は暗いベールを重ねて白文字を読めるようにする
            Paint veil = new Paint(Paint.ANTI_ALIAS_FLAG);
            veil.setStyle(Paint.Style.FILL);
            // 選択中は不透明アクセント＋白リングで一目で分かるようにし、
            // 未選択は暗いベール＋細い輪郭に落として差をはっきりさせる
            // ベールは半透明にして下のAGSLガラス（屈折）が透けて見える
            // ようにする。不透明だとチップだけ質感が浮いてしまう
            veil.setColor(selectedChip
                    ? Appearance.withAlpha(
                            Appearance.darkenForWhite(accent), 0xC4)
                    : (pressedVisual ? 0x59000000 : 0x40000000));
            RectF inner = new RectF(b);
            inner.inset(1f * dp, 1f * dp);
            canvas.drawPath(Glass.shapePath(inner, radius), veil);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.STROKE);
            RectF rim = new RectF(b);
            if (selectedChip) {
                p.setStrokeWidth(Math.max(1f, 2.5f * dp));
                p.setColor(0xFFFFFFFF);
                rim.inset(1.6f * dp, 1.6f * dp);
            } else {
                p.setStrokeWidth(Math.max(1f, 1f * dp));
                p.setColor(0x33FFFFFF);
                rim.inset(1f * dp, 1f * dp);
            }
            canvas.drawPath(Glass.shapePath(rim, radius), p);
        } else if (w > 0 && h > 0) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.FILL);
            p.setColor(selectedChip ? Appearance.darkenForWhite(accent)
                    : (pressedVisual ? 0x40FFFFFF : 0x26FFFFFF));
            RectF b = new RectF(0, 0, w, h);
            canvas.drawPath(Glass.shapePath(b, h / 2f), p);
            if (selectedChip) {
                float dp = getResources().getDisplayMetrics().density;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, 2.5f * dp));
                p.setColor(0xFFFFFFFF);
                RectF rim = new RectF(b);
                rim.inset(1.6f * dp, 1.6f * dp);
                canvas.drawPath(Glass.shapePath(rim, h / 2f), p);
                p.setStyle(Paint.Style.FILL);
            }
        }
        super.onDraw(canvas);
    }
}

/**
 * ダイナミックアイランド風の黒ピル表示（アプリ内／オーバーレイ共用）。
 * v5.2.20でiPhone本家の音楽表示へできる限り寄せた（独自実装。
 * Appleの商標・素材・アイコンは使わない）:
 * - 純黒・縁取りなし・影なしでカメラ／ベゼルと一体化させる
 * - 通常時（コンパクト）は左ジャケット・右波形だけ（曲名は出さない）
 * - 展開時は上段にジャケット＋タイトル／アーティスト＋波形、
 *   下段中央に円盤なしの前曲／再生・一時停止／次曲
 * - 幅と高さで別々のバネを使い、角丸も段階的に開くモーフィング
 * - コンテンツはコンパクト→展開の順にクロスフェード＋スライド
 * - 押下でわずかに縮み、離すとゼリー状に戻る。出現時は
 *   カメラ位置から生えるように拡大する
 * タップで展開/収縮、左右スワイプで曲送り、長押し／ダブルタップで
 * アプリを開く。
 */
final class IslandView extends View {
    interface Listener {
        void onPrev();
        void onPlayPause();
        void onNext();
        void onOpenApp();
        /** 操作があった（自動収束タイマーの延長用）。 */
        void onInteract();
        /** 展開時のシークバーで再生位置を変更した。 */
        void onSeek(long positionMs);
        /** 出力先ボタン（右下）。既定は何もしない。 */
        default boolean onOutput() { return false; }
    }

    // 本家の比率に寄せた寸法（dp、uiScale適用前）
    // 通常時も本家みたく横広に（v5.2.29で126/132dpから拡大）
    private static final float SMALL_W_CAMERA = 168f;
    private static final float SMALL_W_PLAIN = 176f;
    private static final float SMALL_H = 37f;
    private static final float BIG_W = 352f;
    private static final float BIG_H = 188f; // v5.2.34: 本家展開カード比率
    private static final float RADIUS_SMALL = 18.5f;
    private static final float RADIUS_BIG = 36f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Listener listener;
    // フレーム寸法が変わる直前の通知（オーバーレイ側が窓x座標を
    // 同時に補正して中心を動かさないため）
    private Runnable frameListener;
    private Bitmap art;
    private Bitmap artThumb; // 192px縮小キャッシュ（毎フレーム縮小しない）
    private String title = "", artist = "", eventText = "";
    private boolean playing = false;
    private int accent = 0xFF8B9DFF;
    // 展開時のシーク（再生秒数調整）用
    private long posBaseMs = 0L;      // setProgress時点の再生位置
    private long posBaseAtMs = 0L;    // その時刻（uptimeMillis）
    private long durationMs = 0L;
    private boolean scrubbing = false;
    private float scrubFrac = 0f;
    private float seekPop = 1f;       // シークつまみの拡大
    private final Object seekPopKey = new Object();
    private float slideX = 0f;        // スワイプ曲送り時のコンテンツ横流れ
    private final Object slideKey = new Object();
    // 幅・高さ別々のモーフ（0=小型 1=展開、オーバーシュートで1超えあり）。
    // morphは高さ側で、コンテンツのフェード進行に使う。
    private float morph = 0f;
    private float morphTarget = 0f; // 当たり判定は到達先の形に合わせる
    // フレーム（ビュー／窓）自体をピル寸法に合わせるか。展開中・
    // モーフ中だけ展開寸法、収束完了後は小型ピル寸法まで縮める。
    // 固定フレームのままだと透明な帯までタッチを吸ってしまうため。
    // オーバーレイ側がリサイズと同時に窓x座標を補正し、
    // ピル中心を動かさない（v5.2.30）。
    private boolean frameExpanded = false; // v5.2.35: 通常時はピル寸法（当たり判定を小さく）
    private float morphW = 0f, morphH = 0f;
    private final Object morphWKey = new Object();
    private final Object morphHKey = new Object();
    private final Object thumbPopKey = new Object();
    private final Object playPopKey = new Object();
    private final Object pressKey = new Object();
    private final Object appearKey = new Object();
    // モーフ中はフレームを展開サイズに固定し、ピルだけ描画で
    // 伸縮させる（毎フレームの再レイアウト／IPCを避ける）。
    // v5.2.29: 当たり判定がデカすぎるため、収束完了後はフレーム
    // 自体を小型ピル寸法へ縮める。リサイズはモーフ前後の2回だけ
    // で、配置は中央寄せ＋上寄せ、windowAnimations=0のため
    // ピル中心・上端は動かない想定（実機で横ずれ再発を確認）。
    private float smallWpx = 0f, bigWpx = 0f, smallHpx = 0f, bigHpx = 0f;
    // ellipsize のキャッシュ（毎フレーム measureText しない）。
    // タイトル／アーティストが交互に来るため複数エントリ持つ。
    private final String[] ellIn = new String[8];
    private final String[] ellOut = new String[8];
    private final float[] ellW = new float[8];
    private final float[] ellSize = new float[8];
    private int ellNext = 0;
    private float thumbPop = 1f; // 曲変更時のジャケットの小さなポップ
    private float playPop = 1f; // 再生/一時停止切替時のアイコンのポップ
    private float pressScale = 1f; // 押下時の沈み込み
    private float appear = 0f; // 出現モーフ（カメラから生える拡大）
    private float level = 0f;
    private boolean waveLoopRunning = false;
    private long lastWaveFrameMs = 0L;
    private final android.view.Choreographer.FrameCallback waveFrame =
            frameTimeNs -> {
                waveLoopRunning = false;
                if (getVisibility() == VISIBLE && playing) {
                    long now = android.os.SystemClock.uptimeMillis();
                    if (now - lastWaveFrameMs >= 33L) {
                        lastWaveFrameMs = now;
                        invalidate();
                    }
                    startWaveLoop();
                }
            };

    /** 再生中だけ波形を自前でアニメーションさせる（約30fps）。 */
    private void startWaveLoop() {
        if (waveLoopRunning) return;
        waveLoopRunning = true;
        android.view.Choreographer.getInstance()
                .postFrameCallback(waveFrame);
    }
    private float uiScale = 1f; // サイズ調節（0.4〜1.4）
    private boolean cameraPill = false; // インカメ位置: 通常時は小さく一体化
    private float cameraBlankDp = 40f; // インカメ部分の黒い空白の幅（dp）
    private long downMs = 0L;
    private float downX = 0f;
    private long lastTapMs = 0L; // ダブルタップ判定用

    IslandView(Context c) {
        super(c);
        setClickable(true);
    }

    /** 角丸ピルの内側か（矩形の四隅の透明部分は外す）。 */
    private boolean pillContains(float x, float y) {
        RectF pill = pillRect();
        if (!pill.contains(x, y)) return false;
        float dp = getResources().getDisplayMetrics().density * uiScale;
        float m = clamp01(morphH);
        float radius = Math.min(pill.height() / 2f,
                (RADIUS_SMALL + (RADIUS_BIG - RADIUS_SMALL) * m) * dp);
        float cx = Math.max(pill.left + radius,
                Math.min(x, pill.right - radius));
        float cy = Math.max(pill.top + radius,
                Math.min(y, pill.bottom - radius));
        float dx = x - cx, dy = y - cy;
        return dx * dx + dy * dy <= radius * radius;
    }

    void setListener(Listener l) { listener = l; }

    void setFrameListener(Runnable r) { frameListener = r; }

    /** フレーム幅px（onMeasureと同じ計算。画面幅基準）。 */
    int frameWidthPx() { return frameWidthPx(frameExpanded); }

    int frameWidthPx(boolean expanded) {
        // 中心計算は画面幅基準で統一（v5.2.31の教訓）。通常時は
        // ピル寸法にして当たり判定を小さくし、展開中だけカード寸法。
        android.util.DisplayMetrics dm =
                getResources().getDisplayMetrics();
        float dp = dm.density * uiScale;
        float w = expanded
                ? Math.min(dm.widthPixels,
                        Math.min(BIG_W, dm.widthPixels / dp * 0.92f) * dp)
                : Math.min(dm.widthPixels,
                        (cameraPill ? SMALL_W_CAMERA : SMALL_W_PLAIN) * dp);
        return Math.round(w);
    }

    int frameHeightPx(boolean expanded) {
        float dp = getResources().getDisplayMetrics().density * uiScale;
        return Math.round((expanded ? BIG_H : SMALL_H) * dp);
    }

    boolean isFrameExpanded() { return frameExpanded; }

    private void setFrameExpanded(boolean v) {
        // リサイズは展開開始・収束完了の瞬間だけ。モーフ中はしない。
        // オーバーレイ側は通知を受けて窓サイズ＋x座標を同一
        // トランザクションで一括更新し、ピル中心を動かさない。
        if (frameExpanded == v) return;
        frameExpanded = v;
        requestLayout();
        if (frameListener != null) frameListener.run();
    }

    /** インカメ位置プリセット用: 通常時ピルを小さくする（メイン画面のみ）。 */
    void setCameraPill(boolean v) {
        if (cameraPill != v) {
            cameraPill = v;
            requestLayout();
            invalidate();
        }
    }

    /** インカメの実寸（dp）から空白幅を設定する。コンテンツはここを避ける。 */
    void setCameraBlankDp(float widthDp) {
        float nw = Math.max(24f, Math.min(48f, widthDp + 6f));
        if (Math.abs(nw - cameraBlankDp) > 0.5f) {
            cameraBlankDp = nw;
            invalidate();
        }
    }

    void setUiScale(float scale) {
        float ns = Math.max(0.4f, Math.min(1.4f, scale));
        if (Math.abs(ns - uiScale) > 0.001f) {
            uiScale = ns;
            requestLayout();
            invalidate();
        }
    }

    void setTrack(Bitmap art, String title, String artist,
                  boolean playing, int accent) {
        String nt = title != null ? title : "";
        String na = artist != null ? artist : "";
        boolean trackChanged = !this.title.equals(nt)
                || !this.artist.equals(na);
        // メタデータ通知のたびに同じジャケットの別Bitmapコピーが
        // 届くことがある。オブジェクト同一性だけで判定すると
        // 触っていないのにポップが繰り返されジャケットが
        // ピクピク動くため、同一曲では中身が同じなら差し替えない。
        boolean artChanged = this.art != art
                && (trackChanged || !sameArt(this.art, art));
        boolean same = !artChanged && !trackChanged
                && this.playing == playing && this.accent == accent;
        if (same) return; // 変化なし: 再描画スキップ
        if (artChanged) {
            this.art = art;
            artThumb = null;
            // ポップは曲が変わったときだけ。高解像度版への
            // 差し替えなど同一曲内の更新では静止させる。
            if (trackChanged) popThumb();
            if (art != null && !art.isRecycled()
                    && (art.getWidth() > 192 || art.getHeight() > 192)) {
                try {
                    artThumb = Bitmap.createScaledBitmap(art, 192, 192, true);
                } catch (Exception ignored) {
                    artThumb = null;
                }
            }
        }
        this.title = nt;
        this.artist = na;
        this.playing = playing;
        this.accent = accent;
        if (playing && getVisibility() == VISIBLE) startWaveLoop();
        invalidate();
    }

    /** 同じ画像か（寸法＋ピクセル比較）。null同士は同じ。 */
    private static boolean sameArt(Bitmap a, Bitmap b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        if (a.isRecycled() || b.isRecycled()) return false;
        if (a.getWidth() != b.getWidth()
                || a.getHeight() != b.getHeight()) return false;
        try {
            return a.sameAs(b);
        } catch (Exception e) {
            return false;
        }
    }

    void setPlaying(boolean p) {
        if (playing != p) {
            playing = p;
            popPlay();
            if (p && getVisibility() == VISIBLE) startWaveLoop();
            invalidate();
        }
    }

    private void popThumb() {
        // フィールドへ直接書かない（波形再描画が1フレームだけ
        // 縮んだ値を拾う）。バネ再開と同時にセッター経由で始める。
        Springs.restart(thumbPopKey, 0.62f, 1f, 0.5f, 0.55f,
                val -> {
                    float nv = Math.abs(val - 1f) < 0.002f ? 1f : val;
                    if (nv != thumbPop) { thumbPop = nv; invalidate(); }
                }, null);
    }

    private void popPlay() {
        Springs.restart(playPopKey, 0.55f, 1f, 0.42f, 0.52f,
                val -> {
                    float nv = Math.abs(val - 1f) < 0.002f ? 1f : val;
                    if (nv != playPop) { playPop = nv; invalidate(); }
                }, null);
    }
    /** 再生位置・総時間を反映する（展開時のシーク表示用）。 */
    void setProgress(long positionMs, long durationMs) {
        long nd = Math.max(0L, durationMs);
        long np = Math.max(0L, positionMs);
        if (nd > 0 && np > nd) np = nd;
        boolean changed = nd != this.durationMs
                || Math.abs(np - currentPosMs()) > 400L;
        this.durationMs = nd;
        posBaseMs = np;
        posBaseAtMs = android.os.SystemClock.uptimeMillis();
        if (changed && isExpanded()) invalidate();
    }

    /** 現在の再生位置（再生中は経過ぶんを足す。スクラブ中はその値）。 */
    private long currentPosMs() {
        if (scrubbing && durationMs > 0) {
            return Math.round(durationMs * clamp01(scrubFrac));
        }
        long p = posBaseMs;
        if (playing && posBaseAtMs > 0) {
            p += android.os.SystemClock.uptimeMillis() - posBaseAtMs;
        }
        if (p < 0) p = 0;
        if (durationMs > 0 && p > durationMs) p = durationMs;
        return p;
    }

    private static String fmtTime(long ms) {
        long sec = Math.max(0L, ms) / 1000L;
        return String.format(java.util.Locale.JAPAN, "%d:%02d",
                sec / 60, sec % 60);
    }

    void setLevel(float v) {
        float nv = Math.max(0f, Math.min(1f, v));
        if (Math.abs(nv - level) > 0.05f) { level = nv; invalidate(); }
    }
    boolean isExpanded() { return morph > 0.5f; }

    @Override protected void onVisibilityChanged(View changedView,
                                                 int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            if (playing) startWaveLoop();
            // カメラ位置から生えるように拡大して現れる
            Springs.animate(appearKey, appear, 1f, 0.45f, 0.72f,
                    val -> {
                        float nv = Math.abs(val - 1f) < 0.002f ? 1f : val;
                        if (nv != appear) { appear = nv; invalidate(); }
                    }, null);
        } else {
            // 隠れている間のバネ・波形を止める（再表示時の
            // 中途半端な値や無駄な再描画を残さない）
            Springs.cancel(appearKey);
            appear = 0f;
            // 隠れている間に収束が終わらなかった場合も、次に
            // 出るときは到達先の寸法で測る
            setFrameExpanded(morphTarget > 0.5f);
        }
    }

    /** イベント表示（曲変更・音量等）で拡大する。 */
    void showEvent(String text) {
        eventText = text != null ? text : "";
        animateMorph(1f);
        invalidate();
    }

    void collapse() {
        eventText = "";
        animateMorph(0f);
    }

    void toggleExpanded() {
        if (isExpanded()) collapse();
        else { eventText = ""; animateMorph(1f); }
    }

    private void animateMorph(float target) {
        // フレームは展開開始時にカード寸法へ、収束完了時にピル寸法へ
        // 切り替えるだけ（モーフ中はリサイズしない）。進行度は1本のバネだけで、
        // 幅も高さも同じ進行度から導く（幅先行の曲線を使うと
        // 閉じるとき横だけ先に縮んで横移動に見えるため廃止）。
        // 中心は常にピル中心＝カメラ位置に固定され、まっすぐ伸縮する。
        Springs.cancel(morphWKey);
        morphTarget = target;
        if (target > 0.5f) {
            // 展開モーフの前にフレームを広げる（中心は窓x補正で不変）
            setFrameExpanded(true);
        }
        boolean expanding = target > morphH;
        Springs.animate(morphHKey, morphH, target,
                expanding ? 0.46f : 0.44f, expanding ? 0.80f : 0.88f,
                val -> {
                    float nv = Math.max(-0.03f, Math.min(1.06f, val));
                    if (Math.abs(nv - target) < 0.002f) nv = target;
                    if (Math.abs(nv - morphH) > 0.0004f) {
                        morphH = nv;
                        morph = morphH;
                        morphW = morphH;
                        invalidate();
                    }
                }, () -> {
                    if (morphTarget <= 0.5f) setFrameExpanded(false);
                });
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        float dp = getResources().getDisplayMetrics().density * uiScale;
        // 測り仕様の上限は窓種別で変わる（オーバーレイでは画面幅より
        // 狭く、展開時に中心が左へずれた）。常に画面幅基準で計算し、
        // frameWidthPxと完全一致させる。フレームは常時展開寸法。
        int maxW = getResources().getDisplayMetrics().widthPixels;
        float smallW = Math.min(maxW,
                (cameraPill ? SMALL_W_CAMERA : SMALL_W_PLAIN) * dp);
        float bigW = Math.min(maxW,
                Math.min(BIG_W, maxW / dp * 0.92f) * dp);
        smallWpx = smallW; bigWpx = bigW;
        smallHpx = SMALL_H * dp; bigHpx = BIG_H * dp;
        // 通常時はピル寸法、展開中はカード寸法で測る
        setMeasuredDimension(frameWidthPx(frameExpanded),
                frameHeightPx(frameExpanded));
    }

    /** 現在のピル矩形（モーフィング中はビューより小さい）。 */
    private RectF pillRect() {
        float mw = Math.max(0f, Math.min(1.04f, morphW));
        float mh = Math.max(0f, Math.min(1.04f, morphH));
        float pw = smallWpx > 0
                ? smallWpx + (bigWpx - smallWpx) * mw : getWidth();
        float ph = smallHpx > 0
                ? smallHpx + (bigHpx - smallHpx) * mh : getHeight();
        // 中心は常にビュー中心（＝配置側でカメラ中心へ合わせた位置）。
        // 左右端は中心に対して対称な整数ピクセルへ丸める。
        // 小数ピクセルの端はアンチエイリアスで1pxずつ這って見え、
        // 静止時・モーフ時の「若干動く」感の一因になるため。
        float centerX = Math.round(getWidth() / 2f);
        float halfW = Math.round(pw / 2f);
        return new RectF(centerX - halfW, 0f, centerX + halfW,
                Math.round(ph));
    }

    /** シークバーの中心Y（ピル内座標、展開時のみ意味を持つ）。 */
    private float seekBarY(float h, float dp) {
        return h - 76f * dp;
    }

    /** シークバーの左右端（ピル内座標dp換算は呼び出し側）。 */
    private float seekFracAt(float ex, float pillW, float dp) {
        float x0 = 64f * dp;
        float x1 = pillW - 64f * dp;
        if (x1 <= x0) return 0f;
        return clamp01((ex - x0) / (x1 - x0));
    }

    private void animatePress(float target) {
        Springs.animate(pressKey, pressScale, target,
                target < 1f ? 0.18f : 0.38f,
                target < 1f ? 0.9f : 0.6f,
                val -> {
                    float nv = Math.abs(val - target) < 0.002f
                            ? target : val;
                    if (nv != pressScale) {
                        pressScale = nv;
                        invalidate();
                    }
                }, null);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        RectF pill = pillRect();
        float ex = e.getX() - pill.left;
        float ey = e.getY() - pill.top;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (!pillContains(e.getX(), e.getY())) return false;
                downMs = e.getEventTime();
                downX = ex;
                float dp0 = getResources().getDisplayMetrics().density
                        * uiScale;
                // 展開時のシークバー付近を掴んだらスクラブ開始
                if (isExpanded() && durationMs > 0
                        && Math.abs(ey - seekBarY(pill.height(), dp0))
                                < 20f * dp0) {
                    scrubbing = true;
                    scrubFrac = seekFracAt(ex, pill.width(), dp0);
                    Springs.animate(seekPopKey, seekPop, 1.6f, 0.3f, 0.6f,
                            val -> { seekPop = val; invalidate(); }, null);
                    if (listener != null) listener.onInteract();
                    invalidate();
                    return true;
                }
                animatePress(0.955f);
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (scrubbing) {
                    float dp0 = getResources().getDisplayMetrics().density
                            * uiScale;
                    scrubFrac = seekFracAt(ex, pill.width(), dp0);
                    invalidate();
                    return true;
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (scrubbing) {
                    scrubbing = false;
                    Springs.animate(seekPopKey, seekPop, 1f, 0.35f, 0.7f,
                            val -> { seekPop = val; invalidate(); }, null);
                    invalidate();
                }
                animatePress(1f);
                return true;
            case MotionEvent.ACTION_UP: {
                if (scrubbing) {
                    scrubbing = false;
                    float dp0 = getResources().getDisplayMetrics().density
                            * uiScale;
                    scrubFrac = seekFracAt(ex, pill.width(), dp0);
                    long target = Math.round(durationMs
                            * clamp01(scrubFrac));
                    // 表示を先に目標位置へ合わせ、実シークを送る
                    posBaseMs = target;
                    posBaseAtMs = android.os.SystemClock.uptimeMillis();
                    Springs.animate(seekPopKey, seekPop, 1f, 0.4f, 0.55f,
                            val -> { seekPop = val; invalidate(); }, null);
                    if (listener != null) {
                        listener.onInteract();
                        listener.onSeek(target);
                    }
                    performClick();
                    invalidate();
                    return true;
                }
                animatePress(1f);
                long dt = e.getEventTime() - downMs;
                float w = pill.width();
                float dp = getResources().getDisplayMetrics().density * uiScale;
                float dx = ex - downX;
                if (listener != null) listener.onInteract();
                if (dt > 550 && Math.abs(dx) < 24f * dp) {
                    if (listener != null) listener.onOpenApp();
                } else if (Math.abs(dx) > 44f * dp && dt < 450) {
                    // ピルを左右スワイプで曲送り（展開しなくても操作できる）
                    // コンテンツがスワイプ方向へ流れて戻るアニメーション付き
                    float dir = dx < 0 ? -1f : 1f;
                    Springs.restart(slideKey, dir * 22f * dp, 0f,
                            0.5f, 0.72f,
                            val -> {
                                float nv = Math.abs(val) < 0.3f ? 0f : val;
                                if (nv != slideX) {
                                    slideX = nv;
                                    invalidate();
                                }
                            }, null);
                    if (listener != null) {
                        if (dx < 0) listener.onNext();
                        else listener.onPrev();
                    }
                    if (!isExpanded()) showEvent("");
                } else if (isExpanded() && outputAvailable()
                        && ey > pill.height() - 68f * dp
                        && ex > w - 72f * dp) {
                    // 右下の出力先ボタン（開けなければ以後表示しない）
                    if (listener == null || !listener.onOutput()) {
                        outputFailed = true;
                        invalidate();
                    }
                } else if (isExpanded() && ey > pill.height() - 68f * dp
                        && Math.abs(ex - w / 2f) < 108f * dp) {
                    // 下段中央の操作ゾーン（各72dp）
                    float zoneX = ex - (w / 2f - 108f * dp);
                    if (listener != null) {
                        if (zoneX < 72f * dp) listener.onPrev();
                        else if (zoneX < 144f * dp) listener.onPlayPause();
                        else listener.onNext();
                    }
                } else if (e.getEventTime() - lastTapMs < 340) {
                    // ダブルタップ: アイランドを拡大させてからアプリへ戻る
                    // （ピルが膨らんで画面へつながる遷移に見せる）
                    lastTapMs = 0L;
                    showEvent("");
                    postDelayed(() -> {
                        if (listener != null) listener.onOpenApp();
                    }, 230);
                } else {
                    lastTapMs = e.getEventTime();
                    toggleExpanded();
                }
                performClick();
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override protected void onDetachedFromWindow() {
        // オーバーレイ再生成・画面遷移で外れたらバネと波形を止め、
        // 次に付いたときに古い中間値から再開しないようにする
        Springs.cancel(morphWKey);
        Springs.cancel(morphHKey);
        Springs.cancel(thumbPopKey);
        Springs.cancel(playPopKey);
        Springs.cancel(pressKey);
        Springs.cancel(appearKey);
        Springs.cancel(seekPopKey);
        Springs.cancel(slideKey);
        scrubbing = false;
        seekPop = 1f;
        slideX = 0f;
        thumbPop = 1f;
        playPop = 1f;
        pressScale = 1f;
        appear = 0f;
        frameExpanded = true;
        super.onDetachedFromWindow();
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    /** a..b の範囲で 0→1 になる滑らかな進行度。 */
    private static float stage(float m, float a, float b) {
        float t = clamp01((m - a) / (b - a));
        return t * t * (3f - 2f * t);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) return;
        // ビューは展開サイズのまま、ピルだけモーフで伸縮させる
        RectF pill = pillRect();
        canvas.translate(pill.left, pill.top);
        float w = pill.width(), h = pill.height();
        float dp = getResources().getDisplayMetrics().density * uiScale;
        float m = clamp01(morphH);
        // 出現モーフ＋押下の沈み込み＋オーバーシュートの伸縮
        float ap = clamp01(appear);
        // 横方向のオーバーシュート拡大は入れない（閉じるときの
        // 横移動感の原因になる）。拡大はピル中心基準のみ。
        float sx = (0.55f + 0.45f * ap) * pressScale;
        float sy = (0.8f + 0.2f * ap) * pressScale
                * (1f + Math.max(0f, morphH - 1f) * 0.35f);
        canvas.scale(sx, sy, w / 2f, h / 2f);
        // 純黒・縁取りなし・影なし（カメラ／ベゼルと一体化させる）。
        // 角丸は小型のカプセルから展開時の大きな角丸へ段階的に開く。
        float radius = Math.min(h / 2f,
                (RADIUS_SMALL + (RADIUS_BIG - RADIUS_SMALL) * m) * dp);
        RectF b = new RectF(0f, 0f, w, h);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setAlpha(255);
        paint.setColor(0xFF000000);
        canvas.drawPath(Glass.shapePath(b, radius), paint);

        // コンテンツはピル輪郭の内側へ必ずクリッピングする
        canvas.save();
        canvas.clipPath(Glass.shapePath(b, radius));
        drawContent(canvas, w, h, dp, m);
        canvas.restore();
    }

    private void drawContent(Canvas canvas, float w, float h,
                             float dp, float m) {
        // スワイプ曲送り時はコンテンツ全体が方向へ流れて戻る
        if (slideX != 0f) canvas.translate(slideX, 0f);
        // ジャケットと波形は小型→展開で位置・大きさが連続的に移る
        float thumb = (26f + 38f * m) * dp * thumbPop;
        float thumbX = (6f + 12f * m) * dp;
        float topCy = (SMALL_H / 2f + (50f - SMALL_H / 2f) * m) * dp;
        RectF thumbRect = new RectF(thumbX, topCy - thumb / 2f,
                thumbX + thumb, topCy + thumb / 2f);
        float thumbRadius = (7f + 5f * m) * dp;
        if (art != null && !art.isRecycled()) {
            canvas.save();
            Path clip = new Path();
            clip.addRoundRect(thumbRect, thumbRadius, thumbRadius,
                    Path.Direction.CW);
            canvas.clipPath(clip);
            paint.setFilterBitmap(true);
            paint.setAlpha(255);
            canvas.drawBitmap(artThumb != null ? artThumb : art,
                    null, thumbRect, paint);
            paint.setFilterBitmap(false);
            canvas.restore();
        } else {
            paint.setColor(Appearance.withAlpha(accent, 0x99));
            canvas.drawRoundRect(thumbRect, thumbRadius, thumbRadius, paint);
        }

        // 右の波形（小型・展開とも右端）
        float waveW = 30f * dp;
        drawMiniWave(canvas, w - waveW - (12f + 8f * m) * dp,
                topCy - 12f * m * dp, waveW, dp, 1f);

        // 展開コンテンツは少し遅れてフェード＋スライドインする
        float ea = stage(m, 0.3f, 0.75f);
        if (ea <= 0.01f) return;
        int layer = canvas.saveLayerAlpha(0f, 0f, w, h,
                Math.round(255f * ea));
        canvas.translate(0f, (1f - ea) * 7f * dp);

        float textX = thumbX + thumb + 12f * dp;
        float blankL = w / 2f - cameraBlankDp * dp / 2f;
        float textRight = cameraPill
                ? blankL - 6f * dp
                : w - waveW - 24f * dp;
        float textMaxW = Math.max(0f, textRight - textX);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setLetterSpacing(-0.01f);
            String head = !eventText.isEmpty() ? eventText : title;
            String sub = !eventText.isEmpty() ? title : artist;
            paint.setColor(Color.WHITE);
            paint.setFakeBoldText(true);
            paint.setTextSize(19f * dp);
            canvas.drawText(ellipsize(head, paint, textMaxW),
                    textX, topCy - 6f * dp, paint);
            paint.setFakeBoldText(false);
            paint.setColor(0xFF9A9AA0);
            paint.setTextSize(15f * dp);
            canvas.drawText(ellipsize(sub, paint, textMaxW),
                    textX, topCy + 18f * dp, paint);
            // シークバー（再生秒数調整）: 経過時間・バー・総時間。
            // ドラッグ／タップで位置を変更できる（つまみは掴むと拡大）。
            float sa = stage(m, 0.45f, 0.85f);
            if (sa > 0.01f) {
                float seekY = seekBarY(h, dp)
                        + (1f - sa) * 5f * dp;
                float x0 = 64f * dp;
                float x1 = w - 64f * dp;
                long pos = currentPosMs();
                float frac = durationMs > 0
                        ? clamp01((float) pos / (float) durationMs) : 0f;
                paint.setTextSize(13f * dp);
                paint.setColor(Appearance.withAlpha(0xFFB8B8BE,
                        Math.round(255f * sa)));
                paint.setTextAlign(Paint.Align.RIGHT);
                canvas.drawText(fmtTime(pos), x0 - 10f * dp,
                        seekY + 4.5f * dp, paint);
                paint.setTextAlign(Paint.Align.LEFT);
                canvas.drawText(durationMs > 0
                                ? "-" + fmtTime(Math.max(0L,
                                        durationMs - pos)) : "--:--",
                        x1 + 10f * dp, seekY + 4.5f * dp, paint);
                float trackH = (scrubbing ? 9f : 7f) * dp;
                paint.setColor(Appearance.withAlpha(0xFF3A3A3E,
                        Math.round(255f * sa)));
                canvas.drawRoundRect(new RectF(x0, seekY - trackH / 2f,
                        x1, seekY + trackH / 2f),
                        trackH / 2f, trackH / 2f, paint);
                paint.setColor(Appearance.withAlpha(Color.WHITE,
                        Math.round(255f * sa)));
                if (frac > 0f) {
                    canvas.drawRoundRect(new RectF(x0,
                            seekY - trackH / 2f,
                            x0 + (x1 - x0) * frac,
                            seekY + trackH / 2f),
                            trackH / 2f, trackH / 2f, paint);
                }
                if (scrubbing) { // つまみは掴んだときだけ
                    float thumbR = 7f * dp * seekPop;
                    canvas.drawCircle(x0 + (x1 - x0) * frac, seekY,
                            thumbR, paint);
                }
            }
            // 下段中央: 円盤なしの前曲／再生・一時停止／次曲
            float ca = stage(m, 0.5f, 0.9f);
            if (ca > 0.01f) {
                float btnCy = h - 36f * dp + (1f - ca) * 5f * dp;
                float grow = 0.82f + 0.18f * ca;
                drawTransport(canvas, w / 2f - 72f * dp, btnCy,
                        13f * dp * grow, -1, ca);
                drawTransport(canvas, w / 2f, btnCy,
                        16f * dp * grow * playPop, 0, ca);
                drawTransport(canvas, w / 2f + 72f * dp, btnCy,
                        13f * dp * grow, 1, ca);
                if (outputAvailable())
                    drawOutputIcon(canvas, w - 36f * dp, btnCy, dp, ca);
            }
        paint.setLetterSpacing(0f);
        canvas.restoreToCount(layer);
    }

    /** 円盤なしの白いトランスポートアイコン。kind: -1前曲 0再生/一時停止 1次曲。 */
    private void drawTransport(Canvas canvas, float cx, float cy,
                               float s, int kind, float alpha) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Appearance.withAlpha(Color.WHITE,
                Math.round(255f * alpha)));
        Path icon = new Path();
        if (kind == 0) {
            if (playing) {
                float bw = s * 0.62f, gap = s * 0.34f;
                canvas.drawRoundRect(new RectF(cx - gap - bw, cy - s,
                        cx - gap, cy + s), bw / 2f, bw / 2f, paint);
                canvas.drawRoundRect(new RectF(cx + gap, cy - s,
                        cx + gap + bw, cy + s), bw / 2f, bw / 2f, paint);
            } else {
                icon.moveTo(cx - s * 0.62f, cy - s);
                icon.lineTo(cx + s * 0.92f, cy);
                icon.lineTo(cx - s * 0.62f, cy + s);
                icon.close();
                canvas.drawPath(icon, paint);
            }
            return;
        }
        float dir = kind; // 本家風の二重三角（バーなし）
        for (int i = 0; i < 2; i++) {
            float ox = cx + dir * (i == 0 ? -s * 0.55f : s * 0.45f);
            icon.reset();
            icon.moveTo(ox - dir * s * 0.55f, cy - s);
            icon.lineTo(ox + dir * s * 0.55f, cy);
            icon.lineTo(ox - dir * s * 0.55f, cy + s);
            icon.close();
            canvas.drawPath(icon, paint);
        }
    }

    private boolean outputAvail = false;
    private long outputCheckMs = 0L;
    private boolean outputFailed = false;

    /** 出力先切替が実際に使えるか。切替画面を開ける端末で、
     *  本体内蔵以外の出力先（Bluetooth・有線等）があるときだけ true。
     *  使えないならボタン自体を表示しない（v5.2.35）。 */
    private boolean outputAvailable() {
        if (outputFailed
                || android.os.Build.VERSION.SDK_INT < 30) return false;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - outputCheckMs < 2000L) return outputAvail;
        outputCheckMs = now;
        outputAvail = false;
        try {
            android.content.Intent i = new android.content.Intent(
                    "android.settings.panel.action.MEDIA_OUTPUT");
            if (getContext().getPackageManager()
                    .resolveActivity(i, 0) == null) return false;
            android.media.AudioManager am =
                    (android.media.AudioManager) getContext()
                            .getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            for (android.media.AudioDeviceInfo d : am.getDevices(
                    android.media.AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t != android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                        && t != android.media.AudioDeviceInfo
                                .TYPE_BUILTIN_EARPIECE
                        && t != android.media.AudioDeviceInfo
                                .TYPE_TELEPHONY
                        && t != android.media.AudioDeviceInfo
                                .TYPE_REMOTE_SUBMIX) {
                    outputAvail = true;
                    break;
                }
            }
        } catch (Exception ignored) {}
        return outputAvail;
    }

    /** 出力先アイコン（同心円弧＋三角、オリジナル描画）。 */
    private void drawOutputIcon(Canvas canvas, float cx, float cy,
                                float dp, float alpha) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.2f * dp);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(Appearance.withAlpha(0xFF8E8E96,
                Math.round(255f * alpha)));
        for (float r : new float[]{7f, 11.5f, 16f}) {
            RectF arc = new RectF(cx - r * dp, cy - r * dp,
                    cx + r * dp, cy + r * dp);
            canvas.drawArc(arc, 200f, 140f, false, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        Path tri = new Path();
        tri.moveTo(cx, cy - 4f * dp);
        tri.lineTo(cx + 8f * dp, cy + 9f * dp);
        tri.lineTo(cx - 8f * dp, cy + 9f * dp);
        tri.close();
        canvas.drawPath(tri, paint);
    }

    private void drawMiniWave(Canvas canvas, float x, float cy,
                              float width, float dp, float alpha) {
        int bars = 5;
        float bw = 3.5f * dp;
        float gap = (width - bars * bw) / (bars - 1);
        for (int i = 0; i < bars; i++) {
            // 時刻ベースの位相で常時うねる（levelが来ない
            // オーバーレイ表示でも止まって見えない）
            float t = android.os.SystemClock.uptimeMillis() / 1000f;
            float phase = playing
                    ? (0.3f + 0.7f * Math.abs((float) Math.sin(
                            t * 5.2f + i * 1.25f
                                    + level * 3f)))
                    : 0.16f;
            float bh = Math.max(4f * dp, 18f * dp * phase
                    * (0.55f + 0.45f * Math.max(level, 0.35f)));
            // 再生中はアクセント色、一時停止中は灰色で平らに
            paint.setColor(playing
                    ? Appearance.withAlpha(accent,
                            Math.round(255f * alpha))
                    : Appearance.withAlpha(Color.WHITE,
                            Math.round(0x66 * alpha)));
            float bx = x + i * (bw + gap);
            canvas.drawRoundRect(new RectF(bx, cy - bh / 2f, bx + bw,
                    cy + bh / 2f), bw / 2f, bw / 2f, paint);
        }
    }

    private String ellipsize(String text, Paint p, float maxW) {
        if (text == null || maxW <= 0) return "";
        float bucket = Math.round(maxW / 8f) * 8f;
        for (int i = 0; i < ellIn.length; i++) {
            if (text.equals(ellIn[i]) && bucket == ellW[i]
                    && p.getTextSize() == ellSize[i] && ellOut[i] != null) {
                return ellOut[i];
            }
        }
        String out;
        if (p.measureText(text) <= maxW) {
            out = text;
        } else {
            String t = text;
            while (t.length() > 1 && p.measureText(t + "…") > maxW) {
                t = t.substring(0, t.length() - 1);
            }
            out = t + "…";
        }
        int slot = ellNext;
        ellNext = (ellNext + 1) % ellIn.length;
        ellIn[slot] = text;
        ellOut[slot] = out;
        ellW[slot] = bucket;
        ellSize[slot] = p.getTextSize();
        return out;
    }
}
