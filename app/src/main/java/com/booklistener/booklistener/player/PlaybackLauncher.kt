package com.booklistener.player

import android.content.Context
import com.booklistener.core.AppLog
import com.booklistener.core.AudioItem
import com.booklistener.core.ScheduledAlarm
import com.booklistener.data.MediaRepository
import com.booklistener.db.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 播放启动器（spec: scheduled-playback，v2.2.26）。
 *
 * 定时播放是"没有 UI 的播放入口"：只能从 Receiver 走服务。为此把「作品 → 队列 → 起播」
 * 这条链路收敛到一处，供定时触发复用；Uri 解析规则与 ViewModel 的 resolveAll 保持同一实现
 * （虚拟轨拆整轨解析、失败回退原始 path）。
 */
object PlaybackLauncher {

    /** 逐个解析为可播放项（虚拟轨拆整轨解析；失败用原始 path 兜底，保证整队可用） */
    suspend fun resolveAll(repo: MediaRepository, items: List<AudioItem>, coverUri: String? = null): List<PlayableItem> =
        resolveAll(repo, items, List(items.size) { coverUri })

    /** 逐轨封面版：系列队列里每张专辑用自己的封面 */
    suspend fun resolveAll(
        repo: MediaRepository,
        items: List<AudioItem>,
        covers: List<String?>
    ): List<PlayableItem> {
        val playable = mutableListOf<PlayableItem>()
        for ((index, item) in items.withIndex()) {
            val wholeUri = com.booklistener.core.VirtualTrackUri.parse(item.path)?.first
            val resolveTarget = if (wholeUri != null) item.copy(path = wholeUri) else item
            val resolved = runCatching { repo.resolver.resolve(resolveTarget) }
                .getOrElse { e ->
                    AppLog.e("resolve ${item.displayName} failed", e)
                    Result.success(item.path)
                }
                .getOrElse { item.path }
            // v2.2.34：同 ViewModel —— 整轨地址要接回 #track_ 起点，否则裁剪丢失
            val uri = com.booklistener.core.VirtualTrackUri.reattach(resolved, item.path)
            playable.add(PlayableItem(item, uri, covers.getOrNull(index)))
        }
        return playable
    }

    /**
     * 按计划起播：重建队列 → 解析 Uri → 拉起前台服务 → 应用队列并渐入。
     * 返回 failure 表示到点无法播放（作品已删/条目消失），调用方负责提示。
     */
    suspend fun launchScheduled(
        context: Context,
        alarm: ScheduledAlarm,
        repo: MediaRepository = MediaRepository(context)
    ): Result<Unit> {
        alarm.workId ?: return Result.failure(IllegalStateException("alarm has no work"))
        val db = AppDatabase.getInstance(context)
        val planQueue = ScheduledPlaybackQueue.build(db, alarm)
            .getOrElse { return Result.failure(it) }

        // 已经在播同一个循环单位：不打断（回到旧位置比"没响"更糟），只应用音量与渐入
        if (PlaybackController.currentQueueOwnerId == planQueue.ownerId && PlaybackController.queueReady) {
            return withContext(Dispatchers.Main) {
                runCatching {
                    if (alarm.boostEnabled) {
                        VolumeBoostController.restoreStale(context)
                        VolumeBoostController.apply(context, alarm.boostTargetPercent)
                    }
                    PlaybackController.applyScheduledAudio(
                        fadeInSeconds = alarm.fadeInSeconds,
                        volumeCapPercent = if (alarm.boostEnabled) 100 else alarm.volumeCapPercent
                    )
                }
            }
        }

        val playable = resolveAll(repo, planQueue.items, planQueue.itemCovers.ifEmpty { List(planQueue.items.size) { planQueue.coverUri } })
        // v2.2.28：前台服务必须在这里起（后台启动权限由精确闹钟豁免），失败按失败上报，
        // 不能静默吞掉——否则用户只会看到"到点没反应"。
        runCatching { MediaPlayService.start(context) }
            .onFailure { AppLog.e("start MediaPlayService failed", it) }
            .getOrElse { return Result.failure(it) }
        // 关键：ExoPlayer 只在 application 线程可访问，而本函数跑在 IO 协程里。
        // 服务可能已在 start() 后立刻完成 onCreate（player 已 attach），此刻直接调
        // PlaybackController 会抛 "Player is accessed on the wrong thread"，
        // 于是到点静默失败。统一切主线程执行入队/起播。
        return withContext(Dispatchers.Main) {
            runCatching {
                // 音量补偿（v2.2.30）：必须在出第一声之前把流音量抬到位，否则渐入的头几秒
                // 是在"静音"上做渐入，用户只会听到半路突然出现的声音。
                if (alarm.boostEnabled) {
                    VolumeBoostController.restoreStale(context)
                    VolumeBoostController.apply(context, alarm.boostTargetPercent)
                }
                PlaybackController.startScheduledQueue(
                    items = playable,
                    startIndex = planQueue.startIndex,
                    startPositionMs = planQueue.startPositionMs,
                    ownerId = planQueue.ownerId,
                    fadeInSeconds = alarm.fadeInSeconds,
                    // 补偿开启时幅度按 100%（流音量已被抬高到目标）；关闭时沿用相对上限
                    volumeCapPercent = if (alarm.boostEnabled) 100 else alarm.volumeCapPercent
                )
            }.onFailure { AppLog.e("startScheduledQueue failed", it) }
        }
    }
}