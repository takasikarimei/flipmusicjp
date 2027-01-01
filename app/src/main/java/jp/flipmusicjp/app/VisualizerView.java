package jp.flipmusicjp.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.audiofx.Visualizer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * オーディオビジュアライザー（進行バーの上に置く細い周波数バー）。
 *
 * 実音声モード: android.media.audiofx.Visualizer を全体出力ミックス
 * （セッション0）に付けてFFTを取り、対数間隔の帯域レベルに変換する。
 * 通常はRECORD_AUDIO権限が必要だが、Shizuku経由モードではシェルuidの
 * UserService側でVisualizerを動かすためアプリにマイク権限は要らない
 * （録音・保存はしない。出力の可視化のみ）。
 * 権限が無い／初期化に失敗／無音データしか来ない端末では、
 * 再生状態に連動するシミュレーション表示に自動で落とす。
 * シミュレーションは実際の音声解析ではない（設定・READMEに明記）。
 *
 * アニメーションは約30fps。停止中はレベルが静かに収まって止まり、
 * 非表示・常時オン風の減光中はループ自体を止める。
 */
final class VisualizerView extends View {
    static final int BANDS = 28;

    interface LevelListener {
        /** 全体レベル 0..1（再生ボタンのグロー用）。 */
        void onLevel(float level);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private int accent = 0xFF8B9DFF;
    private boolean enabled = true;
    private boolean playing = false;
    private boolean dimmed = false;
    private boolean circular = false;

    /** 円形モード（放射状バー）。 */
    void setCircular(boolean v) { if (circular != v) { circular = v; invalidate(); } }

    // 個人調整（1.0=既定）
    private float tuneHeight = 1f, tuneThick = 1f, tuneSens = 1f,
            tuneAlpha = 1f, tuneSpeed = 1f;
    void setTuning(float height, float thick, float sens,
                   float alpha, float speed) {
        tuneHeight = height; tuneThick = thick; tuneSens = sens;
        tuneAlpha = alpha; tuneSpeed = speed;
        invalidate();
    }
    private boolean loopOn = false;

    // 表示レベル（平滑化済み）と目標レベル
    private final float[] levels = new float[BANDS];
    private final float[] peaks = new float[BANDS]; // ゆっくり落ちるピーク表示
    private final float[] targets = new float[BANDS];
    private float overall = 0f;
    private LevelListener levelListener;

    // シミュレーション用（曲ごとの種で位相とテンポ感を変える）
    private long seed = 1L;
    private final float[] phase = new float[BANDS];
    private final float[] speed = new float[BANDS];
    private float tempoHz = 1.8f;

