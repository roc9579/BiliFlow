# -*- coding: utf-8 -*-
"""生成 BiliFlow 自绘字标 SVG（Baloo 2 ExtraBold 转曲 + 三处改造）。

依赖：pip install fonttools skia-pathops；需先准备 Baloo2-ExtraBold.ttf（由 Baloo 2 可变字体
实例化 wght=800 得到，下载：https://raw.githubusercontent.com/google/fonts/main/ofl/baloo2/Baloo2%5Bwght%5D.ttf ），
并把下方 FONT 改成该文件路径；输出 final_wordmark.svg，覆盖 docs/brand/biliflow-wordmark.svg 即可。
"""
import math, re, pathops
from fontTools.ttLib import TTFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen

FONT = "Baloo2-ExtraBold.ttf"
TEXT = "BiliFlow"
PINK = "#FF6699"
BLUE = "#00AEEC"
TRACKING = -26.0        # 字距收紧（字体单位）
SLANT_DEG = 10.0        # 整体右倾 10°
SLASH_DEG = 22.0        # i 的斜杠相对竖直方向右倾 22°
SLASH_LEN = 150.0
SLASH_THICK = 46.0
TRI_RATIO = 1.30        # 播放三角 宽 = 高 × 1.30
TRI_PAD = 3.0
MARGIN = 40

f = TTFont(FONT)
cmap = f.getBestCmap()
gs = f.getGlyphSet()


def glyph_parts(ch):
    name = cmap[ord(ch)]
    p = pathops.Path()
    gs[name].draw(p.getPen())
    p.simplify()
    cs = sorted(list(p.contours), key=lambda c: abs(c.area), reverse=True)
    return cs, gs[name].width


def triangle_path(x0, y0, x1, y1, ratio=TRI_RATIO, pad=TRI_PAD):
    """顶点朝右的播放三角：左边为竖边，贴住 x0（竖干内侧），顶点在右。"""
    h = (y1 - y0) + 2 * pad
    w = h * ratio
    cy = (y0 + y1) / 2
    p = pathops.Path()
    p.moveTo(x0, y0 - pad)
    p.lineTo(x0 + w, cy)
    p.lineTo(x0, y1 + pad)
    p.close()
    return p


def capsule_path(p1, p2, r):
    x1, y1 = p1
    x2, y2 = p2
    dx, dy = x2 - x1, y2 - y1
    L = math.hypot(dx, dy)
    ux, uy = dx / L, dy / L
    nx, ny = -uy, ux
    k = 0.5522847498 * r
    p = pathops.Path()
    p.moveTo(x1 + nx * r, y1 + ny * r)
    p.lineTo(x2 + nx * r, y2 + ny * r)
    p.cubicTo(x2 + nx * r + ux * k, y2 + ny * r + uy * k,
              x2 + ux * r + nx * k, y2 + uy * r + ny * k,
              x2 + ux * r, y2 + uy * r)
    p.cubicTo(x2 + ux * r - nx * k, y2 + uy * r - ny * k,
              x2 - nx * r + ux * k, y2 - ny * r + uy * k,
              x2 - nx * r, y2 - ny * r)
    p.lineTo(x1 - nx * r, y1 - ny * r)
    p.cubicTo(x1 - nx * r - ux * k, y1 - ny * r - uy * k,
              x1 - ux * r - nx * k, y1 - uy * r - ny * k,
              x1 - ux * r, y1 - uy * r)
    p.cubicTo(x1 - ux * r + nx * k, y1 - uy * r + ny * k,
              x1 + nx * r - ux * k, y1 + ny * r - uy * k,
              x1 + nx * r, y1 + ny * r)
    p.close()
    return p


def build_modified(ch):
    cs, adv = glyph_parts(ch)
    outer, holes = cs[0], cs[1:]
    if ch == "B":
        # B 的两个圆形内孔都换成顶点朝右的播放三角，左边贴住竖干（x=235）
        res = pathops.Path(); res.addPath(outer)
        for h in holes:
            x0, y0, x1, y1 = h.bounds
            tri = triangle_path(x0, y0, x1, y1)
            res = pathops.op(res, tri, pathops.PathOp.DIFFERENCE)
        return res, adv
    if ch == "i":
        # 删掉圆点，保留竖干，顶部加两条向右倾的短斜杠 //
        res = pathops.Path(); res.addPath(outer)
        ang = math.radians(SLASH_DEG)
        dx = SLASH_LEN * math.sin(ang)
        dy = SLASH_LEN * math.cos(ang)
        r = SLASH_THICK / 2
        for cx in (74.0, 142.0):
            cap = capsule_path((cx, 528.0), (cx + dx, 528.0 + dy), r)
            res = pathops.op(res, cap, pathops.PathOp.UNION)
        return res, adv
    # 其余字母（l 保持光竖）保留原轮廓与内孔
    res = pathops.Path(); res.addPath(outer)
    for h in holes:
        res = pathops.op(res, h, pathops.PathOp.DIFFERENCE)
    return res, adv


