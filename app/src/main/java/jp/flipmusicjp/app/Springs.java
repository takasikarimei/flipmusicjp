package jp.flipmusicjp.app;

import android.view.Choreographer;
import android.view.View;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * バネ物理ベースのアニメーションエンジン（iOS風の滑らかさ）。
 *
 * 固定時間の補間（ValueAnimator/OvershootInterpolator）と違い、
 * 減衰振動の方程式 x'' = -ω²(x-target) - 2ζωx' を毎フレーム積分する。
 * 途中で目標が変わっても現在位置と速度を引き継ぐため、
 * 連打・開閉の切り返し・ドラッグ解放などで動きが途切れない。
 *
 * response: バネの速さ（秒）。小さいほど速い。iOSの既定は約0.5。
 * damping: 減衰比 ζ。1.0で跳ねずに収束、0.7前後で軽く跳ねる。
 */
final class Springs {
    private Springs() {}

    interface Setter { void set(float value); }

    private static final class Entry {
        float x, v, target;
        double omega, zeta;
        Setter setter;
        Runnable onEnd;
        long delayUntilNs;
    }

    private static final Map<Object, Entry> ENTRIES = new HashMap<>();
    private static boolean running = false;
    private static long lastFrameNs = 0L;

    private static final Choreographer.FrameCallback FRAME =
            new Choreographer.FrameCallback() {
                @Override public void doFrame(long frameTimeNs) {
                    step(frameTimeNs);
                }
            };

    /**
     * key ごとに1本のバネを回す。同じ key で再呼び出しすると
     * 現在位置・速度を引き継いで目標だけ差し替える（中断可能）。
     * from は新規開始時の初期値（既存バネがある場合は無視）。
     */
    static void animate(Object key, float from, float target,
                        float response, float damping,
                        Setter setter, Runnable onEnd) {
        animateDelayed(key, from, target, response, damping, 0L, setter, onEnd);
    }

    static void animateDelayed(Object key, float from, float target,
                               float response, float damping, long delayMs,
                               Setter setter, Runnable onEnd) {
        Entry e = ENTRIES.get(key);
        if (e == null) {
            e = new Entry();
            e.x = from;
            e.v = 0f;
            ENTRIES.put(key, e);
        }
        e.target = target;
        e.omega = 2.0 * Math.PI / Math.max(0.05f, response);
        e.zeta = Math.max(0.05f, damping);
        e.setter = setter;
        e.onEnd = onEnd;
        e.delayUntilNs = delayMs > 0
                ? System.nanoTime() + delayMs * 1_000_000L : 0L;
        ensureRunning();
    }

    static void cancel(Object key) {
        ENTRIES.remove(key);
    }

    /**
     * 既存バネの位置・速度を捨てて from から再開する。
     * ポップ系（ジャケット／再生アイコン）で使う。
     * 通常の animate は既存バネがあると from を無視するため、
     * 呼び出し側がフィールドへ初期値を直接書くと、
     * 次フレームまでの間に波形再描画がその値を拾って
     * 1フレームだけ縮む「ピクッ」が出る。ここで一括して始める。
     */
    static void restart(Object key, float from, float target,
                        float response, float damping,
                        Setter setter, Runnable onEnd) {
        ENTRIES.remove(key);
        animate(key, from, target, response, damping, setter, onEnd);
    }

    /** View のスケール（X/Y同値）をバネで動かす。 */
    static void scale(View view, float target, float response, float damping) {
        animate(viewKeys(view)[2],
                view.getScaleX(), target, response, damping,
                val -> { view.setScaleX(val); view.setScaleY(val); }, null);
    }

    static void scaleDelayed(View view, float target, float response,
                             float damping, long delayMs) {
        animateDelayed(viewKeys(view)[2], view.getScaleX(), target,
                response, damping, delayMs,
                val -> { view.setScaleX(val); view.setScaleY(val); }, null);
    }

    static void alpha(View view, float target, float response, float damping,
                      Runnable onEnd) {
        animate(alphaKey(view), view.getAlpha(), target, response, damping,
                view::setAlpha, onEnd);
    }

