# BookListener 关键规格记忆

> 本文件记录项目核心业务规则与概念边界，开发前必须先读。任何与本文件冲突的实现都是 bug。
> 最后更新：v2.2.22

---

## 一、核心概念边界（最高优先级，不可混淆）

### 1. 文件夹管理 ≠ 播放
- **文件夹管理**只负责添加/删除/浏览已固化的文件夹和网盘账号，**与播放无任何关系**。
- 文件夹管理页的文件列表**没有点击播放事件**，只显示原始文件（含 .cue），点击 .cue 弹出虚拟轨浏览（不关联播放）。
- 从文件夹管理进入目录后，标题显示目录名，不叫"内容管理"。

### 2. 播放和搜索只和专辑（作品）相关
- 所有播放入口都基于**专辑/作品**：主页专辑列表点击专辑、专辑曲目列表点击歌曲、搜索结果点击专辑或曲目。
- 播放队列的归属维度是 **workId**（作品级），不是文件夹/条目。
- 搜索结果只展示专辑和曲目，不展示文件夹。

### 3. 五个列表的正式命名（不可混用）
| 名称 | 含义 | 入口 |
|---|---|---|
| 专辑 | 作品聚合列表（主页） | 主页 |
| 曲目 | 单个专辑内的歌曲列表 | 点击专辑进入 |
| 文件夹管理 | 已添加文件夹/网盘的管理页 | 设置 → 文件夹管理 |
| 内容文件 | 文件夹管理内某个目录下的原始文件列表 | 文件夹管理进入目录 |
| 虚拟轨 | CUE 整轨解析出的曲目列表（ModalBottomSheet） | 内容文件中点击 .cue |

### 4. 主页专辑列表的系列分组（v2.2.1）
- 专辑聚合列表支持按系列名内联分组（规则见第十三节）；系列分组头不是新列表名称，专辑/曲目等五名称不变。

---

## 二、播放队列与作品定位

### 1. 播放队列 ownerId 两种形态
| 形态 | 产生场景 | 作品定位方式 |
|---|---|---|
| `"work:<workId>"` | 专辑播放（enterAlbumWithRecord / playAlbumFrom / resumePlaybackOfEntry） | 直接解析 workId |
| `null` | 搜索/单曲播放（playItems） | 从当前播放曲目 uri 反查 workId |

v2.1.9 已删除 `enterFolderWithRecord`（条目级队列 ownerId=entryId）——文件夹管理与播放无关，进入目录只展示文件列表不播放。`playItems` 会从起始曲目反查作品并设置 `_currentAlbum`。

### 2. 作品定位统一函数
- `PlayerViewModel.resolveCurrentWorkId(ownerId, currentPath)`：统一两种形态的作品定位。
  - `work:` 前缀 → 直接取 workId
  - 其余 → `workStore.workIdForUri(currentPath)` 反查
- `PlayerViewModel.shouldRestartForWork(workId)`：进入专辑时是否重启队列。
  - 正在播放同一作品且 `PlaybackController.queueReady` → **不重启（保持播放不暂停）**
  - 否则 → 重启（暂停并加载目标作品记录）

### 3. 禁止事项
- **禁止**用 `shouldRestartOnEnter("work:<id>")` 判断作品级重启——该方法内部把 `work:` 反查为 entryId，与 `"work:<id>"` 比较永远不等（v2.1.8 修复的 bug）。
- **禁止**用 `openEntryAlbum`（取条目下第一个作品）——已标记 `@Deprecated`，会跳错专辑。
- **禁止**在文件夹管理页添加播放事件。

### 4. 播放速度档位（v2.0.9 起）
- **7 档**：0.5x / 0.75x / 1.0x / 1.25x / 1.5x / 1.75x / 2.0x（`PlaybackSpeedTiers.TIERS`）。
- 循环：`next` 取"大于当前值的最小档"，末档 2.0 回卷到 0.5；非档位持久化值（脏数据）取最近大于它的档。
- 档位在进度条上**按序号均匀分布**：fraction = index/(size-1)（0.5→0%、2.0→100%），**禁止**按速度数值线性分布。
- Slider 以档位索引为值（valueRange 0..6、steps 5），thumb 位置与档位刻度严格对齐，拖动吸附最近档（索引 roundToInt），松手应用并持久化。
- 档位文字格式 "0.5x"/"1.0x"/"1.25x"/"1.75x"；当前档高亮（primary）+ 勾选，"当前 x.x x" 随拖动实时更新。

### 5. 循环模式与队列边界（v2.2.35）
- **循环模式的唯一事实源是持久化设置**：播放器 attach 时必须按 `RepeatSettingsStore.mode` 对齐（`PlaybackController.restoreRepeatMode`），UI 也从同一处读。此前的 bug 就是"UI 读 prefs、播放器读进程内默认 OFF"，重启后显示列表循环但播完就停。
- **队尾/队首行为由循环模式决定**（`RepeatNavigation`，纯函数）：顺序模式不动作；列表模式队尾下一曲回第一首、队首上一曲回最后一首；单曲模式手动换曲照常，只是不环绕队列。禁止直接把边界交给 `Player.next()`。
- 自动推进仍由 Media3 负责：列表模式在队尾自动回绕不停播；顺序模式播到最后一首结束即 `STATE_ENDED`（并按循环单位记「已播完」）。

---

## 三、数据库与作品规则

### 1. workKey 规则（v2.1.5 后）
- 有 album tag → `"local:${norm(album)}"`（**不含 artist**，同专辑多表演者合并为一个作品）
- 无 tag / 网盘 → `"entry:${entryId}|${norm(folderName)}"`
- 旧格式 `"local:<artist>|<album>"` 仅存在于存量数据，重扫时由 `migrateOrphanWorkProgress` 迁移进度后清理。

### 2. 进度保存
- 统一用 `saveWorkProgress(path, index, positionMs)` → `workIdForUri(path)` 反查作品后保存。
- 不依赖 `_currentFolderUri` 或 `_currentAlbum` 定位作品。

### 3. 表结构
- `works`：作品聚合（album/artist/songCount/totalDuration/lastPlayedAt）
- `work_progress`：作品级播放进度（lastUri/lastIndex/lastPositionMs/matchMode）
- `entry_index`：条目下的原始文件索引（含虚拟轨行，UI 层需过滤）
- `cue_sheets`：CUE 整轨解析结果
- `saved_entries`：已添加的文件夹/网盘条目

### 4. 数据库版本（v2.1.10 = v6）
- v6 起 `entry_index` 增加 `relativePath`（相对路径，子文件夹文件）与 `error`（文件级错误原因）两列。
- 迁移链：MIGRATION_1_2 → 2_3 → 3_4 → 4_5 → 5_6。

