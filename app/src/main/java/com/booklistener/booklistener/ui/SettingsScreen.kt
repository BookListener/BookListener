package com.booklistener.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.material3.RadioButton
import androidx.compose.ui.res.stringResource
import androidx.core.os.LocaleListCompat
import com.booklistener.R
import com.booklistener.core.AlbumSummary
import com.booklistener.core.ScheduledRepeat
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
import androidx.compose.runtime.mutableIntStateOf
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
    var showRepeat by remember { mutableStateOf(false) }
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

    if (showRepeat) {
        // 系统返回键：播放循环子页 → 设置主页（v2.2.33）
        BackHandler(onBack = { showRepeat = false })
        RepeatSettingsScreen(viewModel = viewModel, onBack = { showRepeat = false })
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
            val alarms by viewModel.scheduledAlarms.collectAsStateWithLifecycle()
            val nextAt by viewModel.scheduledNextAt.collectAsStateWithLifecycle()
            SettingsNavRow(
                icon = AppIcons.Alarm,
                title = stringResource(R.string.settings_scheduled_row),
                desc = {
                    when {
                        alarms.isEmpty() -> stringResource(R.string.settings_scheduled_row_off)
                        nextAt == null -> stringResource(R.string.scheduled_alarm_count, alarms.size)
                        else -> stringResource(
                            R.string.settings_scheduled_row_multi,
                            alarms.size,
                            java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                                .format(java.util.Date(nextAt!!))
                        )
                    }
                },
                onClick = { showScheduled = true }
            )
            val repeatMode by viewModel.repeatMode.collectAsStateWithLifecycle()
            val repeatScope by viewModel.repeatScope.collectAsStateWithLifecycle()
            SettingsNavRow(
                icon = AppIcons.AutoLoop,
                title = stringResource(R.string.settings_repeat_row),
                desc = {
                    // 摘要 = 子页两个分区当前选中的组合：模式 · 范围
                    val modeText = when (repeatMode) {
                        androidx.media3.common.Player.REPEAT_MODE_ONE -> stringResource(R.string.repeat_mode_single)
                        androidx.media3.common.Player.REPEAT_MODE_ALL -> stringResource(R.string.repeat_mode_list)
                        else -> stringResource(R.string.repeat_mode_sequential)
                    }
                    val scopeText = if (repeatScope == com.booklistener.core.RepeatScope.SERIES) {
                        stringResource(R.string.repeat_scope_series)
                    } else {
                        stringResource(R.string.repeat_scope_album)
                    }
                    "$modeText · $scopeText"
                },
                onClick = { showRepeat = true }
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
 * 播放循环子页（v2.2.33）：循环模式（顺序/单曲/列表）+ 循环范围（专辑/系列）。
 *
 * 两个分区各管一件事，互不嵌套：模式决定"到头怎么办"，范围决定"队列里装什么"。
 * 全页只有整行单选，与缓存/定时关闭子页同构；不放开关、不放滑条。
 */
@Composable
private fun RepeatSettingsScreen(viewModel: PlayerViewModel, onBack: () -> Unit) {
    val mode by viewModel.repeatMode.collectAsStateWithLifecycle()
    val scope by viewModel.repeatScope.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 96.dp)
    ) {
        AlarmPageHeader(title = stringResource(R.string.repeat_page_title), onBack = onBack)
        Text(
            text = stringResource(R.string.repeat_page_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        SettingsGroupCard(title = stringResource(R.string.repeat_group_mode)) {
            SettingsContentCard {
                Column(modifier = Modifier.padding(top = 4.dp)) {
                    val modes = listOf(
                        androidx.media3.common.Player.REPEAT_MODE_OFF to (
                            stringResource(R.string.repeat_mode_sequential) to
                                stringResource(R.string.repeat_mode_sequential_desc)
                            ),
                        androidx.media3.common.Player.REPEAT_MODE_ONE to (
                            stringResource(R.string.repeat_mode_single) to
                                stringResource(R.string.repeat_mode_single_desc)
                            ),
                        androidx.media3.common.Player.REPEAT_MODE_ALL to (
                            stringResource(R.string.repeat_mode_list) to
                                stringResource(R.string.repeat_mode_list_desc)
                            )
                    )
                    modes.forEachIndexed { index, (value, labels) ->
                        val selected = mode == value
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.setRepeatMode(value) }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = labels.first,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = labels.second,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            RadioButton(selected = selected, onClick = null)
                        }
                        if (index != modes.lastIndex) HorizontalDivider()
                    }
                }
            }
        }

        SettingsGroupCard(title = stringResource(R.string.repeat_group_scope)) {
            SettingsContentCard {
                Column(modifier = Modifier.padding(top = 4.dp)) {
                    val scopes = listOf(
                        com.booklistener.core.RepeatScope.ALBUM to (
                            stringResource(R.string.repeat_scope_album) to
                                stringResource(R.string.repeat_scope_album_desc)
                            ),
                        com.booklistener.core.RepeatScope.SERIES to (
                            stringResource(R.string.repeat_scope_series) to
                                stringResource(R.string.repeat_scope_series_desc)
                            )
                    )
                    scopes.forEachIndexed { index, (value, labels) ->
                        val selected = scope == value
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.setRepeatScope(value) }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = labels.first,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = labels.second,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            RadioButton(selected = selected, onClick = null)
                        }
                        if (index != scopes.lastIndex) HorizontalDivider()
                    }
                    Text(
                        text = stringResource(R.string.repeat_scope_series_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                    )
                }
            }
        }
    }
}

