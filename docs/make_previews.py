#!/usr/bin/env python3
"""README用プレビュー画像（イメージ）生成。実機スクリーンショットではない。"""
from PIL import Image, ImageDraw, ImageFont
import math

FONT = "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"
FONTB = "/usr/share/fonts/opentype/noto/NotoSerifCJK-Bold.ttc"

def font(size, bold=False):
    return ImageFont.truetype(FONTB if bold else FONT, size)

def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))

def gradient(w, h, top, bottom):
    img = Image.new("RGB", (w, h))
    d = ImageDraw.Draw(img)
    for y in range(h):
        for x in range(0, w, 4):
            t = (x / w * 0.4 + y / h * 0.6)
            d.rectangle([x, y, x + 4, y + 1], fill=lerp(top, bottom, t))
    return img

def rounded_mask(w, h, r):
    m = Image.new("L", (w, h), 0)
    d = ImageDraw.Draw(m)
    d.rounded_rectangle([0, 0, w - 1, h - 1], r, fill=255)
    return m

THEMES = [
    ("preview-midnight.png", "ミッドナイト", (139, 157, 255), (20, 27, 61), (5, 6, 15), (94, 234, 212)),
    ("preview-sakura.png", "さくら", (255, 143, 179), (51, 16, 31), (13, 5, 9), (255, 209, 220)),
    ("preview-neon.png", "ネオン", (0, 229, 199), (3, 33, 31), (0, 0, 0), (255, 79, 216)),
]

W, H = 720, 748
for fname, name, accent, top, bottom, secondary in THEMES:
    screen = gradient(W, H, top, bottom)
    d = ImageDraw.Draw(screen, "RGBA")
    pad = 28
    cam = 108  # 右下カメラ部を避ける余白
    # 時計＋歯車
    d.text((pad, 18), "23:04", font=font(34, True), fill=(255, 255, 255))
    d.rounded_rectangle([W - pad - 116, 14, W - pad, 82], 34, fill=(255, 255, 255, 38))
    d.text((W - pad - 58, 48), "設定", font=font(30), fill=(255, 255, 255), anchor="mm")
    # アート
    ax0, ay0, ax1, ay1 = pad, 84, W - pad, 392
    art = gradient(ax1 - ax0, ay1 - ay0,
                   tuple(min(255, c + 40) for c in secondary),
                   tuple(max(0, c - 30) for c in accent))
    screen.paste(art, (ax0, ay0), rounded_mask(ax1 - ax0, ay1 - ay0, 44))
    d = ImageDraw.Draw(screen, "RGBA")
    d.text(((ax0 + ax1) / 2, (ay0 + ay1) / 2), "♪", font=font(150),
           fill=(255, 255, 255, 200), anchor="mm")
    # 曲名・アーティスト
    d.text((W / 2, 428), "夜明けのメロディ", font=font(42, True),
           fill=(255, 255, 255), anchor="mm")
    d.text((W / 2, 472), "サンプル・アーティスト", font=font(27),
           fill=(255, 255, 255, 180), anchor="mm")
    # 進行バー
    sy = 512
    d.rounded_rectangle([pad + 8, sy, W - pad - 8, sy + 8], 4, fill=(255, 255, 255, 64))
    px = pad + 8 + (W - pad * 2 - 16) * 0.42
    d.rounded_rectangle([pad + 8, sy, px, sy + 8], 4, fill=accent)
    d.ellipse([px - 11, sy - 7, px + 11, sy + 15], fill=accent)
    d.text((pad + 8, sy + 22), "1:23", font=font(23), fill=(255, 255, 255, 160))
    d.text((W - pad - 8, sy + 22), "3:45", font=font(23),
           fill=(255, 255, 255, 160), anchor="ra")
    # トランスポート（右下カメラを避けて左寄せ）
    cy = 616
    usable = W - pad - cam
    centers = [pad + usable * 0.17, pad + usable * 0.50, pad + usable * 0.83]
    radii = [56, 72, 56]
    for i, (cx, r) in enumerate(zip(centers, radii)):
        if i == 1:
            d.ellipse([cx - r - 8, cy - r - 8, cx + r + 8, cy + r + 8],
                      fill=accent + (70,))
            d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=accent)
            icon = (17, 17, 17)
            d.rounded_rectangle([cx - 26, cy - 34, cx - 8, cy + 34], 7, fill=icon)
            d.rounded_rectangle([cx + 8, cy - 34, cx + 26, cy + 34], 7, fill=icon)
        else:
            d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(255, 255, 255, 38),
                      outline=(255, 255, 255, 51), width=2)
            s = 30
            if i == 0:
                d.rounded_rectangle([cx - s - 4, cy - s, cx - s + 8, cy + s], 5,
                                    fill=(255, 255, 255))
                d.polygon([(cx - 24, cy), (cx + 16, cy - s), (cx + 16, cy + s)],
                          fill=(255, 255, 255))
            else:
                d.rounded_rectangle([cx + s - 8, cy - s, cx + s + 4, cy + s], 5,
                                    fill=(255, 255, 255))
                d.polygon([(cx + 24, cy), (cx - 16, cy - s), (cx - 16, cy + s)],
                          fill=(255, 255, 255))
    # 音量ピル
    vy = 700
    for x0, x1, label in [(pad, pad + 190, "−"), (pad + 330, pad + 520, "＋")]:
        d.rounded_rectangle([x0, vy - 24, x1, vy + 24], 24, fill=(255, 255, 255, 38))
        d.text(((x0 + x1) / 2, vy), label, font=font(36), fill=(255, 255, 255),
               anchor="mm")
    d.text((pad + 260, vy), "音量 50%", font=font(25), fill=(255, 255, 255, 210),
           anchor="mm")

    # デバイス外形（角丸＋右下カメラ）
    canvas = Image.new("RGBA", (W + 80, H + 130), (0, 0, 0, 0))
    mask = rounded_mask(W, H, 72)
    md = ImageDraw.Draw(mask)
    # 右下カメラ部の切り欠き
    md.ellipse([W - 150, H - 150, W + 60, H + 60], fill=0)
    canvas.paste(screen, (40, 30), mask)
    cd = ImageDraw.Draw(canvas)
    cd.rounded_rectangle([38, 28, 40 + W + 2, 30 + H + 2], 74,
                         outline=(90, 90, 100, 255), width=3)
    for cx, cy in [(W - 62, H - 128), (W - 62, H - 34)]:
        cd.ellipse([40 + cx - 40, 30 + cy - 40, 40 + cx + 40, 30 + cy + 40],
                   fill=(18, 18, 22, 255), outline=(120, 120, 135, 255), width=3)
        cd.ellipse([40 + cx - 16, 30 + cy - 16, 40 + cx + 16, 30 + cy + 16],
                   fill=(40, 55, 90, 255))
    cd.text(((W + 80) / 2, H + 82), f"テーマ「{name}」（イメージ画像）",
            font=font(28), fill=(150, 150, 160, 255), anchor="mm")
    canvas.save(fname)
    print(fname)
