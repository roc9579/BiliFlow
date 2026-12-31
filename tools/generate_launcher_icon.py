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
GRAY = (236, 236, 239, 255)      # 极浅灰小电视底纹（参考官方白色版图标）
PINK = (251, 114, 153, 255)      # B 站粉 #FB7299

FONT_CANDIDATES = [
    "C:/Windows/Fonts/comicbd.ttf",   # 圆润粗体，接近 B 站手写感字标
    "C:/Windows/Fonts/seguibl.ttf",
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


# 逐字母手写感字标参数：角度、大小、垂直偏移，让字标不那么板正
LETTER_STYLE = [
    ("B", -6.0, 1.05, -10),
    ("i", 5.0, 0.96, 16),
    ("l", -3.0, 1.04, -6),
    ("i", 4.0, 0.96, 18),
    ("F", -5.0, 1.06, -8),
    ("l", 2.0, 1.02, 0),
    ("o", -3.0, 0.98, 10),
    ("w", 4.0, 1.02, -4),
]


def _render_wordmark_layer(base_size: int, tracking: int) -> Image.Image:
    """把每个字母单独绘制、轻微旋转与错位后拼成一行，返回透明底字标图层。"""
    font_cache: dict[int, ImageFont.FreeTypeFont] = {}

    def font(px: int) -> ImageFont.FreeTypeFont:
        if px not in font_cache:
            font_cache[px] = load_font(px)
        return font_cache[px]

    glyphs: list[tuple[Image.Image, int]] = []
    for ch, angle, scale, dy in LETTER_STYLE:
        f = font(int(base_size * scale))
        probe = ImageDraw.Draw(Image.new("RGBA", (10, 10)))
        bbox = probe.textbbox((0, 0), ch, font=f)
        gw = bbox[2] - bbox[0]
        gh = bbox[3] - bbox[1]
        pad = int(base_size * 0.35)
        cell = Image.new("RGBA", (gw + pad * 2, gh + pad * 2), (0, 0, 0, 0))
        cd = ImageDraw.Draw(cell)
        cd.text(
            (pad - bbox[0], pad - bbox[1]), ch, font=f, fill=PINK,
            stroke_width=max(4, int(base_size * 0.038)), stroke_fill=PINK
        )
        rotated = cell.rotate(angle, resample=Image.BICUBIC, expand=True)
        glyphs.append((rotated, dy))

    overlap = int(base_size * 0.62)
    total_w = sum(g.width for g, _ in glyphs) - overlap * (len(glyphs) - 1)
    max_h = max(g.height for g, _ in glyphs)
    layer = Image.new("RGBA", (max(total_w, 1) + 40, max_h + 80), (0, 0, 0, 0))
    x = 20
    for g, dy in glyphs:
        y = (layer.height - g.height) // 2 + dy
        layer.alpha_composite(g, (max(x, 0), max(y, 0)))
        x += g.width - overlap
    return layer


def draw_wordmark(layer: Image.Image) -> None:
    """B 站粉艺术字标：逐字母微旋转错位的 BiliFlow，横跨电视中央并整体放大。"""
    target_w = 1880
    base = 380
    word = _render_wordmark_layer(base, 0)
    # 按目标宽度自动缩放字号
    for _ in range(6):
        if word.width >= target_w:
            break
        base = int(base * target_w / max(word.width, 1))
        word = _render_wordmark_layer(base, 0)
    # 若超宽则回收一点
    while word.width > target_w and base > 120:
        base = int(base * 0.96)
        word = _render_wordmark_layer(base, 0)

    # 以图标中心（略低于电视中心，视觉更稳）为基准居中贴上字标
    cx, cy = S // 2, 1120
    ox = cx - word.width // 2
    oy = cy - word.height // 2
    layer.alpha_composite(word, (max(ox, 0), max(oy, 0)))


def build_content() -> Image.Image:
    """透明底内容层：浅灰电视底纹 + 粉色艺术字标。"""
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
