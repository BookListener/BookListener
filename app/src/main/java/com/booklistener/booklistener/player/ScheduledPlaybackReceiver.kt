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
import com.booklistener.core.ScheduledPlaybackPlanStore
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
 */
class ScheduledPlaybackReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext
        when (action) {
            ScheduledPlaybackScheduler.ACTION_FIRE -> {
                val triggerAt = intent.getLongExtra(ScheduledPlaybackScheduler.EXTRA_TRIGGER_AT, 0L)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        handleFire(app, triggerAt)
                    } catch (t: Throwable) {
                        AppLog.e("scheduled fire failed", t)
                    } finally {
                        pending.finish()
                    }
                }
            }

            ScheduledPlaybackScheduler.ACTION_START_NOW -> {
                val force = intent.getBooleanExtra(ScheduledPlaybackScheduler.EXTRA_FORCE, false)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        playNow(app, force)
                    } catch (t: Throwable) {
                        AppLog.e("scheduled start-now failed", t)
                    } finally {
                        pending.finish()
                    }
                }
            }

            else -> reschedule(app)
        }
    }

    private suspend fun handleFire(context: Context, triggerAt: Long) {
        val store = ScheduledPlaybackPlanStore(context)
        val plan = store.load()
        if (!plan.enabled || plan.workId == null) {
            ScheduledPlaybackScheduler.cancel(context)
            return
        }
        // 先把下一次排上，避免本次异常导致链条断掉
        ScheduledPlaybackScheduler.schedule(context, plan)

        val now = System.currentTimeMillis()
        if (triggerAt > 0L && now - triggerAt > MISSED_GRACE_MS) {
            store.recordLastRun(now, false, ResultCode.MISSED)
            notify(
                context, NOTIF_ID_MISSED,
                title = context.getString(R.string.scheduled_missed_title),
                text = context.getString(R.string.scheduled_missed_text, plan.timeLabel())
            )
            return
        }
        if (!ScheduledPlaybackScheduler.canScheduleExact(context)) {
            store.recordLastRun(now, false, ResultCode.NO_EXACT)
            // 不精确闹钟无前台服务启动豁免：只能请用户点一下
            notify(
                context, NOTIF_ID_READY,
                title = context.getString(R.string.scheduled_ready_title),
                text = context.getString(R.string.scheduled_ready_text),
                tapAction = ScheduledPlaybackScheduler.ACTION_START_NOW
            )
            return
        }
        try {
            PlaybackLauncher.launchScheduled(context, plan).getOrThrow()
            // 成功只记一笔，不额外发通知（前台服务自己会出媒体通知）
            AppLog.d("scheduled playback started")
            store.recordLastRun(now, true, null)
            if (plan.invalid) store.save(plan.copy(invalid = false))
        } catch (t: Throwable) {
            AppLog.e("scheduled playback failed", t)
            val fgsBlocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                t is android.app.ForegroundServiceStartNotAllowedException
            val code = if (fgsBlocked) {
                ResultCode.FGS_DENIED
            } else {
                ResultCode.FAILED
            }
            store.recordLastRun(now, false, code)
            if (code == ResultCode.FGS_DENIED) {
                // 系统拦了后台起服务：给一次"点击开始播放"的机会（前台点击不受限制）
                notify(
                    context, NOTIF_ID_READY,
                    title = context.getString(R.string.scheduled_ready_title),
                    text = context.getString(R.string.scheduled_ready_text),
                    tapAction = ScheduledPlaybackScheduler.ACTION_START_NOW
                )
            } else {
                store.save(plan.copy(invalid = true))
                notify(
                    context, NOTIF_ID_INVALID,
                    title = context.getString(R.string.scheduled_invalid_title),
                    text = context.getString(R.string.scheduled_invalid_text)
                )
            }
        }
    }

    /** 触发失败原因码（写进 prefs，子页「上次触发」展示成人话） */
    object ResultCode {
        const val MISSED = "missed"
        const val NO_EXACT = "no_exact"
        const val FGS_DENIED = "fgs_denied"
        const val FAILED = "failed"
    }

    private suspend fun playNow(context: Context, force: Boolean = false) {
        val store = ScheduledPlaybackPlanStore(context)
        val plan = store.load()
        if (plan.workId == null) return
        if (!plan.enabled && !force) return
        val now = System.currentTimeMillis()
        try {
            PlaybackLauncher.launchScheduled(context, plan).getOrThrow()
            store.recordLastRun(now, true, null)
            if (plan.invalid) store.save(plan.copy(invalid = false))
        } catch (t: Throwable) {
            AppLog.e("scheduled start-now failed", t)
            store.recordLastRun(now, false, ResultCode.FAILED)
            store.save(plan.copy(invalid = true))
            notify(
                context, NOTIF_ID_INVALID,
                title = context.getString(R.string.scheduled_invalid_title),
                text = context.getString(R.string.scheduled_invalid_text)
            )
        }
    }

    private fun reschedule(context: Context) {
        val plan = ScheduledPlaybackPlanStore(context).load()
        if (plan.enabled) ScheduledPlaybackScheduler.schedule(context, plan)
    }

    private fun notify(
        context: Context,
        id: Int,
        title: String,
        text: String,
        tapAction: String? = null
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
        val contentIntent = if (tapAction != null) {
            PendingIntent.getBroadcast(
                context,
                REQ_NOTIF,
                Intent(context, ScheduledPlaybackReceiver::class.java).setAction(tapAction),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        } else {
            PendingIntent.getActivity(
                context,
                REQ_NOTIF,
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

    private companion object {
        const val CHANNEL_ID = "schedule_channel"
        const val NOTIF_ID_READY = 2001
        const val NOTIF_ID_MISSED = 2002
        const val NOTIF_ID_INVALID = 2003
        const val REQ_NOTIF = 7331

        /** 晚于计划时间超过该值即视为错过（关机/省电导致），不补播 */
        const val MISSED_GRACE_MS = 10 * 60_000L
    }
}