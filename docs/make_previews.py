#!/usr/bin/env python3
"""README用プレビュー画像（イメージ）生成。実機スクリーンショットではない。"""
from PIL import Image, ImageDraw, ImageFont
import math
import random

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

def glass_circle(d, cx, cy, r, accent=None):
    """ガラス風ボタン（イメージ）: 半透明＋上部ハイライト＋色収差っぽい縁。"""
    # 色収差の縁
    d.ellipse([cx-r-2, cy-r-2, cx+r-2, cy+r-2], outline=(127,231,255,110), width=2)
    d.ellipse([cx-r+2, cy-r+2, cx+r+2, cy+r+2], outline=(255,143,216,90), width=2)
    fill = (accent+(120,)) if accent else (255,255,255,52)
    d.ellipse([cx-r, cy-r, cx+r, cy+r], fill=fill, outline=(255,255,255,170), width=2)
    # 鏡面ハイライト（上部）
    d.ellipse([cx-r*0.72, cy-r*0.92, cx+r*0.55, cy-r*0.18], fill=(255,255,255,64))
    # 下辺の内側シャドウ
    d.arc([cx-r+3, cy-r+3, cx+r-3, cy+r-3], start=25, end=155, fill=(0,0,0,90), width=5)

def glass_pill(d, box, rad):
    x0,y0,x1,y1 = box
    d.rounded_rectangle([x0-2,y0-2,x1-2,y1-2], rad, outline=(127,231,255,100), width=2)
    d.rounded_rectangle([x0+2,y0+2,x1+2,y1+2], rad, outline=(255,143,216,80), width=2)
    d.rounded_rectangle(box, rad, fill=(255,255,255,52), outline=(255,255,255,170), width=2)
    d.rounded_rectangle([x0+6,y0+4,x1-6,y0+(y1-y0)*0.45], rad, fill=(255,255,255,56))

THEMES = [
    ("preview-midnight.png", "ミッドナイト", (139, 157, 255), (20, 27, 61), (5, 6, 15), (94, 234, 212)),
    ("preview-sakura.png", "さくら", (255, 143, 179), (51, 16, 31), (13, 5, 9), (255, 209, 220)),
    ("preview-neon.png", "ネオン", (0, 229, 199), (3, 33, 31), (0, 0, 0), (255, 79, 216)),
]

