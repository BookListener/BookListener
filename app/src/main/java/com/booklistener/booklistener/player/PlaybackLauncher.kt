package com.booklistener.player

import android.content.Context
import com.booklistener.core.AppLog
import com.booklistener.core.AudioItem
import com.booklistener.core.ScheduledPlaybackPlan
import com.booklistener.data.MediaRepository
import com.booklistener.db.AppDatabase

/**
 * 播放启动器（spec: scheduled-playback，v2.2.26）。
 *
 * 定时播放是"没有 UI 的播放入口"：只能从 Receiver 走服务。为此把「作品 → 队列 → 起播」
 * 这条链路收敛到一处，供定时触发复用；Uri 解析规则与 ViewModel 的 resolveAll 保持同一实现
 * （虚拟轨拆整轨解析、失败回退原始 path）。
 */
object PlaybackLauncher {

    /** 逐个解析为可播放项（虚拟轨拆整轨解析；失败用原始 path 兜底，保证整队可用） */
    suspend fun resolveAll(repo: MediaRepository, items: List<AudioItem>, coverUri: String? = null): List<PlayableItem> {
        val playable = mutableListOf<PlayableItem>()
        for (item in items) {
            val wholeUri = com.booklistener.core.VirtualTrackUri.parse(item.path)?.first
            val resolveTarget = if (wholeUri != null) item.copy(path = wholeUri) else item
            val uri = runCatching { repo.resolver.resolve(resolveTarget) }
                .getOrElse { e ->
                    AppLog.e("resolve ${item.displayName} failed", e)
                    Result.success(item.path)
                }
                .getOrElse { item.path }
            playable.add(PlayableItem(item, uri, coverUri))
        }
        return playable
    }

    /**
     * 按计划起播：重建队列 → 解析 Uri → 拉起前台服务 → 应用队列并渐入。
     * 返回 failure 表示到点无法播放（作品已删/条目消失），调用方负责提示。
     */
    suspend fun launchScheduled(
        context: Context,
        plan: ScheduledPlaybackPlan,
        repo: MediaRepository = MediaRepository(context)
    ): Result<Unit> {
        val workId = plan.workId ?: return Result.failure(IllegalStateException("plan has no work"))
        val db = AppDatabase.getInstance(context)
        val planQueue = ScheduledPlaybackQueue.build(db, workId, plan.startMode)
            .getOrElse { return Result.failure(it) }

        val playable = resolveAll(repo, planQueue.items, planQueue.coverUri)
        MediaPlayService.start(context)
        PlaybackController.startScheduledQueue(
            items = playable,
            startIndex = planQueue.startIndex,
            startPositionMs = planQueue.startPositionMs,
            ownerId = planQueue.ownerId,
            fadeInSeconds = plan.fadeInSeconds,
            volumeCapPercent = plan.volumeCapPercent
        )
        return Result.success(Unit)
    }
}