### 5. 专辑曲目加载（v2.1.22 起）
- **进入专辑只查数据库，且一次全量查询、多消费方复用**：`openAlbum` 调用 `allSongs(workId)` 一次（sortRank 排序），同一份数据供 UI 列表（LazyColumn 惰性渲染）与播放队列构建复用。
- **不做分页**：专辑曲目量级（百级）未达分页阈值，分页 + 全量并存会引入重复查询；播放队列必须全量（ExoPlayer 机制），列表全量持有由 LazyColumn 惰性渲染兜底。
- 播放队列构建（`enterAlbumWithRecord`/`playAlbumFrom`）**复用已加载的 `_albumSongs`，禁止二次 `allSongs`**；搜索直达等未加载场景才回退一次查询。
- 封面：优先读 `works.coverUri`（零查询）；缺失时仅 `firstSong(workId)`（`LIMIT 1`）提取，禁止全量。
- 旧分页接口 `AlbumStore.songs(page)` 已废弃，不得用于运行路径。

---

## 四、设置侧链路架构（v2.1.10 重构）

### 1. 来源统一抽象
- `Source` 接口：`type` + `listFiles(rootUri)`，只负责列目录，**不做标签解析/索引写入**。
- `LocalSource`：SAF 递归列目录（maxDepth=10 防符号链接），记录相对路径。
- `WebDavSource`：递归 PROPFIND（Depth:1 逐层），返回所有文件（含非音频），记录相对路径。
- `SourceFile`：来源无关的文件描述（name/path/relativePath/isDirectory/sizeBytes）。

### 2. 扫描协调器
- `ScanCoordinator.scan(entryId, rootUri)`：统一调度"列目录→标签解析→CUE 收集→写索引→作品聚合"。
- `ScanCoordinatorFactory`：`forLocal()` / `forWebDav()`，差异只在 Source 与读取器。
- **禁止**在 ViewModel 中直接调用 FolderScanner 列目录或分散写索引；扫描一律走协调器。
- **v2.2.21 两级超时重试**：标签解析不判死，按文件大小分档第一轮超时（≤5MB→3s、≤64MB→10s、>64MB→30s），超时文件（TimedOut）进入第二轮统一重试（60s 上限），两轮封顶。第一轮快速失败（Failed）直接进失败清单。
- **v2.2.21 扫描返回 `ScanResult(failedFiles, total)`**：failedFiles 为本次扫描全部失败文件（第一轮快速失败 + 第二轮重试后仍失败），供进度模块失败清单展示。
- **v2.2.21 `rescanFile(entryId, rootUri, uri)` 单文件手动重扫**：只重扫指定文件（60s 上限解析），成功→替换旧行并合并 extras；失败/超时→返回详细错误（优先扫描诊断）。供失败清单"重试"按钮使用。

### 3. 降级规则
- 单文件标签解析失败：文件名兜底显示，`error` 字段记录原因，文件行右侧错误图标，归入未知专辑。
- CUE 解析/读取失败：.cue 保持可见，点击显示失败原因，不生成虚拟轨、不吸收整轨。
- 整个目录无法读取：页面顶部显示整体错误（不做文件级标记）。
- 网盘实时列目录失败：回退已索引数据，顶部提示条区分实时/缓存。

### 4. 封面规则
- **文件夹不设封面**：文件夹管理条目行不显示封面（`EntrySummaryRow(showCover=false)`）。
- 专辑封面只从该专辑所在**当前目录**提取，**不跨子文件夹**找封面。
- 多专辑文件夹中每个专辑独立从本目录首曲提取内嵌封面。
- **v2.1.23 作品封面入库（works.coverUri）**：扫描时为每个作品解析封面并写入 works 表（专辑列表零 IO 显示）——专辑全部文件在同一目录（含扫描根）时，优先用该目录内封面图片（常见命名 cover/folder/front/AlbumArt\* → 任意图片，复用 `CoverScanner.PREFERRED_NAMES`）；无目录图片或**专辑跨子文件夹**（不查目录图片，防串图）→ 回退首曲内嵌封面。目录定位基于 `relativePath`，复用扫描文件列表，零额外 IO，本地与 WebDAV 统一生效。
- **v2.1.24 播放队列封面同源**：通知栏/锁屏封面（MediaItem artworkUri）与专辑列表同源——播放队列构建时**作品封面优先**（`album.coverUri`/`work.coverUri`），缺失才回退条目封面（`resolveAlbumCover`）。禁止只走条目封面（嵌套场景条目封面为 null 会导致通知无封面）。
- **v2.1.25 封面显示统一取源**：动作条/播放详情/封面点击入口一律 `currentPlaybackCover()`——**播放队列封面（_queueCoverUri，生命周期=播放队列）→ 当前专辑封面（_currentAlbum.coverUri）→ 条目封面（entry.coverUri）**。`openCurrentWorkAlbum`（动作条封面点击进入专辑列表）必须用 `work.coverUri` 优先，禁止绕回条目封面解析导致嵌套场景丢失；`exitAlbumView` 清空当前专辑后动作条封面仍取队列封面，不丢。
- **v2.1.26 封面存储目录持久化**：内嵌封面提取产物 MUST 写入 `filesDir/covers`（`CacheDirs.coverFilesDir`，与数据库同清理边界：清缓存不清、清数据/卸载连库一起删，消除"缓存清了库还在"的悬空）。`cacheDir/covers` 仅供 `CoverDirMigration` 读取旧产物：复制→改库（`migrateCoverCachePrefix` REPLACE 前缀改写）→删旧目录，prefs 幂等标记，任一步失败不删旧目录不悬空；`audio_cache` 留在 cacheDir 不动。

### 5. 内容文件列表
- 平铺显示所有文件（含子文件夹，通过 relativePath 标注），不做子文件夹导航。
- 非音频文件也入库（忠实显示）。
- 刷新按钮统一"实时列目录→更新索引→刷新显示"，本地/网盘一致。
- **v2.2.21 内嵌扫描进度模块**：内容文件列表页顶部内嵌显示扫描进度（不可手动关闭，随扫描任务生命周期）——扫描中显示 当前文件 + N/M + 线性进度条 + 失败/重试计数；扫描完成但有失败时模块驻留（无停止按钮），点击展开失败清单（每行：文件名 + 完整诊断 + 重试按钮，重试=单文件手动重扫 `rescanFile`）；完成无失败模块自动消失。
- **v2.2.23 扫描进度触发全覆盖 + 主列表贴行**（spec: scan-progress-position）：`refreshEntry` 刷新与新增共用同一进度链路（`onProgress → _scanProgress → ScanProgressModule`，置 `scanningEntryId`），内容文件列表页进度保持置顶；文件夹管理主列表进度不再列表顶部全局置顶，改为贴到**对应的文件夹条目下方**（`ScanProgressState.entryId` 归属匹配，仅汇总 `interactive=false`，重试保留在内容文件列表页）。完成路径保留失败驻留（驻留到下次扫描覆盖），不再无条件清空 `_scanProgress`。

---

## 五、CUE 虚拟分轨规则

### 1. 解析
- `CueParser`：多 FILE 段、INDEX 00/01、MM:SS:FF→ms、PREGAP 忽略、无 INDEX 跳过、末轨播到文件尾。
- `CueTextDecoder`：BOM 剥离 → 严格 UTF-8 → GB18030 回退 → UTF-8 replace 兜底（解决中文乱码）。
- `CueIndexer`：整轨吸收 + 退化（FILE 声明优先 + 同名探测 flac/wav/mp3/m4a）。