/**
 * 定时播放管理页（v2.2.29 拆页；v2.2.30 添加/编辑彻底分离）。
 *
 * 这一页只做三件事：列清单、进编辑、开新建；任何一条闹钟的配置都不在这里改。
 */
@Composable
private fun ScheduledPlaybackScreen(viewModel: PlayerViewModel, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val alarms by viewModel.scheduledAlarms.collectAsStateWithLifecycle()
    val granted by viewModel.exactAlarmGranted.collectAsStateWithLifecycle()
    val notificationsOn by viewModel.notificationsEnabled.collectAsStateWithLifecycle()
    val nextAt by viewModel.scheduledNextAt.collectAsStateWithLifecycle()
    val lastRun by viewModel.scheduledLastRun.collectAsStateWithLifecycle()
    val works by viewModel.scheduledWorks.collectAsStateWithLifecycle()
    var editingId by remember { mutableStateOf<Long?>(null) }
    var adding by remember { mutableStateOf(false) }

    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) viewModel.refreshScheduledState()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    if (adding) {
        ScheduledAlarmAddScreen(viewModel = viewModel, onBack = { adding = false })
        return
    }
    val editing = editingId?.let { id -> alarms.firstOrNull { it.id == id } }
    if (editing != null) {
        ScheduledAlarmEditScreen(
            viewModel = viewModel,
            alarm = editing,
            onBack = { editingId = null }
        )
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

        if (alarms.isEmpty()) {
            // 空态：bodyLarge + onSurfaceVariant + 顶部 48dp + 居中 + 左右 24dp（项目统一规范）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 48.dp, start = 24.dp, end = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.scheduled_alarm_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.scheduled_alarm_empty_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        } else {
            SettingsContentCard {
                Column {
                    alarms.forEachIndexed { index, alarm ->
                        val workName = targetLabel(alarm.targetType, alarm.workId, alarm.seriesKey, works)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { editingId = alarm.id }
                                .padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = alarm.timeLabel(),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = if (alarm.enabled) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = workName ?: stringResource(R.string.scheduled_alarm_work_none),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (alarm.invalid) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = repeatSummary(alarm.repeatDays),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = alarm.enabled,
                                // 未选作品不可启用（迁移来的旧数据才可能出现）
                                enabled = alarm.workId != null,
                                onCheckedChange = { viewModel.updateScheduledAlarm(alarm.copy(enabled = it)) }
                            )
                        }
                        if (index != alarms.lastIndex) HorizontalDivider()
                    }
                }
            }
        }

        Button(
            onClick = { adding = true },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Icon(
                imageVector = AppIcons.Alarm,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(text = stringResource(R.string.scheduled_alarm_add))
        }

        // ---- 授权 / 下次触发 / 上次触发 ----
        SettingsContentCard {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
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
                    if (nextAt != null && !isToday(nextAt!!)) {
                        Text(
                            text = stringResource(R.string.scheduled_next_tomorrow_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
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
                            text = lastRunReasonText(lastRun),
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
    }
}

/**
 * 新建闹钟页（v2.2.30）：**提交式**。
 * 与编辑页的区别是写入时机——这里改的只是本页的局部状态，点「创建闹钟」才落库；
 * 返回即丢弃，不会在清单里留下一条听不了的半成品。因此这里没有启用开关：创建即启用。
 */
@Composable
private fun ScheduledAlarmAddScreen(viewModel: PlayerViewModel, onBack: () -> Unit) {
    val works by viewModel.scheduledWorks.collectAsStateWithLifecycle()
    val mediaVolume by viewModel.mediaVolumePercent.collectAsStateWithLifecycle()
    var hour by remember { mutableIntStateOf(7) }
    var minute by remember { mutableIntStateOf(0) }
    var workId by remember { mutableStateOf<Long?>(null) }
    var targetType by remember { mutableStateOf(com.booklistener.core.AlarmTargetType.ALBUM) }
    var seriesKey by remember { mutableStateOf<String?>(null) }
    var startMode by remember { mutableStateOf(com.booklistener.core.ScheduledStartMode.RESUME) }
    var boost by remember { mutableStateOf(false) }
    var target by remember { mutableIntStateOf(60) }
    var fade by remember { mutableIntStateOf(com.booklistener.core.FadeCurve.DEFAULT_SECONDS) }
    var repeatDays by remember { mutableIntStateOf(ScheduledRepeat.ALL_DAYS) }
    var showRepeat by remember { mutableStateOf(false) }
    var pickingWork by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    if (pickingWork) {
        BackHandler(onBack = { pickingWork = false })
        AlarmTargetPicker(
            works = works,
            targetType = targetType,
            workId = workId,
            seriesKey = seriesKey,
            onSelect = { type, id, key ->
                targetType = type
                workId = id
                seriesKey = key
                pickingWork = false
            },
            onBack = { pickingWork = false }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 96.dp)
    ) {
        AlarmPageHeader(
            title = stringResource(R.string.scheduled_alarm_new_title),
            onBack = onBack
        )
        Text(
            text = stringResource(R.string.settings_scheduled_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        SettingsGroupCard(title = stringResource(R.string.scheduled_group_trigger)) {
            AlarmTimeRow(hour = hour, minute = minute, onClick = { showTimePicker = true })
            HorizontalDivider()
            AlarmRepeatRow(days = repeatDays, onClick = { showRepeat = true })
        }

        SettingsGroupCard(title = stringResource(R.string.scheduled_group_content)) {
            AlarmWorkRow(
                workName = targetLabel(targetType, workId, seriesKey, works),
                loopHint = stringResource(
                    if (targetType == com.booklistener.core.AlarmTargetType.SERIES) {
                        R.string.scheduled_loop_hint_series
                    } else {
                        R.string.scheduled_loop_hint_album
                    }
                ),
                onClick = { pickingWork = true }
            )
            HorizontalDivider()
            AlarmStartModeRows(mode = startMode, onSelect = { startMode = it })
        }

        SettingsGroupCard(title = stringResource(R.string.scheduled_group_audio)) {
            AlarmAudioRows(
                boost = boost,
                target = target,
                mediaVolume = mediaVolume,
                fadeSeconds = fade,
                onBoost = { boost = it },
                onTarget = { target = it },
                onFade = { fade = it }
            )
        }

        Button(
            onClick = {
                viewModel.createScheduledAlarm(
                    com.booklistener.core.ScheduledAlarm(
                        id = 0L,
                        enabled = true,
                        hour = hour,
                        minute = minute,
                        workId = workId,
                        startMode = startMode,
                        boostEnabled = boost,
                        boostTargetPercent = target,
                        fadeInSeconds = fade,
                        repeatDays = repeatDays,
                        targetType = targetType,
                        seriesKey = seriesKey
                    )
                )
                onBack()
            },
            enabled = workId != null,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(text = stringResource(R.string.scheduled_create))
        }
        if (workId == null) {
            // 前置条件必须写明，而不是"按钮灰着不知道为啥"
            Text(
                text = stringResource(R.string.scheduled_create_locked),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }

    if (showRepeat) {
        RepeatDayDialog(
            days = repeatDays,
            onDismiss = { showRepeat = false },
            onConfirm = { days ->
                repeatDays = days
                showRepeat = false
            }
        )
    }

    if (showTimePicker) {
        TimeWheelDialog(
            hour = hour,
            minute = minute,
            onDismiss = { showTimePicker = false },
            onConfirm = { h, m ->
                hour = h
                minute = m
                showTimePicker = false
            }
        )
    }
}

/**
 * 编辑闹钟页（v2.2.30）：**即时保存**，每次改动直接落库并重排这一条闹钟。
 * 与新建页共用同一套字段组件，差别只有「启用」行、立即试听与删除入口。
 */
@Composable
private fun ScheduledAlarmEditScreen(
    viewModel: PlayerViewModel,
    alarm: com.booklistener.core.ScheduledAlarm,
    onBack: () -> Unit
) {
    val works by viewModel.scheduledWorks.collectAsStateWithLifecycle()
    val mediaVolume by viewModel.mediaVolumePercent.collectAsStateWithLifecycle()
    val lastRun by viewModel.scheduledLastRun.collectAsStateWithLifecycle()
    var pickingWork by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showRepeat by remember { mutableStateOf(false) }

    if (pickingWork) {
        BackHandler(onBack = { pickingWork = false })
        AlarmTargetPicker(
            works = works,
            targetType = alarm.targetType,
            workId = alarm.workId,
            seriesKey = alarm.seriesKey,
            onSelect = { type, id, key ->
                viewModel.updateScheduledAlarm(
                    alarm.copy(targetType = type, workId = id, seriesKey = key)
                )
                pickingWork = false
            },
            onBack = { pickingWork = false }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 96.dp)
    ) {
        AlarmPageHeader(
            title = stringResource(R.string.scheduled_alarm_edit_title),
            onBack = onBack
        )

        SettingsGroupCard(title = stringResource(R.string.scheduled_group_trigger)) {
            AlarmTimeRow(hour = alarm.hour, minute = alarm.minute, onClick = { showTimePicker = true })
            HorizontalDivider()
            AlarmRepeatRow(days = alarm.repeatDays, onClick = { showRepeat = true })
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = alarm.workId == null) { pickingWork = true }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.scheduled_enable),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (alarm.workId != null) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (alarm.workId == null) {
                        Text(
                            text = stringResource(R.string.scheduled_enable_locked),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = alarm.enabled,
                    enabled = alarm.workId != null,
                    onCheckedChange = { viewModel.updateScheduledAlarm(alarm.copy(enabled = it)) }
                )
            }
        }

        SettingsGroupCard(title = stringResource(R.string.scheduled_group_content)) {
            AlarmWorkRow(
                workName = targetLabel(alarm.targetType, alarm.workId, alarm.seriesKey, works),
                loopHint = stringResource(
                    if (alarm.targetType == com.booklistener.core.AlarmTargetType.SERIES) {
                        R.string.scheduled_loop_hint_series
                    } else {
                        R.string.scheduled_loop_hint_album
                    }
                ),
                onClick = { pickingWork = true }
            )
            HorizontalDivider()
            AlarmStartModeRows(
                mode = alarm.startMode,
                onSelect = { viewModel.updateScheduledAlarm(alarm.copy(startMode = it)) }
            )
        }

        SettingsGroupCard(title = stringResource(R.string.scheduled_group_audio)) {
            AlarmAudioRows(
                boost = alarm.boostEnabled,
                target = alarm.boostTargetPercent,
                mediaVolume = mediaVolume,
                fadeSeconds = alarm.fadeInSeconds,
                onBoost = { viewModel.updateScheduledAlarm(alarm.copy(boostEnabled = it)) },
                onTarget = { viewModel.updateScheduledAlarm(alarm.copy(boostTargetPercent = it)) },
                onFade = { viewModel.updateScheduledAlarm(alarm.copy(fadeInSeconds = it)) }
            )
            HorizontalDivider()
            // 立即试听：走与到点完全相同的链路，只是不等闹钟
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.testScheduledNow(alarm.id) }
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
            if (lastRun != null) {
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.scheduled_last_run),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = lastRunReasonText(lastRun),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (lastRun?.ok == true) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        TextButton(
            onClick = {
                viewModel.deleteScheduledAlarm(alarm.id)
                onBack()
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Text(
                text = stringResource(R.string.scheduled_alarm_delete),
                color = MaterialTheme.colorScheme.error
            )
        }
    }

    if (showRepeat) {
        RepeatDayDialog(
            days = alarm.repeatDays,
            onDismiss = { showRepeat = false },
            onConfirm = { days ->
                viewModel.updateScheduledAlarm(alarm.copy(repeatDays = days))
                showRepeat = false
            }
        )
    }

    if (showTimePicker) {
        TimeWheelDialog(
            hour = alarm.hour,
            minute = alarm.minute,
            onDismiss = { showTimePicker = false },
            onConfirm = { h, m ->
                viewModel.updateScheduledAlarm(alarm.copy(hour = h, minute = m))
                showTimePicker = false
            }
        )
    }
}

/** 子页头：返回箭头 + 标题（titleMedium），与缓存子页同构 */
@Composable
private fun AlarmPageHeader(title: String, onBack: () -> Unit) {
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
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 4.dp)
        )
    }
}

/**
 * 目标选择页（新建/编辑共用，v2.2.33）：上半区「系列」，下半区「专辑」。
 *
 * 选系列 = 循环单位是整系列（队列按系列序号拼接）；选专辑 = 循环单位是这一张。
 * 系列由书库现成的 series 字段聚合，只在**同一条目**内合并（同名系列跨条目视为不同系列）。
 * 选中即返回，与列表行点击语义一致。
 */
@Composable
private fun AlarmTargetPicker(
    works: List<AlbumSummary>,
    targetType: com.booklistener.core.AlarmTargetType,
    workId: Long?,
    seriesKey: String?,
    onSelect: (com.booklistener.core.AlarmTargetType, Long, String?) -> Unit,
    onBack: () -> Unit
) {
    // 归一化系列名 → 该系列的专辑（系列序号升序，与主页系列分组同序）
    val seriesGroups = remember(works) {
        works.filter { !it.series.isNullOrBlank() }
            .groupBy { com.booklistener.core.WorkBackfill.norm(it.series) }
            .mapValues { (_, list) -> com.booklistener.core.HomeAlbumGrouping.sortGroup(list) }
            .toList()
            .sortedWith { a, b ->
                com.booklistener.core.HomeAlbumGrouping.naturalCompare(
                    a.second.first().series ?: "",
                    b.second.first().series ?: ""
                )
            }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        AlarmPageHeader(title = stringResource(R.string.scheduled_target_picker), onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 96.dp)
        ) {
            SettingsGroupCard(title = stringResource(R.string.scheduled_target_group_series)) {
                SettingsContentCard {
                    Column(modifier = Modifier.padding(top = 4.dp)) {
                        if (seriesGroups.isEmpty()) {
                            Text(
                                text = stringResource(R.string.scheduled_target_series_empty),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 16.dp)
                            )
                        }
                        seriesGroups.forEachIndexed { index, (key, albums) ->
                            val selected = targetType == com.booklistener.core.AlarmTargetType.SERIES &&
                                seriesKey == key
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        // 系列目标需要一个锚点专辑（缺书/续播定位都用它）：取系列第一张
                                        onSelect(
                                            com.booklistener.core.AlarmTargetType.SERIES,
                                            albums.first().workId,
                                            key
                                        )
                                    }
                                    .padding(vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = albums.first().series ?: "",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.scheduled_target_series_count,
                                            albums.size
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                RadioButton(selected = selected, onClick = null)
                            }
                            if (index != seriesGroups.lastIndex) HorizontalDivider()
                        }
                    }
                }
            }

            SettingsGroupCard(title = stringResource(R.string.scheduled_target_group_album)) {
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
                            val selected = targetType == com.booklistener.core.AlarmTargetType.ALBUM &&
                                workId == work.workId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSelect(
                                            com.booklistener.core.AlarmTargetType.ALBUM,
                                            work.workId,
                                            null
                                        )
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
    }
}

/** 时间行：整行可点，右侧大号时间 */
@Composable
private fun AlarmTimeRow(hour: Int, minute: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.scheduled_time),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "%02d:%02d".format(hour, minute),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.padding(start = 4.dp)
        )
    }
}

