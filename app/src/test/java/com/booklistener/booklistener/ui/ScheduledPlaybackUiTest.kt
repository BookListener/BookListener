package com.booklistener.ui

import android.app.Application
import androidx.room.Room
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.booklistener.auth.CredentialStore
import com.booklistener.core.ScheduledAlarm
import com.booklistener.db.AppDatabase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v2.2.30 定时播放：管理页 → 新建页（提交式）/ 编辑页（即时保存）分离，
 * 以及出声组的"音量提升"开关条件展开。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp-xhdpi")
class ScheduledPlaybackUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun newViewModel(): PlayerViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        return PlayerViewModel(
            app,
            database = db,
            credentialStore = CredentialStore(app, secure = false)
        )
    }

    private fun openScheduled(vm: PlayerViewModel) {
        composeRule.setContent { SettingsScreen(vm) }
        composeRule.onNodeWithText("Scheduled playback").performClick()
    }

    @Test
    fun emptyState_addOpensCreatePage_withWorkPrerequisite() {
        val vm = newViewModel()
        openScheduled(vm)

        composeRule.onNodeWithText("No scheduled playback yet").assertIsDisplayed()
        composeRule.onNodeWithText("Add alarm").performClick()

        // 新建页：标题 + 默认 07:00 + 创建按钮（未选作品时禁用并说明前置条件）
        composeRule.onNodeWithText("New alarm").assertIsDisplayed()
        composeRule.onNodeWithText("07:00").assertIsDisplayed()
        composeRule.onNodeWithText("Select a work before creating").assertIsDisplayed()
    }

    @Test
    fun createPage_backDiscardsDraft() {
        val vm = newViewModel()
        openScheduled(vm)
        composeRule.onNodeWithText("Add alarm").performClick()
        composeRule.onNodeWithText("New alarm").assertIsDisplayed()

        // 新建页没有"启用"开关（创建即启用），只有出声组的音量提升开关
        composeRule.onAllNodes(isToggleable()).assertCountEquals(1)
        // 提交式：返回即丢弃，清单里不留半成品
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("No scheduled playback yet").assertIsDisplayed()
    }

    @Test
    fun timeRow_opensWheelDialog_andCancelKeepsTime() {
        val vm = newViewModel()
        openScheduled(vm)
        composeRule.onNodeWithText("Add alarm").performClick()

        composeRule.onNodeWithText("07:00").performClick()
        composeRule.onNodeWithText("Set time").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("Set time").assertDoesNotExist()
        composeRule.onNodeWithText("07:00").assertIsDisplayed()
    }

    @Test
    fun listRow_opensEditPage_boostToggleRevealsSlider() {
        val vm = newViewModel()
        vm.createScheduledAlarm(ScheduledAlarm(id = 0L, hour = 7, minute = 0, workId = 1L))
        openScheduled(vm)

        // 清单里点时间行进编辑页
        composeRule.onNodeWithText("07:00").performClick()
        composeRule.onNodeWithText("Edit alarm").assertIsDisplayed()

        // 关闭态：风险提示可见，目标音量不暴露
        composeRule.onNodeWithText("If media volume is 0, playback starts but you hear nothing.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Target volume").assertDoesNotExist()

        // 编辑页有两个开关：启用 + 音量提升（后者是第二个）
        composeRule.onAllNodes(isToggleable()).assertCountEquals(2)
        composeRule.onAllNodes(isToggleable())[1].performClick()

        composeRule.onNodeWithText("Target volume").assertIsDisplayed()
        composeRule.onNodeWithText("60%").assertIsDisplayed()
        // v2.2.31 渐入时长默认 30 秒，档位常驻（与补偿开关无关）
        composeRule.onNodeWithText("Fade-in").assertIsDisplayed()
        composeRule.onNodeWithText("30 s").assertIsDisplayed()
        composeRule.onNodeWithText("If media volume is 0, playback starts but you hear nothing.")
            .assertDoesNotExist()
    }

    @Test
    fun repeatRow_opensDayDialog_andPicksWeekday() {
        val vm = newViewModel()
        vm.createScheduledAlarm(ScheduledAlarm(id = 0L, hour = 7, minute = 0, workId = 1L))
        openScheduled(vm)
        composeRule.onNodeWithText("07:00").performClick()

        // 默认每天；点开弹窗改成周一
        composeRule.onNodeWithText("Every day").performClick()
        composeRule.onNodeWithText("Pick the days it should play. Leave all off to play once.").assertIsDisplayed()
        composeRule.onNodeWithText("Mon").performClick()
        composeRule.onNodeWithText("Done").performClick()

        // 清单与编辑页都反映"周一"
        composeRule.onNodeWithText("Mon").assertExists()
    }

    @Test
    fun repeatDialog_onceChipMeansPlayOnce() {
        val vm = newViewModel()
        vm.createScheduledAlarm(ScheduledAlarm(id = 0L, hour = 7, minute = 0, workId = 1L))
        openScheduled(vm)
        composeRule.onNodeWithText("07:00").performClick()

        composeRule.onNodeWithText("Every day").performClick()
        composeRule.onNodeWithText("Once").performClick()
        composeRule.onNodeWithText("Done").performClick()

        composeRule.onNodeWithText("Once").assertExists()
    }

    @Test
    fun deleteAlarm_returnsToEmptyState() {
        val vm = newViewModel()
        vm.createScheduledAlarm(ScheduledAlarm(id = 0L, hour = 7, minute = 0, workId = 1L))
        openScheduled(vm)
        composeRule.onNodeWithText("07:00").performClick()
        composeRule.onNodeWithText("Delete this alarm").performClick()

        composeRule.onNodeWithText("No scheduled playback yet").assertIsDisplayed()
    }

    @Test
    fun alarmWithoutWork_switchIsDisabled() {
        val vm = newViewModel()
        // 老数据迁移出来的条目：有 id 但没作品
        val app = ApplicationProvider.getApplicationContext<Application>()
        com.booklistener.core.ScheduledAlarmStore(app)
            .upsert(ScheduledAlarm(id = 0L, hour = 7, minute = 0, workId = null))
        openScheduled(vm)

        composeRule.onNodeWithText("No work selected").assertIsDisplayed()
        composeRule.onNode(isToggleable()).assertIsNotEnabled()
    }
}
