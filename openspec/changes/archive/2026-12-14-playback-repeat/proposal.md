# 播放循环：循环模式、循环范围与系列队列（v2.2.33）

## Why

循环功能只剩一个死设置：`repeatMode` 在 v2.0.1 移除 UI 入口后全工程无调用点，实际永远"播完就停"。同时系列只是浏览维度，播放侧没有系列概念，于是"听一部长篇要去点下一卷"。

更严重的是一个真实缺陷：**专辑播完后被设为闹钟，到点不响**。原因是完成态在进度表里落的是末轨尾部位置，到点从末尾起播，几秒内 ENDED。

## What Changes

- 恢复**播放循环**设置子页：循环模式（顺序/单曲/列表）+ 循环范围（专辑/系列），全局生效于普通播放。
- 系列成为合法的播放目标：范围＝系列时按系列序号把**同一条目**内的专辑一次性拼成整队，跨专辑无缝；逐轨带所属专辑封面。不做动态续队（ADR-0005）。
- 新增**循环单位完成标记**（`PlaybackCompletionStore`）：播完的单位下次从第一轨起播，一次起播即清（ADR-0004）。这同时修掉"播完的专辑当闹钟不响"。
- 闹钟目标支持**专辑 / 系列**：目标选择页分「系列 / 专辑」两区；系列目标自带范围（选什么循环什么），全局范围不套用到闹钟。
- 到点时若已在播放**同一循环单位**，只应用音量补偿与渐入，不重建队列。
- 术语固定：「循环模式」/「循环范围」/「循环单位」/「重复日期」四个词各管一件事，写入 GLOSSARY。

## Impact

- 新增 `core/RepeatSettings.kt`、`core/PlaybackCompletionStore.kt`、`player/SeriesQueueBuilder.kt`
- `core/ScheduledPlaybackPlan.kt`（`AlarmTargetType`、`seriesKey`、JSON `target` / `series`）
- `player/ScheduledPlaybackQueue.kt`（系列目标、逐轨封面、完成态回 0）、`player/PlaybackLauncher.kt`（逐轨封面、不打断分支）、`player/PlaybackController.kt`（ENDED 记完成、起播清标记、`applyScheduledAudio`）、`player/MediaPlayService.kt`（初始化完成标记）
- `ui/PlayerViewModel.kt`（范围状态、范围感知队列、完成标记 init）、`ui/SettingsScreen.kt`（循环子页、目标选择页、目标标签）
- 版本 2.2.33 / 131
