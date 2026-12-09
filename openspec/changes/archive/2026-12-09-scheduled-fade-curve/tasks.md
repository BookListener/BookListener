# Tasks

- [x] `FadeCurve`：幂曲线 + 起点 6% + 档位归一（<10 秒视为老数据 → 30 秒）
- [x] `PlaybackController.fadeIn` 按曲线爬升，100ms 一步
- [x] 中止条件：用户调音量（`userAdjusted`）、停止出声、接管播放、detach
- [x] `SettingsScreen` 出声组加「渐入时长」四个档位（10/30/60/120 秒），新建/编辑都生效
- [x] 中英文案 6 条；`FadeCurveTest` 4 用例；UI 测试补渐入行断言
- [x] 全量单测 368 通过；`assembleDebug`；版本 2.2.31 / 129
