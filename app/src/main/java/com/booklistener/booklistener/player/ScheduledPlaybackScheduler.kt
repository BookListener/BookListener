package com.booklistener.player

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.booklistener.MainActivity
import com.booklistener.core.ScheduledPlaybackPlan
import com.booklistener.core.ScheduledPlaybackTime

/**
 * 定时播放的闹钟调度（spec: scheduled-playback）。
 *
 * 只有两个原语可用：AlarmManager（负责"到点"）+ 前台服务（负责"出声"）。
 * - API 31+ 精确闹钟需 SCHEDULE_EXACT_ALARM（Android 14 起新装默认拒绝），未授权退化为
 *   setAndAllowWhileIdle（不精确，到点只能发通知让用户点，因为不精确闹钟不享有前台服务启动豁免）。
 * - setAlarmClock 在极端省电下仍会唤醒，代价是状态栏出现闹钟图标。
 */
object ScheduledPlaybackScheduler {

    const val ACTION_FIRE = "com.booklistener.action.SCHEDULED_FIRE"
    const val ACTION_START_NOW = "com.booklistener.action.SCHEDULED_START_NOW"
    const val EXTRA_TRIGGER_AT = "trigger_at"
    /** 「立即试听」用：忽略 enabled，仅校验是否有目标作品 */
    const val EXTRA_FORCE = "force"

    private const val REQ_FIRE = 7321

    /** 是否持有精确闹钟权限（API < 31 无需授权） */
    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return am.canScheduleExactAlarms()
    }

    private fun fireIntent(context: Context, triggerAt: Long): PendingIntent {
        val intent = Intent(context, ScheduledPlaybackReceiver::class.java)
            .setAction(ACTION_FIRE)
            .putExtra(EXTRA_TRIGGER_AT, triggerAt)
        return PendingIntent.getBroadcast(
            context,
            REQ_FIRE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    /** 写入下一次闹钟；返回触发时刻（毫秒），未启用/无目标返回 null */
    fun schedule(context: Context, plan: ScheduledPlaybackPlan): Long? {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return null
        if (!plan.enabled || plan.workId == null) {
            cancel(context)
            return null
        }
        val triggerAt = ScheduledPlaybackTime.nextTriggerAt(System.currentTimeMillis(), plan.hour, plan.minute)
        val pi = fireIntent(context, triggerAt)
        if (canScheduleExact(context)) {
            val show = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE
            )
            am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, show), pi)
        } else {
            // 不精确：仍有 Doze 兜底唤醒，但可能延后；到点只能发通知（无前台服务启动豁免）
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
        return triggerAt
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, ScheduledPlaybackReceiver::class.java).setAction(ACTION_FIRE)
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_FIRE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        am.cancel(pi)
        pi.cancel()
    }
}