package com.booklistener.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.material3.RadioButton
import androidx.compose.ui.res.stringResource
import androidx.core.os.LocaleListCompat
import com.booklistener.R
import com.booklistener.ui.icons.AppIcons

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

/**
 * 设置页（v1.5.1）：顶层"文件夹管理"入口（点开列举已添加内容并提供删除、右上角"+"添加），
 * 下接网盘配置 / 缓存管理 / 关于信息。
 */
@Composable
fun SettingsScreen(
    viewModel: PlayerViewModel
) {
    var showCloud by remember { mutableStateOf(false) }
    var showFolderManage by remember { mutableStateOf(false) }
    var showGlobalSleep by remember { mutableStateOf(false) }
    var showCache by remember { mutableStateOf(false) }
    var showTheme by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showScheduled by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    if (showGlobalSleep) {
        // 系统返回键：全局定时关闭 → 设置主页
        BackHandler(onBack = { showGlobalSleep = false })
        val globalMinutes by viewModel.globalSleepMinutes.collectAsStateWithLifecycle()
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { showGlobalSleep = false }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.nav_back),
                        modifier = Modifier.size(28.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.settings_timer_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            Text(
                text = stringResource(R.string.settings_timer_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            SettingsContentCard {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    listOf(0, 15, 30, 45, 60).forEachIndexed { index, minutes ->
                        val selected = globalMinutes == minutes
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setGlobalSleepMinutes(minutes)
                                    showGlobalSleep = false
                                }
                                .padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = when (minutes) {
                                    0 -> stringResource(R.string.common_off)
                                    else -> stringResource(R.string.common_minutes, minutes)
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) {
                                Text(
                                    text = stringResource(R.string.settings_timer_current),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        if (index != listOf(0, 15, 30, 45, 60).lastIndex) {
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
        return
    }

    if (showCloud) {
        // 系统返回键：网盘配置页 → 设置主页
        BackHandler(onBack = { showCloud = false })
        CloudConfigScreen(viewModel = viewModel, onBack = { showCloud = false })
        return
    }

    if (showScheduled) {
        // 系统返回键：定时播放子页 → 设置主页（v2.2.26）
        BackHandler(onBack = { showScheduled = false })
        ScheduledPlaybackScreen(viewModel = viewModel, onBack = { showScheduled = false })
        return
    }

    if (showFolderManage) {
        // 系统返回键：文件夹管理页 → 设置主页
        BackHandler(onBack = { showFolderManage = false })
        FolderManageScreen(viewModel = viewModel, onBack = { showFolderManage = false })
        return
    }

    if (showCache) {
        // 系统返回键：缓存管理子页 → 设置主页
        BackHandler(onBack = { showCache = false })
        val fullFileCache by viewModel.fullFileCacheEnabled.collectAsStateWithLifecycle()
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { showCache = false }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.nav_back),
                        modifier = Modifier.size(28.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.settings_cache_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            SettingsContentCard {
                Column(modifier = Modifier.padding(vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_cache_full),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = stringResource(R.string.settings_cache_full_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = fullFileCache,
                            onCheckedChange = { viewModel.setFullFileCacheEnabled(it) }
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_cache_limit),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                viewModel.clearCache()
                            }
                        },
                        modifier = Modifier.padding(top = 12.dp)
                    ) {
                        Text(stringResource(R.string.settings_cache_clear_all))
                    }
                }
            }
        }
        return
    }

    if (showAbout) {
        // 系统返回键：关于子页 → 设置主页
        BackHandler(onBack = { showAbout = false })
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { showAbout = false }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.nav_back),
                        modifier = Modifier.size(28.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.settings_about_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            SettingsContentCard {
                Column(modifier = Modifier.padding(vertical = 16.dp)) {
                    Text(
                        text = "BookListener v${currentVersionName()}",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = stringResource(R.string.settings_about_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }
        return
    }

    if (showTheme) {
        // v2.1.19：主题子页（设计统一：返回箭头 + 标题 + 说明 + 分区块配置）。
        // 单页三区块：外观模式（白天/黑夜/自动）/ 玻璃效果 / 语言，区块间 HorizontalDivider。
        BackHandler(onBack = { showTheme = false })
        val glassActionBar by viewModel.glassActionBar.collectAsStateWithLifecycle()
        val glassPlayerPanel by viewModel.glassPlayerPanel.collectAsStateWithLifecycle()
        val appearanceMode by viewModel.appearanceMode.collectAsStateWithLifecycle()
        val currentTag = remember { AppCompatDelegate.getApplicationLocales().toLanguageTags() }
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { showTheme = false }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.nav_back),
                        modifier = Modifier.size(28.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.settings_theme_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            Text(
                text = stringResource(R.string.settings_theme_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            // ---- 区块一：外观模式（白天/黑夜/自动） ----
            SettingsContentCard {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    Text(
                        text = stringResource(R.string.appearance_mode_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                    Text(
                        text = stringResource(R.string.appearance_mode_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val modeOptions = listOf(
                        AppearanceMode.LIGHT to stringResource(R.string.appearance_light),
                        AppearanceMode.DARK to stringResource(R.string.appearance_dark),
                        AppearanceMode.FOLLOW_SYSTEM to stringResource(R.string.appearance_auto)
                    )
                    SettingsTriSelector(
                        options = listOf(
                            TriOption(AppIcons.Sun, modeOptions[0].second),
                            TriOption(AppIcons.Moon, modeOptions[1].second),
                            TriOption(AppIcons.AutoLoop, modeOptions[2].second)
                        ),
                        selectedIndex = modeOptions.indexOfFirst { it.first == appearanceMode }.coerceAtLeast(0),
                        onSelect = { index ->
                            viewModel.setAppearanceMode(modeOptions[index].first)
                        }
                    )
                }
            }

            // ---- 区块二：玻璃效果（沿用两开关，逻辑零改动） ----
            SettingsContentCard {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_glass_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_glass_action_bar), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = stringResource(R.string.settings_glass_action_bar_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = glassActionBar, onCheckedChange = { viewModel.setGlassActionBar(it) })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_glass_player_panel), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = stringResource(R.string.settings_glass_player_panel_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = glassPlayerPanel, onCheckedChange = { viewModel.setGlassPlayerPanel(it) })
                    }
                }
            }

            // ---- 区块三：语言（沿用三态，逻辑零改动） ----
            SettingsContentCard {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_language_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                    val langOptions = listOf(
                        "" to stringResource(R.string.language_follow_system),
                        "zh" to stringResource(R.string.language_zh),
                        "en" to stringResource(R.string.language_en)
                    )
                    langOptions.forEachIndexed { index, (tag, label) ->
                        val selected = currentTag == tag
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    AppCompatDelegate.setApplicationLocales(
                                        if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList()
                                        else LocaleListCompat.forLanguageTags(tag)
                                    )
                                }
                                .padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            RadioButton(selected = selected, onClick = null)
                        }
                        if (index != langOptions.lastIndex) {
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        // v1.6.7：全局睡眠定时分钟（主页显示当前值）
        val globalMinutes by viewModel.globalSleepMinutes.collectAsStateWithLifecycle()

        // ---- 资料源 ----
        SettingsGroupCard(title = stringResource(R.string.settings_group_source)) {
            SettingsNavRow(
                icon = AppIcons.Folder,
                title = stringResource(R.string.settings_folders_row),
                desc = stringResource(R.string.settings_folders_row_desc),
                onClick = { showFolderManage = true }
            )
            SettingsNavRow(
                icon = AppIcons.Cloud,
                title = stringResource(R.string.settings_cloud_row),
                desc = stringResource(R.string.settings_cloud_row_desc),
                onClick = { showCloud = true }
            )
        }

        // ---- 播放与外观 ----
        SettingsGroupCard(title = stringResource(R.string.settings_group_playback)) {
            SettingsNavRow(
                icon = AppIcons.Timer,
                title = stringResource(R.string.settings_timer_title),
                desc = {
                    if (globalMinutes <= 0) stringResource(R.string.settings_timer_row_off)
                    else stringResource(R.string.settings_timer_row_on, globalMinutes)
                },
                onClick = { showGlobalSleep = true }
            )
            val scheduledPlan by viewModel.scheduledPlan.collectAsStateWithLifecycle()
            SettingsNavRow(
                icon = AppIcons.Alarm,
                title = stringResource(R.string.settings_scheduled_row),
                desc = {
                    when {
                        scheduledPlan.enabled && scheduledPlan.invalid ->
                            stringResource(R.string.scheduled_invalid_target)
                        scheduledPlan.enabled ->
                            stringResource(R.string.settings_scheduled_row_on, scheduledPlan.timeLabel())
                        else -> stringResource(R.string.settings_scheduled_row_off)
                    }
                },
                onClick = { showScheduled = true }
            )
            SettingsNavRow(
                icon = AppIcons.Palette,
                title = stringResource(R.string.settings_theme_row),
                desc = stringResource(R.string.settings_theme_row_desc),
                onClick = { showTheme = true }
            )
            SettingsNavRow(
                icon = AppIcons.Storage,
                title = stringResource(R.string.settings_cache_row),
                desc = stringResource(R.string.settings_cache_row_desc),
                onClick = { showCache = true }
            )
        }

        // ---- 关于 ----
        SettingsGroupCard(title = stringResource(R.string.settings_group_about)) {
            SettingsNavRow(
                icon = AppIcons.Info,
                title = stringResource(R.string.settings_about_row),
                desc = stringResource(R.string.settings_about_row_desc),
                onClick = { showAbout = true }
            )
        }
    }
}

/**
 * 分组卡片：分区标题 + surfaceContainer 圆角卡片，卡片内为设置入口行。
 */
@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 6.dp)
    )
    SettingsContentCard(content = content)
}

/**
 * 子页内容卡片：无分区标题，surfaceContainer 圆角卡片承载子页配置项（v2.1.21 设置子页统一）。
 */
@Composable
private fun SettingsContentCard(
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            content()
        }
    }
}

/**
 * 设置入口行：左侧线性图标 + 主文字 + 副说明 + 右箭头，行间细分隔线（最后一行除外）。
 */
@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    desc: String,
    onClick: () -> Unit
) {
    SettingsNavRow(icon = icon, title = title, desc = { desc }, onClick = onClick)
}

/**
 * 设置入口行（desc 支持动态计算，如睡眠定时显示当前分钟数）。
 */
@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    desc: @Composable () -> String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.onSurface
        )
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = desc(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = title
        )
    }
    HorizontalDivider()
}

