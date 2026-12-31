#!/usr/bin/env python3
"""أيقونة الأميري نكسورا: أسود زجاجي، مثلث تشغيل أبيض مفرّغ، صفر هوامش."""
import base64
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
S = 1024


def font(size):
    for p in ("/usr/share/fonts/truetype/noto/NotoKufiArabic-Bold.ttf",
              "/usr/share/fonts/truetype/noto/NotoSansArabic-Bold.ttf",
              "/usr/share/fonts/truetype/noto/NotoNaskhArabic-Bold.ttf"):
        if os.path.exists(p):
            return ImageFont.truetype(p, size)
    return ImageFont.load_default()


def main():
    im = Image.new("RGB", (S, S), (5, 5, 7))
    d = ImageDraw.Draw(im, "RGBA")
    # تدرّج قطري خفيف يعطي لمعة الزجاج
    for y in range(S):
        v = int(26 * (1 - y / S) + 4)
        d.line([(0, y), (S, y)], fill=(v, v, v + 3, 255))
    # لمعة علوية منحنية
    gloss = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    gd = ImageDraw.Draw(gloss)
    gd.ellipse([-S * 0.25, -S * 0.62, S * 1.25, S * 0.28], fill=(255, 255, 255, 42))
    gloss = gloss.filter(ImageFilter.GaussianBlur(38))
    im = Image.alpha_composite(im.convert("RGBA"), gloss)
    d = ImageDraw.Draw(im, "RGBA")
    # خط لمعة سفلي رفيع
    d.arc([-S * 0.35, S * 0.55, S * 1.35, S * 1.45], start=18, end=162,
          fill=(255, 255, 255, 90), width=5)

    # مثلث تشغيل مفرّغ أبيض داخل المنطقة الآمنة للأقنعة
    cx, cy = S // 2, int(S * 0.44)
    w, h = int(S * 0.34), int(S * 0.40)
    pts = [(cx - w // 2, cy - h // 2), (cx - w // 2, cy + h // 2), (cx + w // 2 + 30, cy)]
    d.line(pts + [pts[0]], fill=(255, 255, 255, 255), width=26, joint="curve")
    for x, y in pts:
        d.ellipse([x - 13, y - 13, x + 13, y + 13], fill=(255, 255, 255, 255))

    # الاسم أبيض داخل المنطقة الآمنة
    text = "الأميري نكسورا"
    size = 118
    f = font(size)
    while d.textlength(text, font=f) > S * 0.62 and size > 40:
        size -= 4
        f = font(size)
    tw = d.textlength(text, font=f)
    d.text(((S - tw) / 2, S * 0.715), text, font=f, fill=(255, 255, 255, 255))

    im = im.convert("RGB")
    out = os.path.join(ROOT, "icon.png")
    im.save(out, optimize=True)
    assets = os.path.join(ROOT, "app", "src", "main", "assets")
    im.save(os.path.join(assets, "icon-512.png"), optimize=True)
    small = im.resize((192, 192), Image.LANCZOS)
    small.save(os.path.join(assets, "icon-192.png"), optimize=True)
    res = os.path.join(ROOT, "app", "src", "main", "res", "mipmap-xxxhdpi")
    os.makedirs(res, exist_ok=True)
    small.save(os.path.join(res, "ic_launcher.png"), optimize=True)
    with open(out, "rb") as fh:
        b64 = base64.b64encode(fh.read()).decode()
    with open(os.path.join(ROOT, "tools", "icon.b64"), "w") as fh:
        for i in range(0, len(b64), 100):
            fh.write(b64[i:i + 100] + "\n")
    print("icon", out, os.path.getsize(out), "bytes, font size", size)


if __name__ == "__main__":
    main()
