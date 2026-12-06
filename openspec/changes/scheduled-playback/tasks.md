## 01-schedule-store
# 实施：计划数据与持久化

## 任务

- [x] 1.1 `core/ScheduledPlaybackPlan.kt`：数据类（enabled/hour/minute/workId/startMode/fadeInSeconds/volumeCapPercent）+ prefs 读写（键前缀 `scheduled_playback_`）。
- [x] 1.2 作品可选取值域：仅本地条目来源的作品（`SavedEntry.sourceType == LOCAL`），网盘作品不入选。

## 验收

- 计划写入/读取往返一致；非法值（hour 越界、workId 不存在）读取时回落为关闭态。

## 02-scheduler
# 实施：闹钟调度与重排

## 任务

- [x] 2.1 `player/ScheduledPlaybackScheduler.kt`：`setAlarmClock` 写入 + `cancel`；`canScheduleExactAlarms()` 守卫，未授权走 `setAndAllowWhileIdle` 降级分支。
- [x] 2.2 `ScheduledPlaybackReceiver` 之外新增 `RescheduleReceiver`（或合并为同一 receiver 的多个 action）：`BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` / `TIME_SET` / `TIMEZONE_CHANGED` / `ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` → 只重排，不播放。
- [x] 2.3 manifest：声明 `SCHEDULE_EXACT_ALARM`、`RECEIVE_BOOT_COMPLETED` 与两个 receiver 的 intent-filter。

## 验收

- Robolectric `ShadowAlarmManager` 断言：写入类型为 `ALARM_CLOCK`；开机广播后仅重排、无服务启动；撤权后走不精确分支。

## 03-playback-launcher
# 实施：队列重建下沉为 PlaybackLauncher

## 任务

- [x] 3.1 `player/PlaybackLauncher.kt`：`fun startWork(context, workId, startMode)` —— works 读取 → `allSongs` → `FolderProgressLogic.resolveStart` → `repo.resolver.resolve`（含虚拟轨整轨拆分）→ 封面 → `MediaPlayService.start()` → `PlaybackController.setQueue(autoPlay = true)`。
- [x] 3.2 `PlayerViewModel` 的 `resumePlaybackOfEntry` / `enterAlbumWithRecord` / `playAlbumFrom` 改为复用 Launcher（保留各自的 autoPlay 语义差异，抽 `autoPlay` 参数）。
- [x] 3.3 禁止在 Receiver 内出现数据库/解析代码。

## 验收

- 既有 `PlaybackFlowTest` / `AlbumFlowTest` 全绿（入口改道不改行为）；新增 `ScheduledPlaybackFlowTest` 覆盖"冷启动按 workId 建队列并播放"。

## 04-trigger
# 实施：到点触发链路

## 任务

- [x] 4.1 `ScheduledPlaybackReceiver`：`goAsync` + 后台线程执行，读计划 → 过期判定（>10 分钟放弃并提示）→ 未授权分支发通知 → 已授权分支调 `PlaybackLauncher.startWork`。
- [x] 4.2 作品失效分支：发说明通知，计划保留但标记 `invalid`。

## 验收

- 进程被杀场景（Robolectric 独立进程模拟 + 真机）到点能起服务并播放；作品删除场景不崩、有通知。

## 05-fade-focus
# 实施：渐入与音频焦点

## 任务

- [x] 5.1 `MediaPlayService`：到点播放走 3 秒音量渐入（协程 100ms 步进到 min(计划上限, 当前媒体音量)），普通点播不加渐入。
- [x] 5.2 焦点监听器补实现：`LOSS`/`LOSS_TRANSIENT` → `pause()`；`GAIN` 不自动 `play()`。
- [x] 5.3 焦点申请失败 → 不播放 + 通知；到点播放的通知增加"停止"action。

## 验收

- 通话中到点不出声且有通知；渐入曲线在 3 秒内单调上升至上限。

## 06-sleep-timer-migration
# 实施：定时关闭迁入播放服务

## 任务

- [x] 6.1 `player/SleepTimerController.kt`：一次性（毫秒/播完本章）与全局（分钟，播放起始重置）两套计时，按 `elapsedRealtime` 计算剩余；由 `PlaybackController` 持有（与播放器同生命周期，不从属于 ViewModel）。
- [x] 6.2 `PlaybackController` 持有 controller，到点 `pause()` 并推一条事件；状态经 `sleepTimer.remainingMs / onceKind / onceMinutes` 暴露，ViewModel 以同名属性派生。
- [x] 6.3 `PlayerViewModel` 删除 `sleepOnceJob` / `globalSleepJob`，改为转发调用 + 读状态（`combine(remainingMs, onceKind)` 派生模式）；`SleepTimerSheet` 与设置页取值路径保持。

## 验收

- 退出 Activity 后计时器仍到点暂停；既有定时关闭用例改入口后全绿；Doze 场景剩余时间正确（可注入时钟验证）。

## 07-settings-ui
# 实施：设置页「定时播放」子页

## 任务

- [x] 7.1 `SettingsScreen.kt`：主页新增"定时播放"入口（`AppIcons.Timer`、desc 显示"每天 07:00 · 关闭/开启"）。
- [x] 7.2 子页：开关 / 时间选择 / 作品选择 / 起始方式（续播·第一章）/ 音量上限 / 授权状态行（含跳转）/ 下次触发时间。
- [x] 7.3 `MessageCatalog` 补齐中英文案；结构对齐缓存子页（返回箭头 + titleMedium + 说明 + 配置项）；列表行加 `HorizontalDivider`。

## 验收

- 子页结构与缓存子页一致；未授权时状态行可点击跳转并在返回后刷新；深色模式与中英文均正常。

## 08-version-archive
# 实施：版本、回归、文档、归档

## 任务

- [x] 8.1 `app/build.gradle`：versionCode 124 / versionName 2.2.26。
- [x] 8.2 全量 UT 回归 + debug APK 构建（`JAVA_HOME=/home/user/tools/jdk-21.0.12.1+1 ./gradlew assembleDebug -q`）。
- [x] 8.3 SPECS.md 新增"十七、定时播放与定时关闭归属"章节（计划绑定 workId、闹钟授权与降级、计时器归属服务、渐入与焦点）。
- [x] 8.4 真机验证清单：Android 17 静默失败用例、Doze 后到点、通话中到点、进程被杀到点、开机重排。
- [x] 8.5 git 提交（带 BookListener 身份）+ `openspec archive scheduled-playback --yes`。

## 验收

- APK versionCode 124；用例全绿；真机清单逐项通过；归档完成、工作区干净。

## 实施记录（v2.2.26）

- 8 个任务块全部完成，`openspec validate scheduled-playback --strict` 通过，351 个单测全绿。
- 与提案的两处偏差（已同步进 spec）：计时器落点是 `PlaybackController`（播放层进程单例，与 ExoPlayer 同生命周期）而非 `MediaPlayService` 类内——行为等价，且能在无 Service 的 Robolectric 用例里验证；渐入同理，落在 `PlaybackController.startScheduledQueue`。
- 新增用例：`flow/ScheduledPlaybackFlowTest`（续播定位 / 第一章 / 网盘作品被拒 / 作品缺失失败）；`SleepTimerTest` 增加用例间计时器清理（计时器改为进程单例后必须隔离）。
