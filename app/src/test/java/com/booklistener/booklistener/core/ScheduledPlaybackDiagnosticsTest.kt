package com.booklistener.core

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v2.2.28 定时播放诊断：把"上次触发结果"落盘，子页据此区分
 * 「没到点 / 到点失败 / 被系统拦」——静默失败不可接受。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScheduledPlaybackDiagnosticsTest {

    private fun store(): ScheduledPlaybackPlanStore =
        ScheduledPlaybackPlanStore(ApplicationProvider.getApplicationContext<Application>())

    @Test
    fun lastRun_emptyByDefault() {
        assertNull(store().lastRun())
    }

    @Test
    fun lastRun_recordsSuccessAndFailureReason() {
        val s = store()
        s.recordLastRun(1_700_000_000_000L, true, null)
        s.lastRun()!!.let {
            assertEquals(1_700_000_000_000L, it.atMs)
            assertTrue(it.ok)
            assertNull(it.reason)
        }

        s.recordLastRun(1_700_000_060_000L, false, "fgs_denied")
        s.lastRun()!!.let {
            assertEquals(1_700_000_060_000L, it.atMs)
            assertFalse(it.ok)
            assertEquals("fgs_denied", it.reason)
        }
    }

    @Test
    fun lastRun_survivesNewStoreInstance() {
        store().recordLastRun(1_700_000_120_000L, true, null)
        // 模拟进程重建后子页重新读取
        val again = store().lastRun()
        assertEquals(1_700_000_120_000L, again!!.atMs)
        assertTrue(again.ok)
    }
}