package com.booklistener.core

import android.content.Context

/** 定时播放的起始方式：续播上次进度 / 从第一章开始 */
enum class ScheduledStartMode { RESUME, FIRST }

/**
 * 定时播放计划（spec: scheduled-playback）。
 * 单条计划、绑定作品（workId）——播放与队列的归属维度是 workId，不绑文件夹条目/内容文件。
 * 只接受本地来源作品；网盘作品不入计划（到点需联网，失败静默）。
 */
data class ScheduledPlaybackPlan(
    val enabled: Boolean = false,
    val hour: Int = 7,
    val minute: Int = 0,
    val workId: Long? = null,
    val startMode: ScheduledStartMode = ScheduledStartMode.RESUME,
    val fadeInSeconds: Int = 3,
    val volumeCapPercent: Int = 40,
    /** 指向的作品在到点时已不存在（计划保留，由用户决定是否关闭） */
    val invalid: Boolean = false
) {
    val hasTarget: Boolean get() = workId != null

    /** "07:05" */
    fun timeLabel(): String = "%02d:%02d".format(hour, minute)

    fun normalized(): ScheduledPlaybackPlan = copy(
        hour = hour.coerceIn(0, 23),
        minute = minute.coerceIn(0, 59),
        fadeInSeconds = fadeInSeconds.coerceIn(0, 10),
        volumeCapPercent = volumeCapPercent.coerceIn(10, 100)
    )
}

/** 计划持久化：单条计划，prefs 足够（不新增表；续播进度复用 work_progress） */
class ScheduledPlaybackPlanStore(context: Context) {

    private val prefs = context.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)

    fun load(): ScheduledPlaybackPlan = ScheduledPlaybackPlan(
        enabled = prefs.getBoolean(KEY_ENABLED, false),
        hour = prefs.getInt(KEY_HOUR, 7),
        minute = prefs.getInt(KEY_MINUTE, 0),
        workId = prefs.getLong(KEY_WORK_ID, 0L).takeIf { it > 0L },
        startMode = if (prefs.getString(KEY_START_MODE, null) == ScheduledStartMode.FIRST.name) {
            ScheduledStartMode.FIRST
        } else {
            ScheduledStartMode.RESUME
        },
        fadeInSeconds = prefs.getInt(KEY_FADE, 3),
        volumeCapPercent = prefs.getInt(KEY_VOLUME_CAP, 40),
        invalid = prefs.getBoolean(KEY_INVALID, false)
    ).normalized()

    fun save(plan: ScheduledPlaybackPlan) {
        val p = plan.normalized()
        prefs.edit()
            .putBoolean(KEY_ENABLED, p.enabled)
            .putInt(KEY_HOUR, p.hour)
            .putInt(KEY_MINUTE, p.minute)
            .putLong(KEY_WORK_ID, p.workId ?: 0L)
            .putString(KEY_START_MODE, p.startMode.name)
            .putInt(KEY_FADE, p.fadeInSeconds)
            .putInt(KEY_VOLUME_CAP, p.volumeCapPercent)
            .putBoolean(KEY_INVALID, p.invalid)
            .commit()
    }

    companion object {
        const val KEY_ENABLED = "scheduled_playback_enabled"
        const val KEY_HOUR = "scheduled_playback_hour"
        const val KEY_MINUTE = "scheduled_playback_minute"
        const val KEY_WORK_ID = "scheduled_playback_work_id"
        const val KEY_START_MODE = "scheduled_playback_start_mode"
        const val KEY_FADE = "scheduled_playback_fade_seconds"
        const val KEY_VOLUME_CAP = "scheduled_playback_volume_cap"
        const val KEY_INVALID = "scheduled_playback_invalid"
    }
}

/**
 * 下一次触发时刻（毫秒，RTC）：今天该时刻未到取今天，否则取明天。
 * 纯计算、无 Android 依赖；被调度器与「下次触发」展示共用。
 */
object ScheduledPlaybackTime {
    fun nextTriggerAt(nowMs: Long, hour: Int, minute: Int): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = nowMs
        cal.set(java.util.Calendar.HOUR_OF_DAY, hour)
        cal.set(java.util.Calendar.MINUTE, minute)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        var at = cal.timeInMillis
        if (at <= nowMs) {
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
            at = cal.timeInMillis
        }
        return at
    }
}