/** 星期名（ISO 1..7） */
@Composable
private fun weekdayName(isoDay: Int): String = when (isoDay) {
    1 -> stringResource(R.string.scheduled_wd_1)
    2 -> stringResource(R.string.scheduled_wd_2)
    3 -> stringResource(R.string.scheduled_wd_3)
    4 -> stringResource(R.string.scheduled_wd_4)
    5 -> stringResource(R.string.scheduled_wd_5)
    6 -> stringResource(R.string.scheduled_wd_6)
    else -> stringResource(R.string.scheduled_wd_7)
}

/** 重复规则摘要：仅一次 / 每天 / 周一、周三 */
@Composable
private fun repeatSummary(days: Int): String = when {
    ScheduledRepeat.isOnce(days) -> stringResource(R.string.scheduled_repeat_once)
    days == ScheduledRepeat.ALL_DAYS -> stringResource(R.string.scheduled_repeat_daily)
    else -> {
        // joinToString 的 lambda 不是 composable 上下文，这里用普通循环拼
        val sb = StringBuilder()
        for (iso in ScheduledRepeat.isoDays(days)) {
            if (sb.isNotEmpty()) sb.append("、")
            sb.append(weekdayName(iso))
        }
        sb.toString()
    }
}

/** 重复行：整行可点，右侧摘要 + 箭头 */
@Composable
private fun AlarmRepeatRow(days: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.scheduled_repeat),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = repeatSummary(days),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.padding(start = 4.dp)
        )
    }
}

