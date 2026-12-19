package com.booklistener.flow

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.booklistener.core.ScheduledAlarm
import com.booklistener.core.ScheduledAlarmStore
import com.booklistener.ui.SettingsScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 方向二：**数据库 → 页面展示**，并可回流成"页面事件 → 数据库"（v2.2.37）。
 *
 * 以前这类验证靠"断言 VM 的 StateFlow"，一旦 UI 少绑一个字段也照样绿。
 * 这里只认页面节点：库里有什么，页面上必须看得见；页面上改了什么，库里必须变。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp-xhdpi")
class StoreToPageFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var harness: FlowHarness
    private var workId: Long = 0L

    @Before
    fun setUp() {
        harness = FlowHarness()
        workId = harness.seedAlbum(album = "英语三年级")
        ScheduledAlarmStore(harness.app).upsert(
            ScheduledAlarm(id = 1L, enabled = true, hour = 7, minute = 0, workId = workId)
        )
    }

    @After
    fun tearDown() {
        ScheduledAlarmStore(harness.app).delete(1L)
        harness.close()
    }

    private fun tap(text: String) {
        val scrollables = composeRule.onAllNodes(hasScrollAction())
        if (scrollables.fetchSemanticsNodes().isNotEmpty()) {
            runCatching { scrollables.onFirst().performScrollToNode(hasText(text)) }
        }
        composeRule.onAllNodesWithText(text).onFirst().performClick()
    }

    private fun openAlarmList() {
        composeRule.setContent { SettingsScreen(harness.vm) }
        tap("Scheduled playback")
    }

    @Test
    fun seededAlarm_isVisibleWithItsTime() {
        openAlarmList()
        composeRule.onAllNodesWithText("07:00").onFirst().assertExists()
    }

    @Test
    fun seededAlarm_opensEditPageShowingSameTime() {
        openAlarmList()
        tap("07:00")
        composeRule.onAllNodesWithText("07:00").onFirst().assertExists()
    }

    @Test
    fun togglingEnableOnEditPage_writesBackToStore() {
        openAlarmList()
        tap("07:00")
        composeRule.onAllNodes(isToggleable()).onFirst().performClick()
        composeRule.waitForIdle()

        val saved = ScheduledAlarmStore(harness.app).find(1L)
        assertNotNull("编辑页必须写回同一条闹钟", saved)
        assertFalse("页面上关掉开关，库里必须变成关闭", saved!!.enabled)
        assertEquals("不得误改目标作品", workId, saved.workId)
    }
}
