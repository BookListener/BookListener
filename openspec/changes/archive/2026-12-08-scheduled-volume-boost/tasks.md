# Tasks

- [x] `VolumeBoostController`：读当前百分比、按目标 `setStreamVolume(STREAM_MUSIC)`、可还原、`restoreStale` 兜残留、`isVolumeFixed` 跳过
- [x] `ScheduledAlarm` 增加 `boostEnabled` / `boostTargetPercent`；`volumeCapPercent` 默认改 100；JSON 读写与旧数据迁移
- [x] `PlaybackLauncher` 起播前按开关补偿；开启时相对系数固定 100%
- [x] `PlaybackController` 在停止出声 / 用户接管 / detach 时还原；`MediaPlayService` 启动兜底 + 销毁还原
- [x] `PlayerViewModel.createScheduledAlarm`（创建即启用）+ `mediaVolumePercent`
- [x] `SettingsScreen` 拆为管理页 / 新建页 / 编辑页；出声组条件展开（开关 → 风险文案 → 目标音量滑条 + 当前音量参照）
- [x] 中英文案 15 条；UI 测试重写为 6 个用例
- [x] `testDebugUnitTest` 全绿（364 用例）；`assembleDebug`
- [x] 版本 2.2.30 / 128；SPECS 同步；归档
