package com.booklistener.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.booklistener.R
import com.booklistener.core.AlbumStore
import com.booklistener.core.AlbumSummary
import com.booklistener.core.HomeAlbumGrouping
import com.booklistener.core.HomeAlbumItem
import com.booklistener.core.toAudioItem
import com.booklistener.core.AppLog
import com.booklistener.core.AudioItem
import com.booklistener.core.CoverManager
import com.booklistener.core.CoverScanner
import com.booklistener.core.CueTextDecoder
import com.booklistener.core.EntryIndexStore
import com.booklistener.core.ScanCoordinatorFactory
import com.booklistener.core.ScanCoordinator.ScanFailedFile
import com.booklistener.core.FolderEntry
import com.booklistener.core.FolderProgressLogic
import com.booklistener.core.WorkStore
import com.booklistener.core.FolderScanner
import com.booklistener.core.IndexedFile
import com.booklistener.core.LastSessionLogic
import com.booklistener.core.MessageCatalog
import com.booklistener.core.OpenFileItemFactory
import com.booklistener.core.PlaybackSpeedTiers
import com.booklistener.core.PlaybackCompletionStore
import com.booklistener.core.SavedEntry
import com.booklistener.core.RepeatSettingsStore
import com.booklistener.core.RepeatScope
import com.booklistener.core.sortIndexedFiles
import com.booklistener.core.SavedEntryStore
import com.booklistener.core.SearchHit
import com.booklistener.core.SourceType
import com.booklistener.core.toIndexedFile
import com.booklistener.core.UiState
import com.booklistener.core.folderDisplayName
import com.booklistener.core.searchEntries
import com.booklistener.data.MediaRepository
import com.booklistener.player.MediaPlayService
import com.booklistener.player.PlayableItem
import com.booklistener.player.PlaybackController
import com.booklistener.player.SeriesQueueBuilder
import com.booklistener.player.PlaybackState
import com.booklistener.player.ScheduledPlaybackScheduler
import com.booklistener.player.SleepTimerExpiry
import com.booklistener.core.ScheduledPlaybackLastRun
import com.booklistener.core.ScheduledAlarm
import com.booklistener.core.ScheduledAlarmStore
import com.booklistener.core.ScheduledPlaybackTime
import com.booklistener.core.ScheduledStartMode
import com.booklistener.source.WebDavAudioSource
import com.booklistener.source.WebDavCredential
import com.booklistener.source.WebDavDirEntry
import com.booklistener.source.normalizeWebDavUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File

/** v1.6.7 一次性定时模式（详情页定时弹窗选中态） */
enum class SleepTimerMode { OFF, END_OF_TRACK, MINUTES }

