package com.booklistener.player

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 计时器到点来源：一次性 / 全局 */
enum class SleepTimerExpiry { ONCE, GLOBAL }

/**
 * 定时关闭计时器（spec: scheduled-playback，v2.2.26 从 PlayerViewModel 迁出）。
 *
 * 为什么必须在播放层：播放跑在 [MediaPlayService]，ViewModel 随 Activity 一起销毁——
 * 计时器挂在 viewModelScope 时，"设 30 分钟后停"在用户退回桌面后就失效了。
 * 这里由 [PlaybackController] 持有（与 ExoPlayer 同生命周期），到点直接暂停播放器。
 *
 * 剩余时间按 [SystemClock.elapsedRealtime] 计算截止点，而非 delay 递减：
 * Doze 期间 CPU 挂起、delay 不推进，递减法会把 30 分钟等成 50 分钟。
 */
class SleepTimerController(
    private val scope: CoroutineScope,
    private val onExpire: (SleepTimerExpiry) -> Unit,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() }
) {

    enum class Kind { MINUTES, END_OF_TRACK }

    private val _remainingMs = MutableStateFlow<Long?>(null)
    val remainingMs: StateFlow<Long?> = _remainingMs.asStateFlow()

    private val _onceKind = MutableStateFlow<Kind?>(null)
    val onceKind: StateFlow<Kind?> = _onceKind.asStateFlow()

    private val _onceMinutes = MutableStateFlow(0)
    val onceMinutes: StateFlow<Int> = _onceMinutes.asStateFlow()

    /** 全局定时分钟数（持久化由调用方负责；这里只存运行时值） */
    private val _globalMinutes = MutableStateFlow(0)
    val globalMinutes: StateFlow<Int> = _globalMinutes.asStateFlow()

    private val _expiries = MutableSharedFlow<SleepTimerExpiry>(extraBufferCapacity = 4)
    val expiries: SharedFlow<SleepTimerExpiry> = _expiries.asSharedFlow()

    private var onceJob: Job? = null
    private var globalJob: Job? = null

    val isOnceActive: Boolean get() = _remainingMs.value != null

    /** 一次性倒计时；[minutes] 只用于 UI 回显（END_OF_TRACK 时为 0） */
    fun startOnce(remainingMs: Long, minutes: Int = 0, kind: Kind = Kind.MINUTES) {
        onceJob?.cancel()
        val total = remainingMs.coerceAtLeast(0L)
        _onceKind.value = kind
        _onceMinutes.value = minutes
        _remainingMs.value = total
        val deadline = clock() + total
        onceJob = scope.launch {
            while (true) {
                val left = deadline - clock()
                if (left <= 0L) break
                _remainingMs.value = left
                delay(minOf(left, TICK_MS))
            }
            _remainingMs.value = null
            _onceKind.value = null
            _onceMinutes.value = 0
            onExpire(SleepTimerExpiry.ONCE)
            _expiries.tryEmit(SleepTimerExpiry.ONCE)
        }
    }

    fun cancelOnce() {
        onceJob?.cancel()
        onceJob = null
        _remainingMs.value = null
        _onceKind.value = null
        _onceMinutes.value = 0
    }

    fun setGlobalMinutes(minutes: Int) {
        _globalMinutes.value = minutes
        if (minutes <= 0) {
            globalJob?.cancel()
            globalJob = null
        }
    }

    /** 全局倒计时：每次开始播放重置；一次性激活期间到点不触发（沿用 v1.6.7 语义） */
    fun startGlobal(minutes: Int) {
        globalJob?.cancel()
        // 0 分钟 = 立即到点（测试与"最后一分钟"场景）；"关闭"走 setGlobalMinutes(0)，不进这里
        val deadline = clock() + minutes.coerceAtLeast(0) * 60_000L
        globalJob = scope.launch {
            while (true) {
                val left = deadline - clock()
                if (left <= 0L) break
                delay(minOf(left, TICK_MS))
            }
            if (isOnceActive) return@launch
            onExpire(SleepTimerExpiry.GLOBAL)
            _expiries.tryEmit(SleepTimerExpiry.GLOBAL)
        }
    }

    /** 服务解绑时清理（播放已不存在，计时无意义） */
    fun cancelAll() {
        cancelOnce()
        globalJob?.cancel()
        globalJob = null
    }

    private companion object {
        const val TICK_MS = 500L
    }
}