package com.booklistener.core

/** m4b 章节（起始毫秒 + 标题；标题可能为空，由调用方兜底「第 N 章」） */
data class Chapter(val startMs: Long, val title: String)

/**
 * m4b 章节解析器（spec: m4b-audiobook-chapters，v2.2.4；v2.2.25 章节名来源修正）。
 *
 * iTunes 章节表优先（moov 内主轨 tref/chap 引用 → 章节轨 stbl 样本时间戳 = 章节起点）。
 * 章节名来源（v2.2.25 修正）：**章节轨 text sample 优先**——Apple TN2174 章节标记轨标准形态，
 * 每样本 = 16-bit 长度前缀 + UTF-8/UTF-16 文本（ffmpeg / iTunes / Apple 工具真实产出，
 * probe_chapters.m4b 字节验证）；text sample 无样本 → 回退章节轨 ilst 文本原子（非标自研
 * 假设形态，真实生态无此结构，仅存量构造探针覆盖）。
 * 章节轨名全空 → chpl 补标题（v2.2.8）；chpl 原子兜底（moov/udta/chpl，时间戳固定 100ns 单位，
 * 与 mvhd 无关，v2.2.24 修正）。两者都无 → 空列表（调用方退化普通音频）。
 *
 * 纯 box 结构遍历，解析失败返回空列表（不抛、不影响扫描）。
 */
object Mp4ChapterReader {

    private const val MOOV = 0x6D6F6F76 // 'moov'
    private const val UDTA = 0x75647461 // 'udta'
    private const val META = 0x6D657461 // 'meta'
    private const val ILST = 0x696C7374 // 'ilst'
    private const val DATA = 0x64617461 // 'data'
    private const val TRAK = 0x7472616B // 'trak'
    private const val TKHD = 0x746B6864 // 'tkhd'
    private const val TREF = 0x74726566 // 'tref'
    private const val CHAP = 0x63686170 // 'chap'
    private const val MDIA = 0x6D646961 // 'mdia'
    private const val MDHD = 0x6D646864 // 'mdhd'
    private const val MINF = 0x6D696E66 // 'minf'
    private const val STBL = 0x7374626C // 'stbl'
    private const val STTS = 0x73747473 // 'stts'
    private const val STSZ = 0x7374737A // 'stsz'
    private const val STSC = 0x73747363 // 'stsc'
    private const val STCO = 0x7374636F // 'stco'
    private const val CO64 = 0x636F3634 // 'co64'
    private const val MAX_SAMPLES = 100_000 // 章节轨样本数上限（防御畸形文件，章节量级百级）
    private const val MAX_CHUNKS = 100_000 // chunk 数上限（防御畸形文件）

    /** iTunes 章节表优先，chpl 兜底；无章节 → 空列表 */
    fun read(bytes: ByteArray): List<Chapter> = runCatching {
        val itunes = readITunesChapters(bytes)
        if (itunes.isNotEmpty() && itunes.any { it.title.isNotBlank() }) return itunes
        // v2.2.8：iTunes 时间点成功但标题全空（常见：章节轨无 ilst 名）→ chpl 补标题。
        // chpl 章节数与 iTunes 一致 → 按序覆盖标题（时间点以 iTunes 为准）；数量不一致
        // 说明时间轴不同（章节轨/电影 timescale 差异），不强补，标题空走「第 N 章」兜底。
        val chpl = ChplChapterReader.read(bytes)
        when {
            itunes.isEmpty() -> chpl
            chpl.isEmpty() -> itunes
            chpl.size == itunes.size -> itunes.mapIndexed { i, c -> c.copy(title = chpl[i].title) }
            else -> itunes
        }
    }.getOrElse { emptyList() }

