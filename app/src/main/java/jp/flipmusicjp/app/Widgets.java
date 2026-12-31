package jp.flipmusicjp.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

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
        this.accent = accent;
        this.shape = shape;
        this.primary = primary;
        invalidate();
    }

    void setPlaying(boolean playing) {
        if (this.playing != playing) {
            this.playing = playing;
            setContentDescription(playing ? "一時停止" : "再生");
            invalidate();
        }
    }

    boolean isPlaying() { return playing; }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                animate().scaleX(0.92f).scaleY(0.92f).setDuration(70).start();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                animate().scaleX(1f).scaleY(1f).setDuration(120).start();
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

        // 背景
        paint.setStyle(Paint.Style.FILL);
        if (primary) {
            // アクセントのグロー
            paint.setColor(Appearance.withAlpha(accent, 70));
            drawShape(canvas, cx, cy, r + Appearance.dp(getContext(), 4));
            paint.setColor(accent);
        } else if (active) {
            paint.setColor(Appearance.withAlpha(accent, 90));
        } else {
            paint.setColor(0x26FFFFFF);
        }
        drawShape(canvas, cx, cy, r);
        if (!primary) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Appearance.dp(getContext(), 1));
            paint.setColor(0x33FFFFFF);
            drawShape(canvas, cx, cy, r - 0.5f);
            paint.setStyle(Paint.Style.FILL);
        }

        int iconColor = primary ? Appearance.onColor(accent)
                : (active ? accent : Color.WHITE);
        paint.setColor(iconColor);
        float s = r * (type >= 3 ? 0.44f : 0.52f); // アイコンの半サイズ
        Path p = new Path();
        if (type == 4) {
            // ＋
            float bw = s * 0.34f;
            canvas.drawRoundRect(new RectF(cx - bw / 2f, cy - s, cx + bw / 2f, cy + s),
                    bw * 0.4f, bw * 0.4f, paint);
            canvas.drawRoundRect(new RectF(cx - s, cy - bw / 2f, cx + s, cy + bw / 2f),
                    bw * 0.4f, bw * 0.4f, paint);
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
            return;
        }
        if (type == 1) {
            if (playing) {
                float bw = s * 0.42f, gap = s * 0.34f;
                canvas.drawRoundRect(new RectF(cx - gap - bw, cy - s, cx - gap, cy + s),
                        bw * 0.35f, bw * 0.35f, paint);
                canvas.drawRoundRect(new RectF(cx + gap, cy - s, cx + gap + bw, cy + s),
                        bw * 0.35f, bw * 0.35f, paint);
            } else {
                p.moveTo(cx - s * 0.62f, cy - s);
                p.lineTo(cx + s * 0.95f, cy);
                p.lineTo(cx - s * 0.62f, cy + s);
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
