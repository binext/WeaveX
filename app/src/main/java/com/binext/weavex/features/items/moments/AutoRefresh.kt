package com.binext.weavex.features.items.moments

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.binext.weavex.ui.content.OutlinedTextField
import com.binext.weavex.ui.content.SettingsGroupStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.ujhhgtg.reflekt.reflekt
import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.dexkit.dsl.dexMethod
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.preferences.WePrefs
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.showToast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.minutes

@Feature(name = "自动刷新", categories = ["朋友圈"], description = "定时自动刷新朋友圈列表")
object AutoRefresh : ClickableFeature(), IResolveDex {

    private const val TAG = "AutoRefresh"
    private const val DEFAULT_INTERVAL_MINUTES = 30L

    private var intervalMinutes by WePrefs.prefOption("moments_auto_refresh_interval_minutes", DEFAULT_INTERVAL_MINUTES)

    /** 本地候选无法反映尚未同步的动态，只对短间隔刷新有限节流。 */
    private var onlyWhenNeeded by WePrefs.prefOption("moments_auto_refresh_only_when_needed", true)

    private const val MAX_CONSECUTIVE_SKIPS = 5

    private fun skipLimit(minutes: Long) =
        (30L / minutes.coerceAtLeast(1L) - 1L).coerceIn(0L, MAX_CONSECUTIVE_SKIPS.toLong()).toInt()

    fun interface IRefreshListener {
        fun onRefresh()
    }

    /** 候选提供者：返回当前待处理候选数；返回负值表示不参与判断（如自动点赞关闭或处于"刷到即时"模式）。 */
    fun interface ICandidateProvider {
        fun pendingCandidateCount(): Int
    }

    private val refreshListeners = CopyOnWriteArrayList<IRefreshListener>()
    private val candidateProviders = CopyOnWriteArrayList<ICandidateProvider>()

    @Volatile
    private var consecutiveSkips = 0

    fun addListener(listener: IRefreshListener) {
        refreshListeners.add(listener)
    }

    fun removeListener(listener: IRefreshListener) {
        refreshListeners.remove(listener)
    }

    fun addCandidateProvider(provider: ICandidateProvider) {
        candidateProviders.add(provider)
    }

    fun removeCandidateProvider(provider: ICandidateProvider) {
        candidateProviders.remove(provider)
    }

    private var refreshJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val methodGetSnsCore by dexMethod {
        matcher {
            usingEqStrings("getCore", "com.tencent.mm.plugin.sns.model.SnsCore")
        }
    }

    private val methodDoFpList by dexMethod {
        matcher {
            usingEqStrings("doFpList", $$"com.tencent.mm.plugin.sns.model.SnsLogic$SnsServer")
        }
    }

    private val snsLogicSnsServer by lazy {
        val snsCore = methodGetSnsCore.method.invoke(null)
        snsCore.reflekt().firstField {
            type = methodDoFpList.method.declaringClass
        }.get()!!
    }

    override fun onEnable() {
        consecutiveSkips = 0
        startRefreshingJob()
    }

    override fun onDisable() {
        refreshJob?.cancel()
        refreshJob = null
    }

    private fun startRefreshingJob() {
        refreshJob?.cancel()
        val interval = intervalMinutes.coerceAtLeast(1L)
        refreshJob = scope.launch {
            while (isActive) {
                delay(interval.minutes)
                refreshMoments()
            }
        }
    }

    private suspend fun refreshMoments() {
        try {
            // 「无待点赞动态时减少刷新」：只在有参与者（全量模式自动点赞）时生效；
            // 自动点赞关闭或"刷到即时"模式下，刷新行为与原来完全一致。
            val limit = skipLimit(intervalMinutes)
            if (onlyWhenNeeded && limit > 0 && !AutoCommentMoments.wantsRefresh() && !MomentsNotification.wantsRefresh()) {
                val counts = candidateProviders.map { runCatching { it.pendingCandidateCount() }.getOrDefault(-1) }
                    .filter { it >= 0 }
                if (counts.isNotEmpty()) {
                    val total = counts.sum()
                    if (total == 0 && consecutiveSkips < limit) {
                        consecutiveSkips++
                        return
                    }
                }
            }
            consecutiveSkips = 0
            methodDoFpList.method.invoke(
                snsLogicSnsServer,
                1, "@__weixintimtline", false, false, 0
            )
            // 稳定期：等时间线刷新的网络路径热起来再触发点赞扫描（先刷新、后点赞）。
            delay(2_000)
            refreshListeners.forEach { it.onRefresh() }
        } catch (e: Exception) {
            WeLogger.w(TAG, "exception during refreshing: ${e.message}")
        }
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var intervalInput by remember { mutableStateOf(intervalMinutes.toString()) }
            var onlyWhenNeededInput by remember { mutableStateOf(onlyWhenNeeded) }

            val minutes = intervalInput.toLongOrNull()?.takeIf { it in 1L..9999L }
            AlertDialogContent(
                title = { Text("自动刷新") },
                text = {
                    MomentsSettingsColumn {
                        MomentsSection("刷新计划", style = SettingsGroupStyle.Grouped) {
                            OutlinedTextField(intervalInput, { value ->
                                if (value.length <= 4 && value.all { it in '0'..'9' }) intervalInput = value
                            }, label = { Text("刷新间隔（分钟）") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth(), isError = minutes == null,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                val columns = if (maxWidth >= (288 * LocalDensity.current.fontScale).dp) 6 else 3
                                Column {
                                    listOf(1L, 5L, 10L, 15L, 30L, 60L).chunked(columns).forEach { row ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                            row.forEach { preset ->
                                                MomentsChoice("$preset", minutes == preset, Modifier.weight(1f),
                                                    compact = true, singleChoice = true) { intervalInput = preset.toString() }
                                            }
                                        }
                                    }
                                }
                            }
                            val limit = skipLimit(minutes ?: 1L)
                            val detail = when {
                                minutes == null -> "请输入 1 到 9999 分钟。"
                                !onlyWhenNeededInput -> "已关闭，按设置的间隔刷新。"
                                limit == 0 -> "当前间隔不额外跳过刷新。"
                                AutoCommentMoments.wantsRefresh() || MomentsNotification.wantsRefresh() ->
                                    "有自动评论或关注提醒需要同步，当前不跳过。"
                                !AutoLikeMoments.checksCandidates() -> "后台自动点赞未开启，当前不跳过。"
                                else -> "无候选时最多连续跳过 ${limit} 轮，每 ${minutes * (limit + 1)} 分钟至少尝试刷新一次。"
                            }
                            MomentsSwitch("无待点赞动态时减少刷新", onlyWhenNeededInput,
                                description = "仅用于后台自动点赞。$detail") { onlyWhenNeededInput = it }
                        }
                    }
                },
                confirmButton = {
                    Button(enabled = minutes != null, onClick = {
                        intervalMinutes = minutes ?: return@Button
                        onlyWhenNeeded = onlyWhenNeededInput
                        consecutiveSkips = 0
                        if (isEnabled) startRefreshingJob()
                        showToast("已保存")
                        onDismiss()
                    }) { Text("保存") }
                },
                dismissButton = { TextButton(onDismiss) { Text("取消") } }
            )
        }
    }
}
