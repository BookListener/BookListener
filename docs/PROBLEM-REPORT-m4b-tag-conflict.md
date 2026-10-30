# 排查报告：audiobook-m4b-builder 打 tag 方式 与 BookListener 解析方式 的兼容性

> 日期：2026-10-30 ｜ 项目版本：v2.2.22（versionCode 118）
> 排查对象：`skills/audiobook-m4b-builder`（tag_m4b.py，mutagen 1.48.1） ↔ 项目解析层（Mp4IlstReader / TagFields）
> 证据等级标注：**已核实**（代码/字节级实测）、**推演**（基于代码路径推导）、**推断**（间接依据）

---

## 一、结论（先给答案）

**存在一处结构性冲突（核心）：freeform `----` 系列标签的"写入格式"与"解析假设"不一致。**

- skill 用 mutagen 写出的 `----:…:SERIES` 是 **MP4 标准 mean/name/data 三个子 box** 结构（已实测）；
- 项目 `Mp4IlstReader.parseFreeForm` 只认 **data payload 内 `\0issuer\0name\0value` 三段串联** 的写法（已实测：该格式目前只存在于项目测试探针 `probe_ff_*.m4a`，为手工构造）；
- 复刻项目解析逻辑对两种文件实测：mutagen 文件解析出的 freeform 键值 = **空**；项目测试探针 = 正常。

**功能层面侥幸可用**：skill 同时写入 `©ser`/`©sno` 冗余原子，项目走降级链（series←`©ser`、seriesNumber←`©sno`）仍能聚合排序。但 v2.2.22 规格的"freeform 首选 + 命名空间同源配对"在 mutagen 产出的 m4b 上**永不触发**，`com.booklistener` 命名空间对项目是无效写入。

---

## 二、冲突核心（已核实，字节级实测）

### 1. skill 写出的结构（mutagen 1.48.1 实测）

```
---- atom
 ├─ mean 子 box   payload = "com.apple.iTunes"
 ├─ name 子 box   payload = "SERIES" / "SERIES-PART" / "series" / "series-part"
 └─ data 子 box   typeFlags = 0x00000001（UTF-8），payload = 纯值（"3" / "凡人修仙传"）
```

测试文件：`/tmp/m4b-skill-inspect/mutagen_probe.m4a`（由项目 probe_base.m4a + skill 同款写法生成）。

### 2. 项目解析的假设（代码已核实）

`Mp4IlstReader.parseItem` 对 `----` atom 只遍历**data 子 box**（mean/name 子 box 被跳过），取 data payload 交给 `parseFreeForm`，后者按 `\0` 拆分前两段作为 issuer/name、余下为 value：

```
payload = "3"（无 \0）
  → parts = ["3"]，issuer="3"，name=null，value=null
  → 返回 null → TagEntry 丢弃
```

项目测试探针 `probe_ff_pair.m4a` 的实际结构是：

```
---- atom
 └─ data 子 box   payload = "nsA\0SERIES\0三体"（三段串联，非标准）
```

### 3. 复刻对照实测

| 输入 | 项目解析逻辑输出 |
|---|---|
| mutagen 标准结构（skill 产出） | `[]`（freeform 全丢） |
| 项目测试探针 probe_ff_pair.m4a | `[('----:nsA:SERIES','三体'), ('----:nsA:SERIES-PART','2')]` |

---

## 三、影响链（推演 + 已核实部分）

1. **freeform 六键全部失效**（已核实）：`----:com.apple.iTunes:SERIES/SERIES-PART/series/series-part`、`----:com.booklistener:SERIES/SERIES-PART` → 解析为 null、不入 entry_tag_extras、不参与系列提取。
2. **系列聚合靠 `©ser`/`©sno` 降级兜底**（已核实）：skill 恰好写了这两个冗余原子，项目 `series()`/`seriesNumber()` 降级链可读 → 系列聚合、组内排序功能正常。`©sno="3"` → seriesNumber="3"（字符串，自然排序 OK）。
3. **v2.2.22 规格部分失效**（推演）："freeform 首选 + 命名空间同源配对（同源成对同取、禁止跨命名空间拼凑）"在 mutagen 产出的 m4b 上不触发——freeformSeriesPair 恒空。若用户后续只更新 freeform（按 skill 文档预期"系列语义以 freeform 为准"）而不同步 `©ser`/`©sno`，项目读到的是**旧值**（数据不一致，推演）。
4. **skill 文档对 BookListener 的描述是错的**（已核实）：m4b-tag-model.md 写"BookListener 读 `----:com.booklistener:SERIES`/`SERIES-PART`"——当前解析器读不到任何 freeform，该命名空间无效。该描述基于旧认知（Media3 InternalFrame 暴露），而项目 v2.2.19 起已**弃用 Media3 Mp4Extractor、改为全自研 ilst 解析**，自研解析的 freeform 分支又假设了错误格式。
5. **verify_m4b.py 自校验盲区**（推演）：skill 校验读 freeform 用 mutagen（自读自写，必通过）→ 校验通过 ≠ BookListener 能读，盲区未被发现。

