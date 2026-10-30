# m4a-m4b-series-freeform-priority Specification

## MODIFIED Requirements

### Requirement: 自由格式键保留命名空间

App MUST 使 `Mp4IlstReader` 解析 `----` 自由格式原子时输出键保留命名空间（mean）：键 = `----:<mean>:<name>`（mean 非空）；mean 缺省保持 `----:<name>`（视为独立命名空间）。解析基于 MP4 标准三子原子结构：`----` 容器内依次为 `mean`（命名空间）/ `name`（字段名）/ `data`（值，跳过 8B version/flags+预留头）；不得按 data payload 内 `\0` 串联格式解析（非标准，仅存于旧手工探针，已移除）。

#### Scenario: 命名空间保留

- **WHEN** `----` 原子为标准三子原子结构（mean=`nsA`、name=`SERIES`、data=三体，mutagen/iTunes/Plex/ABS 写入形态）
- **THEN** 输出键 `----:nsA:SERIES`（value=三体）

#### Scenario: issuer 为空

- **WHEN** `----` 原子为标准三子原子结构（无 mean、name=`SERIES`、data=三体）
- **THEN** 输出键 `----:SERIES`（视为独立命名空间）

## ADDED Requirements

### Requirement: 数值原子宽度自适应（stik）

App MUST 使 `stik` 解析兼容 1B/2B/4B 值（mutagen 写 1B、iTunes 写 2B、旧工具 4B），不得以 `u16` 读取 1B payload 造成越界（实测 1B 值 2 被拼成 512）。

#### Scenario: mutagen 1B stik

- **WHEN** data 子原子 payload 为 1B `\x02`
- **THEN** 输出 stik=2（媒体类型有声书）
