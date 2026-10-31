---
id: scan-progress-position
status: proposed
title: 扫描进度触发全覆盖 + 主列表按文件夹条目贴行（v2.2.23/121）
---

## Why

扫描进度反馈存在两处不对称：① **刷新（`refreshEntry`）不显示任何进度**——只调 `scan()` 不带 `onProgress`，全程无反馈，完成仅弹一条提示；② **文件夹管理主列表的进度全局置顶**在列表上方，不与文件夹归属对齐——正在扫描/有失败的是哪个文件夹，用户看不出来。经 grill-me 评审定稿位置规则：进度贴到对应的文件夹条目下方。

## Context

- 已核实（代码事实）：`scanFolder`（新增）与 `openManageFolder`（进入内容文件列表自动扫）均带 `onProgress → _scanProgress → ScanProgressModule`；`refreshEntry`（刷新按钮）无 `onProgress`、无 `scanningEntryId`。
- 已核实：`ScanProgressState` 无归属字段，主列表无法按文件夹贴行。
- 已核实（顺带修复）：`scanFolder`/`openManageFolder` 完成时结尾无条件 `_scanProgress.value = null`，把刚设置的失败驻留清空——v2.2.21 的「失败清单驻留」在完成路径实际不生效。
- 评审定稿（grill-me 2026-11-01）：Q1=刷新与新增共用同一状态流/UI 模块；Q2=内容文件列表页进度保持置顶；Q5=主列表进度从顶部挪到对应文件夹条目下方贴行、顶部全局模块移除；Q7=主列表贴行卡片仅汇总展示（`interactive=false`，重试保留在内容文件列表页）；Q6=版本 2.2.23/versionCode 121，走 openspec 流程。

## What Changes

1. `ScanProgressState` 增加 `entryId`（归属文件夹条目 id）；`scanFolder`/`openManageFolder`/`refreshEntry` 三处触发写入。
2. `refreshEntry` 补进度链路：置 `scanningEntryId` + `onProgress → _scanProgress`；完成有失败驻留、无失败消失（与新增一致）。
3. 主列表移除顶部全局 `ScanProgressModule`；`LazyColumn` 按 `scanProgress.entryId == entry.id` 贴行渲染仅汇总卡片（`inlineRow` 对齐行缩进）。
4. 顺带修复：完成路径不再无条件清空 `_scanProgress`（保留失败驻留，语义为「驻留到下次扫描覆盖」）。
5. 版本 2.2.23 / versionCode 121；全量 UT 回归；debug APK。

## Q&A

- **Q1（刷新进度链路）**：与新增共用？→ 是，同一状态流与 UI 模块。
- **Q2（刷新进度位置）**：显示在哪？→ 触发处（内容文件列表页）置顶，与新增一致。
- **Q5（主列表进度位置）**：置顶还是贴行？→ 贴行：进度放在对应的文件夹条目下方，顶部全局模块移除；内容文件列表页保持置顶。
- **Q7（贴行卡片交互）**：可展开重试？→ 否，仅汇总展示；重试保留在内容文件列表页。
- **Q6（版本）**：2.2.23 / versionCode 121。
