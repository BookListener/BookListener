# 单测审计（2026-12-19）

触发：v2.2.35 修的「设置列表循环却播完就停」本应被单测挡住，但没有。全量审计 63 个测试类、408 个用例。

## 结论

测试整体断在**中间层**：大量用例断言 `PlaybackController.repeatMode.value`、VM 的 StateFlow、prefs 往返，这些都对；
但**没有任何一条断言落在最终消费方**（真实 ExoPlayer / AudioManager）上。缺陷恰好全长在这一跳上。

## 五类问题

| 类别 | 具体 | 处理 |
| --- | --- | --- |
| 零断言用例 | `LanguageSubpageTest` 两个"点一下不断言"（注释自称 Robolectric 不支持） | 删除。Robolectric 确实不实现 LocaleManager 写入，写不了真断言就不该留绿；语言生效归真机验收 |
| 假覆盖 | `RepeatModeTest` 断言"已同步到控制器"= 只查了进程内字段；`persistedAcrossInstances` 只查了 VM 读 prefs | 新增 `RepeatModeWiringTest`：prefs → 控制器 → **真实 ExoPlayer**，含速度同类缺陷 |
| 接线无人守 | 服务/启动入口"忘了调用"这类 bug 纯逻辑测试恒真（历史上已发生 3 次：完成标记 init、虚拟轨 reattach、循环模式） | 新增 `PlaybackWiringContractTest`：对**去注释后的源码**断言 5 个关键调用点 |
| 模块零覆盖 | `VolumeBoostController`（直接改系统音量、带"不穿越静音/勿扰"硬约束）0 用例 | 新增 7 例：提升/不压低/还原/尊重用户手动/残留还原/无记录不动/静音隔离 |
| 死 API 被测试 | `cycleRepeatMode()` 无任何 UI 调用者，却有 1 个用例自称覆盖"循环切换" | 保留代码，标注该用例不代表用户路径；设置页真实入口是 `setRepeatMode` |

## 新测试经过变异验证

把 `attachFromSettings` 里的循环模式恢复删掉、并让服务退回裸 `attach`，
`RepeatModeWiringTest` + `PlaybackWiringContractTest` 共 **5 条失败**（15 条中），确认不是空转。

## 补测顺带发现的真缺陷

`VolumeBoostController.restore` 优先用静态 `appContext`，跨 Application 重建后会拿着新 context 读写旧 prefs，
还原静默失效（实机表现：某次补偿没还原）。已改为「显式 context 优先」。

## 规则（写入 SPECS）

新增一个会影响播放/系统状态的值时，必须有一条断言落在**最终消费方**（ExoPlayer / AudioManager），
只断言中间字段视为未覆盖。
