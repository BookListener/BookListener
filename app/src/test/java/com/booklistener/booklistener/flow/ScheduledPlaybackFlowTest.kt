package com.booklistener.flow

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.booklistener.core.IndexedFile
import com.booklistener.core.SavedEntry
import com.booklistener.core.SourceType
import com.booklistener.core.WorkStore
import com.booklistener.db.AppDatabase
import com.booklistener.player.ScheduledPlaybackQueue
import com.booklistener.core.ScheduledStartMode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v2.2.26 定时播放（spec: scheduled-playback）：
 * 到点那一刻进程是冷的，队列只能从库里重建——本用例走"计划 → 作品 → 条目 → 曲目 → 进度定位"
 * 的真实链路（入口同 Receiver：ScheduledPlaybackQueue.build），断言重建出的队列参数。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScheduledPlaybackFlowTest {

    private lateinit var db: AppDatabase
    private val localEntryId = "content://tree/scheduled-local"

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dao = db.dao()
        runBlocking {
            dao.upsertSavedEntry(
                SavedEntry(
                    id = localEntryId,
                    displayName = "计划文件夹",
                    uri = localEntryId,
                    sourceType = SourceType.LOCAL,
                    fileCount = 3
                ).toEntity(0)
            )
            dao.saveEntryIndexWithWorks(
                entryId = localEntryId,
                folderName = "计划文件夹",
                sourceScope = "LOCAL",
                files = listOf(
                    IndexedFile("第一章", "uri://s1", null, null, 1, null, 60_000L, "01.mp3"),
                    IndexedFile("第二章", "uri://s2", null, null, 2, null, 70_000L, "02.mp3"),
                    IndexedFile("第三章", "uri://s3", null, null, 3, null, 80_000L, "03.mp3")
                )
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun workIdOf(entryId: String): Long = runBlocking {
        db.dao().getWorksByEntry(entryId).first().id
    }

    @Test
    fun resumeMode_rebuildsQueueAtSavedProgress() {
        val workId = workIdOf(localEntryId)
        // 上次听到第二章 12s 处
        WorkStore(db.dao()).save(workId, "uri://s2", 1, 12_000L, 1)

        val plan = ScheduledPlaybackQueue.build(db, workId, ScheduledStartMode.RESUME).getOrThrow()

        assertEquals("曲目清单应整作品重建", 3, plan.items.size)
        assertEquals("应定位到第二章", 1, plan.startIndex)
        assertEquals("应带上次进度", 12_000L, plan.startPositionMs)
        assertEquals("队列归属按作品维度", "work:$workId", plan.ownerId)
        assertEquals("来源条目应被解析", localEntryId, plan.entryId)
    }

    @Test
    fun firstMode_rebuildsQueueFromHead() {
        val workId = workIdOf(localEntryId)
        WorkStore(db.dao()).save(workId, "uri://s2", 1, 12_000L, 1)

        val plan = ScheduledPlaybackQueue.build(db, workId, ScheduledStartMode.FIRST).getOrThrow()

        assertEquals("从第一章开始", 0, plan.startIndex)
        assertEquals("不应带旧进度", 0L, plan.startPositionMs)
    }

    @Test
    fun networkEntry_isRejected() {
        val remoteEntryId = "https://dav.example.com/books"
        runBlocking {
            db.dao().upsertSavedEntry(
                SavedEntry(
                    id = remoteEntryId,
                    displayName = "网盘书库",
                    uri = remoteEntryId,
                    sourceType = SourceType.WEBDAV,
                    fileCount = 1
                ).toEntity(1)
            )
            db.dao().saveEntryIndexWithWorks(
                entryId = remoteEntryId,
                folderName = "网盘书库",
                sourceScope = "WEBDAV",
                files = listOf(IndexedFile("网盘第一章", "$remoteEntryId/01.mp3", null, null, 1, null, 60_000L, "01.mp3"))
            )
        }
        val remoteWorkId = workIdOf(remoteEntryId)

        val result = ScheduledPlaybackQueue.build(db, remoteWorkId, ScheduledStartMode.RESUME)

        assertTrue("第一版只允许本地作品，网盘应被拒", result.isFailure)
    }

    @Test
    fun missingWork_failsInsteadOfPlayingSomethingElse() {
        val result = ScheduledPlaybackQueue.build(db, 999_999L, ScheduledStartMode.RESUME)
        assertTrue("作品不存在时应失败（由调用方提示，不得改播其他作品）", result.isFailure)
    }
}