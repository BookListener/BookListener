## 01-freeform-standard-parse
# 实施：`----` 自由格式标准结构解析（mean/name/data）

## 任务

- [x] 1.1 `core/Mp4IlstReader.kt`：`parseFreeForm` 改 `parseFreeFormItem`——遍历 `----` 容器子原子收集 mean/name/data；键 = `----:<mean>:<name>`（mean 缺省 `----:<name>`）；值 = data payload（跳 8B 头）；删除 `\0` 串联格式分支。
- [x] 1.2 同步注释（移除旧格式描述，指向本 spec）。

## 验收

- 编译通过；flow 测试场景 4-12 全绿（标准结构探针）。

## 02-real-probes
# 实施：skill（mutagen）生成真实结构测试文件替换手工探针

## 任务

- [x] 2.1 `app/src/test/resources/tagprobe/`：新增 9 个 `dt_*` 文件（标准 mean/name/data + v0/v1 mvhd + stik=2 + ©nam/©alb），mutagen 写入。
- [x] 2.2 删除 6 个手工 `\0` 格式探针 `probe_ff_*`。
- [x] 2.3 flow 测试场景 4-9 切换引用 `dt_*`；新增场景 10（多命名空间成对）/11（纯标准原子降级）/12（无系列）。

## 验收

- 全量 UT 340 用例 0 失败。

## 03-stik-width
# 实施：stik 解析 1B/2B/4B 宽度自适应（DT 暴露）

## 任务

- [x] 3.1 `core/Mp4IlstReader.kt`：stik 分支按 payloadLen 自适应（1B → u8；2B → u16；4B 前导 0 → u16(+2)）。

## 验收

- mutagen 写 1B stik 解析为 2；既有 2B/4B 布局回归不破。

## 04-docs-version-build
# 实施：文档同步、版本、构建、归档

## 任务

- [x] 4.1 SPECS.md 同步（§十六.2 解析链补标准结构说明；§九.4 系列字段条目补字节结构）。
- [x] 4.2 `app/build.gradle`：versionCode 120（versionName 2.2.22）。
- [x] 4.3 全量 UT + debug APK 构建 + aapt 核验。
- [x] 4.4 git 提交（实现+测试+探针+openspec；SPECS 同步两笔）+ `openspec archive <id> --yes`。

## 验收

- APK versionCode 120；归档完成；工作区干净。