/** v2.1.19 外观模式三态（白天/黑夜/自动） */
enum class AppearanceMode(val nightMode: Int) {
    FOLLOW_SYSTEM(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
    LIGHT(AppCompatDelegate.MODE_NIGHT_NO),
    DARK(AppCompatDelegate.MODE_NIGHT_YES);

    companion object {
        fun fromName(name: String?): AppearanceMode =
            entries.firstOrNull { it.name == name } ?: FOLLOW_SYSTEM
    }
}

/** v1.6.25 WebDAV 账号编辑表单状态（配置页账号管理） */
data class WebDavFormState(
    val url: String = "",
    val user: String = "",
    val pass: String = "",
    val editing: Boolean = false,
    val editingBaseUrl: String = "",
    val testing: Boolean = false,
    val testOk: Boolean? = null,
    val testResult: String? = null,
    val savedMsg: String? = null
)

/**
 * v2.2.21：扫描进度模块的 UI 状态。
 * - scanning=true：扫描进行中（进度条 + 当前文件 + 重试计数）；
 * - scanning=false 且 failedFiles 非空：扫描完成但有失败 → 模块驻留展示失败清单（直到下次扫描覆盖）；
 * - null：扫描完成且无失败 → 模块消失。
 * v2.2.23：entryId = 本次扫描归属的文件夹条目 id（文件夹管理主列表按此贴行显示）。
 */
data class ScanProgressState(
    val entryId: String,
    val scanning: Boolean,
    val done: Int,
    val total: Int,
    val currentName: String?,
    val retryingCount: Int,
    val failedFiles: List<ScanFailedFile>
)

/** 主界面 ViewModel：已添加内容（本地文件夹 + 网盘源）浏览、搜索、播放控制入口。
 * 播放动作统一走 PlaybackController（进程单例），Service 由首次播放时拉起。
 *
 * 注意：必须保留单 Application 参数构造（@JvmOverloads 生成）——
 * AndroidViewModelFactory 反射按 (Application) 构造创建，缺它会 NoSuchMethodException 启动即崩。
 */
class PlayerViewModel @JvmOverloads constructor(
    app: Application,
    /** 测试注入：默认生产单例（全局 db）；UI 测试传 in-memory 避免跨用例串数据 */
    private val database: com.booklistener.db.AppDatabase? = null,
    /** 测试注入：默认加密 CredentialStore；JVM 单测传 secure=false 避免 AndroidKeyStore 缺失 */
    credentialStore: com.booklistener.auth.CredentialStore? = null
) : AndroidViewModel(app) {

    private val repo = MediaRepository(app, credentialStore)
    private val openFileFactory = OpenFileItemFactory { uri ->
        runCatching {
            getApplication<Application>().contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)
                    val size = if (cursor.isNull(1)) 0L else cursor.getLong(1)
                    name to size
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private val _directoryState = MutableStateFlow<UiState<List<AudioItem>>>(UiState.Loading)
    val directoryState: StateFlow<UiState<List<AudioItem>>> = _directoryState.asStateFlow()

    private val _currentSource = MutableStateFlow(SourceType.LOCAL)
    val currentSource: StateFlow<SourceType> = _currentSource.asStateFlow()

    val playbackState: StateFlow<PlaybackState> = PlaybackController.state

    private val _eventMsg = MutableStateFlow<String?>(null)
    val eventMsg: StateFlow<String?> = _eventMsg.asStateFlow()

    /** 一次性事件：切换条目后就绪时请求弹出播放详情（MainScreen 消费后复位） */
    private val _requestPlayerSheet = MutableStateFlow(false)
    val requestPlayerSheet: StateFlow<Boolean> = _requestPlayerSheet.asStateFlow()

    // ---- WebDAV 账号管理状态（v1.6.25 多账号；声明须在 init 之前） ----
    private val _webDavAccounts = MutableStateFlow<List<WebDavCredential>>(emptyList())
    val webDavAccounts: StateFlow<List<WebDavCredential>> = _webDavAccounts.asStateFlow()

    private val _webDavForm = MutableStateFlow(WebDavFormState())
    val webDavForm: StateFlow<WebDavFormState> = _webDavForm.asStateFlow()

    // ---- 专辑内标题显示模式（v1.6.3）：true=标签标题（默认）/ false=原始文件名 ----
    private val prefs = app.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)

    // ---- v1.6.31 完整文件缓存开关（持久化）：true=网络源先整体下载到本地再播放 / false=在线播放 ----
    private val _fullFileCacheEnabled = MutableStateFlow(prefs.getBoolean(KEY_FULL_FILE_CACHE, true))
    val fullFileCacheEnabled: StateFlow<Boolean> = _fullFileCacheEnabled.asStateFlow()

    fun setFullFileCacheEnabled(enabled: Boolean) {
        _fullFileCacheEnabled.value = enabled
        prefs.edit().putBoolean(KEY_FULL_FILE_CACHE, enabled).commit()
        repo.setFullFileCacheEnabled(enabled)
    }

    // ---- v2.0.10 毛玻璃特效组件级开关（持久化，默认开启）：主页动作条玻璃 / 播放详情面板玻璃 ----
    private val _glassActionBar = MutableStateFlow(prefs.getBoolean(KEY_GLASS_ACTION_BAR, true))
    val glassActionBar: StateFlow<Boolean> = _glassActionBar.asStateFlow()

    fun setGlassActionBar(enabled: Boolean) {
        _glassActionBar.value = enabled
        prefs.edit().putBoolean(KEY_GLASS_ACTION_BAR, enabled).commit()
    }

    private val _glassPlayerPanel = MutableStateFlow(prefs.getBoolean(KEY_GLASS_PLAYER_PANEL, true))
    val glassPlayerPanel: StateFlow<Boolean> = _glassPlayerPanel.asStateFlow()

    fun setGlassPlayerPanel(enabled: Boolean) {
        _glassPlayerPanel.value = enabled
        prefs.edit().putBoolean(KEY_GLASS_PLAYER_PANEL, enabled).commit()
    }

    // ---- v2.1.19 外观模式三态（白天/黑夜/自动），持久化，切档走 AppCompatDelegate 重建换肤 ----
    private val _appearanceMode = MutableStateFlow(AppearanceMode.fromName(prefs.getString(KEY_APPEARANCE_MODE, null)))
    val appearanceMode: StateFlow<AppearanceMode> = _appearanceMode.asStateFlow()

    fun setAppearanceMode(mode: AppearanceMode) {
        _appearanceMode.value = mode
        prefs.edit().putString(KEY_APPEARANCE_MODE, mode.name).commit()
        AppCompatDelegate.setDefaultNightMode(mode.nightMode)
    }

    /** 冷启动恢复：MainActivity onCreate 调用，应用持久化的明暗档位 */
    fun applyAppearanceMode() {
        AppCompatDelegate.setDefaultNightMode(_appearanceMode.value.nightMode)
    }

    private val _albumTitleMode = MutableStateFlow(prefs.getBoolean(KEY_ALBUM_TITLE_MODE, false))
    val albumTitleMode: StateFlow<Boolean> = _albumTitleMode.asStateFlow()

    fun setAlbumTitleMode(useRawName: Boolean) {
        prefs.edit().putBoolean(KEY_ALBUM_TITLE_MODE, useRawName).commit()
        _albumTitleMode.value = useRawName
    }

    // ---- v1.6.7 循环模式：顺序 / 单曲 / 列表（Media3 RepeatMode），持久化 ----
    private val _repeatMode = MutableStateFlow(prefs.getInt(KEY_REPEAT_MODE, androidx.media3.common.Player.REPEAT_MODE_OFF))
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

    fun setRepeatMode(mode: Int) {
        _repeatMode.value = mode
        prefs.edit().putInt(KEY_REPEAT_MODE, mode).commit()
        PlaybackController.setRepeatMode(mode)
    }

    // ---- v2.2.33 循环范围：专辑 / 系列（全局，作用于普通播放；闹钟自带范围） ----
    private val repeatSettings = RepeatSettingsStore(getApplication())

    private val _repeatScope = MutableStateFlow(repeatSettings.scope)
    val repeatScope: StateFlow<RepeatScope> = _repeatScope.asStateFlow()

    fun setRepeatScope(scope: RepeatScope) {
        _repeatScope.value = scope
        repeatSettings.scope = scope
    }

    /** 三档轮换：顺序 → 单曲 → 列表 → 顺序 */
    fun cycleRepeatMode() {
        val next = when (_repeatMode.value) {
            androidx.media3.common.Player.REPEAT_MODE_OFF -> androidx.media3.common.Player.REPEAT_MODE_ONE
            androidx.media3.common.Player.REPEAT_MODE_ONE -> androidx.media3.common.Player.REPEAT_MODE_ALL
            else -> androidx.media3.common.Player.REPEAT_MODE_OFF
        }
        setRepeatMode(next)
    }

    // ---- v2.0.1 播放速度：0.5 / 0.75 / 1.0 / 1.25 / 1.5 / 2.0 档位，持久化 ----
    private val playbackSettings = com.booklistener.core.PlaybackSettingsStore(getApplication())
    private val _playbackSpeed = MutableStateFlow(playbackSettings.speed)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    fun setPlaybackSpeed(speed: Float) {
        val v = speed.coerceIn(PlaybackSpeedTiers.MIN, PlaybackSpeedTiers.MAX)
        _playbackSpeed.value = v
        playbackSettings.speed = v
        PlaybackController.setPlaybackSpeed(v)
    }

    /** 档位循环：0.5 → 0.75 → 1.0 → 1.25 → 1.5 → 2.0 → 0.5 */
    fun cyclePlaybackSpeed() {
        setPlaybackSpeed(PlaybackSpeedTiers.next(_playbackSpeed.value))
    }

    // ---- v1.6.7 定时关闭；v2.2.26 计时器迁到播放层（PlaybackController.sleepTimer）----
    // 计时必须与播放器同生命周期：挂在 viewModelScope 时，退出界面或进程被回收后定时就失效了。
    private val sleepTimer = PlaybackController.sleepTimer

    val sleepOnceRemaining: StateFlow<Long?> = sleepTimer.remainingMs

    /** 展示模式由计时器状态派生（Activity 重建后仍能还原"剩余/播完本章"） */
    val sleepOnceMode: StateFlow<SleepTimerMode> =
        kotlinx.coroutines.flow.combine(sleepTimer.remainingMs, sleepTimer.onceKind) { remaining, kind ->
            when {
                remaining == null -> SleepTimerMode.OFF
                kind == com.booklistener.player.SleepTimerController.Kind.END_OF_TRACK -> SleepTimerMode.END_OF_TRACK
                else -> SleepTimerMode.MINUTES
            }
        }.stateIn(
            viewModelScope,
            kotlinx.coroutines.flow.SharingStarted.Eagerly,
            if (sleepTimer.remainingMs.value == null) SleepTimerMode.OFF else SleepTimerMode.MINUTES
        )

    val sleepOnceMinutes: StateFlow<Int> = sleepTimer.onceMinutes

    fun setSleepTimerOnce(minutes: Int) {
        if (minutes <= 0) {
            cancelSleepTimerOnce()
            return
        }
        sleepTimer.startOnce(
            remainingMs = minutes * 60_000L,
            minutes = minutes,
            kind = com.booklistener.player.SleepTimerController.Kind.MINUTES
        )
    }

    /** 听完本章节：剩余 = 当前曲目时长 - 当前位置，到点暂停 */
    fun setSleepTimerToEndOfTrack() {
        val st = PlaybackController.state.value
        if (st.durationMs <= 0L) {
            _eventMsg.value = getString(MessageCatalog.MSG_SLEEP_END_UNKNOWN)
            return
        }
        sleepTimer.startOnce(
            remainingMs = (st.durationMs - st.positionMs).coerceAtLeast(0L),
            minutes = 0,
            kind = com.booklistener.player.SleepTimerController.Kind.END_OF_TRACK
        )
    }

    /**
     * 启动一次性倒计时（internal 暴露毫秒级剩余时长供测试注入）。
     * v2.2.26：截止点按 elapsedRealtime 计算，Doze 下不会整体延后。
     */
    internal fun startSleepOnce(remainingMs: Long) {
        sleepTimer.startOnce(
            remainingMs = remainingMs,
            minutes = 0,
            kind = com.booklistener.player.SleepTimerController.Kind.MINUTES
        )
    }

    fun cancelSleepTimerOnce() {
        sleepTimer.cancelOnce()
    }

    // ---- v1.6.7 全局定时关闭：每次开始播放重置倒计时，到点暂停；一次性激活期间不触发 ----
    private val _globalSleepMinutes = MutableStateFlow(prefs.getInt(KEY_GLOBAL_SLEEP_MINUTES, 0))
    val globalSleepMinutes: StateFlow<Int> = _globalSleepMinutes.asStateFlow()

    fun setGlobalSleepMinutes(minutes: Int) {
        prefs.edit().putInt(KEY_GLOBAL_SLEEP_MINUTES, minutes).commit()
        _globalSleepMinutes.value = minutes
        sleepTimer.setGlobalMinutes(minutes)
        // 设置时若正在播放，立即按当前播放会话开始计时
        if (minutes > 0 && PlaybackController.state.value.isPlaying) startGlobalSleepTimer(minutes)
    }

    /** 启动全局倒计时（internal 暴露分钟粒度供测试注入 0 分钟立即到点） */
    internal fun startGlobalSleepTimer(minutes: Int) {
        sleepTimer.startGlobal(minutes)
    }

    // ---- v1.6.7 AB 段重复：设 A/B 点，播放到 B 自动跳回 A；换曲自动清除 ----
    private val _abA = MutableStateFlow<Long?>(null)
    val abA: StateFlow<Long?> = _abA.asStateFlow()
    private val _abB = MutableStateFlow<Long?>(null)
    val abB: StateFlow<Long?> = _abB.asStateFlow()

    /**
     * AB 段单键切换：未设 A → 设 A（当前播放位置）；已设 A 未设 B → 设 B（须 > A）；
     * A/B 均已设置 → 从当前位置重新设 A（旧 B 失效）。
     */
    fun toggleAbPoint() {
        val pos = PlaybackController.state.value.positionMs
        val a = _abA.value
        val b = _abB.value
        when {
            a == null -> _abA.value = pos
            b == null && pos > a -> _abB.value = pos
            b != null -> {
                _abA.value = pos
                _abB.value = null
            }
            // 其余：B 未设且新位置 <= A，静默忽略
        }
    }

    fun clearAb() {
        _abA.value = null
        _abB.value = null
    }

    /** 播放位置到达 B 点时应跳回 A 循环（纯逻辑，可单测） */
    internal fun shouldLoopAb(positionMs: Long, abA: Long?, abB: Long?): Boolean =
        abA != null && abB != null && abB > abA && positionMs >= abB

    // ---- v2.2.26 定时播放（spec: scheduled-playback）；v2.2.29 支持多条闹钟 ----
    private val alarmStore = ScheduledAlarmStore(getApplication())

    private val _scheduledAlarms = MutableStateFlow(alarmStore.load())
    val scheduledAlarms: StateFlow<List<ScheduledAlarm>> = _scheduledAlarms.asStateFlow()

    private val _exactAlarmGranted = MutableStateFlow(ScheduledPlaybackScheduler.canScheduleExact(getApplication()))
    val exactAlarmGranted: StateFlow<Boolean> = _exactAlarmGranted.asStateFlow()

    private val _notificationsEnabled =
        MutableStateFlow(androidx.core.app.NotificationManagerCompat.from(getApplication()).areNotificationsEnabled())
    val notificationsEnabled: StateFlow<Boolean> = _notificationsEnabled.asStateFlow()

    /** 所有启用闹钟里最近的一次触发（毫秒）；没有可用的为 null */
    private val _scheduledNextAt = MutableStateFlow<Long?>(null)
    val scheduledNextAt: StateFlow<Long?> = _scheduledNextAt.asStateFlow()

    /** 可选作品：仅本地来源（网盘作品到点需联网，第一版不支持） */
    private val _scheduledWorks = MutableStateFlow<List<AlbumSummary>>(emptyList())
    val scheduledWorks: StateFlow<List<AlbumSummary>> = _scheduledWorks.asStateFlow()

    /** 上次触发结果：子页据此证明"闹钟到底有没有到点、到点后成没成" */
    private val _scheduledLastRun = MutableStateFlow(alarmStore.lastRun())
    val scheduledLastRun: StateFlow<ScheduledPlaybackLastRun?> = _scheduledLastRun.asStateFlow()

    /** 当前系统媒体音量百分比（音量子页的参照值）；固定音量设备为 null */
    private val _mediaVolumePercent = MutableStateFlow(
        com.booklistener.player.VolumeBoostController.currentPercent(getApplication())
    )
    val mediaVolumePercent: StateFlow<Int?> = _mediaVolumePercent.asStateFlow()

    /** 进入页面时刷新：授权状态、通知开关、闹钟列表、下次触发、可选作品 */
    fun refreshScheduledState() {
        _exactAlarmGranted.value = ScheduledPlaybackScheduler.canScheduleExact(getApplication())
        _notificationsEnabled.value =
            androidx.core.app.NotificationManagerCompat.from(getApplication()).areNotificationsEnabled()
        _scheduledAlarms.value = alarmStore.load().sortedBy { it.hour * 60 + it.minute }
        _scheduledLastRun.value = alarmStore.lastRun()
        _mediaVolumePercent.value = com.booklistener.player.VolumeBoostController.currentPercent(getApplication())
        publishNextTrigger()
        loadScheduledWorks()
    }

    /**
     * 新建页提交（v2.2.30）：创建即启用——新建页只有选了作品才能提交，
     * 所以不存在"建了一条却听不了的半成品"。id 由存储取号，不复用。
     */
    fun createScheduledAlarm(alarm: ScheduledAlarm): Long {
        val id = alarmStore.newId()
        val created = alarm.copy(id = id, enabled = alarm.workId != null, invalid = false)
        alarmStore.upsert(created)
        if (created.enabled) ScheduledPlaybackScheduler.schedule(getApplication(), created)
        refreshScheduledState()
        return id
    }

    /** 编辑/启停/改时间/改作品都走这里：落库 → 重排这一条 → 刷新展示 */
    fun updateScheduledAlarm(alarm: ScheduledAlarm) {
        val normalized = alarm.normalized()
        if (normalized.enabled && normalized.workId == null) {
            _eventMsg.value = getString(MessageCatalog.MSG_SCHEDULED_NEED_WORK)
            return
        }
        alarmStore.upsert(normalized.copy(invalid = false))
        // 未启用/无目标时 schedule() 内部自行取消
        ScheduledPlaybackScheduler.schedule(getApplication(), normalized.copy(invalid = false))
        _scheduledAlarms.value = alarmStore.load().sortedBy { it.hour * 60 + it.minute }
        publishNextTrigger()
    }

    fun deleteScheduledAlarm(id: Long) {
        ScheduledPlaybackScheduler.cancel(getApplication(), id)
        alarmStore.delete(id)
        refreshScheduledState()
    }

    /**
     * 立即试听：走与到点完全相同的链路（Receiver → PlaybackLauncher → 前台服务 → 渐入），
     * 只是不等闹钟。用于验证"链路通不通"，把系统层面和代码层面的问题区分开。
     */
    fun testScheduledNow(alarmId: Long) {
        val alarm = alarmStore.find(alarmId) ?: return
        if (alarm.workId == null) {
            _eventMsg.value = getString(MessageCatalog.MSG_SCHEDULED_NEED_WORK)
            return
        }
        val app = getApplication<Application>()
        app.sendBroadcast(
            android.content.Intent(app, com.booklistener.player.ScheduledPlaybackReceiver::class.java)
                .setAction(ScheduledPlaybackScheduler.ACTION_START_NOW)
                .putExtra(ScheduledPlaybackScheduler.EXTRA_ALARM_ID, alarmId)
                .putExtra(ScheduledPlaybackScheduler.EXTRA_FORCE, true)
        )
        viewModelScope.launch {
            kotlinx.coroutines.delay(1500)
            _scheduledLastRun.value = alarmStore.lastRun()
            _scheduledAlarms.value = alarmStore.load().sortedBy { it.hour * 60 + it.minute }
        }
    }

    fun loadScheduledWorks() {
        viewModelScope.launch {
            val works = withContext(Dispatchers.IO) {
                val entries = entryStore.load().associateBy { it.id }
                albumStore.allWorks().filter { entries[it.entryId]?.isLocal == true }
            }
            _scheduledWorks.value = works
        }
    }

    private fun publishNextTrigger() {
        _scheduledNextAt.value = ScheduledPlaybackTime.nextAcross(
            _scheduledAlarms.value,
            System.currentTimeMillis()
        )
    }

    // ---- 文件夹浏览（SAF OpenDocumentTree）----
    // v2.2.0：扫描统一走 ScanCoordinator（scanFactory），不再持有 FolderScanner 实例
    private val coverManager = CoverManager(app, CoverScanner(::queryFolderChildren))
    private val _folderItems = MutableStateFlow<List<AudioItem>>(emptyList())
    val folderItems: StateFlow<List<AudioItem>> = _folderItems.asStateFlow()

    // v2.2.12：正在扫描的条目 id（内容文件列表据此显示"正在扫描…"，替代无任何提示的静默空）
    private val _scanningEntryId = MutableStateFlow<String?>(null)
    val scanningEntryId: StateFlow<String?> = _scanningEntryId.asStateFlow()

    // v2.2.13：扫描进度；v2.2.21 升级为结构化状态（扫描中进度 / 完成驻留失败清单）
    private val _scanProgress = MutableStateFlow<ScanProgressState?>(null)
    val scanProgress: StateFlow<ScanProgressState?> = _scanProgress.asStateFlow()
    private val _inFolderView = MutableStateFlow(false)
    val inFolderView: StateFlow<Boolean> = _inFolderView.asStateFlow()

    // ---- WebDAV 目录导航（v1.6.27）：当前目录的子目录 + 路径栈（href，空=根） ----
    private val _webDavDirs = MutableStateFlow<List<WebDavDirEntry>>(emptyList())
    val webDavDirs: StateFlow<List<WebDavDirEntry>> = _webDavDirs.asStateFlow()
    private val _webDavPathStack = MutableStateFlow<List<String>>(emptyList())
    val webDavPathStack: StateFlow<List<String>> = _webDavPathStack.asStateFlow()

    // ---- 已添加内容（本地文件夹 + 网盘源，统一模型）----
    // v1.6.0：三个 Store 迁移到 Room（prefs 旧数据由 StoreMigration 首启搬运）
    private val appDb = database ?: com.booklistener.db.AppDatabase.getInstance(app)
    private val entryStore = SavedEntryStore(appDb.dao())
    private val indexStore = EntryIndexStore(appDb.dao())
    private val scanFactory = ScanCoordinatorFactory(
        app, repo.credentialStore, indexStore, coverManager
    )
    // v1.6.28：加载时过滤旧的"网盘根条目"（自动固化、uri 非完整 URL）——
    // 网盘改为只通过文件夹管理固化具体文件夹；账号凭证保留在 CredentialStore。
    // v1.6.30：存量网盘条目若把账号邮箱写进了 artist（旧固化逻辑），启动时清掉。
    private val _savedEntries = MutableStateFlow(
        entryStore.load()
            .filterNot { it.sourceType == SourceType.WEBDAV && !it.uri.startsWith("http") }
            .map { if (it.sourceType == SourceType.WEBDAV && it.artist != null) it.copy(artist = null) else it }
    )
    val savedEntries: StateFlow<List<SavedEntry>> = _savedEntries.asStateFlow()

    /** 兼容旧 API：本地固化文件夹 Uri 列表（由新模型同步派生，保证立即读取一致） */
    private val _savedFoldersCompat = MutableStateFlow(
        _savedEntries.value.filter { it.isLocal }.map { Uri.parse(it.uri) }
    )
    val savedFolders: StateFlow<List<Uri>> = _savedFoldersCompat.asStateFlow()

    /** 统一更新入口：同步维护新模型与兼容派生，避免异步时序 */
    private fun setEntries(entries: List<SavedEntry>) {
        _savedEntries.value = entries
        _savedFoldersCompat.value = entries.filter { it.isLocal }.map { Uri.parse(it.uri) }
    }

    // ---- 搜索（已添加内容：文件夹名 + 文件名）----
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    private val _searchResults = MutableStateFlow<List<SearchHit>>(emptyList())
    val searchResults: StateFlow<List<SearchHit>> = _searchResults.asStateFlow()

    // 当前打开的条目（用于文件夹视图标题名称）
    private val _currentFolderUri = MutableStateFlow<Uri?>(null)
    val currentFolderUri: StateFlow<Uri?> = _currentFolderUri.asStateFlow()

    // ---- v1.7.0 专辑层（曲目界面：按专辑聚合；v2.2.1 全量加载 + 系列分组，移除分页）----
    private val albumStore = AlbumStore(appDb.dao())
    private val _recentItems = MutableStateFlow<List<HomeAlbumItem>>(emptyList())
    val recentItems: StateFlow<List<HomeAlbumItem>> = _recentItems.asStateFlow()
    private val _neverItems = MutableStateFlow<List<HomeAlbumItem>>(emptyList())
    val neverItems: StateFlow<List<HomeAlbumItem>> = _neverItems.asStateFlow()
    /** v2.2.1 系列分组头收展状态（会话级，默认收起；key=归一化系列名） */
    private val _expandedSeries = MutableStateFlow<Set<String>>(emptySet())
    val expandedSeries: StateFlow<Set<String>> = _expandedSeries.asStateFlow()
    private var recentSource: List<AlbumSummary> = emptyList()
    private var neverSource: List<AlbumSummary> = emptyList()

    /** 当前打开的专辑（专辑视图标题 + 歌曲列表，db 加载不重扫） */
    private val _currentAlbum = MutableStateFlow<AlbumSummary?>(null)
    val currentAlbum: StateFlow<AlbumSummary?> = _currentAlbum.asStateFlow()

    /** v2.1.25：播放队列封面（作品封面优先，队列构建时设置）。生命周期=播放队列，
     *  不随 _currentAlbum 清空（exitAlbumView）丢失——动作条/详情封面统一取源的第一优先级。 */
    private val _queueCoverUri = MutableStateFlow<String?>(null)
    val queueCoverUri: StateFlow<String?> = _queueCoverUri.asStateFlow()
    private val _albumSongs = MutableStateFlow<List<IndexedFile>>(emptyList())
    val albumSongs: StateFlow<List<IndexedFile>> = _albumSongs.asStateFlow()

    /** 重置并全量加载专辑两区（进入曲目 tab / 数据变更后调用）：
     *  全量作品 → 系列感知分区（系列不跨分区）→ 分区内分组 → 按收展状态过滤可见专辑 */
    fun refreshAlbums() {
        _recentItems.value = emptyList()
        _neverItems.value = emptyList()
        viewModelScope.launch {
            val all = withContext(Dispatchers.IO) { albumStore.allWorks() }
            val (r, n) = HomeAlbumGrouping.partitionAlbums(all)
            recentSource = r
            neverSource = n
            _recentItems.value = buildVisibleItems(recentSource, played = true)
            _neverItems.value = buildVisibleItems(neverSource, played = false)
        }
    }

    /** 点击系列分组头：翻转收展状态并重建可见条目（会话级记忆，不落盘） */
    fun toggleSeries(key: String) {
        val next = _expandedSeries.value.toMutableSet().apply { if (!add(key)) remove(key) }
        _expandedSeries.value = next
        _recentItems.value = buildVisibleItems(recentSource, played = true)
        _neverItems.value = buildVisibleItems(neverSource, played = false)
    }

    /** 分组 → 按收展集合过滤可见专辑（组头保留，收起时组内专辑隐藏）；并解析系列封面 */
    private fun buildVisibleItems(source: List<AlbumSummary>, played: Boolean): List<HomeAlbumItem> {
        val expanded = _expandedSeries.value
        return HomeAlbumGrouping.buildPartitionItems(source, played).map { item ->
            if (item is HomeAlbumItem.SeriesGroup) {
                // v2.2.2：系列封面 = 组内最近播放专辑封面（未播放回退组内排序第一张）；
                // 封面规则同专辑行：作品封面（works.coverUri）优先、回退来源条目封面
                val coverAlbum = item.albums.maxByOrNull { it.lastPlayedAt }
                val coverUri = coverAlbum?.let { a ->
                    a.coverUri ?: _savedEntries.value.firstOrNull { it.id == a.entryId }?.coverUri
                }
                val withCover = item.copy(coverUri = coverUri)
                if (item.key !in expanded) withCover.copy(albums = emptyList()) else withCover
            } else item
        }
    }

    /**
     * 打开专辑（v2.1.22 单次查询重构）：一次全量查询同一份数据，
     * 供 UI 列表展示（LazyColumn 惰性渲染）与播放队列构建复用。
     * 目标非当前正在播放队列时，暂停当前并切换为该专辑的独立播放记录
     * （就绪不自动播放），并弹出播放详情；正在播放同一专辑则保持不打断。
     * 封面读 works.coverUri（零查询），缺失才 LIMIT 1 提取。
     */
    fun openAlbum(album: AlbumSummary) {
        // 搜索构造的摘要 workId=0：按 (条目, 专辑名) 反查补全
        val effective = if (album.workId > 0L) album else runBlocking {
            appDb.dao().getWorkIdByEntryAndAlbum(album.entryId, album.album)
                ?.let { album.copy(workId = it) } ?: album
        }
        if (effective.workId <= 0L) return
        _currentAlbum.value = effective
        _inFolderView.value = true
        _currentFolderUri.value = Uri.parse(effective.entryId)
        viewModelScope.launch {
            // 唯一 1 次数据库读取：全量歌曲，UI 与播放队列共用
            val all = withContext(Dispatchers.IO) { albumStore.allSongs(effective.workId) }
            _albumSongs.value = all
            resolveCurrentAlbumCover(effective, all)
            enterAlbumWithRecord(effective, all)
        }
        // v2.0.7 bugfix：弹窗请求独立于队列重载——点击专辑必弹"正在播放页"。
        // 语义：正在播放专辑不变→保持播放并弹详情；非正在播放→暂停并读取该专辑进度后弹详情。
        _requestPlayerSheet.value = true
    }

    /** 懒解析当前专辑封面（coverUri 已入库则零查询；缺失取第一首 LIMIT 1，无则 null 占位） */
    private fun resolveCurrentAlbumCover(album: AlbumSummary, all: List<IndexedFile>) {
        if (album.coverUri != null) return
        val entry = savedEntryById(album.entryId) ?: return
        val firstUri = all.firstOrNull()?.uri
            ?: runBlocking { albumStore.firstSong(album.workId)?.uri }
        if (firstUri == null) return
        val cover = coverManager.resolveAlbumCover(entry.coverUri, album.albumCountInEntry, firstUri)
        if (cover != null) {
            _currentAlbum.value = _currentAlbum.value?.copy(coverUri = cover)
        }
    }

    /** 系列队列（v2.2.33）：整系列拼队 + 逐专辑封面 + 系列单位 ownerId */
    private data class SeriesQueue(
        val items: List<AudioItem>,
        val covers: List<String?>,
        val startIndex: Int,
        val startPositionMs: Long,
        val ownerId: String,
        val unitKey: String,
        val label: String
    )

    /**
     * 循环范围为系列、且专辑确实属于某系列时，构造系列队列；其余情况返回 null（走专辑队列）。
     *
     * 起播语义：**手动进入哪张专辑就从哪张开**（点某张专辑 → 该专辑自己的进度；点某首歌 → 那首歌），
     * 队列本身横跨整个系列，所以顺序播下去会自然进入下一张。深夜被闹钟从别的专辑拽走，
     * 是"续播"该做的事，不该发生在一次手点之后。
     */
    private suspend fun seriesQueue(
        album: AlbumSummary,
        trackIndexInAlbum: Int? = null
    ): SeriesQueue? {
        if (_repeatScope.value != RepeatScope.SERIES) return null
        val plan = withContext(Dispatchers.IO) {
            SeriesQueueBuilder.build(appDb, album.workId).getOrNull()
        } ?: return null
        if (plan.albums.size < 2) return null // 系列里只有一张专辑：等同专辑队列，不必换 ownerId
        val offset = plan.offsetOf(album.workId)
        val localItems = plan.albums.firstOrNull { it.workId == album.workId }?.items.orEmpty()
        if (localItems.isEmpty()) return null
        val (indexInAlbum, position) = if (trackIndexInAlbum != null) {
            trackIndexInAlbum.coerceIn(0, localItems.lastIndex) to 0L
        } else {
            FolderProgressLogic.resolveStart(localItems, workStore.load(album.workId))
        }
        return SeriesQueue(
            items = plan.items,
            covers = plan.itemCovers,
            startIndex = offset + indexInAlbum,
            startPositionMs = position,
            ownerId = "series:${plan.entryId}:${plan.normalizedSeries}",
            unitKey = PlaybackCompletionStore.seriesKey(plan.entryId, plan.normalizedSeries),
            label = plan.seriesName
        )
    }

    /**
     * 切换播放上下文到目标作品记录（复用 openAlbum 已加载的全量歌曲，就绪不自动播放；
     * 正在播放同一作品则不打断）。v2.1.22 起不再二次查询数据库。
     */
    private suspend fun enterAlbumWithRecord(album: AlbumSummary, all: List<IndexedFile>) {
        val workId = album.workId
        if (workId <= 0L) return
        if (!shouldRestartForWork(workId)) return
        saveCurrentPlaybackProgress()
        if (all.isEmpty()) return
        val entry = savedEntryById(album.entryId)
        val sourceType = entry?.sourceType ?: SourceType.LOCAL
        val items = all.map { it.toAudioItem(sourceType) }
        val record = workStore.load(workId)
        val series = seriesQueue(album)
        val (startIndex, startPos) = if (series != null) {
            series.startIndex to series.startPositionMs
        } else {
            FolderProgressLogic.resolveStart(items, record)
        }
        lastSavedIndex = startIndex
        lastSavedUri = items.getOrNull(startIndex)?.path
        // v2.1.24：队列封面 = 作品封面优先（works.coverUri，与专辑列表/通知栏同源），缺失回退条目封面
        val cover = album.coverUri ?: entry?.let {
            coverManager.resolveAlbumCover(it.coverUri, album.albumCountInEntry, all.firstOrNull()?.uri)
        }
        _queueCoverUri.value = cover
        MediaPlayService.start(getApplication())
        if (series != null) {
            PlaybackController.prepareFolder(
                resolveAll(series.items, series.covers),
                startIndex,
                startPos,
                series.ownerId
            )
        } else {
            PlaybackController.prepareFolder(resolveAll(items, coverUri = cover), startIndex, startPos, "work:$workId")
        }
    }

    /**
     * v2.1.5：打开正在播放的作品视图（封面点击用）。
     * 统一所有播放路径（作品级/条目级/无主队列）的封面点击，避免取条目下第一个作品。
     */
    fun openCurrentWorkAlbum() {
        val workId = resolveCurrentWorkId(
            PlaybackController.currentQueueOwnerId,
            PlaybackController.state.value.currentItem?.path
        ) ?: return
        val work = runBlocking { appDb.dao().getWorkById(workId) } ?: return
        val entryId = runBlocking { appDb.dao().getEntryIdByWorkId(workId) } ?: return
        val entry = savedEntryById(entryId) ?: return
        val worksInEntry = runBlocking { appDb.dao().getWorksByEntry(entryId) }
        val summary = AlbumSummary(
            workId = work.id,
            album = work.title,
            entryId = entryId,
            artist = work.albumArtist ?: entry.artist,
            songCount = work.songCount,
            totalDurationMs = work.totalDurationMs,
            albumCountInEntry = worksInEntry.size.coerceAtLeast(1),
            // v2.1.25：封面取作品封面（works.coverUri，与专辑列表同源），缺失才回退条目封面解析
            coverUri = work.coverUri ?: coverManager.resolveAlbumCover(
                entry.coverUri, worksInEntry.size.coerceAtLeast(1), null
            )
        )
        openAlbum(summary)
    }

    /**
     * v2.1.7：解析当前播放队列所属的作品 id（封面点击/进度保存共用的定位逻辑）。
     * - ownerId = "work:<id>"（作品级队列，主页专辑播放）→ 直接取
     * - ownerId = entryId（条目级队列，网盘 enterFolderWithRecord）或 null（搜索/单曲 playItems）
     *   → 从当前播放曲目 uri 反查所属作品（与 saveWorkProgress 同一反查路径）
     */
    internal fun resolveCurrentWorkId(ownerId: String?, currentPath: String?): Long? {
        if (ownerId != null && ownerId.startsWith("work:")) {
            return ownerId.removePrefix("work:").toLongOrNull()
        }
        return currentPath?.let { workStore.workIdForUri(it) }
    }

    /**
     * v2.1.7：进入作品视图时是否需要重启队列（作品级判定，替代旧的 shouldRestartOnEnter("work:")）。
     * 正在播放同一作品且队列就绪 → false（保持播放不暂停）；否则 → true（加载该作品记录并就绪）。
     * 旧实现调 shouldRestartOnEnter("work:$workId")，但该方法内部把 work: 前缀反查为 entryId，
     * 与 "work:<id>" 比较永远不等 → 永远重启 → 点击正在播放的专辑封面会暂停。
     */
    internal fun shouldRestartForWork(workId: Long): Boolean {
        val currentWorkId = resolveCurrentWorkId(
            PlaybackController.currentQueueOwnerId,
            PlaybackController.state.value.currentItem?.path
        )
        return !(currentWorkId == workId && PlaybackController.queueReady)
    }

    /** 播放作品队列（点击作品内歌曲 → 以该曲为起点整专播放，db 数据入作品进度） */
    fun playAlbumFrom(album: AlbumSummary, startIndex: Int) {
        val workId = album.workId
        if (workId <= 0L) return
        // 播放专辑时同步当前播放上下文（详情页/正在播放卡/通知封面定位）
        _currentAlbum.value = album
        viewModelScope.launch {
            // v2.1.22：优先复用 openAlbum 已加载的全量歌曲（零查询）；未加载（如搜索直达）才回退一次查询
            var all = _albumSongs.value
            if (all.isEmpty()) {
                all = withContext(Dispatchers.IO) { albumStore.allSongs(workId) }
            }
            if (all.isEmpty()) return@launch
            val sourceType = savedEntryById(album.entryId)?.sourceType ?: SourceType.LOCAL
            val items = all.map { it.toAudioItem(sourceType) }
            val entry = savedEntryById(album.entryId)
            // v2.1.24：队列封面 = 作品封面优先（works.coverUri，与专辑列表/通知栏同源），缺失回退条目封面
            val cover = album.coverUri ?: entry?.let {
                coverManager.resolveAlbumCover(it.coverUri, album.albumCountInEntry, all.firstOrNull()?.uri)
            }
            _queueCoverUri.value = cover
            MediaPlayService.start(getApplication())
            val series = seriesQueue(album, trackIndexInAlbum = startIndex)
            if (series != null) {
                PlaybackController.setQueue(
                    resolveAll(series.items, series.covers),
                    series.startIndex.coerceIn(0, series.items.lastIndex),
                    ownerId = series.ownerId
                )
            } else {
                PlaybackController.setQueue(
                    resolveAll(items, coverUri = cover),
                    startIndex.coerceIn(0, items.lastIndex),
                    ownerId = "work:$workId"
                )
            }
        }
    }

    // ---- 作品级播放进度（v4.0：WorkStore 替代 FolderProgressStore）----
    private val workStore = WorkStore(appDb.dao())
    private var lastSavedIndex = -1
    private var lastSavedUri: String? = null

    // 最近一次标记播放过的条目（节流，避免每次状态变化写盘）
    private var lastMarkedEntryId: String? = null
    // 最近一次标记播放过的作品（节流）
    private var lastMarkedWorkId: Long? = null

    companion object {
        private const val KEY_ALBUM_TITLE_MODE = "album_title_mode"
        private const val KEY_REPEAT_MODE = "repeat_mode"
        private const val KEY_GLOBAL_SLEEP_MINUTES = "global_sleep_minutes"
        private const val KEY_FULL_FILE_CACHE = "full_file_cache"
        // v2.0.10：毛玻璃特效组件级开关（默认开启）
        private const val KEY_GLASS_ACTION_BAR = "glass_action_bar"
        private const val KEY_GLASS_PLAYER_PANEL = "glass_player_panel"
        private const val KEY_APPEARANCE_MODE = "appearance_mode"
    }

    init {
        // v2.2.33：「已播完」标记与播放层共用一份 SharedPreferences，进程内两处写入需同一实例
        PlaybackCompletionStore.init(getApplication())
        // v2.2.35：循环模式立即对齐持久化设置，避免"设置页显示列表、播放器还是顺序"
        PlaybackController.restoreRepeatMode(_repeatMode.value)
        // v2.2.36：播放速度同样以持久化值为准，避免"界面 1.5x、声音 1.0x"
        PlaybackController.setPlaybackSpeed(_playbackSpeed.value)
        // 启动同步缓存开关到数据源解析器（设置页改开关后由 setFullFileCacheEnabled 实时联动）
        repo.setFullFileCacheEnabled(_fullFileCacheEnabled.value)
        // v2.2.26：定时关闭计时器在播放层——恢复全局分钟数，并转发到点事件给 UI 提示
        sleepTimer.setGlobalMinutes(_globalSleepMinutes.value)
        viewModelScope.launch {
            sleepTimer.expiries.collect { expiry ->
                _eventMsg.value = getString(
                    if (expiry == SleepTimerExpiry.ONCE) {
                        MessageCatalog.MSG_SLEEP_TIMER_DONE
                    } else {
                        MessageCatalog.MSG_GLOBAL_SLEEP_DONE
                    }
                )
            }
        }
        publishNextTrigger()
        refreshDirectory()
        refreshWebDavAccounts()
        // 存量修正：早期 folderDisplayName 把路径当文件夹名，启动归一为纯文件夹名（写回 db）
        normalizeFolderDisplayNames()
        // v1.6.30：存量网盘条目把账号邮箱写进 artist 的，清空并写回（显示不再出现云盘账号）
        cleanStaleWebDavArtist()
        // 杀后台重启恢复：回到最近播放条目的条目视图（就绪、不自动播放、不弹详情）
        restoreLastSession()
        // 切歌/播放状态变化时即时保存进度（避免 5s 节流窗口丢失）；播放开始时更新条目 lastPlayedAt
        viewModelScope.launch {
            var lastIsPlaying = false
            var lastQueueIndex = -1
            var lastAlacUnsupported = false
            PlaybackController.state.collect { st ->
                // v2.2.4：ALAC m4b 解码失败 → 事件消息提示（上升沿触发，避免 collect 重复）
                if (st.alacUnsupported && !lastAlacUnsupported) {
                    _eventMsg.value = getString(MessageCatalog.MSG_ALAC_UNSUPPORTED)
                }
                lastAlacUnsupported = st.alacUnsupported
                val idx = st.queueIndex
                if (st.isPlaying && idx >= 0 && st.currentItem != null) {
                    markCurrentEntryPlayed()
                    val path = st.currentItem.path
                    if (idx != lastSavedIndex || path != lastSavedUri) {
                        saveWorkProgress(path, idx, st.positionMs)
                        lastSavedIndex = idx
                        lastSavedUri = path
                    }
                    markCurrentWorkPlayed(path)
                }
                // v1.7.0：时长补录（网盘或扫描未知时长 → 播放器拿到实际时长后回写 db）
                // v2.1.18：跳过虚拟轨（#track_）——末轨 durationMs 设计为 null（播到文件尾），
                // 播放器返回的是整轨裁剪窗口时长，回写会导致末轨显示为全专辑时长。
                if (st.durationMs > 0L && st.currentItem != null && st.currentItem.durationMs == null
                    && !st.currentItem.path.contains("#track_")
                ) {
                    val path = st.currentItem.path
                    val entryId = runBlocking { appDb.dao().getEntryIdByUri(path) }
                    if (entryId != null) indexStore.updateDurationMs(entryId, path, st.durationMs)
                }
                // v1.6.7：全局定时关闭——手动开始播放时重置倒计时；自动切歌不重置。
                // v2.1.18：用 lastQueueIndex 区分——idx 未变才是手动播放，idx 变了是自动切歌。
                if (st.isPlaying && !lastIsPlaying && _globalSleepMinutes.value > 0 && idx == lastQueueIndex) {
                    startGlobalSleepTimer(_globalSleepMinutes.value)
                }
                lastIsPlaying = st.isPlaying
                // v1.6.7：换曲自动清除 AB 段（队列条目切换）
                if (idx != lastQueueIndex) {
                    if (_abA.value != null || _abB.value != null) clearAb()
                    lastQueueIndex = idx
                }
                // v1.6.7：AB 段循环——播放位置到达 B 跳回 A（不打断播放状态）
                if (shouldLoopAb(st.positionMs, _abA.value, _abB.value)) {
                    PlaybackController.seekTo(_abA.value ?: 0L)
                }
            }
        }
        // 播放中节流保存（每 5s，position 持续推进）
        viewModelScope.launch {
            while (true) {
                delay(5000)
                saveCurrentPlaybackProgress()
            }
        }
    }

    override fun onCleared() {
        saveCurrentPlaybackProgress()
        super.onCleared()
    }

    fun refreshDirectory() {
        viewModelScope.launch {
            _directoryState.value = UiState.Loading
            val result = repo.listDirectory(_currentSource.value, "")
            _directoryState.value = when {
                result.isFailure -> UiState.Error(result.exceptionOrNull()?.message ?: "load failed")
                result.getOrThrow().isEmpty() -> UiState.Empty
                else -> UiState.Success(result.getOrThrow())
            }
        }
    }

    fun switchSource(type: SourceType) {
        _currentSource.value = type
        refreshDirectory()
    }

    fun isAliyunAuthorized(): Boolean = repo.aliyunAuth.isAuthorized()

    /** 阿里云授权回调：从回调 Uri 提取 code 并完成 token 交换 */
    fun handleAliyunCallback(uri: Uri?) {
        val code = uri?.getQueryParameter("code") ?: return
        viewModelScope.launch {
            val result = repo.aliyunAuth.exchangeCode(code)
            _eventMsg.value = if (result.isSuccess) getString(R.string.toast_aliyun_auth_ok)
            else getString(R.string.toast_auth_failed, result.exceptionOrNull()?.message)
            if (result.isSuccess) refreshDirectory()
        }
    }

    /**
     * 播放目录（作为队列）：逐个解析真实播放 Uri 后入队播放。
     * v2.1.9：从起始曲目反查所属作品并设置 _currentAlbum（播放只和专辑相关，
     * 详情面板/封面需要专辑上下文；未入库的外部文件反查不到则保持 null）。
     */
    fun playItems(items: List<AudioItem>, startIndex: Int = 0) {
        if (items.isEmpty()) return
        MediaPlayService.start(getApplication())
        val safeIndex = startIndex.coerceIn(0, items.lastIndex)
        viewModelScope.launch {
            // 设置当前专辑上下文（从起始曲目 uri 反查作品）
            items.getOrNull(safeIndex)?.path?.let { path ->
                val wholeUri = com.booklistener.core.VirtualTrackUri.parse(path)?.first ?: path
                workStore.workIdForUri(wholeUri)?.let { workId ->
                    val work = withContext(Dispatchers.IO) { appDb.dao().getWorkById(workId) }
                    if (work != null) {
                        val entryId = withContext(Dispatchers.IO) { appDb.dao().getEntryIdByWorkId(workId) }
                        val albumCount = entryId?.let {
                            withContext(Dispatchers.IO) { appDb.dao().getWorksByEntry(it).size }
                        }?.coerceAtLeast(1) ?: 1
                        _currentAlbum.value = AlbumSummary(
                            workId = work.id,
                            album = work.title,
                            entryId = entryId ?: "",
                            artist = work.albumArtist,
                            songCount = work.songCount,
                            totalDurationMs = work.totalDurationMs,
                            albumCountInEntry = albumCount,
                            coverUri = work.coverUri
                        )
                        _queueCoverUri.value = work.coverUri
                    }
                }
            }
            PlaybackController.setQueue(resolveAll(items), safeIndex)
        }
    }

    /** 逐个解析条目为可播放项（resolve 失败用原始 path 兜底，保证整队可用） */
    private suspend fun resolveAll(items: List<AudioItem>, coverUri: String? = null): List<PlayableItem> =
        resolveAll(items, List(items.size) { coverUri })

    /** 逐轨封面版（v2.2.33 系列队列：通知/锁屏封面随所属专辑变化） */
    private suspend fun resolveAll(items: List<AudioItem>, covers: List<String?>): List<PlayableItem> {
        val playable = mutableListOf<PlayableItem>()
        for ((index, item) in items.withIndex()) {
            // v5.0：虚拟轨 uri（<整轨>#track_<startMs>）需拆出整轨 uri 解析真实播放地址，裁剪交给 MediaItem
            val wholeUri = com.booklistener.core.VirtualTrackUri.parse(item.path)?.first
            val resolveTarget = if (wholeUri != null) item.copy(path = wholeUri) else item
            val resolved = repo.resolver.resolve(resolveTarget)
                .getOrElse { e ->
                    AppLog.e("resolve ${item.displayName} failed", e)
                    item.path
                }
            // v2.2.34：解析得到的是整轨地址，必须把 #track_ 起点接回去，
            // 否则播放层解析不到裁剪窗口 → 单章按整本时长播（进度条显示整本长度）
            val uri = com.booklistener.core.VirtualTrackUri.reattach(resolved, item.path)
            playable.add(PlayableItem(item, uri, covers.getOrNull(index)))
        }
        return playable
    }

    /**
     * 打开单个本地音频文件（SAF 文件选择器或外部应用 ACTION_VIEW/ACTION_SEND 传入的 content:// Uri）。
     * 元数据（文件名/大小）经 ContentResolver 查询，不依赖 MediaStore，无需额外存储权限。
     */
    fun playUri(uri: Uri) {
        val item = openFileFactory.build(uri)
        playItems(listOf(item), 0)
    }

    // ---- 已添加内容管理 ----

    /**
     * 统一"进入条目视图并加载列表"模板（本地 SAF 扫描 / 网盘目录浏览共用，霰弹收敛 A1）：
     * 保存进度 → 固化基础状态 → 进入条目视图 → IO 加载 → 按播放层队列所属判定是否恢复队列
     * （同条目播放中不打断）→ 就绪不自动播放 → 可选项：自动弹详情 / 扫描后处理（索引/封面）。
     */
    /**
     * 进入文件夹管理的目录视图：仅加载并展示文件列表，不触发任何播放。
     * v2.1.9：删除 enterFolderWithRecord 自动播放——文件夹管理与播放无关，
     * 进入目录只展示内容文件列表，播放只从专辑/搜索入口发起。
     */
    private fun openEntryView(
        entryId: String,
        entryUri: Uri,
        emptyMessageRes: Int,
        loadItems: suspend () -> List<AudioItem>,
        afterLoad: (List<AudioItem>) -> Unit = {}
    ) {
        saveCurrentPlaybackProgress()
        markOpened(entryId)
        _currentFolderUri.value = entryUri
        viewModelScope.launch {
            _inFolderView.value = true
            val items = withContext(Dispatchers.IO) {
                runCatching { loadItems() }
                    .getOrElse { e ->
                        AppLog.e("load entry items failed: $entryId", e)
                        emptyList()
                    }
            }
            _folderItems.value = items
            withContext(Dispatchers.IO) { afterLoad(items) }
            _eventMsg.value = if (items.isEmpty()) getString(emptyMessageRes)
            else getString(MessageCatalog.MSG_FOUND, items.size)
        }
    }

    /** 扫描 SAF 文件夹并固化条目（含封面/文件数/内容索引）。
     *  v2.0.1：添加目录后不再弹出条目视图/专辑视图，停留原地，仅提示"已添加"。 */
    fun scanFolder(treeUri: Uri, showSheet: Boolean = true) {
        // 同步固化基础条目（保证 UI 与兼容 API 立即可见），异步加载后原位补充封面/文件数
        saveFolder(treeUri)
        viewModelScope.launch {
            _scanningEntryId.value = treeUri.toString()
            _scanProgress.value = null
            withContext(Dispatchers.IO) {
                // v2.2.0：扫描统一走 ScanCoordinator（列目录→标签→CUE→写索引）；
                // 已有索引（重复添加）不重复扫描。
                if (loadFromIndex(treeUri.toString(), SourceType.LOCAL) == null) {
                    val result = scanFactory.forLocal().scan(treeUri.toString()) { done, total, currentName, retrying ->
                        _scanProgress.value = ScanProgressState(
                            entryId = treeUri.toString(), scanning = true, done = done, total = total,
                            currentName = currentName, retryingCount = retrying, failedFiles = emptyList()
                        )
                    }
                    // v2.2.21：完成——有失败驻留（失败清单），无失败消失
                    // v2.2.23：终态（驻留/null）直接生效，结尾不再清空 _scanProgress（否则驻留丢失）
                    _scanProgress.value = if (result.failedFiles.isNotEmpty()) {
                        ScanProgressState(
                            entryId = treeUri.toString(), scanning = false, done = result.total, total = result.total,
                            currentName = null, retryingCount = 0, failedFiles = result.failedFiles
                        )
                    } else null
                }
            }
            _scanningEntryId.value = null
            val items = loadFromIndex(treeUri.toString(), SourceType.LOCAL).orEmpty()
            val entry = buildLocalEntry(treeUri, items, _savedEntries.value.firstOrNull { it.id == treeUri.toString() })
            setEntries(entryStore.replace(_savedEntries.value, entry))
            // v2.2.12：添加/打开目录后同步刷新内容文件列表，避免进入时仍是旧空态
            if (_currentManageEntryId == treeUri.toString()) {
                _manageFiles.value = withContext(Dispatchers.IO) { indexStore.load()[treeUri.toString()] ?: emptyList() }
            }
            _eventMsg.value = getString(MessageCatalog.MSG_ADDED, entry.displayName)
            refreshAlbums()
        }
    }

    /** v2.2.12：进入文件夹管理的内容文件列表——索引空则自动触发扫描；
     *  扫描中置 scanningEntryId（UI 显示"正在扫描…"），完成刷新列表，失败经 eventMsg 可见。 */
    fun openManageFolder(entry: SavedEntry) {
        _currentManageEntryId = entry.id
        viewModelScope.launch {
            val id = entry.id
            _scanningEntryId.value = id
            _scanProgress.value = null
            try {
                withContext(Dispatchers.IO) {
                    val existing = indexStore.load()[id].orEmpty()
                    if (existing.isEmpty()) {
                        val result = if (entry.isLocal) {
                            scanFactory.forLocal().scan(id) { done, total, currentName, retrying ->
                                _scanProgress.value = ScanProgressState(
                                    entryId = id, scanning = true, done = done, total = total,
                                    currentName = currentName, retryingCount = retrying, failedFiles = emptyList()
                                )
                            }
                        } else if (entry.sourceType == SourceType.WEBDAV) {
                            scanFactory.forWebDav().scan(entryId = id, rootUri = entry.uri) { done, total, currentName, retrying ->
                                _scanProgress.value = ScanProgressState(
                                    entryId = id, scanning = true, done = done, total = total,
                                    currentName = currentName, retryingCount = retrying, failedFiles = emptyList()
                                )
                            }
                        } else null
                        // v2.2.21：完成——有失败驻留（失败清单），无失败消失
                        // v2.2.23：终态直接生效，结尾不再清空 _scanProgress（否则驻留丢失）
                        if (result != null) {
                            _scanProgress.value = if (result.failedFiles.isNotEmpty()) {
                                ScanProgressState(
                                    entryId = id, scanning = false, done = result.total, total = result.total,
                                    currentName = null, retryingCount = 0, failedFiles = result.failedFiles
                                )
                            } else null
                        }
                    }
                }
            } catch (e: Exception) {
                AppLog.e("scan ${entry.displayName} failed", e)
                _eventMsg.value = getString(MessageCatalog.MSG_SCAN_FAILED, entry.displayName)
            }
            _scanningEntryId.value = null
            _manageFiles.value = withContext(Dispatchers.IO) { indexStore.load()[id] ?: emptyList() }
            refreshAlbums()
        }
    }

    /**
     * v2.2.21：失败清单的「重试」——只重扫这一个文件。
     * 成功 → 从驻留清单移除 + 刷新内容文件列表；失败 → 清单中该项 detail 更新为完整诊断。
     */
    fun rescanManageFile(entry: SavedEntry, uri: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                if (entry.isLocal) {
                    scanFactory.forLocal().rescanFile(entry.id, entry.id, uri)
                } else if (entry.sourceType == SourceType.WEBDAV) {
                    scanFactory.forWebDav().rescanFile(entryId = entry.id, rootUri = entry.uri, uri = uri)
                } else null
            } ?: return@launch
            _scanProgress.value = _scanProgress.value?.let { st ->
                val name = st.failedFiles.firstOrNull { it.uri == uri }?.name ?: uri.substringAfterLast('/')
                val updated = if (result.success) {
                    st.failedFiles.filterNot { it.uri == uri }
                } else {
                    st.failedFiles.map { if (it.uri == uri) it.copy(detail = result.detail ?: it.detail) else it }
                }
                if (updated.isEmpty()) null else st.copy(failedFiles = updated)
            }
            _manageFiles.value = withContext(Dispatchers.IO) { indexStore.load()[entry.id] ?: emptyList() }
            if (result.success) {
                _eventMsg.value = getString(MessageCatalog.MSG_RESCAN_OK, result.displayName ?: uri.substringAfterLast('/'))
            } else {
                _eventMsg.value = getString(MessageCatalog.MSG_RESCAN_FAILED, result.detail ?: "tag parse failed")
            }
            refreshAlbums()
        }
    }

    /** 正在查看内容文件列表的条目 id（scanFolder 完成后据此刷新该列表） */
    private var _currentManageEntryId: String? = null

    /** v1.6.14：从数据库索引读取条目文件清单（按展示序排序后转 AudioItem）；无数据返回 null 由调用方兜底 */
    private suspend fun loadFromIndex(entryId: String, sourceType: SourceType): List<AudioItem>? {
        val files = indexStore.loadEntry(entryId)
        if (files.isEmpty()) return null
        return sortIndexedFiles(files).map { it.toAudioItem(sourceType) }
    }

    /**
     * 进入条目视图时是否需要重新加载播放队列：
     * 队列已就绪（存在可播放内容）且队列所属 == 目标条目 id → false（保持现有会话，播放/暂停均不打断）；
     * 切换文件夹 / 队列未就绪 / 无队列归属 → true（走记录恢复，就绪不自动播放）。
     * v1.6.9：判定源由 isPlaying 改为 queueReady——暂停态点击封面恢复播放是异步的，
     * 旧判定在暂停态恒判重启并覆盖刚恢复的播放（点击暂停封面进详情再次停止播放的根因）。
     */
    /**
     * v2.1.2：队列所属条目 id——ownerId 语义为 "work:<workId>"（作品级进度）时反查来源条目；
     * 非 work: 前缀（文件夹播放/测试挂载）按条目 id 原样返回。纯播放层比较用，不依赖 savedEntries 列表。
     */
    fun queueOwnerEntryId(): String? {
        val ownerId = PlaybackController.currentQueueOwnerId ?: return null
        if (!ownerId.startsWith("work:")) return ownerId
        val workId = ownerId.removePrefix("work:").toLongOrNull() ?: return null
        return runBlocking { appDb.dao().getEntryIdByWorkId(workId) }
    }

    /**
     * v2.1.2：队列所属语义为 "work:<workId>"（作品级进度），需反查到来源条目后与目标条目比较。
     */
    fun shouldRestartOnEnter(targetId: String, isPlaying: Boolean): Boolean =
        !(queueOwnerEntryId() == targetId && PlaybackController.queueReady)

    /**
     * v2.1.2：播放层队列所属 → 来源条目。
     * - ownerId 语义 "work:<workId>"：反查 entry_index（跨条目合并取最小 entryId）
     * - 非 work: 前缀：兼容旧语义直接按条目 id 匹配
     * DB 反查版（事件回调/VM 内部用；组合期请用 queueEntryForDisplay 避免阻塞）。
     */
    fun queueOwnerEntry(): SavedEntry? {
        val ownerId = PlaybackController.currentQueueOwnerId ?: return null
        if (!ownerId.startsWith("work:")) return savedEntryById(ownerId)
        val workId = ownerId.removePrefix("work:").toLongOrNull() ?: return null
        val entryId = runBlocking { appDb.dao().getEntryIdByWorkId(workId) } ?: return null
        return savedEntryById(entryId)
    }

    /** 播放上下文来源条目（内存版，供组合期封面/详情兜底；作品队列时回退当前专辑来源条目） */
    fun queueEntryForDisplay(): SavedEntry? {
        PlaybackController.currentQueueOwnerId?.let { owner ->
            if (!owner.startsWith("work:")) return savedEntryById(owner)
        }
        return _currentAlbum.value?.entryId?.let { savedEntryById(it) }
    }

    /**
     * v2.1.25：封面显示统一取源（全 App 动作条/详情/通知定位共用）：
     * 播放队列封面 → 当前专辑封面 → 条目封面。
     * 保证"正在播放进入专辑列表/上滑动作条/退出专辑视图"后封面不丢、与专辑列表同源。
     */
    fun currentPlaybackCover(): String? =
        _queueCoverUri.value
            ?: _currentAlbum.value?.coverUri
            ?: queueEntryForDisplay()?.coverUri

    /** 按条目 id 查找已添加条目（播放层队列所属 → 定位到对应文件夹） */
    fun savedEntryById(id: String): SavedEntry? =
        _savedEntries.value.firstOrNull { it.id == id }

    /** 打开已添加条目：本地走 SAF 扫描，网盘走数据源目录浏览；showSheet=false 用于启动静默恢复
     *  v1.6.14：优先从 db 索引读取；db 无数据时兜底浏览一次并写库（强制重扫走文件夹管理页刷新） */
    // ---- WebDAV 账号管理（v1.6.25 多账号：列表/添加/编辑/删除/测试） ----

    private fun refreshWebDavAccounts() {
        _webDavAccounts.value = repo.credentialStore.webDavAccounts()
    }

    fun webDavFormUrlChange(v: String) = _webDavForm.update { it.copy(url = v) }
    fun webDavFormUserChange(v: String) = _webDavForm.update { it.copy(user = v) }
    fun webDavFormPassChange(v: String) = _webDavForm.update { it.copy(pass = v) }

    /** 打开"添加账号"空表单 */
    fun startNewWebDavForm() {
        _webDavForm.value = WebDavFormState()
    }

    /** 打开已有账号编辑表单 */
    fun startEditWebDavForm(cred: WebDavCredential) {
        _webDavForm.value = WebDavFormState(
            url = cred.baseUrl,
            user = cred.username,
            pass = cred.password,
            editing = true,
            editingBaseUrl = cred.normalizedUrl
        )
    }

    fun cancelWebDavForm() {
        _webDavForm.value = WebDavFormState()
    }

    fun consumeWebDavSavedMsg() = _webDavForm.update { it.copy(savedMsg = null) }

    /** 保存并测试连接：凭证落盘（v1.6.28：不再自动固化根条目）+ 立即 PROPFIND 验证登录 */
    fun saveAndTestWebDav() {
        val f = _webDavForm.value
        if (f.url.isBlank() || f.user.isBlank() || f.pass.isBlank()) {
            _webDavForm.update { it.copy(savedMsg = getString(R.string.toast_form_required)) }
            return
        }
        val cred = WebDavCredential(f.url.trim(), f.user.trim(), f.pass)
        repo.credentialStore.addWebDavAccount(cred)
        refreshWebDavAccounts()
        _webDavForm.update {
            it.copy(
                editing = true,
                editingBaseUrl = cred.normalizedUrl,
                testing = true,
                testOk = null,
                testResult = null,
                savedMsg = getString(R.string.toast_saved_testing)
            )
        }
        testWebDavWith(cred)
    }

    /** 仅验证当前表单输入能否登录（不落盘、不改条目） */
    fun testWebDavOnly() {
        val f = _webDavForm.value
        if (f.url.isBlank() || f.user.isBlank() || f.pass.isBlank()) {
            _webDavForm.update { it.copy(savedMsg = getString(R.string.toast_fill_required)) }
            return
        }
        val cred = WebDavCredential(f.url.trim(), f.user.trim(), f.pass)
        _webDavForm.update { it.copy(testing = true, testOk = null, testResult = null, savedMsg = null) }
        testWebDavWith(cred)
    }

    private fun testWebDavWith(cred: WebDavCredential) {
        viewModelScope.launch(Dispatchers.IO) {
            val source = WebDavAudioSource { cred }
            val result = source.probeDirectory(cred.baseUrl)
            _webDavForm.update {
                it.copy(
                    testing = false,
                    savedMsg = null,
                    testOk = result.isSuccess,
                    testResult = formatWebDavTestResult(result)
                )
            }
        }
    }

    private fun formatWebDavTestResult(result: Result<Pair<List<AudioItem>, Int>>): String {
        return result.fold(
            onSuccess = { (items, dirs) ->
                when {
                    items.isNotEmpty() -> getString(R.string.toast_login_ok_items, items.size)
                    dirs > 0 -> getString(R.string.toast_login_ok_dirs, dirs)
                    else -> getString(R.string.toast_login_ok_empty)
                }
            },
            onFailure = { e ->
                when (e) {
                    is com.booklistener.core.AudioSourceException.AuthFailed ->
                        getString(R.string.toast_login_failed_401)
                    is com.booklistener.core.AudioSourceException.NetworkLimit ->
                        getString(R.string.toast_conn_failed_429)
                    else -> getString(R.string.toast_conn_failed, e.message ?: e.javaClass.simpleName)
                }
            }
        )
    }

    /** 删除 WebDAV 账号：移除凭证 + 级联清理该账号全部曲目条目（旧根条目 + 固化的文件夹）/索引/进度/封面 */
    fun removeWebDavAccount(baseUrl: String) {
        repo.credentialStore.removeWebDavAccount(baseUrl)
        val prefix = "webdav://" + normalizeWebDavUrl(baseUrl)
        _savedEntries.value.filter { it.id.startsWith(prefix) }
            .forEach { clearSavedEntry(it) }
        refreshWebDavAccounts()
        if (_webDavForm.value.editingBaseUrl == normalizeWebDavUrl(baseUrl)) {
            cancelWebDavForm()
        }
        _eventMsg.value = getString(R.string.toast_account_deleted)
    }

    /**
     * v1.6.28：网盘账号为凭证，不再自动固化为条目；需在文件夹管理中
     * 通过目录树选择具体文件夹固化（addWebDavFolder）。此处仅保留账号。
     */
    fun addWebDavEntry(cred: WebDavCredential) {
        repo.credentialStore.addWebDavAccount(cred)
        refreshWebDavAccounts()
    }

    /** 固化 WebDAV 文件夹条目：folderUrl 为完整目录 URL（账号根或子目录），同一账号可固化多个 */
    fun addWebDavFolder(cred: WebDavCredential, folderUrl: String) {
        val id = webDavFolderEntryId(folderUrl)
        val existing = _savedEntries.value.firstOrNull { it.id == id }
        val name = android.net.Uri.decode(
            folderUrl.trimEnd('/').substringAfterLast('/')
        ).ifEmpty { cred.host }
        val entry = SavedEntry(
            id = id,
            displayName = name,
            uri = folderUrl,
            sourceType = SourceType.WEBDAV,
            coverUri = existing?.coverUri,
            fileCount = existing?.fileCount ?: 0,
            lastPlayedAt = existing?.lastPlayedAt ?: 0L,
            // v1.6.30：作者信息不取自云盘账号（此前会显示成邮箱）；网盘音频作者由 tag 解析落索引
            artist = null,
            lastOpenedAt = existing?.lastOpenedAt ?: 0L
        )
        setEntries(entryStore.upsert(_savedEntries.value, entry))
        // 固化即预扫一次索引（文件夹管理文件列表立即可见；曲目页不聚合网盘）
        prefillWebDavIndex(folderUrl, entry)
    }

    /** WebDAV 文件夹条目 id（v1.6.28）：完整目录 URL 去 scheme 前缀，账号下多个文件夹各自独立 */
    fun webDavFolderEntryId(folderUrl: String): String = "webdav://" + folderUrl

    /** 固化/进入前预扫：扫描协调器全量列目录写索引（含 CUE/时长），完成后刷新曲目分区 */
    private fun prefillWebDavIndex(folderUrl: String, entry: SavedEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                scanFactory.forWebDav().scan(entryId = entry.id, rootUri = folderUrl)
            } catch (_: Exception) {
                // 扫描失败：保留已索引数据，不阻塞固化
            }
            withContext(Dispatchers.Main) { refreshAlbums() }
        }
    }

    fun openSavedEntry(entry: SavedEntry) {
        if (entry.isLocal) {
            scanFolder(Uri.parse(entry.uri))
            return
        }
        if (entry.sourceType == SourceType.WEBDAV) {
            // 目录导航：进入网盘条目时重置到根目录
            _webDavPathStack.value = emptyList()
            _webDavDirs.value = emptyList()
        }
        openEntryView(
            entryId = entry.id,
            entryUri = Uri.parse(entry.id),
            emptyMessageRes = MessageCatalog.EMPTY_DIR_AUDIO,
            loadItems = {
                when (entry.sourceType) {
                    // 网盘目录会变化：每次进入直接 PROPFIND（子目录实时可见），同时写索引供专辑聚合
                    SourceType.WEBDAV -> {
                        val (dirs, list) = repo.listWebDavDirEntries(entry.uri).getOrThrow()
                        _webDavDirs.value = dirs
                        val cues = repo.listWebDavCueFiles(entry.uri).getOrDefault(emptyList())
                        indexStore.save(entry.id, list.map { it.toIndexedFile() }, cues)
                        list
                    }
                    else -> loadFromIndex(entry.id, entry.sourceType) ?: run {
                        val items = repo.listDirectory(entry.sourceType, entry.uri).getOrThrow()
                        indexStore.save(entry.id, items.map { it.toIndexedFile() })
                        items
                    }
                }
            }
        )
    }

    // ---- WebDAV 目录导航（v1.6.27；v1.6.28 基于完整 URL 逐层浏览）----

    /** 进入 WebDAV 子目录：路径栈 push 并加载该目录内容（不自动播放、不固化条目） */
    fun enterWebDavDir(href: String) {
        _webDavPathStack.update { it + href }
        loadWebDavDirContent(href)
    }

    /** 返回 WebDAV 上一级目录；已在根目录时退出条目视图 */
    fun backWebDavDirOrExit() {
        val stack = _webDavPathStack.value
        if (stack.isEmpty()) {
            exitFolderView()
            return
        }
        val newStack = stack.dropLast(1)
        _webDavPathStack.value = newStack
        // 上一级 = 栈顶（栈空 = 条目根目录 URL）
        val parent = newStack.lastOrNull() ?: _currentFolderUri.value?.toString()?.removePrefix("webdav://").orEmpty()
        if (parent.isEmpty()) return
        loadWebDavDirContent(parent)
    }

    private fun loadWebDavDirContent(url: String) {
        viewModelScope.launch {
            val (dirs, items) = withContext(Dispatchers.IO) {
                runCatching { repo.listWebDavDirEntries(url).getOrThrow() }
                    .getOrElse { e ->
                        AppLog.e("load webdav dir failed: $url", e)
                        emptyList<WebDavDirEntry>() to emptyList<AudioItem>()
                    }
            }
            _webDavDirs.value = dirs
            _folderItems.value = items
            _eventMsg.value = if (dirs.isEmpty() && items.isEmpty())
                getString(MessageCatalog.EMPTY_DIR_AUDIO)
            else
                getString(MessageCatalog.MSG_FOUND, items.size)
        }
    }

    // ---- WebDAV 文件夹选择器（v1.6.28：文件夹管理 → 添加 → 网盘目录树选文件夹固化）----

    private val _pickerUrl = MutableStateFlow<String?>(null)
    val pickerUrl: StateFlow<String?> = _pickerUrl.asStateFlow()
    private val _pickerStack = MutableStateFlow<List<String>>(emptyList())
    val pickerStack: StateFlow<List<String>> = _pickerStack.asStateFlow()
    private val _pickerDirs = MutableStateFlow<List<WebDavDirEntry>>(emptyList())
    val pickerDirs: StateFlow<List<WebDavDirEntry>> = _pickerDirs.asStateFlow()
    private val _pickerItems = MutableStateFlow<List<AudioItem>>(emptyList())
    val pickerItems: StateFlow<List<AudioItem>> = _pickerItems.asStateFlow()
    private val _pickerLoading = MutableStateFlow(false)
    val pickerLoading: StateFlow<Boolean> = _pickerLoading.asStateFlow()

    /** 进入网盘目录选择器：从账号根目录开始浏览（账号已在凭证库） */
    fun openWebDavPicker(cred: WebDavCredential) {
        _pickerStack.value = emptyList()
        loadPickerDir(cred.baseUrl)
    }

    /** 选择器进入子目录 */
    fun enterPickerDir(href: String) {
        _pickerStack.update { it + href }
        loadPickerDir(href)
    }

    /** 选择器返回上一级（根目录时清空回到账号列表，由 UI 处理关闭） */
    fun backPickerDir() {
        val stack = _pickerStack.value
        if (stack.isEmpty()) {
            _pickerUrl.value = null
            _pickerDirs.value = emptyList()
            _pickerItems.value = emptyList()
            return
        }
        val newStack = stack.dropLast(1)
        _pickerStack.value = newStack
        loadPickerDir(newStack.lastOrNull() ?: _pickerUrl.value.orEmpty())
    }

    /** 保存选择器当前目录为固化条目（凭证复用账号库） */
    fun savePickerFolder(cred: WebDavCredential) {
        val url = _pickerUrl.value ?: cred.baseUrl
        addWebDavFolder(cred, url)
        closePicker()
    }

    /** 关闭选择器并清理状态 */
    fun closePicker() {
        _pickerUrl.value = null
        _pickerStack.value = emptyList()
        _pickerDirs.value = emptyList()
        _pickerItems.value = emptyList()
    }

    private fun loadPickerDir(url: String) {
        _pickerLoading.value = true
        _pickerUrl.value = url
        viewModelScope.launch {
            val (dirs, items) = withContext(Dispatchers.IO) {
                runCatching { repo.listWebDavDirEntries(url).getOrThrow() }
                    .getOrElse { e ->
                        AppLog.e("load webdav picker dir failed: $url", e)
                        emptyList<WebDavDirEntry>() to emptyList<AudioItem>()
                    }
            }
            _pickerDirs.value = dirs
            _pickerItems.value = items
            _pickerLoading.value = false
        }
    }

    /**
     * 杀后台重启恢复（v2.0.1）：定位最近播放条目，仅恢复其播放上下文
     * （上次专辑队列 + 播放进度），停留在主页专辑列表——不再进入条目/专辑视图、不弹详情。
     * 扫描在 IO 线程异步执行；未播放过任何条目则不做任何事。
     */
    private fun restoreLastSession() {
        val recent = LastSessionLogic.pickRecent(_savedEntries.value) ?: return
        resumePlaybackOfEntry(recent)
    }

    /**
     * v2.0.1：仅恢复条目的播放上下文（上次作品队列 + 进度），不进入任何视图。
     * v4.0：作品化——取该条目最近播放过的作品（works.lastPlayedAt 最新）恢复，不猜测专辑名。
     */
    private fun resumePlaybackOfEntry(entry: SavedEntry) {
        val entryId = entry.id
        if (!shouldRestartOnEnter(entryId, PlaybackController.state.value.isPlaying)) return
        saveCurrentPlaybackProgress()
        val work = runBlocking { appDb.dao().getWorksByEntry(entryId) }
            .maxByOrNull { it.lastPlayedAt } ?: return
        viewModelScope.launch {
            val all = withContext(Dispatchers.IO) { albumStore.allSongs(work.id) }
            if (all.isEmpty()) return@launch
            val items = all.map { it.toAudioItem(entry.sourceType) }
            val record = workStore.load(work.id)
            val (startIndex, startPos) = FolderProgressLogic.resolveStart(items, record)
            lastSavedIndex = startIndex
            lastSavedUri = items.getOrNull(startIndex)?.path
            val albumCount = runBlocking { appDb.dao().getWorksByEntry(entryId) }.size.coerceAtLeast(1)
            // v2.1.24：队列封面 = 作品封面优先（works.coverUri，与专辑列表/通知栏同源），缺失回退条目封面
            val cover = work.coverUri ?: coverManager.resolveAlbumCover(entry.coverUri, albumCount, all.firstOrNull()?.uri)
            _queueCoverUri.value = cover
            MediaPlayService.start(getApplication())
            PlaybackController.prepareFolder(resolveAll(items, coverUri = cover), startIndex, startPos, "work:${work.id}")
            refreshAlbums()
        }
    }

    /**
     * 删除已添加条目（含内容索引、本地封面缓存；无引用作品连同其进度由 cleanupOrphanWorks 收敛）。
     * v2.2.3：被删条目正在播放时清空队列停止播放；删除后刷新主页专辑列表（专辑即时消失）。
     */
    fun clearSavedEntry(entry: SavedEntry) {
        // 正在播放判定：队列归属维度是 workId（SPECS §二.1），被删条目作品集内 → 清空队列
        val entryWorkIds = runBlocking { appDb.dao().getWorksByEntry(entry.id) }.map { it.id }.toSet()
        val currentWorkId = resolveCurrentWorkId(
            PlaybackController.currentQueueOwnerId,
            PlaybackController.state.value.currentItem?.path
        )
        if (currentWorkId != null && currentWorkId in entryWorkIds) {
            PlaybackController.clearQueue()
        }
        setEntries(entryStore.remove(_savedEntries.value, entry.id))
        indexStore.remove(entry.id)
        if (entry.coverUri?.startsWith("file://") == true) {
            runCatching { File(Uri.parse(entry.coverUri).path!!).delete() }
        }
        // 主页专辑列表移除该条目作品（孤儿作品/进度已在 entryStore.remove 内清理）
        refreshAlbums()
        // 搜索结果若正显示该条目作品，一并移除（索引已删）
        if (_searchQuery.value.isNotBlank()) onSearchQueryChange(_searchQuery.value)
    }

    /**
     * 添加网盘源条目（v1.6.25：多账号后 WebDAV 走 addWebDavEntry 选账号；本方法仅兼容旧调用，
     * WEBDAV 分支取第一个已配置账号）。
     */
    fun addCloudSource(type: SourceType) {
        val ok = when (type) {
            SourceType.WEBDAV -> repo.credentialStore.webDavAccounts().isNotEmpty()
            SourceType.ALIYUN -> repo.aliyunAuth.isAuthorized()
            else -> false
        }
        if (!ok) {
            _eventMsg.value = getString(R.string.toast_need_cloud_config, cloudDisplayName(type))
            return
        }
        when (type) {
            SourceType.WEBDAV -> {
                // v1.6.28：网盘不再自动固化根条目，改由文件夹管理目录树选文件夹
                _eventMsg.value = getString(R.string.toast_pick_cloud_folder)
            }
            SourceType.ALIYUN -> {
                val entry = SavedEntry(
                    id = "aliyun://root",
                    displayName = cloudDisplayName(type),
                    uri = "",
                    sourceType = type
                )
                setEntries(entryStore.upsert(_savedEntries.value, entry))
                _eventMsg.value = getString(R.string.toast_added, entry.displayName)
            }
            else -> return
        }
    }

    // ---- 兼容旧 API（DirectoryScreen 旧测试依赖，语义不变）----

    /** 固化本地文件夹（多个，重复保存不生效），最新保存的排在最前 */
    fun saveFolder(uri: Uri) {
        val current = _savedEntries.value
        if (current.any { it.id == uri.toString() }) return
        val entry = SavedEntry(
            id = uri.toString(),
            displayName = folderDisplayName(uri),
            uri = uri.toString(),
            sourceType = SourceType.LOCAL
        )
        setEntries(entryStore.upsert(current, entry))
    }

    /** 删除指定固化文件夹，其余保留；联动删除该文件夹的播放进度记录 */
    fun clearSavedFolder(uri: Uri) {
        val entry = _savedEntries.value.find { it.id == uri.toString() } ?: return
        clearSavedEntry(entry)
    }

    /** 从固化文件夹直接进入（无需重新选择） */
    fun openSavedFolder(uri: Uri) {
        scanFolder(uri)
    }

    // ---- 搜索 ----

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
        _searchResults.value = searchEntries(query, _savedEntries.value, indexStore.load())
    }

    // ---- 播放进度 ----

    /** 消费弹层请求（由 MainScreen 在弹出后调用复位） */
    fun consumePlayerSheetRequest() {
        _requestPlayerSheet.value = false
    }

    /** 按当前曲目保存作品进度（v4.0：锚点 = 曲目 uri 反查 workId + 内容引用） */
    fun saveCurrentPlaybackProgress() {
        val st = PlaybackController.state.value
        if (st.queueIndex < 0 || st.currentItem == null) return
        val path = st.currentItem.path
        saveWorkProgress(path, st.queueIndex, st.positionMs)
        lastSavedIndex = st.queueIndex
        lastSavedUri = path
    }

    /** 保存作品进度：曲目 uri 反查 workId（找不到作品的单曲播放不存） */
    private fun saveWorkProgress(path: String, orderIndex: Int, positionMs: Long) {
        val workId = workStore.workIdForUri(path) ?: return
        workStore.save(workId, path, orderIndex, positionMs, matchMode = 1)
    }

    /** 播放开始时标记当前作品"已播放过"（节流；支撑最近播放分区） */
    private fun markCurrentWorkPlayed(path: String) {
        val workId = workStore.workIdForUri(path) ?: return
        if (lastMarkedWorkId == workId) return
        lastMarkedWorkId = workId
        workStore.touchPlayed(workId, System.currentTimeMillis())
    }

    /** 播放开始时把当前条目标记为"已播放过"（更新 lastPlayedAt，支撑最近播放排序） */
    private fun markCurrentEntryPlayed() {
        val currentId = _currentFolderUri.value?.toString() ?: return
        if (lastMarkedEntryId == currentId) return
        lastMarkedEntryId = currentId
        setEntries(
            entryStore.touchLastPlayed(
                _savedEntries.value, currentId, System.currentTimeMillis()
            )
        )
    }

    /** 进入条目视图时记录"最近打开"（更新 lastOpenedAt，支撑杀后台恢复到浏览过的会话） */
    private fun markOpened(id: String) {
        setEntries(
            entryStore.touchOpened(_savedEntries.value, id, System.currentTimeMillis())
        )
    }

    /** 退出条目视图（退出前保存当前进度） */
    fun exitFolderView() {
        saveCurrentPlaybackProgress()
        _webDavPathStack.value = emptyList()
        _webDavDirs.value = emptyList()
        _inFolderView.value = false
        _folderItems.value = emptyList()
        _currentFolderUri.value = null
        _currentAlbum.value = null
    }

    /** 退出专辑视图（返回曲目主界面并刷新专辑分区） */
    fun exitAlbumView() {
        exitFolderView()
        refreshAlbums()
    }

    // ---- 文件夹管理：文件列表（v1.7.0，db 加载）----

    private val _manageFiles = MutableStateFlow<List<IndexedFile>?>(null)
    val manageFiles: StateFlow<List<IndexedFile>?> = _manageFiles.asStateFlow()

    fun loadManageFiles(entryId: String) {
        viewModelScope.launch {
            _manageFiles.value = withContext(Dispatchers.IO) {
                indexStore.load()[entryId] ?: emptyList()
            }
        }
    }

    fun clearManageFiles() {
        _manageFiles.value = null
    }

    // ---- v5.0：内容文件列表 .cue 行点击 → 虚拟轨列表（纯浏览，不关联播放） ----

    /** 虚拟轨浏览弹层状态：cue 名 + 该 cue 的虚拟轨（按轨号排序；退化/无轨时空列表） */
    data class VirtualTrackSheetState(
        val cueName: String,
        val tracks: List<com.booklistener.core.IndexedFile>
    )

    private val _virtualTrackSheet = MutableStateFlow<VirtualTrackSheetState?>(null)
    val virtualTrackSheet: StateFlow<VirtualTrackSheetState?> = _virtualTrackSheet.asStateFlow()

    /**
     * 点击 .cue 行：按 cue_sheets 关联的作品查虚拟轨（db，不重新解析）。
     * 同作品可能并存多 cue（同名专辑）→ 用 rawName 前缀（"cue显示名#轨号"）精确过滤本 cue 的轨。
     */
    fun openVirtualTracks(cueUri: String, cueName: String) {
        viewModelScope.launch {
            val tracks = withContext(Dispatchers.IO) {
                val sheet = appDb.dao().getCueSheetByUri(cueUri)
                if (sheet?.workId == null) {
                    emptyList()
                } else {
                    val cueBase = cueName.substringBeforeLast('.')
                    appDb.dao().listVirtualTracksByWork(sheet.workId)
                        .map { com.booklistener.core.IndexedFile.fromEntity(it) }
                        .filter { (it.rawName ?: "").startsWith("$cueBase#") }
                        .sortedBy { it.track ?: Int.MAX_VALUE }
                }
            }
            _virtualTrackSheet.value = VirtualTrackSheetState(cueName, tracks)
        }
    }

    fun dismissVirtualTracks() {
        _virtualTrackSheet.value = null
    }

    /**
     * 刷新条目数据库（v1.6.3，文件夹管理文件列表"刷新"按钮）：
     * 重读该条目全部文件（本地重扫文件头/网盘重列目录）→ 重建内容索引（标签/时长/原始文件名）
     * → 本地条目重算封面与作者（保留 lastPlayedAt/lastOpenedAt/进度）→ 刷新专辑聚合与当前文件列表。
     * v1.6.28 修复：网盘刷新曾走占位 source（无凭证）导致 AuthFailed 后空列表清空索引。
     */
    fun refreshEntry(entry: SavedEntry) {
        viewModelScope.launch {
            // v2.2.23：刷新与新增共用进度链路——置 scanningEntryId + onProgress → _scanProgress
            _scanningEntryId.value = entry.id
            _scanProgress.value = null
            // v2.2.0：刷新统一走 ScanCoordinator（实时列目录→更新索引），本地/网盘一致
            withContext(Dispatchers.IO) {
                try {
                    val result = if (entry.isLocal) {
                        scanFactory.forLocal().scan(entry.id) { done, total, currentName, retrying ->
                            _scanProgress.value = ScanProgressState(
                                entryId = entry.id, scanning = true, done = done, total = total,
                                currentName = currentName, retryingCount = retrying, failedFiles = emptyList()
                            )
                        }
                    } else if (entry.sourceType == SourceType.WEBDAV) {
                        scanFactory.forWebDav().scan(entryId = entry.id, rootUri = entry.uri) { done, total, currentName, retrying ->
                            _scanProgress.value = ScanProgressState(
                                entryId = entry.id, scanning = true, done = done, total = total,
                                currentName = currentName, retryingCount = retrying, failedFiles = emptyList()
                            )
                        }
                    } else null
                    // v2.2.23：终态——有失败驻留贴行，无失败消失（与新增一致）
                    if (result != null) {
                        _scanProgress.value = if (result.failedFiles.isNotEmpty()) {
                            ScanProgressState(
                                entryId = entry.id, scanning = false, done = result.total, total = result.total,
                                currentName = null, retryingCount = 0, failedFiles = result.failedFiles
                            )
                        } else null
                    }
                } catch (e: Exception) {
                    AppLog.e("refresh entry failed: ${entry.id}", e)
                    _scanProgress.value = null
                }
            }
            _scanningEntryId.value = null
            if (entry.isLocal) {
                val items = indexStore.loadEntry(entry.id).map { it.toAudioItem(SourceType.LOCAL) }
                val newEntry = buildLocalEntry(Uri.parse(entry.uri), items, prev = entry)
                setEntries(entryStore.replace(_savedEntries.value, newEntry))
            }
            refreshAlbums()
            loadManageFiles(entry.id)
            val count = indexStore.loadEntry(entry.id).size
            _eventMsg.value = getString(MessageCatalog.MSG_REFRESHED, count)
        }
    }

    /**
     * 存量归一化：v1.7.0 前 folderDisplayName 会提取出 "BOOK/哈利·波特与魔法石" 这类路径名，
     * 导致无 tag 时专辑名兜底成路径。启动时对 local 条目按新规则重算并逐条写回。
     */
    private fun normalizeFolderDisplayNames() {
        var list = _savedEntries.value
        val toFix = list.filter { entry ->
            entry.isLocal && entry.displayName != folderDisplayName(Uri.parse(entry.uri))
        }
        if (toFix.isEmpty()) return
        toFix.forEach { entry ->
            list = entryStore.replace(list, entry.copy(displayName = folderDisplayName(Uri.parse(entry.uri))))
        }
        setEntries(list)
    }

    /** v1.6.30：存量网盘条目曾把云盘账号邮箱写入 artist，启动清空并写回（显示层不再出现账号） */
    private fun cleanStaleWebDavArtist() {
        var list = _savedEntries.value
        val toFix = list.filter { it.sourceType == SourceType.WEBDAV && it.artist != null }
        if (toFix.isEmpty()) return
        toFix.forEach { entry ->
            list = entryStore.replace(list, entry.copy(artist = null))
        }
        setEntries(list)
    }

    // ---- 封面 ----

    /**
     * 构建本地条目：目录名 + 封面（文件夹图片优先 → 首曲内嵌封面 → 无）+ 文件数 + 作者（首曲元数据）。
     * 在 IO 线程调用；内嵌封面/作者仅本地 SAF 文件可提取。
     * prev 为扫描前的原条目：必须保留其 lastPlayedAt/lastOpenedAt（用户行为数据），
     * 否则清后台重启后的 replace 会把"正在播放"条目清零成"尚未播放"。
     */
    private fun buildLocalEntry(treeUri: Uri, items: List<AudioItem>, prev: SavedEntry? = null): SavedEntry {
        val uriStr = treeUri.toString()
        // v2.1.13：多专辑文件夹不设 entry 封面（Q14），避免跨子文件夹串图；
        // 单专辑文件夹才提取文件夹图片/首曲内嵌封面
        val albumCount = coverManager.albumCountOf(items)
        val cover = if (albumCount <= 1) {
            coverManager.resolveFolderCover(uriStr, items.firstOrNull()?.path)
        } else null
        val artist = coverManager.resolveArtist(items.firstOrNull()?.path)
        return SavedEntry(
            id = uriStr,
            displayName = folderDisplayName(treeUri),
            uri = uriStr,
            sourceType = SourceType.LOCAL,
            coverUri = cover,
            fileCount = items.size,
            artist = artist,
            lastPlayedAt = prev?.lastPlayedAt ?: 0L,
            lastOpenedAt = prev?.lastOpenedAt ?: 0L
        )
    }

    // ---- SAF 查询 ----

    /** v5.0：读 SAF 文件文本（.cue 解析用；v2.1.4 自动编码探测，GBK/GB18030 中文 cue 不乱码） */
    private fun readSafText(uri: String): String? = runCatching {
        getApplication<Application>().contentResolver
            .openInputStream(android.net.Uri.parse(uri))
            ?.use { CueTextDecoder.decode(it.readBytes()) }
    }.getOrNull()

    /** SAF 树目录的子项查询（ContentResolver，DocumentsContract 规范） */
    private fun queryFolderChildren(treeUriStr: String, parentDocId: String): List<FolderEntry> {
        val treeUri = Uri.parse(treeUriStr)
        val queryUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        val result = mutableListOf<FolderEntry>()
        val resolver = getApplication<Application>().contentResolver
        resolver.query(queryUri, projection, null, null, null)?.use { c ->
            val idIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            while (c.moveToNext()) {
                val mime = c.getString(mimeIdx) ?: ""
                result.add(
                    FolderEntry(
                        displayName = c.getString(nameIdx) ?: "",
                        mimeType = mime,
                        docId = c.getString(idIdx) ?: "",
                        isDirectory = DocumentsContract.Document.MIME_TYPE_DIR == mime,
                        size = if (sizeIdx >= 0) c.getLong(sizeIdx) else 0L
                    )
                )
            }
        }
        return result
    }

    fun togglePlayPause() {
        PlaybackController.togglePlayPause()
        // 暂停瞬间立即保存当前位置（缩小 5s 节流窗口的丢失范围）
        if (!PlaybackController.state.value.isPlaying) saveCurrentPlaybackProgress()
    }
    fun seekTo(ms: Long) = PlaybackController.seekTo(ms)
    fun next() = PlaybackController.next()
    fun previous() = PlaybackController.previous()

    fun clearCache() {
        viewModelScope.launch {
            repo.clearCache()
            _eventMsg.value = getString(R.string.toast_cache_cleared)
        }
    }

    fun cacheCurrentItem() {
        val item = playbackState.value.currentItem ?: return
        viewModelScope.launch {
            val result = repo.cacheItem(item)
            _eventMsg.value = if (result.isSuccess) getString(R.string.toast_cached)
            else getString(R.string.toast_cache_failed, result.exceptionOrNull()?.message)
        }
    }

    fun consumeEvent() {
        _eventMsg.update { null }
    }

    /** v2.0.14 国际化：VM 内取本地化文案（遮蔽 Context.getString，统一从 application 取） */
    private fun getString(resId: Int, vararg args: Any?): String =
        getApplication<Application>().getString(resId, *args)

    private fun cloudDisplayName(type: SourceType): String = when (type) {
        SourceType.WEBDAV -> "WebDAV"
        SourceType.ALIYUN -> getString(R.string.source_aliyun)
        SourceType.LOCAL -> getString(R.string.source_local)
    }
}
