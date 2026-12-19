package com.booklistener.player

import android.app.Application
import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 定时播放的音量补偿（v2.2.36 审计补测）。
 *
 * 这块此前**零测试覆盖**，而它直接改系统音量、且带着一条硬约束：
 * 只抬 STREAM_MUSIC。静音/震动/勿扰的隔离单独放在
 * [VolumeBoostRingerIsolationTest]，避免用例间 ringer 状态互相污染
 * （Robolectric 下静音状态会让后续 setStreamVolume 静默失效）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VolumeBoostControllerTest {

    private lateinit var app: Application
    private lateinit var am: AudioManager

    private fun maxVolume(): Int = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.setStreamVolume(AudioManager.STREAM_MUSIC, 2, 0)
        VolumeBoostController.resetForTest(app)
    }

    @Test
    fun apply_raisesMediaVolumeToTargetPercent() {
        val target = Math.round(maxVolume() * 60f / 100f)
        assertTrue("低于目标时应提升", VolumeBoostController.apply(app, 60))
        assertEquals(target, am.getStreamVolume(AudioManager.STREAM_MUSIC))
        VolumeBoostController.restore(app)
    }

    @Test
    fun apply_doesNotLowerVolumeAboveTarget() {
        am.setStreamVolume(AudioManager.STREAM_MUSIC, maxVolume(), 0)
        assertFalse("用户本来就开得更大时不得压低", VolumeBoostController.apply(app, 30))
        assertEquals(maxVolume(), am.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    @Test
    fun restore_putsBackOriginalVolume() {
        VolumeBoostController.apply(app, 80)
        VolumeBoostController.restore(app)
        assertEquals(2, am.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    @Test
    fun restore_keepsUserManualChange() {
        VolumeBoostController.apply(app, 80)
        val userValue = if (maxVolume() > 1) maxVolume() - 1 else 1
        am.setStreamVolume(AudioManager.STREAM_MUSIC, userValue, 0)
        VolumeBoostController.restore(app)
        assertEquals("用户手动调过音量就不该被我们覆盖", userValue, am.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    @Test
    fun restoreStale_undoesLeftoverCompensationFromKilledProcess() {
        // 模拟进程被杀的残留：prefs 记着 original=2 / applied=14，系统音量停在 14
        val applied = maxVolume() - 1
        am.setStreamVolume(AudioManager.STREAM_MUSIC, applied, 0)
        app.getSharedPreferences("player_prefs", Context.MODE_PRIVATE).edit()
            .putInt("volume_boost_original_index", 2)
            .putInt("volume_boost_applied_index", applied)
            .commit()
        VolumeBoostController.restoreStale(app)
        assertEquals("残留补偿必须还原，避免杀进程后手机一直很响", 2, am.getStreamVolume(AudioManager.STREAM_MUSIC))
        val p = app.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
        assertEquals(-1, p.getInt("volume_boost_original_index", -1))
    }

    @Test
    fun restoreStale_doesNothingWhenNothingRecorded() {
        am.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0)
        VolumeBoostController.restoreStale(app)
        assertEquals("没有残留记录时不得乱动用户音量", 5, am.getStreamVolume(AudioManager.STREAM_MUSIC))
    }
}
