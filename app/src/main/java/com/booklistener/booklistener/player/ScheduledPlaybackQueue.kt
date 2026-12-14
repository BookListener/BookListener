package com.booklistener.player

import com.booklistener.core.AlarmTargetType
import com.booklistener.core.AlbumStore
import com.booklistener.core.AudioItem
import com.booklistener.core.FolderProgressLogic
import com.booklistener.core.PlaybackCompletionStore
import com.booklistener.core.SavedEntryStore
import com.booklistener.core.ScheduledAlarm
import com.booklistener.core.ScheduledStartMode
import com.booklistener.core.WorkProgress
import com.booklistener.core.WorkStore
import com.booklistener.core.toAudioItem
import com.booklistener.db.AppDatabase

/** 定时播放要重建的队列（DB 层产物，Uri 解析前） */
data class ScheduledQueuePlan(
    val workId: Long,
    val workTitle: String,
    val ownerId: String,
    val entryId: String,
    val items: List<AudioItem>,
    val startIndex: Int,
    val startPositionMs: Long,
    val coverUri: String?,
    /** v2.2.33：与 [items] 等长的逐轨封面（系列队列跨专辑时通知/锁屏跟着换） */
    val itemCovers: List<String?> = emptyList(),
    /** 「已播完」标记的键（循环单位） */
    val unitKey: String = "",
    /** 循环单位的展示名：专辑名或系列名 */
    val unitLabel: String = "",
    /** 系列内因无可播曲目跳过的专辑数 */
    val skippedAlbums: Int = 0
)

/**
 * 定时播放队列构建（spec: scheduled-playback / playback-repeat）。
 *
 * 到点那一刻进程是冷的：没有 Activity、没有被浏览过的列表，队列只能从库里重建——
 * 循环单位（专辑或系列）→ 条目来源 → 曲目清单（sortRank 落库）→ 进度定位（续播/第一章）。
 * 这里只做 DB 部分，保持可测；Uri 解析与起播在 [PlaybackLauncher]。
 */
object ScheduledPlaybackQueue {

    /** 专辑目标（兼容旧签名：v2.2.32 之前只有 workId） */
    fun build(db: AppDatabase, workId: Long, startMode: ScheduledStartMode): Result<ScheduledQueuePlan> =
        build(db, ScheduledAlarm(id = 0L, workId = workId, startMode = startMode))

    fun build(db: AppDatabase, alarm: ScheduledAlarm): Result<ScheduledQueuePlan> = when (alarm.targetType) {
        AlarmTargetType.ALBUM -> buildAlbum(db, alarm)
        AlarmTargetType.SERIES -> buildSeries(db, alarm)
    }

    private fun buildAlbum(db: AppDatabase, alarm: ScheduledAlarm): Result<ScheduledQueuePlan> {
        val workId = alarm.workId ?: return Result.failure(IllegalStateException("alarm has no work"))
        val dao = db.dao()
        val work = kotlinx.coroutines.runBlocking { dao.getWorkById(workId) }
            ?: return Result.failure(IllegalStateException("work $workId not found"))
        val entryId = kotlinx.coroutines.runBlocking { dao.getEntryIdByWorkId(workId) }
            ?: return Result.failure(IllegalStateException("work $workId has no entry"))
        val entry = SavedEntryStore(dao).load().firstOrNull { it.id == entryId }
            ?: return Result.failure(IllegalStateException("entry $entryId not found"))
        if (!entry.isLocal) {
            return Result.failure(IllegalStateException("network entry not supported"))
        }
        val files = AlbumStore(dao).allSongs(workId)
        if (files.isEmpty()) {
            return Result.failure(IllegalStateException("work $workId has no playable items"))
        }
        val items = files.map { it.toAudioItem(entry.sourceType) }
        val unitKey = PlaybackCompletionStore.workKey(workId)
        val cover = work.coverUri ?: entry.coverUri
        val (startIndex, startPos) = startIndexFor(items, alarm, unitKey, WorkStore(dao).load(workId))
        return Result.success(
            ScheduledQueuePlan(
                workId = workId,
                workTitle = work.title,
                ownerId = "work:$workId",
                entryId = entryId,
                items = items,
                startIndex = startIndex,
                startPositionMs = startPos,
                coverUri = cover,
                itemCovers = List(items.size) { cover },
                unitKey = unitKey,
                unitLabel = work.title
            )
        )
    }

