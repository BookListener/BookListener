# m4b-audiobook-chapters Specification

## MODIFIED Requirements

### Requirement: 章节解析（iTunes 优先 + chpl 兜底）

App MUST 解析 m4b 内嵌章节标记，输出「起始毫秒 + 章节名」列表。解析优先级：**iTunes 章节表优先**
（moov 内章节轨，经主轨 `tref/chap` 引用定位；时间点 = `stts` 样本累计 / `mdhd` timescale，
章节名 = 章节轨 **text sample**），**chpl 原子兜底**（moov/udta 内「时间点 + 名称」列表）。
两种形态都无 → 判定为无章节。

章节名来源（v2.2.25 修正）：**章节轨 text sample 优先**——Apple TN2174 章节标记轨标准形态，
每样本 = 16-bit 无符号长度前缀 + Unicode 文本（UTF-8，或带 BOM 的 UTF-16；样本实际长度大于
前缀声明时多余数据忽略）；样本偏移由 `stsz`（固定/逐样本大小）+ `stsc`（chunk 内样本数映射）+
`stco`/`co64`（chunk 偏移）计算。text sample 无名 → 回退章节轨 `ilst` 文本原子（**非标自研假设形态，
真实生态无此结构**，仅存量文件兜底）；仍空 → chpl 补标题。

旧实现只读章节轨 `ilst`，对真实工具（ffmpeg/iTunes/Apple）产出的文件永远读空，线上可用仅因
chpl 兜底与章节轨名碰巧同值（v2.2.25 修正，字节级 + ffprobe/mutagen 对照实验验证，
docs 见 openspec change `m4b-chapter-text-samples`）。

chpl 条目 **startTime 单位固定 100ns（1/10,000,000 秒，Nero/ffmpeg/mutagen 生态约定），与 mvhd
movie timescale 无关**——换算毫秒 = `ts / 10_000`（v2.2.24 修正）。

#### Scenario: iTunes 章节表优先

- **WHEN** m4b 同时含 iTunes 章节表（主轨 `tref/chap` 引用章节轨，章节轨 `stts` 2 样本 + text sample
  `00 09` + 「第一章」/「第二章」）与 chpl 原子（probe_chapters.m4b，ffmpeg Lavf58.76.100 真实产出）
- **THEN** 章节列表取自 iTunes 章节表（0ms/「第一章」、1000ms/「第二章」），chpl 被忽略

#### Scenario: text sample 优先于 chpl（决定性对照）

- **WHEN** 真实文件内 chpl 的标题字节被等长替换为标记（`CH1_CHPL!`），章节轨 text sample 不变
- **THEN** 章节名仍为「第一章」——证明名来自 text sample，不依赖 chpl

#### Scenario: ilst 降级兜底（非标形态，构造覆盖）

- **WHEN** 章节轨无 text sample 样本表（无 stsz/stco/stsc），但章节轨 `udta/meta/ilst` 有文本原子
- **THEN** 章节名按样本序取 ilst 文本；该形态真实生态不产出，仅作兜底

#### Scenario: chpl 兜底

- **WHEN** m4b 无章节轨引用（纯 chpl；ffmpeg 实际总是双写，该形态由构造覆盖）
- **THEN** 章节列表取自 chpl，第二章 startMs=1_000ms（100ns 固定单位换算）

#### Scenario: 无章节

- **WHEN** m4b 无 iTunes 章节表且无 chpl
- **THEN** 判定无章节，整本按普通音频文件入库