/** 读取当前安装版本名（用于确认是否为最新构建，避免新旧包混淆） */
@Composable
private fun currentVersionName(): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "?"
    }
}

/**
 * 定时播放子页（v2.2.26，spec: scheduled-playback）。
 * 结构对齐缓存子页：返回箭头 + 标题（titleMedium）+ 说明 + 配置项卡片；
 * 主页只列入口，开关放在子页内。
 */
@Composable
private fun ScheduledPlaybackScreen(viewModel: PlayerViewModel, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val plan by viewModel.scheduledPlan.collectAsStateWithLifecycle()
    val works by viewModel.scheduledWorks.collectAsStateWithLifecycle()
    val granted by viewModel.exactAlarmGranted.collectAsStateWithLifecycle()
    val notificationsOn by viewModel.notificationsEnabled.collectAsStateWithLifecycle()
    val nextAt by viewModel.scheduledNextAt.collectAsStateWithLifecycle()
    val lastRun by viewModel.scheduledLastRun.collectAsStateWithLifecycle()
    var pickingWork by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    // 从系统设置返回（授权闹钟/通知）时刷新状态
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) viewModel.refreshScheduledState()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    if (pickingWork) {
        BackHandler(onBack = { pickingWork = false })
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { pickingWork = false }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.nav_back),
                        modifier = Modifier.size(28.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.scheduled_work_picker),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            // 作品列表可滚动（作品多时不再被裁掉）
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 96.dp)
            ) {
            SettingsContentCard {
                Column(modifier = Modifier.padding(top = 4.dp)) {
                    if (works.isEmpty()) {
                        Text(
                            text = stringResource(R.string.scheduled_work_empty),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp)
                        )
                    }
                    works.forEachIndexed { index, work ->
                        val selected = plan.workId == work.workId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setScheduledWork(work.workId)
                                    pickingWork = false
                                }
                                .padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = work.album,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            RadioButton(selected = selected, onClick = null)
                        }
                        if (index != works.lastIndex) HorizontalDivider()
                    }
                }
            }
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 96.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.nav_back),
                    modifier = Modifier.size(28.dp)
                )
            }
            Text(
                text = stringResource(R.string.settings_scheduled_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 4.dp)
            )
        }
        Text(
            text = stringResource(R.string.settings_scheduled_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        // ---- 启用 / 时间 / 授权 / 下次触发 ----
        SettingsContentCard {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                val canEnable = plan.workId != null
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !canEnable) { pickingWork = true }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.scheduled_enable),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (canEnable) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        // 前置条件：未选作品不可启用（点整行直接去选）
                        if (!canEnable) {
                            Text(
                                text = stringResource(R.string.scheduled_enable_locked),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = plan.enabled,
                        enabled = canEnable,
                        onCheckedChange = { viewModel.setScheduledEnabled(it) }
                    )
                }
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showTimePicker = true }
                        .padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.scheduled_time),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = plan.timeLabel(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                            android.net.Uri.parse("package:${context.packageName}")
                                        )
                                    )
                                }
                            }
                        }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.scheduled_grant_title),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = if (granted) stringResource(R.string.scheduled_granted)
                            else stringResource(R.string.scheduled_not_granted),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (granted) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.error
                        )
                    }
                    if (!granted) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = null
                        )
                    }
                }
                HorizontalDivider()
                val nextText = nextAt?.let {
                    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                        .format(java.util.Date(it))
                }
                Column(modifier = Modifier.padding(vertical = 12.dp)) {
                    Text(
                        text = if (nextText != null) stringResource(R.string.scheduled_next, nextText)
                        else stringResource(R.string.scheduled_no_next),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // 「到点没响」最常见的原因其实是：设的时刻今天已经过了，第一次要到明天
                    if (nextAt != null && !isToday(nextAt!!)) {
                        Text(
                            text = stringResource(R.string.scheduled_next_tomorrow_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // ---- 触发诊断：立即试听 + 上次触发结果 ----
        SettingsContentCard {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.testScheduledNow() }
                        .padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.scheduled_test_now),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = stringResource(R.string.scheduled_test_now_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null
                    )
                }
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.scheduled_last_run),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = lastRun?.let {
                                java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                                    .format(java.util.Date(it.atMs))
                            } ?: stringResource(R.string.scheduled_last_none),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = when {
                                lastRun == null -> ""
                                lastRun!!.ok -> stringResource(R.string.scheduled_last_ok)
                                lastRun!!.reason == "missed" -> stringResource(R.string.scheduled_last_missed)
                                lastRun!!.reason == "no_exact" -> stringResource(R.string.scheduled_last_no_exact)
                                lastRun!!.reason == "fgs_denied" -> stringResource(R.string.scheduled_last_fgs)
                                else -> stringResource(R.string.scheduled_last_failed)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (lastRun?.ok == true) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        if (!notificationsOn) {
            Text(
                text = stringResource(R.string.scheduled_notifications_off),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        if (plan.enabled && plan.invalid) {
            Text(
                text = stringResource(R.string.scheduled_invalid_target),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        // ---- 作品 ----
        SettingsContentCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { pickingWork = true }
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.scheduled_work),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = works.firstOrNull { it.workId == plan.workId }?.album
                            ?: stringResource(R.string.scheduled_work_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null
                )
            }
        }

        // ---- 起始方式 ----
        SettingsContentCard {
            Column(modifier = Modifier.padding(top = 8.dp)) {
                Text(
                    text = stringResource(R.string.scheduled_start_mode),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                listOf(
                    com.booklistener.core.ScheduledStartMode.RESUME to stringResource(R.string.scheduled_start_resume),
                    com.booklistener.core.ScheduledStartMode.FIRST to stringResource(R.string.scheduled_start_first)
                ).forEachIndexed { index, (mode, label) ->
                    val selected = plan.startMode == mode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setScheduledStartMode(mode) }
                            .padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        RadioButton(selected = selected, onClick = null)
                    }
                    if (index != 1) HorizontalDivider()
                }
            }
        }

        // ---- 音量上限 ----
        SettingsContentCard {
            Column(modifier = Modifier.padding(top = 8.dp)) {
                Text(
                    text = stringResource(R.string.scheduled_volume_cap),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                val caps = listOf(30, 40, 50, 60)
                caps.forEachIndexed { index, cap ->
                    val selected = plan.volumeCapPercent == cap
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setScheduledVolumeCap(cap) }
                            .padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$cap%",
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        RadioButton(selected = selected, onClick = null)
                    }
                    if (index != caps.lastIndex) HorizontalDivider()
                }
            }
        }
    }

    if (showTimePicker) {
        TimeWheelDialog(
            hour = plan.hour,
            minute = plan.minute,
            onDismiss = { showTimePicker = false },
            onConfirm = { h, m ->
                viewModel.setScheduledTime(h, m)
                showTimePicker = false
            }
        )
    }
}

