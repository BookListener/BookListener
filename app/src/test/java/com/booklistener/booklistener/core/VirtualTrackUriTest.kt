package com.booklistener.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 虚拟轨 uri 与裁剪标记（v2.2.34）。
 *
 * 回归点：本地源解析会把 `<整轨>#track_<ms>` 拆成整轨去查地址，解析结果丢了裁剪标记，
 * `PlaybackController` 便构造不出 `ClippingConfiguration`——单章按整本时长播放，
 * 进度条右端显示整本长度（用户看到"10:33:38"而不是这一章的 19:10）。
 */
class VirtualTrackUriTest {

    @Test
    fun parse_virtualTrack_returnsBaseAndStart() {
        val parsed = VirtualTrackUri.parse("content://doc/book.m4b#track_1150")

        assertEquals("content://doc/book.m4b", parsed?.first)
        assertEquals(1150L, parsed?.second)
    }

    @Test
    fun parse_plainFile_returnsNull() {
        assertNull(VirtualTrackUri.parse("content://doc/book.m4b"))
        assertFalse(VirtualTrackUri.isVirtual("content://doc/book.m4b"))
    }

    @Test
    fun reattach_restoresMarkerLostByResolution() {
        val original = "content://doc/book.m4b#track_1150"
        val resolved = "file:///cache/book.m4b"

        val uri = VirtualTrackUri.reattach(resolved, original)

        assertEquals("file:///cache/book.m4b#track_1150", uri)
        assertTrue("接回后必须能被播放层解析成裁剪窗口", VirtualTrackUri.isVirtual(uri))
    }

    @Test
    fun reattach_keepsMarkerThatSurvived() {
        val uri = VirtualTrackUri.reattach(
            "file:///cache/book.m4b#track_0",
            "content://doc/book.m4b#track_0"
        )

        assertEquals("file:///cache/book.m4b#track_0", uri)
    }

    @Test
    fun reattach_plainFile_staysPlain() {
        assertEquals(
            "file:///cache/track.mp3",
            VirtualTrackUri.reattach("file:///cache/track.mp3", "content://doc/track.mp3")
        )
    }

    @Test
    fun withStart_roundTripsThroughParse() {
        val built = VirtualTrackUri.withStart("https://dav.example.com/book.m4b", 3_600_000L)

        val parsed = VirtualTrackUri.parse(built)
        assertEquals("https://dav.example.com/book.m4b", parsed?.first)
        assertEquals(3_600_000L, parsed?.second)
    }
}
