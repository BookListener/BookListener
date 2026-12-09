package com.booklistener.core

/**
 * 定时播放的起播音量曲线（v2.2.31）。
 *
 * 为什么不是线性：线性爬升前半段就已经很响，耳朵对"响度增量"的判断近似对数，
 * 等功率的线性上升会被听成"开头就到位、后段没变化"。这里用前慢后快的幂曲线：
 * - 进度 0.25 → 约 6.5%
 * - 进度 0.50 → 约 32%
 * - 进度 0.80 → 100%（之后保持）
 * 起点不为 0 而是 [FADE_START_GAIN]：0 会让头一两秒完全静音，用户以为没起来；
 * 6% 是"能听见在念，但明显很轻"的量级。
 */
object FadeCurve {

    /** 起播底噪增益（相对目标音量的比例） */
    const val FADE_START_GAIN = 0.06f

    /** 爬升占比：85% 的时间爬到 1.0，剩下 15% 用来"稳住"目标值 */
    private const val RAMP_PORTION = 0.85f

    /** 幂指数：越大越"前慢后快" */
    private const val EXPONENT = 2.4f

    /** progress 0..1 → 增益 0..1 */
    fun gain(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        val ramp = (p / RAMP_PORTION).coerceAtMost(1f)
        val curve = Math.pow(ramp.toDouble(), EXPONENT.toFloat().toDouble()).toFloat()
        return curve.coerceIn(FADE_START_GAIN, 1f)
    }

    /** 允许的渐入时长档位（秒），UI 与存储共用 */
    val ALLOWED_SECONDS = listOf(10, 30, 60, 120)

    const val DEFAULT_SECONDS = 30

    /**
     * 把任意输入归一到合法档位。
     * 小于 10 秒的输入来自 v2.2.30 之前的老数据（固定 3 秒），按"修复"处理 → 默认 30 秒；
     * 其余就近取档。
     */
    fun normalizeSeconds(seconds: Int): Int {
        if (seconds < ALLOWED_SECONDS.first()) return DEFAULT_SECONDS
        return ALLOWED_SECONDS.minByOrNull { kotlin.math.abs(it - seconds) } ?: DEFAULT_SECONDS
    }
}
