#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""gen_chapters.py — 用 ffmpeg 真实生成 m4b 章节探针

输出目录：app/src/test/resources/tagprobe/
依赖：ffmpeg（系统 /usr/bin/ffmpeg 已验证）
用法：python3 tools/probe-gen/gen_chapters.py

背景（spec: m4b-audiobook-chapters / PLAN-文件解析-真实文件探针重构）：
- ffmpeg 写 chpl 型章节（udta/chpl），mvhd timescale=1000 → 毫秒直读，是本项目
  ChplChapterReader 的真实生态参考。
- mutagen 1.48.1 章节支持为只读（无写入路径，实测赋值报 NoneType）；ffmpeg 只产出
  chpl、不产出 iTunes 章节轨（tref/chap + stts + ilst 名）。iTunes 章节表场景在
  Mp4ChapterReaderTest 中保留构造（真实工具无法产出，已注释标注）。

本脚本生成的探针：
  probe_chapters.m4b  ffmpeg 真实章节 m4b（chpl 2 章：0ms「第一章」/ 1000ms「第二章」）
  probe_plain.m4a     ffmpeg 真实无章节 m4a（无 tref/chpl，章节解析返回空）
"""
import os
import subprocess
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
OUT = os.path.join(ROOT, "app", "src", "test", "resources", "tagprobe")
FF = os.environ.get("FFMPEG", "ffmpeg")

META_CH = """;FFMETADATA1
title=测试有声书
[CHAPTER]
TIMEBASE=1/1000
START=0
END=1000
title=第一章
[CHAPTER]
TIMEBASE=1/1000
START=1000
END=2000
title=第二章
"""


def main() -> None:
    os.makedirs(OUT, exist_ok=True)
    meta = os.path.join(OUT, "_tmp_chapters.txt")
    with open(meta, "w", encoding="utf-8") as f:
        f.write(META_CH)

    try:
        # 真实章节 m4b（chpl 2 章）
        out = os.path.join(OUT, "probe_chapters.m4b")
        subprocess.run(
            [FF, "-y", "-f", "lavfi", "-i", "sine=frequency=440:duration=2",
             "-i", meta, "-map", "0:a", "-map_chapters", "1", "-map_metadata", "1",
             "-c:a", "aac", "-b:a", "32k", "-movflags", "+faststart", out],
            check=True, capture_output=True)
        print("  probe_chapters.m4b: ffmpeg 真实 chpl 章节（第一章 0ms / 第二章 1000ms）")

        # 无章节 m4a
        out = os.path.join(OUT, "probe_plain.m4a")
        subprocess.run(
            [FF, "-y", "-f", "lavfi", "-i", "sine=frequency=440:duration=2",
             "-c:a", "aac", "-b:a", "32k", out],
            check=True, capture_output=True)
        print("  probe_plain.m4a: ffmpeg 真实无章节 m4a")

    finally:
        if os.path.exists(meta):
            os.remove(meta)

    # 验证：chpl 存在 + 章节数
    for n in ("probe_chapters.m4b", "probe_plain.m4a"):
        p = os.path.join(OUT, n)
        data = open(p, "rb").read()
        print(f"  {n}: chpl@{data.find(b'chpl')} tref@{data.find(b'tref')}")


if __name__ == "__main__":
    sys.exit(main())