    // 実音声（Visualizer）
    private Visualizer visualizer;
    private boolean realWanted = false;
    private boolean shizukuWanted = false;
    private boolean shizukuActive = false;
    private boolean shizukuStarting = false;
    private int shizukuGen = 0;
    private String shizukuError = null;
    private boolean realActive = false;
    private long lastRealDataMs = 0L;
    private long lastNonSilentMs = 0L;

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            if (!loopOn) return;
            step();
            invalidate();
            if (shouldRun()) {
                handler.postDelayed(this, 33);
            } else {
                loopOn = false;
            }
        }
    };

    VisualizerView(Context c) {
        super(c);
        setSeed("");
    }

    void setLevelListener(LevelListener l) { levelListener = l; }

    void setAccent(int color) {
        if (accent != color) { accent = color; invalidate(); }
    }

    void setSeed(String key) {
        long s = key == null ? 1L : (key.hashCode() * 2654435761L);
        if (s == seed && phase[0] != 0f) return;
        seed = s;
        Random rnd = new Random(s);
        for (int i = 0; i < BANDS; i++) {
            phase[i] = rnd.nextFloat() * (float) (Math.PI * 2);
            speed[i] = 0.7f + rnd.nextFloat() * 1.5f;
        }
        tempoHz = 1.4f + rnd.nextFloat() * 1.1f; // 84〜150bpm相当のうねり
    }

    /** ビジュアライザー全体のON/OFF（グロー単体でもループは回す）。 */
    void setEnabledViz(boolean v) {
        enabled = v;
        updateLoop();
        if (!v) releaseVisualizer();
        else startWanted();
    }

    /** バーの表示/非表示（グロー単体スタイルでは隠すがループは継続）。 */
    void setBarsVisible(boolean v) {
        setVisibility(v ? VISIBLE : GONE);
        updateLoop();
    }

    boolean isEnabledViz() { return enabled; }

    /** 実音声モード希望（権限許可済みのときだけ実際に付く）。 */
    void setRealWanted(boolean v) {
        realWanted = v;
        if (v) shizukuWanted = false;
        if (v && enabled) startVisualizer();
        else if (!shizukuWanted) releaseVisualizer();
        updateLoop();
    }

    /**
     * Shizuku経由モード希望。シェルuidプロセス側でVisualizerを動かすため
     * アプリにマイク権限は要らない。未許可・失敗時はシミュレーションへ。
     */
    void setShizukuWanted(boolean v) {
        shizukuWanted = v;
        if (v) realWanted = false;
        if (v && enabled && !dimmed) startShizukuVisualizer();
        else if (!realWanted) releaseVisualizer();
        updateLoop();
    }

    private void startWanted() {
        if (dimmed) return;
        if (shizukuWanted) startShizukuVisualizer();
        else if (realWanted) startVisualizer();
    }

    boolean isShizukuActive() {
        return shizukuActive
                && SystemClock.elapsedRealtime() - lastNonSilentMs < 4000;
    }

    String shizukuError() { return shizukuError; }

    private final IVizCallback vizCallback = new IVizCallback.Stub() {
        @Override public void onFft(byte[] fft) { onFftData(fft); }
        @Override public void onError(String message) {
            shizukuError = message;
            shizukuActive = false;
        }
    };

    private void startShizukuVisualizer() {
        if (shizukuActive || shizukuStarting || dimmed) return;
        shizukuStarting = true;
        final int gen = ++shizukuGen;
        // ローカルVisualizerが付いていたら外す（マイク表示を出さない）
        if (visualizer != null) releaseVisualizer();
        shizukuError = null;
        ShizukuHelper.startVisualizer(getContext(), vizCallback, result -> {
            shizukuStarting = false;
            if (gen != shizukuGen) {
                // 開始待ちの間に止められた。サービス側も止める
                ShizukuHelper.stopVisualizer();
                return;
            }
            if ("ok".equals(result)) {
                shizukuActive = true;
                realActive = true;
                long now = SystemClock.elapsedRealtime();
                lastRealDataMs = now;
                lastNonSilentMs = now; // 判定の猶予
            } else {
                shizukuActive = false;
                shizukuError = result;
            }
        });
    }

    /** 今、実音声データで動いているか（設定表示用）。 */
    boolean isRealActive() {
        return realActive
                && SystemClock.elapsedRealtime() - lastNonSilentMs < 4000;
    }

    void setPlaying(boolean p) {
        playing = p;
        updateLoop();
    }

    /** 常時オン風の減光中は止めて暗くする。 */
    void setDimmed(boolean d) {
        dimmed = d;
        setAlpha(d ? 0.35f : 1f);
        if (d) {
            // 減光中は実音声キャプチャも止める（電池・マイク表示対策）
            releaseVisualizer();
            for (int i = 0; i < BANDS; i++) { levels[i] = 0f; targets[i] = 0f; }
            overall = 0f;
            if (levelListener != null) levelListener.onLevel(0f);
            invalidate();
        } else if (enabled) {
            startWanted();
        }
        updateLoop();
    }

    /** 画面離脱時（onPause）に呼ぶ。Visualizerも解放する。 */
    void suspend() {
        loopOn = false;
        handler.removeCallbacks(frame);
        releaseVisualizer();
        for (int i = 0; i < BANDS; i++) { levels[i] = 0f; targets[i] = 0f; }
        overall = 0f;
        if (levelListener != null) levelListener.onLevel(0f);
        invalidate();
    }

    /** 復帰時（onResume）に呼ぶ。 */
    void resume() {
        if (enabled) startWanted();
        updateLoop();
    }

    private boolean shouldRun() {
        if (!enabled || dimmed) return false;
        if (playing) return true;
        // 停止中はレベルが収まるまでだけ回す
        for (float v : levels) if (v > 0.004f) return true;
        return overall > 0.004f;
    }

    private void updateLoop() {
        if (shouldRun() && !loopOn) {
            loopOn = true;
            handler.post(frame);
        }
    }

    // ---------- 実音声 ----------
    private void startVisualizer() {
        if (visualizer != null || dimmed) return;
        Visualizer v = null;
        try {
            int[] range = Visualizer.getCaptureSizeRange();
            int size = Math.min(1024, range[1]);
            v = new Visualizer(0);
            if (v.setCaptureSize(size) != Visualizer.SUCCESS) {
                throw new IllegalStateException("capture size");
            }
            v.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED);
            int rate = Math.min(Visualizer.getMaxCaptureRate(), 20000);
            int rc = v.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override public void onWaveFormDataCapture(Visualizer vis,
                        byte[] waveform, int samplingRate) {}
                @Override public void onFftDataCapture(Visualizer vis,
                        byte[] fft, int samplingRate) {
                    onFftData(fft);
                }
            }, rate, false, true);
            if (rc != Visualizer.SUCCESS
                    || v.setEnabled(true) != Visualizer.SUCCESS) {
                throw new IllegalStateException("enable");
            }
            visualizer = v;
            realActive = true;
            lastRealDataMs = SystemClock.elapsedRealtime();
            lastNonSilentMs = lastRealDataMs; // 判定の猶予
        } catch (Exception e) {
            // 権限なし・端末非対応など。シミュレーションで続ける。
            if (v != null) {
                try { v.release(); } catch (Exception ignored) {}
            }
            visualizer = null;
            realActive = false;
        }
    }

    private void releaseVisualizer() {
        shizukuGen++;
        shizukuStarting = false;
        if (shizukuActive) ShizukuHelper.stopVisualizer();
        shizukuActive = false;
        if (visualizer != null) {
            try { visualizer.setEnabled(false); } catch (Exception ignored) {}
            try { visualizer.release(); } catch (Exception ignored) {}
            visualizer = null;
        }
        realActive = false;
    }

    /** FFT（実部/虚部のペア）を対数帯域のレベルへ。 */
    private void onFftData(byte[] fft) {
        if (fft == null || fft.length < 8) return;
        int n = fft.length / 2;
        float[] mag = new float[n];
        float peak = 0f;
        for (int i = 0; i < n; i++) {
            float re = fft[2 * i];
            float im = (i == 0 || 2 * i + 1 >= fft.length) ? 0 : fft[2 * i + 1];
            mag[i] = (float) Math.hypot(re, im);
            if (mag[i] > peak) peak = mag[i];
        }
        long now = SystemClock.elapsedRealtime();
        lastRealDataMs = now;
        if (peak > 1f) lastNonSilentMs = now;
        // 低域を厚く見る対数間隔（全体の約55%までを使う）
        double lo = Math.log(2);
        double hi = Math.log(Math.max(4, n * 0.55));
        for (int b = 0; b < BANDS; b++) {
            int from = (int) Math.exp(lo + (hi - lo) * b / BANDS);
            int to = Math.max(from + 1,
                    (int) Math.exp(lo + (hi - lo) * (b + 1) / BANDS));
            float sum = 0f;
            int cnt = 0;
            for (int i = from; i < Math.min(to, n); i++) { sum += mag[i]; cnt++; }
            float avg = cnt > 0 ? sum / cnt : 0f;
            // dBっぽい圧縮で小さな音も見えるように
            float v = (float) (Math.log1p(avg) / Math.log1p(90.0));
            targets[b] = Math.max(0f, Math.min(1f, v * 1.25f));
        }
    }

    // ---------- アニメーション ----------
    private void step() {
        boolean real = isRealActive();
        if (!real && playing) simulate();
        if (!playing) {
            for (int i = 0; i < BANDS; i++) targets[i] = 0f;
        }
        float sum = 0f;
        for (int i = 0; i < BANDS; i++) {
            float t = Math.min(1.2f, targets[i] * tuneSens);
            // アタック速く、リリースゆっくり
            float k = Math.min(0.95f,
                    (t > levels[i] ? 0.55f : 0.16f) * tuneSpeed);
            levels[i] += (t - levels[i]) * k;
            // ピークは即座に追従し、ゆっくり落ちる（呼吸感）
            peaks[i] = Math.max(levels[i], peaks[i] - 0.008f);
            sum += levels[i];
        }
        float avg = sum / BANDS;
        overall += (avg - overall) * 0.35f;
        if (levelListener != null) levelListener.onLevel(overall);
    }

    /** 再生状態連動のシミュレーション（実音声解析ではない）。 */
    private void simulate() {
        float t = SystemClock.elapsedRealtime() / 1000f * tuneSpeed;
        // 拍のうねり（低域ほど強く）
        float beat = (float) Math.pow(
                0.5 + 0.5 * Math.sin(t * tempoHz * Math.PI * 2), 3);
        for (int i = 0; i < BANDS; i++) {
            float f = (float) i / (BANDS - 1); // 0=低域 1=高域
            float wave = 0.5f + 0.5f * (float) Math.sin(
                    t * speed[i] * 3.1f + phase[i]);
            float wave2 = 0.5f + 0.5f * (float) Math.sin(
                    t * speed[i] * 7.3f + phase[i] * 2.7f);
            float base = (1f - f * 0.55f);
            float v = base * (0.18f + 0.5f * wave * wave2
                    + 0.45f * beat * (1f - f));
            targets[i] = Math.max(0.04f, Math.min(1f, v));
        }
    }

    // ---------- 描画 ----------
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float dp = getResources().getDisplayMetrics().density;
        if (circular) { drawCircular(canvas, w, h, dp); return; }
        float padX = 12 * dp;
        float trackW = w - padX * 2;
        float step = trackW / BANDS;
        float barW = Math.min(4.6f * dp * tuneThick, step * 0.92f);
        float baseY = h - 2 * dp;
        float maxH = (h - 6 * dp) * tuneHeight;
        // バーだけ表示（下敷き・背景プレートは付けない）
        // 下が濃く上が淡いアクセントのグラデーション
        paint.setShader(new LinearGradient(0, baseY - maxH, 0, baseY,
                Appearance.withAlpha(accent,
                        (int) Math.min(255, 255 * tuneAlpha)),
                Appearance.withAlpha(accent,
                        (int) Math.min(255, 150 * tuneAlpha)),
                android.graphics.Shader.TileMode.CLAMP));
        for (int i = 0; i < BANDS; i++) {
            float cx = padX + step * (i + 0.5f);
            float bh = Math.max(2.2f * dp, levels[i] * maxH);
            rect.set(cx - barW / 2, baseY - bh, cx + barW / 2, baseY);
            canvas.drawRoundRect(rect, barW / 2, barW / 2, paint);
        }
        paint.setShader(null);
        // ピークキャップ（バーより少し上に残ってゆっくり落ちる）
        paint.setColor(Appearance.withAlpha(
                    Appearance.mix(accent, 0xFFFFFFFF, 0.45f), 235));
        for (int i = 0; i < BANDS; i++) {
            float cx = padX + step * (i + 0.5f);
            float py = baseY - Math.max(2.2f * dp, peaks[i] * maxH);
            rect.set(cx - barW / 2, py - 2.2f * dp, cx + barW / 2, py);
            canvas.drawRoundRect(rect, barW / 2, barW / 2, paint);
        }
    }

    /** 円形ビジュアライザー: 中心から放射状に伸びるバー＋呼吸する核。 */
    private void drawCircular(Canvas canvas, int w, int h, float dp) {
        float cx = w / 2f, cy = h / 2f;
        float baseR = Math.min(w, h) * 0.22f;
        float maxLen = Math.min(w, h) * 0.30f * tuneHeight;
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(3.6f * dp * tuneThick);
        for (int i = 0; i < BANDS; i++) {
            double ang = Math.PI * 2 * i / BANDS - Math.PI / 2;
            float len = 2.5f * dp + levels[i] * maxLen;
            paint.setColor(Appearance.withAlpha(accent, (int) Math.min(255,
                    (150 + 105 * levels[i]) * tuneAlpha)));
            canvas.drawLine(
                    cx + (float) Math.cos(ang) * baseR,
                    cy + (float) Math.sin(ang) * baseR,
                    cx + (float) Math.cos(ang) * (baseR + len),
                    cy + (float) Math.sin(ang) * (baseR + len), paint);
        }
        paint.setStyle(Paint.Style.FILL);
        float coreR = baseR * (0.55f + 0.35f * overall);
        paint.setColor(Appearance.withAlpha(accent, 200));
        canvas.drawCircle(cx, cy, coreR, paint);
        paint.setColor(0xCCFFFFFF);
        canvas.drawCircle(cx - coreR * 0.3f, cy - coreR * 0.35f,
                coreR * 0.28f, paint);
    }

    @Override protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        updateLoop();
    }

    @Override protected void onDetachedFromWindow() {
        suspend();
        super.onDetachedFromWindow();
    }
}
