package com.binext.weavex.features.items.beautify.home_screen_panel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import com.binext.weavex.ui.content.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Arrow_back
import com.composables.icons.materialsymbols.outlined.Chevron_right
import com.composables.icons.materialsymbols.outlined.Edit
import com.composables.icons.materialsymbols.outlined.My_location
import com.composables.icons.materialsymbols.outlined.Person_pin

import com.binext.weavex.features.items.beautify.resolveBeautifyText

import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.AppearanceSettingsSwitch
import com.binext.weavex.ui.content.m3.IntNumberPickerWidget

@Composable
internal fun HomeSidePanelPanelSettings(
    state: HomeSidePanelUiState,
    panelState: HomeSidePanelState,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom).asPaddingValues())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsHeader("侧栏设置", panelState::closeCardSettings)
        AppearanceSettingsSection("编辑与显示") {
            Button(onClick = panelState::enterEditMode) { Text("进入编辑模式") }
            AppearanceSettingsSwitch(
                "在微信标题栏显示「我」组件", state.showToolbarProfile,
                onCheckedChange = panelState::setShowToolbarProfile,
            )
            AppearanceSettingsSwitch(
                "隐藏微信标题栏微信字样", state.hideWeChatTitle,
                enabled = state.showToolbarProfile, onCheckedChange = panelState::setHideWeChatTitle,
            )
        }
    }
}

@Composable
internal fun HomeSidePanelDateTimeSettings(
    card: DateTimeCardConfig,
    panelState: HomeSidePanelState,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom).asPaddingValues())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsHeader(
            "日期与时间设置",
            panelState::closeCardSettings,
        )
        AppearanceSettingsSection("日期显示") {
            AppearanceSettingsSwitch("显示农历", card.showLunarCalendar) {
                panelState.updateDateTimeLunarCalendar(card.id, it)
            }
        }
    }
}

