package com.binext.weavex.activity.settings


import android.content.Context
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import androidx.compose.material3.CircularProgressIndicator
import coil3.compose.AsyncImage
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Account_circle
import com.composables.icons.materialsymbols.outlined.Article
import com.composables.icons.materialsymbols.outlined.Arrow_back
import com.composables.icons.materialsymbols.outlined.Auto_delete
import com.composables.icons.materialsymbols.outlined.Block
import com.composables.icons.materialsymbols.outlined.Brightness_medium
import com.composables.icons.materialsymbols.outlined.Build_circle
import com.composables.icons.materialsymbols.outlined.Close
import com.composables.icons.materialsymbols.outlined.Colorize
import com.composables.icons.materialsymbols.outlined.Contrast
import com.composables.icons.materialsymbols.outlined.Delete_forever
import com.composables.icons.materialsymbols.outlined.Download
import com.composables.icons.materialsymbols.outlined.Frame_bug
import com.composables.icons.materialsymbols.outlined.History
import com.composables.icons.materialsymbols.outlined.Label
import com.composables.icons.materialsymbols.outlined.License
import com.composables.icons.materialsymbols.outlined.Lightbulb_2
import com.composables.icons.materialsymbols.outlined.Notifications
import com.composables.icons.materialsymbols.outlined.Palette
import com.composables.icons.materialsymbols.outlined.Public
import com.composables.icons.materialsymbols.outlined.Rule_settings
import com.composables.icons.materialsymbols.outlined.Search
import com.composables.icons.materialsymbols.outlined.Style
import com.composables.icons.materialsymbols.outlined.Sync
import com.composables.icons.materialsymbols.outlined.Update
import com.composables.icons.materialsymbols.outlined.Upload
import com.composables.icons.materialsymbols.outlined.Volunteer_activism
import com.composables.icons.materialsymbols.outlined.Wallpaper
import com.composables.icons.materialsymbols.outlined.Qr_code
import com.composables.icons.materialsymbols.outlined.Send
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.entity.Library
import com.tencent.mm.ui.LauncherUI
import com.binext.weavex.BuildConfig
import com.binext.weavex.aboutlibraries.AboutLibrariesProvider
import com.binext.weavex.activity.TransparentActivity
import com.binext.weavex.constants.PackageNames
import com.binext.weavex.constants.Preferences
import com.binext.weavex.features.api.core.WeApi
import com.binext.weavex.features.items.chat.ConversationAggregation
import com.binext.weavex.features.items.debug.ResetDexCache
import com.binext.weavex.preferences.WePrefs
import kotlin.io.path.writeText
import kotlin.io.path.readText
import kotlin.io.path.div
import kotlin.io.path.exists
import com.binext.weavex.utils.fs.KnownPaths
import com.binext.weavex.ui.style.SoftCard
import com.binext.weavex.ui.style.WxPalette
import com.binext.weavex.ui.content.MiuixSmallTitle
import com.binext.weavex.ui.utils.GitHubIcon
import com.binext.weavex.ui.utils.theme.AppColorSpec
import com.binext.weavex.ui.utils.theme.AppPaletteStyle
import com.binext.weavex.ui.utils.theme.AppThemeMode
import com.binext.weavex.ui.utils.theme.ThemeSettings
import com.binext.weavex.utils.AppUpdater
import com.binext.weavex.utils.UpdateChannel
import com.binext.weavex.utils.RELEASES_PAGE
import com.binext.weavex.utils.HostInfo
import com.binext.weavex.utils.ReleaseItem
import com.binext.weavex.utils.UpdateResult
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.showToastSuspend
import com.binext.weavex.utils.formatEpoch
import com.binext.weavex.utils.openInSystem
import com.binext.weavex.utils.serialization.DefaultJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.ColorPicker
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import com.binext.weavex.ui.content.SearchField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import androidx.compose.foundation.layout.fillMaxSize
import com.binext.weavex.ui.style.fxReveal

// ---------------------------------------------------------------------------
//  Page 2 — Settings
// ---------------------------------------------------------------------------