### 2. 虚拟轨标识
- `VirtualTrackUri`：`<整轨uri>#track_<起始ms>` 唯一 uri。
- 播放时用 Media3 `ClippingConfiguration` 裁剪窗口，零切割。
- **解析后必须接回裁剪标记（v2.2.34）**：数据源解析前会把虚拟轨 uri 拆成整轨去查地址（本地直接返回 path、网盘走缓存/直链），解析结果不带 `#track_`。`VirtualTrackUri.reattach(resolved, 原path)` 负责把起点接回去，否则播放层构造不出裁剪窗口——单章按整本时长播放、进度条右端显示整本长度、章末不停。

### 3. UI 行为
- 内容文件列表用 `VirtualTrackUri.parse(it.uri) != null` 过滤虚拟轨行，只显示原始文件。
- 点击 .cue → ModalBottomSheet 显示虚拟轨列表（浏览，不关联播放）。
- 专辑/曲目列表中虚拟轨正常显示和播放。

---

## 六、UI 设计规格

### 1. 二级页面标题
- 统一用 `titleMedium`（与定时关闭标题一致）。

### 2. 空态提示
- 统一 `bodyLarge` + `onSurfaceVariant` + 顶部 48dp + 水平居中 + 左右 24dp。
- 文案："尚未添加内容 / 请在设置中添加播放文件夹或网盘内容"。

### 3. 列表格线
- 所有列表行统一添加 `HorizontalDivider`（`modifier = Modifier.padding(horizontal = 10.dp)`）。
- 专辑聚合/专辑曲目/搜索结果/内容文件/虚拟轨列表均需格线。

### 4. 列表底部留白
- 所有可滚动列表加 `contentPadding = PaddingValues(bottom = 88.dp)`，防止被底部播放控制栏遮挡。

### 5. 设置页结构
- 主页仅列举配置项（图标+文字+右箭头，点击进入子页），**不放置任何开关**。
- 子页用返回箭头+标题+说明+配置项结构（同缓存子页）。
- 新增子项必须保持设计统一。
- **主题子页（v2.1.19）**：设置主页仅保留"主题"一个入口（含外观/玻璃/语言三区块），移除原"玻璃效果""语言"独立入口；子页自上而下为 外观模式 / 玻璃效果 / 语言 三区块，区块间用 HorizontalDivider 分隔。
- **外观模式**：白天/黑夜/自动 三选一，**图标化三元选择器 `SettingsTriSelector`（图标+文字+主题色下划线，v2.1.20 起，替代 RadioButton）**，默认自动；切档走 `AppCompatDelegate.setDefaultNightMode`（DayNight 重建换肤），持久化到 prefs，冷启动恢复；手动明暗下 Material You 动态色仍生效。
- **玻璃效果**：沿用 `glassActionBar`/`glassPlayerPanel` 两开关，逻辑零改动。
- **语言**：沿用三态（跟随系统/中文/英文），逻辑零改动。

### 6. 液态玻璃
- backdrop 应用于主页底部动作条、搜索框、弹窗。
- 搜索框不接入 backdrop（渲染自引用闪退），用半透明圆角毛玻璃风格。

---

## 七、国际化（i18n）

- 三态语言切换：跟随系统 / 中文 / 英文。
- `MessageCatalog` 集中管理文案，UI 层通过 `stringResource(MessageCatalog.XXX)` 引用。
- 基类 `BaseActivity` 应用语言配置，不绑定主题。

---

## 八、版本与构建规则

### 1. 版本号
- 未经人工确认的新改动**只递增第三位（patch）**，人工确认后才升第二位（minor）。
- versionCode 每次递增 1。

### 2. 构建
- **默认只构建 debug APK**，release（R8）构建需用户人工确认后再执行。
- 编译命令：`JAVA_HOME=/home/user/tools/jdk-21.0.12.1+1 ./gradlew assembleDebug -q`
- 测试命令：`JAVA_HOME=/home/user/tools/jdk-21.0.12.1+1 ./gradlew testDebugUnitTest`

### 3. Git
- 提交必须带身份：`git -c user.name=BookListener -c user.email=BookListener@local commit`
- 远程：`origin git@github.com:BookListener/BookListener.git`，分支 main。

---

## 九、标签解析与入库（v2.2.0 确立）

### 1. 解析器唯一后端（无降级）
- 本地扫描标签解析只走两条路径，**MediaMetadataRetriever 彻底退出扫描链路**：
  - `MetadataExtractor`：Media3 提取器直驱（MP3/FLAC/OGG + MP4 标准原子映射帧），同时产出时长（SeekMap）。
  - `Mp4IlstReader`：自研 MP4 ilst 原子树解析（moov→udta→meta→ilst→data），补齐 Media3 不可达的扩展原子 `©ser`/`©sno`/`stik`/`----` 自由格式（v2.2.19 起 m4a/mp4/alac/m4b 全自研解析、不再调用 Media3 Mp4Extractor；原始键名全保留）。
- 解析失败不降级回退旧白名单：字段置空 + `error` 标记，显示名回退文件名（业务层语义）。

### 2. 字段入库范围（文档全字段）
- `entry_index` 结构化列：title/artist/album/albumArtist/genre/year/composer/track/disc/series/seriesNumber/mediaType/encoder。
- `entry_tag_extras` 新表：原始键值全量保留（ID3 帧 id / TXXX 键名 / MP4 原子名 + 值 + 来源），随索引整体替换，生命周期与 entry_index 一致。
- `works` 聚合列：series/seriesNumber/mediaType（作品层第一曲目值）。

### 3. 键名兼容
- TXXX 双风格：desc 非空（且非占位 `TXXX`）→ 键=desc；desc 为占位且 value 形如 `KEY:VALUE` → 按首冒号拆键值。
- stik 数值→语义名：2→Audiobook、9/10/11→Music 等（文档 §3 映射表）。

### 4. 系列字段解析优先级与命名空间同源配对（v2.2.22，spec: m4a-m4b-series-freeform-priority）
- **键格式**（v2.2.22 修正，spec: 2026-11-01-freeform-standard-mean-name-data）：`----` 原子按 MP4 标准结构解析（容器内 `mean`/`name`/`data` 三子原子，mutagen/iTunes/Plex/ABS 均此形态），输出键 = `----:<mean>:<name>`（mean 缺省 `----:<name>`，视为独立命名空间）；旧 `\0` 串联单 data 格式分支已移除（非标准，仅存于旧手工探针）。
- **系列名优先级**（m4a/m4b/mp4/alac 同一链路）：① 自由格式 `----:*:SERIES` / `----:*:series`（命名空间内大小写不敏感归一，同名双键冲突取大写键）→ ② `©ser` → ③ ID3 `TXXX:SERIES`（mp3 链路，次选 `TIT1`）。
- **系列序号优先级**：① `----:*:SERIES-PART` / `----:*:series-part` → ② `©sno` → ③ ID3 `TXXX:SERIESNUMBER`（mp3 链路）。
- **同源配对**：系列名与系列序号必须来自同一命名空间——同一命名空间成对提供则同取；只提供其一 → 另一字段回退字段级标准降级链（序号→`©sno`、名→`©ser`）；**禁止跨命名空间拼凑**。
- 取值原样入库，不做数字提取/规范化；解析细节见 docs/TAG-FIELDS.md §2，flow 场景见 TagFieldsFlowTest。

