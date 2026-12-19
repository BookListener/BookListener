package com.booklistener.flow

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.media3.common.Player
import com.booklistener.core.RepeatScope
import com.booklistener.core.RepeatSettingsStore
import com.booklistener.core.ScheduledAlarmStore
import com.booklistener.ui.SettingsScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 方向一：**页面事件 → 最终入库 / 最终消费方**（v2.2.37）。
 *
 * 与以往的区别：起点是 Compose 节点点击（不是直接调 VM），终点是 prefs/数据库/真播放器
 * （不是中间 StateFlow）。用户投诉的"设置页选了列表、实际播完就停"这条链，
 * 只有在起终点都钉住时才可能被挡下。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp-xhdpi")
class PageToStoreFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var harness: FlowHarness

    @Before
    fun setUp() {
        harness = FlowHarness()
    }

    @After
    fun tearDown() {
        harness.close()
    }

    /** 点击文案节点：先尝试在可滚动容器里滚到它（设置页较长），再点击 */
    private fun tap(text: String) {
        val scrollables = composeRule.onAllNodes(hasScrollAction())
        if (scrollables.fetchSemanticsNodes().isNotEmpty()) {
            runCatching { scrollables.onFirst().performScrollToNode(hasText(text)) }
        }
        composeRule.onAllNodesWithText(text).onFirst().performClick()
    }

    @Test
    fun tapListMode_writesPrefsAndReachesRealPlayer() {
        composeRule.setContent { SettingsScreen(harness.vm) }
        tap("Playback loop")
        tap("List")
        composeRule.waitForIdle()

        assertEquals(
            "点击「列表」必须落到持久化设置，否则重启后界面与实际不一致",
            Player.REPEAT_MODE_ALL, RepeatSettingsStore(harness.app).mode.media3
        )
        assertEquals(
            "点击「列表」必须落到真实播放器，否则播完就停",
            Player.REPEAT_MODE_ALL, harness.player.repeatMode
        )
        assertEquals(Player.REPEAT_MODE_ALL, harness.vm.repeatMode.value)
    }

    @Test
    fun tapSequentialMode_restoresPlayerToOff() {
        composeRule.setContent { SettingsScreen(harness.vm) }
        tap("Playback loop")
        tap("List")
        tap("Sequential")
        composeRule.waitForIdle()

        assertEquals(Player.REPEAT_MODE_OFF, RepeatSettingsStore(harness.app).mode.media3)
        assertEquals(Player.REPEAT_MODE_OFF, harness.player.repeatMode)
    }

    @Test
    fun tapSeriesScope_persistsScope() {
        composeRule.setContent { SettingsScreen(harness.vm) }
        tap("Playback loop")
        tap("Series")
        composeRule.waitForIdle()

        assertEquals(RepeatScope.SERIES, RepeatSettingsStore(harness.app).scope)
        assertEquals(RepeatScope.SERIES, harness.vm.repeatScope.value)
    }

    @Test
    fun createAlarmFromUi_landsInAlarmStore() {
        val workId = harness.seedAlbum(album = "英语三年级")
        composeRule.setContent { SettingsScreen(harness.vm) }
        tap("Scheduled playback")
        tap("Add alarm")
        tap("No work selected")
        composeRule.onAllNodesWithText("英语三年级").onFirst().performClick()
        tap("Create alarm")
        composeRule.waitForIdle()

        val alarms = ScheduledAlarmStore(harness.app).load()
        assertEquals("页面创建必须落库，而不是只改内存列表", 1, alarms.size)
        assertEquals("选中的作品要写进去", workId, alarms.first().workId)
        assertTrue("新建的闹钟默认应启用", alarms.first().enabled)
    }
}
