package com.booklistener.core

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.Player

/**
 * 循环范围（v2.2.33，spec: playback-repeat，见 GLOSSARY「循环范围」）。
 *
 * 它决定**队列怎么拼**：专辑范围只装这一张，系列范围把整系列按系列序号拼成一个队列。
 * 「到头怎么办」交给循环模式（顺序/单曲/列表），两者各管一件事。
 */
enum class RepeatScope {
    ALBUM,
    SERIES;

    val labelKey: String get() = name.lowercase()
}

/**
 * 循环模式（v2.2.33，见 GLOSSARY「循环模式」）：顺序 / 单曲 / 列表。
 *
 * v1.6.7 曾直接使用 Media3 的 REPEAT_MODE_* 整数并持久化，v2.0.1 移除 UI 入口后成为死设置；
 * 本次恢复入口，同时把「顺序」与「列表」的差别固定下来：
 * - 顺序（OFF）：播到队列末尾停止，并在循环单位上记「已播完」
 * - 单曲（ONE）：当前一轨反复，与循环范围无关
 * - 列表（ALL）：播到队列末尾回到队列第一轨（专辑范围=本专辑，系列范围=系列第一张）
 */
enum class RepeatMode(val media3: Int) {
    SEQUENTIAL(Player.REPEAT_MODE_OFF),
    SINGLE(Player.REPEAT_MODE_ONE),
    LIST(Player.REPEAT_MODE_ALL);

    val labelKey: String get() = name.lowercase()

    companion object {
        fun fromMedia3(mode: Int): RepeatMode = when (mode) {
            Player.REPEAT_MODE_ONE -> SINGLE
            Player.REPEAT_MODE_ALL -> LIST
            else -> SEQUENTIAL
        }
    }
}

/**
 * 循环设置（全局默认，作用于所有播放）。闹钟不读它——闹钟的循环范围由目标类型自带
 * （选专辑就循环专辑、选系列就循环系列），见 spec playback-repeat。
 */
class RepeatSettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)

    var mode: RepeatMode
        get() = RepeatMode.fromMedia3(prefs.getInt(KEY_MODE, Player.REPEAT_MODE_OFF))
        set(value) {
            prefs.edit().putInt(KEY_MODE, value.media3).commit()
        }

    var scope: RepeatScope
        get() = runCatching { RepeatScope.valueOf(prefs.getString(KEY_SCOPE, null) ?: "") }
            .getOrDefault(RepeatScope.ALBUM)
        set(value) {
            prefs.edit().putString(KEY_SCOPE, value.name).commit()
        }

    companion object {
        /** 沿用 v1.6.7 的键，升级后旧的"列表循环"仍然生效 */
        const val KEY_MODE = "repeat_mode"
        const val KEY_SCOPE = "repeat_scope"
    }
}
