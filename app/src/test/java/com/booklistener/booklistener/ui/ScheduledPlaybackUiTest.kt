package com.booklistener.ui

import android.app.Application
import androidx.room.Room
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.booklistener.auth.CredentialStore
import com.booklistener.db.AppDatabase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v2.2.29 定时播放管理页：空态 → 添加 → 编辑页（时间转盘）→ 删除回到空态。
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

    @Test
    fun emptyState_addAlarm_opensEditor() {
        val vm = newViewModel()
        composeRule.setContent { SettingsScreen(vm) }
        composeRule.onNodeWithText("Scheduled playback").performClick()

        composeRule.onNodeWithText("No scheduled playback yet").assertIsDisplayed()
        composeRule.onNodeWithText("Add alarm").performClick()

        // 进入编辑页：标题 + 默认时间 + 删除入口都在
        composeRule.onNodeWithText("New alarm").assertIsDisplayed()
        composeRule.onNodeWithText("07:00").assertIsDisplayed()
        composeRule.onNodeWithText("Delete this alarm").assertIsDisplayed()
    }

    @Test
    fun timeRow_opensWheelDialog_andCancelKeepsTime() {
        val vm = newViewModel()
        composeRule.setContent { SettingsScreen(vm) }
        composeRule.onNodeWithText("Scheduled playback").performClick()
        composeRule.onNodeWithText("Add alarm").performClick()

        composeRule.onNodeWithText("07:00").performClick()
        composeRule.onNodeWithText("Set time").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("Set time").assertDoesNotExist()
        composeRule.onNodeWithText("07:00").assertIsDisplayed()
    }

    @Test
    fun deleteAlarm_returnsToEmptyState() {
        val vm = newViewModel()
        composeRule.setContent { SettingsScreen(vm) }
        composeRule.onNodeWithText("Scheduled playback").performClick()
        composeRule.onNodeWithText("Add alarm").performClick()
        composeRule.onNodeWithText("Delete this alarm").performClick()

        composeRule.onNodeWithText("No scheduled playback yet").assertIsDisplayed()
    }

    @Test
    fun alarmWithoutWork_switchIsDisabled() {
        val vm = newViewModel()
        vm.addScheduledAlarm()
        composeRule.setContent { SettingsScreen(vm) }
        composeRule.onNodeWithText("Scheduled playback").performClick()

        // 未选作品的闹钟列出但不可启用
        composeRule.onNodeWithText("No work selected").assertIsDisplayed()
        composeRule.onNode(isToggleable()).assertIsNotEnabled()
    }
}
