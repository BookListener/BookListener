# 问题报告：m4b 章节名解析来源错误（ilst → 章节轨 text sample）

- 版本：v2.2.25 / versionCode 123（修复）
- 发现：用户质询「skill 创建的 m4b 不受 255 限制、chpl 只是备份」→ 完整读 skill + 重新 dump 探针字节
- 影响：`Mp4ChapterReader` 章节名对真实生态文件**永远读空**，线上靠 `chpl` 兜底补名

## 1. 现象与旧实现假设

旧实现 `readITunesChapters`：主轨 `tref/chap` → 章节轨 → `stts` 时间点；章节名读
**章节轨 `trak/udta/meta/ilst` 文本原子**（`readTrackIlstTexts`）。该结构在真实工具
（ffmpeg `-map_chapters`、iTunes、Apple Books）产出的文件中**不存在**。

为什么线上「看起来正常」：ffmpeg 把同一批章节名**双写**——Apple 标准章节轨（text sample）
+ `chpl` 原子。读取链为「iTunes 时间点 + 空名 → chpl 补标题」，两处标题恰好同值，
所以结果正确纯属**碰巧**。

## 2. 字节级证据（probe_chapters.m4b，ffmpeg Lavf58.76.100，10074B）

| 位置 | 结构 |
|---|---|
| `moov@28` size=1746 | `mvhd@36`（v0，timescale=1000，duration=2000） |
| `trak#1@144` size=921 | `tkhd@152` track_ID=1、`edts@244`、`tref@280` size=20 → `chap@288`（track_ID=2）、`mdia@300` |
| `trak#2@1065` size=519 | 章节轨：`tkhd@1073` track_ID=2、`mdia@1201` |
| 章节轨 mdia | `mdhd@1209`（timescale=1000、duration=2000）、`hdlr@1241`（handler=`text`、`SubtitleHandler`）、`minf@1289`→`gmhd@1297`/`dinf@1373`/`stbl@1409` |
| stbl@1409 | `stsd@1417`（format=`text`）、`stts@1492`（2×1000）、`stsc@1516`（chunk1→2）、`stsz@1544`（sample_size=23，count=2）、`stco@1564`（chunk_offset=1790） |
| 样本 @1790 | `00 09` + UTF-8「第一章」（9B）+ 尾部 `encd` box（12B） |
| 样本 @1813 | `00 09` + UTF-8「第二章」 |
| `udta@1584`→`chpl@1725` | 2 条：0 / 10,000,000（100ns），标题「第一章」「第二章」 |

`00 09` 即 16-bit 长度前缀 9——Apple TN2174「Chapter Marker Sample」标准格式。

## 3. 决定性对照实验（/tmp 副本，仓库文件未动）

| 操作 | ffprobe `-show_chapters` title | mutagen `chapters` |
|---|---|---|
| 改章节轨样本 1 名（前缀 9→7，写「第X章」） | 变「第X章」（样本 2 变空） | 不变 |
| 只改 chpl 标题（等长 9B，写 `CH1_CHPL!`） | **不变**（仍「第一章」） | 变 `CH1_CHPL!` |

结论：**ffprobe/Apple 生态读章节轨 text sample；mutagen 只读 chpl**。
旧实现「读 ilst」与两者都不一致——ilst 是自研假设、查无实据。

## 4. 根因与修复

根因：解析器按**非标自研假设**（ilst 逐样本名）开发，从未用真实文件交叉验证；
这是继 v2.2.22 freeform `\0` 串联、v2.2.24 chpl 单位之后的**第三次同类缺陷**。

修复（`Mp4ChapterReader`）：

1. 新增 `readTrackTextSamples`：`stbl` 内 `stsz`（固定 `sample_size` / `sample_size=0` 逐样本数组）+
   `stsc`（chunk→样本数映射）+ `stco`/`co64`（chunk 偏移）→ 逐样本偏移；读 16-bit 长度前缀 +
   UTF-8（BOM 时 UTF-16），超出前缀声明的尾部数据忽略（TN2174）。
2. 章节名 = `readTrackTextSamples(...).ifEmpty { readTrackIlstTexts(...) }`——**text sample 优先、ilst 降级兜底**。
3. `KNOWN_BOX_TYPES` 增 `stsz/stsc/stco/co64`（白名单缺失会导致逐字节跳过、三表不可达）。
4. `Mp4BoxReader.bytes(offset,len)` 提供样本文本原始字节。

> 实施踩坑：`stsc` fourcc 首次误写为 `0x73746373`（'stcs'），真实值为 `0x73747363`（'stsc'）→
> 章节名读空、测试暴露后修正。记录以警示 fourcc 硬编码。

