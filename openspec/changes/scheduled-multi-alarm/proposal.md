---
id: scheduled-multi-alarm
status: proposed
title: 定时播放支持多个闹钟 + 管理页 / 编辑页拆分（v2.2.29/127）
---

## Why

v2.2.26 的定时播放只有**一条**计划：时间、作品、起始方式、音量全绑在同一份数据上。实际使用里一条不够——早上 7 点听新闻、晚上 22 点听小说，是两条互不相干的计划。现有子页把"清单"和"表单"混在一页（一进去就是一个巨大的编辑表单），多闹钟场景下这种结构直接失效：无法表达"哪一条"，也无法新增。

本次把数据结构改为闹钟列表，并把页面拆成：**管理页（清单 + 添加按钮）** 与 **编辑页（单条配置）**。

## Context

- 已核实（代码）：`ScheduledPlaybackScheduler` 用固定 `REQ_FIRE = 7321` 的 `PendingIntent`（`FLAG_UPDATE_CURRENT`）。`PendingIntent` 判等只看 requestCode + Intent 的 action/data/component/flag，**不含 extras**——两条闹钟共用 7321 会互相覆盖，这是多条化必须先解决的硬约束。
- 已核实（代码）：`ScheduledPlaybackPlanStore` 单条存 prefs（`scheduled_playback_*`），`ScheduledPlaybackReceiver` 直接读它。
- 已核实（代码）：`PlaybackLauncher.launchScheduled(context, plan)` 与 `ScheduledPlaybackQueue.build(db, workId, startMode)` 只依赖"作品 + 起始方式"，与"有几条闹钟"无关，不需要改队列逻辑。
- 已核实（代码）：`SettingsScreen` 用布尔开关驱动子页（`showScheduled`），没有多级路由；管理页→编辑页用页内状态即可，不引入导航库。
- 已核实（测试）：`I18nResourcesTest` 强约束中英键集一致、英文值不得含中文；`SettingsCardStyleTest` / `LanguageSubpageTest` 断言英文文案，改字串名会破坏它们。

## What Changes

1. **数据**：`ScheduledAlarm(id, enabled, hour, minute, workId, startMode, fadeInSeconds, volumeCapPercent, invalid)`，`ScheduledAlarmStore` 以 JSON 存 `player_prefs`（`scheduled_alarms_v2`），id 单调递增不复用。旧单条计划在首次读取时自动迁移为第一条闹钟。
2. **调度**：`requestCode = 7300 + alarm.id` 保证每条一个独立 `PendingIntent`；广播带 `EXTRA_ALARM_ID`；到点只重排本条，其余不动；`rescheduleAll` 供开机/改时间/升级使用。
3. **触发**：`ScheduledPlaybackReceiver` 按 id 取闹钟，通知 id 也按 id 派生（多条互不覆盖）；失败原因码仍落盘供「上次触发」展示。
4. **页面**：`定时播放` 变成管理页——空态文案 + 闹钟列表（时间 / 作品 / 开关）+ 单独的「添加闹钟」按钮 + 授权与触发诊断；点击一行进编辑页（时间转盘 / 作品 / 起始方式 / 音量 / 启用 / 立即试听 / 删除）。
5. **入口副标题**：从"每天 07:00 · 已开启"改为"N 个闹钟 · 下次 07:00"，没有启用项时只显示条数。

## 决策与取舍

- **删除只在编辑页**：列表行右滑删除容易误触，且与"点击进编辑"手势冲突；编辑页底部一个红色文本按钮，代价是多一次点击。
- **新建即落库**（07:00、未选作品、未启用）：与编辑页"逐项即时保存"一致，不需要"保存/取消"两个语义；未选作品的闹钟在列表里显示"未选择作品"且开关禁用，不会静默占位。
- **不做每条独立的下次触发展示**：管理页只显示全局最近一次，"哪条什么时候响"进编辑页看时间即可，避免列表信息过载。

## Impact

- 影响文件：`core/ScheduledPlaybackPlan.kt`（模型与存储重写）、`player/ScheduledPlaybackScheduler.kt`、`player/ScheduledPlaybackReceiver.kt`、`player/PlaybackLauncher.kt`、`ui/PlayerViewModel.kt`、`ui/SettingsScreen.kt`、中英 `strings.xml`。
- 兼容：旧单条计划自动迁移，用户无需重设。
- 测试：新增 `ScheduledAlarmStoreTest`（迁移/取号/增删/独立更新/`nextAcross`），重写 `ScheduledPlaybackUiTest`（空态 → 添加 → 转盘 → 删除 → 未选作品开关禁用）。
