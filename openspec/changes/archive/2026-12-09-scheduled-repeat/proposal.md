# 定时播放：重复日期与一次性闹钟（v2.2.32）

## Why

此前每条闹钟都隐含"每天响"，用户无法做到"只在工作日响"，也无法安排"今晚这一次"。要压成"仅一次"只能响完手动关，容易漏。

## What Changes

- 每条闹钟新增重复规则 `repeatDays`：位掩码，bit0 周一 … bit6 周日；**0 表示只响一次**（"一天都不选"在日历语义上是无效状态，用它承载"仅一次"可少一个字段，老数据自动视为每天）。
- 下一次触发按掩码跳过不响的日子（最多向后找 7 天）。
- 一次性闹钟响过（或确认错过）后自动置为关闭，不再排下一次。
- 触发组新增「重复」行，点击弹出日期选择：7 个星期开关 + 「仅一次」；都不选即仅一次；在"每天"状态下点某一天＝只要这一天。
- 管理页清单第三行显示重复摘要（每天 / 仅一次 / 周一、周三）。

## Impact

- `core/ScheduledPlaybackPlan.kt`（`ScheduledRepeat`、字段、JSON `repeat`、`nextTriggerAt` 掩码化）
- `player/ScheduledPlaybackScheduler.kt`、`player/ScheduledPlaybackReceiver.kt`（一次性用完即关）
- `ui/SettingsScreen.kt`（重复行、选择弹窗、清单摘要）
- 版本 2.2.32 / 130
