# scheduled-playback Specification

## Purpose
到点自动开始播放本地作品（定时播放），并在同一服务内承载定时关闭的两套计时器。定时播放的触发、队列重建、出声策略与降级路径必须不依赖 Activity / ViewModel ——到点那一刻进程是冷的，唯一可靠的落点是前台播放服务。

## Requirements

### Requirement: 定时播放计划（单条、作品级）

App MUST 支持任意多条定时播放闹钟（无硬上限），每条字段为 `id`、`enabled`、`hour`、`minute`、`workId`、`startMode`（`RESUME` 续播 / `FIRST` 从第一章）、`fadeInSeconds`、`volumeCapPercent`。每条闹钟的目标对象 MUST 是作品（workId），不得绑定文件夹管理条目或内容文件。`id` MUST 单调递增且删除后不复用。

#### Scenario: 保存计划

- **WHEN** 用户在编辑页选定时间与作品并开启这条闹钟
- **THEN** 该闹钟持久化，且 `ScheduledPlaybackScheduler` 完成一次闹钟写入

#### Scenario: 计划只接受本地作品

- **WHEN** 用户在作品选择器中选择网盘条目的作品
- **THEN** 该作品不出现在可选列表中（只列 `entry.isLocal` 的作品）

#### Scenario: 保存与独立编辑

- **WHEN** 用户编辑其中一条闹钟的时间或作品
- **THEN** 只影响这一条，其余闹钟的时间、作品、启用状态不变

#### Scenario: 旧版单条计划迁移

- **WHEN** 用户从 v2.2.26–v2.2.28 升级，本地已有单条计划
- **THEN** 该计划 MUST 自动成为第一条闹钟，时间/作品/起始方式/音量全部保留，且不得重复生成

#### Scenario: 未选作品的闹钟

- **WHEN** 闹钟尚未选择作品
- **THEN** 它在列表中存在并显示"未选择作品"，但启用开关不可操作，且不写入任何系统闹钟

### Requirement: 精确闹钟调度与重排

App MUST 使用 `AlarmManager.setAlarmClock` 写入每日计划，并在写入前调用 `canScheduleExactAlarms()`。App MUST 在以下时机重排闹钟：`BOOT_COMPLETED`、`MY_PACKAGE_REPLACED`、`TIME_SET`、`TIMEZONE_CHANGED`、`ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED`、计划变更。多条闹钟 MUST 各用独立的 `PendingIntent`（`requestCode = 7300 + id`），广播 MUST 携带闹钟 id；到点 MUST 只重排该条。

#### Scenario: 开机只重排不播放

- **WHEN** 设备重启后收到 `BOOT_COMPLETED`
- **THEN** 仅重排下一次闹钟，不得启动播放服务、不得出声

#### Scenario: 授权被撤销后停止调度

- **WHEN** 用户在系统设置中撤销"闹钟与提醒"权限
- **THEN** App 不再写入精确闹钟，计划行显示"精确度受限"状态，并按降级路径调度

#### Scenario: 两条闹钟不会互相覆盖

- **WHEN** 用户创建 07:00 与 22:00 两条启用中的闹钟
- **THEN** 系统里 MUST 同时存在两个闹钟，修改或删除任一条不得使另一条失效

#### Scenario: 到点只重排自己

- **WHEN** 07:00 的闹钟到点触发
- **THEN** 该条被排到次日 07:00，22:00 的闹钟保持原计划

#### Scenario: 开机与改时间后全量重排

- **WHEN** 设备开机、应用升级、系统时间或时区变化
- **THEN** 所有启用且有作品的闹钟 MUST 被重新写入，未启用或无作品的 MUST 被撤销

### Requirement: 授权降级路径

未获得 `SCHEDULE_EXACT_ALARM` 时，App MUST 降级为 `setAndAllowWhileIdle` 不精确闹钟，到点后 MUST 发送可点击通知（点击后启动播放），MUST NOT 尝试在后台直接启动播放服务（不精确闹钟不享有前台服务启动豁免）。设置子页 MUST 常显授权状态并提供跳转 `ACTION_REQUEST_SCHEDULE_EXACT_ALARM` 的入口。

#### Scenario: 未授权时到点只出通知

- **WHEN** 计划到点且应用未持有精确闹钟权限
- **THEN** App 发出一条"该听书了"通知，不自动出声；点击通知后开始播放

#### Scenario: 用户完成授权后立即生效

- **WHEN** 用户从设置页跳转并授予"闹钟与提醒"权限后返回
- **THEN** App 收到权限状态广播，重排为精确闹钟，计划行状态更新为"精确"

### Requirement: 冷启动触发播放（不依赖 UI）

`scheduled-playback` 触发链路 MUST 为 `ScheduledPlaybackReceiver → MediaPlayService.start() → PlaybackLauncher`，且 MUST NOT 依赖 `PlayerViewModel` 或任何 Activity。队列构建 MUST 与现有播放入口共用同一实现（作品读取 → `allSongs` → 进度定位 → Uri 解析 → 封面解析），不得在 Receiver 内复制一份解析逻辑。

#### Scenario: 进程被杀后到点仍能播放

- **WHEN** 应用进程已被系统回收，闹钟到点
- **THEN** 服务被拉起，队列重建完成并开始播放，通知栏显示当前曲目