---

## 十、解码能力

- 当前栈：MediaCodec（系统/厂商注册实例接口）→ Media3 1.4.0。
- MediaCodec 不支持 APE（专有格式，生态选择非技术做不到）。
- FFmpeg 集成路线已定（源码裁剪 `ENABLED_DECODERS` 仅音频 + `EXTENSION_RENDERER_MODE_ON`，每 ABI 约 1–3MB），未落代码，待用户拍板。
- 无损格式下 FFmpeg 与系统解码输出 PCM 逐位一致，无质量差异。

---

## 十一、已知遗留问题（待清理）

1. `playItems`（搜索/单曲播放）ownerId=null，进度靠 uri 反查作品，功能正常但队列归属语义不统一。搜索单曲播放时用户就是想播这一首，ownerId=null 合理，暂不改造。
2. FFmpeg 集成（APE/DSF/DFF 解码）：架构路线已定，未落代码，待用户拍板。

---

## 十二、测试规范（v2.1.17 确立）

### 1. 测试分层原则
- **业务流程测试（flow/）**：从业务操作入口进入（`ScanCoordinator.scan`、`PlayerViewModel`），覆盖完整链路，断言数据库/UI 产物。这是测试的主体。
- **契约测试（core/、ui/、player/、source/）**：验证数据层 Store、UI 交互、播放器、来源解析的契约。入口可偏低，但必须验证可观察产物，不测纯函数。
- **迁移测试（migration/）**：数据库 schema 演进验证，必须保留，不适用业务流程原则。

### 2. 禁止事项
- 不写纯函数单测（如直接调 `workKey()`、`CueParser.parse()`、`VirtualTrackUri.parse()`）。这些方法的行为由业务流程测试间接覆盖。
- 不断言方法返回值，只断言过程产物（数据库行、UI 状态、文件）。
- 不为覆盖率写测试。

### 3. flow/ 目录场景清单
- `ScanFlowTest`：普通音频/无tag/非媒体/过小过短/隐藏文件夹/排序/重扫/tag失败
- `ScanCueFlowTest`：CUE整轨吸收/中文编码（真实 GBK 文件）/混合目录/FILE不匹配/多CUE/无TITLE/读取失败/重扫稳定
- `PlaybackFlowTest`：进度保存/多专辑进度独立/重扫workId稳定
- `AlbumFlowTest`：同专辑多作者合并/跨文件夹合并/无tag兜底/多专辑独立/专辑名归一化

### 4. 文件解析探针规范（v2.2.24 确立，spec: 2026-11-01-file-parsing-real-probes）
- **解析器的 DT 一律用真实工具生成的真实结构文件**（`app/src/test/resources/tagprobe/`，生成器 `tools/probe-gen/` 可复现）：
  MP4/m4a/m4b 用 mutagen/ffmpeg，mp3 用 mutagen ID3，CUE 用真实 UTF-8/GBK 编码文件。
- **工具无法真实产出的形态**（iTunes 章节轨、畸形/截断/前导注入等受控破坏）由 `gen_malformed.py` 对真实文件做**确定性字节改写**，不再手工拼 box。
- 历史教训（v2.2.22 freeform 冲突 / v2.2.24 chpl 单位）：手工构造探针与真实生态脱节，解析器按非标格式开发导致线上解析落空——违反本规范视为解析缺陷。
- 例外（保留构造且注释声明）：仅两处非真实形态——① **章节轨 ilst ©nam 逐样本章节名**：真实生态（ffmpeg/iTunes/Apple 工具）把章节名写在章节轨 **text sample**（Apple TN2174：16-bit 长度前缀 + Unicode，v2.2.25 字节级验证 + ffprobe/mutagen 对照实验），不写 ilst；该分支仅作**降级兜底**（非标自研假设），构造覆盖；② **纯 chpl（无章节轨）**：ffmpeg `-map_chapters` **总是双写**（标准章节轨 + chpl 并存），真实文件无纯 chpl 形态，回退路径构造覆盖。章节轨本身（tref/chap + stts 时间点 + text sample 名）已由 probe_chapters.m4b 真实覆盖（v2.2.25 修正旧表述：ffmpeg 能产出标准章节轨与真实章节名）。

---

## 十三、主页专辑列表的系列分组（v2.2.1）

> 已实现（v2.2.1，2026-10-25）：经 grill-with-docs 评审定稿；实现与测试完成，草案标注移除。

### 1. 呈现
- 专辑列表（主页两分区）**内联按系列分组**：有系列的专辑聚合为「系列分组头 + 组内专辑行」，无系列专辑保持普通行。**不设系列页/独立系列视图**。
- 系列分组头不是新列表名称，五名称（专辑/曲目/文件夹管理/内容文件/虚拟轨）不变。

### 2. 分区语义（系列不跨分区）
- 系列内**任一**专辑播放过 → 整系列归「最近播放」分区；否则归「尚未播放」分区。
- 同一系列不会按专辑粒度在两分区各出现一次（保持系列原子性）。

### 3. 排序
- **最近播放分区**：统一按 `lastPlayedAt` 时间线交错（系列组位置＝组内最近播放时间，新→旧）；组内专辑按系列序号。
- **尚未播放分区**：统一键自然序交错（系列按系列名、无系列专辑按专辑名，混合字母序）；组内专辑按系列序号。
- **系列序号自然排序**：数字感知（"2"<"10"、"Vol 2"<"Vol 10"）；缺失/非数字排系列末，末内按专辑名自然序；同系列同序号按专辑名自然序破平。
- **分组键**＝归一化系列名（同专辑 workKey norm 规则），显示用原始首值。

### 4. 单专辑系列
- 只含 1 张专辑的系列**折叠**为普通专辑行：不显示分组头，行内副标题显示系列名，按专辑名参与分区排序。

### 5. 分组头交互
- 分组头含**系列封面**（v2.2.2）：取组内**最近播放专辑**的封面（封面规则同专辑行：作品封面优先、回退来源条目封面）；系列从未播放时回退组内排序第一张专辑封面。
- 分组头文字：「系列名 + 共 N 张」+ 收展箭头，**默认收起**，点击展开/收起。
- 收展状态**会话级**：ViewModel 持有，旋转/重建不丢，进程重启回默认收起；不落盘。

### 6. 查询
- 主页改**一次性全量加载 + 内存分组排序**，移除滑底翻页（同 v2.1.22「专辑曲目一次全量查询」先例，量级百级，LazyColumn 惰性渲染兜底）。

