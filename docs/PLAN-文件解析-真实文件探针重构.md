# 文件解析「真实文件驱动」重构方案（草稿，待审阅）

> 状态：草案 · 范围与边界已与用户确认 · 未实施
> 触发：freeform 结构性冲突根因（手工探针与真实生态脱节）；按「真实工具生成真实结构文件做 DT」思路全量推广

## 一、背景与根因

- freeform 冲突根因（已实测，字节级）：`Mp4IlstReader.parseFreeForm` 只认 `\0issuer\0name\0value` 手工串联格式，而 mutagen/iTunes/Plex/ABS 写的是 MP4 标准 `mean/name/data` 三子原子——解析器曾仅以**手工构造探针**验证，与真实生态脱节。
- 9 个 `dt_*` 真实探针（mutagen 生成）已验证「真实文件驱动」有效，**但生成脚本当时未入库**（git 中无 `*.py` 生成器，仅 skill 脚本），探针不可复现。
- 本轮目标：把「文件解析」全部解析模块的测试驱动统一迁移为**真实工具生成**，生成脚本入库可复现；**不改解析实现代码**。

## 二、已确认的边界（用户拍板）

1. 范围 = 全部解析模块：`Mp4IlstReader`（标签/freeform/stik/时长/封面）、`Mp4ChapterReader`（章节）、`MetadataExtractor`（mp3/flac/ogg）、`MoovLocator`（定位）、`CueIndexer`（补真实样本）。
2. 畸形容错 = 「真实文件 + 受控字节破坏」，不再纯手工拼 box。
3. 实现层 = 不重写，只重构测试/验证驱动 + 新增探针生成脚本。

## 三、关键能力实测（证据）

| 能力 | 结论 | 方式 |
|---|---|---|
| MP4 标签（©/freeform/stik/数值原子） | ✅ 已验证 | mutagen 1.48.1（9 个 dt_* 实证） |
| 封面 covr | ✅ 可行 | mutagen covr 写入 |
| 时长 v0/v1 mvhd | ✅ 已部分实证 | dt_v1 真实（v1）；v0 需补 |
| m4b 章节 | ✅ 可行（本轮实测） | **ffmpeg**（`-map_metadata` + FFMETADATA，实测产出 chpl+tref/chap，10KB）；**mutagen 章节写入有 bug 不可用**（`Chapter(start,title)` 报 NoneType） |
| mp3 ID3 | ✅ 可行 | mutagen ID3v2.3/2.4 |
| CUE | 文本层 | python 生成 UTF-8/GBK 编码真实样本 |
| 畸形/超大文件 | ⚠️ 不可真实生成 | 受控破坏 / 保留构造（1GB 级 moov 尾部） |

## 四、模块迁移映射

| 模块 | 现状驱动 | 目标驱动 | 生成器 |
|---|---|---|---|
| Mp4IlstReader 标签/freeform/stik | probe_custom2（真实+**手工注入**）+ dt_* | 纯 mutagen 真实（清除手工注入） | gen_mp4_tags.py |
| readCover 封面 | 手工构造 jpeg/png box | covr 真实文件 | gen_mp4_tags.py |
| 时长 v0/v1 | dt_v1（v1） | + v0 真文件 | gen_mp4_tags.py |
| Mp4ChapterReader 章节 | **全手工构造字节**（9 场景） | ffmpeg 真实 chpl + iTunes 章节表 | gen_chapters.py |
| MoovLocator | 构造 3MB mdat | 真实 faststart / 非 faststart 文件 + 超大尾部构造保留 | gen_chapters.py + 保留 |
| MetadataExtractor mp3 | probe_txxx（真实） | + ID3v2.3/v2.4 变体 | gen_id3.py |
| CueIndexer | 字符串构造 | + 真实 UTF-8/GBK cue 样本 | gen_cue.py |
| TagFields flow | dt_* 已真实 | 不动 | - |

## 五、探针生成脚本架构

新增 `tools/probe-gen/`（python + README，幂等可重跑）：

- `gen_mp4_tags.py` — 标签矩阵：© 标准原子、freeform `----`（多命名空间/大小写/降级组合）、stik、trkn/disk、covr 封面、时长 v0/v1
- `gen_chapters.py` — ffmpeg 章节 m4b：chpl 型（ffmpeg 默认）、iTunes 章节表型、无章节对照
- `gen_id3.py` — mp3 ID3v2.3 / v2.4、TXXX 规范 \0 帧 / 冒号风格帧
- `gen_cue.py` — UTF-8 / GBK 编码 cue 真实样本
- `gen_malformed.py` — 受控破坏：对**真实文件**做字节改写（junk 前导、截断、畸形 box、坏 mvhd），不再手工拼 box

生成文件落 `app/src/test/resources/tagprobe/` 进 git；脚本进 git。每个探针文件在测试注释中保留「生成器 + 参数」。

## 六、风险与保留项（明确披露）

1. mutagen 1.48.1 章节写入 bug → 章节一律 ffmpeg 生成（已验证）。
2. 超大 moov 尾部定位（1GB 级）→ 保留手工构造（真实生成不经济）。
3. 畸形容错 → 受控破坏替代纯构造（同覆盖，真实性更高）。
4. 探针体积：ffmpeg 最小 ~10KB，全矩阵预估 <300KB，可接受。
5. mutagen/ffmpeg 版本行为变化 → README 记录版本，脚本可复现。

## 七、实施步骤（分 4 批，每批全量 UT 回归）

| 批 | 内容 | 迁移测试 |
|---|---|---|
| 批 1 | tools/probe-gen 基建 + gen_mp4_tags（标签/封面/时长 v0） | Mp4IlstReaderTest |
| 批 2 | gen_chapters（ffmpeg 章节） | Mp4ChapterReaderTest |
| 批 3 | gen_id3 + gen_cue | MetadataExtractorTest / CueIndexer flow |
| 批 4 | MoovLocator 真实化 + gen_malformed 受控破坏；清除 probe_custom2 手工注入 | MoovLocatorTest / Mp4IlstReaderTest 收尾 |

验收：全量 UT 全绿；tagprobe 中不再有纯手工构造的「非标」探针；生成脚本 + 探针全部入库。

## 八、版本与 openspec

- **不升版本**：纯测试/验证驱动重构，不改产品行为、不重建 APK（用户确认后可按需调整）。
- openspec change 记录测试基建变更（真实探针矩阵），走 validate → archive。

## 九、待用户拍板

1. 生成脚本目录 `tools/probe-gen/` 是否可接受？（推荐：是）
2. 实施节奏：一次做完全部 4 批，还是先做批 1-2（标签/章节，收益最大）验证后再继续？（推荐：先批 1-2）
3. 不升版本 / 不重建 APK，是否可接受？（推荐：是）