@Composable
fun SettingsPager(
    onOpenAi: () -> Unit = {},
    onOpenLicense: () -> Unit,
    onOpenAcknowledgements: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalComponentActivity.current

    var showClearConfirm by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<UpdateResult.UpdateAvailable?>(null) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var showChangelog by remember { mutableStateOf(false) }

    ClearConfigDialog(show = showClearConfirm, onDismiss = { showClearConfirm = false })
    UpdateAvailableDialog(info = updateInfo, onDismiss = { updateInfo = null }, context = context)
    UpdateErrorDialog(message = updateError, onDismiss = { updateError = null })
    ChangelogDialog(show = showChangelog, onDismiss = { showChangelog = false }, context = context)

    PageScaffold(
        title = "设置",
        largeTitle = "设置",
        subtitle = "界面 · 更新 · 备份恢复",
        onBack = onBack,
    ) { _ ->
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp),
      ) {
        // Account info card — shown at top of Settings tab.
        item {
            Spacer(Modifier.height(12.dp))
            ProfileCard()
        }

        // 界面
        item {
            MiuixSmallTitle(text = "界面", modifier = Modifier.padding(top = 12.dp))
            SoftCard(
                contentPadding = 0,
                modifier = Modifier.fillMaxWidth().fxReveal(0),
            ) {
                ThemeSection()
            }
        }

        // 实验室
        item {
            MiuixSmallTitle(text = "实验室", modifier = Modifier.padding(top = 12.dp))
            SoftCard(
                contentPadding = 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PrefArrow(
                    title = "AI 助手",
                    summary = "好友档案 · 智能建议 · 自动回复 · 群聊总结",
                    icon = MaterialSymbols.Outlined.Article,
                    onClick = onOpenAi,
                )
            }
        }

        // 调试
        item {
            MiuixSmallTitle(text = "调试", modifier = Modifier.padding(top = 12.dp))
            SoftCard(
                contentPadding = 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PrefSwitch(
                    key = Preferences.VERBOSE_LOG,
                    title = "详细日志",
                    summary = "输出高频日志 (这可能会暴露你的隐私信息）",
                    icon = MaterialSymbols.Outlined.Frame_bug,
                )
                PrefSwitch(
                    key = Preferences.SHOW_STARTUP_TOAST,
                    title = "显示加载完成 Toast",
                    summary = "全部功能加载完成后显示 Toast 提示",
                    icon = MaterialSymbols.Outlined.Notifications,
                )
                PrefSwitch(
                    key = Preferences.MATCH_GENERIC_WXID_EXP,
                    title = "清理消息内容微信 ID 前缀时允许非标准 ID",
                    summary = "允许处理不带 'wxid_' 前缀的微信 ID, 可能导致误伤消息原始内容 (实验性)",
                    icon = MaterialSymbols.Outlined.Rule_settings,
                )
            }
        }

        // 兼容
        item {
            MiuixSmallTitle(text = "兼容", modifier = Modifier.padding(top = 12.dp))
            SoftCard(
                contentPadding = 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PrefSwitch(
                    key = Preferences.NO_DEX_RESOLVE,
                    title = "禁用版本适配",
                    summary = "不弹出 DEX 查找对话框，未适配功能将不会被加载",
                    icon = MaterialSymbols.Outlined.Block,
                )
                PrefArrow(
                    title = "重置适配信息",
                    summary = "清除 DEX 缓存, 等待下次启动时重新适配",
                    icon = MaterialSymbols.Outlined.Build_circle,
                    onClick = { ResetDexCache.onClick(context) },
                )
                PrefSwitch(
                    key = Preferences.RESET_DEX_ON_HOT_UPDATE,
                    title = "宿主热更新时重新适配",
                    summary = "宿主热更新时是否重置 DEX 缓存, 可能导致频繁重新适配 (实验性)",
                    icon = MaterialSymbols.Outlined.Auto_delete,
                )
            }
        }

        // 配置
        item {
            MiuixSmallTitle(text = "配置", modifier = Modifier.padding(top = 12.dp))
            SoftCard(
                contentPadding = 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PrefArrow(
                    title = "导出配置",
                    summary = "导出模块偏好、聊天分组和当前账号的对话归拢（含成员标识，不含头像）",
                    icon = MaterialSymbols.Outlined.Upload,
                    onClick = { exportConfig(context) },
                )
                PrefArrow(
                    title = "导入配置",
                    summary = "仅导入可信备份。同账号的对话归拢将整组替换",
                    icon = MaterialSymbols.Outlined.Download,
                    onClick = { importConfig(context) },
                )
                PrefArrow(
                    title = "清除配置",
                    summary = "清除全部模块配置 (警告: 此操作不可逆!)",
                    icon = MaterialSymbols.Outlined.Delete_forever,
                    onClick = { showClearConfirm = true },
                )
            }
        }

        // 更新
        item {
            MiuixSmallTitle(text = "更新", modifier = Modifier.padding(top = 12.dp))
            SoftCard(
                contentPadding = 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                var updateChannel by remember { mutableStateOf(AppUpdater.updateChannel()) }
                EnumDropdown(
                    title = "更新渠道",
                    entries = UpdateChannel.entries,
                    selected = updateChannel,
                    labelOf = { it.displayName },
                    summary = "正式版仅接收稳定发行；测试版接收 dev 预发行",
                    onSelected = {
                        AppUpdater.setUpdateChannel(it)
                        updateChannel = it
                    },
                    icon = MaterialSymbols.Outlined.Update,
                )
                PrefArrow(
                    title = "检查更新",
                    summary = "检查当前渠道是否有新版本",
                    icon = MaterialSymbols.Outlined.Update,
                    onClick = {
                        checkForUpdate(
                            onAvailable = { updateInfo = it },
                            onError = { updateError = it },
                        )
                    },
                )
                PrefArrow(
                    title = "更新记录",
                    summary = "查看历史版本更新内容",
                    icon = MaterialSymbols.Outlined.History,
                    onClick = { showChangelog = true },
                )
            }
        }

        // 关于
        item {
            MiuixSmallTitle(text = "关于", modifier = Modifier.padding(top = 12.dp))
            SoftCard(
                contentPadding = 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PrefArrow(
                    title = "鸣谢名单",
                    summary = "感谢为本模块提供基础和灵感的项目与作者",
                    icon = MaterialSymbols.Outlined.Volunteer_activism,
                    onClick = onOpenAcknowledgements,
                )
                PrefArrow(title = "版本", summary = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", icon = MaterialSymbols.Outlined.Label)
                PrefArrow(title = "构建提交时间", summary = formatEpoch(BuildConfig.BUILD_TIMESTAMP, true), icon = MaterialSymbols.Outlined.Build_circle)
                PrefArrow(
                    title = "开放源代码许可",
                    summary = "本项目使用的开放源代码库许可",
                    icon = MaterialSymbols.Outlined.License,
                    onClick = onOpenLicense,
                )
                PrefArrow(
                    title = "GitHub",
                    summary = "binext/WeaveX",
                    icon = GitHubIcon,
                    onClick = { "https://github.com/binext/WeaveX".toUri().openInSystem(context, true) })
            }
        }

        item { Spacer(Modifier.height(CONTENT_BOTTOM_INSET)) }
      }
    }
}

