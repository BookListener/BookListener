#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""gen_cue.py — 生成真实 CUE 文本探针（UTF-8 / GBK 编码）

输出目录：app/src/test/resources/tagprobe/
用法：python3 tools/probe-gen/gen_cue.py

背景（spec: cue-virtual-tracks / PLAN-文件解析-真实文件探针重构）：
- .cue 规范无强制编码，中文 cue 常见 Windows ANSI（GBK/GB18030）。
- 解码链路 CueTextDecoder：BOM 优先 → 严格 UTF-8 → GB18030 → 原样兜底。
- 历史测试用 UTF-8 文本模拟 GBK（未真正覆盖 GBK 探测），本脚本产出真实编码文件。

探针：
  standard.cue  UTF-8 编码（某某乐队/某某专辑/第一首/第二首）
  gbk.cue      GBK 编码（周杰伦/范特西/爱在西元前）
"""
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
OUT = os.path.join(ROOT, "app", "src", "test", "resources", "tagprobe")

STANDARD = """PERFORMER "某某乐队"
TITLE "某某专辑"
FILE "整轨.flac" WAVE
  TRACK 01 AUDIO
    TITLE "第一首"
    INDEX 01 00:00:00
  TRACK 02 AUDIO
    TITLE "第二首"
    INDEX 01 04:32:15
"""

GBK = """PERFORMER "周杰伦"
TITLE "范特西"
FILE "范特西.flac" WAVE
  TRACK 01 AUDIO
    TITLE "爱在西元前"
    INDEX 01 00:00:00
"""


def main() -> None:
    os.makedirs(OUT, exist_ok=True)
    with open(os.path.join(OUT, "standard.cue"), "w", encoding="utf-8") as f:
        f.write(STANDARD)
    with open(os.path.join(OUT, "gbk.cue"), "wb") as f:
        f.write(GBK.encode("gbk"))
    print("  standard.cue: UTF-8（2 轨）")
    print("  gbk.cue: GBK 编码（1 轨，中文 Windows ANSI 形态）")


if __name__ == "__main__":
    sys.exit(main())
