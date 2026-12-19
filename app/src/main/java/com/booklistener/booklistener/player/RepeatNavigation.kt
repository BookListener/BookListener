package com.booklistener.player

import androidx.media3.common.Player

/**
 * 队列边界导航（v2.2.35，spec: playback-repeat）。
 *
 * 上一曲/下一曲落到队首队尾时怎么走，只由循环模式决定，和"队列里装什么"（循环范围）无关：
 * - 顺序（OFF）：队尾不动作、队首不动作 —— 没有下一首就是没有；
 * - 列表（ALL）：队尾下一曲回到第一首，队首上一曲回到最后一首；
 * - 单曲（ONE）：手动按上一曲/下一曲仍然换曲（单曲只管"自动播完怎么办"，不该卡住手动换曲）。
 *
 * 抽成纯函数是为了可测：这段逻辑此前直接交给 `Player.next()`，在队尾是否回绕取决于
 * Media3 版本内部实现，用户看到的现象是"最后一首点下一曲没反应"。
 */
object RepeatNavigation {

    /** 下一曲目标下标；null = 不动作 */
    fun nextIndex(current: Int, size: Int, repeatMode: Int): Int? {
        if (size <= 0) return null
        val index = current.coerceIn(0, size - 1)
        return when {
            index < size - 1 -> index + 1
            repeatMode == Player.REPEAT_MODE_ALL -> 0
            else -> null
        }
    }

    /** 上一曲目标下标；null = 不动作 */
    fun previousIndex(current: Int, size: Int, repeatMode: Int): Int? {
        if (size <= 0) return null
        val index = current.coerceIn(0, size - 1)
        return when {
            index > 0 -> index - 1
            repeatMode == Player.REPEAT_MODE_ALL -> size - 1
            else -> null
        }
    }
}
