# scan-progress-position Specification

## Purpose
扫描进度反馈：所有触发扫描的入口（新增/进入内容列表自动扫/刷新）走同一进度链路；文件夹管理主列表的进度按条目归属贴行显示（对应文件夹下方，仅汇总），内容文件列表页保持置顶；完成路径保留失败驻留直到下次扫描覆盖。

## Requirements

### Requirement: 扫描进度触发全覆盖（新增/刷新一致）

App MUST 使所有触发扫描的入口都走同一进度链路（`onProgress → ScanProgressState → ScanProgressModule`）：新增（`scanFolder`）、进入内容文件列表自动扫（`openManageFolder`）、刷新（`refreshEntry`）。刷新必须置 `scanningEntryId` 并传 `onProgress` 回调；扫描中显示 N/M + 当前文件 + 重试计数，完成有失败驻留、无失败消失。

#### Scenario: 刷新显示进度

- **WHEN** 在内容文件列表页点击「刷新」
- **THEN** 显示与新增一致的扫描进度（扫描中 N/M + 当前文件；有失败驻留清单、无失败消失）

#### Scenario: 完成路径保留失败驻留

- **WHEN** 扫描完成且 `failedFiles` 非空
- **THEN** 失败清单驻留展示（贴行/置顶按位置规则），不得被完成路径末尾清空

### Requirement: 扫描进度位置（主列表贴行）

App MUST 使文件夹管理主列表的扫描进度显示在**对应的文件夹条目下方**（`scanProgress.entryId == entry.id` 贴行渲染），而非列表顶部全局置顶；顶部全局进度模块不得存在。内容文件列表页（进入文件夹后）进度保持置顶展示。

#### Scenario: 主列表贴行

- **WHEN** 某文件夹条目正在扫描或扫描完成有失败
- **THEN** 进度（仅汇总，`interactive=false`）显示在该文件夹条目下方，其余条目下方不显示

#### Scenario: 内容文件列表置顶

- **WHEN** 在内容文件列表页内扫描/刷新
- **THEN** 进度保持置顶展示（含展开失败清单与重试）
