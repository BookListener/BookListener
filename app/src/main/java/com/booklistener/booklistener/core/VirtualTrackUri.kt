package com.booklistener.core

/**
 * 虚拟轨 uri 解析（v2.2.0，spec: cue-virtual-tracks）：
 * 虚拟轨 uri = `<整轨uri>#track_<startMs>`，同时充当 mediaId 与进度内容引用（D2）。
 * 播放/解析时拆出整轨 uri 与裁剪起点；纯函数，JVM 可测。
 */
object VirtualTrackUri {

    const val PREFIX = "#track_"

    /**
     * 解析虚拟轨 uri → (整轨 uri, 起始毫秒)；非虚拟轨返回 null。
     * WebDAV 整轨 uri 可能含查询参数（?xxx），取最后一个 "#track_" 前为整轨 uri，
     * 后缀必须是纯数字（startMs），否则视为普通 uri。
     */
    fun parse(uri: String): Pair<String, Long>? {
        val idx = uri.lastIndexOf(PREFIX)
        if (idx < 0) return null
        val start = uri.substring(idx + PREFIX.length).toLongOrNull() ?: return null
        if (start < 0) return null
        return uri.substring(0, idx) to start
    }

    /** 是否虚拟轨 uri */
    fun isVirtual(uri: String): Boolean = parse(uri) != null

    /** 拼出虚拟轨 uri：解析出的整轨地址 + 裁剪起点 */
    fun withStart(base: String, startMs: Long): String = base + PREFIX + startMs

    /**
     * 解析出来的播放地址若丢了裁剪标记，按原 uri 的起点接回去（v2.2.34）。
     *
     * 本地源解析走 `item.path`，而解析前会先把 `<整轨>#track_<ms>` 拆成整轨去查地址——
     * 拆完再接不回，`PlaybackController` 就解析不到起点，`ClippingConfiguration` 整个不生效：
     * 单章会按整本时长播放（10 小时的书，第一首显示 10:33:38），也不会在章末停下。
     */
    fun reattach(resolved: String, originalPath: String): String {
        if (parse(resolved) != null) return resolved
        val start = parse(originalPath)?.second ?: return resolved
        return withStart(resolved, start)
    }
}
