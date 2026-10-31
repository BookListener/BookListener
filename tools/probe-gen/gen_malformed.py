#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""gen_malformed.py — 真实文件受控字节破坏探针

输出目录：app/src/test/resources/tagprobe/
用法：python3 tools/probe-gen/gen_malformed.py

背景（spec: m4b-moov-range-read / PLAN-文件解析-真实文件探针重构）：
- 畸形容错场景不再手工拼 box，改为「真实文件 + 受控破坏」：
  以 probe_chapters.m4b（ffmpeg 真实生成，头部 moov）为基底做确定性修改。

探针：
  malformed_prefix.m4b     真实文件头部注入 10B ID3 前导（size 字段越界，旧逻辑放弃、新逻辑重对齐）
  malformed_truncated.m4b  真实文件尾部截断 8 字节（mdat size 声明大于实际，流式/区间定位需容错）
"""
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
OUT = os.path.join(ROOT, "app", "src", "test", "resources", "tagprobe")
BASE = os.path.join(OUT, "probe_chapters.m4b")

ID3_PREFIX = bytes([0x49, 0x44, 0x33, 0x04, 0x00, 0x00, 0x00, 0x00, 0x09, 0x09])  # 'ID3' v4 + size 越界


def main() -> None:
    os.makedirs(OUT, exist_ok=True)
    base = open(BASE, "rb").read()
    with open(os.path.join(OUT, "malformed_prefix.m4b"), "wb") as f:
        f.write(ID3_PREFIX + base)
    with open(os.path.join(OUT, "malformed_truncated.m4b"), "wb") as f:
        f.write(base[: -8])
    print(f"  malformed_prefix.m4b: {len(ID3_PREFIX) + len(base)}B（前导 ID3 10B）")
    print(f"  malformed_truncated.m4b: {len(base) - 8}B（尾部截断 8B）")


if __name__ == "__main__":
    sys.exit(main())
