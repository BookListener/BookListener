# m4b-audiobook-chapters Specification

## Purpose
m4b 有声书支持：将 m4b 识别为可播放媒体，解析其内嵌章节（iTunes 章节表优先、chpl 兜底）生成章节虚拟轨（复用 CUE 虚拟轨机制），ALAC 音频全设备可播；无章节时退化为普通音频文件。

## Requirements

### Requirement: m4b 识别与标签

App MUST 将 `.m4b` 扩展名纳入可播放媒体判定（`AudioExt.SUPPORTED`），并将其纳入 MP4 ilst 标签解析（`ILST_EXTS`）：标题/作者/专辑/系列/序列号/封面与 m4a 同链路解析。存量 m4b 重扫生效，不做迁移。

#### Scenario: 扫描识别 m4b

- **WHEN** 目录内存在 `book.m4b`（含 `©nam`/`©ART`/`©ser`/`©sno`/`covr` 原子）
- **THEN** 该文件被识别为音频入索引；作品标题/作者/系列/序列号正确入库，主页按系列聚合

#### Scenario: 非 m4b 扩展名不受影响

- **WHEN** 目录内存在 `book.m4a`（同容器但非有声书章节）
- **THEN** 行为与现状完全一致（普通媒体条目，无章节解析）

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

### Requirement: 章节虚拟轨与整本吸收

有章节 m4b：整本 MUST 被**吸收**（不入 entry_index），章节虚拟轨 MUST 入库（uri = `<整本uri>#track_<startMs>`，与 CUE 虚拟轨同一形态，displayName = 章节名），归属该书作品（1 作品 = 1 本书）。章节名为空时 MUST 以「第 N 章」兜底。

#### Scenario: 章节虚拟轨生成

- **WHEN** `book.m4b` 解析出 3 章（0ms/3600000ms/7200000ms，名「第一章/第二章/第三章」）
- **THEN** 生成 3 条虚拟轨（uri 分别为 `#track_0`/`#track_3600000`/`#track_7200000`），整本不单独显示为媒体条目，作品归属该书

#### Scenario: 空章节名兜底

- **WHEN** chpl 某章节无名称文本
- **THEN** 该章节名显示为「第 N 章」（N 为章节序号）

### Requirement: 播放与进度

章节虚拟轨播放语义 MUST 与 CUE 虚拟轨完全一致：播放 = 顺序播章（虚拟轨队列连续）；进度按章锚点（虚拟轨 uri 反查作品，work 级）；搜索按章节名可命中；内容文件列表仍显示整本 m4b 文件。

#### Scenario: 顺序播章与进度锚点

- **WHEN** 用户播放某 m4b 作品的第 2 章并退出
- **THEN** 重进恢复至第 2 章对应位置（虚拟轨 uri 定位，work 级进度），不丢失

#### Scenario: 搜索章节名

- **WHEN** 搜索「第三章」
- **THEN** 命中该书第 3 章虚拟轨（曲目结果）

### Requirement: ALAC 编码标记不支持（本版范围调整）

ALAC 编码的 m4b MUST 正常识别/入库/浏览；播放时若解码失败（设备无 audio/alac 解码器），App MUST 明确提示「此 m4b 可能为 ALAC 编码，当前版本暂不支持播放」。AAC m4b 播放 MUST 维持当前 MediaCodec 栈不受影响。范围调整依据（已核实）：评审拟引入的 `media3-decoder-alac` 依赖在 Google Maven / Maven Central 均不存在；Media3 无内置 ALAC 软解；全设备可播需第三方 FFmpeg 扩展，用户拍板本版标记不支持、后续单独排期。

#### Scenario: ALAC m4b 播放提示

- **WHEN** 在无 audio/alac 解码器的设备播放 ALAC 编码的 m4b（整本或章节虚拟轨）
- **THEN** 播放停止（isPlaying=false）且显示事件消息「此 m4b 可能为 ALAC 编码，当前版本暂不支持播放」

#### Scenario: AAC m4b 正常播放

- **WHEN** 播放 AAC 编码的 m4b 章节虚拟轨
- **THEN** 正常出声（当前 MediaCodec 栈），不出现 ALAC 提示

#### Scenario: 切歌/重试清除提示

- **WHEN** ALAC 提示后用户切换曲目或重试播放
- **THEN** 提示状态被清除，不残留

### Requirement: CUE 联动

`CueIndexer.WHOLE_EXTENSIONS` MUST 增 `"m4b"`：cue 引用 .m4b 整轨的同名扩展名探测可定位。

#### Scenario: cue 引用 m4b 整轨

- **WHEN** 目录内 `book.cue` 的 FILE 声明引用 `book.m4b`
- **THEN** 同名探测可定位该整轨，cue 解析成功时正常吸收并生成虚拟轨
