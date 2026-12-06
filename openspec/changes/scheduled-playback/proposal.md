---
id: scheduled-playback
status: proposed
title: 定时播放（到点自动开始）+ 定时关闭迁入播放服务（v2.2.26/124）
---

## Why

当前只有**定时关闭**（详情页一次性 + 设置页全局两套），缺**定时播放**——到固定钟点自动开始听书。同时两套定时关闭都跑在 ViewModel 层，寿命与播放本身不一致：播放跑在 `MediaPlayService`（前台服务）里，计时器却随 Activity 一起死。

本次一次性补齐两件事：新增定时播放，并把定时关闭的计时器迁到播放服务内，避免出现"关闭半可靠、开启另半可靠"的分裂。

## Context

- 已核实（代码）：`PlayerViewModel.kt:255-313` 一次性定时关闭、`315-341` 全局定时关闭，均为 `viewModelScope + delay(1000)` 递减；Activity finish → ViewModel 清理 → 计时器取消，进程被杀同理。
- 已核实（代码）：`MediaPlayService.kt:167-182` 音频焦点只 `requestAudioFocus`，监听器是空实现 `{ _ -> }`——到点自动出声时会与通话/其他播放器叠音。
- 已核实（代码）：播放链路 `UI → PlaybackController（进程单例，持 ExoPlayer）→ MediaPlayService（MediaSessionService，FGS mediaPlayback）`，首次播放懒启动（`MediaPlayService.start` 4 处调用）；队列 Uri 由入队方 `resolveAll`（`PlayerViewModel.kt:821-835`）先解析。
- 已核实（代码）：冷启动已有"恢复但暂停"骨架——`LastSessionLogic.pickRecent` + `resumePlaybackOfEntry`（`PlayerViewModel.kt:1393-1428`）→ `PlaybackController.prepareFolder(..., autoPlay=false)`。
- 已核实（代码）：manifest 无 `SCHEDULE_EXACT_ALARM` / `RECEIVE_BOOT_COMPLETED`，无 BOOT 接收器；依赖无 WorkManager；无 AlarmManager 使用；`targetSdk 34 / minSdk 26 / compileSdk 37`，Media3 1.4.0。
- 已核实（官方）：精确闹钟需 `SCHEDULE_EXACT_ALARM`，Android 14 起新装默认拒绝、需用户去"闹钟与提醒"授予；`USE_EXACT_ALARM` 仅限闹钟/日历/计时器类，媒体应用带上会被 Play 拒审；"应用调用精确闹钟完成用户请求的动作"是**后台启动前台服务的豁免**；开机后重排重复闹钟是官方标准做法。
- 已核实（官方）：Android 17 起后台音频交互要求"有可见界面或启动一个活跃的非 short 前台服务"，该条不分 targetSdk；额外的 while-in-use 前台服务要求是 targetSdk 37 才强制。→ 本项目 targetSdk 34，到点起 mediaPlayback FGS 再出声是合规路径，但**失败是静默的**（不抛异常），必须真机验证。
- 推演：不精确闹钟不享有 FGS 启动豁免 → 降级路径不能"到点自己起服务"，只能发通知由用户点击（通知点击同样是豁免）。

## What Changes

1. **计划数据**：单条计划 `ScheduledPlaybackPlan`（`enabled` / `hour` / `minute` / `workId` / `startMode = RESUME|FIRST` / `fadeInSeconds` / `volumeCapPercent`），存 prefs。不新增表：绑定对象是作品（workId），续播进度复用 `work_progress`。
2. **调度**：新增 `ScheduledPlaybackScheduler`，用 `AlarmManager.setAlarmClock` + 固定 requestCode 的 `PendingIntent`（`FLAG_IMMUTABLE`）；写入前 `canScheduleExactAlarms()` 守卫。重排触发点：`BOOT_COMPLETED`、`MY_PACKAGE_REPLACED`、`TIME_SET`、`TIMEZONE_CHANGED`、`ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED`、计划自身变更。
3. **触发**：新增 `ScheduledPlaybackReceiver`（`goAsync`）：读计划 → 校验 → `MediaPlayService.start()` → 走队列重建。**不触碰 ViewModel / Activity**。
4. **队列重建下沉**：新增 app 层 `PlaybackLauncher`，把 `works` 读取 + `allSongs` + `FolderProgressLogic.resolveStart` + `resolveAll` + 封面解析封成一条可复用的"按作品建队列并开始播放"，`PlayerViewModel` 与 Receiver 共用（类比 SPECS §四.2 "扫描一律走协调器"：播放队列构建不得散落在各调用方）。
5. **授权与降级**：未授权时**不静默失败**——设置子页常显授权状态并可一键跳转 `ACTION_REQUEST_SCHEDULE_EXACT_ALARM`；未授权期间改用 `setAndAllowWhileIdle`（不精确），到点发"该听书了"通知（点击启动播放），行内标注"可能延后"。
6. **到点行为**：3 秒音量渐入到计划音量上限（默认 40%，且不超过当前媒体音量），通知带"停止"动作；补音频焦点响应——`LOSS` / `LOSS_TRANSIENT` → 暂停，`GAIN` 不自动恢复（沿用 v2.2.3 "恢复由用户手动"的风格）；焦点申请失败（通话中）→ 不播放，发一条说明通知。
7. **定时关闭迁位**：一次性定时与全局定时从 `PlayerViewModel` 迁到 `MediaPlayService`，剩余时间按 `elapsedRealtime` 计算（防 Doze 下 `delay` 漂移），状态经 `PlaybackController` 暴露给 UI。**选项与语义不变**（N 分钟 / 播完本章 / 全局每次播放重置）。
8. **设置页**：新增独立"定时播放"子页（设置主页第 4 个入口，Timer 图标；结构同缓存子页：返回箭头 + 标题 + 说明 + 配置项），"定时关闭"子页不动。主页仍只列配置项、不放开关。
9. **版本**：2.2.26 / versionCode 124（patch，未经人工确认不升 minor）；只构建 debug APK；全量 UT 回归；SPECS.md 同步。

## 范围外（Out of Scope）

- 多计划列表、工作日/一次性计划、计划冲突处理。
- 网盘条目作为计划目标（第二阶段，需显式标注"需联网"）。
- 错过的计划补播、开机后直接播放。
- 用 `USE_EXACT_ALARM` 走免授权路线。

## 默认决定（未单列提问，可推翻）

- **错过不补播**：闹钟晚于计划时间触发（关机/省电）时，超过 10 分钟即放弃并只留一条提示。
- **取 `setAlarmClock` 而非 `setExactAndAllowWhileIdle`**：前者在极端省电下仍会唤醒，代价是状态栏出现闹钟图标、锁屏显示"下次闹钟"。两者都享有 FGS 启动豁免；若图标干扰不可接受，可退回 `setExactAndAllowWhileIdle`。

## Q&A

- **Q1（粒度/绑定）**：单条每日计划，绑 workId，起始二选一（续播 / 第一章）。
- **Q2（授权取舍）**：走精确闹钟 + 降级，绝不用 `USE_EXACT_ALARM`。
- **Q3（目标载体）**：第一版仅本地条目。
- **Q4（出声策略）**：直接播 + 3 秒渐入到音量上限 + 通知可取消；顺带补音频焦点响应。
- **Q5（定时关闭）**：一并迁入 `MediaPlayService`。
- **Q6（设置页）**：独立"定时播放"子页，不与"定时关闭"合并。