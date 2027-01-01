package jp.flipmusicjp.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;

/** テーマ・アクセントカラー・描画ヘルパー（ライブラリ不使用）。 */
final class Appearance {
    private Appearance() {}

    static final class Theme {
        final String name;
        final int accent, bgTop, bgBottom, secondary;
        Theme(String name, int accent, int bgTop, int bgBottom, int secondary) {
            this.name = name; this.accent = accent;
            this.bgTop = bgTop; this.bgBottom = bgBottom; this.secondary = secondary;
        }
    }

    static final Theme[] THEMES = {
            new Theme("ミッドナイト", 0xFF8B9DFF, 0xFF141B3D, 0xFF05060F, 0xFF5EEAD4),
            new Theme("ネオン",       0xFF00E5C7, 0xFF03211F, 0xFF000000, 0xFFFF4FD8),
            new Theme("さくら",       0xFFFF8FB3, 0xFF33101F, 0xFF0D0509, 0xFFFFD1DC),
            new Theme("オーシャン",   0xFF38BDF8, 0xFF06304A, 0xFF020B14, 0xFF7DD3FC),
            new Theme("モノクロ",     0xFFFFFFFF, 0xFF232323, 0xFF000000, 0xFF9E9E9E),
            new Theme("サンセット",   0xFFFF9E57, 0xFF3D1608, 0xFF120602, 0xFFFFC46B),
            new Theme("フォレスト",   0xFF6EE7A0, 0xFF0A2E1B, 0xFF020D06, 0xFFA7F3C9),
            new Theme("ハイコントラスト", 0xFFFFD600, 0xFF000000, 0xFF000000, 0xFFFFFFFF),
    };

    static final int[] ACCENTS = {
            0xFF8B9DFF, 0xFF00E5C7, 0xFFFF8FB3, 0xFF38BDF8,
            0xFFFFB84D, 0xFFB388FF, 0xFF7CFC9A, 0xFFFFFFFF,
    };
    static final String[] ACCENT_NAMES = {
            "インディゴ", "ミント", "ピンク", "スカイ",
            "アンバー", "パープル", "グリーン", "ホワイト",
    };

    static Theme theme(Context c) {
        int i = Prefs.theme(c);
        if (i < 0 || i >= THEMES.length) i = 0;
        return THEMES[i];
    }

    /** アクセント色（-1 = テーマ既定）。 */
    static int accent(Context c) {
        int i = Prefs.accent(c);
        if (i >= 0 && i < ACCENTS.length) return ACCENTS[i];
        return theme(c).accent;
    }

    /**
     * ジャケットからアクセント色を抽出する。24px程度に縮小してから
     * 色相ヒストグラム（彩度で重み付け）で代表色相を選び、暗い背景の上で
     * 読める明度・彩度に正規化する。無彩色に近いジャケットや失敗時は
     * 0を返し、呼び出し側で手動アクセントにフォールバックする。
     */
    static int extractAccent(Bitmap art) {
        if (art == null || art.isRecycled()) return 0;
        try {
            int sw = 24;
            int sh = Math.max(1, Math.round(24f * art.getHeight() / art.getWidth()));
            Bitmap tiny = Bitmap.createScaledBitmap(art, sw, sh, true);
            float[] bins = new float[36];
            float[] hsv = new float[3];
            float totalW = 0f;
            for (int y = 0; y < sh; y++) {
                for (int x = 0; x < sw; x++) {
                    int px = tiny.getPixel(x, y);
                    if (Color.alpha(px) < 200) continue;
                    Color.colorToHSV(px, hsv);
                    float sat = hsv[1], val = hsv[2];
                    // 肌色・茶・グレーが代表にならないよう低彩度と極端な明暗を捨てる
                    if (sat < 0.28f || val < 0.12f || val > 0.97f) continue;
                    float w = sat * sat * (0.35f + 0.65f * val);
                    int bin = Math.min(35, (int) (hsv[0] / 10f));
                    bins[bin] += w;
                    totalW += w;
                }
            }
            if (totalW < 1.2f) return 0; // 色味が薄いジャケットはフォールバック
            int best = 0;
            for (int i = 1; i < 36; i++) if (bins[i] > bins[best]) best = i;
            // 隣接ビンも含めて色相の重心を取る（境界で色が跳ねないように）
            double sx = 0, sy = 0;
            for (int d = -1; d <= 1; d++) {
                int i = (best + d + 36) % 36;
                double ang = Math.toRadians(i * 10 + 5);
                sx += Math.cos(ang) * bins[i];
                sy += Math.sin(ang) * bins[i];
            }
            float hue = (float) Math.toDegrees(Math.atan2(sy, sx));
            if (hue < 0) hue += 360f;
            // 暗背景で映える彩度・明度に正規化（白文字とも競合しない範囲）
            return Color.HSVToColor(new float[]{hue, 0.62f, 0.96f});
        } catch (Exception e) {
            return 0;
        }
    }

    /** 2色を混ぜる（f=0でa、1でb）。 */
    static int mix(int a, int b, float f) {
        f = Math.max(0f, Math.min(1f, f));
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * f);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * f);
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f);
        return Color.rgb(r, g, bl);
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** 明るい色の上に置く文字色。 */
    static int onColor(int color) {
        double lum = (0.299 * Color.red(color) + 0.587 * Color.green(color)
                + 0.114 * Color.blue(color)) / 255.0;
        return lum > 0.62 ? 0xFF111111 : Color.WHITE;
    }

    /**
     * 白文字が読める濃さまで色を落とす。明るいアクセント（黄・白・
     * シアン等）で黒文字が沈んで見えづらいという実機フィードバック
     * への対応で、選択中チップ等はこの色＋白文字で統一する。
     */
    static int darkenForWhite(int color) {
        int c = color;
        for (int i = 0; i < 8; i++) {
            double lum = (0.299 * Color.red(c) + 0.587 * Color.green(c)
                    + 0.114 * Color.blue(c)) / 255.0;
            if (lum <= 0.40) break;
            c = mix(c, 0xFF000000, 0.22f);
        }
        return c;
    }

    static int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    static GradientDrawable gradient(int top, int bottom, float radiusPx) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{top, bottom});
        g.setCornerRadius(radiusPx);
        return g;
    }

    static GradientDrawable rounded(int fill, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        return g;
    }

    static GradientDrawable roundedStroke(int fill, float radiusPx, int strokePx, int stroke) {
        GradientDrawable g = rounded(fill, radiusPx);
        g.setStroke(strokePx, stroke);
        return g;
    }

    static GradientDrawable oval(int fill, int strokePx, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        if (strokePx > 0) g.setStroke(strokePx, stroke);
        return g;
    }
}
