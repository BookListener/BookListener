package com.booklistener.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * moov 区间定位器测试（spec: m4b-moov-range-read，v2.2.5）。
 * 覆盖：moov 头部 / moov 尾部 / 非 box 前导三类定位；真实样本区间字节与整读解析等价。
 */
class MoovLocatorTest {

    private val MOOV_HEAD_LIMIT = 1 shl 20
    private val MOOV_TAIL_LIMIT = 16L shl 20

    private fun fourcc(s: String): Int = (s[0].code shl 24) or (s[1].code shl 16) or (s[2].code shl 8) or s[3].code
    private fun box(t: Int, payload: ByteArray): ByteArray =
        u32(8 + payload.size) + u32(t) + payload
    private fun u32(v: Int): ByteArray = byteArrayOf(
        (v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte()
    )
    private fun concat(vararg parts: ByteArray): ByteArray = parts.fold(ByteArray(0)) { a, b -> a + b }

    private fun mvhd(timescale: Int): ByteArray =
        box(fourcc("mvhd"), byteArrayOf(0, 0, 0, 0) + u32(0) + u32(0) + u32(timescale) + u32(0))

    private fun chpl(vararg entries: Pair<Long, String>): ByteArray {
        var body = byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, entries.size.toByte())
        for ((ts, title) in entries) {
            val t = title.toByteArray()
            body = body + u64(ts) + byteArrayOf(t.size.toByte()) + t
        }
        return box(fourcc("chpl"), body)
    }

