package com.booklistener.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/**
 * m4b 章节解析器测试（spec: m4b-audiobook-chapters）。
 * 驱动形态（真实文件优先，生成器 tools/probe-gen/gen_chapters.py）：
 *  - probe_chapters.m4b：ffmpeg 真实章节（mvhd v0 timescale=1000，第一章 0ms / 第二章 1000ms）。
 *    字节验证：ffmpeg 同时产出「章节轨（tref/chap 引用 + stts 时间点）与 chpl 并存」——
 *    时间点来自章节轨 stts（iTunes 路径），章节名在 chpl（走 v2.2.8 chpl 补标题）。
 *  - probe_plain.m4a：ffmpeg 真实无章节文件
 * 保留构造（真实工具无法产出，已注释标注）：
 *  - 完整 iTunes 章节轨的「章节轨 ilst ©nam 逐样本章节名」维度：ffmpeg 章节轨不写 ilst
 *    （章节名全在 chpl）、mutagen 1.48.1 章节只读（无写入路径）、环境无 mp4box/GPAC；
 *    带 ilst 名的完整形态场景保留字节级构造验证（时间维度已被真实文件覆盖）。
 *  - 无 mvhd / 畸形短字节：真实文件必有 mvhd、工具不产出损坏文件（畸形由 gen_malformed.py 受控破坏）。
 */
class Mp4ChapterReaderTest {

    // ---- 构造 helpers（大端） ----
    private fun fourcc(s: String): Int =
        (s[0].code shl 24) or (s[1].code shl 16) or (s[2].code shl 8) or s[3].code

    private fun box(type: Int, payload: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + payload.size).putInt(8 + payload.size).putInt(type).put(payload).array()

    private fun u32(v: Int): ByteArray = ByteBuffer.allocate(4).putInt(v).array()
    private fun u64(v: Long): ByteArray = ByteBuffer.allocate(8).putLong(v).array()
    private fun u8(v: Int): ByteArray = byteArrayOf(v.toByte())
    private fun text(s: String): ByteArray = s.toByteArray(Charsets.UTF_8)

    private fun concat(vararg parts: ByteArray): ByteArray {
        var total = 0
        for (p in parts) total += p.size
        val out = ByteArray(total)
        var off = 0
        for (p in parts) {
            p.copyInto(out, off)
            off += p.size
        }
        return out
    }

    /** mvhd（v0）：timescale 在 payload offset 12 */
    private fun mvhd(timescale: Int): ByteArray =
        box(fourcc("mvhd"), concat(u8(0), u8(0), u8(0), u8(0), u32(0), u32(0), u32(timescale), u32(0)))

    /** tkhd（v0）：track_ID 在 payload offset 8 */
    private fun tkhd(trackId: Int): ByteArray =
        box(fourcc("tkhd"), concat(u8(0), u8(0), u8(0), u8(0), u32(0), u32(0), u32(trackId), u32(0), u32(0)))

    /** mdhd（v0）：timescale 在 payload offset 12 */
    private fun mdhd(timescale: Int): ByteArray =
        box(fourcc("mdhd"), concat(u8(0), u8(0), u8(0), u8(0), u32(0), u32(0), u32(timescale), u32(0)))

    /** stts：entries = [(sampleCount, delta)]，样本时间从 0 累积 */
    private fun stts(vararg entries: Pair<Int, Int>): ByteArray {
        val payload = concat(u8(0), u8(0), u8(0), u8(0), u32(entries.size))
        var body = payload
        for ((count, delta) in entries) body = concat(body, u32(count), u32(delta))
        return box(fourcc("stts"), body)
    }

    private fun mdia(children: ByteArray): ByteArray = box(fourcc("mdia"), children)
    private fun minf(children: ByteArray): ByteArray = box(fourcc("minf"), children)
    private fun stbl(children: ByteArray): ByteArray = box(fourcc("stbl"), children)
    private fun udta(children: ByteArray): ByteArray = box(fourcc("udta"), children)

    /** trak → tref → chap（track_ID 数组） */
    private fun chapRef(trackId: Int): ByteArray =
        box(fourcc("tref"), box(fourcc("chap"), u32(trackId)))

    /** 文本原子：typeFlags=1 的 data 子原子 */
    private fun textAtom(type: String, value: String): ByteArray =
        box(fourcc(type), box(fourcc("data"), concat(u32(1), u32(0), text(value))))

    private fun ilst(children: ByteArray): ByteArray =
        box(fourcc("meta"), concat(u8(0), u8(0), u8(0), u8(0), box(fourcc("ilst"), children)))

    // ---- chpl ----

    /** chpl：payload = version(1) flags(3) unknown(4) count(1) + entries{startTime(8) len(1) title} */
    private fun chpl(vararg entries: Pair<Long, String>): ByteArray {
        var body = concat(u8(0), u8(0), u8(0), u8(0), u32(0), u8(entries.size))
        for ((ts, title) in entries) {
            body = concat(body, u64(ts), u8(title.toByteArray(Charsets.UTF_8).size), text(title))
        }
        return box(fourcc("chpl"), body)
    }