    private fun readITunesChapters(bytes: ByteArray): List<Chapter> {
        val buf = Mp4BoxReader(bytes)
        val moov = findBoxChain(buf, buf.wholeRange(), MOOV) ?: return emptyList()
        val traks = enumerateBoxes(buf, moov, TRAK)
        if (traks.isEmpty()) return emptyList()

        val trakById = HashMap<Int, IntRange>()
        for (t in traks) {
            val id = readTrackId(buf, t) ?: continue
            trakById[id] = t
        }

        // 主轨 tref → chap → 章节轨 track_ID（取首个含 chap 引用的主轨）
        var chapterTrackId: Int? = null
        for (t in traks) {
            val ref = readChapRef(buf, t) ?: continue
            chapterTrackId = ref
            break
        }
        if (chapterTrackId == null) return emptyList()

        val chapterTrak = trakById[chapterTrackId] ?: return emptyList()
        val timescale = readMdhdTimescale(buf, chapterTrak) ?: return emptyList()
        val starts = readSttsSampleStarts(buf, chapterTrak) ?: return emptyList()
        if (starts.isEmpty()) return emptyList()

        // 章节名（v2.2.25）：章节轨 text sample 优先（Apple TN2174 章节标记轨标准形态，
        // ffmpeg / iTunes / Apple 工具真实产出，probe_chapters.m4b 字节验证）；
        // 无样本名 → 回退 ilst 文本原子（非标自研假设形态，真实生态无此结构，仅存量构造探针）。
        // 仍空 → 调用方走 chpl 补标题（v2.2.8）/「第 N 章」兜底。
        val names = readTrackTextSamples(buf, chapterTrak).ifEmpty { readTrackIlstTexts(buf, chapterTrak) }
        return starts.mapIndexed { i, ts ->
            Chapter(startMs = ts * 1000 / timescale, title = names.getOrNull(i) ?: "")
        }
    }

    /** tkhd.track_ID（v0/v1 通用） */
    private fun readTrackId(buf: Mp4BoxReader, trak: IntRange): Int? {
        val tkhd = findBoxChain(buf, trak, TKHD) ?: return null
        val boxStart = tkhd.first - 8 // findBoxChain 返回子 box 起始（= box 头后），头固定 8B
        val version = buf.u8(boxStart + 8)
        val idOffset = if (version == 1) boxStart + 28 else boxStart + 20
        return if (idOffset + 4 <= buf.size) buf.u32(idOffset) else null
    }

    /** trak → tref → chap 的第一个 track_ID */
    private fun readChapRef(buf: Mp4BoxReader, trak: IntRange): Int? {
        val tref = findBoxChain(buf, trak, TREF) ?: return null
        for (r in enumerateRaw(buf, tref, CHAP)) {
            // chap payload：track_ID 数组（4B each）
            if (r.first + 4 <= r.last) return buf.u32(r.first)
        }
        return null
    }

    /** mdia → mdhd.timescale（v0/v1 通用） */
    private fun readMdhdTimescale(buf: Mp4BoxReader, trak: IntRange): Long? {
        val mdhd = findBoxChain(buf, trak, MDIA, MDHD) ?: return null
        val boxStart = mdhd.first - 8
        val version = buf.u8(boxStart + 8)
        val tsOffset = if (version == 1) boxStart + 28 else boxStart + 20
        return if (tsOffset + 4 <= buf.size) buf.u32(tsOffset).toLong() and 0xFFFFFFFFL else null
    }

    /** mdia → minf → stbl → stts：每样本开始时间（track timescale 单位，ts=0 起累积） */
    private fun readSttsSampleStarts(buf: Mp4BoxReader, trak: IntRange): List<Long>? {
        val stts = findBoxChain(buf, trak, MDIA, MINF, STBL, STTS) ?: return null
        val payloadStart = stts.first
        if (payloadStart + 8 > stts.last + 1) return emptyList()
        // version(1) flags(3) entryCount(4)
        val entryCount = buf.u32(payloadStart + 4)
        val out = mutableListOf<Long>()
        var t = 0L
        var pos = payloadStart + 8
        for (i in 0 until entryCount) {
            if (pos + 8 > stts.last + 1) break
            val sampleCount = buf.u32(pos)
            val delta = buf.u32(pos + 4).toLong() and 0xFFFFFFFFL
            pos += 8
            for (s in 0 until sampleCount) {
                out += t
                t += delta
            }
        }
        return out
    }