// ---------------------------------------------------------------------------
//  Profile card — account info at the top of the Settings tab
// ---------------------------------------------------------------------------

/**
 * 查找微信本地头像缓存文件。
 *
 * 微信把头像缓存在 `<dataDir>/MicroMsg/avatar/` 下：每个账号一个目录，
 * 目录名与文件名均为 md5(username)，文件名形如 `user_<md5>.png`。
 * 命中就直接交给 Coil 加载本地文件，避免每次进设置页都走网络。
 */
private fun findLocalAvatar(wxid: String): java.io.File? {
    val dataDir = runCatching { HostInfo.application.applicationInfo.dataDir }.getOrNull() ?: return null
    val root = java.io.File(dataDir, "MicroMsg/avatar")
    if (!root.isDirectory) return null
    val md5 = runCatching {
        java.security.MessageDigest.getInstance("MD5")
            .digest(wxid.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }.getOrNull() ?: return null
    java.io.File(root, "$md5/user_$md5.png").takeIf { it.isFile }?.let { return it }
    val dir = java.io.File(root, md5)
    if (dir.isDirectory) {
        dir.listFiles { f -> f.isFile && f.name.endsWith(".png", ignoreCase = true) }
            ?.maxByOrNull { it.lastModified() }
            ?.let { return it }
    }
    return null
}

@Composable
private fun ProfileCard() {
    val wxId = remember { WeApi.selfWxId }

    // WeChat identity — loaded once from the local DB; doesn't change mid-session.
    /** [avatar] 是 Coil 的 model：优先本地微信头像缓存文件，取不到才回落到网络 URL。 */
    data class WechatIdentity(val nickname: String, val avatar: Any?)

    val identity by produceState(WechatIdentity("", null)) {
        withContext(Dispatchers.IO) {
            val db = com.binext.weavex.features.api.core.WeDatabaseApi
            val nickname = if (db.isReady) {
                db.getSelfProfileField(com.binext.weavex.features.api.core.models.SelfProfileField.NAME, "")
                    ?.toString().orEmpty()
            } else ""
            // 优先本地缓存：进设置页拉网络头像既慢又可能失败（弱网时卡片一片空白）。
            val local = if (wxId.isNotEmpty()) findLocalAvatar(wxId) else null
            val remote = if (local == null && db.isReady && wxId.isNotEmpty()) db.getAvatarUrl(wxId) else ""
            value = WechatIdentity(nickname, local ?: remote.takeIf { it.isNotEmpty() })
        }
    }

    SoftCard(
        contentPadding = 0,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (identity.avatar != null) {
                AsyncImage(
                    model = identity.avatar,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape),
                )
            } else {
                AvatarPlaceholder()
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = identity.nickname.ifEmpty { wxId.ifEmpty { "—" } },
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = WxPalette.textPrimary(),
                )
                if (wxId.isNotEmpty()) {
                    Text(
                        text = wxId,
                        fontSize = 12.sp,
                        color = WxPalette.TextSecondary,
                        modifier = Modifier.padding(top = 2.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            com.binext.weavex.ui.style.StatusPill(
                text = BuildConfig.VERSION_NAME,
                color = WxPalette.Primary,
                background = WxPalette.PrimarySoft,
            )
        }
    }
}

@Composable
private fun AvatarPlaceholder() {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(WxPalette.cardBackground()),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = MaterialSymbols.Outlined.Account_circle,
            contentDescription = null,
            modifier = Modifier.size(34.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

/** A miuix dropdown bound to an enum's entries. */
@Composable
private fun <T> EnumDropdown(
    title: String,
    entries: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelected: (T) -> Unit,
    summary: String? = null,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    WindowDropdownPreference(
        title = title,
        summary = summary,
        items = entries.map(labelOf),
        selectedIndex = entries.indexOf(selected).coerceAtLeast(0),
        enabled = enabled,
        startAction = icon?.let { { PrefIcon(it) } },
        onSelectedIndexChange = { onSelected(entries[it]) },
    )
}

@Composable
private fun ThemeSection() {
    EnumDropdown(
        title = "主题模式",
        entries = AppThemeMode.entries,
        selected = ThemeSettings.themeMode,
        labelOf = { it.displayName },
        onSelected = { ThemeSettings.updateThemeMode(it) },
        icon = MaterialSymbols.Outlined.Brightness_medium,
    )

    var customColor by remember { mutableStateOf(ThemeSettings.customColor) }
    SwitchPreference(
        title = "自定义颜色",
        summary = "使用调色板样式生成配色, 而非 Miuix 默认蓝",
        startAction = { PrefIcon(MaterialSymbols.Outlined.Palette) },
        checked = customColor,
        onCheckedChange = {
            customColor = it
            ThemeSettings.updateCustomColor(it)
        },
    )

    var showColorPicker by remember { mutableStateOf(false) }
    SeedColorPickerDialog(show = showColorPicker, onDismiss = { showColorPicker = false })

    AnimatedVisibility(visible = customColor) {
        Column {
            var dynamicWallpaper by remember { mutableStateOf(ThemeSettings.dynamicWallpaper) }
            SwitchPreference(
                title = "动态壁纸取色",
                summary = "使用系统壁纸的强调色作为种子\n需系统 Android SDK >= 31",
                startAction = { PrefIcon(MaterialSymbols.Outlined.Wallpaper) },
                checked = dynamicWallpaper,
                onCheckedChange = {
                    dynamicWallpaper = it
                    ThemeSettings.updateDynamicWallpaper(it)
                },
            )
            AnimatedVisibility(visible = !dynamicWallpaper) {
                BasicComponent(
                    title = "种子颜色",
                    summary = "点击选择配色的种子颜色",
                    startAction = { PrefIcon(MaterialSymbols.Outlined.Colorize) },
                    onClick = { showColorPicker = true },
                    endActions = {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(ThemeSettings.seedColor)),
                        )
                    },
                )
            }
            EnumDropdown(
                title = "调色板样式",
                entries = AppPaletteStyle.entries,
                selected = ThemeSettings.paletteStyle,
                labelOf = { it.displayName },
                onSelected = {
                    ThemeSettings.updatePaletteStyle(it)
                    // Keep the stored spec valid for the new style.
                    if (!it.supportsSpec2025 && ThemeSettings.colorSpec == AppColorSpec.SPEC_2025) {
                        ThemeSettings.updateColorSpec(AppColorSpec.SPEC_2021)
                    }
                },
                icon = MaterialSymbols.Outlined.Style,
            )
            val spec2025Supported = ThemeSettings.paletteStyle.supportsSpec2025
            EnumDropdown(
                title = "颜色规格",
                entries = if (spec2025Supported) AppColorSpec.entries else listOf(AppColorSpec.SPEC_2021),
                selected = ThemeSettings.effectiveColorSpec,
                labelOf = { it.displayName },
                onSelected = { ThemeSettings.updateColorSpec(it) },
                enabled = spec2025Supported,
                summary = if (!spec2025Supported) "当前调色板样式仅支持 Material 3 (2021)" else null,
                icon = MaterialSymbols.Outlined.Contrast,
            )

            var applyToWechat by remember { mutableStateOf(ThemeSettings.applyToWechat) }
            SwitchPreference(
                title = "同时对微信生效",
                summary = "将自定义配色应用到微信本身",
                startAction = { PrefIcon(MaterialSymbols.Outlined.Sync) },
                checked = applyToWechat,
                onCheckedChange = {
                    applyToWechat = it
                    ThemeSettings.updateApplyToWechat(it)
                    CoroutineScope(Dispatchers.Main).launch { showToastSuspend("重启微信生效") }
                },
            )
        }
    }
}

/** miuix color-picker dialog for the custom seed color; commits to ThemeSettings on confirm. */
@Composable
private fun SeedColorPickerDialog(show: Boolean, onDismiss: () -> Unit) {
    var picked by remember(show) { mutableStateOf(Color(ThemeSettings.seedColor)) }

    WindowDialog(show = show, title = "自定义颜色", onDismissRequest = onDismiss) {
        Column {
            ColorPicker(
                color = picked,
                onColorChanged = { picked = it },
            )
            Spacer(Modifier.height(20.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                TextButton(
                    text = "重置",
                    onClick = { picked = Color(ThemeSettings.DEFAULT_SEED_COLOR) },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(20.dp))
                TextButton(text = "取消", onClick = onDismiss, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(20.dp))
                TextButton(
                    text = "确定",
                    onClick = {
                        ThemeSettings.updateSeedColor(picked.toArgb())
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
//  Preference helper composables
// ---------------------------------------------------------------------------

@Composable
private fun PrefSwitch(
    key: String,
    title: String,
    summary: String,
    icon: ImageVector,
) {
    var checked by remember { mutableStateOf(WePrefs.getBoolOrFalse(key)) }
    SwitchPreference(
        title = title,
        summary = summary,
        startAction = { PrefIcon(icon) },
        checked = checked,
        onCheckedChange = {
            checked = it
            WePrefs.putBool(key, it)
        },
    )
}

@Composable
private fun PrefArrow(
    title: String,
    summary: String? = null,
    icon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
) {
    if (onClick == null) {
        // Informational row: no trailing arrow, no ripple.
        BasicComponent(
            title = title,
            summary = summary,
            startAction = icon?.let { { PrefIcon(it) } },
        )
    } else {
        ArrowPreference(
            title = title,
            summary = summary,
            startAction = icon?.let { { PrefIcon(it) } },
            onClick = onClick,
        )
    }
}

@Composable
private fun PrefIcon(icon: ImageVector) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = Modifier.padding(end = 6.dp),
        tint = MiuixTheme.colorScheme.onBackground,
    )
}
// ---------------------------------------------------------------------------
//  Config import / export / clear / update / search (migrated verbatim)
// ---------------------------------------------------------------------------

private fun exportConfig(context: Context) {
    TransparentActivity.launch(context) {
        val exportLauncher = registerForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri == null) {
                finish()
                return@registerForActivityResult
            }
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching {
                    val preferences = buildJsonObject {
                        for ((key, value) in WePrefs.default.getAll()) {
                            if (isRetiredPluginPreference(key)) continue
                            val typed = when (value) {
                                is Boolean -> "bool" to JsonPrimitive(value)
                                is Int -> "int" to JsonPrimitive(value)
                                is Long -> "long" to JsonPrimitive(value)
                                is Float -> "float" to JsonPrimitive(value)
                                is String -> "string" to JsonPrimitive(value)
                                is Set<*> -> "stringSet" to buildJsonArray {
                                    value.forEach { add(it as String) }
                                }
                                is ByteArray -> "bytes" to JsonPrimitive(
                                    android.util.Base64.encodeToString(value, android.util.Base64.NO_WRAP))
                                else -> continue // 不导出任意 Java 序列化对象。
                            }
                            put(key, buildJsonObject {
                                put("type", typed.first)
                                put("value", typed.second)
                            })
                        }
                    }
                    val folders = ConversationAggregation.exportFolderBackup()
                    val exportJson = DefaultJson.encodeToString(buildJsonObject {
                        put("project", "WeaveX")
                        put("schemaVersion", 1)
                        put("appVersion", BuildConfig.VERSION_NAME)
                        put("preferences", preferences)
                        folders?.let { put("conversationAggregation", it) }
                        val groupsFile = KnownPaths.moduleData / "conversation_groups.json"
                        if (groupsFile.exists()) {
                            put("conversationGroups", DefaultJson.parseToJsonElement(groupsFile.readText()))
                        }
                    })
                    requireNotNull(contentResolver.openOutputStream(uri, "w")).use { fos ->
                        fos.writer().use { it.write(exportJson) }
                    }
                    folders != null
                }.onFailure {
                    showToastSuspend("导出失败：${it.message ?: "未知错误"}")
                    WeLogger.e("WePrefs", "failed to export", it)
                }.onSuccess { showToastSuspend(if (it) "导出成功" else "账号未就绪，导出未包含对话归拢") }
                withContext(Dispatchers.Main) { finish() }
            }
        }
        exportLauncher.launch("weavex_prefs_backup.json")
    }
}

private suspend fun Context.confirmFolderSql(): Boolean = withContext(Dispatchers.Main) {
    kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
        fun answer(allow: Boolean) {
            if (continuation.isActive) continuation.resumeWith(Result.success(allow))
        }
        val dialog = android.app.AlertDialog.Builder(this@confirmFolderSql)
            .setTitle("归拢备份含自定义 SQL 规则")
            .setMessage("恢复后这些规则会查询微信数据库。仅在信任备份来源时恢复。跳过将保留现有归拢，继续导入其他设置。")
            .setPositiveButton("恢复归拢") { _, _ -> answer(true) }
            .setNegativeButton("跳过归拢") { _, _ -> answer(false) }
            .setOnCancelListener { answer(false) }
            .show()
        continuation.invokeOnCancellation { dialog.window?.decorView?.post { dialog.dismiss() } }
    }
}

// 旧备份可能包含已经退役的功能。只跳过这些键，保留其余设置与本地文件。
internal fun isRetiredPluginPreference(key: String): Boolean =
    key == "脚本引擎 (Python)" || key == "脚本引擎 (Java)" ||
        key.startsWith("python.plugin.") || key == "python.trust_warning.accepted" ||
        key == "python_editor_soft_wrap" || key.startsWith("script_plugin_") ||
        key.startsWith("Hchat_script_plugin_")

private fun importConfig(context: Context) {
    TransparentActivity.launch(context) {
        val importLauncher = registerForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri == null) {
                finish()
                return@registerForActivityResult
            }
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching {
                    val jsonString = requireNotNull(contentResolver.openInputStream(uri)).use { fis ->
                        fis.reader().readText()
                    }
                    val backup = DefaultJson.parseToJsonElement(jsonString).jsonObject
                    require(backup["project"]?.jsonPrimitive?.content == "WeaveX" &&
                        backup["schemaVersion"]?.jsonPrimitive?.intOrNull == 1) {
                        "仅支持 WeaveX v1 配置备份"
                    }
                    // 先校验全部内容，再写入；不允许备份指定任意文件路径。
                    val original = requireNotNull(backup["preferences"]).jsonObject
                    val values = original.filterNot { isRetiredPluginPreference(it.key) }.mapValues { (key, element) ->
                        require(key.isNotBlank() && !key.endsWith(com.binext.weavex.preferences.MmkvPrefsImpl.TYPE_SUFFIX))
                        val entry = element.jsonObject
                        val value = requireNotNull(entry["value"])
                        when (entry["type"]?.jsonPrimitive?.content) {
                            "bool" -> value.jsonPrimitive.boolean
                            "int" -> value.jsonPrimitive.int
                            "long" -> value.jsonPrimitive.long
                            "float" -> value.jsonPrimitive.float.also { require(it.isFinite()) }
                            "string" -> value.jsonPrimitive.also { require(it.isString) }.content
                            "stringSet" -> (value as JsonArray).mapTo(HashSet()) {
                                it.jsonPrimitive.also { item -> require(item.isString) }.content
                            }
                            "bytes" -> android.util.Base64.decode(value.jsonPrimitive.content, android.util.Base64.NO_WRAP)
                            else -> error("不支持的配置类型")
                        }
                    }
                    val groups = backup["conversationGroups"]?.let {
                        DefaultJson.decodeFromString<List<com.binext.weavex.features.items.chat.ConversationGrouping.ChatGroup>>(it.toString())
                        it.toString()
                    }
                    val folderResult = backup["conversationAggregation"]?.let {
                        ConversationAggregation.restoreFolderBackup(it) { confirmFolderSql() }
                    } ?: "备份未包含对话归拢"
                    for ((key, value) in values) {
                        WePrefs.default.putObject(key, value)
                    }
                    if (groups != null) {
                        val target = KnownPaths.moduleData / "conversation_groups.json"
                        target.parent?.toFile()?.mkdirs()
                        target.writeText(groups)
                    }
                    val skipped = original.size - values.size
                    if (skipped > 0) "$folderResult，已跳过 $skipped 项退役插件设置" else folderResult
                }.onFailure {
                    showToastSuspend("导入失败：${it.message ?: "未知错误"}")
                    WeLogger.e("WePrefs", "failed to import", it)
                }.onSuccess { showToastSuspend("导入成功，$it。请重启微信") }
                withContext(Dispatchers.Main) { finish() }
            }
        }
        importLauncher.launch(arrayOf("application/json"))
    }
}

