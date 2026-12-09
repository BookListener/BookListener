package com.booklistener.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.booklistener.MainActivity
import com.booklistener.R
import com.booklistener.core.AppLog
import com.booklistener.core.ScheduledAlarm
import com.booklistener.core.ScheduledAlarmStore
import com.booklistener.core.ScheduledRepeat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 定时播放广播入口（spec: scheduled-playback）。
 *
 * 两条路径：
 * - 精确闹钟到点 → 直接拉前台服务起播（精确闹钟是"后台启动前台服务"的官方豁免）；
 * - 未授权精确闹钟 / 用户在通知上点击 → 只发通知、由点击触发（不精确闹钟没有豁免，硬起会抛异常）。
 *
 * 开机、应用升级、改时间只重排，不播放——targetSdk 35+ 起 BOOT_COMPLETED 禁止启动
 * mediaPlayback 前台服务，按更强约束写才不会被未来的 targetSdk 升级反噬。
 *
 * v2.2.29：多条闹钟。到点后按 `EXTRA_ALARM_ID` 精确定位；只重排这一条，其余不动。
 */
class ScheduledPlaybackReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext
        when (action) {
            ScheduledPlaybackScheduler.ACTION_FIRE -> {
                val alarmId = intent.getLongExtra(ScheduledPlaybackScheduler.EXTRA_ALARM_ID, 0L)
                val triggerAt = intent.getLongExtra(ScheduledPlaybackScheduler.EXTRA_TRIGGER_AT, 0L)
                goAsyncWith(app) { handleFire(app, alarmId, triggerAt) }
            }

            ScheduledPlaybackScheduler.ACTION_START_NOW -> {
                val alarmId = intent.getLongExtra(ScheduledPlaybackScheduler.EXTRA_ALARM_ID, 0L)
                val force = intent.getBooleanExtra(ScheduledPlaybackScheduler.EXTRA_FORCE, false)
                goAsyncWith(app) { playNow(app, alarmId, force) }
            }

            else -> goAsyncWith(app) { ScheduledPlaybackScheduler.rescheduleAll(app) }
        }
    }

    private fun goAsyncWith(context: Context, block: suspend () -> Unit) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                block()
            } catch (t: Throwable) {
                AppLog.e("scheduled receiver failed", t)
            } finally {
                pending.finish()
            }
        }
    }

    /** 一次性闹钟用完即关：落库 enabled=false 并撤销可能残留的闹钟 */
    private fun disableOnce(context: Context, store: ScheduledAlarmStore, alarm: ScheduledAlarm) {
        store.upsert(alarm.copy(enabled = false))
        ScheduledPlaybackScheduler.cancel(context, alarm.id)
    }

    private suspend fun handleFire(context: Context, alarmId: Long, triggerAt: Long) {
        val store = ScheduledAlarmStore(context)
        val alarm = store.find(alarmId) ?: return
        if (!alarm.enabled || alarm.workId == null) {
            ScheduledPlaybackScheduler.cancel(context, alarmId)
            return
        }
        // "只响一次"的闹钟不再排下一次；循环闹钟先把下一次排上，避免本次异常导致链条断掉
        val once = ScheduledRepeat.isOnce(alarm.repeatDays)
        if (!once) ScheduledPlaybackScheduler.schedule(context, alarm)

        val now = System.currentTimeMillis()
        if (triggerAt > 0L && now - triggerAt > MISSED_GRACE_MS) {
            store.recordLastRun(now, false, ResultCode.MISSED)
            if (once) disableOnce(context, store, alarm)
            notify(
                context, notifId(NOTIF_MISSED_BASE, alarmId),
                title = context.getString(R.string.scheduled_missed_title),
                text = context.getString(R.string.scheduled_missed_text, alarm.timeLabel())
            )
            return
        }
        if (!ScheduledPlaybackScheduler.canScheduleExact(context)) {
            store.recordLastRun(now, false, ResultCode.NO_EXACT)
            // 不精确闹钟无前台服务启动豁免：只能请用户点一下
            notify(
                context, notifId(NOTIF_READY_BASE, alarmId),
                title = context.getString(R.string.scheduled_ready_title),
                text = context.getString(R.string.scheduled_ready_text),
                tapAlarmId = alarmId
            )
            return
        }
        try {
            PlaybackLauncher.launchScheduled(context, alarm).getOrThrow()
            // 成功只记一笔，不额外发通知（前台服务自己会出媒体通知）
            AppLog.d("scheduled playback started: alarm=$alarmId")
            store.recordLastRun(now, true, null)
            if (alarm.invalid) store.upsert(alarm.copy(invalid = false))
            // 一次性闹钟响过就自动关闭，避免"只响一次"变成每天响
            if (once) disableOnce(context, store, alarm)
        } catch (t: Throwable) {
            AppLog.e("scheduled playback failed: alarm=$alarmId", t)
            val fgsBlocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                t is android.app.ForegroundServiceStartNotAllowedException
            val code = if (fgsBlocked) ResultCode.FGS_DENIED else ResultCode.FAILED
            store.recordLastRun(now, false, code)
            if (fgsBlocked) {
                // 系统拦了后台起服务：给一次"点击开始播放"的机会（前台点击不受限制）
                notify(
                    context, notifId(NOTIF_READY_BASE, alarmId),
                    title = context.getString(R.string.scheduled_ready_title),
                    text = context.getString(R.string.scheduled_ready_text),
                    tapAlarmId = alarmId
                )
            } else {
                store.upsert(alarm.copy(invalid = true))
                notify(
                    context, notifId(NOTIF_INVALID_BASE, alarmId),
                    title = context.getString(R.string.scheduled_invalid_title),
                    text = context.getString(R.string.scheduled_invalid_text)
                )
            }
        }
    }

    private suspend fun playNow(context: Context, alarmId: Long, force: Boolean) {
        val store = ScheduledAlarmStore(context)
        val alarm = store.find(alarmId) ?: return
        if (alarm.workId == null) return
        if (!alarm.enabled && !force) return
        val now = System.currentTimeMillis()
        try {
            PlaybackLauncher.launchScheduled(context, alarm).getOrThrow()
            store.recordLastRun(now, true, null)
            if (alarm.invalid) store.upsert(alarm.copy(invalid = false))
        } catch (t: Throwable) {
            AppLog.e("scheduled start-now failed: alarm=$alarmId", t)
            store.recordLastRun(now, false, ResultCode.FAILED)
            store.upsert(alarm.copy(invalid = true))
            notify(
                context, notifId(NOTIF_INVALID_BASE, alarmId),
                title = context.getString(R.string.scheduled_invalid_title),
                text = context.getString(R.string.scheduled_invalid_text)
            )
        }
    }

    private fun notifId(base: Int, alarmId: Long): Int = (base + alarmId.toInt())

    private fun notify(
        context: Context,
        id: Int,
        title: String,
        text: String,
        tapAlarmId: Long? = null
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notification_channel_schedule),
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }
        val contentIntent = if (tapAlarmId != null) {
            PendingIntent.getBroadcast(
                context,
                notifId(REQ_NOTIF_BASE, tapAlarmId),
                Intent(context, ScheduledPlaybackReceiver::class.java)
                    .setAction(ScheduledPlaybackScheduler.ACTION_START_NOW)
                    .putExtra(ScheduledPlaybackScheduler.EXTRA_ALARM_ID, tapAlarmId)
                    .putExtra(ScheduledPlaybackScheduler.EXTRA_FORCE, true),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        } else {
            PendingIntent.getActivity(
                context,
                REQ_NOTIF_PLAIN,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching { nm.notify(id, n) }
    }

    /** 触发失败原因码（写进 prefs，子页「上次触发」展示成人话） */
    object ResultCode {
        const val MISSED = "missed"
        const val NO_EXACT = "no_exact"
        const val FGS_DENIED = "fgs_denied"
        const val FAILED = "failed"
    }

    private companion object {
        const val CHANNEL_ID = "schedule_channel"
        const val NOTIF_READY_BASE = 2000
        const val NOTIF_MISSED_BASE = 2200
        const val NOTIF_INVALID_BASE = 2400
        const val REQ_NOTIF_BASE = 7600
        const val REQ_NOTIF_PLAIN = 7331

        /** 晚于计划时间超过该值即视为错过（关机/省电导致），不补播 */
        const val MISSED_GRACE_MS = 10 * 60_000L
    }
}
