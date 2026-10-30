---
id: freeform-standard-mean-name-data
status: proposed
title: 自由格式 ---- 原子标准结构解析（mean/name/data）+ 真实文件探针 + stik 宽度兼容（v2.2.22/120）
---

## Why

v2.2.22 系列自由格式优先实现把 `----` 原子的 data payload 按 `\0issuer\0name\0value` 串联解析——该格式**不是 MP4 标准**，只存在于项目手工构造的测试探针。真实生态（iTunes / Plex / ABS / mutagen）写入 `----` 均用标准三子原子结构 `mean`（issuer）/ `name`（字段名）/ `data`（值）。实测：项目解析器对 mutagen 写出的真实文件 freeform 键全部读空（值被误当 issuer、name 缺失 → 丢弃），v2.2.22 的「自由格式优先」链在真实文件上从未生效，系列字段实际恒走 `©ser`/`©sno` 降级（功能侥幸可用）。需按标准结构修正解析，并用真实工具（skill audiobook-m4b-builder 的 mutagen 写入）生成测试文件做验收。

## Context

- 字节级实测（已核实，mutagen 1.48.1 写入 dump）：标准结构 `ilst → ---- { mean(payload=com.apple.iTunes), name(payload=SERIES), data(payload=16B头+值) }`；项目 `parseItem` 只取 `data` 子原子 payload 交给 `parseFreeForm` → `三体` 被拆成 issuer=三体、name=null → 键 `----`、值 null → 丢弃。
- 反向铁证（已核实）：mutagen 加载项目现有手工探针直接 `MP4MetadataError: unpack requires a buffer of 4 bytes`——探针格式非标到参考实现都无法读取。
- 归档 spec 缺陷（已核实）：`openspec/specs/m4a-m4b-series-freeform-priority/spec.md` 场景写「payload = `\0nsA\0SERIES\0三体`」——与代码、探针三者互相矛盾，格式假设从未经真实文件验证。
- DT 附带发现（已核实）：mutagen 写 `stik` 的 data payload 为 **1B** 值，项目 stik 分支用 `u16` 读取越界 → 值 2 被拼成 512（mediaType 解析错误）；iTunes 写 2B、旧工具 4B，需宽度自适应。
- 决策（用户已确认 2026-11-01）：Q1=移除旧 `\0` 串联格式分支，只认标准结构；Q2=版本沿用 2.2.22 / versionCode 120。

## What Changes

1. `Mp4IlstReader`：`----` 解析改标准结构——遍历容器内 `mean`/`name`/`data` 子原子，键 = `----:<mean>:<name>`（mean 缺省 → `----:<name>`），值取 data payload（跳过 8B 头）；删除 `\0` 串联格式分支。
2. 测试资源：用 mutagen（skill 写入语义）生成 9 个真实结构文件 `dt_*`（标准 mean/name/data + v0/v1 mvhd），替换 6 个手工 `\0` 格式探针；flow 测试场景 4-9 切换引用，新增场景 10-12（多命名空间成对 / 纯标准原子降级 / 无系列）。
3. `stik` 解析兼容 1B/2B/4B 值（DT 暴露的宽度 bug）。
4. 文档：归档 spec 场景修正（delta `## ADDED`）；SPECS.md 同步；versionCode 120（2.2.22）；全量 UT；debug APK。

## Q&A

- **Q1（旧格式兼容）**：旧 `\0issuer\0name\0value` 单 data 串联格式如何处理？→ **移除，只认标准结构**（该格式非标准、只存在于项目手工探针、连 mutagen 都无法读取；不留无真实来源的分支）。
- **Q2（版本号）**：本次 freeform 结构修正的版本号？→ **沿用 2.2.22 / versionCode 120**（与 readDurationMs 补丁同批处理）。
