package com.booklistener.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 闹钟的循环单位类型（v2.2.33）：专辑或系列。
 *
 * 它同时决定两件事：队列怎么拼（系列=整系列按系列序号拼接），以及「已播完」标记记在谁身上。
 * 与全局循环范围无关——闹钟选什么就循环什么。
 */
enum class AlarmTargetType { ALBUM, SERIES }

/** 定时播放的起始方式：续播上次进度 / 从第一章开始 */
enum class ScheduledStartMode { RESUME, FIRST }

/**
 * 重复规则（v2.2.32）：位掩码，bit0 = 周一 … bit6 = 周日；**0 表示"只响一次"**。
 *
 * 为什么 0 当"仅一次"而不是"哪天都不选"：日历上"一个都不选"本身就是无效状态，
 * 用它承载"只响一次"可以少一个布尔字段，也天然兼容老数据（老数据是每天响 → 全位）。
 */
object ScheduledRepeat {

    const val ALL_DAYS = 0x7F

    fun isOnce(days: Int): Boolean = days == 0

    /** ISO 星期（周一=1 … 周日=7） */
    fun isoDays(days: Int): List<Int> = (1..7).filter { (days and bit(it)) != 0 }

    fun bit(isoDay: Int): Int = 1 shl (isoDay - 1)

    /** 该 ISO 星期是否命中；"仅一次"不限制星期 */
    fun matches(days: Int, isoDay: Int): Boolean = days == 0 || (days and bit(isoDay)) != 0

    /** java.util.Calendar.DAY_OF_WEEK（周日=1）→ ISO（周一=1） */
    fun isoFromCalendarDow(dow: Int): Int = if (dow == java.util.Calendar.SUNDAY) 7 else dow - 1

    fun summaryKey(days: Int): String = when {
        days == 0 -> "once"
        days == ALL_DAYS -> "daily"
        else -> "custom"
    }
}

/**
 * 一条定时播放闹钟（v2.2.29 起支持多条）。
 *
 * 每条的归属仍是 works 作品（workId）——播放与队列的归属维度是 workId，不绑文件夹条目/内容文件；
 * 只接受本地来源作品（网盘作品到点需联网，失败静默）。
 */
data class ScheduledAlarm(
    val id: Long,
    val enabled: Boolean = false,
    val hour: Int = 7,
    val minute: Int = 0,
    val workId: Long? = null,
    val startMode: ScheduledStartMode = ScheduledStartMode.RESUME,
    val fadeInSeconds: Int = FadeCurve.DEFAULT_SECONDS,
    /** 关闭音量补偿时的相对上限（占当前媒体流音量的比例）；补偿开启时固定用 100% */
    val volumeCapPercent: Int = 100,
    /** v2.2.30：媒体音量为 0 时是否把系统媒体音量提升到 [boostTargetPercent] */
    val boostEnabled: Boolean = false,
    /** 补偿目标：占媒体流最大值的百分比（10–100） */
    val boostTargetPercent: Int = 60,
    /** v2.2.33 循环单位类型：专辑（默认，兼容旧数据）或系列 */
    val targetType: AlarmTargetType = AlarmTargetType.ALBUM,
    /** 系列目标的归一化系列名（同一条目内匹配）；专辑目标为 null */
    val seriesKey: String? = null,
    /** v2.2.32 重复规则：bit0 周一 … bit6 周日；0 = 只响一次（见 [ScheduledRepeat]） */
    val repeatDays: Int = ScheduledRepeat.ALL_DAYS,
    /** 指向的作品在到点时已不存在（闹钟保留，由用户决定改或删） */
    val invalid: Boolean = false
) {
    val hasTarget: Boolean get() = workId != null

    /** "07:05" */
    fun timeLabel(): String = "%02d:%02d".format(hour, minute)

    fun normalized(): ScheduledAlarm = copy(
        hour = hour.coerceIn(0, 23),
        minute = minute.coerceIn(0, 59),
        fadeInSeconds = FadeCurve.normalizeSeconds(fadeInSeconds),
        volumeCapPercent = volumeCapPercent.coerceIn(10, 100),
        boostTargetPercent = boostTargetPercent.coerceIn(10, 100),
        repeatDays = repeatDays.coerceIn(0, ScheduledRepeat.ALL_DAYS),
        seriesKey = if (targetType == AlarmTargetType.SERIES) seriesKey?.takeIf { it.isNotBlank() } else null
    )
}

/** 上一次触发的结果：时间 + 成败 + 失败原因 */
data class ScheduledPlaybackLastRun(
    val atMs: Long,
    val ok: Boolean,
    val reason: String? = null
)

