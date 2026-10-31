package com.booklistener.booklistener.core

import com.booklistener.core.Mp4IlstReader
import com.booklistener.core.TagFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自研 MP4 ilst 解析器测试（spec: tag-fields-full）。
 * 资源（全部 mutagen 真实写入的标准结构，生成器 tools/probe-gen/gen_mp4_tags.py）：
 * tagprobe/probe_custom2.m4a（© 标准原子 + ©ser/©sno/stik 扩展原子）；
 * tagprobe/probe_cover_jpeg.m4a / probe_cover_png.m4a / probe_cover_none.m4a（covr 真实封面）。
 */
class Mp4IlstReaderTest {

    @Test
    fun `probe_custom2 解析出标准与扩展原子原始键名`() {
        val bytes = resource("tagprobe/probe_custom2.m4a")
        val entries = Mp4IlstReader.read(bytes)

        assertTrue("ilst 未解析出任何条目", entries.isNotEmpty())
        assertEntry(entries, "\u00A9ser", "哈利·波特系列")
        assertEntry(entries, "\u00A9sno", "1")
        assertEntry(entries, "stik", "2")
        // 二进制原子解析为 "n/total"
        assertEntry(entries, "trkn", "1/17")
        assertEntry(entries, "disk", "1/7")
        // 标准文本原子
        assertEntry(entries, "\u00A9nam", "大难不死的男孩")
        assertEntry(entries, "\u00A9ART", "朗读者甲")
        assertEntry(entries, "\u00A9alb", "哈利·波特与魔法石")
        assertEntry(entries, "aART", "J.K. Rowling")
        assertEntry(entries, "\u00A9gen", "Audiobook")
    }

    @Test
    fun `结构化提取 从 ilst 键值流聚合出系列与媒体类型`() {
        val entries = Mp4IlstReader.read(resource("tagprobe/probe_custom2.m4a"))
        assertEquals("哈利·波特系列", TagFields.series(entries))
        assertEquals("1", TagFields.seriesNumber(entries))
        // stik=2 → Audiobook（文档 §3：2=有声书）
        assertEquals("Audiobook", TagFields.mediaType(entries))
        assertEquals(1, TagFields.track(entries))
        assertEquals(1, TagFields.disc(entries))
        assertEquals("大难不死的男孩", TagFields.title(entries))
        assertEquals("J.K. Rowling", TagFields.albumArtist(entries))
    }

    @Test
    fun `非 mp4 内容 返回空列表不抛异常`() {
        val junk = ByteArray(4096) { it.toByte() }
        assertTrue(Mp4IlstReader.read(junk).isEmpty())
        assertTrue(Mp4IlstReader.read(ByteArray(0)).isEmpty())
    }

    @Test
    fun `文件头带非 box 前导 仍解析 ilst`() {
        // ID3 风格前导：size 字段巨大越界，旧逻辑整体放弃，v2.2.4 逐字节重对齐
        val junkPrefix = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 0x04,
            0, 0, 0, 0, 1, 2, 3, 4
        )
        val bytes = junkPrefix + resource("tagprobe/probe_custom2.m4a")
        val entries = Mp4IlstReader.read(bytes)
        assertEntry(entries, "\u00A9ser", "哈利·波特系列")
        assertEntry(entries, "\u00A9nam", "大难不死的男孩")
        assertEntry(entries, "\u00A9alb", "哈利·波特与魔法石")
    }

    private fun resource(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream(name)!!.use { it.readBytes() }

    // ---- v2.2.8：自研 covr 字节提取（真实文件驱动，生成器 gen_mp4_tags.py）----

    @Test
    fun `readCover 提取 jpeg covr 字节与 mime`() {
        val cover = Mp4IlstReader.readCover(resource("tagprobe/probe_cover_jpeg.m4a"))
        assertTrue("应提取出封面", cover != null)
        assertEquals("image/jpeg", cover!!.mime)
        // jpeg 魔数 FF D8 FF + 非空
        assertTrue(cover.bytes.size > 0)
        assertTrue(cover.bytes[0] == 0xFF.toByte() && cover.bytes[1] == 0xD8.toByte() && cover.bytes[2] == 0xFF.toByte())
    }

    @Test
    fun `readCover 提取 png covr 与文本原子并存`() {
        val bytes = resource("tagprobe/probe_cover_png.m4a")
        val cover = Mp4IlstReader.readCover(bytes)
        assertTrue(cover != null)
        assertEquals("image/png", cover!!.mime)
        // png 魔数 89 50 4E 47 + 非空
        assertTrue(cover.bytes.size > 0)
        assertTrue(cover.bytes[0] == 0x89.toByte() && cover.bytes[1] == 0x50.toByte() &&
            cover.bytes[2] == 0x4E.toByte() && cover.bytes[3] == 0x47.toByte())
        // 文本原子不受影响（mutagen 同文件写入 ©nam）
        val entries = Mp4IlstReader.read(bytes)
        assertEntry(entries, "\u00A9nam", "封面标题")
    }

    @Test
    fun `readCover 无 covr 返回 null`() {
        assertEquals(null, Mp4IlstReader.readCover(resource("tagprobe/probe_cover_none.m4a")))
    }

    private fun assertEntry(entries: List<com.booklistener.core.TagEntry>, key: String, value: String) {
        val hit = entries.firstOrNull { it.key == key }
        assertTrue("缺少键 $key（实际键：" + entries.map { it.key } + "）", hit != null)
        assertEquals("键 $key 值不匹配", value, hit!!.value)
    }
}