    /**
     * 章节轨样本数据 → 章节名（Apple TN2174 Chapter Marker Sample 格式）。
     *
     * 每样本 = 16-bit 无符号长度前缀（字节数）+ Unicode 文本（UTF-8，或带 BOM 的 UTF-16；
     * 样本实际长度大于前缀声明时，多余数据忽略——TN2174 原文）。
     * 样本偏移由 stbl 三表计算：stsz（样本大小，固定值或逐样本数组）+ stco/co64（chunk 偏移）
     * + stsc（chunk 内样本数映射）。章节轨样本是真实文件中承载章节名的唯一标准位置
     * （ffmpeg `-map_chapters` 产出的就是该形态，字节验证：probe_chapters.m4b 样本 @mdat
     * = 00 09 +「第一章」UTF-8）。
     *
     * 无 stbl 表 / 无样本 / 解析异常 → 空列表（调用方回退 ilst / chpl）。
     */
    private fun readTrackTextSamples(buf: Mp4BoxReader, trak: IntRange): List<String> {
        val stbl = findBoxChain(buf, trak, MDIA, MINF, STBL) ?: return emptyList()
        val stsz = findBoxChain(buf, stbl, STSZ) ?: return emptyList()
        val stsc = findBoxChain(buf, stbl, STSC) ?: return emptyList()
        val stco = findBoxChain(buf, stbl, STCO)
        val co64 = if (stco == null) findBoxChain(buf, stbl, CO64) else null
        val isCo64 = stco == null
        val coRange = stco ?: co64 ?: return emptyList()

        // stsz：version(1)+flags(3) sample_size(4) sample_count(4) [sizes(4 each, sample_size=0 时)]
        val szPayload = stsz.first
        if (szPayload + 12 > buf.size) return emptyList()
        val fixedSize = buf.u32(szPayload + 4).toLong() and 0xFFFFFFFFL
        val sampleCount = buf.u32(szPayload + 8)
        if (sampleCount <= 0 || sampleCount > MAX_SAMPLES) return emptyList()
        val sizes = LongArray(sampleCount) { i ->
            if (fixedSize > 0) fixedSize
            else {
                val off = szPayload + 12 + i * 4
                if (off + 4 <= buf.size) buf.u32(off).toLong() and 0xFFFFFFFFL else 0L
            }
        }

        // stco/co64：version(1)+flags(3) entry_count(4) [offsets: stco 4B / co64 8B]
        val coPayload = coRange.first
        if (coPayload + 8 > buf.size) return emptyList()
        val chunkCount = buf.u32(coPayload + 4)
        if (chunkCount <= 0 || chunkCount > MAX_CHUNKS) return emptyList()
        val chunkOffsets = LongArray(chunkCount) { i ->
            if (!isCo64) {
                val off = coPayload + 8 + i * 4
                if (off + 4 <= buf.size) buf.u32(off).toLong() and 0xFFFFFFFFL else 0L
            } else {
                val off = coPayload + 8 + i * 8
                if (off + 8 <= buf.size) buf.u64(off) else 0L
            }
        }

        // stsc：version(1)+flags(3) entry_count(4) + entries{first_chunk(4) samples_per_chunk(4) desc_idx(4)}
        val scPayload = stsc.first
        if (scPayload + 8 > buf.size) return emptyList()
        val scCount = buf.u32(scPayload + 4)
        if (scCount <= 0 || scCount > MAX_CHUNKS) return emptyList()
        val scEntries = ArrayList<Pair<Int, Int>>(scCount) // (first_chunk, samples_per_chunk)
        for (i in 0 until scCount) {
            val off = scPayload + 8 + i * 12
            if (off + 8 > buf.size) break
            scEntries += buf.u32(off) to buf.u32(off + 4)
        }
        if (scEntries.isEmpty()) return emptyList()

        // 逐 chunk 分配样本 → 样本文件偏移 = chunk_offset + chunk 内累计样本大小
        val sampleOffsets = ArrayList<Long>(sampleCount)
        var sampleIdx = 0
        for (chunk in 0 until chunkCount) {
            if (sampleIdx >= sampleCount) break
            val perChunk = samplesPerChunk(scEntries, chunk + 1)
            if (perChunk <= 0) break
            var off = chunkOffsets[chunk]
            for (s in 0 until perChunk) {
                if (sampleIdx >= sampleCount) break
                sampleOffsets += off
                off += sizes[sampleIdx]
                sampleIdx++
            }
        }
        if (sampleOffsets.isEmpty()) return emptyList()

        // 读每样本的文本（16-bit 长度前缀 + Unicode）
        return sampleOffsets.map { off ->
            if (off < 0 || off + 2 > buf.size) "" else readTextSample(buf, off.toInt())
        }
    }