---

## 四、兼容项（已核实，无冲突）

| skill 写入 | 项目解析 | 状态 |
|---|---|---|
| `©nam` 标题 | Mp4IlstReader typeFlags=1 文本 | ✅ |
| `©ART` 演播 | artist 列（显示=演播者，见下"口径差异"） | ✅ |
| `aART` 作者 | albumArtist 列（TPE2/aART） | ✅ |
| `©alb` 部名 | album 列 | ✅（workKey 用 album，同部=同作品） |
| `stik=2` | 数值→语义 Audiobook（STIK_MAP 2/6/10） | ✅ |
| `disk=(n,11)` | disc 列 "n/11"→n | ✅ |
| `covr` 封面 | readCover（typeFlags 13/14） | ✅ |
| `©ser`/`©sno` 冗余 | 降级链读取 | ✅（正是当前实际生效路径） |
| 不写 `trkn` | track 列空，不影响聚合/章节 | ✅（符合 skill 的 trkn 陷阱结论） |
| ffmpeg 章节 chpl | Mp4ChapterReader chpl 兜底路径（SPECS §十五.2，v2.2.4 已交付） | ✅（本轮未重测，标注已核实=代码路径存在） |

**口径差异（非冲突）**：skill 把"作者"放 `aART`、把"演播"放 `©ART`（有声书语义）；项目 artist 列显示取 `©ART`（TPE1/©ART）→ 专辑/曲目行显示的是**演播者**而非作者。符合 skill 文档 §4"TPE1 在有声书里通常是演播者"的预期，仅产品展示口径，无解析冲突。

---

## 五、修复建议

### 方案 A（推荐，项目侧治本，约 30 行 + 测试）

`Mp4IlstReader.parseItem` 对 `----` atom：**优先解析标准 mean/name/data 子 box 结构**（mean 子 box → issuer、name 子 box → 键名、data 子 box → 纯值，拼键 `----:<issuer>:<name>`）；**data-only 三段串联格式保留为回退**（兼容现有 probe_ff_* 探针与既有测试）。

- 新增 1 个 mutagen 结构探针（可用 skill 同款写法生成）+ 1 个 flow 场景（断言 `----:com.booklistener:SERIES` 等六键入 extras、系列名/序号走 freeform 首选）；
- 使 v2.2.22 "freeform 首选 + 命名空间同源配对" 在真实 m4b 上生效，`com.booklistener` 命名空间从死代码变为正解；
- 收益：与 ABS/Plex/Apple Books 生态（标准结构）全面对齐，skill 文档对 BookListener 的描述随之成立。

### 方案 B（skill 侧，不推荐）

`tag_m4b.py` 改为把 `\0issuer\0name\0value` 三段串联写进 data payload——**非标准结构，破坏 ABS/Plex/Apple Books 识别**，违背 skill 自身文档（"系列语义的正解是 freeform ----"），且治标不治本。

### 方案 C（不动解析器，仅改文档，不推荐）

skill 文档改为"BookListener 实际只读 `©ser`/`©sno`"——功能可用但违背 v2.2.22 规格方向，且未来任何只更新 freeform 的场景都会出数据不一致，埋雷。

**建议**：方案 A；如需一次性闭环，可顺带在 verify_m4b.py 增加"解析器兼容性"提示（不阻塞，可选）。

---

## 六、验证足迹（可复现）

- mutagen 1.48.1（`pip install mutagen`）写入：`/tmp/m4b-skill-inspect/mutagen_probe.m4a`
- 结构 dump：mean/name/data 三子 box，data typeFlags=0x01，payload=纯值
- ffmpeg 4.4 实测写 `----:…:SERIES` → 产出空 `----` atom（内容被丢弃，与 skill 文档一致，不构成额外冲突）
- 复刻 Mp4IlstReader 逻辑脚本：`/tmp/m4b-skill-inspect/`（python，约 80 行）
- 项目测试探针：`app/src/test/resources/tagprobe/probe_ff_{pair,cross,lower,nameonly,partonly,v1}.m4a`
