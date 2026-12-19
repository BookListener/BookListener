package com.booklistener.player

import android.app.Application
import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 音量补偿的硬边界（v2.2.36 审计补测）：只动媒体流，绝不穿越静音/震动/勿扰。
 *
 * 用户明确要求过这条边界（"不要突破勿扰模式或者静音模式"）。单独成类是因为
 * 静音状态在 Robolectric 下会让后续 setStreamVolume 静默失效，混在别的用例里会污染。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VolumeBoostRingerIsolationTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val am: AudioManager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    @After
    fun resetRinger() {
        runCatching { am.ringerMode = AudioManager.RINGER_MODE_NORMAL }
        VolumeBoostController.resetForTest(app)
    }

    @Test
    fun boost_neverTouchesRingerModeOrAlarmStream() {
        am.ringerMode = AudioManager.RINGER_MODE_SILENT
        val alarmBefore = am.getStreamVolume(AudioManager.STREAM_ALARM)
        VolumeBoostController.apply(app, 100)
        assertEquals(
            "静音模式必须原样保留：只动媒体流，不穿越静音/震动/勿扰",
            AudioManager.RINGER_MODE_SILENT, am.ringerMode
        )
        assertEquals("不得借用闹钟通道", alarmBefore, am.getStreamVolume(AudioManager.STREAM_ALARM))
    }
}
