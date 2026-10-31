## 01-progress-state-entry
# 实施：ScanProgressState 增加 entryId + 三处触发写入

## 任务

- [x] 1.1 `ui/PlayerViewModel.kt`：`ScanProgressState` 增加 `entryId` 字段（归属文件夹条目 id）。
- [x] 1.2 `scanFolder` / `openManageFolder`：扫描中回调与完成终态均写 `entryId`；完成路径不再无条件清空 `_scanProgress`（保留失败驻留）。

## 验收

- 编译通过；全量 UT 回归 340 用例 0 失败。

## 02-refresh-progress
# 实施：refreshEntry 补进度链路

## 任务

- [x] 2.1 `refreshEntry`：置 `scanningEntryId` + `onProgress → _scanProgress`（本地/网盘一致）；完成有失败驻留、无失败消失。

## 验收

- 编译通过；刷新时内容文件列表页显示与新增一致的进度。

## 03-mainlist-inline
# 实施：文件夹管理主列表进度贴行

## 任务

- [x] 3.1 `ui/FolderManageScreen.kt`：主列表移除顶部全局 `ScanProgressModule`；`LazyColumn` 按 `scanProgress.entryId == entry.id` 贴行渲染仅汇总卡片。
- [x] 3.2 `ScanProgressModule` 增加 `inlineRow` 参数（贴行缩进对齐行内容，horizontal 12dp）。

## 验收

- 编译通过；主列表进度贴对应文件夹条目下方，其余条目不显示。

## 04-version-build-archive
# 实施：版本、构建、文档、归档

## 任务

- [x] 4.1 `app/build.gradle`：versionCode 121 / versionName 2.2.23。
- [x] 4.2 全量 UT 回归 + debug APK 构建 + aapt 核验。
- [x] 4.3 SPECS.md 同步（扫描进度触发与位置条目）。
- [x] 4.4 git 提交 + `openspec archive <id> --yes`。

## 验收

- APK versionCode 121；归档完成；工作区干净。
