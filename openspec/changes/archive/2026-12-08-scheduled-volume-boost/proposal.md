# 定时播放：音量提升开关与新建/编辑页分离（v2.2.30）

## Why

两条真实问题：

1. **媒体音量为 0 时"到点播放"等于没响。** 旧实现的"音量上限"是对设备当前媒体音量打折（`player.volume` 是 0–1 乘法因子，走 `STREAM_MUSIC`），媒体流本身为 0 时乘出必为 0，用户看不到任何异常。
2. **新建与编辑共用一个页面、且"添加即落库"。** 点「添加闹钟」会立刻在清单里留下一条未选作品、听不了的半成品，返回键也要靠删除来收尾。

## What Changes

- 每条闹钟新增 **音量提升开关**（`boostEnabled`）与 **目标音量**（`boostTargetPercent`，10–100%，步进 5%）。
  - 开：起播前把系统媒体音量抬到目标百分比，播完/暂停/被接管/服务销毁时恢复原值；进程被杀留下的残留由服务启动时的 `restoreStale` 兜回。
  - 关：完全跟随系统媒体音量，旧的"音量上限"不再暴露在 UI（字段保留，老数据原值不动，新建默认 100）。
- **只动 `STREAM_MUSIC`，不碰勿扰与静音模式**：不走 `STREAM_ALARM`、不改 ringer mode。被勿扰或系统策略拒绝时不生效，UI 文案明说。
- 设置页 **新建页与编辑页彻底分离**：新建页是提交式（点「创建闹钟」才落库，返回即丢弃，未选作品时按钮禁用并写明前置条件）；编辑页是即时保存（改一次落一次并重排该条闹钟）。
- 两个页面共用一套字段组件，分区为「触发 / 内容 / 出声」三组。

## Impact

- 新增 `player/VolumeBoostController.kt`（媒体流音量补偿的唯一出口）。
- 触及 `core/ScheduledPlaybackPlan.kt`（字段与 JSON）、`player/PlaybackLauncher.kt`（起播前补偿）、`player/PlaybackController.kt`（停止/接管时还原）、`player/MediaPlayService.kt`（启动兜底与销毁还原）、`ui/PlayerViewModel.kt`（`createScheduledAlarm` + 当前媒体音量）、`ui/SettingsScreen.kt`（三页结构与出声组）。
- 权限不变（沿用 `MODIFY_AUDIO_SETTINGS`）。
- 版本 2.2.30 / 128。