@Composable
internal fun HomeSidePanelWeatherSettings(
    card: WeatherCardConfig,
    panelState: HomeSidePanelState,
) {
    val settingsByCard by panelState.weatherSettings.collectAsStateWithLifecycle()
    val settings = settingsByCard[card.id] ?: WeatherSettingsUiState(selectedCity = card.city)
    var query by remember(card.id, settings.searchQuery) { mutableStateOf(settings.searchQuery) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom).asPaddingValues())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsHeader("天气设置", panelState::closeCardSettings)
        Text(
            "当前城市：%1\$s %2\$s".format(settings.selectedCity.province, settings.selectedCity.city),
            style = MaterialTheme.typography.titleMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { panelState.detectWeatherLocation(card.id) },
                modifier = Modifier
                    .weight(1f)
                    .height(72.dp),
                enabled = !settings.actionInProgress,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(MaterialSymbols.Outlined.My_location, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(
                        "自动检测",
                        maxLines = 1,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            OutlinedButton(
                onClick = { panelState.readWeatherFromProfile(card.id) },
                modifier = Modifier
                    .weight(1f)
                    .height(72.dp),
                enabled = !settings.actionInProgress,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(MaterialSymbols.Outlined.Person_pin, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(
                        "从个人资料读取",
                        maxLines = 1,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
        if (settings.actionInProgress) {
            Text(
                "加载中…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                panelState.searchWeatherCities(card.id, it)
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !settings.actionInProgress,
            singleLine = true,
            label = { Text("搜索城市") },
        )
        if (settings.searchResults.isNotEmpty()) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                settings.searchResults.forEachIndexed { index, city ->
                    val selected = city.cityNum == settings.selectedCity.cityNum
                    ListItem(
                        headlineContent = { Text(city.city + city.district.orEmpty()) },
                        supportingContent = { Text("${city.province} · ${city.cityNum}") },
                        trailingContent = { RadioButton(selected = selected, onClick = null) },
                        colors = ListItemDefaults.colors(
                            containerColor = if (selected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !settings.actionInProgress) {
                                panelState.updateWeatherCity(card.id, city)
                            },
                    )
                    if (index != settings.searchResults.lastIndex) {
                        HorizontalDivider(modifier = Modifier.padding(start = 56.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun HomeSidePanelWalletSettings(
    card: WalletCardConfig,
    panelState: HomeSidePanelState,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom).asPaddingValues())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsHeader("钱包设置", panelState::closeCardSettings)
        AppearanceSettingsSection("余额显示") {
            AppearanceSettingsSwitch(
                "默认隐藏余额", card.hideBalanceByDefault, description = "打开侧栏时隐藏金额",
            ) { panelState.updateWalletMask(card.id, it) }
        }
        Text(
            "启用后，点击钱包卡片可临时显示或隐藏余额；关闭侧栏后自动恢复隐藏。临时状态不会保存。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

@Composable
internal fun HomeSidePanelHitokotoSettings(
    card: HitokotoCardConfig,
    runtime: HitokotoUiState,
    panelState: HomeSidePanelState,
) {
    var draft by remember(card.id, card.settings) { mutableStateOf(card.settings) }
    val lengthUpperBound = remember(card.settings) {
        maxOf(500, card.settings.minLength ?: 0, card.settings.maxLength ?: 0)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom).asPaddingValues())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsHeader("一言设置", panelState::closeCardSettings)
        AppearanceSettingsSection("分类") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                hitokotoCategoryLabels.forEach { (code, labelRes) ->
                    FilterChip(
                        selected = code in draft.categories,
                        onClick = {
                            draft = draft.copy(
                                categories = if (code in draft.categories) {
                                    draft.categories - code
                                } else {
                                    draft.categories + code
                                },
                            )
                        },
                        label = { Text(labelRes) },
                    )
                }
            }
        }
        AppearanceSettingsSection("字数范围") {
            IntNumberPickerWidget(
                title = "最短长度",
                value = draft.minLength ?: 0,
                startInt = 0,
                endInt = lengthUpperBound,
                stepSize = 1,
                subduedValue = draft.minLength == null,
                onValueClick = {
                    draft = draft.copy(minLength = if (draft.minLength == null) 0 else null)
                },
                onValueChange = { draft = draft.copy(minLength = it) },
            )
            IntNumberPickerWidget(
                title = "最长长度",
                value = draft.maxLength ?: 0,
                startInt = 0,
                endInt = lengthUpperBound,
                stepSize = 1,
                subduedValue = draft.maxLength == null,
                onValueClick = {
                    draft = draft.copy(maxLength = if (draft.maxLength == null) 0 else null)
                },
                onValueChange = { draft = draft.copy(maxLength = it) },
            )
        }
        AppearanceSettingsSection("显示信息") {
            AppearanceSettingsSwitch("显示来源", draft.showSource) { draft = draft.copy(showSource = it) }
            AppearanceSettingsSwitch("显示作者", draft.showAuthor) { draft = draft.copy(showAuthor = it) }
        }
        if (runtime is HitokotoUiState.Error) {
            Text(
                androidx.compose.ui.platform.LocalContext.current.resolveBeautifyText(runtime.message),
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { draft = HitokotoSettings() },
                modifier = Modifier.weight(1f),
            ) {
                Text("恢复默认")
            }
            Button(
                onClick = { panelState.updateHitokotoSettings(card.id, draft) },
                modifier = Modifier.weight(1f),
            ) {
                Text("保存")
            }
        }
    }
}

@Composable
internal fun SettingsHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth(),
    ) {
        IconButton(onClick = onBack) {
            Icon(MaterialSymbols.Outlined.Arrow_back, contentDescription = "返回")
        }
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
}

private val hitokotoCategoryLabels = linkedMapOf(
    "a" to "动画",
    "b" to "漫画",
    "c" to "游戏",
    "d" to "文学",
    "e" to "原创",
    "f" to "网络",
    "g" to "其他",
    "h" to "影视",
    "i" to "诗词",
    "j" to "网易云",
    "k" to "哲学",
    "l" to "抖机灵",
)
