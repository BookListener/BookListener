package com.booklistener.player

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import com.booklistener.core.AppLog

/**
 * 定时播放的媒体音量补偿（v2.2.30，spec: scheduled-playback）。
 *
 * 语义：媒体音量补偿开关只作用于**定时播放**这一条路径。开启时若当前媒体流音量低于
 * 目标值，就在起播前把 `STREAM_MUSIC` 设到目标（占流最大值的百分比），播放结束/暂停/
 * 用户接管后恢复。
 *
 * 边界（有意为之）：
 * - 只动 `STREAM_MUSIC`，**不碰 `STREAM_ALARM`** —— 不穿越静音/震动/勿扰。
 * - 勿扰策略压制媒体时 `setStreamVolume` 会被系统拒绝或异常，此时保持原状并留日志，
 *   不退化成别的通道。
 * - 用户自己按过音量键（当前值 ≠ 我们设的值）就不恢复，尊重用户手动选择。
 * - 固定音量设备（`isVolumeFixed`）直接跳过。
 *
 * 记录落 prefs：进程被杀时音量会停在补偿后的值，下次拉起播放服务或进入定时播放页面时
 * 用 [restoreStale] 还原，避免"杀进程后手机一直很响"。
 */
object VolumeBoostController {

    private const val KEY_ORIGINAL = "volume_boost_original_index"
    private const val KEY_APPLIED = "volume_boost_applied_index"

    private var appContext: Context? = null

    /** 本进程内是否已经主动改过音量（用于区分"残留记录"与"本次播放"） */
    private var appliedThisProcess = false

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)

    private fun audioManager(context: Context): AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    /** 当前媒体音量百分比（0–100）；读不到返回 null（固定音量设备/异常） */
    fun currentPercent(context: Context): Int? {
        val am = audioManager(context) ?: return null
        if (am.isVolumeFixed) return null
        return runCatching {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return null
            am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
        }.getOrNull()
    }

    /**
     * 应用到目标音量；返回是否真的改动了系统音量。
     * 当前已 ≥ 目标时不改动（用户本来就开得更大，无需压低）。
     */
    fun apply(context: Context, targetPercent: Int): Boolean {
        val am = audioManager(context) ?: return false
        if (am.isVolumeFixed) return false
        val max = runCatching { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrNull() ?: return false
        if (max <= 0) return false
        appContext = context.applicationContext

        val target = Math.round(max * targetPercent.coerceIn(0, 100) / 100f).coerceIn(0, max)
        val current = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrNull() ?: return false
        val p = prefs(context)
        val recordedApplied = p.getInt(KEY_APPLIED, -1)
        // 上一次补偿还没恢复（且音量确实停在我们设的值）→ 沿用原基线，不要把它当"用户音量"
        val original = if (recordedApplied >= 0 && current == recordedApplied) {
            p.getInt(KEY_ORIGINAL, current)
        } else {
            current
        }
        if (current >= target) return false

        val ok = runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }.isSuccess
        if (!ok) {
            AppLog.d("volume boost rejected by system policy")
            return false
        }
        p.edit().putInt(KEY_ORIGINAL, original).putInt(KEY_APPLIED, target).commit()
        appliedThisProcess = true
        return true
    }

    /** 恢复：仅当当前音量仍是我们设的值才还原；用户手动改过则保留用户的值 */
    fun restore(context: Context? = null) {
        // 显式传入的 context 优先：appContext 是进程级静态缓存，跨宿主重建（测试/多 Application）
        // 时会指向旧实例，导致"拿着新 context 却读写旧 prefs"，还原静默失效。
        val ctx = context?.applicationContext ?: appContext ?: return
        val p = prefs(ctx)
        val original = p.getInt(KEY_ORIGINAL, -1)
        val applied = p.getInt(KEY_APPLIED, -1)
        if (original < 0 || applied < 0) return
        val am = audioManager(ctx)
        if (am != null && !am.isVolumeFixed) {
            val current = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrNull()
            // 用户动过音量键（current != applied）→ 不覆盖
            if (current == applied) {
                runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, original, 0) }
            }
        }
        p.edit().remove(KEY_ORIGINAL).remove(KEY_APPLIED).commit()
        appliedThisProcess = false
    }

    /**
     * 用户是否自己动过音量（当前流音量 ≠ 我们写下去的值）。
     * 渐入过程中一旦为 true，说明用户接管了音量，渐入必须立刻收手。
     */
    fun userAdjusted(context: Context? = null): Boolean {
        if (!appliedThisProcess) return false
        val ctx = appContext ?: context?.applicationContext ?: return false
        val applied = prefs(ctx).getInt(KEY_APPLIED, -1)
        if (applied < 0) return false
        val am = audioManager(ctx) ?: return false
        if (am.isVolumeFixed) return false
        val current = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrNull() ?: return false
        return current != applied
    }

    /**
     * 还原上一次进程残留的补偿（进程被杀时来不及 restore）。
     * 本进程已经主动改过音量时跳过——那是正在播放的补偿，不能撤销。
     */
    /**
     * 仅测试用：清掉进程内"本次播放已补偿"标记与残留记录。
     *
     * 有了它，补测不必依赖用例执行顺序（原先单跑 restoreStale 能过、整类跑会因
     * 上一条用例留下的 `appliedThisProcess` 被跳过，属于测试互相污染）。
     */
    internal fun resetForTest(context: Context) {
        appliedThisProcess = false
        appContext = null
        prefs(context).edit().remove(KEY_ORIGINAL).remove(KEY_APPLIED).commit()
    }

    fun restoreStale(context: Context) {
        if (appliedThisProcess) return
        restore(context)
    }
}