## 5. 验证

- 真实文件：probe_chapters.m4b → 0ms/「第一章」、1000ms/「第二章」（text sample 路径）。
- 决定性对照（单测固化）：等长篡改 chpl 标题为 `CH1_CHPL!` → 仍读「第一章」。
- 构造覆盖：`stsz` 变长 + `stsc` 多 chunk + 前缀外尾部字节忽略 + ilst 并存时取 text sample。
- 保留构造并声明：ilst 兜底（真实生态无此结构）、纯 chpl 回退（ffmpeg 总双写）。
- 全量 UT 347 用例 0 失败；debug APK 123。

## 6. 文档同步

- SPECS §十二.4 例外清单（旧「章节轨 ilst 名不可真实化」表述删除）、§十五.2、§十六.2。
- openspec change `2026-11-05-m4b-chapter-text-samples`（已归档，m4b-audiobook-chapters 1 requirement MODIFIED）。
- skill `references/m4b-tag-model.md` §1/§5/§6、`SKILL.md` 步骤 5/坑表、`verify_m4b.py` 注释：
  明确 ffmpeg `-map_chapters` **双写**（章节轨 text sample + chpl）；255 是 **chpl 的 1 字节计数上限**，
  mutagen `MP4Chapters` 只解析 chpl 且**无写入 API**。

## 7. 附：mutagen 章节写入能力实证（2026-11-07 复核，等级：已核实）

用户审核意见提出「mutagen 能写 chpl——不成立」。复核结论：**意见成立**，并补两点正面事实。

### 7.1 源码事实（mutagen 1.48.1，`mutagen/mp4/__init__.py`）

- `MP4Chapters(Sequence)` docstring 原文 `Supports the 'moov.udta.chpl' box.`；自定义方法仅
  `__init__ / __len__ / __getitem__ / load / _can_load / _parse_mvhd / _parse_chpl / pprint`
  —— **无 save/write/set**；另继承 `Sequence` 的 `count/index`。
- `_can_load` 只认 `moov.udta.chpl` + `moov.mvhd` → **纯章节轨（无 chpl）文件 `MP4.chapters` 为 None**。
  这从反面解释了 ffmpeg `-map_chapters` 为何必须双写：章节轨服务 Apple/ffprobe 生态，chpl 服务 mutagen 生态。
- `MP4.chapters` 由 `_load` 直接赋值（`self.chapters = self.MP4Chapters(...)`），类上无 property
  （实测 `'chapters' not in MP4.__dict__`）→ 任意赋值合法、不报错，也不参与保存。
- `MP4.save → FileType.save → MP4Tags.save`：后者 `__save()` 只定位 `moov/udta/meta/ilst`
  （缺失走 `__save_new` 新建 udta/meta/ilst），**从不读取 `self.chapters`**。插入/替换 ilst 时会同步修正
  moov 内偏移（`stco` 等），故文件体积会变，但 chpl 与章节轨内容逐字节不变。

### 7.2 四条实测（/tmp 副本，仓库探针未动）

| 路径 | 重读 `chapters` | chpl 区 sha256（前 16 位） |
|---|---|---|
| 原始文件 | `(0.0,'第一章'), (1.0,'第二章')` | `cc6b53f11820e470` |
| ① 整体赋 `list(rec.chapters)` + save | 原样 | `cc6b53f11820e470`（不变） |
| ② `chapters._chapters.append(Chapter(3.0,'NEW'))` + save | 原样 | 同上（不变） |
| ③ 新建 `MP4Chapters` 赋值 + save | 原样 | 同上（不变） |
| ④ 只写 `©nam=TAG_TEST` + save | 原样 | 同上（不变） |

第 ④ 条同时证明：tag 确实写入（读回 `['TAG_TEST']`，文件 10074B → 11107B、
`ffprobe -show_chapters` 仍 `0.000 第一章 / 1.000 第二章`）—— **save 真实执行但不动 chpl**。

### 7.3 结论（可写入 skill 文档的正面保证）

1. 「mutagen 写 chpl ≤255 章」的说法**彻底不成立**：mutagen 根本没有章节写入能力（连 chpl 都不写）。
   章节只能由 ffmpeg `-map_chapters`（双写）产出。
2. 「mutagen 补写标签不会破坏章节」是**可靠保证**——这也是 skill 构建链（ffmpeg 出章节 + mutagen 补系列层
   标签）能安全分工的机制基础，可放心对已构建 m4b 反复补标签。
