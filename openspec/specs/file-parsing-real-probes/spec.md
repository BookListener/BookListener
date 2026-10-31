# file-parsing-real-probes Specification

## Purpose
TBD - created by archiving change 2026-11-01-file-parsing-real-probes. Update Purpose after archive.

## Requirements

### Requirement: 解析验证探针真实化

App 测试 MUST 以**真实工具生成的真实结构文件**作为解析 DT（`app/src/test/resources/tagprobe/`，生成器 `tools/probe-gen/` 入库可复现）：MP4/m4a/m4b 用 mutagen/ffmpeg、mp3 用 mutagen ID3、CUE 用真实 UTF-8/GBK 编码文件。工具无法真实产出的形态（畸形/截断/前导注入）由 `gen_malformed.py` 对真实文件做确定性字节改写；**禁止手工拼 box 作为解析验证主路径**（违反即解析缺陷，历史教训：freeform `\0` 冲突、chpl 单位）。

#### Scenario: 真实文件 DT

- **WHEN** 解析器测试引用 tagprobe 探针（covr/chpl/id3/cue/moov 定位）
- **THEN** 探针由生成器真实生成（可复现），测试断言真实语义值（魔数/100ns 毫秒/GB18030 中文）

#### Scenario: 受控破坏容错

- **WHEN** malformed_* 探针（真实文件 + 前导注入/尾部截断）输入定位器/解析器
- **THEN** 不抛异常、区间定位容错（重对齐/越界收敛），语义按真实产物断言

#### Scenario: 工具能力边界保留构造

- **WHEN** 形态无真实生成工具（完整 iTunes 章节轨的 ilst 章节名维度：ffmpeg 章节轨不写 ilst、mutagen 章节只读、环境无 mp4box；时间维度 tref/chap+stts 已由 ffmpeg 真实覆盖）
- **THEN** 该场景保留构造并在类注释声明边界与证据等级（推演），SPECS §十二记为规范内例外
