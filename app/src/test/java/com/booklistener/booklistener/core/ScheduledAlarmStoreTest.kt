package com.booklistener.core

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v2.2.29 多条闹钟的持久化与迁移；以及 v2.2.28 的「上次触发」记录。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScheduledAlarmStoreTest {

    private fun store(): ScheduledAlarmStore =
        ScheduledAlarmStore(ApplicationProvider.getApplicationContext<Application>())

    @Test
    fun newId_isMonotonic_andNotReusedAfterDelete() {
        val s = store()
        val a = s.newId()
        val b = s.newId()
        assertTrue(b > a)
        s.upsert(ScheduledAlarm(id = b))
        s.delete(b)
        val c = s.newId()
        assertTrue(c > b)
    }

    @Test
    fun upsert_insertAndUpdate_keepsSingleRow() {
        val s = store()
        val id = s.newId()
        s.upsert(ScheduledAlarm(id = id, hour = 7, minute = 0))
        s.upsert(ScheduledAlarm(id = id, hour = 8, minute = 30, enabled = true, workId = 5L))
        val list = s.load()
        assertEquals(1, list.size)
        assertEquals(8, list[0].hour)
        assertEquals(30, list[0].minute)
        assertTrue(list[0].enabled)
        assertEquals(5L, list[0].workId)
    }

    @Test
    fun multipleAlarms_areIndependent() {
        val s = store()
        val a = s.newId()
        val b = s.newId()
        s.upsert(ScheduledAlarm(id = a, hour = 7, enabled = true, workId = 1L))
        s.upsert(ScheduledAlarm(id = b, hour = 21, enabled = true, workId = 2L))
        val list = s.load().sortedBy { it.hour }
        assertEquals(listOf(7, 21), list.map { it.hour })
        // 改一条不影响另一条
        s.upsert(list[0].copy(hour = 6))
        assertEquals(listOf(6, 21), s.load().sortedBy { it.hour }.map { it.hour })
    }

    @Test
    fun delete_removesOnlyTarget() {
        val s = store()
        val a = s.newId()
        val b = s.newId()
        s.upsert(ScheduledAlarm(id = a))
        s.upsert(ScheduledAlarm(id = b))
        s.delete(a)
        assertEquals(listOf(b), s.load().map { it.id })
    }

    @Test
    fun legacySinglePlan_isMigratedToFirstAlarm() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = app.getSharedPreferences("player_prefs", android.content.Context.MODE_PRIVATE)
        prefs.edit()
            .remove("scheduled_alarms_v2")          // 模拟旧版本不存在列表键
            .putBoolean("scheduled_playback_enabled", true)
            .putInt("scheduled_playback_hour", 6)
            .putInt("scheduled_playback_minute", 45)
            .putLong("scheduled_playback_work_id", 42L)
            .putString("scheduled_playback_start_mode", ScheduledStartMode.FIRST.name)
            .commit()

        val list = store().load()
        assertEquals(1, list.size)
        assertEquals(6, list[0].hour)
        assertEquals(45, list[0].minute)
        assertEquals(42L, list[0].workId)
        assertTrue(list[0].enabled)
        assertEquals(ScheduledStartMode.FIRST, list[0].startMode)
        // 迁移后再读不能重复生成
        assertEquals(1, store().load().size)
    }

    @Test
    fun nextAcross_picksEarliestEnabledWithTarget() {
        val now = System.currentTimeMillis()
        val alarms = listOf(
            ScheduledAlarm(id = 1, enabled = false, hour = 1, minute = 0, workId = 1L),
            ScheduledAlarm(id = 2, enabled = true, hour = 5, minute = 0, workId = null),
            ScheduledAlarm(id = 3, enabled = true, hour = 23, minute = 59, workId = 2L),
            ScheduledAlarm(id = 4, enabled = true, hour = 12, minute = 0, workId = 3L)
        )
        val next = ScheduledPlaybackTime.nextAcross(alarms, now)
        assertNotNull(next)
        // 只比较启用且有目标的两条：哪条更近就取哪条（与当前时刻有关，不能写死 12:00）
        val expected = listOf(23 to 59, 12 to 0)
            .minOf { (h, m) -> ScheduledPlaybackTime.nextTriggerAt(now, h, m) }
        assertEquals(expected, next)
        assertNull(ScheduledPlaybackTime.nextAcross(emptyList(), now))
    }

    @Test
    fun lastRun_recordsAndReadsBack() {
        val s = store()
        assertNull(s.lastRun())
        s.recordLastRun(1_700_000_000_000L, false, "missed")
        s.lastRun()!!.let {
            assertEquals(1_700_000_000_000L, it.atMs)
            assertFalse(it.ok)
            assertEquals("missed", it.reason)
        }
        s.recordLastRun(1_700_000_060_000L, true, null)
        assertTrue(s.lastRun()!!.ok)
    }
}