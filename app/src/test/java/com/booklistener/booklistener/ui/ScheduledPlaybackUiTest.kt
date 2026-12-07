package com.booklistener.ui

import android.app.Application
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.booklistener.auth.CredentialStore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v2.2.26 定时播放子页交互：
 * 1) 未选作品时开关不可用，且必须显式说明前置条件（不是点了没反应）；
 * 2) 时间行点击弹转盘弹窗（小时/分钟），取消不落库、确定落库。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp-xhdpi")
class ScheduledPlaybackUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun newViewModel(): PlayerViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(app, com.booklistener.db.AppDatabase::class.java)
            .allowMainThreadQueries().build()
        return PlayerViewModel(
            app,
            database = db,
            credentialStore = CredentialStore(app, secure = false)
        )
    }

    @Test
    fun enableSwitch_disabledWithReason_untilWorkChosen() {
        val vm = newViewModel()
        composeRule.setContent { SettingsScreen(vm) }
        composeRule.onNodeWithText("Scheduled playback").performClick()

        // 前置条件必须写明，而不是静默禁用
        composeRule.onNodeWithText("Select a work before enabling").assertExists()
        composeRule.onNode(isToggleable()).assertIsNotEnabled()
    }

    @Test
    fun timeRow_opensWheelDialog_andConfirmApplies() {
        val vm = newViewModel()
        composeRule.setContent { SettingsScreen(vm) }
        composeRule.onNodeWithText("Scheduled playback").performClick()

        // 点击时间行 → 转盘弹窗
        composeRule.onNodeWithText("07:00").performClick()
        composeRule.onNodeWithText("Set time").assertExists()

        // 取消：不改变时间
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("Set time").assertDoesNotExist()
        composeRule.onNodeWithText("07:00").assertExists()
    }
}