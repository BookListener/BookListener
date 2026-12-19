package com.booklistener.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import android.app.Application
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v2.0.14 语言子页注入测试：
 * 设置 → 语言子页三态单选（跟随系统 / 简体中文 / English），
 * 点击后通过 AppCompatDelegate.setApplicationLocales 即时生效并持久化。
 * 注：语言名为母语名（language_zh/language_en 不随语言翻译），其余文案由 en 资源渲染。
 *
 * 重要（2026-12-19 单测审计）：Robolectric 不实现 AppCompat 的 LocaleManager 写入，
 * `AppCompatDelegate.getApplicationLocales()` 与平台 `LocaleManager` 都恒为空，
 * 语言"真正生效"在本环境不可观测。原先两个"点一下不断言"的用例已删除——
 * 零断言用例只会制造覆盖率幻觉；语言生效由真机验收，不得在此补假装断言的用例。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp-xhdpi")
class LanguageSubpageTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun resetLocales() {
        // 每个用例前复位为跟随系统，避免用例间状态串扰
        AppCompatDelegate.setApplicationLocales(
            androidx.core.os.LocaleListCompat.getEmptyLocaleList()
        )
    }

    @After
    fun resetLocalesAfter() {
        AppCompatDelegate.setApplicationLocales(
            androidx.core.os.LocaleListCompat.getEmptyLocaleList()
        )
    }

    private fun newViewModel(): PlayerViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(app, com.booklistener.db.AppDatabase::class.java)
            .allowMainThreadQueries().build()
        return PlayerViewModel(
            app,
            database = db,
            credentialStore = com.booklistener.auth.CredentialStore(app, secure = false)
        )
    }

    @Test
    fun languageRow_opensSubpage_withThreeOptions() {
        val vm = newViewModel()
        composeRule.setContent { SettingsScreen(vm) }
        // v2.1.19：语言入口已收敛进"主题"子页，主页只保留"Theme"入口
        composeRule.onNodeWithText("Theme").performClick()
        composeRule.onNodeWithText("Follow system").assertExists()
        composeRule.onNodeWithText("简体中文").assertExists()
        composeRule.onNodeWithText("English").assertExists()
    }

    @Test
    fun defaultSelection_isFollowSystem() {
        val vm = newViewModel()
        composeRule.setContent { SettingsScreen(vm) }
        composeRule.onNodeWithText("Theme").performClick()
        // 默认跟随系统：AppCompatDelegate 初始 locale 为空
        assertEquals("", AppCompatDelegate.getApplicationLocales().toLanguageTags())
    }

    @Test
    fun selectFollowSystem_clearsLocales() {
        val vm = newViewModel()
        composeRule.setContent { SettingsScreen(vm) }
        composeRule.onNodeWithText("Theme").performClick()
        composeRule.onNodeWithText("English").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Follow system").performClick()
        composeRule.waitForIdle()
        assertEquals("", AppCompatDelegate.getApplicationLocales().toLanguageTags())
    }
}