    /** X/Y別々のスケール（スカッシュ＆ストレッチ用）。 */
    static void scaleXY(View view, float targetX, float targetY,
                        float response, float damping) {
        Object[] keys = viewKeys(view);
        animate(keys[2], view.getScaleX(), targetX, response, damping,
                view::setScaleX, null);
        animate(keys[3], view.getScaleY(), targetY, response, damping,
                view::setScaleY, null);
    }

    static void translationY(View view, float target,
                             float response, float damping) {
        animate(viewKeys(view)[1], view.getTranslationY(), target,
                response, damping, view::setTranslationY, null);
    }

    static void translationX(View view, float target,
                             float response, float damping) {
        animate(viewKeys(view)[4], view.getTranslationX(), target,
                response, damping, view::setTranslationX, null);
    }

    private static final Map<View, Object[]> VIEW_KEYS =
            new java.util.WeakHashMap<>();
    private static Object[] viewKeys(View v) {
        Object[] k = VIEW_KEYS.get(v);
        if (k == null) {
            k = new Object[] {new Object(), new Object(), new Object(), new Object(), new Object()};
            VIEW_KEYS.put(v, k);
        }
        return k;
    }
    private static Object alphaKey(View v) { return viewKeys(v)[0]; }

    /**
     * View の alpha / translationY / scale をまとめてバネで動かす。
     * delayMs はスタッガー用。alpha は跳ねても 0..1 に丸める。
     */
    static void viewIn(View view, long delayMs, float response, float damping) {
        Object[] keys = viewKeys(view);
        animateDelayed(keys[0], view.getAlpha(), 1f, response, damping, delayMs,
                val -> view.setAlpha(Math.max(0f, Math.min(1f, val))), null);
        animateDelayed(keys[1], view.getTranslationY(), 0f,
                response, damping, delayMs, view::setTranslationY, null);
        animateDelayed(keys[2], view.getScaleX(), 1f,
                response, damping, delayMs,
                val -> { view.setScaleX(val); view.setScaleY(val); }, null);
    }

    private static void ensureRunning() {
        if (!running) {
            running = true;
            lastFrameNs = 0L;
            Choreographer.getInstance().postFrameCallback(FRAME);
        }
    }

    private static void step(long frameTimeNs) {
        if (ENTRIES.isEmpty()) { running = false; return; }
        double dt = lastFrameNs == 0L ? 1.0 / 60.0
                : (frameTimeNs - lastFrameNs) / 1e9;
        lastFrameNs = frameTimeNs;
        // フレーム落ち・復帰直後でも暴れないよう上限を付ける
        dt = Math.min(dt, 1.0 / 30.0);
        long nowNs = System.nanoTime();
        Iterator<Map.Entry<Object, Entry>> it = ENTRIES.entrySet().iterator();
        while (it.hasNext()) {
            Entry e = it.next().getValue();
            if (e.delayUntilNs > nowNs) continue;
            // サブステップ積分（半陰的オイラー）で安定させる
            int sub = Math.max(1, (int) Math.ceil(dt / (1.0 / 240.0)));
            double h = dt / sub;
            for (int i = 0; i < sub; i++) {
                double a = -e.omega * e.omega * (e.x - e.target)
                        - 2.0 * e.zeta * e.omega * e.v;
                e.v += (float) (a * h);
                e.x += (float) (e.v * h);
            }
            if (e.setter != null) e.setter.set(e.x);
            // 十分近づいて速度も落ちたら目標値で確定して終了
            // 収束判定は少し緩め、見えない尻尾の再描画を早めに止める
            if (Math.abs(e.x - e.target) < 0.0012f && Math.abs(e.v) < 0.012f) {
                e.x = e.target;
                if (e.setter != null) e.setter.set(e.x);
                Runnable end = e.onEnd;
                it.remove();
                if (end != null) end.run();
            }
        }
        if (ENTRIES.isEmpty()) {
            running = false;
        } else {
            Choreographer.getInstance().postFrameCallback(FRAME);
        }
    }
}