    /** stsc 映射：chunkNo（1-based）→ 该 chunk 样本数 */
    private fun samplesPerChunk(entries: List<Pair<Int, Int>>, chunkNo: Int): Int {
        var per = 0
        for ((first, count) in entries) {
            if (chunkNo >= first) per = count else break
        }
        return per
    }

    /** TN2174 样本文本：16-bit 长度 + UTF-8 /（BOM 时）UTF-16；多余数据忽略 */
    private fun readTextSample(buf: Mp4BoxReader, offset: Int): String {
        if (offset + 2 > buf.size) return ""
        val len = (buf.u8(offset) shl 8) or buf.u8(offset + 1)
        if (len <= 0 || offset + 2 + len > buf.size) return ""
        val raw = buf.bytes(offset + 2, len)
        if (raw.size >= 2 &&
            ((raw[0] == 0xFE.toByte() && raw[1] == 0xFF.toByte()) ||
                (raw[0] == 0xFF.toByte() && raw[1] == 0xFE.toByte()))
        ) {
            return String(raw, Charsets.UTF_16).trimEnd('\u0000')
        }
        return String(raw, Charsets.UTF_8).trimEnd('\u0000')
    }

    /** trak → udta → meta → ilst 的文本原子值（typeFlags=1，UTF-8；跳过 covr/----） */
    private fun readTrackIlstTexts(buf: Mp4BoxReader, trak: IntRange): List<String> {
        val ilst = findBoxChain(buf, trak, UDTA, META, ILST) ?: return emptyList()
        val out = mutableListOf<String>()
        var pos = ilst.first
        while (pos + 8 <= ilst.last) {
            val size = boxSize(buf, pos, ilst.last).toInt()
            val type = buf.u32(pos + 4)
            if (size < 8) break
            val boxEnd = (pos + size).coerceAtMost(ilst.last + 1)
            // 文本原子：子 data box 的 typeFlags==1
            var p = pos + 8
            while (p + 8 <= boxEnd) {
                val childSize = boxSize(buf, p, boxEnd).toInt()
                val childType = buf.u32(p + 4)
                if (childSize < 8) break
                val childEnd = (p + childSize).coerceAtMost(boxEnd)
                if (childType == DATA) {
                    val flags = buf.u32(p + 8)
                    if (flags == 1) {
                        buf.utf8(p + 16, childEnd - p - 16)?.takeIf { it.isNotBlank() }?.let { out += it }
                    }
                    break
                }
                p = childEnd
            }
            pos = boxEnd
        }
        return out
    }
}