/**
 * 重复日期选择弹窗（v2.2.32）：7 个星期开关 + 一个"仅一次"。
 * 都不选 = 仅一次（见 [ScheduledRepeat]）；选中任一天则切到每周模式。
 */
@Composable
private fun RepeatDayDialog(
    days: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var draft by remember(days) { mutableIntStateOf(days) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onConfirm(draft) }) {
                Text(stringResource(R.string.scheduled_repeat_confirm))
            }
        },
        title = { Text(stringResource(R.string.scheduled_repeat), style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.scheduled_repeat_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    androidx.compose.material3.FilterChip(
                        selected = ScheduledRepeat.isOnce(draft),
                        onClick = { draft = 0 },
                        label = { Text(stringResource(R.string.scheduled_repeat_once)) }
                    )
                    Text(
                        text = stringResource(R.string.scheduled_repeat_once_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    // 7 天分两行排：4 + 3，窄屏也不挤
                    listOf(1..4, 5..7).forEach { range ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            range.forEach { iso ->
                                androidx.compose.material3.FilterChip(
                                    selected = !ScheduledRepeat.isOnce(draft) && (draft and ScheduledRepeat.bit(iso)) != 0,
                                    onClick = {
                                        val bit = ScheduledRepeat.bit(iso)
                                        draft = when {
                                            // "每天"时点某一天 = 只要这一天（而不是把它从七天里去掉）
                                            draft == ScheduledRepeat.ALL_DAYS -> bit
                                            else -> {
                                                val next = draft xor bit
                                                // 全关 → 回到"仅一次"
                                                if (next == 0) 0 else next
                                            }
                                        }
                                    },
                                    label = { Text(weekdayName(iso), style = MaterialTheme.typography.bodySmall) }
                                )
                            }
                        }
                    }
                }
                Text(
                    text = repeatSummary(draft),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    )
}

/** 作品行：标题 + 当前作品名 + 箭头 */
/**
 * 目标展示名：系列目标 → "系列：xxx"（从书库按归一化系列名反查显示名）；专辑目标 → 专辑名。
 */
@Composable
private fun targetLabel(
    targetType: com.booklistener.core.AlarmTargetType,
    workId: Long?,
    seriesKey: String?,
    works: List<AlbumSummary>
): String? {
    if (targetType == com.booklistener.core.AlarmTargetType.SERIES) {
        val name = seriesKey?.let { key ->
            works.firstOrNull {
                !it.series.isNullOrBlank() && com.booklistener.core.WorkBackfill.norm(it.series) == key
            }?.series
        }
        return name?.let { stringResource(R.string.scheduled_target_series_label, it) }
    }
    return workId?.let { id -> works.firstOrNull { it.workId == id }?.album }
}

@Composable
private fun AlarmWorkRow(workName: String?, loopHint: String? = null, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.scheduled_work),
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = workName ?: stringResource(R.string.scheduled_alarm_work_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (workName != null && loopHint != null) {
                Text(
                    text = loopHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null
        )
    }
}

/** 起始方式：两选一 */
@Composable
private fun AlarmStartModeRows(mode: com.booklistener.core.ScheduledStartMode, onSelect: (com.booklistener.core.ScheduledStartMode) -> Unit) {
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
        ).forEachIndexed { index, (option, label) ->
            val selected = mode == option
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(option) }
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

/**
 * 出声组（v2.2.30）：音量提升开关 + 条件展开的目标音量滑条 + 双向风险提示。
 *
 * 关键：同一时刻只暴露一个音量数字。开关关 = 完全跟随系统媒体音量；
 * 开关开 = 目标音量（占媒体流最大值），滑条才出现。旧的"音量上限"档位已移除，
 * 否则两个数字并列会被理解成"叠加"。
 */
@Composable
private fun AlarmAudioRows(
    boost: Boolean,
    target: Int,
    mediaVolume: Int?,
    fadeSeconds: Int,
    onBoost: (Boolean) -> Unit,
    onTarget: (Int) -> Unit,
    onFade: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.scheduled_boost),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = boost, onCheckedChange = onBoost)
    }
    // 双向风险提示：关闭时风险是"可能无声"，用 error 色；开启时是"会动别人的音量"，
    // 用次要色说明即可——两种风险不要并列，否则两条都会被无视。
    if (!boost) {
        Text(
            text = stringResource(R.string.scheduled_boost_off_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = stringResource(R.string.scheduled_boost_off_risk),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 2.dp, bottom = 12.dp)
        )
    } else {
        Text(
            text = stringResource(R.string.scheduled_boost_on_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = stringResource(R.string.scheduled_boost_on_risk),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp)
        )
        HorizontalDivider(modifier = Modifier.padding(top = 12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.scheduled_boost_target),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "$target%",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        androidx.compose.material3.Slider(
            value = target / 100f,
            onValueChange = { v ->
                val step = (kotlin.math.round(v * 100f) / 5f).toInt() * 5
                onTarget(step.coerceIn(10, 100))
            },
            valueRange = 0.1f..1f,
            steps = 17
        )
        Text(
            text = if (mediaVolume != null) stringResource(R.string.scheduled_boost_current, mediaVolume)
            else stringResource(R.string.scheduled_boost_current_unknown),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 12.dp)
        )
    }
    HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
    // 渐入时长：与补偿开关无关，两种状态下都生效
    Text(
        text = stringResource(R.string.scheduled_fade),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(top = 14.dp)
    )
    Text(
        text = stringResource(R.string.scheduled_fade_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 12.dp)) {
        com.booklistener.core.FadeCurve.ALLOWED_SECONDS.forEach { seconds ->
            val label = when (seconds) {
                10 -> stringResource(R.string.scheduled_fade_10)
                30 -> stringResource(R.string.scheduled_fade_30)
                60 -> stringResource(R.string.scheduled_fade_60)
                else -> stringResource(R.string.scheduled_fade_120)
            }
            androidx.compose.material3.FilterChip(
                selected = fadeSeconds == seconds,
                onClick = { onFade(seconds) },
                label = { Text(label, style = MaterialTheme.typography.bodySmall) }
            )
        }
    }
}

/** 触发结果 → 人话（管理页与编辑页共用） */
@Composable
private fun lastRunReasonText(run: com.booklistener.core.ScheduledPlaybackLastRun?): String = when {
    run == null -> ""
    run.ok -> stringResource(R.string.scheduled_last_ok)
    run.reason == "missed" -> stringResource(R.string.scheduled_last_missed)
    run.reason == "no_exact" -> stringResource(R.string.scheduled_last_no_exact)
    run.reason == "fgs_denied" -> stringResource(R.string.scheduled_last_fgs)
    else -> stringResource(R.string.scheduled_last_failed)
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
