package com.booklistener.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/**
 * m4b 章节解析器测试（spec: m4b-audiobook-chapters）。
 * 驱动形态（真实文件优先，生成器 tools/probe-gen/gen_chapters.py）：
 *  - probe_chapters.m4b：ffmpeg 真实章节（mvhd v0 timescale=1000，第一章 0ms / 第二章 1000ms）。
 *    字节验证（v2.2.25）：ffmpeg 真实产出**双份章节数据**——主轨 tref/chap 引用章节轨
 *    （trak#2）+ chpl 并存；章节轨 stbl 有真实样本（stsz sample_size=23/count=2、stco
 *    chunk_offset=1790），样本内容 = 16-bit 长度前缀 9 + UTF-8「第一章」/「第二章」
 *    （Apple TN2174 标准形态）。ffprobe 的 chapter title 来自该 text sample（改样本→title
 *    跟随变，改 chpl→title 不变，对照实验已验证）。
 *  - probe_plain.m4a：ffmpeg 真实无章节文件
 * 保留构造（真实工具无法产出，已注释标注）：
 *  - 章节轨 ilst ©nam 逐样本章节名（text sample 之外的兜底路径）：真实生态（ffmpeg/iTunes/
 *    Apple 工具）无此结构（章节名在 text sample），mutagen 1.48.1 章节只读（无写入路径）、
 *    环境无 mp4box/GPAC——该兜底分支保留字节级构造验证。
 *  - chpl-only（无章节轨）：ffmpeg `-map_chapters` 总是双写（章节轨 + chpl），真实文件无
 *    纯 chpl 形态；纯 chpl 回退用构造覆盖。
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

    // ---- v2.2.25：章节名来源 = 章节轨 text sample（TN2174）优先 ----

    @Test
    fun `真实文件 章节轨 text sample 读取章节名`() {
        // probe_chapters.m4b（ffmpeg Lavf58.76.100）：主轨 tref/chap → 章节轨 track 2；
        // 章节轨 stbl = stsd(text) + stts(2 样本) + stsc + stsz(sample_size=23,count=2) + stco(1790)，
        // 样本 = 00 09 + UTF-8「第一章」/「第二章」（TN2174 标准形态）
        val chapters = Mp4ChapterReader.read(resource("tagprobe/probe_chapters.m4b"))
        assertEquals(2, chapters.size)
        assertEquals(0L, chapters[0].startMs)
        assertEquals("第一章", chapters[0].title)
        assertEquals(1_000L, chapters[1].startMs)
        assertEquals("第二章", chapters[1].title)
    }

    @Test
    fun `真实文件 text sample 优先于 chpl（篡改 chpl 标题不影响结果）`() {
        // 决定性对照：把真实文件内第一处「第一章」（= chpl 标题，文件顺序上位于 mdat 样本之前）
        // 替换为等长 ASCII 标记；若实现读 chpl 会得到该标记，读 text sample 仍得「第一章」。
        val raw = resource("tagprobe/probe_chapters.m4b")
        val needle = "第一章".toByteArray(Charsets.UTF_8)
        val marker = "CH1_CHPL!".toByteArray(Charsets.US_ASCII) // 9B，与 needle 等长
        val firstHit = indexOf(raw, needle)
        assertTrue("探针应含 chpl 标题字节", firstHit >= 0)
        val tampered = raw.copyOf()
        marker.copyInto(tampered, firstHit) // 等长替换，box 结构/长度不变
        val chapters = Mp4ChapterReader.read(tampered)
        assertEquals(2, chapters.size)
        assertEquals("第一章", chapters[0].title) // 来自 text sample，非被篡改的 chpl
        assertEquals(1_000L, chapters[1].startMs)
    }

    private fun indexOf(hay: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty()) return 0
        outer@ for (i in 0..hay.size - needle.size) {
            for (j in needle.indices) if (hay[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }

    @Test
    fun `text sample 多 chunk 变长样本按 stsc 映射与 stts 时间点解析`() {
        // 构造（真实文件驱动不了多 chunk/变长：ffmpeg 探针两章同长且单 chunk）：
        // stsz sample_size=0 + 逐样本大小数组；stsc (chunk1→1 样本, chunk2→2 样本)；
        // 3 章名长度不同（覆盖变长偏移累加）；同时挂 ilst 名验证 text sample 优先。
        val samples = listOf(textSample("一章"), textSample("第二章名"), textSample("第三个章节名"),
            textSample("尾随字节", trailing = ByteArray(4) { 0x7F.toByte() })
        )
        // 用 4 个样本、chunk1=[0] chunk2=[1,2,3]；chapterTrakWithSamples 只取前 3 个名
        val chunkGroups = listOf(listOf(0), listOf(1, 2, 3))
        val chapterTrak: (IntArray) -> ByteArray = { offsets ->
            chapterTrakWithSamples(
                chapTrackId = 2,
                sttsEntries = arrayOf(1 to 1_000, 3 to 1_000),
                samples = samples,
                chunkGroups = chunkGroups,
                chunkOffsets = offsets.toList(),
                names = listOf("ILST1", "ILST2", "ILST3", "ILST4")
            )
        }
        val bytes = mp4WithSamples(
            buildMoov = { offsets ->
                val mainTrak = box(fourcc("trak"), concat(tkhd(1), chapRef(2)))
                box(fourcc("moov"), concat(mvhd(1000), mainTrak, chapterTrak(offsets)))
            },
            samples = samples,
            chunkGroups = chunkGroups
        )
        val chapters = Mp4ChapterReader.read(bytes)
        assertEquals(4, chapters.size)
        assertEquals(0L, chapters[0].startMs)
        assertEquals("一章", chapters[0].title) // text sample（非 ILST1）
        assertEquals(1_000L, chapters[1].startMs)
        assertEquals("第二章名", chapters[1].title)
        assertEquals(2_000L, chapters[2].startMs)
        assertEquals("第三个章节名", chapters[2].title)
        assertEquals(3_000L, chapters[3].startMs)
        assertEquals("尾随字节", chapters[3].title) // 16-bit 长度外的尾部字节被忽略
    }



    /** stsz：固定 sample_size（0 表示变长 + 逐样本大小数组） */
    private fun stszFmt(sampleSize: Int, count: Int, sizes: IntArray = IntArray(0)): ByteArray {
        val head = concat(u8(0), u8(0), u8(0), u8(0), u32(sampleSize), u32(count))
        val body = if (sampleSize == 0) concat(head, *sizes.map { u32(it) }.toTypedArray()) else head
        return box(fourcc("stsz"), body)
    }

    /** stsc：entries = [(first_chunk, samples_per_chunk, desc_idx)] */
    private fun stsc(vararg entries: Triple<Int, Int, Int>): ByteArray {
        val head = concat(u8(0), u8(0), u8(0), u8(0), u32(entries.size))
        var body = head
        for ((first, per, desc) in entries) body = concat(body, u32(first), u32(per), u32(desc))
        return box(fourcc("stsc"), body)
    }

    /** stco：chunk 文件偏移数组 */
    private fun stco(offsets: List<Int>): ByteArray {
        val head = concat(u8(0), u8(0), u8(0), u8(0), u32(offsets.size))
        var body = head
        for (o in offsets) body = concat(body, u32(o))
        return box(fourcc("stco"), body)
    }

    /** TN2174 章节样本文本：16-bit 无符号长度前缀 + UTF-8（多余尾部数据可忽略） */
    private fun textSample(s: String, trailing: ByteArray = ByteArray(0)): ByteArray {
        val b = s.toByteArray(Charsets.UTF_8)
        return concat(u8(b.size shr 8), u8(b.size and 0xFF), b, trailing)
    }

    /** 章节轨（带真实 text sample 数据 + 可选 ilst 兜底原子） */
    private fun chapterTrakWithSamples(
        chapTrackId: Int,
        sttsEntries: Array<Pair<Int, Int>>,
        samples: List<ByteArray>,
        chunkGroups: List<List<Int>>, // 每 chunk 的样本下标
        chunkOffsets: List<Int>,
        names: List<String> = emptyList()
    ): ByteArray {
        val sizes = IntArray(samples.size) { samples[it].size }
        val stscEntries = chunkGroups.mapIndexed { i, g -> Triple(i + 1, g.size, 1) }.toTypedArray()
        val stblBody = concat(
            stts(*sttsEntries),
            stszFmt(0, samples.size, sizes),
            stsc(*stscEntries),
            stco(chunkOffsets)
        )
        val nameAtoms = names.map { textAtom("©nam", it) }
        val trailingIlst = if (nameAtoms.isEmpty()) ByteArray(0) else udta(ilst(concat(*nameAtoms.toTypedArray())))
        return box(
            fourcc("trak"),
            concat(
                tkhd(chapTrackId),
                mdia(concat(mdhd(1000), minf(stbl(stblBody)))),
                trailingIlst
            )
        )
    }

    /** 构造完整文件：moov（stco 偏移依赖 moov 自身长度 → 两遍构造）+ mdat（样本数据） */
    private fun mp4WithSamples(
        buildMoov: (IntArray) -> ByteArray,
        samples: List<ByteArray>,
        chunkGroups: List<List<Int>>
    ): ByteArray {
        val sizes = IntArray(samples.size) { samples[it].size }
        val placeholder = buildMoov(IntArray(chunkGroups.size) { 0 })
        val mdatPayloadStart = placeholder.size + 8 // mdat 8B 头
        val offsets = IntArray(chunkGroups.size)
        var pos = mdatPayloadStart
        for ((ci, g) in chunkGroups.withIndex()) {
            offsets[ci] = pos
            for (si in g) pos += sizes[si]
        }
        val moov = buildMoov(offsets)
        return concat(moov, box(fourcc("mdat"), concat(*samples.toTypedArray())))
    }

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
    fun `text sample 缺失时回退章节轨 ilst 名（非标兜底形态）`() {
        // 保留构造：真实生态（ffmpeg/iTunes/Apple）章节名在 text sample，无 ilst 形态；
        // 该分支仅为存量非标文件兜底——章节轨无 stbl 样本表（无 stsz/stco/stsc）→ 走 ilst。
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
    fun `ilst 兜底名优先于 chpl`() {
        // 保留构造：章节轨无 text sample（真实生态必有样本名）→ 走 ilst 兜底；
        // 同时并存 chpl，验证 ilst 兜底名胜出（chpl 仅在章节轨名全空时补标题）。
        val itunes = itunesBook(2, arrayOf(1 to 1_000, 1 to 1_000), names = listOf("IT1", "IT2"))
        val chplBytes = udta(chpl(0L to "CH1", 500L to "CH2"))
        // 手工拼：章节轨 moov payload + 另挂 chpl（章节轨名优先，chpl 被忽略）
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
    fun `无章节轨时回退 chpl`() {
        // 保留构造：ffmpeg `-map_chapters` 总是双写（章节轨 text sample + chpl 并存），
        // 真实文件无「纯 chpl」形态；纯 chpl 回退用构造覆盖（moov + mvhd + udta/chpl，无 trak）。
        // 真实文件的双写形态见「真实文件 章节轨 text sample 读取章节名 / text sample 优先于 chpl」。
        val bytes = concat(box(fourcc("moov"), concat(mvhd(1000), udta(chpl(0L to "第一章", 10_000_000L to "第二章")))))
        val chapters = Mp4ChapterReader.read(bytes)
        assertEquals(2, chapters.size)
        assertEquals("第一章", chapters[0].title)
        assertEquals(1_000L, chapters[1].startMs)
    }

    @Test
    fun `章节轨无任何名时标题为空（调用方兜底）`() {
        // 保留构造：章节轨无 text sample 样本、无 ilst（真实生态必有 text sample 名）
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
    fun `章节轨名全空时 chpl 按序补标题`() {
        // 保留构造：章节轨无 text sample 样本、无 ilst（真实生态必有 text sample 名）
        // 章节轨（tref/chap + stts 时间点，无样本名）+ chpl（同数量，带标题）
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
    fun `章节轨名全空且 chpl 数量不一致 保留章节轨时间点不强补`() {
        // 保留构造：章节轨无样本名（真实生态必有 text sample 名）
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
