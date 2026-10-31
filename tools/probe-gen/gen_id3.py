#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""gen_id3.py — 用 mutagen 真实生成 mp3 ID3v2.3 / v2.4 探针

输出目录：app/src/test/resources/tagprobe/
依赖：ffmpeg（mp3 音频基底）、mutagen>=1.48
用法：python3 tools/probe-gen/gen_id3.py

背景（spec: tag-fields-full / PLAN-文件解析-真实文件探针重构）：
- mp3 标签解析走 Media3 直驱（MetadataExtractor）；真实生态 ID3 版本 v2.3/v2.4 并存。
- 本脚本生成两种版本的 TXXX 双风格 + 标准文本帧，供 MetadataExtractor 契约测试。

探针：
  probe_id3v23.mp3  ID3v2.3：TXXX:SERIES + TIT2/TPE2/TRCK/TPOS/TCON
  probe_id3v24.mp3  ID3v2.4：同字段
"""
import os
import subprocess
import sys

from mutagen.id3 import ID3, TXXX, TIT2, TPE2, TRCK, TPOS, TCON

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
OUT = os.path.join(ROOT, "app", "src", "test", "resources", "tagprobe")
FF = os.environ.get("FFMPEG", "ffmpeg")

FRAMES = [
    ("SERIES", "哈利·波特系列"),
    ("SERIESNUMBER", "1"),
]


def ffmpeg_mp3(path: str) -> None:
    subprocess.run(
        [FF, "-y", "-f", "lavfi", "-i", "sine=frequency=440:duration=0.3",
         "-c:a", "libmp3lame", "-q:a", "9", path],
        check=True, capture_output=True)


def write_id3(path: str, v2_version: int) -> None:
    t = ID3()
    for desc, val in FRAMES:
        t.add(TXXX(encoding=3, desc=desc, text=val))
    t.add(TIT2(encoding=3, text="大难不死的男孩"))
    t.add(TPE2(encoding=3, text="J.K. Rowling"))
    t.add(TRCK(encoding=3, text="1/17"))
    t.add(TPOS(encoding=3, text="1/7"))
    t.add(TCON(encoding=3, text="Audiobook"))
    t.save(path, v2_version=v2_version)


def main() -> None:
    os.makedirs(OUT, exist_ok=True)
    for name, ver in (("probe_id3v23.mp3", 3), ("probe_id3v24.mp3", 4)):
        p = os.path.join(OUT, name)
        ffmpeg_mp3(p)
        write_id3(p, ver)
        t = ID3(p)
        print(f"  {name}: ID3 v{t.version[1]}.{t.version[2]} TXXX.SERIES={t.get('TXXX:SERIES')}")


if __name__ == "__main__":
    sys.exit(main())
