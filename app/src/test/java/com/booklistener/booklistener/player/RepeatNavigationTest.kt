package com.booklistener.player

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 队列边界导航（v2.2.35）：用户实测"最后一首点下一曲没反应、整张播完就停"，
 * 说明队尾行为必须由循环模式明确决定，而不是听凭播放器实现。
 */
class RepeatNavigationTest {

    @Test
    fun listMode_wrapsFromLastToFirst() {
        assertEquals(0, RepeatNavigation.nextIndex(8, 9, Player.REPEAT_MODE_ALL))
        assertEquals(8, RepeatNavigation.previousIndex(0, 9, Player.REPEAT_MODE_ALL))
    }

    @Test
    fun sequentialMode_stopsAtEdges() {
        assertNull("顺序模式队尾没有下一曲", RepeatNavigation.nextIndex(8, 9, Player.REPEAT_MODE_OFF))
        assertNull("顺序模式队首没有上一曲", RepeatNavigation.previousIndex(0, 9, Player.REPEAT_MODE_OFF))
    }

    @Test
    fun singleMode_stillAllowsManualSkip() {
        assertEquals("单曲只影响自动播完，不该卡住手动换曲", 5, RepeatNavigation.nextIndex(4, 9, Player.REPEAT_MODE_ONE))
        assertEquals(3, RepeatNavigation.previousIndex(4, 9, Player.REPEAT_MODE_ONE))
        assertNull("单曲模式不环绕队列", RepeatNavigation.nextIndex(8, 9, Player.REPEAT_MODE_ONE))
    }

    @Test
    fun middleOfQueue_movesByOne() {
        assertEquals(4, RepeatNavigation.nextIndex(3, 9, Player.REPEAT_MODE_OFF))
        assertEquals(2, RepeatNavigation.previousIndex(3, 9, Player.REPEAT_MODE_OFF))
    }

    @Test
    fun emptyQueue_doesNothing() {
        assertNull(RepeatNavigation.nextIndex(0, 0, Player.REPEAT_MODE_ALL))
        assertNull(RepeatNavigation.previousIndex(0, 0, Player.REPEAT_MODE_ALL))
    }

    @Test
    fun singleItemQueue_listModeStaysOnIt() {
        assertEquals(0, RepeatNavigation.nextIndex(0, 1, Player.REPEAT_MODE_ALL))
        assertEquals(0, RepeatNavigation.previousIndex(0, 1, Player.REPEAT_MODE_ALL))
    }
}
