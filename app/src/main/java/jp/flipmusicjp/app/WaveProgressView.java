package jp.flipmusicjp.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/**
 * 進行バー。スタイル0=ウェーブ（縦棒の波形シルエット＋つまみ）、
 * スタイル1=シンプル（太い丸バー＋つまみ）。
 * リキッド時は溝だけ薄いガラスにし、波形は不透明なインクのまま、
 * つまみはグロー無しのガラス球にする。
 * 棒の高さは曲名＋アーティストのハッシュを種にした疑似乱数を
 * 近傍平均でならしたもので、曲ごとに形が変わりつつ安定する。
 */
final class WaveProgressView extends View {
    interface Listener {
        /** ドラッグ中（位置表示の追従用）。 */
        void onScrub(float fraction);
        /** 指を離した（シーク実行）。 */
        void onSeek(float fraction);
        /** タッチがキャンセルされた（シークしない）。 */
        void onCancel();
    }

    static final int STYLE_WAVE = 0;
    static final int STYLE_SIMPLE = 1;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private Listener listener;
    private float fraction = 0f;
    private int accent = 0xFF8B9DFF;
    private int style = STYLE_WAVE;
    private boolean dragging = false;
    private boolean liquid = false;
    private long seed = 1L;
    private float[] heights = null;
    private int heightsForBars = -1;
    private long heightsForSeed = Long.MIN_VALUE;

    WaveProgressView(Context c) {
        super(c);
        setClickable(true);
        setFocusable(true);
        setContentDescription("進行バー");
    }

    void setListener(Listener l) { listener = l; }

    void setAccent(int color) {
        if (accent != color) { accent = color; invalidate(); }
    }

    void setStyle(int s) {
        if (style != s) { style = s; invalidate(); }
    }

    /** リキッド素材（ガラスの溝＋ガラス球つまみ、グロー除去）。 */
    void setLiquid(boolean liquid) {
        if (this.liquid != liquid) { this.liquid = liquid; invalidate(); }
    }

    /** 曲ごとに波形を変えるための種（曲名＋アーティスト）。 */
    void setSeed(String key) {
        long s = key == null ? 1L : (key.hashCode() * 2654435761L);
        if (s != seed) { seed = s; heights = null; invalidate(); }
    }

    void setFraction(float f) {
        if (dragging) return;
        float nf = clamp(f);
        if (Math.abs(nf - fraction) > 0.0005f) {
            fraction = nf;
            invalidate();
        }
    }

    float getFraction() { return fraction; }
    boolean isDragging() { return dragging; }

    private static float clamp(float f) {
        return f < 0f ? 0f : (f > 1f ? 1f : f);
    }

    private float dp(float v) { return Appearance.dp(getContext(), v); }

    // ---------- 描画 ----------
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float padX = dp(12);
        float trackW = w - padX * 2;
        float cy = h / 2f;
        float thumbX = padX + trackW * fraction;

