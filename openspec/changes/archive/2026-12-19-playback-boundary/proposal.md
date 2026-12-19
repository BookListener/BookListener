# 修复列表循环不生效与队尾不可换曲

## Why
设置页显示「列表循环 + 专辑范围」，实际专辑播到最后一首即停止，且在最后一首点「下一曲」无反应。

两部分根因：
1. 循环模式存在两份状态：UI 读 `player_prefs`，播放器读 `PlaybackController._repeatMode`（进程内默认 OFF）。进程重建后没有任何路径把持久化值下推给播放器，于是"设置页显示列表、播放器按顺序"。
2. 上一曲/下一曲直接调 `Player.next()/previous()`，队尾行为取决于 Media3 内部实现，在 OFF 下为 no-op，用户感知为"按钮坏了"。

## What Changes
- 播放器 attach 后按 `RepeatSettingsStore.mode` 对齐循环模式；`PlayerViewModel` 初始化时同样对齐一次。
- 新增 `RepeatNavigation` 纯函数决定队首/队尾导航：顺序不动作、列表回绕、单曲手动换曲照常但不环绕。
- 不改队列构成、不改完成标记、不改自动推进（仍由 Media3 负责）。
