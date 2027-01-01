package jp.flipmusicjp.app;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

/**
 * API33+ 専用: AGSL RuntimeShader による連続屈折のリキッドガラス。
 *
 * 従来の Canvas 実装は「中心等倍＋外周6段のリング屈折」だったため、
 * リングの境界で像が段差になり、ティント・スペキュラ帯・色収差リム・
 * 5段の接触影が重なって質感が安っぽく見えた。ここでは角丸矩形の
 * 符号付き距離（SDF）の勾配から屈折量をピクセル単位で連続計算し、
 * 縁だけが滑らかに歪む本物のレンズに近い見え方にする。
 * 呼び出しは Build.VERSION.SDK_INT >= 33 のときだけ（それ未満は
 * Glass.drawLiquid の Canvas フォールバック）。
 */
final class LiquidShader {
    private LiquidShader() {}

    private static final String AGSL =
            "uniform shader content;\n"
            + "uniform float2 uCenter;\n"
            + "uniform float2 uHalf;\n"
            + "uniform float uRadius;\n"
            + "uniform float2 uArtCenter;\n"
            + "uniform float uInvCover;\n"
            + "uniform float uBevel;\n"
            + "uniform float4 uTint;\n"
            + "uniform float2 uLight;\n"
            + "uniform float uPressed;\n"
            + "float sdRoundRect(float2 p, float2 b, float r) {\n"
            + "  float2 q = abs(p) - b + r;\n"
            + "  return length(max(q, float2(0.0)))"
            + " + min(max(q.x, q.y), 0.0) - r;\n"
            + "}\n"
            + "half4 main(float2 coord) {\n"
            + "  float2 p = coord - uCenter;\n"
            + "  float d = sdRoundRect(p, uHalf, uRadius);\n"
            + "  float e = 1.0;\n"
            + "  float2 grad = float2(\n"
            + "    sdRoundRect(p + float2(e, 0.0), uHalf, uRadius)\n"
            + "      - sdRoundRect(p - float2(e, 0.0), uHalf, uRadius),\n"
            + "    sdRoundRect(p + float2(0.0, e), uHalf, uRadius)\n"
            + "      - sdRoundRect(p - float2(0.0, e), uHalf, uRadius));\n"
            + "  float2 n = grad / max(length(grad), 0.001);\n"
            + "  float t = clamp(1.0 + d / uBevel, 0.0, 1.0);\n"
            + "  float bend = pow(t, 2.4);\n"
            // 縁ほどサンプリング位置を内側へ引き、像を圧縮して見せる
            + "  float2 sampleP = p * (1.0 - 0.025 * (1.0 - t))"
            + " - n * (uBevel * 0.46 * bend);\n"
            + "  float2 art = uArtCenter + sampleP * uInvCover;\n"
            // 色収差は縁だけ、ごく弱く
            + "  float2 ca = n * (1.1 * bend) * uInvCover;\n"
            + "  half3 col;\n"
            + "  col.r = content.eval(art + ca).r;\n"
            + "  col.g = content.eval(art).g;\n"
            + "  col.b = content.eval(art - ca).b;\n"
            // 彩度は背景と揃える（ガラスだけ浮かせない）
            + "  half gray = dot(col, half3(0.299, 0.587, 0.114));\n"
            + "  col = mix(half3(gray), col, 1.04);\n"
            + "  col *= half(0.90);\n"
            + "  col = mix(col, half3(uTint.rgb), half(uTint.a));\n"
            // 縁のベベルだけに方向性スペキュラ（反対側は内側シャドウ）
            + "  float band = exp(-abs(d + 1.0) / 1.5);\n"
            + "  float facing = clamp(dot(n, normalize(uLight)), 0.0, 1.0);\n"
            + "  float away = clamp(dot(n, -normalize(uLight)), 0.0, 1.0);\n"
            + "  col += half3(band * pow(facing, 2.0) * 1.05);\n"
            + "  float rim = exp(-abs(d + 0.6) / 0.7);\n"
            + "  col += half3(rim * (0.25 + 0.75 * facing) * 0.55);\n"
            + "  col *= half(1.0 - band * pow(away, 2.0) * 0.30);\n"
            // 上面の弱い艶と押下時の明るさ
            + "  float sheen = clamp(0.5 - p.y / max(uHalf.y * 2.0, 1.0),"
            + " 0.0, 1.0);\n"
            + "  col += half3(sheen * sheen * 0.02 + uPressed * 0.03);\n"
            + "  return half4(col, 1.0);\n"
            + "}\n";

    private static RuntimeShader shader;
    private static BitmapShader artShader;
    private static Bitmap artShaderSource;
    private static final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final int[] loc = new int[2];

    static boolean available() {
        return Build.VERSION.SDK_INT >= 33;
    }

    /**
     * シェーダーでガラス面を描く。描けたら true（影は呼び出し側）。
     * tint: 混ぜる色（ARGB、アルファが混合率）。
     */
    static boolean draw(Canvas canvas, View host, RectF b, float radius,
                        GlassBackdrop bd, int tint, boolean pressed,
                        float pressFx, float pressFy, float dp) {
        if (!available() || bd == null || bd.blurredArt == null
                || bd.blurredArt.isRecycled()) {
            return false;
        }
        try {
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
            float scx = btnCx / cover - (winW / cover - art.getWidth()) / 2f;
            float scy = btnCy / cover - (winH / cover - art.getHeight()) / 2f;

            if (shader == null) shader = new RuntimeShader(AGSL);
            if (artShaderSource != art) {
                artShader = new BitmapShader(art, Shader.TileMode.CLAMP,
                        Shader.TileMode.CLAMP);
                artShaderSource = art;
            }
            shader.setInputShader("content", artShader);
            shader.setFloatUniform("uCenter", b.centerX(), b.centerY());
            shader.setFloatUniform("uHalf", b.width() / 2f, b.height() / 2f);
            shader.setFloatUniform("uRadius",
                    Math.min(radius, Math.min(b.width(), b.height()) / 2f));
            shader.setFloatUniform("uArtCenter", scx, scy);
            shader.setFloatUniform("uInvCover", 1f / cover);
            float bevel = Math.max(6f * dp,
                    Math.min(b.width(), b.height()) * 0.22f);
            shader.setFloatUniform("uBevel", bevel);
            shader.setFloatUniform("uTint",
                    Color.red(tint) / 255f, Color.green(tint) / 255f,
                    Color.blue(tint) / 255f, Color.alpha(tint) / 255f);
            float lx = -0.55f + Glass.tiltX * 0.35f
                    + (pressed ? (pressFx - 0.5f) * 0.8f : 0f);
            float ly = -0.83f + Glass.tiltY * 0.3f
                    + (pressed ? (pressFy - 0.5f) * 0.8f : 0f);
            shader.setFloatUniform("uLight", lx, ly);
            shader.setFloatUniform("uPressed", pressed ? 1f : 0f);
            paint.setShader(shader);
            Path path = Glass.shapePath(b, radius);
            canvas.drawPath(path, paint);
            paint.setShader(null);
            return true;
        } catch (Exception e) {
            // シェーダーが使えない端末では Canvas フォールバックへ
            shader = null;
            return false;
        }
    }
}
