# 问题报告：ChplChapterReader 时间戳单位错误（真实 m4b 章节时间点错 10000 倍）

> 状态：已实施（v2.2.24 内补丁，344 用例全绿）
> 定位：`app/src/main/java/com/booklistener/booklistener/core/Mp4ChapterReader.kt` `ChplChapterReader.parseChpl`
> 发现途径：PLAN-文件解析-真实文件探针重构 批 2（ffmpeg 真实章节 m4b 接入 DT 后暴露）
> 证据等级：全部已核实（真实文件字节 dump + mutagen 1.48.1 独立读取交叉验证 + ffmpeg movenc 写入逻辑对照）

## 1. 现象

对 ffmpeg 生成的真实章节 m4b（`probe_chapters.m4b`，第二章 START=1000ms）：
项目解析器读出第二章 `startMs = 10,000,000ms`（应为 1,000ms），**错 10000 倍**。

## 2. 根因（字节级验证）

- ffmpeg 实际写入 chpl 条目 `startTime = 10,000,000`（hex `0000000000989680`），对应 TIMEBASE=1/1000 的 START=1000ms；
- **mutagen 1.48.1 独立读取同一文件**：`chapter.start = 1.0s`（=1000ms）；
- 双工具交叉一致 → **chpl 条目 startTime 单位固定 100ns（1/10,000,000 秒，Nero/ffmpeg/mutagen 生态约定），与 mvhd movie timescale 无关**。

旧实现 `startMs = ts * 1000 / timescale`（按 movie timescale 换算）假设错误；
旧构造测试「startTime=3600000 + timescale=1000 → 3600000ms」自洽但**从未验证真实 chpl**
（手工构造探针与真实生态脱节——与 v2.2.22 freeform 冲突同类问题）。

## 3. 影响面（已核实消费方）

| 消费点 | 影响 |
|---|---|
| `ScanCoordinator` m4b 章节虚拟轨 `#track_<startMs>`（uri 即进度引用） | 真实 m4b 章节虚拟轨 uri 错误（章节时间点错 10000 倍） |
| 章节时长 `nextStart - startMs` / `wholeDuration - startMs` | 章节时长错误/负值风险 |

## 4. 修复

- `parseChpl`：`startMs = ts / 10_000`（`CHPL_NS_PER_MS = 10_000L`，100ns → ms，固定单位）；
  删除 `readMovieTimescale`/MVHD 依赖（chpl 与 mvhd timescale 无关）；
- 构造测试时间戳语义同步改 100ns 单位（`100_000_000L`=10 000ms、`36_000_000_000L`=3 600 000ms），
  断言值不变；`MoovLocatorTest` 尾部场景同改；
- iTunes 章节轨分支（stts 累计 + mdhd timescale，QuickTime 标准语义）不受影响——
  真实 iTunes 章节轨无法在环境生成（mutagen 只读/无 mp4box），该分支仍保留构造，证据等级：推演（标准文档语义）。
