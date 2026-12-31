#!/usr/bin/env python3
"""BiliFlow 启动图标生成器（Pillow）。

风格：参考 B 站白色版图标——纯白圆角底、极浅灰小电视底纹（天线 / 圆角外框 / 眼睛 / 微笑），
B 站粉（#FB7299）粗体字标 "BiliFlow" 作为软件名横跨电视中央。输出：
  - 各密度 mipmap/ic_launcher.png（圆角方形白底）
  - 各密度 mipmap/ic_launcher_round.png（圆形白底）
  - 各密度 mipmap/ic_launcher_foreground.png（自适应图标前景，透明底）
  - tools/icon_preview.png（1080 主图，供文档 / 预览使用）

运行：C:/Python314/python.exe tools/generate_launcher_icon.py
"""
from __future__ import annotations

from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app/src/main/res"

# 2x 超采样画布，输出时缩小一半得到平滑边缘
S = 2160
OUT = 1080

WHITE = (255, 255, 255, 255)
GRAY = (233, 233, 236, 255)      # 极浅灰小电视底纹（参考官方白色版图标）
PINK = (251, 114, 153, 255)      # B 站粉 #FB7299

FONT_CANDIDATES = [
    "C:/Windows/Fonts/seguibl.ttf",
    "C:/Windows/Fonts/segoeuib.ttf",
    "C:/Windows/Fonts/arialbd.ttf",
]

DENSITIES = {
    "mipmap-mdpi": (1.0, 48, 108),
    "mipmap-hdpi": (1.5, 72, 162),
    "mipmap-xhdpi": (2.0, 96, 216),
    "mipmap-xxhdpi": (3.0, 144, 324),
    "mipmap-xxxhdpi": (4.0, 192, 432),
}


def load_font(size: int) -> ImageFont.FreeTypeFont:
    for path in FONT_CANDIDATES:
        if Path(path).exists():
            return ImageFont.truetype(path, size)
    raise RuntimeError("未找到可用粗体字体")


def draw_tv(draw: ImageDraw.ImageDraw) -> None:
    """极浅灰小电视底纹：天线 + 圆角外框 + 眼睛 + 微笑，居中铺在字标后方。坐标基于 2160 画布。"""
    stroke = 62

    def thick_line(p0, p1, width=stroke):
        draw.line([p0, p1], fill=GRAY, width=width)
        r = width / 2
        for x, y in (p0, p1):
            draw.ellipse([x - r, y - r, x + r, y + r], fill=GRAY)

    # 天线（V 字）
    thick_line((810, 560), (640, 380))
    thick_line((1350, 560), (1520, 380))

    # 圆角外框
    draw.rounded_rectangle([430, 520, 1730, 1500], radius=180, outline=GRAY, width=stroke)

    # 眼睛
    eye_r = 54
    for cx in (800, 1360):
        draw.ellipse([cx - eye_r, 930 - eye_r, cx + eye_r, 930 + eye_r], fill=GRAY)

    # 微笑（弧线）
    draw.arc([880, 1010, 1280, 1310], start=20, end=160, fill=GRAY, width=stroke)


def draw_wordmark(draw: ImageDraw.ImageDraw) -> None:
    """B 站粉粗体字标：软件名 BiliFlow 横跨电视中央（参考官方白色版 bilibili 字标布局）。"""
    text = "BiliFlow"
    # 先按目标宽度自动挑选字号，保证字标占图标宽度约 72%
    size = 360
    font = load_font(size)
    bbox = draw.textbbox((0, 0), text, font=font)
    while bbox[2] - bbox[0] > 1560 and size > 100:
        size -= 10
        font = load_font(size)
        bbox = draw.textbbox((0, 0), text, font=font)
    w = bbox[2] - bbox[0]
    h = bbox[3] - bbox[1]
    x = (S - w) / 2 - bbox[0]
    # 垂直居中在电视外框中心（y = 1010）附近
    y = 1010 - h / 2 - bbox[1]
    draw.text((x, y), text, font=font, fill=PINK)


def build_content() -> Image.Image:
    """透明底内容层：灰色电视 + 粉色字标。"""
    layer = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    draw_tv(draw)
    draw_wordmark(draw)
    return layer


def rounded_bg(radius: int) -> Image.Image:
    bg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(bg).rounded_rectangle([0, 0, S - 1, S - 1], radius=radius, fill=WHITE)
    return bg


def circle_bg() -> Image.Image:
    bg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(bg).ellipse([0, 0, S - 1, S - 1], fill=WHITE)
    return bg


def main() -> None:
    content = build_content()

    # 完整图标：白底圆角方形 / 圆形
    master = Image.alpha_composite(rounded_bg(500), content).resize((OUT, OUT), Image.LANCZOS)
    round_master = Image.alpha_composite(circle_bg(), content).resize((OUT, OUT), Image.LANCZOS)
    master.save(ROOT / "tools/icon_preview.png")

    for folder, (_scale, icon_px, fg_px) in DENSITIES.items():
        out = RES / folder
        out.mkdir(parents=True, exist_ok=True)
        master.resize((icon_px, icon_px), Image.LANCZOS).save(out / "ic_launcher.png")
        round_master.resize((icon_px, icon_px), Image.LANCZOS).save(out / "ic_launcher_round.png")

        # 自适应图标前景：透明底，主体缩到约 70% 画布，圆形遮罩下天线与字标不被裁切
        canvas = Image.new("RGBA", (fg_px, fg_px), (0, 0, 0, 0))
        inner = int(fg_px * 0.70)
        scaled = content.resize((inner, inner), Image.LANCZOS)
        offset = (fg_px - inner) // 2
        canvas.alpha_composite(scaled, (offset, offset))
        canvas.save(out / "ic_launcher_foreground.png")
        print(f"{folder}: icon={icon_px}px foreground={fg_px}px")

    print("preview: tools/icon_preview.png")


if __name__ == "__main__":
    main()
