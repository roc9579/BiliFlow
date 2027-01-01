#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
BiliFlow 自动化装机验收（UX_SPEC §4.2）
=====================================
流程：构建 release → 装机 → 清日志 → 启动（冷启耗时）→ 逐场景模拟手势 →
每场景 reset/dump gfxinfo + 截屏 → 汇总 logcat（firstFrame / swapPromote / FATAL / DISK HIT）
→ 生成 markdown 报告（数据表 + 截图）。

用法：
  python tools/acceptance.py --version 0.32.0 [--skip-build] [--soak-min 0]

规则（UX_SPEC §4.2）：
  - adb 横滑坐标避开系统返回手势区（起点 x ≥ 屏宽 60%）
  - 每场景独立 gfxinfo 采样，结论必须附数据
"""
import argparse
import datetime
import os
import re
import subprocess
import sys
import time

ADB = os.environ.get("ADB", r"D:/Android/Sdk/platform-tools/adb.exe")
PKG = "io.github.roc9579.biliflow"
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def sh(cmd, timeout=120):
    """执行 adb 命令并返回 stdout。"""
    full = [ADB] + cmd
    r = subprocess.run(full, capture_output=True, text=True, timeout=timeout, encoding="utf-8", errors="replace")
    return r.stdout + (r.stderr if r.returncode != 0 else "")


def gradle(task):
    print(f"[gradle] {task} …")
    r = subprocess.run([os.path.join(ROOT, "gradlew.bat"), task, "--console=plain"],
                       cwd=ROOT, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if "BUILD SUCCESSFUL" not in r.stdout:
        print(r.stdout[-3000:])
        raise SystemExit(f"gradle {task} 失败")
    print(f"[gradle] {task} OK")


def screencap(path):
    """截屏并压缩为宽度 540 的 JPEG（证据可读且仓库体积友好）。"""
    import io
    from PIL import Image
    raw = subprocess.run([ADB, "exec-out", "screencap", "-p"], capture_output=True, timeout=30).stdout
    img = Image.open(io.BytesIO(raw))
    w = 540
    h = round(img.height * w / img.width)
    img = img.resize((w, h), Image.LANCZOS).convert("RGB")
    jpg = os.path.splitext(path)[0] + ".jpg"
    img.save(jpg, "JPEG", quality=68, optimize=True)


def screencap_path(path):
    return os.path.splitext(path)[0] + ".jpg"


def gfxinfo():
    out = sh(["shell", "dumpsys", "gfxinfo", PKG])
    return {
        "frames": _grep1(out, r"Total frames rendered: (\d+)"),
        "janky_pct": _grep1(out, r"Janky frames: \d+ \(([\d.]+)%\)"),
        "p50": _grep1(out, r"50th percentile: (\d+)ms"),
        "p90": _grep1(out, r"90th percentile: (\d+)ms"),
        "p95": _grep1(out, r"95th percentile: (\d+)ms"),
        "p99": _grep1(out, r"99th percentile: (\d+)ms"),
        "gpu_p90": _grep1(out, r"90th gpu percentile: (\d+)ms"),
        "gpu_p95": _grep1(out, r"95th gpu percentile: (\d+)ms"),
        "gpu_p99": _grep1(out, r"99th gpu percentile: (\d+)ms"),
    }


def _grep1(text, pattern):
    m = re.search(pattern, text)
    return m.group(1) if m else "-"


def reset_gfx():
    sh(["shell", "dumpsys", "gfxinfo", PKG, "reset"])
    time.sleep(0.5)


def screen_size():
    out = sh(["shell", "wm", "size"])
    m = re.search(r"(\d+)x(\d+)", out)
    return (int(m.group(1)), int(m.group(2))) if m else (1440, 3200)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--version", required=True)
    ap.add_argument("--skip-build", action="store_true")
    ap.add_argument("--soak-min", type=int, default=0, help="附加 soak 时长（分钟），采样内存与 gfxinfo 趋势")
    args = ap.parse_args()

    outdir = os.path.join(ROOT, "docs", "verification", args.version)
    os.makedirs(outdir, exist_ok=True)
    report = [f"# BiliFlow v{args.version} 自动化验收报告\n",
              f"- 时间：{datetime.datetime.now().strftime('%Y-%m-%d %H:%M:%S')}\n"]
    w, h = screen_size()
    cx, cy = w // 2, h // 2
    # 横滑切源坐标：起点 ≥ 屏宽 62%，避开系统返回手势区（UX_SPEC §4.2 规则 6）
    h_from, h_to = int(w * 0.62), int(w * 0.08)

    if not args.skip_build:
        gradle("assembleRelease")
        gradle("testDebugUnitTest")
    apk = os.path.join(ROOT, "app", "build", "outputs", "apk", "release", "app-release.apk")
    print("[adb] install …")
    r = sh(["install", "-r", apk], timeout=180)
    report.append(f"- 安装：{'成功' if 'Success' in r else '失败：' + r}\n")
    if "Success" not in r:
        raise SystemExit("安装失败")

    sh(["shell", "am", "force-stop", PKG])
    sh(["shell", "logcat", "-c"])
    time.sleep(1)

    # ---- 场景 0：冷启动 ----
    start_out = sh(["shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"])
    total_ms = _grep1(start_out, r"TotalTime: (\d+)")
    report.append(f"- 冷启动 TotalTime：**{total_ms}ms**\n")
    time.sleep(8)
    first_log = sh(["shell", "logcat", "-d", "-s", "BiliFlowPlayback"])
    ff = re.search(r"firstFrame key=\S+ costMs=(\d+)", first_log)
    if ff:
        report.append(f"- 首条视频首帧（含 playUrl 解析）：**{ff.group(1)}ms**\n")
    disk_hit = len(re.findall(r"playUrl DISK HIT", first_log))
    if disk_hit:
        report.append(f"- playUrl 磁盘缓存命中：{disk_hit} 次\n")
    screencap(os.path.join(outdir, "00_startup.jpg"))
    reset_gfx()

    scenarios = []
    # ---- 场景 1：快速竖滑（8 上 + 2 回）----
    print("[scenario] vertical")
    for i in range(8):
        dur = 80 + (i % 3) * 40
        sh(["shell", "input", "swipe", str(cx), str(int(h * 0.82)), str(cx), str(int(h * 0.22)), str(dur)])
        time.sleep(1.0)
    for i in range(2):
        sh(["shell", "input", "swipe", str(cx), str(int(h * 0.25)), str(cx), str(int(h * 0.80)), "140"])
        time.sleep(1.0)
    time.sleep(3)
    scenarios.append(("快速竖滑（8 上 2 回）", gfxinfo()))
    screencap(os.path.join(outdir, "01_vertical.jpg"))

    # ---- 场景 2：反复左右切源（3 往返）----
    print("[scenario] horizontal")
    for i in range(3):
        sh(["shell", "input", "swipe", str(h_from), str(cy), str(h_to), str(cy), "200"])
        time.sleep(1.5)
        sh(["shell", "input", "swipe", str(h_to), str(cy), str(h_from), str(cy), "200"])
        time.sleep(1.5)
    time.sleep(3)
    scenarios.append(("反复左右切源（3 往返）", gfxinfo()))
    screencap(os.path.join(outdir, "02_horizontal.jpg"))

    # ---- 场景 3：双击评论面板 开/关 ×3 ----
    print("[scenario] comments")
    for i in range(3):
        sh(["shell", "input", "tap", str(cx), str(cy)])
        sh(["shell", "input", "tap", str(cx), str(cy)])
        time.sleep(1.2)
        sh(["shell", "input", "keyevent", "KEYCODE_BACK"])
        time.sleep(1.0)
    time.sleep(2)
    scenarios.append(("双击评论面板 开/关 ×3", gfxinfo()))
    screencap(os.path.join(outdir, "03_comments.jpg"))

    # ---- 场景 4：稳定播放 6s（静止播放满帧验证）----
    print("[scenario] idle playback")
    time.sleep(6)
    scenarios.append(("静止播放 6s", gfxinfo()))

    # ---- logcat 汇总 ----
    logs = sh(["shell", "logcat", "-d", "-s", "BiliFlowPlayback"])
    swaps = re.findall(r"swapPromote .*?first=(\w+)", logs)
    src_promote = len(re.findall(r"sourcePromote (?!MISS)", logs))
    src_miss = len(re.findall(r"sourcePromote MISS", logs))
    card_ff = [int(x) for x in re.findall(r"cardSwitch firstFrame .*?totalMs=(\d+)", logs)]
    fatal = len(re.findall(r"FATAL EXCEPTION", sh(["shell", "logcat", "-d"])))
    report.append("\n## 场景帧数据（dumpsys gfxinfo）\n\n")
    report.append("| 场景 | 帧 | Janky% | P90 | P95 | P99 | GPU P90 | GPU P95 |\n")
    report.append("| --- | --- | --- | --- | --- | --- | --- | --- |\n")
    for name, g in scenarios:
        report.append(f"| {name} | {g['frames']} | {g['janky_pct']} | {g['p90']} | {g['p95']} | {g['p99']} | {g['gpu_p90']} | {g['gpu_p95']} |\n")

    report.append("\n## 播放链路（logcat BiliFlowPlayback）\n\n")
    report.append(f"- 角色互换（swapPromote）：{len(swaps)} 次，首帧就绪 {sum(1 for s in swaps if s == 'true')} 次\n")
    report.append(f"- 切源升级：命中 {src_promote} 次 / MISS {src_miss} 次\n")
    if card_ff:
        report.append(f"- 切源 → 首帧总耗时：{card_ff}ms\n")
    report.append(f"- FATAL EXCEPTION：{fatal} 次\n")

    # ---- soak ----
    if args.soak_min > 0:
        report.append(f"\n## Soak {args.soak_min} 分钟\n\n| 时刻 | PSS(KB) | Graphics(KB) | Janky% 累计 |\n")
        report.append("| --- | --- | --- | --- |\n")
        end = time.time() + args.soak_min * 60
        sample_i = 0
        while time.time() < end:
            for _ in range(4):
                sh(["shell", "input", "swipe", str(cx), str(int(h * 0.82)), str(cx), str(int(h * 0.22)), "110"])
                time.sleep(0.9)
            mem = sh(["shell", "dumpsys", "meminfo", PKG])
            pss = re.search(r"TOTAL PSS:\s+(\d+)", mem)
            gfx = re.search(r"Graphics:\s+(\d+)", mem)
            g = gfxinfo()
            report.append(f"| +{(sample_i + 1) * 6}s | {pss.group(1) if pss else '-'} | {gfx.group(1) if gfx else '-'} | {g['janky_pct']} |\n")
            sample_i += 1
        screencap(os.path.join(outdir, "99_soak.jpg"))

    with open(os.path.join(outdir, "REPORT.md"), "w", encoding="utf-8") as f:
        f.writelines(report)
    print(f"[done] 报告与截图 → {outdir}")


if __name__ == "__main__":
    main()
