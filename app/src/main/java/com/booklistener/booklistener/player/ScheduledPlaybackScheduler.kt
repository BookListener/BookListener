package com.booklistener.player

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.booklistener.MainActivity
import com.booklistener.core.ScheduledAlarm
import com.booklistener.core.ScheduledAlarmStore
import com.booklistener.core.ScheduledPlaybackTime

/**
 * 定时播放的闹钟调度（spec: scheduled-playback）。
 *
 * 只有两个原语可用：AlarmManager（负责"到点"）+ 前台服务（负责"出声"）。
 * - API 31+ 精确闹钟需 SCHEDULE_EXACT_ALARM（Android 14 起新装默认拒绝），未授权退化为
 *   setAndAllowWhileIdle（不精确，到点只能发通知让用户点，因为不精确闹钟不享有前台服务启动豁免）。
 * - setAlarmClock 在极端省电下仍会唤醒，代价是状态栏出现闹钟图标。
 *
 * v2.2.29：多条闹钟，靠 PendingIntent 的 requestCode（`REQ_BASE + alarm.id`）区分，
 * 广播里带 `EXTRA_ALARM_ID` 精确定位是哪一条——requestCode 必须由 id 唯一决定，
 * 否则后一条会覆盖前一条（PendingIntent 判等不含 extras）。
 */
object ScheduledPlaybackScheduler {

    const val ACTION_FIRE = "com.booklistener.action.SCHEDULED_FIRE"
    const val ACTION_START_NOW = "com.booklistener.action.SCHEDULED_START_NOW"
    const val EXTRA_ALARM_ID = "alarm_id"
    const val EXTRA_TRIGGER_AT = "trigger_at"
    /** 「立即试听」用：忽略 enabled，仅校验是否有目标作品 */
    const val EXTRA_FORCE = "force"

    private const val REQ_BASE = 7300

    fun requestCode(alarmId: Long): Int = REQ_BASE + alarmId.toInt()

    /** 是否持有精确闹钟权限（API < 31 无需授权） */
    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return am.canScheduleExactAlarms()
    }

    private fun fireIntent(context: Context, alarmId: Long, triggerAt: Long): PendingIntent {
        val intent = Intent(context, ScheduledPlaybackReceiver::class.java)
            .setAction(ACTION_FIRE)
            .putExtra(EXTRA_ALARM_ID, alarmId)
            .putExtra(EXTRA_TRIGGER_AT, triggerAt)
        return PendingIntent.getBroadcast(
            context,
            requestCode(alarmId),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    /** 写入某一条闹钟的下一次触发；返回触发时刻（毫秒），未启用/无目标返回 null */
    fun schedule(context: Context, alarm: ScheduledAlarm): Long? {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return null
        if (!alarm.enabled || alarm.workId == null) {
            cancel(context, alarm.id)
            return null
        }
        val triggerAt = ScheduledPlaybackTime.nextTriggerAt(System.currentTimeMillis(), alarm.hour, alarm.minute, alarm.repeatDays)
        val pi = fireIntent(context, alarm.id, triggerAt)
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

    /** 全量重排：先撤全部已知闹钟再逐条排（开机/改时间/时区/升级后调用） */
    fun rescheduleAll(context: Context) {
        val alarms = ScheduledAlarmStore(context).load()
        alarms.forEach { alarm ->
            if (alarm.enabled && alarm.workId != null) schedule(context, alarm) else cancel(context, alarm.id)
        }
    }

    fun cancel(context: Context, alarmId: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, ScheduledPlaybackReceiver::class.java).setAction(ACTION_FIRE)
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode(alarmId),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        am.cancel(pi)
        pi.cancel()
    }
}
