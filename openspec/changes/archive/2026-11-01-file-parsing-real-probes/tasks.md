# 实施：文件解析真实文件探针重构 + chpl 时间戳单位修正

## 01-probe-gen
# 基建：tools/probe-gen 生成器

## 任务

- [x] 1.1 `tools/probe-gen/README.md`：用途/依赖/生成器清单/探针矩阵/版本记录。
- [x] 1.2 `gen_mp4_tags.py`：mutagen covr 探针（jpeg/png/none）+ ©nam。
- [x] 1.3 `gen_chapters.py`：ffmpeg 章节 m4b（chpl 型 2 章）+ 无章节 m4a。
- [x] 1.4 `gen_id3.py`：ID3v2.3/v2.4 双版本 mp3。
- [x] 1.5 `gen_cue.py`：UTF-8/GBK 真实 cue 文件。
- [x] 1.6 `gen_malformed.py`：真实文件受控破坏（前导注入/尾部截断）。

## 验收

- 生成器幂等可复现；探针全部真实生成。

## 02-migrations
# 测试迁移（真实文件 DT）

## 任务

- [x] 2.1 Mp4IlstReaderTest：readCover 三场景迁 covr 探针，删手工 box helpers。
- [x] 2.2 TagFieldsFlowTest：新增场景 13（probe_base v0 时长 31000ms）。
- [x] 2.3 Mp4ChapterReaderTest：chpl 场景迁 probe_chapters.m4b；iTunes 构造场景注释声明边界。
- [x] 2.4 MetadataExtractorTest：新增 ID3v2.3/v2.4 场景。
- [x] 2.5 ScanCueFlowTest：cue 源迁 standard.cue/gbk.cue（真实 GB18030 探测）。
- [x] 2.6 MoovLocatorTest：头/尾/流式迁真实 moov 段；畸形迁 malformed_*；新增截断容错。

## 验收

- 344 用例 0 失败。

## 03-chpl-fix
# 产品修复：chpl 时间戳单位

## 任务

- [x] 3.1 `ChplChapterReader.parseChpl`：`ts / 10_000`（100ns → ms），删 readMovieTimescale/MVHD。
- [x] 3.2 构造测试时间戳语义改 100ns 单位（断言值不变）；MoovLocatorTest 尾部场景同改。
- [x] 3.3 docs/PROBLEM-REPORT-chpl-timestamp-unit.md（字节级证据 + mutagen 交叉验证）。

## 验收

- 真实 probe_chapters.m4b 第二章 startMs=1000ms；相关测试全绿。

## 04-wrappers
# 文档 + 版本 + 构建 + 归档

## 任务

- [x] 4.1 SPECS §十二增补「文件解析探针规范」；§十六.2 解析链补 chpl 100ns 说明。
- [x] 4.2 openspec change 归档（本 change）。
- [x] 4.3 版本 2.2.24 / versionCode 122。
- [x] 4.4 debug APK 构建。
- [x] 4.5 git 提交（探针/生成器/测试迁移 + 产品修复分笔）。