/**
 * Nero chpl 章节原子解析（moov → udta → chpl）。
 * v2.2.24：chpl 条目 startTime 单位固定 100ns（1/10,000,000 秒，Nero/ffmpeg/mutagen 生态约定），
 * 与 mvhd movie timescale 无关——换算毫秒 = ts / 10_000（实测：ffmpeg 1000ms 章节写 10,000,000，
 * mutagen 读 1.0s，旧实现按 mvhd timescale 换算错 10000 倍）。chpl 缺失/结构异常 → 空列表。
 */
object ChplChapterReader {

    private const val MOOV = 0x6D6F6F76 // 'moov'
    private const val UDTA = 0x75647461 // 'udta'
    private const val CHPL = 0x6368706C // 'chpl'
    private const val CHPL_NS_PER_MS = 10_000L // 100ns → ms

    fun read(bytes: ByteArray): List<Chapter> = runCatching {
        val buf = Mp4BoxReader(bytes)
        val moov = findBoxChain(buf, buf.wholeRange(), MOOV) ?: return emptyList()
        val chpl = findBoxChain(buf, moov, UDTA, CHPL) ?: return emptyList()
        parseChpl(buf, chpl)
    }.getOrElse { emptyList() }

    private fun parseChpl(buf: Mp4BoxReader, range: IntRange): List<Chapter> {
        // payload：version(1) flags(3) unknown(4) count(1) + entries{startTime(8B) titleLen(1) title}
        var pos = range.first + 9
        if (pos > range.last + 1) return emptyList()
        val count = buf.u8(pos - 1)
        val out = mutableListOf<Chapter>()
        repeat(count) {
            if (pos + 9 > range.last + 1) return@repeat
            val ts = buf.u64(pos)
            pos += 8
            val len = buf.u8(pos)
            pos += 1
            val title = buf.utf8(pos, len) ?: ""
            pos += len
            out += Chapter(startMs = ts / CHPL_NS_PER_MS, title = title)
        }
        return out
    }
}

/** MP4 大端 box 读取器（全部 offset 式，不维护游标） */
internal class Mp4BoxReader(private val data: ByteArray) {
    val size: Int get() = data.size

    fun wholeRange(): IntRange = 0..data.size

    fun u8(offset: Int): Int {
        val i = offset.coerceIn(0, data.size - 1)
        return data[i].toInt() and 0xFF
    }

    fun u32(offset: Int): Int {
        val i = offset.coerceIn(0, data.size - 4)
        return ((data[i].toInt() and 0xFF) shl 24) or
            ((data[i + 1].toInt() and 0xFF) shl 16) or
            ((data[i + 2].toInt() and 0xFF) shl 8) or
            (data[i + 3].toInt() and 0xFF)
    }

    fun u64(offset: Int): Long {
        val i = offset.coerceIn(0, data.size - 8)
        var v = 0L
        for (k in 0 until 8) v = (v shl 8) or (data[i + k].toLong() and 0xFF)
        return v
    }

    fun utf8(offset: Int, len: Int): String? {
        if (len <= 0) return null
        val i = offset.coerceIn(0, data.size)
        val n = len.coerceAtMost(data.size - i)
        return String(data, i, n, Charsets.UTF_8).trimEnd('\u0000')
    }

    /** 原始字节副本（长度已截断到文件尾） */
    fun bytes(offset: Int, len: Int): ByteArray {
        if (len <= 0) return ByteArray(0)
        val i = offset.coerceIn(0, data.size)
        val n = len.coerceAtMost(data.size - i)
        return data.copyOfRange(i, i + n)
    }
}

/** MP4 常见 box 类型（findBoxChain/enumerateRaw 对齐用白名单：
 * 仅已知类型才按 size 跳转，未知类型一律逐字节，防止垃圾前导偶然组成的伪 box 带偏遍历） */