private fun checkForUpdate(
    onAvailable: (UpdateResult.UpdateAvailable) -> Unit,
    onError: (String) -> Unit,
) {
    CoroutineScope(Dispatchers.Main).launch {
        showToastSuspend("正在检查更新...")
        when (val result = AppUpdater.checkForUpdate()) {
            UpdateResult.UpToDate -> showToastSuspend("已是最新版本")
            is UpdateResult.UpdateAvailable -> onAvailable(result)
            is UpdateResult.Error -> {
                WeLogger.e("AppUpdater", "failed to check for updates", result.cause)
                onError(result.cause.message ?: "未知错误")
            }
        }
    }
}

// ---------------------------------------------------------------------------
//  Dialogs (miuix WindowDialog)
// ---------------------------------------------------------------------------

@Composable
private fun ClearConfigDialog(show: Boolean, onDismiss: () -> Unit) {
    MiuixConfirmDialog(
        show = show,
        title = "清除模块配置",
        message = "确定清除配置? (警告: 此操作不可逆!)",
        confirmText = "清除",
        onDismiss = onDismiss,
        onConfirm = {
            onDismiss()
            CoroutineScope(Dispatchers.IO).launch {
                showToastSuspend("正在清除...")
                WePrefs.default.clear()
                showToastSuspend("清除成功!")
            }
        },
    )
}