        if (liquid) drawGlassGroove(canvas, padX, trackW, cy);
        if (style == STYLE_SIMPLE) {
            float barH = dp(6);
            paint.setColor(liquid ? 0x26FFFFFF : 0x40FFFFFF);
            rect.set(padX, cy - barH / 2, padX + trackW, cy + barH / 2);
            canvas.drawRoundRect(rect, barH / 2, barH / 2, paint);
            paint.setColor(accent);
            rect.set(padX, cy - barH / 2, Math.max(padX + barH, thumbX), cy + barH / 2);
            canvas.drawRoundRect(rect, barH / 2, barH / 2, paint);
        } else {
            drawWave(canvas, padX, trackW, cy, thumbX);
        }
        drawThumb(canvas, thumbX, cy);
    }

    private void drawWave(Canvas canvas, float padX, float trackW, float cy,
                          float thumbX) {
        float barW = dp(3);
        float gap = dp(2.2f);
        float step = barW + gap;
        int bars = Math.max(8, (int) (trackW / step));
        float[] hs = heights(bars);
        float maxH = getHeight() - dp(14); // つまみの光が収まる余白
        if (maxH < dp(10)) maxH = dp(10);
        float actualStep = trackW / bars;
        float bw = Math.min(barW, actualStep * 0.62f);
        for (int i = 0; i < bars; i++) {
            float cx = padX + actualStep * (i + 0.5f);
            float bh = Math.max(dp(3), hs[i] * maxH);
            paint.setColor(cx <= thumbX ? accent : 0x59FFFFFF);
            rect.set(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2);
            canvas.drawRoundRect(rect, bw / 2, bw / 2, paint);
        }
    }

    /** 薄いガラスの溝（上辺ハイライト＋下辺の暗いリム）。 */
    private void drawGlassGroove(Canvas canvas, float padX, float trackW, float cy) {
        float grooveH = dp(style == STYLE_SIMPLE ? 12 : 16);
        rect.set(padX - dp(4), cy - grooveH / 2,
                padX + trackW + dp(4), cy + grooveH / 2);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, rect.top, 0, rect.bottom,
                new int[]{0x2EFFFFFF, 0x14FFFFFF, 0x0D000000, 0x26000000},
                new float[]{0f, 0.35f, 0.8f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, grooveH / 2, grooveH / 2, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, dp(1)));
        paint.setShader(new LinearGradient(rect.left, rect.top,
                rect.right, rect.bottom,
                new int[]{0x66FFFFFF, 0x1AFFFFFF, 0x40000000},
                new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, grooveH / 2, grooveH / 2, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawThumb(Canvas canvas, float x, float cy) {
        if (liquid) {
            // ガラス球つまみ（グローは付けない。接触影＋左上ハイライト＋リム）
            float r = dp(dragging ? 10.5f : 8.5f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x59000000);
            canvas.drawCircle(x, cy + dp(1.6f), r * 0.92f, paint);
            paint.setShader(new RadialGradient(
                    x - r * 0.35f, cy - r * 0.42f, r * 1.3f,
                    new int[]{0xF2FFFFFF, 0xB3FFFFFF, 0x59FFFFFF},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(x, cy, r, paint);
            paint.setShader(null);
            // 中心のアクセント核（位置が一目で分かるように）
            paint.setColor(accent);
            canvas.drawCircle(x, cy, r * 0.34f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp(1)));
            paint.setShader(new LinearGradient(x - r, cy - r, x + r, cy + r,
                    new int[]{0xE6FFFFFF, 0x33FFFFFF, 0x66000000},
                    new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(x, cy, r - dp(0.5f), paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            return;
        }
        float glowR = dp(dragging ? 17 : 13);
        float coreR = dp(dragging ? 9 : 7);
        paint.setColor(Appearance.withAlpha(accent, 100));
        canvas.drawCircle(x, cy, glowR, paint);
        paint.setColor(Appearance.withAlpha(accent, 70));
        canvas.drawCircle(x, cy, glowR * 0.72f, paint);
        paint.setColor(accent);
        canvas.drawCircle(x, cy, coreR, paint);
        paint.setColor(0xFFFFFFFF);
        canvas.drawCircle(x, cy, coreR * 0.42f, paint);
    }

    /** 疑似乱数→近傍平均×2→中央寄りエンベロープで波形らしくする。 */
    private float[] heights(int bars) {
        if (heights != null && heightsForBars == bars && heightsForSeed == seed) {
            return heights;
        }
        Random rnd = new Random(seed);
        float[] raw = new float[bars];
        for (int i = 0; i < bars; i++) raw[i] = rnd.nextFloat();
        for (int pass = 0; pass < 2; pass++) {
            float[] sm = new float[bars];
            for (int i = 0; i < bars; i++) {
                float a = raw[Math.max(0, i - 1)];
                float b = raw[i];
                float c = raw[Math.min(bars - 1, i + 1)];
                sm[i] = (a + b * 2 + c) / 4f;
            }
            raw = sm;
        }
        float[] out = new float[bars];
        for (int i = 0; i < bars; i++) {
            float t = bars <= 1 ? 0.5f : (float) i / (bars - 1);
            float envelope = 0.55f + 0.45f * (float) Math.sin(Math.PI * t);
            out[i] = (0.18f + 0.82f * raw[i]) * envelope;
        }
        heights = out;
        heightsForBars = bars;
        heightsForSeed = seed;
        return out;
    }

    // ---------- タッチ（タップ／ドラッグでシーク） ----------
    @Override public boolean onTouchEvent(MotionEvent e) {
        float padX = dp(12);
        float trackW = getWidth() - padX * 2;
        if (trackW <= 0) return super.onTouchEvent(e);
        float f = clamp((e.getX() - padX) / trackW);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                fraction = f;
                invalidate();
                if (listener != null) listener.onScrub(f);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) {
                    fraction = f;
                    invalidate();
                    if (listener != null) listener.onScrub(f);
                }
                return true;
            case MotionEvent.ACTION_UP:
                dragging = false;
                fraction = f;
                invalidate();
                performClick();
                if (listener != null) listener.onSeek(f);
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                invalidate();
                if (listener != null) listener.onCancel();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override public boolean performClick() {
        return super.performClick();
    }
}