internal val KNOWN_BOX_TYPES = setOf(
    0x66747970, // ftyp
    0x6D6F6F76, // moov
    0x6D646174, // mdat
    0x66726565, // free
    0x736B6970, // skip
    0x77696465, // wide
    0x75647461, // udta
    0x6D657461, // meta
    0x696C7374, // ilst
    0x64617461, // data
    0x7472616B, // trak
    0x6D646961, // mdia
    0x6D696E66, // minf
    0x7374626C, // stbl
    0x6D766864, // mvhd
    0x746B6864, // tkhd
    0x6D646864, // mdhd
    0x73747473, // stts
    0x7374737A, // stsz
    0x73747363, // stsc
    0x7374636F, // stco
    0x636F3634, // co64
    0x74726566, // tref
    0x63686170, // chap
    0x6368706C, // chpl
    0x6D657474, // mett
    0x6D657478, // metx
    0x74696D65, // time
    0x73617473  // sats
)

/** box size（含头）；支持 64 位 largesize（size==1）。size==0 按损坏返回 0（v2.2.4：
 * 文件头垃圾中的全 0 若解释为"延伸到范围尾"会直接跳到文件尾丢失对齐，逐字节重对齐更可靠） */
internal fun boxSize(buf: Mp4BoxReader, start: Int, endExclusive: Int): Long {
    if (start + 8 > endExclusive) return 0
    val s = buf.u32(start).toLong() and 0xFFFFFFFFL
    return when {
        s == 1L -> if (start + 16 <= buf.size) buf.u64(start + 8) else 0
        s == 0L -> 0
        else -> s
    }
}

/** 在 [range] 内逐层找 type 链；返回目标 box 的子 box 起始 range（meta 自带 4B version/flags 头） */
internal fun findBoxChain(buf: Mp4BoxReader, range: IntRange, vararg types: Int): IntRange? {
    var searchRange = range
    for (depth in types.indices) {
        var found: IntRange? = null
        var pos = searchRange.first
        while (pos + 8 <= searchRange.last) {
            val size = boxSize(buf, pos, searchRange.last + 1)
            val type = buf.u32(pos + 4)
            // v2.2.4：损坏/越界/未知类型 box（文件头非 box 前导）逐字节重对齐，不整体放弃本层
            if (size < 8 || pos.toLong() + size > (searchRange.last + 1).toLong() || type !in KNOWN_BOX_TYPES) {
                pos += 1
                continue
            }
            val end = (pos + size).coerceAtMost((searchRange.last + 1).toLong()).toInt()
            if (type == types[depth]) {
                if (depth == types.lastIndex) {
                    val childStart = if (type == 0x6D657461 /* meta */) pos + 12 else pos + 8
                    return childStart..end
                }
                // 中间层：进入子 box 层时同样跳过 meta 的 4B version/flags 头
                found = if (type == 0x6D657461 /* meta */) (pos + 12)..end else (pos + 8)..end
                pos = found.first
                break
            }
            pos = end
        }
        if (found == null) return null
        searchRange = found
    }
    return null
}

/** 枚举 [range] 内全部指定 type 的 box（含 64 位 size），返回 payload 起始..末尾 */
internal fun enumerateBoxes(buf: Mp4BoxReader, range: IntRange, type: Int): List<IntRange> {
    return enumerateRaw(buf, range, type)
}

/** 枚举 [range] 内全部指定 type 的 box；返回 payload 起始..末尾（末尾 exclusive） */
internal fun enumerateRaw(buf: Mp4BoxReader, range: IntRange, type: Int): List<IntRange> {
    val out = mutableListOf<IntRange>()
    var pos = range.first
    while (pos + 8 <= range.last) {
        val size = boxSize(buf, pos, range.last + 1)
        // v2.2.4：损坏/越界/未知类型 box 逐字节重对齐
        if (size < 8 || pos.toLong() + size > (range.last + 1).toLong() || buf.u32(pos + 4) !in KNOWN_BOX_TYPES) {
            pos += 1
            continue
        }
        val boxType = buf.u32(pos + 4)
        val end = (pos + size).coerceAtMost((range.last + 1).toLong()).toInt()
        if (boxType == type) out += (pos + 8)..end
        pos = end
    }
    return out
}