    @Test
    fun `chpl 解析并按 100ns 固定单位换算毫秒`() {
        // 真实文件：ffmpeg 生成 chpl（v2.2.24 修正：chpl 时间戳固定 100ns 单位，
        // 1000ms 章节写 10_000_000；mutagen 独立读 1.0s 交叉验证）
        val chapters = ChplChapterReader.read(resource("tagprobe/probe_chapters.m4b"))
        assertEquals(2, chapters.size)
        assertEquals(0L, chapters[0].startMs)
        assertEquals("第一章", chapters[0].title)
        assertEquals(1_000L, chapters[1].startMs)
        assertEquals("第二章", chapters[1].title)
    }

    @Test
    fun `chpl 无 mvhd 时按 100ns 固定单位换算`() {
        // 保留构造：真实文件必有 mvhd（ffmpeg/mutagen 均不产出无 mvhd 文件）；
        // chpl 时间戳固定 100ns 单位（与 mvhd 无关）：100_000_000 = 10 000ms
        val bytes = concat(box(fourcc("moov"), udta(chpl(0L to "A", 100_000_000L to "B"))))
        val chapters = ChplChapterReader.read(bytes)
        assertEquals(2, chapters.size)
        assertEquals(10_000L, chapters[1].startMs)
    }

    // ---- iTunes 章节表 ----

    private fun itunesBook(
        chapTrackId: Int,
        sttsEntries: Array<Pair<Int, Int>>,
        names: List<String> = emptyList()
    ): ByteArray {
        val mainTrak = box(fourcc("trak"), concat(tkhd(1), chapRef(chapTrackId)))
        val nameAtoms = names.mapIndexed { i, n -> textAtom("©nam", n) }
        val nameIlst = if (nameAtoms.isEmpty()) ByteArray(0) else ilst(concat(*nameAtoms.toTypedArray()))
        val chapterTrak = box(
            fourcc("trak"),
            concat(
                tkhd(chapTrackId),
                mdia(concat(mdhd(1000), minf(stbl(stts(*sttsEntries))))),
                if (nameIlst.isEmpty()) ByteArray(0) else udta(nameIlst)
            )
        )
        return concat(box(fourcc("moov"), concat(mvhd(1000), mainTrak, chapterTrak)))
    }

    @Test
    fun `iTunes 章节表优先解析 stts 时间戳与 ilst 名`() {
        // 保留构造：iTunes 章节轨（tref/chap + stts + ilst 名）真实生态仅 Apple 工具产出，
        // mutagen 1.48.1 章节只读、ffmpeg 仅 chpl、环境无 mp4box —— 见类注释。
        // stts delta = 样本时长；章节开始 = 累计时长（样本0 开始 0，样本1 开始 3600000）
        val bytes = itunesBook(
            chapTrackId = 2,
            sttsEntries = arrayOf(1 to 3_600_000, 1 to 3_600_000),
            names = listOf("第一章", "第二章")
        )
        val chapters = Mp4ChapterReader.read(bytes)
        assertEquals(2, chapters.size)
        assertEquals(0L, chapters[0].startMs)
        assertEquals("第一章", chapters[0].title)
        assertEquals(3_600_000L, chapters[1].startMs)
        assertEquals("第二章", chapters[1].title)
    }

    @Test
    fun `iTunes 优先于 chpl（两者并存取 iTunes）`() {
        // 保留构造：iTunes 章节轨无法真实生成（见类注释），仅 chpl 结构可用真实文件覆盖
        val itunes = itunesBook(2, arrayOf(1 to 1_000, 1 to 1_000), names = listOf("IT1", "IT2"))
        val chplBytes = udta(chpl(0L to "CH1", 500L to "CH2"))
        // 手工拼：iTunes 完整 moov payload + 另挂 chpl（iTunes 分支应命中，chpl 被忽略）
        val itunesWithChpl = concat(
            box(
                fourcc("moov"),
                concat(mvhd(1000), chplBytes, dropMoov(itunes))
            )
        )
        val chapters = Mp4ChapterReader.read(itunesWithChpl)
        assertEquals(2, chapters.size)
        assertEquals("IT1", chapters[0].title)
        assertEquals("IT2", chapters[1].title)
    }

    /** 从完整 moov box 中去掉外层 moov 头（取 payload） */
    private fun dropMoov(full: ByteArray): ByteArray =
        full.copyOfRange(8, full.size)