### 7. 数据源
- `works.series` / `works.seriesNumber`（v2.2.0 起入库，作品层首曲值）为唯一数据源，不新增表。
- v2.2.0 前存量作品 series 为空 → 归无系列专辑；**重扫生效**，不做迁移回填。

### 8. 边界
- 搜索**不新增**系列结果（只出专辑/曲目，见第一节）。
- **播放队列（v2.2.33 反转，原为"系列仅为浏览维度，无系列级播放入口"）**：系列是合法的播放与闹钟目标。循环范围＝系列时，队列按系列序号把同一条目内的专辑拼成一队；循环范围＝专辑时仍为 work 级队列。反转原因见 ADR-0005：系列要有"整系列循环"就必须能构成队列，浏览维度无法承载。
- 系列仍**不是独立列表名称**，不设系列页；系列队列是播放侧概念，不改五名称体系。

---

## 十四、删除条目联动与音频输出断开（v2.2.3）

### 1. 删除条目（文件夹）联动清理
- 删除文件夹管理中的条目时（clearSavedEntry）按序联动：
  1. **正在播放清理**：当前播放队列所属作品（resolveCurrentWorkId，队列归属维度 workId）属于被删条目 → PlaybackController.clearQueue()（停止播放、清空媒体项、MediaSession 通知移除、队列归属复位）。
  2. **数据清理**：删除条目内容索引；无文件引用的作品连同其 work_progress 进度由 cleanupOrphanWorks 收敛；本地封面缓存文件删除。
  3. **界面刷新**：主页专辑列表全量重查（refreshAlbums，专辑即时消失）；搜索框非空时结果同步刷新（索引已删）。
- 播放记录（work_progress）随其作品一起删除：作品仍被其他条目引用时保留（作品还在，仅收敛统计）。

### 2. 音频输出断开自动暂停
- 耳机拔出/蓝牙断开（音频路由切回扬声器，系统 ACTION_AUDIO_BECOMING_NOISY）→ **自动暂停**，不继续外放。
- 实现：Media3 ExoPlayer `setHandleAudioBecomingNoisy(true)`（v2.2.3）；恢复播放由用户手动点击播放按钮。

---

## 十五、m4b 有声书支持（v2.2.4）

> 已实现（v2.2.4，openspec: m4b-audiobook-chapters；ALAC 范围经用户拍板调整）。

### 1. 识别与标签
- `AudioExt.SUPPORTED` 增 `"m4b"`；`ILST_EXTS` 增 `"m4b"`（MP4 容器，Mp4IlstReader 现成解析 `©nam`/`©ART`/`©alb`/`©ser`/`©sno`/`covr`）。
- 存量 m4b **重扫生效**，不做迁移。

### 2. 章节虚拟轨（1 作品 = 1 本书）
- 有章节 m4b：**原始整本行正常入库**（内容文件列表忠实显示原始 .m4b 文件），章节虚拟轨同时入库（uri = `<整本>#track_<startMs>`，与 CUE 虚拟轨同一形态），归属该书作品（标题/作者/系列/序列号取 m4b 标签）。
- **聚合排除（v2.2.20 起）**：`WorkBackfill.coveredWholeUris` 收集「虚拟轨覆盖的整轨源」，buildWorks 聚合与 AppDao 行级 workId 分配均排除被覆盖整轨（原始整本行 workId=null）→ 曲目列表只由章节虚拟轨组成，无原始行重复。此机制替代 v2.2.10 的 `excludeFromWork` 补丁（纯内存标记，已删除；无 DB 迁移）。
- 与 CUE 吸收语义的边界（不可混淆）：CUE 整轨被**吸收剔除**（不入 entry_index），m4b 原始行**入库**但被聚合排除——两者最终曲目列表均由虚拟轨承担，差异仅在内容文件列表是否显示原始整轨（m4b 显示、CUE 不显示）。
- 章节解析优先级：**iTunes 章节表优先**（moov 内章节轨，经主轨 `tref/chap` 引用定位；时间点 = `stts` 样本累计 / `mdhd` timescale；**章节名 = 章节轨 text sample**——Apple TN2174 标准形态：每样本 16-bit 长度前缀 + UTF-8/UTF-16，样本偏移由 `stsz`+`stsc`+`stco`/`co64` 计算，v2.2.25 修正：旧实现只读章节轨 ilst，对真实工具产出永远读空、靠 chpl 兜底碰巧可用）；text sample 无名 → **ilst 降级兜底**（非标形态，仅存量文件）；**chpl 原子兜底**；两者都无 → 整本退化为普通音频文件（同 CUE 退化语义）。
- 章节名空 → 以「第 N 章」兜底。

### 3. 播放与进度
- 播放 = **顺序播章**（虚拟轨队列连续）；进度按章锚点（虚拟轨 uri 反查作品，work 级），与 CUE 虚拟轨完全一致。
- 搜索：章节名可搜（虚拟轨是索引行）；内容文件列表仍显示整本 m4b 文件。

### 4. 解码（v2.2.4 实施范围调整）
- AAC m4b：当前 MediaCodec 栈直接支持。
- ALAC m4b：本版**标记为不支持**——正常识别/入库/浏览；播放时设备无 audio/alac 解码器则解码失败，提示「此 m4b 可能为 ALAC 编码，当前版本暂不支持播放」。
- 范围调整依据（已核实）：评审拟引入的 `androidx.media3:media3-decoder-alac` 在 Google Maven / Maven Central 均不存在（404），Media3 无内置 ALAC 软解；全设备可播需第三方 FFmpeg 扩展（APK 体积大幅增加），用户 2026-10-28 拍板：本版 ALAC 标记不支持，解码支持后续单独排期。

### 5. CUE 联动
- `CueIndexer.WHOLE_EXTENSIONS` 增 `"m4b"`：cue 引用 .m4b 整轨的同名扩展名探测可定位。

---

## 十六、MP4/m4b 扫描只读 moov 区间 + 解析器前导容错（v2.2.5）

> 已实现（v2.2.5，openspec: m4b-moov-range-read；43eb029 健壮性修复一并纳入本版）。

### 1. 解析器对文件头非 box 前导的容错（43eb029）
- 背景：真实 m4b 文件头可能带非标准前导（ID3/私有头）；Media3 Mp4Extractor 可容错跳过（时长正常），自研解析器旧实现遇损坏 box 整体放弃 → 标签/章节全空、降级文件名聚合。
- 规则：`Mp4IlstReader.findBox` / `Mp4ChapterReader` 的 box 遍历对损坏/越界 box **逐字节重对齐**，且仅按已知 box 类型白名单（`KNOWN_BOX_TYPES`）按 size 跳转——垃圾区偶然组成的伪 box 不带走遍历；`size==0` 按损坏处理（不再解释为"到文件尾"）。