private val WHEEL_ITEM_HEIGHT = 40.dp

/**
 * 时间选择弹窗（v2.2.26 增强）：小时 / 分钟两个转盘，中间横带标出选中行。
 * 用 LazyColumn + snapFling 实现（不引入 NumberPicker：其文字色跟随系统主题，
 * 深色模式下会与自定义主题冲突）。
 */
@Composable
private fun TimeWheelDialog(
    hour: Int,
    minute: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit
) {
    var h by remember { mutableStateOf(hour) }
    var m by remember { mutableStateOf(minute) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = stringResource(R.string.scheduled_time_picker_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(WHEEL_ITEM_HEIGHT)
                            .background(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small
                            )
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        WheelColumn(
                            values = (0..23).toList(),
                            selected = h,
                            onSelected = { h = it },
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = ":",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        WheelColumn(
                            values = (0..59).toList(),
                            selected = m,
                            onSelected = { m = it },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                    TextButton(onClick = { onConfirm(h, m) }) { Text(stringResource(R.string.common_confirm)) }
                }
            }
        }
    }
}

/** 单列转盘：上下留白 2 行使首尾也能滚到中线；滚动停止后取中线项回调 */
@Composable
private fun WheelColumn(
    values: List<Int>,
    selected: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val initial = values.indexOf(selected).coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = initial)
    val fling = rememberSnapFlingBehavior(lazyListState = state)
    val itemHeightPx = with(LocalDensity.current) { WHEEL_ITEM_HEIGHT.toPx() }

    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) {
                val extra = if (state.firstVisibleItemScrollOffset > itemHeightPx / 2) 1 else 0
                val idx = (state.firstVisibleItemIndex + extra).coerceIn(0, values.lastIndex)
                if (values[idx] != selected) onSelected(values[idx])
            }
        }
    }

    LazyColumn(
        state = state,
        flingBehavior = fling,
        modifier = modifier.height(WHEEL_ITEM_HEIGHT * 5),
        contentPadding = PaddingValues(vertical = WHEEL_ITEM_HEIGHT * 2),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        items(values.size) { i ->
            Box(
                modifier = Modifier.fillMaxWidth().height(WHEEL_ITEM_HEIGHT),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "%02d".format(values[i]),
                    style = MaterialTheme.typography.titleLarge,
                    color = if (values[i] == selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 触发时刻是否落在今天（用于提示"今天已过、明天才响"） */
private fun isToday(ms: Long): Boolean {
    val a = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    val b = java.util.Calendar.getInstance().apply { timeInMillis = System.currentTimeMillis() }
    return a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) &&
        a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
}
