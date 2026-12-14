# 循环单位完成标记记在 preferences，不写进进度表

Status: accepted

一个循环单位（一张专辑或一个系列）播完之后，下一次起播必须从头的第一轨开始，而不是从"上次停下的位置"继续。之前没有这个标记：`work_progress` 只存 `(uri, orderIndex, positionMs)`，播完整张专辑后落盘的恰好是末轨尾部位置——于是"播完的专辑被设为闹钟"会在到点时从末尾起播，几秒内 ENDED，用户感知为"闹钟没响"。

决定：新增 `core/PlaybackCompletionStore`，键 `(w:<workId>)` / `(s:<entryId>:<normSeries>)` 存进 `player_prefs` 的 StringSet，播完写入、一次起播读后即清。

理由：`work_progress` 的写入是 5 秒节流 upsert，多一个布尔列会被每次进度保存覆盖，要保留就得把 upsert 改成"排除该列"的两段式 SQL 并加一次 Room 迁移；而完成标记是"播完待重听"的瞬时状态，不是书库元数据，丢了只影响一次起播位置。判据是"末轨剩余时长阈值"的方案被否掉：长章节下阈值判不准，且"一律从头"会毁掉续播体验。