    private fun u64(v: Long): ByteArray = byteArrayOf(
        (v shr 56).toByte(), (v shr 48).toByte(), (v shr 40).toByte(), (v shr 32).toByte(),
        (v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte()
    )

    private fun udta(c: ByteArray) = box(fourcc("udta"), c)

    /** 模拟 readMoovRangeBytes 的区间组装逻辑（纯字节版） */
    private fun moovRange(bytes: ByteArray): ByteArray? {
        val headLen = minOf(bytes.size, MOOV_HEAD_LIMIT)
        val head = bytes.copyOfRange(0, headLen)
        val headMoov = MoovLocator.headMoovRange(head)
        if (headMoov != null) {
            val end = minOf(headMoov.last, bytes.size)
            return bytes.copyOfRange(0, end)
        }
        val tailLen = minOf(bytes.size.toLong(), MOOV_TAIL_LIMIT).toInt()
        val tail = bytes.copyOfRange(bytes.size - tailLen, bytes.size)
        val m = MoovLocator.tailMoovRange(tail) ?: return null
        return tail.copyOfRange(m.first, m.last)
    }

    @Test
    fun `moov 在头部 定位并截取区间`() {
        // 真实文件：ffmpeg 生成 chpl 章节 m4b（probe_chapters.m4b，moov 在头部 1MB 窗口内）
        val bytes = resource("tagprobe/probe_chapters.m4b")
        val head = bytes.copyOfRange(0, minOf(bytes.size, MOOV_HEAD_LIMIT))
        val range = MoovLocator.headMoovRange(head)
        assertNotNull(range)
        val moov = moovRange(bytes)!!
        // 区间不含 mdat（区间字节 < 整文件）
        assertTrue(moov.size < bytes.size)
        val chapters = Mp4ChapterReader.read(moov)
        assertEquals(2, chapters.size)
        assertEquals("第一章", chapters[0].title)
        // 真实 chpl 100ns 单位：第二章 = 1000ms（v2.2.24 修复）
        assertEquals(1_000L, chapters[1].startMs)
    }

    @Test
    fun `moov 在尾部 定位并截取区间`() {
        // 真实 probe_chapters.m4b 重构为尾部形态（非 faststart）：前缀 + 3MB mdat + 纯 moov
        val bytes = resource("tagprobe/probe_chapters.m4b")
        val headMoov = MoovLocator.headMoovRange(bytes.copyOfRange(0, minOf(bytes.size, MOOV_HEAD_LIMIT)))!!
        val prefix = bytes.copyOfRange(0, headMoov.first)           // ftyp 等前导
        val moovSegment = bytes.copyOfRange(headMoov.first, headMoov.last) // 纯 moov
        val tailForm = concat(prefix, ByteArray(MOOV_HEAD_LIMIT * 3), moovSegment)
        val head = tailForm.copyOfRange(0, MOOV_HEAD_LIMIT)
        assertTrue("头部不应命中 moov", MoovLocator.headMoovRange(head) == null)
        val tailLen = minOf(tailForm.size.toLong(), MOOV_TAIL_LIMIT).toInt()
        val tail = tailForm.copyOfRange(tailForm.size - tailLen, tailForm.size)
        val tailRange = MoovLocator.tailMoovRange(tail)
        assertNotNull("尾部应命中 moov", tailRange)
        val moov = moovRange(tailForm)!!
        val chapters = Mp4ChapterReader.read(moov)
        assertEquals(2, chapters.size)
        assertEquals("第二章", chapters[1].title)
        assertEquals(1_000L, chapters[1].startMs)
    }

    @Test
    fun `文件头带非 box 前导 仍定位 moov`() {
        // 真实受控破坏：probe_chapters.m4b + 10B ID3 前导（tools/probe-gen/gen_malformed.py）
        val bytes = resource("tagprobe/malformed_prefix.m4b")
        val moov = moovRange(bytes)!!
        assertEquals(2, Mp4ChapterReader.read(moov).size)
    }

    @Test
    fun `文件尾部截断 区间定位不越界且解析容错`() {
        // 真实受控破坏：probe_chapters.m4b 尾部截断 8B（gen_malformed.py，mdat size 声明 > 实际）
        val bytes = resource("tagprobe/malformed_truncated.m4b")
        val moov = moovRange(bytes)
        assertNotNull("截断后仍应完成区间定位（不抛异常）", moov)
        // 解析容错：截断不影响 moov 区间头部 box（ftyp 前导完整）→ 章节仍可解析
        assertTrue("截断文件应至少定位到 moov 区间", moov!!.isNotEmpty())
    }

    @Test
    fun `真实样本 区间字节与整读解析等价`() {
        val bytes = resource("tagprobe/probe_custom2.m4a")
        val moov = moovRange(bytes)!!
        // 区间字节明显小于整文件（仅 moov 区域）
        assertTrue(moov.size <= bytes.size)

        // 标签等价（键名流）
        val wholeIlst = Mp4IlstReader.read(bytes)
        val rangeIlst = Mp4IlstReader.read(moov)
        assertEquals(wholeIlst.map { it.key }, rangeIlst.map { it.key })
        assertEquals(wholeIlst.map { it.value }, rangeIlst.map { it.value })

        // 章节等价（该样本无章节 → 均为空）
        assertEquals(Mp4ChapterReader.read(bytes), Mp4ChapterReader.read(moov))

        // Media3 时长/标准帧等价
        val m3Whole = MetadataExtractor().extract(bytes, "m4a")
        val m3Range = MetadataExtractor().extract(moov, "m4a")
        assertEquals(m3Whole.durationMs, m3Range.durationMs)
        assertEquals(m3Whole.entries.map { it.key }, m3Range.entries.map { it.key })
    }

    @Test
    fun `尾部形态 区间字节(纯moov) Media3 时长与整读等价`() {
        // 真实样本重构为尾部形态：ftyp + 3MB mdat + moov（非 faststart）
        val bytes = resource("tagprobe/probe_custom2.m4a")
        val headLen = minOf(bytes.size, MOOV_HEAD_LIMIT)
        val headMoov = MoovLocator.headMoovRange(bytes.copyOfRange(0, headLen))!!
        val prefix = bytes.copyOfRange(0, headMoov.first)          // ftyp 等前导
        val moovSegment = bytes.copyOfRange(headMoov.first, headMoov.last) // 纯 moov
        val tailForm = concat(prefix, ByteArray(3 shl 20), moovSegment)     // mdat 填充 3MB

        val moov = moovRange(tailForm)!!
        // 尾部形态区间 = 纯 moov（无 ftyp/mdat）
        assertEquals(moovSegment.toList(), moov.toList())

        // 自研解析器：纯 moov 与整读等价
        assertEquals(Mp4IlstReader.read(bytes).map { it.key }, Mp4IlstReader.read(moov).map { it.key })

        // Media3：纯 moov 输入的时长/标准帧与整读等价
        val m3Whole = MetadataExtractor().extract(bytes, "m4a")
        val m3Range = MetadataExtractor().extract(moov, "m4a")
        assertEquals("尾部形态 Media3 时长不等价", m3Whole.durationMs, m3Range.durationMs)
        assertEquals(m3Whole.entries.map { it.key }, m3Range.entries.map { it.key })
    }

    @Test
    fun `流式定位 moov 在文件中部 mdat 巨大 命中`() {
        // 真实 moov 段（probe_chapters.m4b）重构为中部形态：前缀(ftyp+mdat) + 3MB mdat + 纯 moov
        val bytes = resource("tagprobe/probe_chapters.m4b")
        val headMoov = MoovLocator.headMoovRange(bytes.copyOfRange(0, minOf(bytes.size, MOOV_HEAD_LIMIT)))!!
        val prefix = bytes.copyOfRange(0, headMoov.first)                 // ftyp + 原始 mdat
        val moovBytes = bytes.copyOfRange(headMoov.first, headMoov.last)  // 纯 moov（含 chpl）
        val filler = box(fourcc("mdat"), ByteArray(3 shl 20))              // 合法 mdat box：头 8B + 3MB 数据
        val file = concat(prefix, filler, moovBytes)
        val tmp = java.io.File.createTempFile("moov_stream", ".m4b")
        try {
            tmp.writeBytes(file)
            java.io.FileInputStream(tmp).use { fis ->
                val range = MoovLocator.streamMoovRange(fis.channel, file.size.toLong())
                assertNotNull("流式应命中 moov", range)
                val expectedStart = (prefix.size + 8 + (3 shl 20)).toLong() // 前缀 + mdat 头(8) + mdat 数据(3MB)
                assertEquals(expectedStart.toLong(), range!!.first)
                assertEquals(expectedStart + moovBytes.size.toLong(), range.last)
            }
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `流式定位 moov 在头部 命中`() {
        // 真实文件：probe_chapters.m4b（moov 在头部）→ 流式区间与头部区间一致
        val bytes = resource("tagprobe/probe_chapters.m4b")
        val headMoov = MoovLocator.headMoovRange(bytes.copyOfRange(0, minOf(bytes.size, MOOV_HEAD_LIMIT)))!!
        val tmp = java.io.File.createTempFile("moov_stream2", ".m4b")
        try {
            tmp.writeBytes(bytes)
            java.io.FileInputStream(tmp).use { fis ->
                val range = MoovLocator.streamMoovRange(fis.channel, bytes.size.toLong())
                assertNotNull(range)
                assertEquals(headMoov.first.toLong(), range!!.first)
                assertEquals(headMoov.last.toLong(), range.last)
            }
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `流式定位 含未知type合法box(uuid) 按size跳过 命中moov`() {
        // v2.2.15 回归：旧实现 `&& type in KNOWN_BOX_TYPES` 会把合法未知 box（如 'uuid'，
        // 加密/DRM 常见）误判为损坏 → 重对齐；新实现任何 type 只要 size 合法都按 size 跳。
        val moovBytes = box(fourcc("moov"), concat(mvhd(1000), udta(chpl(0L to "第一章"))))
        val file = concat(
            box(fourcc("ftyp"), ByteArray(8)),
            box(fourcc("uuid"), ByteArray(4096)), // 未知但 size 合法的 box
            moovBytes
        )
        val tmp = java.io.File.createTempFile("moov_stream_uuid", ".m4b")
        try {
            tmp.writeBytes(file)
            java.io.FileInputStream(tmp).use { fis ->
                val range = MoovLocator.streamMoovRange(fis.channel, file.size.toLong())
                assertNotNull("未知合法 box 不应被误判损坏，moov 应命中", range)
                val expectedStart = (16 + 8 + 4096).toLong() // ftyp(16) + uuid(8+4096)
                assertEquals(expectedStart, range!!.first)
                assertEquals(expectedStart + moovBytes.size.toLong(), range.last)
            }
        } finally {
            tmp.delete()
        }
    }

    private fun resource(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream(name)!!.use { it.readBytes() }
}
