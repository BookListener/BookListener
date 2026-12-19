package com.booklistener.flow

import android.app.Application
import androidx.media3.exoplayer.ExoPlayer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.booklistener.auth.CredentialStore
import com.booklistener.core.IndexedFile
import com.booklistener.core.RepeatMode
import com.booklistener.core.RepeatScope
import com.booklistener.core.RepeatSettingsStore
import com.booklistener.db.AppDatabase
import com.booklistener.player.PlaybackController
import com.booklistener.ui.PlayerViewModel
import kotlinx.coroutines.runBlocking

/**
 * 全链路测试夹具（v2.2.37）：真 Room（内存）+ 真 ViewModel + 真 ExoPlayer + 真 Compose。
 *
 * 存在理由：以前每个测试各自手搓"内存库 + VM"，几乎没人再往下接播放器，
 * 于是契约只覆盖到中间层。统一一套夹具后，写"页面事件 → 库/播放器"的成本降到一次点击。
 *
 * 约定：
 * - 需要"页面 → 库"就用 `composeRule.setContent { SettingsScreen(harness.vm) }`，点击后直接查 `db` / store；
 * - 需要"库 → 页面"就先 `seedAlbum` / `ScheduledAlarmStore.upsert`，再渲染并断言节点文案；
 * - 夹具只负责装配与清理，不做断言。
 */
class FlowHarness {

    val app: Application = ApplicationProvider.getApplicationContext()
    val db: AppDatabase = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()

    val player: ExoPlayer = ExoPlayer.Builder(app).build()

    val vm: PlayerViewModel

    init {
        // 与生产同一条启动路径：设置进播放器，再创建 VM
        PlaybackController.attachFromSettings(app, player)
        vm = PlayerViewModel(
            app,
            database = db,
            credentialStore = CredentialStore(app, secure = false)
        )
        resetRepeatSettings()
    }

    fun resetRepeatSettings() {
        RepeatSettingsStore(app).mode = RepeatMode.SEQUENTIAL
        RepeatSettingsStore(app).scope = RepeatScope.ALBUM
        PlaybackController.setRepeatMode(androidx.media3.common.Player.REPEAT_MODE_OFF)
    }

    /** 往库里种一张本地专辑，返回 workId */
    fun seedAlbum(
        entryId: String = "content://tree/flow",
        album: String = "专辑甲",
        tracks: List<String> = listOf("a1", "a2")
    ): Long = runBlocking {
        db.dao().upsertSavedEntry(
            com.booklistener.db.SavedEntryEntity(
                id = entryId,
                displayName = "全链路文件夹",
                uri = entryId,
                sourceType = "LOCAL",
                coverUri = null,
                fileCount = tracks.size,
                lastPlayedAt = 0L,
                artist = null,
                lastOpenedAt = 0L,
                sortOrder = 0
            )
        )
        db.dao().saveEntryIndexWithWorks(
            entryId,
            "全链路文件夹",
            "LOCAL",
            tracks.mapIndexed { i, name ->
                IndexedFile(name, "$entryId/$name.mp3", album, "作者", i + 1, 1, 60_000L, "$name.mp3")
            }
        )
        db.dao().getWorkIdByUri("$entryId/${tracks.first()}.mp3")
            ?: error("种子作品写入失败")
    }

    fun close() {
        runCatching { PlaybackController.detach(player) }
        runCatching { player.release() }
        db.close()
        resetRepeatSettings()
    }
}
