package jp.flipmusicjp.app;

import android.animation.ValueAnimator;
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
import android.view.animation.DecelerateInterpolator;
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
            int tint = lum0 > 0.55f ? 0x30000000
                    : lum0 > 0.38f ? 0x1C000000 : 0x12FFFFFF;
            if (tintAccent != 0) {
                boolean wide = b.width() > b.height() * 2f;
                tint = Appearance.withAlpha(tintAccent,
                        wide ? 14 : (active ? 26 : 38));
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
            p.setColor(pressed ? 0x33000000 : 0x47000000);
            canvas.drawRect(b, p);
        } else if (lum > 0.38f) {
            p.setColor(pressed ? 0x1F000000 : 0x33000000);
            canvas.drawRect(b, p);
        } else {
            p.setColor(0x14FFFFFF);
            canvas.drawRect(b, p);
            p.setColor(pressed ? 0x0F000000 : 0x1A000000);
            canvas.drawRect(b, p);
        }
        if (tintAccent != 0) {
            // 横長カプセル全面を染めると色が滲むため面積で弱める
            boolean widePlate = b.width() > b.height() * 2f;
            int tintAlpha = widePlate ? 16 : (active ? 30 : 44);
            p.setColor(Appearance.withAlpha(tintAccent, tintAlpha));
            canvas.drawRect(b, p);
        }
        if (pressed) {
            p.setColor(0x1FFFFFFF);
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
                new int[]{0x66FFFFFF, 0x33FFFFFF, specMid, 0x00FFFFFF},
                new float[]{0f, 0.10f, 0.22f, 0.38f},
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
                new int[]{pressed ? 0x4DFFFFFF : 0x2EFFFFFF, 0x00FFFFFF},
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
    private ValueAnimator morphAnim;
    private ValueAnimator popAnim;
    private boolean morphEnabled = true;
    private boolean inCapsule = false;
    private float lastTouchX, lastTouchY;
    private long lastTouchMs;

    /** カプセル統合時: 自前のガラス面を描かずアイコンだけ載せる。 */
    void setInCapsule(boolean v) { if (inCapsule != v) { inCapsule = v; invalidate(); } }

    /** 常時オン風の減光中など、動きを止めたいときに使う。 */
    void setMorphEnabled(boolean enabled) {
        morphEnabled = enabled;
        if (!enabled && morphAnim != null) morphAnim.cancel();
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
            if (morphAnim != null) morphAnim.cancel();
            if (!morphEnabled) {
                morph = target;
                invalidate();
                return;
            }
            // 途中から逆再生できるよう現在値から補間する
            morphAnim = ValueAnimator.ofFloat(morph, target);
            morphAnim.setDuration(280);
            morphAnim.setInterpolator(
                    new android.view.animation.OvershootInterpolator(1.4f));
            morphAnim.addUpdateListener(a -> {
                morph = Math.max(0f, Math.min(1.12f,
                        (float) a.getAnimatedValue()));
                invalidate();
            });
            morphAnim.start();
            if (popAnim != null) popAnim.cancel();
            popAnim = ValueAnimator.ofFloat(0.72f, 1f);
            popAnim.setDuration(380);
            popAnim.setInterpolator(
                    new android.view.animation.OvershootInterpolator(2.4f));
            popAnim.addUpdateListener(a -> {
                iconPop = (float) a.getAnimatedValue();
                invalidate();
            });
            popAnim.start();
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
                animate().scaleX(downScale).scaleY(downScale)
                        .setDuration(100)
                        .setInterpolator(new DecelerateInterpolator(1.8f)).start();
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
                // 戻りは少し遅く、小さいオーバーシュートで液体らしく
                animate().scaleX(1f).scaleY(1f)
                        .setDuration(glassStyle == Glass.MODE_LIQUID ? 380 : 160)
                        .setInterpolator(glassStyle == Glass.MODE_LIQUID
                                ? new android.view.animation.OvershootInterpolator(1.9f)
                                : new DecelerateInterpolator())
                        .start();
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
                animate().scaleX(0.96f).scaleY(0.96f).setDuration(90)
                        .setInterpolator(new DecelerateInterpolator(1.8f)).start();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                pressedVisual = false;
                invalidate();
                animate().scaleX(1f).scaleY(1f)
                        .setDuration(glassStyle == Glass.MODE_LIQUID ? 230 : 120)
                        .setInterpolator(glassStyle == Glass.MODE_LIQUID
                                ? new android.view.animation.OvershootInterpolator(1.3f)
                                : new DecelerateInterpolator())
                        .start();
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
    private float fraction = 0f; // 0..1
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
        invalidate();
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
        int pct = Math.round(fraction * 100f);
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
            float fillTop = barBottom - (barBottom - barTop) * fraction;
            if (fraction > 0f) {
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
                    animate().scaleX(0.985f).scaleY(0.985f).setDuration(90)
                            .setInterpolator(new DecelerateInterpolator(1.8f)).start();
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
                    animate().scaleX(1f).scaleY(1f).setDuration(280)
                            .setInterpolator(
                                    new android.view.animation.OvershootInterpolator(1.15f))
                            .start();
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
                animate().scaleX(0.97f).scaleY(0.97f).setDuration(90)
                        .setInterpolator(new DecelerateInterpolator(1.8f)).start();
                invalidate();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                pressedVisual = false;
                animate().scaleX(1f).scaleY(1f)
                        .setDuration(glassStyle == Glass.MODE_LIQUID ? 280 : 120)
                        .setInterpolator(glassStyle == Glass.MODE_LIQUID
                                ? new android.view.animation.OvershootInterpolator(1.15f)
                                : new DecelerateInterpolator())
                        .start();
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
            veil.setColor(selectedChip
                    ? Appearance.darkenForWhite(accent)
                    : (pressedVisual ? 0x8C000000 : 0x73000000));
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
 * 通常は小さく、イベントでモーフィング拡大し数秒で収束する。
 * タップで展開/収縮、展開時は再生/一時停止・次曲の簡易操作。
 */
final class IslandView extends View {
    interface Listener {
        void onPrev();
        void onPlayPause();
        void onNext();
        void onOpenApp();
        /** 操作があった（自動収束タイマーの延長用）。 */
        void onInteract();
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Listener listener;
    private Bitmap art;
    private Bitmap artThumb; // 192px縮小キャッシュ（毎フレーム縮小しない）
    private String title = "", artist = "", eventText = "";
    private boolean playing = false;
    private int accent = 0xFF8B9DFF;
    private float volumeFrac = -1f; // >=0 のとき音量バー表示
    private float morph = 0f; // 0=小型 1=展開（オーバーシュートで1超えあり）
    private android.animation.ValueAnimator morphAnim;
    private android.animation.ValueAnimator popAnim;
    // モーフィング中は展開サイズで測ってピルだけ描画で伸縮させる。
    // 毎フレーム requestLayout すると親全体の再レイアウトと
    // オーバーレイの updateViewLayout（WindowManagerへのIPC）が走り、
    // アニメーションが追いつかずカクつくため。
    private boolean measureExpanded = false;
    private float smallWpx = 0f, bigWpx = 0f, smallHpx = 0f, bigHpx = 0f;
    // ellipsize のキャッシュ（毎フレーム measureText しない）
    private String ellCacheIn, ellCacheOut;
    private float ellCacheW = -1f, ellCacheSize = -1f;
    private float thumbPop = 1f; // 曲変更時のジャケットの小さなポップ
    private float playPop = 1f; // 再生/一時停止切替時のアイコンのポップ
    private float level = 0f;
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

    void setListener(Listener l) { listener = l; }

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
        float nw = Math.max(28f, Math.min(64f, widthDp + 12f));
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
        boolean same = this.art == art && this.title.equals(nt)
                && this.artist.equals(na) && this.playing == playing
                && this.accent == accent;
        if (same) return; // 変化なし: 再描画スキップ
        if (this.art != art) {
            this.art = art;
            artThumb = null;
            popThumb();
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
        invalidate();
    }

    void setPlaying(boolean p) {
        if (playing != p) { playing = p; popPlay(); invalidate(); }
    }

    private void popThumb() {
        if (popAnim != null) popAnim.cancel();
        android.animation.ValueAnimator a =
                android.animation.ValueAnimator.ofFloat(0.58f, 1f);
        a.setDuration(480);
        a.setInterpolator(new android.view.animation.OvershootInterpolator(2.8f));
        a.addUpdateListener(v -> {
            thumbPop = (float) v.getAnimatedValue();
            invalidate();
        });
        popAnim = a;
        a.start();
    }

    private void popPlay() {
        if (popAnim != null) popAnim.cancel();
        android.animation.ValueAnimator a =
                android.animation.ValueAnimator.ofFloat(0.52f, 1f);
        a.setDuration(420);
        a.setInterpolator(new android.view.animation.OvershootInterpolator(3.0f));
        a.addUpdateListener(v -> {
            playPop = (float) v.getAnimatedValue();
            invalidate();
        });
        popAnim = a;
        a.start();
    }
    void setLevel(float v) {
        float nv = Math.max(0f, Math.min(1f, v));
        if (Math.abs(nv - level) > 0.05f) { level = nv; invalidate(); }
    }
    boolean isExpanded() { return morph > 0.5f; }

    /** イベント表示（曲変更・音量等）で拡大する。 */
    void showEvent(String text, float volFrac) {
        eventText = text != null ? text : "";
        volumeFrac = volFrac;
        animateMorph(1f);
        invalidate();
    }

    void collapse() {
        volumeFrac = -1f;
        eventText = "";
        animateMorph(0f);
    }

    void toggleExpanded() {
        if (isExpanded()) collapse();
        else { volumeFrac = -1f; eventText = ""; animateMorph(1f); }
    }

    private void animateMorph(float target) {
        if (morphAnim != null) morphAnim.cancel();
        // 展開サイズで一度だけ測り直し、あとは描画だけで伸縮させる
        // （毎フレームの再レイアウト／オーバーレイIPCがカクつきの主因）
        if (!measureExpanded) {
            measureExpanded = true;
            requestLayout();
        }
        morphAnim = android.animation.ValueAnimator.ofFloat(morph, target);
        morphAnim.setDuration(target > morph ? 340 : 280);
        morphAnim.setInterpolator(
                new android.view.animation.OvershootInterpolator(1.7f));
        morphAnim.addUpdateListener(a -> {
            morph = Math.max(0f, Math.min(1.08f, (float) a.getAnimatedValue()));
            invalidate();
        });
        morphAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(
                    android.animation.Animator animation) {
                if (target == 0f && measureExpanded) {
                    measureExpanded = false;
                    requestLayout();
                }
            }
        });
        morphAnim.start();
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        float dp = getResources().getDisplayMetrics().density * uiScale;
        int maxW = MeasureSpec.getSize(wSpec);
        // インカメ位置では通常時をカメラを覆う程度の小さいピルにし、
        // イベント時だけ大きくモーフィング拡大する
        float smallW = Math.min(maxW, (cameraPill ? 118f : 168f) * dp);
        // 展開時もステータスアイコン（右）と時刻（左）に重なりにくい幅へ
        // 制限する（v5.2.5。インカメ位置では特に狭める）
        float bigW = Math.min(maxW,
                Math.min(cameraPill ? 264f : 320f, maxW / dp * 0.80f) * dp);
        float smallH = cameraPill ? 32f : 38f;
        smallWpx = smallW; bigWpx = bigW;
        smallHpx = smallH * dp; bigHpx = 68f * dp;
        float mf = measureExpanded ? 1f
                : Math.max(0f, Math.min(1.05f, morph));
        float w = smallW + (bigW - smallW) * mf;
        float h = (smallH + (68f - smallH) * mf) * dp;
        setMeasuredDimension(Math.round(w), Math.round(h));
    }

    /** 現在のピル矩形（モーフィング中はビューより小さい）。 */
    private RectF pillRect() {
        float mf = Math.max(0f, Math.min(1f, morph));
        float pw = smallWpx > 0
                ? smallWpx + (bigWpx - smallWpx) * mf : getWidth();
        float ph = smallHpx > 0
                ? smallHpx + (bigHpx - smallHpx) * mf : getHeight();
        float left = (getWidth() - pw) / 2f;
        return new RectF(left, 0f, left + pw, ph);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        RectF pill = pillRect();
        float ex = e.getX() - pill.left;
        float ey = e.getY() - pill.top;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!pill.contains(e.getX(), e.getY())) return false;
                downMs = e.getEventTime();
                downX = ex;
                return true;
            case MotionEvent.ACTION_UP: {
                long dt = e.getEventTime() - downMs;
                float w = pill.width();
                float dp = getResources().getDisplayMetrics().density * uiScale;
                float dx = ex - downX;
                if (listener != null) listener.onInteract();
                if (dt > 550 && Math.abs(dx) < 24f * dp) {
                    if (listener != null) listener.onOpenApp();
                } else if (Math.abs(dx) > 44f * dp && dt < 450) {
                    // ピルを左右スワイプで曲送り（展開しなくても操作できる）
                    if (listener != null) {
                        if (dx < 0) listener.onNext();
                        else listener.onPrev();
                    }
                    if (!isExpanded()) showEvent("", -1f);
                } else if (isExpanded() && cameraPill
                        && ey > pill.height() * 0.5f
                        && Math.abs(ex - w / 2f) < 72f * dp) {
                    // インカメ配置: 下段中央の操作ゾーン（各48dp）
                    float zoneX = ex - (w / 2f - 72f * dp);
                    if (listener != null) {
                        if (zoneX < 48f * dp) listener.onPrev();
                        else if (zoneX < 96f * dp) listener.onPlayPause();
                        else listener.onNext();
                    }
                } else if (isExpanded() && !cameraPill
                        && ex > w - 144f * dp) {
                    // 右側の操作ゾーン: 前曲／再生・一時停止／次曲（各48dp）
                    float zoneX = ex - (w - 144f * dp);
                    if (listener != null) {
                        if (zoneX < 48f * dp) listener.onPrev();
                        else if (zoneX < 96f * dp) listener.onPlayPause();
                        else listener.onNext();
                    }
                } else if (e.getEventTime() - lastTapMs < 340) {
                    // ダブルタップ: アイランドを拡大させてからアプリへ戻る
                    // （ピルが膨らんで画面へつながる遷移に見せる）
                    lastTapMs = 0L;
                    showEvent("", -1f);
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

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) return;
        // ビューは展開サイズのまま、ピルだけ morph で伸縮させる
        RectF pill = pillRect();
        canvas.translate(pill.left, pill.top);
        float w = pill.width(), h = pill.height();
        float dp = getResources().getDisplayMetrics().density * uiScale;
        float m = Math.min(1f, morph);
        // モーフィングのオーバーシュートでピル全体が液体らしく伸縮する
        float over = Math.max(0f, morph - 1f);
        if (over > 0.001f) {
            canvas.scale(1f + over * 0.55f, 1f + over * 0.35f,
                    w / 2f, h / 2f);
        }
        RectF b = new RectF(1f * dp, 1f * dp, w - 1f * dp, h - 1f * dp);
        float radius = h / 2f;
        // 接触影＋黒ピル＋縁ハイライト
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(0x40000000);
        canvas.save();
        canvas.translate(0, 2f * dp);
        canvas.drawPath(Glass.shapePath(b, radius), paint);
        canvas.restore();
        paint.setColor(0xF2050508);
        canvas.drawPath(Glass.shapePath(b, radius), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, dp));
        paint.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                new int[]{0x73FFFFFF, 0x1FFFFFFF, 0x40000000},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        RectF rim = new RectF(b);
        rim.inset(0.7f * dp, 0.7f * dp);
        canvas.drawPath(Glass.shapePath(rim, radius), paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);

        float cy = h / 2f;
        // コンテンツ（ジャケット・文字・波形・ボタン）はピル輪郭の
        // 内側へ必ずクリッピングする（モーフィング中もはみ出さない）
        canvas.save();
        canvas.clipPath(Glass.shapePath(b, radius));
        if (cameraPill) {
            drawCameraLayout(canvas, w, h, dp, m);
            canvas.restore();
            return;
        }
        // ミニジャケット
        float thumb = (cameraPill ? 20f + 20f * m : 24f + 12f * m) * dp * thumbPop;
        float tx = 9f * dp;
        RectF thumbRect = new RectF(tx, cy - thumb / 2f, tx + thumb, cy + thumb / 2f);
        if (art != null && !art.isRecycled()) {
            canvas.save();
            Path clip = new Path();
            clip.addRoundRect(thumbRect, 7f * dp, 7f * dp, Path.Direction.CW);
            canvas.clipPath(clip);
            paint.setFilterBitmap(true);
            canvas.drawBitmap(artThumb != null ? artThumb : art, null, thumbRect, paint);
            paint.setFilterBitmap(false);
            canvas.restore();
        } else {
            paint.setColor(Appearance.withAlpha(accent, 0x99));
            canvas.drawRoundRect(thumbRect, 7f * dp, 7f * dp, paint);
        }

        float textX = tx + thumb + 9f * dp;
        float controlsW = 144f * dp * m;
        float textMaxW = Math.max(0, w - textX - controlsW - 12f * dp);
        paint.setTextAlign(Paint.Align.LEFT);
        if (volumeFrac >= 0f && m > 0.3f) {
            // 音量イベント: バー＋％
            paint.setColor(Color.WHITE);
            paint.setFakeBoldText(true);
            paint.setTextSize(13f * dp);
            canvas.drawText("音量 " + Math.round(volumeFrac * 100f) + "%",
                    textX, cy - 4f * dp, paint);
            paint.setFakeBoldText(false);
            float barW = Math.max(30f * dp, textMaxW);
            float barY = cy + 9f * dp;
            paint.setColor(0x40FFFFFF);
            canvas.drawRoundRect(new RectF(textX, barY, textX + barW,
                    barY + 5f * dp), 3f * dp, 3f * dp, paint);
            paint.setColor(accent);
            canvas.drawRoundRect(new RectF(textX, barY,
                    textX + barW * volumeFrac, barY + 5f * dp),
                    3f * dp, 3f * dp, paint);
        } else if (m > 0.25f) {
            String head = !eventText.isEmpty() ? eventText : title;
            paint.setColor(Color.WHITE);
            paint.setFakeBoldText(true);
            paint.setTextSize(13.5f * dp);
            canvas.drawText(ellipsize(head, paint, textMaxW),
                    textX, cy - 1f * dp, paint);
            paint.setFakeBoldText(false);
            paint.setColor(0xB3FFFFFF);
            paint.setTextSize(11.5f * dp);
            String sub = !eventText.isEmpty() ? title : artist;
            canvas.drawText(ellipsize(sub, paint, textMaxW),
                    textX, cy + 15f * dp, paint);
        } else {
            // 小型: 曲名の一部＋ミニ波形
            paint.setColor(Color.WHITE);
            paint.setTextSize(12f * dp);
            float waveW = (cameraPill ? 24f : 34f) * dp;
            canvas.drawText(ellipsize(title, paint,
                    Math.max(0, textMaxW - waveW)), textX, cy + 4f * dp, paint);
            drawMiniWave(canvas, w - waveW - 12f * dp, cy, waveW, dp);
        }

        // 展開時の音楽操作（前曲／再生・一時停止／次曲、各48dpタップ領域）
        if (m > 0.55f) {
            float a = (m - 0.55f) / 0.45f;
            float btnR = 17f * dp;
            float prevCx = w - 120f * dp;
            float playCx = w - 72f * dp;
            float nextCx = w - 24f * dp;
            float s = 7f * dp * playPop;
            Path icon = new Path();
            // リキッド素材の円盤（薄いガラス＋縁ハイライト）
            for (float cx : new float[]{prevCx, playCx, nextCx}) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Appearance.withAlpha(
                        cx == playCx ? accent : Color.WHITE,
                        (int) ((cx == playCx ? 0x59 : 0x26) * a)));
                canvas.drawCircle(cx, cy, btnR, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, dp));
                paint.setColor(Appearance.withAlpha(Color.WHITE,
                        (int) (0x59 * a)));
                canvas.drawCircle(cx, cy, btnR - 0.5f * dp, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            paint.setColor(Appearance.withAlpha(Color.WHITE,
                    (int) (255 * a)));
            // 前曲
            canvas.drawRect(prevCx - s * 0.95f, cy - s,
                    prevCx - s * 0.55f, cy + s, paint);
            icon.moveTo(prevCx + s * 0.9f, cy - s);
            icon.lineTo(prevCx - s * 0.4f, cy);
            icon.lineTo(prevCx + s * 0.9f, cy + s);
            icon.close();
            canvas.drawPath(icon, paint);
            // 再生/一時停止
            icon.reset();
            if (playing) {
                canvas.drawRect(playCx - s * 0.8f, cy - s,
                        playCx - s * 0.25f, cy + s, paint);
                canvas.drawRect(playCx + s * 0.25f, cy - s,
                        playCx + s * 0.8f, cy + s, paint);
            } else {
                icon.moveTo(playCx - s * 0.6f, cy - s);
                icon.lineTo(playCx + s * 0.9f, cy);
                icon.lineTo(playCx - s * 0.6f, cy + s);
                icon.close();
                canvas.drawPath(icon, paint);
            }
            // 次曲
            icon.reset();
            icon.moveTo(nextCx - s * 0.9f, cy - s);
            icon.lineTo(nextCx + s * 0.4f, cy);
            icon.lineTo(nextCx - s * 0.9f, cy + s);
            icon.close();
            canvas.drawPath(icon, paint);
            canvas.drawRect(nextCx + s * 0.55f, cy - s,
                    nextCx + s * 0.95f, cy + s, paint);
        }
        canvas.restore();
    }

    /**
     * インカメ配置の描画（v5.2.8、iPhoneのDynamic Island風）。
     * ピル中央のインカメ部分は黒い空白として確保し、文字・ジャケット・
     * 波形・ボタンがカメラに重ならないよう左右へ分割する。
     * 通常時: 左にジャケット、右に波形。展開時: 左にジャケット＋
     * タイトル／アーティスト（空白の手前で省略）、右に波形、
     * 操作ボタンはカメラの下段中央。
     */
    private void drawCameraLayout(Canvas canvas, float w, float h,
                                  float dp, float m) {
        float cy = h / 2f;
        float blankHalf = cameraBlankDp * dp / 2f;
        float blankL = w / 2f - blankHalf;
        float blankR = w / 2f + blankHalf;
        // 左: ミニジャケット
        float thumb = (19f + 9f * m) * dp * thumbPop;
        float tx = 9f * dp;
        float thumbCy = cy - 14f * dp * m;
        RectF thumbRect = new RectF(tx, thumbCy - thumb / 2f,
                tx + thumb, thumbCy + thumb / 2f);
        if (art != null && !art.isRecycled()) {
            canvas.save();
            Path clip = new Path();
            clip.addRoundRect(thumbRect, 7f * dp, 7f * dp, Path.Direction.CW);
            canvas.clipPath(clip);
            paint.setFilterBitmap(true);
            canvas.drawBitmap(artThumb != null ? artThumb : art,
                    null, thumbRect, paint);
            paint.setFilterBitmap(false);
            canvas.restore();
        } else {
            paint.setColor(Appearance.withAlpha(accent, 0x99));
            canvas.drawRoundRect(thumbRect, 7f * dp, 7f * dp, paint);
        }
        // 右: ミニ波形（空白の右側に収める）
        float waveW = Math.min(30f * dp,
                Math.max(12f * dp, w - blankR - 14f * dp));
        drawMiniWave(canvas, w - waveW - 12f * dp, thumbCy, waveW, dp);
        if (m <= 0.25f) return; // 通常時はジャケット＋波形だけ
        float textX = tx + thumb + 8f * dp;
        float textMaxW = Math.max(0, blankL - textX - 4f * dp);
        paint.setTextAlign(Paint.Align.LEFT);
        if (volumeFrac >= 0f) {
            // 音量: ラベルは左、バーはカメラ下段を横断
            paint.setColor(Color.WHITE);
            paint.setFakeBoldText(true);
            paint.setTextSize(13f * dp);
            canvas.drawText(ellipsize("音量 "
                            + Math.round(volumeFrac * 100f) + "%",
                            paint, textMaxW),
                    textX, thumbCy + 4f * dp, paint);
            paint.setFakeBoldText(false);
            float barX = 16f * dp;
            float barW = w - 32f * dp;
            float barY = h - 18f * dp;
            paint.setColor(0x40FFFFFF);
            canvas.drawRoundRect(new RectF(barX, barY, barX + barW,
                    barY + 5f * dp), 3f * dp, 3f * dp, paint);
            paint.setColor(accent);
            canvas.drawRoundRect(new RectF(barX, barY,
                    barX + barW * volumeFrac, barY + 5f * dp),
                    3f * dp, 3f * dp, paint);
            return;
        }
        // 左: タイトル／アーティスト（空白の手前で必ず省略）
        String head = !eventText.isEmpty() ? eventText : title;
        paint.setColor(Color.WHITE);
        paint.setFakeBoldText(true);
        paint.setTextSize(13f * dp);
        canvas.drawText(ellipsize(head, paint, textMaxW),
                textX, thumbCy - 1f * dp, paint);
        paint.setFakeBoldText(false);
        paint.setColor(0xB3FFFFFF);
        paint.setTextSize(11f * dp);
        String sub = !eventText.isEmpty() ? title : artist;
        canvas.drawText(ellipsize(sub, paint, textMaxW),
                textX, thumbCy + 14f * dp, paint);
        // 下段中央: 前曲／再生・一時停止／次曲（カメラに重ならない）
        if (m > 0.55f) {
            float a = (m - 0.55f) / 0.45f;
            float btnCy = h - 17f * dp;
            float btnR = 14f * dp;
            float prevCx = w / 2f - 48f * dp;
            float playCx = w / 2f;
            float nextCx = w / 2f + 48f * dp;
            float s = 6f * dp * playPop;
            Path icon = new Path();
            for (float cx : new float[]{prevCx, playCx, nextCx}) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Appearance.withAlpha(
                        cx == playCx ? accent : Color.WHITE,
                        (int) ((cx == playCx ? 0x59 : 0x26) * a)));
                canvas.drawCircle(cx, btnCy, btnR, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, dp));
                paint.setColor(Appearance.withAlpha(Color.WHITE,
                        (int) (0x59 * a)));
                canvas.drawCircle(cx, btnCy, btnR - 0.5f * dp, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            paint.setColor(Appearance.withAlpha(Color.WHITE,
                    (int) (255 * a)));
            canvas.drawRect(prevCx - s * 0.95f, btnCy - s,
                    prevCx - s * 0.55f, btnCy + s, paint);
            icon.moveTo(prevCx + s * 0.9f, btnCy - s);
            icon.lineTo(prevCx - s * 0.4f, btnCy);
            icon.lineTo(prevCx + s * 0.9f, btnCy + s);
            icon.close();
            canvas.drawPath(icon, paint);
            icon.reset();
            if (playing) {
                canvas.drawRect(playCx - s * 0.8f, btnCy - s,
                        playCx - s * 0.25f, btnCy + s, paint);
                canvas.drawRect(playCx + s * 0.25f, btnCy - s,
                        playCx + s * 0.8f, btnCy + s, paint);
            } else {
                icon.moveTo(playCx - s * 0.6f, btnCy - s);
                icon.lineTo(playCx + s * 0.9f, btnCy);
                icon.lineTo(playCx - s * 0.6f, btnCy + s);
                icon.close();
                canvas.drawPath(icon, paint);
            }
            icon.reset();
            icon.moveTo(nextCx - s * 0.9f, btnCy - s);
            icon.lineTo(nextCx + s * 0.4f, btnCy);
            icon.lineTo(nextCx - s * 0.9f, btnCy + s);
            icon.close();
            canvas.drawPath(icon, paint);
            canvas.drawRect(nextCx + s * 0.55f, btnCy - s,
                    nextCx + s * 0.95f, btnCy + s, paint);
        }
    }

    private void drawMiniWave(Canvas canvas, float x, float cy,
                              float width, float dp) {
        int bars = 5;
        float bw = 3f * dp;
        float gap = (width - bars * bw) / (bars - 1);
        for (int i = 0; i < bars; i++) {
            float phase = playing
                    ? (0.35f + 0.65f * Math.abs(
                            (float) Math.sin(level * 6f + i * 1.3f)))
                    : 0.18f;
            float bh = Math.max(3f * dp, 15f * dp * phase
                    * (0.4f + 0.6f * level));
            paint.setColor(accent);
            float bx = x + i * (bw + gap);
            canvas.drawRoundRect(new RectF(bx, cy - bh / 2f, bx + bw,
                    cy + bh / 2f), bw / 2f, bw / 2f, paint);
        }
    }

    private String ellipsize(String text, Paint p, float maxW) {
        if (text == null || maxW <= 0) return "";
        float bucket = Math.round(maxW / 8f) * 8f;
        if (text.equals(ellCacheIn) && bucket == ellCacheW
                && p.getTextSize() == ellCacheSize && ellCacheOut != null) {
            return ellCacheOut;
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
        ellCacheIn = text;
        ellCacheW = bucket;
        ellCacheSize = p.getTextSize();
        ellCacheOut = out;
        return out;
    }
}
