# Tasks: scheduled-multi-alarm

## 1. 数据层
- [x] `ScheduledAlarm`（id / enabled / hour / minute / workId / startMode / fadeInSeconds / volumeCapPercent / invalid）
- [x] `ScheduledAlarmStore`：JSON 存 `player_prefs`、`newId()` 单调递增、`upsert` / `delete` / `find`
- [x] 旧单条计划迁移（`scheduled_playback_*` → 第一条闹钟，只迁一次）
- [x] `ScheduledPlaybackTime.nextAcross(alarms, now)`

## 2. 调度与触发
- [x] `requestCode = 7300 + id`，`EXTRA_ALARM_ID` 随广播下发
- [x] `schedule()` 按单条写入；未启用/无作品时 `cancel(id)`
- [x] `rescheduleAll()` 供 BOOT / TIME_SET / TIMEZONE / PACKAGE_REPLACED 使用
- [x] `ScheduledPlaybackReceiver` 按 id 取闹钟；通知 id 按 id 派生；只重排本条
- [x] `PlaybackLauncher.launchScheduled(context, alarm)`（线程约束保持：主线程起播）

## 3. 状态与页面
- [x] ViewModel：`scheduledAlarms` / `nextAt`（全局最近）/ `addScheduledAlarm` / `updateScheduledAlarm` / `deleteScheduledAlarm` / `testScheduledNow(id)`
- [x] 管理页：空态、闹钟列表（时间 + 作品 + 开关）、「添加闹钟」按钮、授权行、下次/上次触发
- [x] 编辑页：时间转盘、作品、启用（未选作品禁用并说明）、起始方式、音量上限、立即试听、删除
- [x] 设置主页入口副标题改为「N 个闹钟 · 下次 HH:mm」
- [x] 中英文案同步

## 4. 验证
- [x] `ScheduledAlarmStoreTest`：取号、增删改、多闹钟独立、旧计划迁移、`nextAcross`、上次触发
- [x] `ScheduledPlaybackUiTest`：空态→添加→编辑页、时间转盘取消不变、删除回空态、未选作品开关禁用
- [x] 全量 `testDebugUnitTest` 通过
- [x] `openspec validate scheduled-multi-alarm --strict`

## 5. 实施记录
- 迁移只在 `scheduled_alarms_v2` 键不存在时触发，迁移后立即写回列表，旧键保留不删（回滚安全）。
- 管理页删除只放编辑页：行点击 = 进编辑，避免手势冲突与误删。
- 已知限制：多条闹钟同时刻到点时会先后起播，后者覆盖前者（ExoPlayer 单例）；未做排队/合并，属于罕见场景，记在 SPECS。
