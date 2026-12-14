package com.booklistener.core

import android.content.Context
import android.content.SharedPreferences

/**
 * 「已播完」标记（v2.2.33，spec: playback-repeat）。
 *
 * 语义：某个**循环单位**（一张专辑或一个系列）已经从头放到尾。它决定下一次起播从哪里开始——
 * 已播完的单位从第一轨重新开始，否则接着上次的位置。
 *
 * 为什么单独记一份，而不塞进 `work_progress`：
 * - `work_progress` 的写入是 5 秒节流 upsert，多一个布尔列会被每次进度保存覆盖，
 *   除非把 upsert 改成"排除该列"的两段式 SQL（还要加一次 Room 迁移），风险大于收益；
 * - 完成标记是"播完待重听"的瞬时状态，不是书库元数据，丢了只影响一次起播位置。
 * 见 ADR-0004。
 */
object PlaybackCompletionStore {

    private const val KEY_COMPLETED = "repeat_completed_units"

    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** 专辑单位的键 */
    fun workKey(workId: Long): String = "w:$workId"

    /** 系列单位的键：系列=条目+归一化系列名（跨条目同名系列不合并，见 specs §十三.8） */
    fun seriesKey(entryId: String, normalizedSeries: String): String = "s:$entryId:$normalizedSeries"

    /** ownerId → 单位键；不是可识别的单位（搜索队列/无主队列）返回 null */
    fun unitKeyFromOwner(ownerId: String?): String? = when {
        ownerId == null -> null
        ownerId.startsWith("work:") -> ownerId.removePrefix("work:").toLongOrNull()?.let { workKey(it) }
        ownerId.startsWith("series:") -> ownerId.removePrefix("series:")
        else -> null
    }

    fun isCompleted(key: String?): Boolean {
        if (key == null) return false
        return prefs()?.getStringSet(KEY_COMPLETED, emptySet())?.contains(key) == true
    }

    fun markCompleted(key: String?) {
        if (key == null) return
        val p = prefs() ?: return
        val current = p.getStringSet(KEY_COMPLETED, emptySet()).orEmpty().toMutableSet()
        if (current.add(key)) p.edit().putStringSet(KEY_COMPLETED, current).commit()
    }

    fun clear(key: String?) {
        if (key == null) return
        val p = prefs() ?: return
        val current = p.getStringSet(KEY_COMPLETED, emptySet()).orEmpty().toMutableSet()
        if (current.remove(key)) p.edit().putStringSet(KEY_COMPLETED, current).commit()
    }

    private fun prefs(): SharedPreferences? =
        appContext?.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
}
