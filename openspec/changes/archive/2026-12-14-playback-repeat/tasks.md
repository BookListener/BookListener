# Tasks

- [x] `core/RepeatSettings.kt`：`RepeatScope` / `RepeatMode` / `RepeatSettingsStore`（`repeat_scope` 新键，`repeat_mode` 沿用 v1.6.7）
- [x] `core/PlaybackCompletionStore.kt`：work / series 单位键、`isCompleted` / `markCompleted` / `clear`，prefs StringSet
- [x] `player/SeriesQueueBuilder.kt`：同条目 + 归一化系列名匹配、按系列序号排序、`getWorksByEntry` 按 workId 去重、跳空专辑计数、逐专辑封面
- [x] `ScheduledPlaybackPlan`：`AlarmTargetType`、`seriesKey`、JSON `target` / `series`、旧数据默认 ALBUM
- [x] `ScheduledPlaybackQueue`：系列目标构建、系列进度取最近更新专辑、完成态回系列首条、逐轨封面、`unitKey` / `unitLabel`
- [x] `PlaybackLauncher`：`resolveAll` 逐轨封面版、同单位不打断（`applyScheduledAudio`）
- [x] `PlaybackController`：`STATE_ENDED` 按 ownerId 记完成、起播清标记、`applyScheduledAudio`
- [x] `PlayerViewModel`：`repeatScope` 状态与 setter、`seriesQueue()` 范围感知、完成标记 init
- [x] `SettingsScreen`：播放循环子页（模式 + 范围）、目标选择页（系列 / 专辑）、目标行循环说明、清单目标标签
- [x] 中英文案 27 条；`SeriesRepeatFlowTest` 7 用例；**383 用例全绿**
- [x] ADR-0004（完成标记记在单位上）、ADR-0005（范围决定队列构成）、SPECS §十三.8 反转 + §十七.9
- [x] 版本 2.2.33 / 131；`assembleDebug`；归档