/**
 * 多条闹钟的持久化（v2.2.29）。
 *
 * 存 `player_prefs` 的一段 JSON，不新增表：闹钟是低频小对象，且 Receiver 冷启动时
 * 需要零依赖读取（Room 首次打开要走迁移校验，闹钟场景不划算）。
 * 旧版单条计划（`scheduled_playback_*`）在 [load] 时自动迁移为第一条闹钟。
 */
class ScheduledAlarmStore(context: Context) {

    private val prefs = context.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)

    fun load(): List<ScheduledAlarm> {
        val raw = prefs.getString(KEY_ALARMS, null)
        if (raw == null) return migrateLegacy()
        return runCatching { parse(raw) }.getOrElse { emptyList() }
    }

    fun saveAll(alarms: List<ScheduledAlarm>) {
        val arr = JSONArray()
        alarms.forEach { arr.put(toJson(it.normalized())) }
        prefs.edit().putString(KEY_ALARMS, arr.toString()).commit()
    }

    /** 新增取号（单调递增，删除后不复用，避免旧 PendingIntent 打到新闹钟） */
    fun newId(): Long {
        val next = prefs.getLong(KEY_SEQ, 0L) + 1L
        prefs.edit().putLong(KEY_SEQ, next).commit()
        return next
    }

    fun upsert(alarm: ScheduledAlarm) {
        val list = load().toMutableList()
        val index = list.indexOfFirst { it.id == alarm.id }
        val normalized = alarm.normalized()
        if (index >= 0) list[index] = normalized else list.add(normalized)
        saveAll(list)
    }

    fun delete(id: Long) {
        saveAll(load().filterNot { it.id == id })
    }

    fun find(id: Long): ScheduledAlarm? = load().firstOrNull { it.id == id }

    /** 记录一次触发结果（成功/失败原因），子页「上次触发」据此展示 */
    fun recordLastRun(atMs: Long, ok: Boolean, reason: String?) {
        prefs.edit()
            .putLong(KEY_LAST_AT, atMs)
            .putBoolean(KEY_LAST_OK, ok)
            .putString(KEY_LAST_REASON, reason)
            .commit()
    }

    fun lastRun(): ScheduledPlaybackLastRun? {
        val at = prefs.getLong(KEY_LAST_AT, 0L)
        if (at <= 0L) return null
        return ScheduledPlaybackLastRun(
            atMs = at,
            ok = prefs.getBoolean(KEY_LAST_OK, false),
            reason = prefs.getString(KEY_LAST_REASON, null)
        )
    }

    private fun parse(raw: String): List<ScheduledAlarm> {
        val arr = JSONArray(raw)
        val out = mutableListOf<ScheduledAlarm>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                ScheduledAlarm(
                    id = o.getLong("id"),
                    enabled = o.optBoolean("enabled", false),
                    hour = o.optInt("hour", 7),
                    minute = o.optInt("minute", 0),
                    workId = o.optLong("workId", 0L).takeIf { it > 0L },
                    startMode = if (o.optString("startMode") == ScheduledStartMode.FIRST.name) {
                        ScheduledStartMode.FIRST
                    } else {
                        ScheduledStartMode.RESUME
                    },
                    fadeInSeconds = FadeCurve.normalizeSeconds(o.optInt("fade", FadeCurve.DEFAULT_SECONDS)),
                    volumeCapPercent = o.optInt("cap", 100),
                    boostEnabled = o.optBoolean("boost", false),
                    boostTargetPercent = o.optInt("boostTarget", 60),
                    repeatDays = o.optInt("repeat", ScheduledRepeat.ALL_DAYS),
                    targetType = runCatching {
                        AlarmTargetType.valueOf(o.optString("target", AlarmTargetType.ALBUM.name))
                    }.getOrDefault(AlarmTargetType.ALBUM),
                    seriesKey = o.optString("series", "").takeIf { it.isNotBlank() },
                    invalid = o.optBoolean("invalid", false)
                ).normalized()
            )
        }
        return out
    }

    private fun toJson(a: ScheduledAlarm): JSONObject = JSONObject()
        .put("id", a.id)
        .put("enabled", a.enabled)
        .put("hour", a.hour)
        .put("minute", a.minute)
        .put("workId", a.workId ?: 0L)
        .put("startMode", a.startMode.name)
        .put("fade", a.fadeInSeconds)
        .put("cap", a.volumeCapPercent)
        .put("boost", a.boostEnabled)
        .put("boostTarget", a.boostTargetPercent)
        .put("repeat", a.repeatDays)
        .put("target", a.targetType.name)
        .put("series", a.seriesKey ?: "")
        .put("invalid", a.invalid)

    /** 旧版单条计划 → 第一条闹钟；只在首次读取时执行 */
    private fun migrateLegacy(): List<ScheduledAlarm> {
        val migrated = if (prefs.contains(LEGACY_KEY_ENABLED)) {
            listOf(
                ScheduledAlarm(
                    id = newId(),
                    enabled = prefs.getBoolean(LEGACY_KEY_ENABLED, false),
                    hour = prefs.getInt(LEGACY_KEY_HOUR, 7),
                    minute = prefs.getInt(LEGACY_KEY_MINUTE, 0),
                    workId = prefs.getLong(LEGACY_KEY_WORK_ID, 0L).takeIf { it > 0L },
                    startMode = if (prefs.getString(LEGACY_KEY_START_MODE, null) == ScheduledStartMode.FIRST.name) {
                        ScheduledStartMode.FIRST
                    } else {
                        ScheduledStartMode.RESUME
                    },
                    fadeInSeconds = FadeCurve.normalizeSeconds(prefs.getInt(LEGACY_KEY_FADE, FadeCurve.DEFAULT_SECONDS)),
                    volumeCapPercent = prefs.getInt(LEGACY_KEY_VOLUME_CAP, 40),
                    boostEnabled = false,
                    boostTargetPercent = 60,
                    repeatDays = ScheduledRepeat.ALL_DAYS,
                    targetType = AlarmTargetType.ALBUM,
                    seriesKey = null,
                    invalid = prefs.getBoolean(LEGACY_KEY_INVALID, false)
                ).normalized()
            )
        } else {
            emptyList()
        }
        saveAll(migrated)
        return migrated
    }

    companion object {
        private const val KEY_ALARMS = "scheduled_alarms_v2"
        private const val KEY_SEQ = "scheduled_alarm_seq"
        private const val KEY_LAST_AT = "scheduled_playback_last_at"
        private const val KEY_LAST_OK = "scheduled_playback_last_ok"
        private const val KEY_LAST_REASON = "scheduled_playback_last_reason"

        private const val LEGACY_KEY_ENABLED = "scheduled_playback_enabled"
        private const val LEGACY_KEY_HOUR = "scheduled_playback_hour"
        private const val LEGACY_KEY_MINUTE = "scheduled_playback_minute"
        private const val LEGACY_KEY_WORK_ID = "scheduled_playback_work_id"
        private const val LEGACY_KEY_START_MODE = "scheduled_playback_start_mode"
        private const val LEGACY_KEY_FADE = "scheduled_playback_fade_seconds"
        private const val LEGACY_KEY_VOLUME_CAP = "scheduled_playback_volume_cap"
        private const val LEGACY_KEY_INVALID = "scheduled_playback_invalid"
    }
}