    private fun buildSeries(db: AppDatabase, alarm: ScheduledAlarm): Result<ScheduledQueuePlan> {
        val anchorId = alarm.workId ?: return Result.failure(IllegalStateException("alarm has no work"))
        val series = SeriesQueueBuilder.build(db, anchorId).getOrElse { return Result.failure(it) }
        val unitKey = PlaybackCompletionStore.seriesKey(series.entryId, series.normalizedSeries)
        val items = series.items
        if (items.isEmpty()) {
            return Result.failure(IllegalStateException("series has no playable items"))
        }
        val completed = PlaybackCompletionStore.isCompleted(unitKey)
        val anchor = series.albums.firstOrNull { it.workId == anchorId } ?: series.albums.first()
        val (startIndex, startPositionMs) = if (alarm.startMode == ScheduledStartMode.FIRST || completed) {
            // 循环单位是系列：开头 = 系列第一张专辑第一条（不是锚点专辑）。播完/选"从头"都落这里。
            0 to 0L
        } else {
            // 系列进度 = 系列内"最近更新过进度"的那张专辑 + 位置；没有进度就从目标专辑开头
            val recent = mostRecentProgress(db, series.albums.map { it.workId })
            if (recent == null) {
                0 to 0L
            } else {
                val album = series.albums.first { it.workId == recent.workId }
                val (idx, pos) = FolderProgressLogic.resolveStart(album.items, recent.progress)
                (series.offsetOf(album.workId) + idx) to pos
            }
        }
        return Result.success(
            ScheduledQueuePlan(
                workId = anchor.workId,
                workTitle = anchor.title,
                ownerId = "series:${series.entryId}:${series.normalizedSeries}",
                entryId = series.entryId,
                items = items,
                startIndex = startIndex.coerceIn(0, items.lastIndex),
                startPositionMs = startPositionMs,
                coverUri = anchor.coverUri,
                itemCovers = series.itemCovers,
                unitKey = unitKey,
                unitLabel = series.seriesName.ifBlank { anchor.title },
                skippedAlbums = series.skippedCount
            )
        )
    }

    private data class RecentProgress(val workId: Long, val progress: WorkProgress)

    private fun mostRecentProgress(db: AppDatabase, workIds: List<Long>): RecentProgress? {
        val dao = db.dao()
        var best: RecentProgress? = null
        for (id in workIds) {
            val entity = kotlinx.coroutines.runBlocking { dao.getWorkProgress(id) } ?: continue
            if (best == null || entity.updatedAt > best.progress.updatedAt) {
                best = RecentProgress(
                    id,
                    WorkProgress(
                        workId = entity.workId,
                        fileUri = entity.fileUri,
                        orderIndex = entity.orderIndex,
                        matchMode = entity.matchMode,
                        positionMs = entity.positionMs,
                        speed = entity.speed,
                        updatedAt = entity.updatedAt
                    )
                )
            }
        }
        return best
    }

    /**
     * 起播位置：第一章 / 续播；**循环单位已播完则从开头**（v2.2.33 修复"播完的专辑当闹钟不响"）。
     */
    private fun startIndexFor(
        items: List<AudioItem>,
        alarm: ScheduledAlarm,
        unitKey: String,
        record: WorkProgress?
    ): Pair<Int, Long> {
        if (alarm.startMode == ScheduledStartMode.FIRST) return 0 to 0L
        if (PlaybackCompletionStore.isCompleted(unitKey)) return 0 to 0L
        return FolderProgressLogic.resolveStart(items, record)
    }
}
