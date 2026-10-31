---
id: file-parsing-real-probes
status: proposed
title: 文件解析真实文件探针重构 + chpl 时间戳单位修正（v2.2.24/122）
---

## Why

文件解析模块的测试验证此前长期依赖**手工构造字节/字符串**（拼 box、`\0` 串联 freeform、字符串注入 cue），
与真实生态（mutagen/iTunes/Plex/ffmpeg 写的标准结构）脱节。已两度暴露代价：
v2.2.22 freeform 冲突（手工 `\0` 格式 vs MP4 标准 mean/name/data 三子原子，解析器按非标格式开发、
上线读真实文件全落空）；v2.2.24 chpl 单位（构造测试自洽、真实 ffmpeg chpl 解析错 10000 倍）。
本次重构：**解析/验证驱动全部迁移为真实工具生成 + 受控字节破坏**，探针与生成脚本入库可复现。

## Context

- 能力实测（已核实）：mutagen 1.48.1 标签/©/freeform/covr/ID3 写入 OK、**章节只读无写入路径**（源码级）；
  ffmpeg `-map_chapters 1` + FFMETADATA 可生成真实 chpl 章节 m4b（mvhd v0 timescale=1000）；
  lavfi sine 必须 `-c:a aac`；环境无 mp4box/GPAC → iTunes 章节轨（tref/chap + stts + ilst 名）无法真实生成。
- 已核实真实 bug（批 2 暴露）：chpl 条目 startTime **单位固定 100ns**（ffmpeg 写 10,000,000=1000ms，
  mutagen 读 1.0s 交叉验证），旧实现按 mvhd timescale 换算错 10000 倍
  （影响 ScanCoordinator m4b 章节虚拟轨 uri/时长），详见 docs/PROBLEM-REPORT-chpl-timestamp-unit.md。
- 测试驱动形态盘点：dt_*（mutagen 真实）/probe_base/probe_custom2/probe_txxx 已真实；
  Mp4IlstReaderTest readCover、Mp4ChapterReaderTest、ScanCueFlowTest、MoovLocatorTest 部分为手工构造。

## What Changes

1. 基建：`tools/probe-gen/`（README + 5 生成器）——gen_mp4_tags（covr 探针）、gen_chapters（ffmpeg chpl m4b）、
   gen_id3（ID3v2.3/v2.4）、gen_cue（UTF-8/GBK 真实 cue）、gen_malformed（真实文件受控字节破坏：前导注入/尾部截断）。
2. 测试迁移（全量真实文件 DT）：
   - Mp4IlstReaderTest：readCover 三场景迁 covr 探针，删手工 box helpers；
   - Mp4ChapterReaderTest：chpl 场景迁 probe_chapters.m4b；iTunes 章节轨（无真实生成工具）保留构造并注释声明；
   - MetadataExtractorTest：新增 ID3v2.3/v2.4 双版本场景（gen_id3）；
   - ScanCueFlowTest：cue 源迁真实 standard.cue/gbk.cue（GBK 文件真正覆盖 GB18030 探测，旧测试用 UTF-8 模拟）；
   - MoovLocatorTest：头/尾/流式场景迁真实 moov 段；畸形场景迁 malformed_* 受控文件；新增尾部截断容错场景。
3. 产品修复（chpl 时间戳单位）：`ChplChapterReader.parseChpl` 改 `ts / 10_000`（100ns → ms），删 mvhd 依赖；
   构造测试时间戳语义同步 100ns 单位。
4. 版本 2.2.24 / versionCode 122（patch 递增，产品行为修复）；SPECS §十二增补探针规范；全量 UT；debug APK。

## Q&A

- **Q1（版本）**：方案原定纯测试重构不升版，但 chpl 修复动了产品行为 → 按版本规则 patch 递增 2.2.24/122，
  构建 debug APK（release 需人工确认）。
- **Q2（无法真实化的形态）**：iTunes 章节轨如何验证？→ 保留构造 + 类注释声明（mutagen 只读/环境无 mp4box），
  证据等级标注推演（QuickTime 标准语义）；SPECS §十二记为规范内例外。
- **Q3（dt_* 历史探针）**：mvhd 为历史一次性受控修改、生成方式丢失 → 不重生成，README 记录说明。
