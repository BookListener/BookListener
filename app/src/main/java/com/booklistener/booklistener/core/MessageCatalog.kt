package com.booklistener.core

import com.booklistener.R

/**
 * 界面/事件提示文案集中定义（霰弹收敛 A3）：
 * 所有空态与事件消息单点维护，禁止在 UI/ViewModel 中散落重复字符串。
 * v2.0.14：常量改为 Android 资源 id（values 英文 / values-zh 中文双语言）；
 * 读取处 Compose 用 stringResource(id)，非 Composable 用 context.getString(id, args)。
 */
object MessageCatalog {
    // 目录/条目视图空态（v2.0.12：文案与样式统一为「主句 + 操作引导」两行）
    val EMPTY_DIR_AUDIO = R.string.empty_dir_audio
    val EMPTY_HOME = R.string.empty_home
    val EMPTY_MANAGE = R.string.empty_manage
    val EMPTY_SEARCH = R.string.empty_search

    // 播放详情空态
    val EMPTY_PLAYER_TITLE = R.string.empty_player_title
    val EMPTY_PLAYER_GUIDE = R.string.empty_player_guide

    // 事件消息模板（getString(id, args) 传入参数）
    val MSG_FOUND = R.string.msg_found
    val MSG_ADDED = R.string.msg_added
    val MSG_REFRESHED = R.string.msg_refreshed
    val MSG_SCAN_FAILED = R.string.msg_scan_failed
    val MSG_REFRESH_CONFIRM_TITLE = R.string.msg_refresh_confirm_title
    val MSG_REFRESH_CONFIRM_TEXT = R.string.msg_refresh_confirm_text

    // v2.2.21：失败清单手动重试
    val MSG_RESCAN_OK = R.string.msg_rescan_ok
    val MSG_RESCAN_FAILED = R.string.msg_rescan_failed

    // v1.6.7：定时关闭
    val MSG_SLEEP_TIMER_DONE = R.string.msg_sleep_timer_done
    val MSG_GLOBAL_SLEEP_DONE = R.string.msg_global_sleep_done
    val MSG_SLEEP_END_UNKNOWN = R.string.msg_sleep_end_unknown

    // v2.2.26：定时播放
    val MSG_SCHEDULED_NEED_WORK = R.string.scheduled_need_work

    // v2.2.4：ALAC m4b 解码失败提示（本版不支持 ALAC）
    val MSG_ALAC_UNSUPPORTED = R.string.msg_alac_unsupported

    // v5.0（spec: cue-virtual-tracks）：虚拟轨浏览弹层
    val CUE_VIRTUAL_TRACKS = R.string.cue_virtual_tracks
    val CUE_NO_TRACKS = R.string.cue_no_tracks

    // v2.2.1：系列分组头计数（「共 N 张」/ "N albums"）
    val SERIES_COUNT = R.string.series_count
}
