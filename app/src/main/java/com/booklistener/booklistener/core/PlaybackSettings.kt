package com.booklistener.core

import android.content.Context
import android.content.SharedPreferences

/**
 * 起播放器时必须灌进播放器的全局偏好（v2.2.36）。
 *
 * v2.2.35 修的"循环模式只有字段没有落到播放器"是一个类，不是一个个例：
 * 播放速度同样是"UI 读 prefs、播放器读进程内默认值"，冷启动后 1.5x 的界面配 1.0x 的声音。
 * 所有这类值统一放这里，由 `PlaybackController.attachFromSettings` 一次性下推。
 */
class PlaybackSettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)

    /** 播放速度倍率，0.5x-2.0x 档位 */
    var speed: Float
        get() = prefs.getFloat(KEY_SPEED, 1.0f)
        set(value) {
            prefs.edit().putFloat(KEY_SPEED, value).commit()
        }

    companion object {
        const val KEY_SPEED = "playback_speed"
    }
}
