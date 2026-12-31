#!/usr/bin/env python3
"""BiliFlow 启动图标生成器（Pillow）。

风格：参考 B 站白色版图标——纯白圆角底、极浅灰小电视底纹（大圆角外框 + 短天线），
中间横跨 B 站粉（#FF6699）自绘字标「BiliFlow」（来自 docs/brand/biliflow-wordmark.svg，
由 tools/biliflow-wordmark.png 提供透明底 2048 渲染）。输出：
  - 各密度 mipmap/ic_launcher.png（圆角方形白底）
  - 各密度 mipmap/ic_launcher_round.png（圆形白底）
  - 各密度 mipmap/ic_launcher_foreground.png（自适应图标前景，透明底）
  - tools/icon_preview.png（1080 主图，供文档 / 预览使用）

运行：C:/Python314/python.exe tools/generate_launcher_icon.py
"""
from __future__ import annotations

from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app/src/main/res"

# 2x 超采样画布，输出时缩小一半得到平滑边缘
S = 2160
OUT = 1080

WHITE = (255, 255, 255, 255)
GRAY = (236, 236, 239, 255)      # 极浅灰小电视底纹（参考官方白色版图标）
WORDMARK_PNG = ROOT / "tools/biliflow-wordmark.png"   # 自绘字标透明底渲染（2048）
WORDMARK_INK_WIDTH = 1780        # 字标墨迹目标宽度（2160 画布）
WORDMARK_CENTER_Y = 1128         # 字标垂直中心（电视外框中心 1140 附近，视觉略上提）

DENSITIES = {
    "mipmap-mdpi": (1.0, 48, 108),
    "mipmap-hdpi": (1.5, 72, 162),
    "mipmap-xhdpi": (2.0, 96, 216),
    "mipmap-xxhdpi": (3.0, 144, 324),
    "mipmap-xxxhdpi": (4.0, 192, 432),
}


def draw_tv(draw: ImageDraw.ImageDraw) -> None:
    """极浅灰小电视底纹：大圆角外框 + 两根短天线（参考官方白色版图标的形态与比例）。坐标基于 2160 画布。"""
    stroke = 112

    def thick_line(p0, p1, width=stroke):
        draw.line([p0, p1], fill=GRAY, width=width)
        r = width / 2
        for x, y in (p0, p1):
            draw.ellipse([x - r, y - r, x + r, y + r], fill=GRAY)

    # 短天线：从外框顶部向外斜伸，粗圆头
    thick_line((860, 600), (690, 330))
    thick_line((1300, 600), (1470, 330))

    # 大圆角外框（圆角约为高度的 24%）
    draw.rounded_rectangle([350, 560, 1810, 1720], radius=290, outline=GRAY, width=stroke)


def draw_wordmark(layer: Image.Image) -> None:
    """自绘 B 站粉字标：从透明底渲染图裁出墨迹包围盒，按目标宽度缩放后居中贴在电视外框上。"""
    art = Image.open(WORDMARK_PNG).convert("RGBA")
    bbox = art.getchannel("A").getbbox()
    if bbox is None:
        raise RuntimeError("字标渲染图为空")
    ink = art.crop(bbox)
    w = WORDMARK_INK_WIDTH
    h = round(ink.height * w / ink.width)
    ink = ink.resize((w, h), Image.LANCZOS)
    ox = (S - w) // 2
    oy = WORDMARK_CENTER_Y - h // 2
    layer.alpha_composite(ink, (ox, oy))


def build_content() -> Image.Image:
    """透明底内容层：浅灰电视底纹 + 粉色自绘字标。"""
    layer = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    draw_tv(draw)
    draw_wordmark(layer)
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
