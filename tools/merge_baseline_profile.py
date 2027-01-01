#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
S-1：把 Macrobenchmark 采集的方法级 Baseline Profile 合并进 app/src/main/baseline-prof.txt。

用法：python tools/merge_baseline_profile.py [--dry-run]
自动在 benchmark/build/outputs/connected_android_test_additional_output/ 下找最新的
baseline-prof.txt，与现有 app profile 去重合并（保留原手工规则的 HSL 类规则与启动规则）。
"""
import argparse
import glob
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
APP_PROFILE = os.path.join(ROOT, "app", "src", "main", "baseline-prof.txt")


def find_generated():
    base = os.path.join(
        ROOT, "benchmark", "build", "outputs", "connected_android_test_additional_output"
    )
    candidates = sorted(
        glob.glob(os.path.join(base, "**", "baseline-prof.txt"), recursive=True),
        key=os.path.getmtime,
        reverse=True,
    )
    if not candidates:
        print("未找到采集产物：先运行 ./gradlew :benchmark:connectedReleaseAndroidTest")
        sys.exit(1)
    return candidates[0]


def parse(path):
    """按 (形式, 内容) 去重读取规则；保留顺序。"""
    rules = []
    seen = set()
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            key = line
            if key not in seen:
                seen.add(key)
                rules.append(line)
    return rules


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    generated = find_generated()
    gen_rules = parse(generated)
    print(f"采集产物：{generated}（{len(gen_rules)} 条规则）")

    existing_lines = []
    seen_existing = set()
    if os.path.exists(APP_PROFILE):
        with open(APP_PROFILE, encoding="utf-8") as f:
            for line in f:
                raw = line.rstrip("\n")
                stripped = raw.strip()
                if not stripped or stripped.startswith("#"):
                    existing_lines.append(raw)
                    continue
                if stripped not in seen_existing:
                    seen_existing.add(stripped)
                    existing_lines.append(raw)

    added = [r for r in gen_rules if r not in seen_existing]
    print(f"新增规则：{len(added)} 条；现有 {len(seen_existing)} 条")

    if args.dry_run:
        for r in added[:40]:
            print("  +", r)
        return

    merged = existing_lines[:]
    if added:
        if merged and merged[-1].strip():
            merged.append("")
        merged.append("# ===== S-1 Macrobenchmark 采集（tools/merge_baseline_profile.py 合并） =====")
        merged.extend(added)
        merged = [l for l in merged if l is not None]
        with open(APP_PROFILE, "w", encoding="utf-8", newline="\n") as f:
            f.write("\n".join(merged).rstrip() + "\n")
        print(f"已写入 {APP_PROFILE}（共 {len(seen_existing) + len(added)} 条规则）")
    else:
        print("无新增规则，文件未改动。")


if __name__ == "__main__":
    main()