### 2. 扫描只读 moov 区间
- 背景：单部 m4b ~615MB；本地扫描旧实现整文件读入内存（`readSafBytes`）→ OOM 风险。
- 规则（v2.2.15 修订最终态）：本地扫描 `ILST_EXTS`（m4a/mp4/alac/m4b）只读 moov 区间——`MoovLocator.streamMoovRange` 流式 box 链遍历：**按 size 跳转、不查 type 白名单**（MP4 严格 box 树，size 合法即合法 box，含 uuid/pssh 等未知 box 不应误判，v2.2.15 去白名单；这是对 §十六.1 解析器内部白名单与流式定位的明确区分），mdat 等巨大 box 直接跳过；损坏/越界 box 在**块内搜索 moov 魔数**（v2.2.14 起不再逐字节全文件重对齐，防大文件 CPU 卡死）+ 迭代预算 `MAX_BOX_HEADS`。moov 位于文件任意位置（头/中/尾）均可命中，全程只读 box 头、不读音频数据。标签/章节/时长全部位于 moov，mdat 音频数据不读。
- moov 区间读取上限 128MB（`MAX_MOOV_BYTES`，v2.2.16）：防定位器误判巨大 moov 区间（随机数据伪 moov + 巨大 size）导致 `readExact` 试图读数百 MB → 卡 + 内存暴涨；moov 正常几 MB~几十 MB，超限放弃读取。
- 定位失败 → 回退整读**仅限 ≤64MB 文件**（`MOOV_FALLBACK_LIMIT`）；>64MB 大文件定位失败直接判定失败并记诊断（整读必然 OOM，v2.2.6 实测 615MB 整读失败）。
- 解析（v2.2.19 修订）：m4a/mp4/alac/m4b **全部自研解析、不再调用 Media3 `Mp4Extractor`**——分步诊断铁证（v2.2.18 `probeByPath`）：第2063集 moov 读取全完成（152049B 就绪）、卡在 `extractor.extract`，Media3 对 moov-only 字节在 Android 设备上死循环（JVM 探针 522ms、设备上 >10s 超时），而自研解析器对同字节毫秒级完成。解析链：`Mp4IlstReader`（标签，遍历 ilst 全原子较 Media3 更全，实测 Media3 独有条目=[]；`----` 自由格式按标准 mean/name/data 三子原子解析，v2.2.22 修正，spec: 2026-11-01-freeform-standard-mean-name-data）+ `readDurationMs`（mvhd 时长，v2.2.18 起；Media3 对 moov-only 字节解析不出时长，实测 dur=null；**v2.2.22 修正偏移**：旧实现 base 多跳 8 字节（误读 rate/volume 恒 256000ms、v1 文件恒 0ms），改为直接以 mvhd 内容起始读 version/flags，v0/v1 分支正确取 timescale/duration，详见 docs/PROBLEM-REPORT-readDurationMs.md）+ `Mp4ChapterReader`（章节；章节轨时间点走 stts 累计 + mdhd timescale，**章节名走章节轨 text sample**——TN2174：16-bit 长度前缀 + UTF-8/UTF-16，样本偏移由 stsz/stsc/stco(co64) 计算，v2.2.25 修正旧实现只读 ilst 对真实文件永远读空、靠 chpl 碰巧兜底的问题；chpl 条目时间戳**固定 100ns 单位**，与 mvhd timescale 无关——v2.2.24 修正，旧实现按 movie timescale 换算错 10000 倍，实测 ffmpeg/mutagen 双工具交叉验证，详见 docs/PROBLEM-REPORT-chpl-timestamp-unit.md）+ `readCover`（封面）。mp3/flac/ogg 仍走 Media3（整读头部，无此问题）；WebDAV 网盘无标签解析，不涉及；播放侧为 Media3 流式，无此问题。
- v2.2.17 健壮性：单文件标签解析放入独立线程池 + 10s 超时（`tagExecutor` + `Future.get` + `cancel(true)`），任何单文件（SAF 读取卡死/解析死循环）超时即放弃（文件名兜底 + 记 error）继续下一个，scan 不被单文件拖死；`probeByPath` 实时分步进度（打开 SAF/读头部/定位 moov/读 moov/开始解析，ConcurrentHashMap 跨线程可见），超时中断后 error 弹窗仍能显示卡在哪一步。

---

## 十七、定时播放与定时关闭的归属（v2.2.26）

> 已实现（v2.2.26，openspec: scheduled-playback）。本节只写"为什么这么放"，实现细节看代码与提案。

### 1. 定时播放（到点开始播放）
- 计划：单条、**绑 works 作品（workId）**，字段 enabled / hour / minute / workId / startMode（RESUME 续播·FIRST 第一章）/ fadeInSeconds / volumeCapPercent；存 `player_prefs`，不新增表（续播进度复用 `work_progress`）。
- 目标载体：**只允许本地来源作品**。网盘作品到点需联网 + 凭据有效 + 直链解析成功，失败是静默的；网盘计划留待二期。
- 触发链：`AlarmManager`（`setAlarmClock`）→ `ScheduledPlaybackReceiver` → `MediaPlayService.start()` → `PlaybackLauncher.launchScheduled` → `ScheduledPlaybackQueue.build`（作品 → 条目 → 曲目清单 → 进度定位）→ `PlaybackController.startScheduledQueue`（带起点 + 渐入）。**全程不碰 ViewModel / Activity**：到点那一刻进程是冷的，UI 侧任何状态都不可用。
- 队列构建（`ScheduledPlaybackQueue`）与 UI 播放入口共用同一份 Uri 解析规则（`PlaybackLauncher.resolveAll`：虚拟轨拆整轨解析、失败回退原始 path），禁止在 Receiver 里另写一份。
- 授权：`SCHEDULE_EXACT_ALARM`（API 31+；Android 14 起新装默认拒绝，需引导"闹钟与提醒"）。**禁用 `USE_EXACT_ALARM`**——Google Play 只放给闹钟/日历/计时器类，媒体播放器带它会被拒审。
- 降级：未授权 → `setAndAllowWhileIdle` 不精确闹钟 + 到点**发通知由用户点击起播**。不精确闹钟不享有"后台启动前台服务"豁免，硬起会抛 `ForegroundServiceStartNotAllowedException`，所以降级路径不能是"自己起服务"。
- 重排：`BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` / `TIME_SET` / `TIMEZONE_CHANGED` / `ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` **只重排、不播放**（targetSdk 35+ 起 BOOT_COMPLETED 禁止启动 mediaPlayback 前台服务，按更强约束写避免升级 targetSdk 时反噬）。
- 错过：晚于计划 10 分钟以上即放弃，仅留一条提示通知（"错过不补播"）。

### 1b. 触发链的三个必守约束（v2.2.28 修复）
- **线程**：ExoPlayer 只在 application 线程可访问。`MediaPlayService.start()` 返回后服务可能已同步完成 `onCreate`（`player` 已 attach），此时在 IO 协程里直接调 `PlaybackController.startScheduledQueue` 会抛 `Player is accessed on the wrong thread` → 到点静默失败。因此 `PlaybackLauncher` 必须在 `withContext(Dispatchers.Main)` 里入队起播；服务未就绪时由 `pendingQueue` 暂存在 main 上补应用。
- **启动失败不得静默**：`MediaPlayService.start` 与 `startScheduledQueue` 都要捕获并上报（`ForegroundServiceStartNotAllowedException` 单独识别 → 发"点击开始播放"通知）。
- **触发结果落盘**：每次触发把 `(时刻, 成功/失败码)` 写入 `player_prefs`（`scheduled_playback_last_*`），失败码 `missed / no_exact / fgs_denied / failed`。子页展示「上次触发」，把"没到点""到点失败""被系统拦"三种情况区分开——此前失败只进 logcat，用户只看到"闹钟没响"。

