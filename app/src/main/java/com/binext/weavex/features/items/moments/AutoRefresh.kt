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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import com.binext.weavex.features.api.ui.WeMomentsApi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Feature(name = "自动刷新", categories = ["朋友圈"], description = "定时请求同步朋友圈，帮助及时发现新动态")
object AutoRefresh : ClickableFeature(), IResolveDex {

    private const val TAG = "AutoRefresh"
    private const val DEFAULT_INTERVAL_MINUTES = 30L

    private var intervalMinutes by WePrefs.prefOption("moments_auto_refresh_interval_minutes", DEFAULT_INTERVAL_MINUTES)

    fun interface IRefreshListener {
        fun onRefresh()
    }

    private val refreshListeners = CopyOnWriteArrayList<IRefreshListener>()
    private val requestLock = Mutex()
    private var nextAt by mutableStateOf(0L)
    private var lastAt by mutableStateOf(0L)
    private var storedAt by mutableStateOf(0L)
    private var result by mutableStateOf("尚未请求")
    private val storedListener = WeMomentsApi.PostStoredListener { storedAt = System.currentTimeMillis() }

    private fun time(value: Long) = if (value == 0L) "暂无" else
        SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date(value))

    fun addListener(listener: IRefreshListener) {
        refreshListeners.add(listener)
    }

    fun removeListener(listener: IRefreshListener) {
        refreshListeners.remove(listener)
    }

    @Volatile private var refreshJob: Job? = null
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
        WeMomentsApi.addPostStoredListener(storedListener)
        startRefreshingJob()
    }

    override fun onDisable() {
        refreshJob?.cancel()
        refreshJob = null
        nextAt = 0L
        WeMomentsApi.removePostStoredListener(storedListener)
    }

    private fun startRefreshingJob() {
        refreshJob?.cancel()
        val interval = intervalMinutes.coerceIn(1L, 9999L) * 60_000L
        nextAt = System.currentTimeMillis() + interval
        refreshJob = scope.launch {
            while (isActive) {
                delay(interval)
                nextAt = System.currentTimeMillis() + interval
                launch { refreshMoments("定时") }
            }
        }
    }

    private suspend fun refreshMoments(source: String) {
        if (!requestLock.tryLock()) {
            WeLogger.i(TAG, "$source 刷新与正在执行的请求重合")
            return
        }
        try {
            lastAt = System.currentTimeMillis()
            result = "$source · 正在请求"
            val response = methodDoFpList.method.invoke(
                snsLogicSnsServer, 1, "@__weixintimtline", false, false, 0
            )
            result = if (response == false) "$source · 微信返回 false" else "$source · 已调用微信刷新"
            WeLogger.i(TAG, result)
            // 入库事件独立监听。延后扫描缓存不代表网络请求已经完成。
            delay(2_000)
            refreshListeners.forEach { listener ->
                runCatching { listener.onRefresh() }.onFailure { WeLogger.w(TAG, "刷新后扫描失败", it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            result = "$source · 请求失败"
            WeLogger.w(TAG, result, e)
        } finally {
            requestLock.unlock()
        }
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var intervalInput by remember { mutableStateOf(intervalMinutes.toString()) }

            val minutes = intervalInput.toLongOrNull()?.takeIf { it in 1L..9999L }
            AlertDialogContent(
                title = { Text("自动刷新") },
                text = {
                    MomentsSettingsColumn {
                        MomentsSection("刷新计划", style = SettingsGroupStyle.Grouped) {
                            Text("定时请求微信同步朋友圈，减少动态发现不及时造成的提醒和互动延迟。点赞和评论从发现动态时分别计时。")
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
                            Text(if (minutes == null) "请输入 1 到 9999 分钟。" else
                                "间隔越短，耗电和流量可能越多。后台限制或网络异常可能延迟同步。")
                        }
                        MomentsSection("本次运行", style = SettingsGroupStyle.Grouped) {
                            Text("上次请求  ${time(lastAt)}")
                            Text("请求状态  $result")
                            Text("最近动态入库  ${time(storedAt)}")
                            Text("下次预计请求  ${if (nextAt == 0L) "未开启" else time(nextAt)}")
                            Text("调用刷新后不一定有新动态。入库时间也包含微信自行同步的结果。")
                            Button(enabled = nextAt != 0L, onClick = {
                                refreshJob?.let { job -> CoroutineScope(job + Dispatchers.IO).launch { refreshMoments("手动") } }
                            }) { Text("立即刷新") }
                        }
                    }
                },
                confirmButton = {
                    Button(enabled = minutes != null, onClick = {
                        val previous = intervalMinutes
                        intervalMinutes = minutes ?: return@Button
                        if (refreshJob?.isActive == true && intervalMinutes != previous) startRefreshingJob()
                        showToast("已保存")
                        onDismiss()
                    }) { Text("保存") }
                },
                dismissButton = { TextButton(onDismiss) { Text("取消") } }
            )
        }
    }
}