    private fun resource(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream(name)!!.use { it.readBytes() }

    @Test
    fun `无 tref chap 时回退 chpl`() {
        // 真实文件：probe_chapters.m4b（ffmpeg chpl，无 tref）→ 回退 chpl 解析
        val chapters = Mp4ChapterReader.read(resource("tagprobe/probe_chapters.m4b"))
        assertEquals(2, chapters.size)
        assertEquals("第一章", chapters[0].title)
        assertEquals(1_000L, chapters[1].startMs)
    }

    @Test
    fun `iTunes 章节名缺失时标题为空（调用方兜底）`() {
        // 保留构造：iTunes 章节轨无法真实生成（见类注释）
        val bytes = itunesBook(2, arrayOf(1 to 1_000, 1 to 1_000))
        val chapters = Mp4ChapterReader.read(bytes)
        assertEquals(2, chapters.size)
        assertEquals("", chapters[0].title)
        assertEquals(1_000L, chapters[1].startMs)
    }

    @Test
    fun `无章节标记返回空列表`() {
        // 真实文件：probe_plain.m4a（ffmpeg 真实，无 chpl/tref）
        assertTrue(Mp4ChapterReader.read(resource("tagprobe/probe_plain.m4a")).isEmpty())
        assertTrue(ChplChapterReader.read(resource("tagprobe/probe_plain.m4a")).isEmpty())
    }

    @Test
    fun `畸形字节返回空列表不抛`() {
        // 纯容错输入：真实工具不产出损坏文件（对应受控破坏由 gen_malformed.py 承担）
        assertTrue(Mp4ChapterReader.read(ByteArray(0)).isEmpty())
        assertTrue(Mp4ChapterReader.read(byteArrayOf(1, 2, 3)).isEmpty())
        assertTrue(ChplChapterReader.read(ByteArray(0)).isEmpty())
    }

    @Test
    fun `文件头带非 box 前导 仍解析章节`() {
        // ID3 风格前导：size 字段巨大越界，旧逻辑整体放弃，v2.2.4 逐字节重对齐
        val junkPrefix = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 0x04,
            0, 0, 0, 0, 9, 9
        )
        val bytes = junkPrefix + concat(
            // chpl 时间戳 100ns 单位（v2.2.24）：3_600_000ms = 36_000_000_000
            box(fourcc("moov"), concat(mvhd(1000), udta(chpl(0L to "第一章", 36_000_000_000L to "第二章"))))
        )
        val chapters = Mp4ChapterReader.read(bytes)
        assertEquals(2, chapters.size)
        assertEquals("第一章", chapters[0].title)
        assertEquals(3_600_000L, chapters[1].startMs)
    }

    // ---- v2.2.8：iTunes 标题全空回退 chpl 补标题 ----

    @Test
    fun `iTunes 时间点成功但标题全空 chpl 按序补标题`() {
        // 保留构造：iTunes 章节轨无法真实生成（见类注释）；chpl 部分可用真实文件覆盖（场景「无 tref 回退」）
        // iTunes 章节轨（tref/chap + stts 时间点，无 ilst 名）+ chpl（同数量，带标题）
        val mainTrak = box(fourcc("trak"), concat(tkhd(1), chapRef(2)))
        val chapterTrak = box(
            fourcc("trak"),
            concat(
                tkhd(2),
                mdia(concat(mdhd(1000), minf(stbl(stts(1 to 3_600_000, 1 to 3_600_000)))))
            )
        )
        val bytes = concat(
            box(
                fourcc("moov"),
                concat(
                    mvhd(1000),
                    mainTrak,
                    chapterTrak,
                    udta(chpl(0L to "第一章", 3_600_000L to "第二章"))
                )
            )
        )
        val chapters = Mp4ChapterReader.read(bytes)
        assertEquals(2, chapters.size)
        assertEquals(0L, chapters[0].startMs)
        assertEquals("第一章", chapters[0].title) // chpl 补的标题
        assertEquals(3_600_000L, chapters[1].startMs)
        assertEquals("第二章", chapters[1].title)
    }

    @Test
    fun `iTunes 标题全空且 chpl 数量不一致 保留 iTunes 时间点不强补`() {
        // 保留构造：iTunes 章节轨无法真实生成（见类注释）
        val mainTrak = box(fourcc("trak"), concat(tkhd(1), chapRef(2)))
        val chapterTrak = box(
            fourcc("trak"),
            concat(
                tkhd(2),
                mdia(concat(mdhd(1000), minf(stbl(stts(1 to 3_600_000, 1 to 3_600_000, 1 to 3_600_000)))))
            )
        )
        val bytes = concat(
            box(
                fourcc("moov"),
                concat(
                    mvhd(1000),
                    mainTrak,
                    chapterTrak,
                    udta(chpl(0L to "第一章", 3_600_000L to "第二章"))
                )
            )
        )
        val chapters = Mp4ChapterReader.read(bytes)
        assertEquals(3, chapters.size) // iTunes 3 章时间点
        assertTrue(chapters.all { it.title.isEmpty() }) // 数量不一致不强补
    }
}