### 2. 到点出声
- 3 秒音量渐入到计划上限（默认 40%，`player.volume` 倍率，天然不超过当前媒体音量），播放通知带"停止"。
- 音频焦点：`MediaPlayService` 的焦点监听器从"空实现"改为真实响应——`LOSS` / `LOSS_TRANSIENT` → 暂停，`GAIN` 不自动恢复（恢复由用户手动）。无人值守出声时若不响应焦点，会与通话/其他播放器叠音。

### 3. 定时关闭（v1.6.7 功能，v2.2.26 迁位）
- 计时器从 `PlayerViewModel`（`viewModelScope + delay`）迁到播放层 `PlaybackController.sleepTimer`（`SleepTimerController`）。**归属判据**：计时器必须与 ExoPlayer 同生命周期——挂在 ViewModel 上时，Activity 一 finish 定时就没了，而播放还在前台服务里继续。
- 剩余时间按 `SystemClock.elapsedRealtime` 计算截止点，不再用 `delay` 递减：Doze 期间 CPU 挂起、`delay` 不推进，递减法会把 30 分钟等成 50 分钟。
- 语义与选项不变：一次性（N 分钟 / 播完本章）、全局（每次开始播放重置，一次性激活期间不触发）。UI 读取仍走 ViewModel 同名属性（`sleepOnceRemaining` / `sleepOnceMode` / `sleepOnceMinutes` / `globalSleepMinutes`），由播放层状态派生，Activity 重建后能还原"剩余 / 播完本章"。

### 4. 信息架构
- 设置主页"播放与外观"区新增独立入口"定时播放"（`AppIcons.Alarm`），与"定时关闭"并列；主页仍只列配置项、不放开关。
- 子页结构同缓存子页：返回箭头 + 标题（titleMedium）+ 说明 + 配置项卡片；开关、时间、精确闹钟授权状态（可点击跳转）、下次触发、作品选择、起始方式、音量上限。
- 子页与作品选择页均可纵向滚动（作品多时不被裁切；内容高度超出屏幕时必须能上滑）。
- **启用前置条件**：未选作品时开关置为不可用，同行显示"选择作品后才能启用"，点整行进入作品选择——不允许出现"点了没反应"。
- **时间选择**：点击时间行弹出小时/分钟双转盘（`LazyColumn` + snapFling 实现，不用 `NumberPicker`——其文字色跟随系统主题，深色模式下与自定义主题冲突）；取消不落库。
- **触发诊断**：子页提供「立即试听」——走与到点完全相同的链路（`ACTION_START_NOW` → Launcher → 前台服务 → 渐入，带 `EXTRA_FORCE` 忽略 enabled），用于把"系统没叫醒"和"代码没播起来"分开；旁边显示「上次触发」的时刻与结果。
- **"明天才响"必须提示**：`nextTriggerAt` 在今天该时刻已过时取明天；子页在此情况下红字提示"今天该时刻已过，将在明天触发"，避免用户以为闹钟失效。

### 5. 多条闹钟（v2.2.29）
- **数据**：`ScheduledAlarm(id, enabled, hour, minute, workId, startMode, fadeInSeconds, volumeCapPercent, invalid)`，`ScheduledAlarmStore` 以 JSON 存 `player_prefs`（键 `scheduled_alarms_v2`）。不用 Room：闹钟是低频小对象，且 Receiver 冷启动读取要走最轻路径（Room 首启要迁移校验）。
- **id 不复用**：`newId()` 单调递增，删除后不复用——`PendingIntent` 按 requestCode 判等，复用 id 会让旧闹钟的待发意图命中新闹钟。
- **调度隔离**：`requestCode = 7300 + id`，广播带 `EXTRA_ALARM_ID`；到点只重排本条，`rescheduleAll()` 只用于开机/升级/改时间。
- **页面拆分**：`定时播放` = 管理页（清单 + 「添加闹钟」+ 授权/下次/上次触发）；单条配置全在编辑页（时间转盘、作品、启用、起始方式、音量、立即试听、删除）。**删除只放编辑页**——列表行点击已经用来进编辑，再叠滑动手势只会误删。
- **迁移**：`scheduled_playback_*` 旧键在首次读取时转成第一条闹钟，迁移后立即写回列表；旧键保留（回滚安全）。
- **已知限制**：两条闹钟撞同一分钟时会先后起播，后者覆盖前者（ExoPlayer 单例）；未做排队合并。

### 6. 音量提升（媒体流补偿）与新建/编辑页分离（v2.2.30）
- **为什么不能靠 `player.volume` 突破静音**：`player.volume` 是 0–1 的乘法因子，作用在 `USAGE_MEDIA` 的 `STREAM_MUSIC` 上；媒体流为 0 时乘出必为 0。要出声必须改流音量本身（`AudioManager.setStreamVolume(STREAM_MUSIC, ...)`，需 `MODIFY_AUDIO_SETTINGS`）。
- **边界（用户明确要求）**：只抬 `STREAM_MUSIC`，**不突破勿扰与静音模式**——不用 `STREAM_ALARM`（会穿静音/震动）、不改 ringer mode。`isVolumeFixed` 设备与勿扰拒绝时不生效，但要保证起播照常进行。
- **唯一出口**：`player/VolumeBoostController.kt`。`apply(context, percent)` 先记原值再抬到目标；`restore()` 只在"当前值仍等于我们写下去的值"时还原（用户中途手动调过就保留用户的）。`restoreStale(context)` 用 prefs 里的 `volume_boost_applied_index` 处理"进程被杀把音量停在补偿值"的残留，服务 `onCreate` 先调一次。
- **还原时机**：`PlaybackController` 的 `onIsPlayingChanged(false)`、`detach()`、`setQueue()` / `prepareFolder()`（用户接管播别的内容）、`MediaPlayService.onDestroy()`。
- **起播顺序**：补偿必须在渐入之前（`PlaybackLauncher` 里先补偿再 `startScheduledQueue`），否则头几秒是在 0 音量上做渐入。补偿开启时相对系数固定 100%，关闭时沿用 `volumeCapPercent`（字段保留，UI 不再暴露，新建默认 100）。
- **页面分离**：新建页提交式（`createScheduledAlarm` 才落库，创建即启用，未选作品按钮禁用并写明前置条件，无启用开关）；编辑页即时保存（每次改动落库并重排该条）。两页共用「触发 / 内容 / 出声」三组与同一套行组件（`AlarmTimeRow` / `AlarmWorkRow` / `AlarmStartModeRows` / `AlarmAudioRows` / `AlarmWorkPicker`）。
- **出声组条件展开**：开关关只显示"遵循系统媒体音量"+"媒体音量为 0 则无声"（error 色）；开才展开目标音量滑条（10–100%、步进 5%）与当前媒体音量参照。同一时刻只暴露一个音量数字——旧的三档"音量上限"必须移除，否则两个数字并列会被理解成叠加。

