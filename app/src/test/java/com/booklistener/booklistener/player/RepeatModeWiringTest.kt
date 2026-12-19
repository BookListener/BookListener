package com.booklistener.player

import android.app.Application
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.booklistener.core.RepeatMode
import com.booklistener.core.RepeatSettingsStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "设置 → 播放器"这一跳的回归测试（v2.2.35）。
 *
 * 此前整套测试只断言到 `PlaybackController.repeatMode.value`（进程内字段），
 * 没有任何用例断言**真实播放器**拿到的模式，而 bug 恰好落在字段到播放器之间：
 * 进程重建后 UI 读 prefs 显示"列表"，播放器却是默认 OFF，于是播完就停。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RepeatModeWiringTest {

    private lateinit var app: Application
    private var player: ExoPlayer? = null

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        RepeatSettingsStore(app).mode = RepeatMode.SEQUENTIAL
        PlaybackController.setRepeatMode(Player.REPEAT_MODE_OFF)
        PlaybackController.clearQueue()
    }

    @After
    fun tearDown() {
        player?.let {
            PlaybackController.detach(it)
            it.release()
        }
        player = null
        RepeatSettingsStore(app).mode = RepeatMode.SEQUENTIAL
        PlaybackController.setRepeatMode(Player.REPEAT_MODE_OFF)
    }

    private fun newPlayer(): ExoPlayer =
        ExoPlayer.Builder(app).build().also { player = it }

    @Test
    fun persistedListMode_reachesRealPlayerOnAttach() {
        // 模拟"上一轮已选列表循环、本轮进程新建"：只有 prefs 里有值
        RepeatSettingsStore(app).mode = RepeatMode.LIST
        val exo = newPlayer()
        PlaybackController.attachFromSettings(app, exo)
        assertEquals(
            "设置页显示列表时，播放器必须是 REPEAT_MODE_ALL，否则播完就停",
            Player.REPEAT_MODE_ALL, exo.repeatMode
        )
    }

    @Test
    fun persistedSequentialMode_reachesRealPlayerOnAttach() {
        RepeatSettingsStore(app).mode = RepeatMode.SEQUENTIAL
        val exo = newPlayer()
        PlaybackController.attachFromSettings(app, exo)
        assertEquals(Player.REPEAT_MODE_OFF, exo.repeatMode)
    }

    @Test
    fun persistedSingleMode_reachesRealPlayerOnAttach() {
        RepeatSettingsStore(app).mode = RepeatMode.SINGLE
        val exo = newPlayer()
        PlaybackController.attachFromSettings(app, exo)
        assertEquals(Player.REPEAT_MODE_ONE, exo.repeatMode)
    }

    @Test
    fun viewModelConstruction_alignsControllerWithPrefs() {
        RepeatSettingsStore(app).mode = RepeatMode.LIST
        PlaybackController.setRepeatMode(Player.REPEAT_MODE_OFF)
        // 构造 VM 即应对齐，不需要用户再点一次设置项
        newViewModel()
        assertEquals(Player.REPEAT_MODE_ALL, PlaybackController.repeatMode.value)
    }

    private fun newViewModel(): com.booklistener.ui.PlayerViewModel {
        val db = androidx.room.Room
            .inMemoryDatabaseBuilder(app, com.booklistener.db.AppDatabase::class.java)
            .allowMainThreadQueries().build()
        return com.booklistener.ui.PlayerViewModel(
            app,
            database = db,
            credentialStore = com.booklistener.auth.CredentialStore(app, secure = false)
        )
    }

    @Test
    fun persistedSpeed_reachesRealPlayerOnAttach() {
        // 同类缺陷（v2.2.36 审计发现）：速度只存在字段里，冷启动后界面上标 1.5x、实际 1.0x
        com.booklistener.core.PlaybackSettingsStore(app).speed = 1.5f
        val exo = newPlayer()
        PlaybackController.attachFromSettings(app, exo)
        assertEquals(1.5f, exo.playbackParameters.speed, 0.001f)
        com.booklistener.core.PlaybackSettingsStore(app).speed = 1.0f
    }

    @Test
    fun viewModelConstruction_alignsSpeedWithPrefs() {
        com.booklistener.core.PlaybackSettingsStore(app).speed = 1.25f
        PlaybackController.setPlaybackSpeed(1.0f)
        newViewModel()
        assertEquals(1.25f, PlaybackController.playbackSpeed.value, 0.001f)
        com.booklistener.core.PlaybackSettingsStore(app).speed = 1.0f
    }

    // ---- 队尾/队首导航：直接打在真实播放器上，而不是只测纯函数 ----

    private fun playerWith(count: Int, atIndex: Int): ExoPlayer {
        val exo = newPlayer()
        PlaybackController.attachFromSettings(app, exo)
        exo.setMediaItems(List(count) { MediaItem.fromUri("file:///dummy$it") })
        exo.seekToDefaultPosition(atIndex)
        return exo
    }

    @Test
    fun nextAtLastItem_listMode_wrapsToFirstOnRealPlayer() {
        RepeatSettingsStore(app).mode = RepeatMode.LIST
        val exo = playerWith(3, 2)
        PlaybackController.next()
        assertEquals("列表模式最后一首按下一曲应回第一首", 0, exo.currentMediaItemIndex)
    }

    @Test
    fun previousAtFirstItem_listMode_wrapsToLastOnRealPlayer() {
        RepeatSettingsStore(app).mode = RepeatMode.LIST
        val exo = playerWith(3, 0)
        PlaybackController.previous()
        assertEquals(2, exo.currentMediaItemIndex)
    }

    @Test
    fun nextAtLastItem_sequentialMode_doesNotMove() {
        RepeatSettingsStore(app).mode = RepeatMode.SEQUENTIAL
        val exo = playerWith(3, 2)
        PlaybackController.next()
        assertEquals("顺序模式队尾不该动", 2, exo.currentMediaItemIndex)
    }

    @Test
    fun nextInMiddle_movesByOne() {
        RepeatSettingsStore(app).mode = RepeatMode.SEQUENTIAL
        val exo = playerWith(3, 0)
        PlaybackController.next()
        assertEquals(1, exo.currentMediaItemIndex)
    }
}
