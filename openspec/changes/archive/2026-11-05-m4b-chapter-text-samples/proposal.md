---
id: m4b-chapter-text-samples
status: proposed
title: m4b 章节名来源修正——章节轨 text sample 优先（TN2174）（v2.2.25/123）
---

## Why

`Mp4ChapterReader` 的章节名来源**与真实生态脱节**：旧实现读章节轨 `trak/udta/meta/ilst`
的文本原子，但真实工具（ffmpeg `-map_chapters`、iTunes、Apple 生态）**不写该结构**——
章节名放在章节轨的 **text sample** 里（Apple TN2174 章节标记轨标准形态：每样本
16-bit 长度前缀 + Unicode 文本）。因此 ilst 路径对真实文件**永远读空**，线上可用只是
因为 chpl 兜底补了标题、而 ffmpeg 恰好把同一标题双写进 chpl（碰巧一致）。

这是继 v2.2.22 freeform、v2.2.24 chpl 单位之后**第三次**「解析器按非标假设开发」
缺陷，成因同类：构造探针与真实生态脱节 + 未做交叉工具对照。

## Context（证据，已核实）

- **字节级**（probe_chapters.m4b，ffmpeg Lavf58.76.100，10074B）：
  主轨 `trak#1@144` 的 `tref@280` → `chap` 指向 track_ID=2；章节轨 `trak#2@1065` 的
  `mdia@1201 → minf@1289 → stbl@1409` 含 `stsd@1417`（format=`text`，75B）、
  `stts@1492`（2 样本 × 1000）、`stsc@1516`（chunk1→2 样本）、
  `stsz@1544`（sample_size=23 / count=2）、`stco@1564`（chunk_offset=1790）。
  样本 @1790 = `00 09` + UTF-8「第一章」（9B）+ 尾部 `encd` box（12B）；样本 @1813 = 「第二章」。
- **对照实验**（/tmp 副本，仓库文件未动）：
  ① 改章节轨样本 1 的名（前缀 9→7，写「第X章」）→ `ffprobe -show_chapters` 的 title 变为「第X章」；
  ② 只改 chpl 标题 → ffprobe title 不变，而 mutagen 读到改动值。
  → ffprobe/Apple 生态读 text sample；mutagen 只读 chpl。
- **能力边界**：ffmpeg `-map_chapters` 产出的是**双份**（Apple 标准章节轨 + chpl 并存），
  旧文档「ffmpeg 只能写 chpl / 章节轨 ilst 名需 mp4box」的表述不成立。
- **mutagen 1.48.1 `MP4Chapters` 公开成员仅 count/index/load/pprint，无写入 API**
  （源码 `/home/user/.local/lib/python3.12/site-packages/mutagen/mp4/__init__.py`），
  skill 文档「mutagen 能写 chpl ≤255」表述不准确；255 上限是 chpl 的 1 字节计数。

## What Changes

1. 产品修复（`Mp4ChapterReader.readITunesChapters`）：
   - 新增 `readTrackTextSamples`：`stbl → stsz/stsc/stco(co64)` 三表计算样本偏移，
     逐样本解析 16-bit 长度前缀 + UTF-8（BOM 时 UTF-16），超出前缀声明的尾部数据忽略（TN2174）；
   - 章节名 = `text sample.ifEmpty { ilst }`——**text sample 优先、ilst 降级兜底**；
   - `KNOWN_BOX_TYPES` 增 `stsz/stsc/stco/co64`（否则白名单逐字节跳过、三表不可达）。
2. 测试迁移（真实文件优先）：
   - 真实文件：probe_chapters.m4b 的章节轨 text sample 名断言；
   - **决定性对照**：把真实文件第一处「第一章」（chpl 标题）等长替换为 `CH1_CHPL!`，断言仍读 text sample 名
     → 直接证伪「靠 chpl 兜底」的旧路径；
   - 构造覆盖（真实工具不产出该形态）：stsz 变长样本 + 多 chunk 的 stsc 映射、16-bit 前缀外尾部字节忽略；
   - 保留构造并声明：ilst 兜底（真实生态无此结构）、纯 chpl（ffmpeg 总是双写）。
3. 文档同步：SPECS §十五.2 章节名来源、§十二.4 例外清单、§十六.2 解析链描述；
   skill `skills/audiobook-m4b-builder/references/m4b-tag-model.md` §1/§5 两处不准确表述。
4. 版本 2.2.25 / versionCode 123（patch 递增，产品行为修复）。

## Q&A

- **Q1（为什么不直接删 ilst 路径）**：ilst 是自研假设形态，真实生态无；但存量非标文件/历史探针
  可能依赖，保留为**降级兜底**（注释显式声明非标），主路径改为 text sample——最小风险同为真实语义。
- **Q2（chpl 是否降级）**：chpl 仍有价值（主轨常未标 tref 的文件、以及 iTunes 不读 chpl 的生态）；
  顺序不变（iTunes 表优先 → chpl 兜底），仅把「章节轨名」从 ilst 修正为 text sample。
- **Q3（255 上限）**：text sample 形态无 255 限制（chpl 的 count 才是 1 字节）；本修复后 >255 章的
  ffmpeg m4b 章节名可正确逐章读出（此前靠 chpl 只能取前 255 且顺序风险）。
