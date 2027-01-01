package jp.flipmusicjp.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.TypedValue;
import android.view.MotionEvent;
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

    private static final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path clip = new Path();
    private static final Rect srcRect = new Rect();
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
                ? new int[]{0x2E, 0x26, 0x1A} : new int[]{0x1F, 0x17, 0x0F};
        float shadowBase = pressed ? 0.8f : 1.6f;
        for (int i = 0; i < 3; i++) {
            p.setColor(shadowAlphas[i] << 24);
            canvas.save();
            canvas.translate(0, (shadowBase + i * 1.1f) * dp);
            canvas.drawPath(path, p);
            canvas.restore();
        }

        canvas.save();
        clip.set(path);
        canvas.clipPath(clip);

        // 中心はほぼ等倍（レンズ越しでも像が暴れない）
        boolean drewArt = drawArt(canvas, host, b, bd, 1.03f, 0.015f);
        if (!drewArt) drawGradientBase(canvas, b, bd);

        // 外周10%の縁リングだけ強く屈折させる（厚いガラスの縁）
        if (drewArt) {
            float inset = Math.min(b.width(), b.height()) * 0.10f;
            RectF inner = new RectF(b);
            inner.inset(inset, inset);
            if (inner.width() > 4 && inner.height() > 4) {
                canvas.save();
                canvas.clipOutPath(shapePath(inner,
                        Math.max(0, radius - inset)));
                drawArt(canvas, host, b, bd, tallPill ? 1.22f : 1.5f, 0.09f);
                canvas.restore();
            }
        }

        // ティントは下地輝度で反転: 明るいジャケットでは暗いガラス、
        // 暗いジャケットでは明るいガラス。中間グレーの固定ティントは使わない
        float lum = bd != null ? bd.artLuminance : 0.2f;
        if (!drewArt) lum = 0.15f;
        if (lum > 0.55f) {
            p.setColor(pressed ? 0x4D000000 : 0x66000000);
            canvas.drawRect(b, p);
        } else if (lum > 0.38f) {
            p.setColor(pressed ? 0x33000000 : 0x4D000000);
            canvas.drawRect(b, p);
        } else {
            p.setColor(0x1FFFFFFF);
            canvas.drawRect(b, p);
            p.setColor(pressed ? 0x14000000 : 0x26000000);
            canvas.drawRect(b, p);
        }
        if (tintAccent != 0) {
            p.setColor(Appearance.withAlpha(tintAccent, active ? 52 : 72));
            canvas.drawRect(b, p);
        }
        if (pressed) {
            p.setColor(0x1FFFFFFF);
            canvas.drawRect(b, p);
        }

        // 方向性スペキュラ: 左上から入る極細の帯（光方向は画面で固定）
        p.setShader(new LinearGradient(b.left, b.top,
                b.left + b.width() * 0.75f, b.top + b.height() * 0.75f,
                new int[]{0x4DFFFFFF, 0x14FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.32f, 0.62f}, Shader.TileMode.CLAMP));
        canvas.drawRect(b, p);
        p.setShader(null);

        // 押下点（未押下時は左上寄り）へ寄る小さな鏡面ハイライト
        float hx = b.left + b.width() * (pressed ? pressFx : 0.32f);
        float hy = b.top + b.height() * (pressed ? pressFy : 0.18f);
        float hr = Math.max(b.width(), b.height()) * (pressed ? 0.42f : 0.5f);
        p.setShader(new RadialGradient(hx, hy, hr,
                new int[]{pressed ? 0x59FFFFFF : 0x38FFFFFF, 0x00FFFFFF},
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

        // 色収差は外周2pxだけ、ごく薄く
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, 0.7f * dp));
        RectF rim = new RectF(b);
        rim.inset(0.7f * dp, 0.7f * dp);
        float rimRadius = Math.max(0, radius - 0.7f * dp);
        canvas.save();
        canvas.translate(-0.7f * dp, -0.7f * dp);
        p.setColor(0x2E7FE7FF);
        canvas.drawPath(shapePath(rim, rimRadius), p);
        canvas.restore();
        canvas.save();
        canvas.translate(0.7f * dp, 0.7f * dp);
        p.setColor(0x26FF8FD8);
        canvas.drawPath(shapePath(rim, rimRadius), p);
        canvas.restore();

        // リム: 左上が明るく右下は暗い（全周均一の白線にしない）
        p.setStrokeWidth(Math.max(1f, 1.2f * dp));
        p.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                new int[]{0xD9FFFFFF, 0x40FFFFFF, 0x14FFFFFF, 0x66000000},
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
        float srcW = b.width() / (cover * lens);
        float srcH = b.height() / (cover * lens);
        float shiftX = (btnCx - winW / 2f) * shiftFactor / cover;
        float shiftY = (btnCy - winH / 2f) * shiftFactor / cover;
        float scx = btnCx / cover + shiftX
                - (winW / cover - art.getWidth()) / 2f;
        float scy = btnCy / cover + shiftY
                - (winH / cover - art.getHeight()) / 2f;
        srcRect.set(Math.round(scx - srcW / 2f), Math.round(scy - srcH / 2f),
                Math.round(scx + srcW / 2f), Math.round(scy + srcH / 2f));
        if (srcRect.width() <= 0 || srcRect.height() <= 0) return false;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.WHITE);
        p.setFilterBitmap(true);
        canvas.drawBitmap(art, srcRect, b, p);
        p.setFilterBitmap(false);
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
    private ValueAnimator morphAnim;
    private boolean morphEnabled = true;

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
            morphAnim.setDuration(180);
            morphAnim.setInterpolator(new DecelerateInterpolator(1.6f));
            morphAnim.addUpdateListener(a -> {
                morph = (float) a.getAnimatedValue();
                invalidate();
            });
            morphAnim.start();
        }
    }

    boolean isPlaying() { return playing; }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressedVisual = true;
                if (getWidth() > 0) pressFx = e.getX() / getWidth();
                if (getHeight() > 0) pressFy = e.getY() / getHeight();
                invalidate();
                // リキッドはたわむように約0.96まで、入りは速く
                float downScale = glassStyle == Glass.MODE_LIQUID ? 0.96f : 0.92f;
                animate().scaleX(downScale).scaleY(downScale)
                        .setDuration(90)
                        .setInterpolator(new DecelerateInterpolator(1.8f)).start();
                break;
            case MotionEvent.ACTION_MOVE:
                if (pressedVisual && glassStyle == Glass.MODE_LIQUID) {
                    if (getWidth() > 0) pressFx = e.getX() / getWidth();
                    if (getHeight() > 0) pressFy = e.getY() / getHeight();
                    invalidate();
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                pressedVisual = false;
                invalidate();
                // 戻りは少し遅く、小さいオーバーシュートで液体らしく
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
        if (glassStyle != Glass.MODE_STANDARD) {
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
        float s = r * (type >= 3 ? 0.44f : 0.52f); // アイコンの半サイズ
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