/**
 * 下一次触发时刻（毫秒，RTC）：今天该时刻未到取今天，否则取明天。
 * 纯计算、无 Android 依赖；被调度器与「下次触发」展示共用。
 */
object ScheduledPlaybackTime {
    /** 下一次触发：按 [repeatDays] 跳过不响的日子；"仅一次"取最近的一次时刻 */
    fun nextTriggerAt(nowMs: Long, hour: Int, minute: Int, repeatDays: Int = ScheduledRepeat.ALL_DAYS): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = nowMs
        cal.set(java.util.Calendar.HOUR_OF_DAY, hour)
        cal.set(java.util.Calendar.MINUTE, minute)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        if (repeatDays != 0) {
            // 最多往后找 7 天，必然覆盖整周
            for (offset in 0..7) {
                val candidate = cal.timeInMillis + offset * DAY_MS
                if (candidate <= nowMs) continue
                val c = java.util.Calendar.getInstance().apply { timeInMillis = candidate }
                val iso = ScheduledRepeat.isoFromCalendarDow(c.get(java.util.Calendar.DAY_OF_WEEK))
                if (ScheduledRepeat.matches(repeatDays, iso)) return candidate
            }
        }
        var at = cal.timeInMillis
        if (at <= nowMs) {
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
            at = cal.timeInMillis
        }
        return at
    }

    private const val DAY_MS = 24L * 60L * 60L * 1000L

    /** 多条闹钟里最近的一次触发；没有可用的返回 null */
    fun nextAcross(alarms: List<ScheduledAlarm>, nowMs: Long): Long? =
        alarms.filter { it.enabled && it.hasTarget }
            .minOfOrNull { nextTriggerAt(nowMs, it.hour, it.minute, it.repeatDays) }
}
