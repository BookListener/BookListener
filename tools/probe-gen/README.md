# probe-gen — 真实文件探针生成器

把「文件解析」测试探针统一改为**真实工具生成**（spec: PLAN-文件解析-真实文件探针重构）。
生成器 = mutagen/ffmpeg；探针文件进 `app/src/test/resources/tagprobe/`（git），生成脚本也进 git（可复现）。

## 背景

历史教训（v2.2.22 freeform 冲突）：纯手工构造探针（`\0` 串联 freeform）与真实生态
（mutagen/iTunes/Plex 写的 MP4 标准 `mean/name/data` 三子原子）脱节，解析器按非标格式开发，
上线读真实文件全部落空。此后规则：**解析器的验证一律用真实工具生成的真实结构文件做 DT**；
工具无法真实产出的形态（畸形/受控破坏）由本目录脚本对真实文件做字节改写，不再手工拼 box。

## 依赖

- Python 3 + mutagen >= 1.48.1（标签/covr/ID3 写入）
- ffmpeg（音频基底、封面图、章节 m4b 生成；系统 `/usr/bin/ffmpeg` 已验证）

> mutagen 1.48.1 **章节写入有 bug**（`Chapter(start,title)` 报 NoneType），章节一律用 ffmpeg 生成。

## 生成器清单

| 脚本 | 生成内容 | 迁移的测试 |
|---|---|---|
| `gen_mp4_tags.py` | covr 封面探针（jpeg/png/无）；标签矩阵 | Mp4IlstReaderTest（readCover） |
| `gen_chapters.py` | ffmpeg 章节 m4b（chpl 型） | Mp4ChapterReaderTest |
| `gen_id3.py` | mp3 ID3v2.3/v2.4、TXXX 双风格 | MetadataExtractorTest |
| `gen_cue.py` | CUE UTF-8/GBK 真实样本 | ScanCueFlowTest |
| `gen_malformed.py` | 受控破坏（junk 前导/截断/畸形 box/坏 mvhd） | MoovLocatorTest / 容错场景 |

用法：`python3 tools/probe-gen/gen_*.py`（幂等，全量重生成同名探针）。

## 探针矩阵与生成方式

| 探针 | 生成方式 | 用途 |
|---|---|---|
| `dt_pair.m4a` 等 8 个 dt_* | mutagen 标签 + **受控 mvhd**（历史一次性操作，仅记录不复刻） | flow 系列字段矩阵（freeform 标准结构） |
| `dt_v1.m4b` | 同上 + mvhd v1 | flow v1 时长分支 |
| `probe_base.m4a` | ffmpeg 真实（mvhd v0, 31s） | v0 时长 + 标准文本原子 |
| `probe_custom2.m4a` | mutagen 真实（© + ©ser/©sno/stik） | ilst 全原子解析 |
| `probe_txxx.mp3` | 真实 mp3（TXXX 双风格） | MetadataExtractor mp3 链路 |
| `probe_cover_jpeg.m4a` | mutagen covr=jpeg + ©nam | readCover jpeg |
| `probe_cover_png.m4a` | mutagen covr=png + ©nam | readCover png + 文本并存 |
| `probe_cover_none.m4a` | 仅 ©nam 无 covr | readCover null |
| `probe_chapters.m4b` | ffmpeg 章节（chpl 型，mvhd v0 ts=1000，2 章） | 章节解析 + moov 定位真实化 |
| `probe_plain.m4a` | ffmpeg 无章节 | 「无章节 → 空」场景 |
| `probe_id3v23.mp3` / `probe_id3v24.mp3` | mutagen ID3v2.3 / v2.4 真实写入 | MetadataExtractor ID3 双版本 |
| `standard.cue` | UTF-8 cue（2 轨） | CUE flow 标准吸收 |
| `gbk.cue` | GBK 编码 cue（中文 Windows ANSI 形态） | CUE 中文 GB18030 探测 |
| `malformed_prefix.m4b` | probe_chapters + 10B ID3 前导（受控破坏） | moov 重对齐容错 |
| `malformed_truncated.m4b` | probe_chapters 尾部截断 8B（受控破坏） | moov 区间越界容错 |

## 版本记录

- mutagen 1.48.1 / ffmpeg（Lavf58 系，系统 `/usr/bin/ffmpeg`）
- 2026-10-31：批 1 落地（covr 探针 + readCover 迁移 + v0 时长场景）
- 2026-10-31：批 2 落地（ffmpeg 章节探针 + 章节测试迁移 + **chpl 时间戳单位修复**）
- 2026-10-31：批 3 落地（ID3v2.3/v2.4 + CUE UTF-8/GBK 真实样本 + MetadataExtractor/Cue 迁移）
- 2026-10-31：批 4 落地（MoovLocator 真实化 + 受控破坏探针 + 全量 345 用例）