def build_base(ch):
    cs, adv = glyph_parts(ch)
    res = pathops.Path()
    for c in cs:
        res.addPath(c)
    return res, adv


def layout(builder, tracking, slant_deg):
    k = math.tan(math.radians(slant_deg))
    items = []
    x = 0.0
    for idx, ch in enumerate(TEXT):
        gp, adv = builder(ch)
        if idx > 0:
            x += tracking
        items.append((ch, gp, x))
        x += adv
    minx = miny = 1e9; maxx = maxy = -1e9
    for ch, gp, gx in items:
        for c in gp.contours:
            bx0, by0, bx1, by1 = c.bounds
            for fx in (bx0, bx1):
                for fy in (by0, by1):
                    sx = gx + fx + k * fy
                    sy = -fy
                    minx = min(minx, sx); maxx = max(maxx, sx)
                    miny = min(miny, sy); maxy = max(maxy, sy)
    return items, k, (minx, miny, maxx, maxy)


def fmt_num(m):
    v = float(m.group(0))
    s = f"{v:.1f}"
    if s.endswith(".0"):
        s = s[:-2]
    return s


def path_d(gp, k, dx, dy):
    svg = SVGPathPen(None)
    tp = TransformPen(svg, (1, 0, k, -1, dx, dy))
    gp.draw(tp)
    return re.sub(r"-?\d+\.\d+", fmt_num, svg.getCommands())


custom, kc, cb = layout(build_modified, TRACKING, SLANT_DEG)
base, kb, bb = layout(build_base, 0.0, 0.0)

# 画布同时容纳改造字标与回退底字
cw, ch_ = cb[2] - cb[0], cb[3] - cb[1]
bw, bh = bb[2] - bb[0], bb[3] - bb[1]
# 正方形画布（512 图标 / 启动页友好），字标水平垂直居中
SIDE = int(math.ceil(max(cw, bw, ch_, bh))) + MARGIN * 2
W = H = SIDE
# 两版均水平居中、垂直居中（保持基线相对画布底部一致）
cx = (W - cw) / 2 - cb[0]
cy = (H - ch_) / 2 - cb[1]
bx = (W - bw) / 2 - bb[0]
by = (H - bh) / 2 - bb[1]

lines = []
lines.append('<?xml version="1.0" encoding="UTF-8"?>')
lines.append('<!--')
lines.append('  BiliFlow 自绘近似字标（bilibili 风格，非官方 Logo 描摹，仅供第三方客户端使用）')
lines.append('')
lines.append('  制作步骤（Baloo 2 ExtraBold，SIL OFL 1.1，文字已全部转为路径，不依赖字体）：')
lines.append('  1. 字母 B 的两个圆形内孔删掉，替换为顶点朝右的播放三角形，三角形左边贴住竖干；')
lines.append('  2. 两个 i 的圆点删掉，替换为两条向右倾 22° 的短斜杠（//）；l 保持光竖不加东西；')
lines.append('  3. 全字整体向右倾斜 10°（水平错切），字距收紧 26 个字体单位。')
lines.append('')
lines.append('  怎么改颜色：')
lines.append('  修改下面 <svg ... fill="#FF6699"> 里的 fill 即可，全文件仅此一处控制字标颜色；')
lines.append('  B 站粉（默认） #FF6699；换成 B 站蓝时改为 #00AEEC。')
lines.append('')
lines.append('  怎么回退到未改造的底字：')
lines.append('  把 <g id="wordmark" ...> 改成 style="display:none"，')
lines.append('  并删掉 <g id="base-word-unmodified" ...> 上的 style="display:none"，即可显示原始底字')
lines.append('  （原始字距、无倾斜、保留圆点与圆形内孔）。')
lines.append('-->')
lines.append(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="512" height="512" fill="{PINK}" role="img" aria-label="BiliFlow">')
lines.append('  <title>BiliFlow</title>')
lines.append('  <!-- 改造后的字标（颜色继承自 svg 的 fill；改蓝色把根节点 fill 换成 #00AEEC） -->')
lines.append('  <g id="wordmark" fill-rule="nonzero">')
for ch, gp, gx in custom:
    lines.append(f'    <path d="{path_d(gp, kc, cx + gx, cy)}"/>')
lines.append('  </g>')
lines.append('  <!-- 未改造底字（原始 Baloo 2 ExtraBold 轮廓，默认隐藏，回退时启用） -->')
lines.append('  <g id="base-word-unmodified" fill-rule="nonzero" style="display:none">')
for ch, gp, gx in base:
    lines.append(f'    <path d="{path_d(gp, kb, bx + gx, by)}"/>')
lines.append('  </g>')
lines.append('</svg>')
svg = "\n".join(lines) + "\n"
open("final_wordmark.svg", "w", encoding="utf-8", newline="\n").write(svg)
print("canvas", W, H, "custom", round(cw,1), round(ch_,1), "base", round(bw,1), round(bh,1), "bytes", len(svg))