/** 更新日志的一行：分类标签 + 描述。 */
private data class ChangelogEntry(val label: String, val text: String)

/**
 * 把 GitHub Release 的 Markdown 正文解析成「标签 + 描述」列表。
 * 标签按关键词归类（修复 / 新增 / 优化 / 移除 / 变更），识别不出时归入「变更」。
 */
private fun parseChangelog(raw: String?): List<ChangelogEntry> =
    raw.orEmpty()
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("```") }
        .map { line ->
            val text = line.trimStart('-', '*', '•', ' ').trim()
            val label = when {
                text.contains("修复") || text.contains("解决") || text.contains("fix", true) -> "修复"
                text.contains("新增") || text.contains("添加") || text.contains("支持") ||
                    text.contains("feat", true) -> "新增"
                text.contains("优化") || text.contains("改进") || text.contains("提升") ||
                    text.contains("perf", true) -> "优化"
                text.contains("移除") || text.contains("删除") -> "移除"
                else -> "变更"
            }
            ChangelogEntry(label, text)
        }
        .filter { it.text.isNotBlank() }
        .take(40)
        .toList()

@Composable
private fun UpdateAvailableDialog(
    info: UpdateResult.UpdateAvailable?,
    onDismiss: () -> Unit,
    context: Context,
) {
    WindowDialog(show = info != null, title = "发现新版本", onDismissRequest = onDismiss) {
        val target = info ?: return@WindowDialog
        val entries = remember(target) { parseChangelog(target.info.changelog) }
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = target.info.versionName,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "当前 ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(bottom = 5.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "完整包",
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "GitHub 下载后覆盖安装，不会丢数据",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            if (entries.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "本次更新内容",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    entries.forEach { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(WxPalette.cardBackground())
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = entry.label,
                                    fontSize = 10.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = entry.text,
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            TextButton(
                text = "立即更新",
                onClick = {
                    onDismiss()
                    CoroutineScope(Dispatchers.Default).launch {
                        AppUpdater.downloadAndInstall(context, target.info)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
            Spacer(Modifier.height(6.dp))
            TextButton(
                text = "以后再说",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "下载遇到困难？点击前往 GitHub Releases",
                fontSize = 11.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    RELEASES_PAGE.toUri()
                                )
                            )
                        }
                    }
                    .padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun UpdateErrorDialog(message: String?, onDismiss: () -> Unit) {
    MiuixMessageDialog(
        show = message != null,
        title = "检查更新失败",
        message = "错误信息: ${message.orEmpty()}",
        dismissText = "关闭",
        onDismiss = onDismiss,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChangelogDialog(show: Boolean, onDismiss: () -> Unit, context: Context) {
    var releases by remember { mutableStateOf<List<ReleaseItem>?>(null) }
    var loadingError by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableStateOf(0) }

    LaunchedEffect(show, retryTick) {
        if (!show) return@LaunchedEffect
        releases = null
        loadingError = null
        AppUpdater.getReleaseHistory()
            .onSuccess { releases = it }
            .onFailure { loadingError = it.message ?: "未知错误" }
    }

    WindowDialog(show = show, title = "更新记录", onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            when {
                releases == null && loadingError == null -> {
                    Box(modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                loadingError != null -> {
                    Box(modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = "加载失败", color = MiuixTheme.colorScheme.error)
                            Spacer(Modifier.height(8.dp))
                            Text(text = loadingError!!, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            Spacer(Modifier.height(12.dp))
                            TextButton(text = "重试", onClick = { retryTick++ })
                        }
                    }
                }
                releases.isNullOrEmpty() -> {
                    Box(modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp), contentAlignment = Alignment.Center) {
                        Text(text = "暂无更新记录", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
                else -> {
                    Box(modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)) {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(vertical = 4.dp),
                        ) {
                            items(releases!!, key = { it.tag }) { release ->
                                ChangelogItem(release, onClick = {
                                    release.url.toUri().openInSystem(context, true)
                                })
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            TextButton(
                text = "关闭",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

@Composable
private fun ChangelogItem(release: ReleaseItem, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = release.name,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (release.isPrerelease) {
                    Text(
                        text = "预发布",
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MiuixTheme.colorScheme.secondaryContainer)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = formatReleaseDate(release.publishedAt),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (release.body.isNotBlank()) {
                Text(
                    text = release.body.take(200).let { if (release.body.length > 200) "$it..." else it },
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

private fun formatReleaseDate(isoDate: String): String {
    return runCatching {
        val input = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.getDefault())
        input.timeZone = java.util.TimeZone.getTimeZone("UTC")
        val date = input.parse(isoDate) ?: return@runCatching isoDate
        val output = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
        output.format(date)
    }.getOrDefault(isoDate)
}

/** Two-button (cancel / confirm) miuix dialog. */
@Composable
private fun MiuixConfirmDialog(
    show: Boolean,
    title: String,
    message: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    dismissText: String = "取消",
) {
    WindowDialog(show = show, title = title, onDismissRequest = onDismiss) {
        Column {
            Text(text = message)
            Spacer(Modifier.height(20.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                TextButton(text = dismissText, onClick = onDismiss, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(20.dp))
                TextButton(
                    text = confirmText,
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

/** Single-button (dismiss only) miuix dialog. */
@Composable
private fun MiuixMessageDialog(
    show: Boolean,
    title: String,
    message: String,
    dismissText: String,
    onDismiss: () -> Unit,
) {
    WindowDialog(show = show, title = title, onDismissRequest = onDismiss) {
        Column {
            Text(text = message)
            Spacer(Modifier.height(20.dp))
            TextButton(
                text = dismissText,
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}


// ---------------------------------------------------------------------------
//  Open-source license screen
// ---------------------------------------------------------------------------

@Composable
fun LicenseScreen(onBack: () -> Unit) {
    val libraries = remember {
        Libs.Builder().withJson(AboutLibrariesProvider.ABOUT_LIBRARIES_JSON).build().libraries
    }

    val queryState = rememberTextFieldState()
    val query = queryState.text.toString()
    val filtered = remember(query, libraries) {
        if (query.isBlank()) libraries
        else libraries.filter { lib ->
            lib.name.contains(query, ignoreCase = true) ||
                    lib.developers.any { it.name?.contains(query, ignoreCase = true) == true } ||
                    lib.description?.contains(query, ignoreCase = true) == true
        }
    }

    PageScaffold(
        title = "开放源代码库",
        largeTitle = "开放源代码库",
        onBack = onBack,
    ) { _ ->
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp),
      ) {
        item {
            SearchField(
                state = queryState,
                modifier = Modifier.padding(top = 12.dp).fillMaxWidth(),
                label = "搜索库",
                showClose = query.isNotEmpty(),
                onClose = { queryState.clearText() },
            )
        }

        item {
            MiuixSmallTitle(
                text = if (query.isBlank()) "${libraries.size} 个库" else "${filtered.size}/${libraries.size} 个库",
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        if (filtered.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "找不到「$query」的结果",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        } else {
            items(filtered, key = { it.uniqueId }) { library ->
                LibraryRow(library, modifier = Modifier.padding(top = 12.dp))
            }
        }

        item { Spacer(Modifier.height(CONTENT_BOTTOM_INSET)) }
      }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryRow(library: Library, modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = library.name,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                library.artifactVersion?.let { version ->
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = version,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }

            val author = library.developers.firstOrNull()?.name ?: library.organization?.name
            if (!author.isNullOrBlank()) {
                Text(
                    text = author,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            library.description?.takeIf { it.isNotBlank() }?.let { desc ->
                Text(
                    text = desc,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            if (library.licenses.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    library.licenses.forEach { license ->
                        Text(
                            text = license.name,
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(WxPalette.cardBackground())
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
//  Acknowledgements screen
// ---------------------------------------------------------------------------

@Composable
fun AcknowledgementsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    PageScaffold(
        title = "鸣谢",
        largeTitle = "鸣谢",
        onBack = onBack,
    ) { _ ->
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp),
      ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
                    .background(MiuixTheme.colorScheme.surface)
                    .padding(top = 24.dp, bottom = 20.dp),
            ) {
                Text(
                    text = "鸣谢名单",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }
        }

        item {
            SoftCard(
                contentPadding = 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "WeaveX 在 WeKit（Ujhhgtg）与 WCX（Johnny520）的开源成果基础上独立维护。感谢原作者和所有贡献者。",
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        lineHeight = 22.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "直接上游 WCX：https://github.com/Johnny520/wcx\nAI 好友档案与群聊总结的早期实现参考自 AARCNoa/zhiyou。\n感谢 Hchat 及其他开源贡献者。\nWeaveX 维护者：binext（github.com/binext/WeaveX）",
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        lineHeight = 22.sp,
                    )
                }
            }
        }

        item {
            Spacer(Modifier.height(12.dp))
            SoftCard(
                contentPadding = 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, "https://github.com/Ujhhgtg/WeKit".toUri())
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            }.onFailure {
                                WeLogger.e("Settings", "failed to open wekit url", it)
                            }
                        }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "WeKit",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.primary,
                    )
                    Text(
                        text = ":",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Text(
                        text = "https://github.com/Ujhhgtg/WeKit",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        textDecoration = TextDecoration.Underline,
                    )
                }
            }
        }

        item { Spacer(Modifier.height(CONTENT_BOTTOM_INSET)) }
      }
    }
}
