package com.booklistener.player

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import android.net.Uri
import com.booklistener.core.AppLog
import com.booklistener.core.AudioItem
import com.booklistener.core.FadeCurve
import com.booklistener.core.PlaybackCompletionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 可播放条目：音频信息 + 已解析的真实播放 Uri（缓存本地文件或网盘直链） */
data class PlayableItem(
    val item: AudioItem,
    val uri: String,
    val coverUri: String? = null
)

/**
 * 进程级播放控制器：持有 ExoPlayer（由前台 Service 创建），
 * ViewModel 只与本单例交互，不直接操作 Service 内部。
 * 播放 Uri 由调用方在入队前解析完成。
 */
object PlaybackController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var player: ExoPlayer? = null
    private var positionTicker: Job? = null
    private var fadeJob: Job? = null

    /**
     * 定时关闭计时器（v2.2.26）：归属播放层而非 ViewModel——ViewModel 随 Activity 销毁，
     * 计时器必须与播放器同生命周期，"设完定时后退出界面仍生效"才有保障。
     */
    val sleepTimer: SleepTimerController by lazy {
        SleepTimerController(scope, onExpire = { PlaybackController.pause() })
    }

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    /** 测试辅助：直接设置播放状态（模拟 player attach 后的 currentItem/isPlaying）。
     *  生产代码不应调用；仅用于 Robolectric 单测中 player=null 时模拟播放上下文。 */
    internal fun setStateForTest(s: PlaybackState) { _state.value = s }

    /** 测试辅助：当前曲目的媒体封面（通知/锁屏封面来源 artworkUri），仅用于 Robolectric 单测断言。
     *  生产代码不应调用（通知取 mediaSession.player 同源）。 */
    internal val currentArtworkUri: Uri?
        get() = player?.currentMediaItem?.mediaMetadata?.artworkUri

    /** 当前队列所属的 SavedEntry id（本地=文件夹树 Uri 字符串，网盘=条目 id）。
     *  判定"再次进入的是否为当前正在播放的队列"必须依赖此播放层状态，
     *  不能依赖易被清空的 UI 状态（_currentFolderUri 在退出条目视图时置 null）。 */
    @Volatile
    private var queueOwnerId: String? = null
    val currentQueueOwnerId: String? get() = queueOwnerId

    /**
     * 队列是否已就绪（存在可播放内容）：
     * player 未 attach 时看暂存队列是否非空；attach 后看实际当前曲目。
     * v1.6.9：进入条目/专辑视图"是否重启队列"的判定改用此值——
     * 暂停态点击封面恢复播放是异步的，旧判定（isPlaying）在暂停态恒判定需重启，
     * 会覆盖刚恢复的播放（点击暂停封面进详情再次停止播放的根因）。
     */
    val queueReady: Boolean
        get() = pendingQueue?.items?.isNotEmpty() == true || _state.value.currentItem != null

    // v1.6.7 循环模式：顺序(OFF) / 单曲(ONE) / 列表(ALL)，实时作用于播放器
    private val _repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

    /** 设置循环模式并立即作用于已创建的播放器（attach 后同样生效） */
    fun setRepeatMode(mode: Int) {
        _repeatMode.value = mode
        player?.repeatMode = mode
    }

    /**
     * 服务启动的唯一入口：先把持久化设置灌进控制器，再 attach 播放器。
     *
     * 之所以做成单一入口：v2.2.35 修的 bug 就死在"设置 → 播放器"这一跳上——两处各自
     * 赋值，谁都没错，但没有任何测试能钉住"起播放器时必须先读设置"。收敛成一个函数后，
     * 这一跳可以整条链地被单测覆盖（见 RepeatModeWiringTest）。
     */
    fun attachFromSettings(context: android.content.Context, exoPlayer: ExoPlayer) {
        restoreRepeatMode(com.booklistener.core.RepeatSettingsStore(context).mode.media3)
        _playbackSpeed.value = com.booklistener.core.PlaybackSettingsStore(context).speed
            .coerceIn(0.25f, 3f)
        attach(exoPlayer)
    }

    /**
     * 从持久化设置恢复循环模式（v2.2.35）。
     *
     * 这是"界面显示列表循环、实际播完就停"的根因：UI 读 prefs、播放器读进程内的
     * `_repeatMode`（默认 OFF），进程重启后两者不一致，而只有用户再点一次单选项才会同步。
     * 播放器一 attach 就必须按设置对齐，不让播放器的状态源自"这次进程里有没有人点过"。
     */
    fun restoreRepeatMode(mode: Int) {
        if (_repeatMode.value == mode) {
            player?.repeatMode = mode
            return
        }
        setRepeatMode(mode)
    }

    // v2.0.1 播放速度：0.5x-2.0x 档位，实时作用于播放器（pitch 恒 1 不变调）
    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    /** 设置播放速度并立即作用于已创建的播放器（attach 后同样生效） */
    fun setPlaybackSpeed(speed: Float) {
        val v = speed.coerceIn(0.25f, 3f)
        _playbackSpeed.value = v
        player?.playbackParameters = PlaybackParameters(v, 1f)
    }

    /** Service 尚未创建播放器时暂存队列（含起点与是否自动播放），attach 后立即应用 */
    private data class PendingQueue(
        val items: List<PlayableItem>,
        val startIndex: Int,
        val startPositionMs: Long,
        val autoPlay: Boolean,
        val ownerId: String?
    )

    private var pendingQueue: PendingQueue? = null

    /** 定时播放的渐入参数（Service 尚未创建时暂存，attach 后应用） */
    private var pendingFadeIn: Pair<Int, Int>? = null

    /** Service 创建播放器后注册 */
    fun attach(exoPlayer: ExoPlayer) {
        player = exoPlayer
        exoPlayer.repeatMode = _repeatMode.value
        exoPlayer.playbackParameters = PlaybackParameters(_playbackSpeed.value, 1f)
        exoPlayer.addListener(playerListener)
        startPositionTicker()
        pendingQueue?.let { q ->
            pendingQueue = null
            applyQueue(q.items, q.startIndex, q.startPositionMs, q.autoPlay, q.ownerId)
        }
        pendingFadeIn?.let { (seconds, cap) ->
            pendingFadeIn = null
            fadeIn(seconds, cap)
        }
    }

    /** Service 销毁时解绑 */
    fun detach(player: Player) {
        positionTicker?.cancel()
        fadeJob?.cancel()
        sleepTimer.cancelAll()
        VolumeBoostController.restore()
        player.removeListener(playerListener)
        if (this.player === player) this.player = null
        _state.value = PlaybackState()
        queueOwnerId = null
    }

    /** 常规播放入队：从 startIndex 开始并立即播放；ownerId=null 表示不属于任何已添加条目队列 */
    fun setQueue(items: List<PlayableItem>, startIndex: Int, ownerId: String? = null) {
        // 用户主动播别的内容 = 接管播放，定时播放的音量补偿与渐入到此为止
        fadeJob?.cancel()
        VolumeBoostController.restore()
        queueOwnerId = ownerId
        val p = player
        if (p == null) {
            pendingQueue = PendingQueue(items, startIndex, 0L, true, ownerId)
            return
        }
        applyQueue(items, startIndex, 0L, autoPlay = true, ownerId)
    }

    /**
     * 文件夹播放记录恢复：队列加载 + 定位到记录曲目/位置，但保持暂停不自动播放。
     * 用户点击播放后再开始（从记录位置续播）。
     */
    fun prepareFolder(items: List<PlayableItem>, startIndex: Int, startPositionMs: Long, ownerId: String? = null) {
        fadeJob?.cancel()
        VolumeBoostController.restore()
        queueOwnerId = ownerId
        val p = player
        if (p == null) {
            pendingQueue = PendingQueue(items, startIndex, startPositionMs.coerceAtLeast(0L), false, ownerId)
            return
        }
        applyQueue(items, startIndex, startPositionMs.coerceAtLeast(0L), autoPlay = false, ownerId)
    }

    /**
     * v2.2.26 定时播放：到点播放的队列——带起点位置 + 音量渐入。
     * 与 [setQueue] 的差别只有两处：支持 startPositionMs；从 0 渐入到 [volumeCapPercent]（避免半夜全音量出声）。
     */
    fun startScheduledQueue(
        items: List<PlayableItem>,
        startIndex: Int,
        startPositionMs: Long,
        ownerId: String?,
        fadeInSeconds: Int,
        volumeCapPercent: Int
    ) {
        queueOwnerId = ownerId
        val p = player
        if (p == null) {
            pendingQueue = PendingQueue(items, startIndex, startPositionMs.coerceAtLeast(0L), true, ownerId)
            pendingFadeIn = fadeInSeconds to volumeCapPercent
            return
        }
        applyQueue(items, startIndex, startPositionMs.coerceAtLeast(0L), autoPlay = true, ownerId)
        fadeIn(fadeInSeconds, volumeCapPercent)
    }

    /**
     * 到点但已经在播同一个循环单位：不重建队列，只把音量补偿与渐入应用上去。
     * 半夜把正在听的位置拽回半小时前，比"没响"更糟。
     */
    fun applyScheduledAudio(fadeInSeconds: Int, volumeCapPercent: Int) {
        fadeIn(fadeInSeconds, volumeCapPercent)
    }

    /**
     * 音量渐入：从底噪（[FadeCurve.FADE_START_GAIN]）爬升到 cap%，步进 100ms。
     *
     * 曲线用 [FadeCurve]（前慢后快）：线性上升前半段就"到位"，听感仍是突然出声。
     * 渐入期间用户自己调了音量键 → 立刻收手并落到目标，把音量交还用户。
     */
    private fun fadeIn(seconds: Int, capPercent: Int) {
        val p = player ?: return
        fadeJob?.cancel()
        val target = (capPercent.coerceIn(0, 100)) / 100f
        if (seconds <= 0) {
            p.volume = target
            return
        }
        val totalMs = seconds * 1000
        val steps = (seconds * 10).coerceAtLeast(1)
        p.volume = target * FadeCurve.FADE_START_GAIN
        fadeJob = scope.launch {
            for (i in 1..steps) {
                if (VolumeBoostController.userAdjusted()) {
                    p.volume = target
                    return@launch
                }
                val progress = i.toFloat() / steps
                p.volume = target * FadeCurve.gain(progress)
                delay(100)
            }
            p.volume = target
            AppLog.d("scheduled fade-in done in ${totalMs}ms")
        }
    }

    private fun applyQueue(
        items: List<PlayableItem>,
        startIndex: Int,
        startPositionMs: Long,
        autoPlay: Boolean,
        ownerId: String?
    ) {
        val p = player ?: return
        // MediaMetadata 必须随 MediaItem 设置：系统媒体通知/锁屏取它显示曲目名，
        // 缺失时会回退成应用名占位（截图中的 "BookListener / Playing"）
        val mediaItems = items.map {
            val metaBuilder = MediaMetadata.Builder().setTitle(it.item.displayName)
            // v1.6.3：通知/锁屏封面 = 播放上下文解析的专辑封面（无则不设，绝不串用其他专辑图）
            it.coverUri?.let { uri -> metaBuilder.setArtworkUri(Uri.parse(uri)) }
            val builder = MediaItem.Builder()
                .setUri(it.uri)
                .setMediaMetadata(metaBuilder.build())
            // v5.0：虚拟轨（uri = <整轨>#track_<startMs>）→ 裁剪窗口（ClippingConfiguration，零切割位完美）。
            // endMs = start + 轨长；末轨（durationMs 未知）不设 end（ClippingConfiguration 默认播到文件尾）。
            com.booklistener.core.VirtualTrackUri.parse(it.uri)?.let { (base, startMs) ->
                builder.setUri(base)
                val clipping = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs)
                it.item.durationMs?.takeIf { d -> d > 0 }?.let { d ->
                    clipping.setEndPositionMs(startMs + d)
                }
                builder.setClippingConfiguration(clipping.build())
            }
            builder.build()
        }
        val audioItems = items.map { it.item }
        // 进入循环单位就清掉"已播完"——标记只负责"下一次从头"，一次起播就用掉
        PlaybackCompletionStore.clear(PlaybackCompletionStore.unitKeyFromOwner(ownerId))
        // 关键：autoPlay=false 时必须先显式 pause() 把 playWhenReady 置 false，
        // 否则 ExoPlayer 会保留上次播放状态（true），新队列 prepare 完成后立即自动播放。
        if (!autoPlay) p.pause()
        p.setMediaItems(mediaItems, startIndex, startPositionMs)
        _state.value = PlaybackQueueLogic.buildQueueState(audioItems, startIndex)
            .copy(positionMs = startPositionMs)
        p.prepare()
        if (autoPlay) p.play()
    }

    fun togglePlayPause() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else p.play()
    }

    fun play() {
        player?.play()
    }

    fun pause() {
        player?.pause()
    }

    fun seekTo(positionMs: Long) {
        player?.seekTo(positionMs)
    }

    /** 下一曲：队尾按循环模式决定回绕（列表回第一首，顺序不动） */
    fun next() {
        val p = player ?: return
        val target = RepeatNavigation.nextIndex(
            p.currentMediaItemIndex,
            p.mediaItemCount,
            _repeatMode.value
        ) ?: return
        p.seekToDefaultPosition(target)
    }

    /** 上一曲：队首按循环模式决定回绕（列表回最后一首，顺序不动） */
    fun previous() {
        val p = player ?: return
        val target = RepeatNavigation.previousIndex(
            p.currentMediaItemIndex,
            p.mediaItemCount,
            _repeatMode.value
        ) ?: return
        p.seekToDefaultPosition(target)
    }

    fun stop() {
        player?.stop()
    }

    /**
     * v2.2.3：清空当前队列并复位播放状态（删除条目联动——被删条目正在播放时调用）。
     * 停止播放、清空媒体项（MediaSession 通知随之移除）、重置队列归属与暂存队列。
     */
    fun clearQueue() {
        player?.run {
            stop()
            setMediaItems(emptyList())
        }
        pendingQueue = null
        queueOwnerId = null
        _state.value = PlaybackState()
    }

    fun release() {
        player?.release()
        player = null
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            // v2.2.30：定时播放的音量补偿在"停止出声"这一刻收回（暂停/播完/被中断都算）
            if (!isPlaying) {
                fadeJob?.cancel()
                VolumeBoostController.restore()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            _state.update { it.copy(isBuffering = buffering) }
            if (playbackState == Player.STATE_ENDED) {
                // v2.2.33：队列自然放完 = 循环单位已播完（列表循环不会走到这里，因为会回绕）。
                // 这个标记决定下一次起播是从头还是续播——"播完的专辑当闹钟不响"就是缺了它。
                PlaybackCompletionStore.markCompleted(
                    PlaybackCompletionStore.unitKeyFromOwner(queueOwnerId)
                )
                _state.update { it.copy(isPlaying = false, positionMs = 0L) }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val idx = player?.currentMediaItemIndex ?: 0
            // v2.2.4：切歌/重试清除 ALAC 不支持标记（避免残留提示）
            _state.update { st -> PlaybackQueueLogic.transitionState(st, idx).copy(alacUnsupported = false) }
        }

        override fun onPlayerError(error: PlaybackException) {
            // v2.2.4：m4b 解码器失败（本版不内置 ALAC 软解，设备无 audio/alac 解码器时触发）
            // → 标记 alacUnsupported，UI 提示"ALAC 编码暂不支持"；其他错误保持原行为
            val isDecoderError = error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED
            // 章节虚拟轨 uri=<整本.m4b>#track_<startMs>，取 #track_ 前的整本扩展名
            val currentUri = player?.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
            val base = currentUri.substringBefore("#track_")
            val isM4b = base.substringAfterLast('.', "").equals("m4b", ignoreCase = true)
            _state.update {
                it.copy(
                    isBuffering = false,
                    isPlaying = false,
                    alacUnsupported = isDecoderError && isM4b
                )
            }
        }
    }

    private fun startPositionTicker() {
        positionTicker?.cancel()
        positionTicker = scope.launch {
            while (true) {
                val p = player ?: break
                _state.update {
                    it.copy(
                        positionMs = p.currentPosition,
                        durationMs = p.duration.takeIf { d -> d > 0 } ?: it.durationMs
                    )
                }
                delay(500)
            }
        }
    }
}
