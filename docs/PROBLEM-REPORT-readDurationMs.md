# 问题报告：Mp4IlstReader.readDurationMs mvhd 偏移错误（v2.2.18 引入）

> 状态：已实施（v2.2.22 内补丁，versionCode 119；337 用例全绿）
> 定位：`app/src/main/java/com/booklistener/booklistener/core/Mp4IlstReader.kt` `readDurationMs`（约第 43-60 行）
> 证据等级：全部已核实（代码逐行核对 + 7 个测试 fixture 实测 + 合成 v1 文件实测 + git 历史核对）

## 1. 现象

m4a/mp4/alac/m4b 列表与作品的**时长列不正确**：

| mvhd 版本 | 当前代码输出 | 实际应为 |
|---|---|---|
| version 0（主流，iTunes 常见） | 恒 **256000ms（4:16）** | 文件真实时长 |
| version 1（64 位时间戳） | 恒 **0ms** | 文件真实时长 |

`readDurationMs` 自 v2.2.19（MP4 容器移除 Media3）起是 MP4 容器**唯一**的时长来源，此问题完全暴露。

## 2. 根因（代码级定位）

```kotlin
val mvhd = findBox(buf, MOOV, MVHD) ?: return null
val base = mvhd.first + 8 // ← 错误：多跳 8 字节
val version = buf.u8(base)
```

`findBox` 对链尾 box 返回的是**内容起始**（= box_start + 8，即 version/flags 位置），代码里 `mvhd.first + 8` 又跳过了 8 字节，导致：

- **version 读错位置**：读到 v0 的 `modification_time` 首字节（通常 0；v1 文件则读到 `creation_time` 第 5 字节 0xE5/0x00），**永不等于 1 → v1 分支成为死代码**；
- **v0 分支（base+12 / base+16）**：实际读到标准 mvhd 的 `rate`（固定 0x00010000=65536）与 `volume`（固定 0x01000000=16777216）→ 恒 `16777216*1000/65536 = 256000ms`；
- **v1 文件**：同样走 v0 分支，`timescale` 恰好落在 v1 的真实 timescale（碰巧对），`duration` 落在 64 位 duration 的**高 4 字节**（真实时长 < 2³² 时恒 0）→ 恒 0ms。

对照证据（同文件内正确写法）：`Mp4ChapterReader.readMdhdTimescale` 用 `boxStart = mdhd.first - 8` 显式回退到 box 起始、再 `+8` 读 version/flags（第 102-108 行）——与 readDurationMs 的 `+8` 方向相反，恰证 `findBox.first` 是内容起始。仓库内**仅此一处**偏移错误。

## 3. 实测验证

对全部 7 个测试 fixture（均为 v0 mvhd）模拟两种算法：

| fixture | 真实时长（修正后） | 当前代码 | 对照 |
|---|---|---|---|
| probe_base.m4a | 31000ms | 256000ms | ✗ |
| probe_custom2.m4a | 31000ms | 256000ms | ✗ |
| probe_ff_pair / cross / lower / nameonly / partonly | 60000ms | 256000ms | ✗（5 个） |

合成 v1 mvhd（timescale=44100、duration=6_627_943，真实 ≈150.3s）：

| 算法 | 输出 | 对照 |
|---|---|---|
| 当前代码 | 0ms（v0 分支误读 duration 高字） | ✗ |
| 修正后 | 150293ms | ✓ |

修正后各 fixture 输出与探针生成参数完全一致。

## 4. 影响面（已核实消费方）

| 消费点 | 影响 |
|---|---|
| `entry_index.durationMs`（曲目行） | 列表/详情时长显示错误（v0 恒 4:16、v1 恒 0:00） |
| m4b 章节虚拟轨 `durationMs = wholeDuration - ch.startMs`（ScanCoordinator.kt:322-336） | v1 文件为 `0 - startMs` → **负值**入库；v0 文件为 `256000 - startMs` 错误正值 |
| `works.totalDurationMs` 求和（WorkBackfill/SavedEntry） | 作品总时长错误 |
| `MIN_AUDIO_DURATION_MS`（30s 短音频过滤，ScanCoordinator.kt:150-153） | 当前不误杀（0/256000 均不在 1..<30000）；修正后真实 <30s 的 v1 文件将被按设计过滤——属预期行为 |
| 播放器实际时长 | **不受影响**（播放器从 Media3/MediaCodec 自身取时长） |

## 5. 引入历史与测试覆盖缺口

- v2.2.18（`c8cfd95`）引入 readDurationMs，提交说明写「实测该 m4a 正确解析出 256000ms(4:16)」——**该值实为 rate/volume 常量误读**，当时作者把常量当成了正确结果；
- v2.2.19 移除 Media3 后该函数成为 MP4 唯一时长来源；
- 测试覆盖空白：`readDurationMs` **无任何专用断言**，flow 测试仅断言「非 null」（256000 恒满足），故长期未被发现。

## 6. 修正方案

单行根因修正 + 注释更新（分支内偏移相对 base 已是正确值，无需动）：

```kotlin
// 改前：val base = mvhd.first + 8 // 跳过 size+type → version/flags
// 改后：mvhd.first 即内容起始（version/flags），分支偏移直接相对它
val base = mvhd.first
val version = buf.u8(base)            // v0: 0；v1: 1
// v0: timescale=u32(base+12) duration=u32(base+16)
// v1: timescale=u32(base+20) duration=u64(base+24)
```

同时补齐验证：
1. flow 测试恢复/新增时长断言（probe_ff_* 断言 60000ms，锁定 v0 分支）；
2. **新增 1 个 v1 mvhd 探针**（probe_ff_v1.m4a，timescale/duration 已知）→ flow 断言，锁定 v1 分支（当前零覆盖）；
3. 全量 UT 回归（现有 336 用例；probe_base/probe_custom2 修正后 31000ms ≥ 30s 过滤线，仍正常入库，无回归预期）。

## 7. 注意

- 修正属于**用户可感知行为变更**（所有 MP4 容器时长列、m4b 章节时长）；存量数据时长不迁移，重扫生效；
- 不改动其他解析逻辑（本次仅 readDurationMs 一行）。