W, H = 720, 748
for fname, name, accent, top, bottom, secondary in THEMES:
    # ジャケット全面（イメージ用のグラデーション＋大きな音符）
    screen = gradient(W, H, tuple(min(255, c + 60) for c in secondary),
                      tuple(max(0, c - 20) for c in accent))
    d = ImageDraw.Draw(screen, "RGBA")
    d.ellipse([W*0.18, H*0.06, W*0.82, H*0.06 + W*0.64], fill=(255,255,255,36))
    d.text((W/2, H*0.30), "♪", font=font(300), fill=(255,255,255,215), anchor="mm")
    # スクリム（下部ほど濃く）
    scrim = Image.new("RGBA", (W, H), (0,0,0,0))
    sd = ImageDraw.Draw(scrim)
    for y in range(H):
        t = y / H
        a = int(40 + 190 * max(0.0, (t - 0.35) / 0.65) ** 1.4)
        sd.line([(0, y), (W, y)], fill=(0, 0, 0, a))
    screen = Image.alpha_composite(screen.convert("RGBA"), scrim).convert("RGB")
    d = ImageDraw.Draw(screen, "RGBA")
    pad = 28
    cam = 108  # 右下カメラ部を避ける余白
    # 上段: ソース名＋時計＋設定
    d.text((pad, 30), "Spotify", font=font(27), fill=(255,255,255,210))
    d.text((W/2, 30), "23:04", font=font(30, True), fill=(255,255,255), anchor="ma")
    glass_pill(d, [W - pad - 104, 16, W - pad, 74], 29)
    d.text((W - pad - 52, 45), "設定", font=font(27), fill=(255,255,255), anchor="mm")
    # 曲名・アーティスト
    d.text((W/2, 424), "夜明けのメロディ", font=font(48, True),
           fill=(255,255,255), anchor="mm")
    d.text((W/2, 470), "サンプル・アーティスト", font=font(28),
           fill=(255,255,255,220), anchor="mm")
    # オーディオビジュアライザー（周波数バー、イメージ）
    vy2 = 516
    rnd2 = random.Random(7)
    for i in range(28):
        f = i / 27
        bh = max(6, (0.25 + 0.75 * abs(math.sin(i * 1.7)) * rnd2.uniform(0.4, 1.0))
                 * (1 - f * 0.45) * 44)
        cx = (pad + 8) + (W - 2 * pad - 16) * (i + 0.5) / 28
        d.rounded_rectangle([cx - 4, vy2 - bh, cx + 4, vy2], 4,
                            fill=accent + (225,))
    d.rounded_rectangle([pad + 8, vy2 - 1, W - pad - 8, vy2 + 1], 1,
                        fill=(255, 255, 255, 46))
    # 進行バー（ウェーブ: 縦棒の波形＋光るつまみ）
    sy = 548
    x0, x1 = pad + 8, W - pad - 8
    px = x0 + (x1 - x0) * 0.42
    rnd = random.Random(42)
    bars = 56
    raw = [rnd.random() for _ in range(bars)]
    for _ in range(2):
        raw = [(raw[max(0, i-1)] + raw[i]*2 + raw[min(bars-1, i+1)]) / 4
               for i in range(bars)]
    for i in range(bars):
        t = i / (bars - 1)
        env = 0.55 + 0.45 * math.sin(math.pi * t)
        bh = max(7, (0.18 + 0.82 * raw[i]) * env * 52)
        cx = x0 + (x1 - x0) * (i + 0.5) / bars
        col = accent if cx <= px else (255, 255, 255, 90)
        d.rounded_rectangle([cx-3, sy-bh/2, cx+3, sy+bh/2], 3, fill=col)
    d.ellipse([px-20, sy-20, px+20, sy+20], fill=accent+(110,))
    d.ellipse([px-13, sy-13, px+13, sy+13], fill=accent)
    d.ellipse([px-5, sy-5, px+5, sy+5], fill=(255,255,255))
    d.text((x0, sy+30), "1:23", font=font(23), fill=(255,255,255,190))
    d.text((x1, sy+30), "3:45", font=font(23), fill=(255,255,255,190), anchor="ra")
    # コントロール5つ: シャッフル 前へ 再生 次へ ＋
    cy = 632
    usable = W - pad - cam
    centers = [pad + usable*f for f in (0.10, 0.30, 0.52, 0.74, 0.92)]
    radii = [40, 50, 64, 50, 40]
    # 再生ボタンのグロー（ビジュアライザー連動、イメージ）
    pcx = centers[2]
    for gr, ga in [(118, 36), (96, 52), (78, 70)]:
        d.ellipse([pcx-gr, cy-gr, pcx+gr, cy+gr], fill=accent+(ga,))
    for i, (cx, r) in enumerate(zip(centers, radii)):
        if i == 2:
            glass_circle(d, cx, cy, r, accent=accent)
            icon = (255,255,255)
            d.rounded_rectangle([cx-23, cy-30, cx-7, cy+30], 6, fill=icon)
            d.rounded_rectangle([cx+7, cy-30, cx+23, cy+30], 6, fill=icon)
            continue
        glass_circle(d, cx, cy, r)
        if i == 0:  # シャッフル
            d.line([(cx-18, cy-13), (cx+8, cy+13)], fill=(255,255,255), width=6)
            d.line([(cx-18, cy+13), (cx+8, cy-13)], fill=(255,255,255), width=6)
            d.polygon([(cx+20, cy-13), (cx+4, cy-21), (cx+4, cy-5)], fill=(255,255,255))
            d.polygon([(cx+20, cy+13), (cx+4, cy+5), (cx+4, cy+21)], fill=(255,255,255))
        elif i == 4:  # ＋
            d.rounded_rectangle([cx-4, cy-17, cx+4, cy+17], 3, fill=(255,255,255))
            d.rounded_rectangle([cx-17, cy-4, cx+17, cy+4], 3, fill=(255,255,255))
        else:
            s2 = 26
            if i == 1:
                d.rounded_rectangle([cx-s2-3, cy-s2, cx-s2+7, cy+s2], 4, fill=(255,255,255))
                d.polygon([(cx-20, cy), (cx+14, cy-s2), (cx+14, cy+s2)], fill=(255,255,255))
            else:
                d.rounded_rectangle([cx+s2-7, cy-s2, cx+s2+3, cy+s2], 4, fill=(255,255,255))
                d.polygon([(cx+20, cy), (cx-14, cy-s2), (cx-14, cy+s2)], fill=(255,255,255))
    # 音量（コンパクト）
    vy = 712
    for x0, x1, label in [(pad, pad+170, "−"), (pad+300, pad+470, "＋")]:
        glass_pill(d, [x0, vy-20, x1, vy+20], 20)
        d.text(((x0+x1)/2, vy), label, font=font(32), fill=(255,255,255), anchor="mm")
    d.text((pad+235, vy), "音量 50%", font=font(24), fill=(255,255,255,215), anchor="mm")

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
