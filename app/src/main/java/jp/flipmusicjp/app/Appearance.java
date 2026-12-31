package jp.flipmusicjp.app;

import android.content.Context;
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

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** 明るい色の上に置く文字色。 */
    static int onColor(int color) {
        double lum = (0.299 * Color.red(color) + 0.587 * Color.green(color)
                + 0.114 * Color.blue(color)) / 255.0;
        return lum > 0.62 ? 0xFF111111 : Color.WHITE;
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