### 7. 起播渐入曲线与时长档位（v2.2.31）
- **问题**：v2.2.30 固定 3 秒 + 线性上升，线性前半段就接近满幅，听感等于"啪一下出声"（用户反馈"突然播放体感太差"）。
- **曲线归属**：`core/FadeCurve.kt` 是唯一出处。幂曲线 `min(1, (p/0.85)^2.4)`，起点 `FADE_START_GAIN = 0.06`：0.25 → 6.5%，0.5 → 32%，0.85 → 100%。起点不为 0，否则头一两秒静音会被当成"没起来"。
- **档位**：10 / 30 / 60 / 120 秒，默认 30；`normalizeSeconds` 把 <10 秒的历史值归到 30（v2.2.30 的 3 秒即属"修复"对象）。档位与补偿开关互不依赖，新建与编辑各自独立。
- **打断**：渐入期间用户按音量键（`VolumeBoostController.userAdjusted`：当前流音量 ≠ 我们写下去的值）→ 立即落到目标并终止；`onIsPlayingChanged(false)`、`setQueue` / `prepareFolder`（接管）、`detach` 同样终止。**不允许**"用户已经调了，渐入还在爬"。
- **与补偿的顺序**：补偿先让流音量到位，渐入再从 6% 爬到 100%（相对）。两者作用在不同层（流音量 vs 相对增益），不叠加跳变。
- **spec 分层**：曲线细节从「到点出声策略与音频焦点」拆出为独立 Requirement「起播渐入曲线与时长档位」，避免单条需求超 500 字触发 `validate --strict` 警告。

### 8. 重复日期与一次性闹钟（v2.2.32）
- **编码**：`repeatDays` 位掩码，bit0 周一 … bit6 周日，**0 = 只响一次**。不引入第二个布尔字段：日历里"一天都不选"本就是无效状态，拿它承载"仅一次"既省字段，又让老数据（无该字段 → 解析为 0x7F）自然等价于"每天"。
- **下次触发**：`nextTriggerAt(now, hour, minute, days)` 从今天起最多找 7 天，命中掩码才返回；"仅一次"（0）不限制星期，取最近的一次。`nextAcross` 逐条传入各自掩码取最小值。
- **一次性收尾**：Receiver 对 `repeatDays == 0` **不再重排下一次**；起播成功后 `enabled=false` + `cancel`，确认"错过"（>10 分钟）时同样关闭——否则"只响一次"会退化成次日又响。
- **交互**：`触发` 组多了「重复」行，弹窗里 7 个星期 chip + 「仅一次」；全关自动回"仅一次"；**在"每天"状态下点某一天 = 只要这一天**（不是把它从七天里去掉，那样用户得先关掉六天）。
- **清单可见**：管理页每行第三行显示摘要（每天 / 仅一次 / 周一、周三），否则用户看不出这条闹钟哪天响。
- **已知限制**：一次性闹钟若因未授权精确闹钟走到"点击开始播放"的降级路径，闹钟仍保持启用（等用户点），此时次日的重排已被跳过，不会误响第二次。

### 9. 播放循环与系列队列（v2.2.33）
- **三个词各管一件事**（见 GLOSSARY）：「循环模式」顺序/单曲/列表决定队列到头怎么办；「循环范围」专辑/系列决定队列里装什么；「重复日期」只属于闹钟，决定哪天响。界面上"重复"只指日期、"循环"只指播放，不再混用。
- **范围只对列表循环有意义**：顺序模式到队尾停止并在循环单位上记「已播完」；单曲模式忽略范围。
- **全局范围的效力边界**：设置里的「播放循环」只作用于普通播放（打开专辑/点曲目）；**闹钟的循环范围由目标类型自带**（选专辑就循环专辑、选系列就循环系列），全局设置不套用到闹钟。
- **系列队列构成**（`player/SeriesQueueBuilder`）：同一 `entryId` 内按归一化系列名匹配，专辑按系列序号升序（缺失排末，专辑名破平），跳空专辑并计数；`getWorksByEntry` 是按 `entry_index` 行 JOIN 出来的，必须按 workId 去重，否则每张专辑会被拼进队列 N 遍。
- **系列进度**：系列本身无位置，复用 `work_progress`——系列进度 = 系列内最近更新过进度的专辑 + 该专辑内位置；没有进度就从系列第一张第一条开始。
- **「已播完」标记**（`core/PlaybackCompletionStore`，ADR-0004）：`PlaybackController` 在 `STATE_ENDED` 时按 `queueOwnerId` 记在循环单位上；任意一次起播读后即清。这是"播完的专辑/系列被设为闹钟到点不响"的根因修复——此前完成态落盘的是末轨尾部位置。
- **到点不打断**：若到点时正在播放**同一个循环单位**（`currentQueueOwnerId` 相等且队列就绪），只应用音量补偿与渐入，不重建队列、不回退位置。
- **封面**：系列队列逐轨带所属专辑封面（`PlayableItem.coverUri`），媒体通知/锁屏随专辑切换，不再整队共用一个封面。
- **信息架构**：设置「播放与外观」新增“播放循环”入口（`AppIcons.AutoLoop`，摘要＝模式 · 范围），子页两个分区各为整行单选；闹钟目标选择页分「系列 / 专辑」两区，选中即返回，目标行下方显示“在这张专辑内循环 / 在整个系列内循环”。

---

## 十八、测试规则（v2.2.36）

- **断言必须落到最终消费方**。凡影响播放或系统状态的值（循环模式、播放速度、音量补偿），必须至少有一条用例断言真实
  `ExoPlayer` / `AudioManager` 上的结果；只断言 `PlaybackController` 字段或 VM 的 StateFlow 视为未覆盖。
- **接线要有契约测试**。"服务/入口忘了调用某个还原"这类缺陷在纯逻辑测试里恒真，`PlaybackWiringContractTest`
  对去注释后的源码断言关键调用点；新增同类启动期衔接必须同步加一条。
- **禁止零断言用例**。环境不支持断言就删除并写清原因（如 Robolectric 不实现 LocaleManager 写入），不得留绿色空壳。
- **涉及系统音量的改动必须覆盖"不穿越静音/勿扰"**，见 `VolumeBoostRingerIsolationTest`。
- **全链路成对交付（v2.2.37）**：每个用户可见动作必须同时给出
  A「页面事件 → 最终落点（prefs / Room / 闹钟 store / 真实播放器 / AudioManager）」与
  B「库种子 → 页面展示」两条用例，统一用 `flow/FlowHarness`（真 Room + 真 VM + 真 ExoPlayer）。
  只断言 VM 的 StateFlow 或 `PlaybackController` 字段不算覆盖。详见 `docs/testing-strategy.md`。
