# 实施：m4b 章节名来源修正（text sample 优先）

## 01-parser

- [x] 1.1 `Mp4ChapterReader` 新增 `readTrackTextSamples`：stsz（固定/变长）+ stsc + stco/co64 计算样本偏移；
      16-bit 长度前缀 + UTF-8（BOM 时 UTF-16）；超前缀尾部数据忽略（TN2174）。
- [x] 1.2 章节名 = `text sample.ifEmpty { ilst }`（text sample 优先、ilst 降级兜底）；类注释同步。
- [x] 1.3 `KNOWN_BOX_TYPES` 增 `stsz/stsc/stco/co64`。
- [x] 1.4 `Mp4BoxReader.bytes(offset,len)`（样本文本原始字节读取）。

## 02-tests

- [x] 2.1 真实文件断言：probe_chapters.m4b → 0ms/「第一章」、1000ms/「第二章」（text sample 路径）。
- [x] 2.2 决定性对照：等长篡改 chpl 标题（`CH1_CHPL!`）→ 仍读 text sample 名。
- [x] 2.3 构造覆盖：stsz sample_size=0 变长 + stsc 多 chunk 映射 + 16-bit 前缀外尾部字节忽略 + ilst 并存取 text sample。
- [x] 2.4 保留构造并改注释：ilst 兜底（非标形态）、纯 chpl 回退（ffmpeg 双写）、章节轨无名在 chpl 补名。

## 03-docs

- [x] 3.1 SPECS §十五.2 章节解析优先级（章节名来源 = text sample）+ §十二.4 例外清单（删「章节轨 ilst 名不可真实化」旧表述）。
- [x] 3.2 SPECS §十六.2 `Mp4ChapterReader` 解析链补 text sample 描述。
- [x] 3.3 skill `references/m4b-tag-model.md` §1（章节实质增量）、§5（ffmpeg/mutagen 分工）、§6（255 上限归属）修正。

## 04-release

- [x] 4.1 版本 2.2.25 / versionCode 123（patch，未人工确认不升 minor）。
- [x] 4.2 全量 `testDebugUnitTest`。
- [x] 4.3 debug APK（release/R8 未人工确认不构建）。
- [x] 4.4 openspec validate + archive；git 提交。
