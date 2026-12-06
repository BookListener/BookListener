package com.booklistener.player

import com.booklistener.core.AlbumStore
import com.booklistener.core.AudioItem
import com.booklistener.core.FolderProgressLogic
import com.booklistener.core.SavedEntryStore
import com.booklistener.core.ScheduledStartMode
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
    val coverUri: String?
)

/**
 * 定时播放队列构建（spec: scheduled-playback）。
 *
 * 到点那一刻进程是冷的：没有 Activity、没有被浏览过的列表，队列只能从库里重建——
 * 作品（workId）→ 条目来源 → 曲目清单（sortRank 落库）→ 进度定位（续播/第一章）。
 * 这里只做 DB 部分，保持可测；Uri 解析与起播在 [PlaybackLauncher]。
 */
object ScheduledPlaybackQueue {

    fun build(db: AppDatabase, workId: Long, startMode: ScheduledStartMode): Result<ScheduledQueuePlan> {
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
        val (startIndex, startPositionMs) = if (startMode == ScheduledStartMode.FIRST) {
            0 to 0L
        } else {
            FolderProgressLogic.resolveStart(items, WorkStore(dao).load(workId))
        }
        return Result.success(
            ScheduledQueuePlan(
                workId = workId,
                workTitle = work.title,
                ownerId = "work:$workId",
                entryId = entryId,
                items = items,
                startIndex = startIndex,
                startPositionMs = startPositionMs,
                coverUri = work.coverUri ?: entry.coverUri
            )
        )
    }
}