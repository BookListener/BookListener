package com.booklistener.flow

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.booklistener.core.AlarmTargetType
import com.booklistener.core.IndexedFile
import com.booklistener.core.PlaybackCompletionStore
import com.booklistener.core.SavedEntry
import com.booklistener.core.ScheduledAlarm
import com.booklistener.core.ScheduledStartMode
import com.booklistener.core.SourceType
import com.booklistener.core.WorkStore
import com.booklistener.db.AppDatabase
import com.booklistener.player.ScheduledPlaybackQueue
import com.booklistener.player.SeriesQueueBuilder
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v2.2.33 播放循环重构（spec: playback-repeat）。
 *
 * 覆盖三件本轮真正改掉的事：
 * 1. 系列范围：队列按系列序号把**同一条目**内的专辑拼成一队，起播定位在锚点专辑内；
 * 2. 系列范围拒绝跨条目合并（同名系列在另一个条目里也不算同一单位）；
 * 3. 「已播完」标记：播完的循环单位下次从第一轨起重播（这正是"播完的专辑当闹钟不响"的修复）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SeriesRepeatFlowTest {

    private lateinit var db: AppDatabase
    private val localEntryId = "content://tree/series-local"
    private val otherEntryId = "content://tree/series-other"

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        PlaybackCompletionStore.init(ctx)
        PlaybackCompletionStore.clear(PlaybackCompletionStore.workKey(1L))
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        runBlocking {
            db.dao().upsertSavedEntry(
                SavedEntry(
                    id = localEntryId,
                    displayName = "系列文件夹",
                    uri = localEntryId,
                    sourceType = SourceType.LOCAL,
                    fileCount = 6
                ).toEntity(0)
            )
            db.dao().saveEntryIndexWithWorks(
                entryId = localEntryId,
                folderName = "系列文件夹",
                sourceScope = "LOCAL",
                files = listOf(
                    IndexedFile("卷一 一", "uri://a1", album = "卷一", track = 1, durationMs = 60_000L, rawName = "a1.mp3", series = "凡人修仙传", seriesNumber = "1"),
                    IndexedFile("卷一 二", "uri://a2", album = "卷一", track = 2, durationMs = 60_000L, rawName = "a2.mp3", series = "凡人修仙传", seriesNumber = "1"),
                    IndexedFile("卷二 一", "uri://b1", album = "卷二", track = 1, durationMs = 60_000L, rawName = "b1.mp3", series = "凡人修仙传", seriesNumber = "2"),
                    IndexedFile("卷二 二", "uri://b2", album = "卷二", track = 2, durationMs = 60_000L, rawName = "b2.mp3", series = "凡人修仙传", seriesNumber = "2"),
                    IndexedFile("卷二 三", "uri://b3", album = "卷二", track = 3, durationMs = 60_000L, rawName = "b3.mp3", series = "凡人修仙传", seriesNumber = "2")
                )
            )
            db.dao().upsertSavedEntry(
                SavedEntry(
                    id = otherEntryId,
                    displayName = "另一个文件夹",
                    uri = otherEntryId,
                    sourceType = SourceType.LOCAL,
                    fileCount = 1
                ).toEntity(1)
            )
            db.dao().saveEntryIndexWithWorks(
                entryId = otherEntryId,
                folderName = "另一个文件夹",
                sourceScope = "LOCAL",
                files = listOf(
                    IndexedFile("异卷 一", "uri://c1", album = "异卷", track = 1, durationMs = 60_000L, rawName = "c1.mp3", series = "凡人修仙传", seriesNumber = "9")
                )
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun workIdOf(entryId: String, album: String): Long = runBlocking {
        db.dao().getWorksByEntry(entryId).first { it.title == album }.id
    }

    @Test
    fun seriesQueue_stitchesAlbumsWithinSameEntryInSeriesOrder() {
        val anchor = workIdOf(localEntryId, "卷二")

        val plan = SeriesQueueBuilder.build(db, anchor).getOrThrow()

        assertEquals("系列只取同一条目内的专辑", localEntryId, plan.entryId)
        assertEquals("按系列序号排序", listOf("卷一", "卷二"), plan.albums.map { it.title })
        assertEquals("整系列曲目拼接", 5, plan.items.size)
        assertEquals("卷二第一轨在整队里的下标", 2, plan.offsetOf(anchor))
        assertEquals("跨条目同名系列不合并", 0, plan.skippedCount)
    }

    @Test
    fun seriesAlarm_resumesInsideAnchorAlbumAtSeriesOffset() {
        val anchor = workIdOf(localEntryId, "卷二")
        // 卷二听到第二轨 20s
        WorkStore(db.dao()).save(anchor, "uri://b2", 1, 20_000L, 1)
        val alarm = ScheduledAlarm(
            id = 1L,
            hour = 7,
            minute = 0,
            workId = anchor,
            startMode = ScheduledStartMode.RESUME,
            targetType = AlarmTargetType.SERIES,
            seriesKey = "凡人修仙传"
        )

        val plan = ScheduledPlaybackQueue.build(db, alarm).getOrThrow()

        assertEquals("队列 = 整个系列", 5, plan.items.size)
        assertEquals("定位 = 锚点专辑偏移 + 专辑内位置", 3, plan.startIndex)
        assertEquals("带上次进度", 20_000L, plan.startPositionMs)
        assertEquals("ownerId 按系列单位", "s:$localEntryId:凡人修仙传", plan.ownerId.replace("series:", "s:"))
        assertEquals("清单展示系列名", "凡人修仙传", plan.unitLabel)
        assertEquals("逐轨封面与曲目等长", plan.items.size, plan.itemCovers.size)
    }

    @Test
    fun seriesAlarm_picksMostRecentAlbumOfSeries() {
        val anchor = workIdOf(localEntryId, "卷一")
        val second = workIdOf(localEntryId, "卷二")
        // 卷一很久以前听过，卷二刚刚听过 → 系列续播应落在卷二
        // 直接写实体以固定 updatedAt：连续两次 save 会落在同一毫秒里，比不出"最近"
        runBlocking {
            db.dao().upsertWorkProgress(
                com.booklistener.db.WorkProgressEntity(
                    workId = anchor, fileUri = "uri://a2", orderIndex = 1,
                    matchMode = 1, positionMs = 5_000L, speed = 1f, updatedAt = 1_000L
                )
            )
            db.dao().upsertWorkProgress(
                com.booklistener.db.WorkProgressEntity(
                    workId = second, fileUri = "uri://b1", orderIndex = 0,
                    matchMode = 1, positionMs = 1_000L, speed = 1f, updatedAt = 2_000L
                )
            )
        }
        val alarm = ScheduledAlarm(
            id = 2L,
            hour = 7,
            minute = 0,
            workId = anchor,
            startMode = ScheduledStartMode.RESUME,
            targetType = AlarmTargetType.SERIES,
            seriesKey = "凡人修仙传"
        )

        val plan = ScheduledPlaybackQueue.build(db, alarm).getOrThrow()

        assertEquals("系列进度 = 最近更新的那张专辑", 2, plan.startIndex)
        assertEquals(1_000L, plan.startPositionMs)
    }

    @Test
    fun completedAlbum_restartsFromHeadInsteadOfLastTrackTail() {
        val workId = workIdOf(localEntryId, "卷一")
        // 播完的典型残留：记录停在末轨尾部
        WorkStore(db.dao()).save(workId, "uri://a2", 1, 60_000L, 1)
        PlaybackCompletionStore.markCompleted(PlaybackCompletionStore.workKey(workId))

        val plan = ScheduledPlaybackQueue.build(
            db,
            ScheduledAlarm(id = 3L, workId = workId, startMode = ScheduledStartMode.RESUME)
        ).getOrThrow()

        assertEquals("播完的专辑应从第一轨重播", 0, plan.startIndex)
        assertEquals("且不带旧位置", 0L, plan.startPositionMs)
    }

    @Test
    fun completedSeries_restartsFromSeriesHead() {
        val anchor = workIdOf(localEntryId, "卷二")
        val unitKey = PlaybackCompletionStore.seriesKey(localEntryId, "凡人修仙传")
        PlaybackCompletionStore.markCompleted(unitKey)
        val alarm = ScheduledAlarm(
            id = 4L,
            hour = 7,
            minute = 0,
            workId = anchor,
            startMode = ScheduledStartMode.RESUME,
            targetType = AlarmTargetType.SERIES,
            seriesKey = "凡人修仙传"
        )

        val plan = ScheduledPlaybackQueue.build(db, alarm).getOrThrow()

        assertEquals("整个系列播完 → 从系列第一张第一条开始", 0, plan.startIndex)
        assertEquals(0L, plan.startPositionMs)
    }

    @Test
    fun albumTarget_keepsWorkUnitAndIgnoresSeriesKey() {
        val workId = workIdOf(localEntryId, "卷一")
        val alarm = ScheduledAlarm(
            id = 5L,
            workId = workId,
            startMode = ScheduledStartMode.FIRST,
            targetType = AlarmTargetType.ALBUM,
            seriesKey = "凡人修仙传"
        )

        val plan = ScheduledPlaybackQueue.build(db, alarm).getOrThrow()

        assertEquals("专辑目标只装这一张", 2, plan.items.size)
        assertEquals("work 单位", "work:$workId", plan.ownerId)
        assertNull("专辑目标不带系列键", alarm.normalized().seriesKey)
    }

    @Test
    fun seriesWithSingleAlbum_stillBuildsSingleAlbumQueue() {
        val workId = workIdOf(otherEntryId, "异卷")

        val plan = SeriesQueueBuilder.build(db, workId).getOrThrow()

        assertEquals("只有一个专辑的系列依然可播", 1, plan.albums.size)
        assertEquals(1, plan.items.size)
        assertNotNull(plan.seriesName)
    }
}
