# m4b-audiobook-chapters Specification

## MODIFIED Requirements

### Requirement: 章节解析（iTunes 优先 + chpl 兜底）

App MUST 解析 m4b 内嵌章节标记，输出「起始毫秒 + 章节名」列表。解析优先级：**iTunes 章节表优先**（moov 内章节轨，经 tref/chap 引用定位，章节名取章节轨样本/ilst），**chpl 原子兜底**（moov/udta 内「时间点 + 名称」列表）。两种形态都无 → 判定为无章节。

chpl 条目 **startTime 单位固定 100ns（1/10,000,000 秒，Nero/ffmpeg/mutagen 生态约定），与 mvhd movie timescale 无关**——换算毫秒 = `ts / 10_000`（v2.2.24 修正：旧实现按 movie timescale 换算错 10000 倍，实测 ffmpeg 1000ms 章节写 10,000,000、mutagen 读 1.0s 交叉验证，docs/PROBLEM-REPORT-chpl-timestamp-unit.md）。iTunes 章节轨走 stts 样本累计 + mdhd timescale（QuickTime 标准语义，环境无真实生成工具、保留构造场景）。

#### Scenario: iTunes 章节表优先

- **WHEN** m4b 同时含 iTunes 章节表与 chpl 原子
- **THEN** 章节列表取自 iTunes 章节表，chpl 被忽略

#### Scenario: chpl 兜底

- **WHEN** m4b 仅含 chpl 原子（无章节轨引用；真实生态 ffmpeg 生成，第二章 START=1000ms → startTime=10,000,000）
- **THEN** 章节列表取自 chpl，第二章 startMs=1_000ms（100ns 固定单位换算，v2.2.24 修正），名称取原子内文本

#### Scenario: 无章节

- **WHEN** m4b 无 iTunes 章节表且无 chpl
- **THEN** 判定无章节，整本按普通音频文件入库
