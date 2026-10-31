#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""gen_mp4_tags.py — 用 mutagen 真实生成 MP4/M4B 标签与封面探针

输出目录：app/src/test/resources/tagprobe/
依赖：mutagen>=1.48.1、ffmpeg（生成音频基底与封面图）
用法：python3 tools/probe-gen/gen_mp4_tags.py
幂等：每次全量重生成（覆盖同名探针）；探针文件进 git，脚本进 git。

背景（spec: 2026-11-01-freeform-standard-mean-name-data / PLAN-文件解析-真实文件探针重构）：
mutagen 写入 = MP4 标准结构（© 原子 = data 子原子；---- = mean/name/data 三子原子；
covr = data typeFlags=13/14 + 图片字节），是本项目解析器的「真实生态」参考。
历史教训：纯手工构造探针（\0 串联 freeform）与真实结构脱节，曾致解析器误判。

本脚本生成的探针矩阵：
  probe_cover_jpeg.m4a  covr=jpeg + ©nam（readCover jpeg 提取）
  probe_cover_png.m4a   covr=png + ©nam（readCover png 提取）
  probe_cover_none.m4a  仅 ©nam、无 covr（readCover 返回 null）

说明：dt_* 系列（flow 系列字段矩阵）与 probe_base/probe_custom2/probe_txxx
已为真实文件且被测试引用，本脚本不重生成；dt_* 的 mvhd 为受控修改（60s 假时长
骨架，生成方式为历史一次性操作、不可复现），对应受控破坏由 gen_malformed.py 承担。
"""
import os
import subprocess
import sys

from mutagen.mp4 import MP4, MP4Cover

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))  # 项目根（tools/probe-gen 上溯两级）
OUT = os.path.join(ROOT, "app", "src", "test", "resources", "tagprobe")
FF = os.environ.get("FFMPEG", "ffmpeg")


def ffmpeg_audio(path: str, seconds: str = "0.3") -> None:
    """生成最小真实 m4a 基底（mvhd v0，Lavf 编码，含 ©too）。"""
    subprocess.run(
        [FF, "-y", "-f", "lavfi", "-i", f"sine=frequency=440:duration={seconds}",
         "-c:a", "aac", "-b:a", "32k", path],
        check=True, capture_output=True,
    )


def ffmpeg_cover(path: str, fmt: str) -> None:
    """生成真实封面图（2x2 纯色）。fmt: jpeg|png"""
    if fmt == "jpeg":
        subprocess.run(
            [FF, "-y", "-f", "lavfi", "-i", "color=c=red:s=2x2",
             "-frames:v", "1", "-q:v", "2", path],
            check=True, capture_output=True)
    else:
        subprocess.run(
            [FF, "-y", "-f", "lavfi", "-i", "color=c=blue:s=2x2",
             "-frames:v", "1", path],
            check=True, capture_output=True)


def write_tags(path: str, tags: dict) -> None:
    """用 mutagen 写入标准结构标签（© 原子 / covr / ---- freeform / 数值原子）。"""
    mp = MP4(path)
    for k, v in tags.items():
        mp[k] = v
    mp.save()


def gen_cover_probe(name: str, cover_path: str, fmt: str, title: str) -> None:
    """生成 covr 探针：真实音频基底 + 真实封面 + ©nam 文本原子。"""
    ffmpeg_audio(os.path.join(OUT, name))
    cover_bytes = open(cover_path, "rb").read()
    fmt_flag = MP4Cover.FORMAT_JPEG if fmt == "jpeg" else MP4Cover.FORMAT_PNG
    write_tags(os.path.join(OUT, name), {
        "\xa9nam": [title],
        "covr": [MP4Cover(cover_bytes, imageformat=fmt_flag)],
    })
    print(f"  {name}: covr={fmt} {len(cover_bytes)}B + ©nam={title}")


def main() -> None:
    os.makedirs(OUT, exist_ok=True)
    print("生成 MP4 标签/封面探针 ->", OUT)

    tmp_jpeg = os.path.join(OUT, "_tmp_cover.jpeg")
    tmp_png = os.path.join(OUT, "_tmp_cover.png")
    try:
        ffmpeg_cover(tmp_jpeg, "jpeg")
        ffmpeg_cover(tmp_png, "png")

        gen_cover_probe("probe_cover_jpeg.m4a", tmp_jpeg, "jpeg", "封面标题")
        gen_cover_probe("probe_cover_png.m4a", tmp_png, "png", "封面标题")

        # 无 covr：仅 ©nam
        ffmpeg_audio(os.path.join(OUT, "probe_cover_none.m4a"))
        write_tags(os.path.join(OUT, "probe_cover_none.m4a"), {"\xa9nam": ["封面标题"]})
        print("  probe_cover_none.m4a: 仅 ©nam，无 covr")
    finally:
        for tmp in (tmp_jpeg, tmp_png):
            if os.path.exists(tmp):
                os.remove(tmp)

    print("完成。验证示例：")
    for n in ("probe_cover_jpeg.m4a", "probe_cover_png.m4a", "probe_cover_none.m4a"):
        p = os.path.join(OUT, n)
        mp = MP4(p)
        covr = mp.get("covr")
        print(f"  {n}: covr={'%dB' % len(covr[0]) if covr else 'None'} nam={mp.get(chr(0xa9)+'nam')}")


if __name__ == "__main__":
    sys.exit(main())
