package com.booklistener.player

import com.booklistener.core.AlbumStore
import com.booklistener.core.AudioItem
import com.booklistener.core.HomeAlbumGrouping
import com.booklistener.core.SavedEntryStore
import com.booklistener.core.WorkBackfill
import com.booklistener.core.toAudioItem
import com.booklistener.db.AppDatabase
import com.booklistener.db.WorkEntity

/**
 * 系列队列构建（v2.2.33，spec: playback-repeat）。
 *
 * 系列（Series）是归一化系列名的聚合，此前只是浏览维度（SPECS §十三.8 明文"无系列级播放入口"）；
 * 本次把循环范围做成一等设置后，系列必须能作为队列：按系列序号升序把**同一条目**内的专辑
 * 拼成一个队列，专辑内仍按 `sortRank`（SQL 已排序）。
 *
 * 边界（已与用户确认）：
 * - **只取同一条目**：同名系列可能横跨两个本地文件夹甚至本地+网盘，跨条目拼队列会把网盘
 *   卷进来（离线播不了），不同来源的同名系列也往往是不同版本。
 * - **没有曲目的专辑跳过**，不让整夜循环卡在一张空专辑上。
 */
data class SeriesAlbumSegment(
    val workId: Long,
    val title: String,
    val coverUri: String?,
    val seriesNumber: String?,
    val items: List<AudioItem>
)

data class SeriesQueuePlan(
    val entryId: String,
    val seriesName: String,
    /** 归一化系列名（分期/单位键用） */
    val normalizedSeries: String,
    val albums: List<SeriesAlbumSegment>,
    /** 系列内因无可播曲目被跳过的专辑数 */
    val skippedCount: Int
) {
    /** 拼好的整队曲目（顺序 = 系列序号 → 专辑内 sortRank） */
    val items: List<AudioItem> get() = albums.flatMap { it.items }

    /** 与 [items] 等长的逐轨封面（媒体通知/锁屏按当前专辑切换封面） */
    val itemCovers: List<String?> get() = albums.flatMap { album -> album.items.map { album.coverUri } }

    /** 某专辑第一轨在整队中的下标 */
    fun offsetOf(workId: Long): Int {
        var offset = 0
        for (album in albums) {
            if (album.workId == workId) return offset
            offset += album.items.size
        }
        return 0
    }
}

object SeriesQueueBuilder {

    fun build(db: AppDatabase, anchorWorkId: Long): Result<SeriesQueuePlan> {
        val dao = db.dao()
        val anchor = kotlinx.coroutines.runBlocking { dao.getWorkById(anchorWorkId) }
            ?: return Result.failure(IllegalStateException("work $anchorWorkId not found"))
        val normalized = WorkBackfill.norm(anchor.series)
        if (normalized.isEmpty()) {
            return Result.failure(IllegalStateException("work $anchorWorkId has no series"))
        }
        val entryId = kotlinx.coroutines.runBlocking { dao.getEntryIdByWorkId(anchorWorkId) }
            ?: return Result.failure(IllegalStateException("work $anchorWorkId has no entry"))
        val entry = SavedEntryStore(dao).load().firstOrNull { it.id == entryId }
            ?: return Result.failure(IllegalStateException("entry $entryId not found"))
        // getWorksByEntry 是按 entry_index 行 JOIN 出来的，同一作品会出现 N 次（N=曲目数）；
        // 拼队列前必须按作品去重，否则每张专辑会被重复塞进队列 N 遍。
        val works = kotlinx.coroutines.runBlocking { dao.getWorksByEntry(entryId) }
            .filter { WorkBackfill.norm(it.series) == normalized }
            .distinctBy { it.id }
        if (works.isEmpty()) {
            return Result.failure(IllegalStateException("series $normalized has no album"))
        }
        val ordered = works.sortedWith { a, b ->
            val c = HomeAlbumGrouping.compareSeriesNumber(a.seriesNumber, b.seriesNumber)
            if (c != 0) c else HomeAlbumGrouping.naturalCompare(a.title, b.title)
        }
        val albums = mutableListOf<SeriesAlbumSegment>()
        var skipped = 0
        for (work in ordered) {
            val songs = AlbumStore(dao).allSongs(work.id)
            if (songs.isEmpty()) {
                skipped++
                continue
            }
            albums += SeriesAlbumSegment(
                workId = work.id,
                title = work.title,
                coverUri = work.coverUri ?: entry.coverUri,
                seriesNumber = work.seriesNumber,
                items = songs.map { it.toAudioItem(entry.sourceType) }
            )
        }
        if (albums.isEmpty()) {
            return Result.failure(IllegalStateException("series $normalized has no playable items"))
        }
        return Result.success(
            SeriesQueuePlan(
                entryId = entryId,
                seriesName = displayName(ordered),
                normalizedSeries = normalized,
                albums = albums,
                skippedCount = skipped
            )
        )
    }

    /** 显示名取系列字段的原始首值（与主页分组头一致） */
    private fun displayName(works: List<WorkEntity>): String =
        works.firstOrNull { !it.series.isNullOrBlank() }?.series ?: ""

    /** 该专辑所属系列的归一化名；没有系列返回空串 */
    fun normalizedSeriesOf(work: WorkEntity?): String = WorkBackfill.norm(work?.series)
}