#### Scenario: 作品已被删除

- **WHEN** 计划指向的作品在到点时已不存在（条目被删/重扫消失）
- **THEN** 不播放，发一条说明通知，并把计划标记为失效（不自动关闭 `enabled`，由用户决定）

### Requirement: 到点出声策略与音频焦点

到点播放 MUST 以 3 秒音量渐入到计划上限（默认 40%，且不超过当前媒体音量），播放通知 MUST 带"停止"动作。App MUST 响应音频焦点变化：`AUDIOFOCUS_LOSS` / `AUDIOFOCUS_LOSS_TRANSIENT` → 暂停；`AUDIOFOCUS_GAIN` → 不自动恢复播放。焦点申请失败时 MUST NOT 强行出声。

#### Scenario: 通话中到点不叠音

- **WHEN** 计划到点时设备正在通话，音频焦点申请失败
- **THEN** 不播放，发出提示通知，不改动计划

#### Scenario: 渐入生效

- **WHEN** 计划到点且焦点申请成功
- **THEN** 音量在 3 秒内从 0 渐入至上限值，通知同时可一键停止

### Requirement: 定时关闭计时器归属播放层

两套定时关闭（一次性 N 分钟 / 播完本章、全局每次播放重置）MUST 在播放层（`PlaybackController.sleepTimer`，与 ExoPlayer 同生命周期）计时，剩余时间 MUST 按 `elapsedRealtime` 计算，MUST NOT 依赖 `viewModelScope` 存活。UI 读取路径 MUST 与迁移前一致（详情页弹窗选中态、设置页当前分钟数），选项与语义不得变化。

#### Scenario: 退出界面后计时器仍生效

- **WHEN** 用户设定一次性定时关闭后按返回键退出 Activity，播放继续
- **THEN** 到点仍暂停播放，与应用界面是否存活无关

#### Scenario: 深睡后剩余时间正确

- **WHEN** 设定 30 分钟后设备进入 Doze 深度休眠 20 分钟
- **THEN** 恢复后剩余时间按实际流逝计算，不得因 `delay` 挂起而整体延后

### Requirement: 设置页入口与信息架构

设置主页 MUST 新增独立"定时播放"入口（图标 + 文字 + 右箭头），MUST NOT 在主页放置开关；入口副标题 MUST 反映闹钟条数与最近一次触发时间（无启用项时只显示条数）。「定时播放」MUST 是管理页（已有闹钟清单 + 独立「添加闹钟」按钮），单条配置 MUST 收进编辑页；管理页与编辑页 MUST 保持"返回箭头 + 标题（titleMedium）+ 说明 + 配置项"结构。现有"定时关闭"子页结构 MUST NOT 改动。

管理页与编辑页、作品选择页 MUST 可纵向滚动（作品多时列表不得被裁切且无法上滑）。未选作品时启用开关 MUST 置为不可用，且 MUST 在同一行显式说明前置条件，MUST NOT 表现为"点击无反应"。

时间选择 MUST 为点击后弹窗内的双转盘（小时 0–23 / 分钟 0–59），MUST NOT 依赖逐次步进按钮。

#### Scenario: 入口与子页

- **WHEN** 用户进入设置主页并点击"定时播放"
- **THEN** 打开定时播放页面，管理页显示闹钟清单与「添加闹钟」，编辑页显示时间、作品、起始方式、音量上限、启用与授权状态行

#### Scenario: 入口与管理页

- **WHEN** 用户进入设置主页并点击"定时播放"
- **THEN** 打开管理页，列出已有闹钟（时间 + 作品 + 启用开关），并提供「添加闹钟」按钮与授权状态行

#### Scenario: 空态

- **WHEN** 没有任何闹钟
- **THEN** 管理页显示空态提示，点击「添加闹钟」直接进入新建闹钟的编辑页

#### Scenario: 添加与删除

- **WHEN** 用户点击「添加闹钟」
- **THEN** 新建一条默认 07:00、未选作品、未启用的闹钟并进入编辑页
- **AND** 在编辑页点击「删除这个闹钟」后回到管理页，该条消失

#### Scenario: 列表内启停

- **WHEN** 用户在管理页切换某条闹钟的开关
- **THEN** 只改这一条的启用状态并按需写入/撤销系统闹钟；该条未选作品时开关不可操作

#### Scenario: 未选作品时的启用前置条件

- **WHEN** 闹钟尚未选择作品
- **THEN** 启用开关不可操作，且该行显示"选择作品后才能启用"，点击整行进入作品选择

#### Scenario: 作品列表可滚动

- **WHEN** 可选本地作品数量超出屏幕高度
- **THEN** 作品选择页可纵向滚动查看并选中任意作品

#### Scenario: 到点必须真正出声，失败必须可见

- **WHEN** 精确闹钟到点
- **THEN** 起播必须在 application 线程执行（ExoPlayer 线程约束），失败不得只写日志
- **AND** 每次触发的时刻与结果（成功 / missed / no_exact / fgs_denied / failed）落盘，供管理页「上次触发」展示
- **AND** 编辑页提供「立即试听」，复用同一条链路做链路验证

#### Scenario: 时间用转盘选择

- **WHEN** 用户点击时间行
- **THEN** 弹出小时/分钟双转盘弹窗，确定后写回该条闹钟，取消不改变时间
