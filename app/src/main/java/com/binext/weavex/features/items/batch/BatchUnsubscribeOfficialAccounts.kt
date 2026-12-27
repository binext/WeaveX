package com.binext.weavex.features.items.batch

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.dexkit.dsl.dexClass
import com.binext.weavex.features.core.Feature
import com.binext.weavex.features.api.core.WeConversationApi
import com.binext.weavex.features.api.core.WeDatabaseApi
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.preferences.WePrefs
import com.binext.weavex.features.api.core.models.WeOfficialAccount
import com.binext.weavex.features.api.core.models.OfficialAccountKind
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.AppearanceSettingsListItem
import com.binext.weavex.ui.content.AppearanceSettingsColumn
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.AppearanceSettingsSwitch
import com.binext.weavex.ui.content.ContactsSelector
import com.binext.weavex.ui.content.SortMode
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.showComposeDialog
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.showToast
import com.binext.weavex.utils.android.showToastSuspend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 公众号批量取关。
 *
 * 取关路径分两级，用户在弹窗里可以切换：
 * 1. **原生（默认）**：调用微信自己的「公众号会话列表批量取消关注」实现
 *    （8.0.80 = hy.f0#unSubscribeAllContacts(List)，内部走 NetSceneBatchModContactType
 *    `/cgi-bin/micromsg-bin/batchmodcontacttype` + BizContactDeleteUtil，服务端真取关，
 *    并复用微信自己的进度框）；
 * 2. **本地解绑（降级）**：删 rcontact / bizinfo 里的记录并把会话从列表移除。
 *    只是本地解绑，**可能被服务端还原**（下次同步联系人时又回来）。
 */
@Feature(
    name = "公众号批量取关",
    categories = ["批量操作"],
    description = "列出全部关注的公众号，多选后批量取消关注（优先调用微信原生批量取关）"
)
object BatchUnsubscribeOfficialAccounts : ClickableFeature(), IResolveDex {

    private const val TAG = "BatchUnsubscribeOfficialAccounts"

    override val noSwitchWidget = true

    private const val PREF_NATIVE = "batch_unsub_official_use_native"

    private var useNative by WePrefs.prefOption(PREF_NATIVE, true)

    private const val CONCURRENCY = 2
    private const val PACE_MS = 60L
    private const val TOTAL_TIMEOUT_MS = 5 * 60 * 1000L

    /** 原生取关提交后等多久再回头核对（微信是异步 netscene）。 */
    private const val VERIFY_DELAY_MS = 3_000L

    /**
     * 注意：`noSwitchWidget = true` 的动作型功能在设置页没有开关，`ClickableFeature.shouldEnableOnStartup`
     * 因此可能是 false —— `onEnable()` 不保证被调用。所以 scope 不能依赖 onEnable 初始化，
     * 这里改成「第一次用的时候懒创建」（仓库里其它 batch 功能是每次动作 new 一个 scope，同理）。
     */
    private var scopeRef: CoroutineScope? = null
    private var runningJob: Job? = null

    private fun ensureScope(): CoroutineScope {
        val existing = scopeRef
        if (existing != null && existing.isActive) return existing
        val created = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scopeRef = created
        return created
    }

    /**
     * 微信 Flutter 公众号会话插件（8.0.80 = hy.f0），实现了 pigeon 的
     * com.tencent.pigeon.biz.ConversationListApi，含 unSubscribeAllContacts(List) / unSubscribeContact(String)。
     *
     * 唯一性锚点：同时含 "MicroMsg.FlutterBizConversationPlugin" 与
     * "batch unsubscribe finished, reload now" 的类在全 APK 只有一个（即该类）。
     */
    private val classBizConversationPlugin by dexClass(allowFailure = true) {
        matcher {
            usingEqStrings(
                "MicroMsg.FlutterBizConversationPlugin",
                "batch unsubscribe finished, reload now"
            )
        }
    }

    override fun onEnable() {
        ensureScope()
    }

    override fun onDisable() {
        runningJob?.cancel()
        runningJob = null
        scopeRef?.cancel()
        scopeRef = null
    }

    // ------------------------------------------------------------------ 数据

    private data class BizAccount(
        val username: String,
        val nickname: String,
        val remark: String,
        val lastMessage: Long,
        val kind: OfficialAccountKind,
        val avatarUrl: String,
    ) {
        val title: String get() = remark.ifBlank { nickname }.ifBlank { username }
    }

    /** 已关注、微信识别为公众号且登记为订阅号或服务号的账号。 */
    private fun loadAccounts(): List<BizAccount> {
        val rows = WeDatabaseApi.executeQuery(
            """
            SELECT r.username AS username,
                   IFNULL(r.nickname, '') AS nickname,
                   IFNULL(r.conRemark, '') AS conRemark,
                   b.type AS bizType,
                   COALESCE(NULLIF(i.reserved2, ''), i.reserved1, '') AS avatarUrl
            FROM rcontact r
            LEFT JOIN img_flag i ON i.username = r.username
            INNER JOIN bizinfo b ON b.username = r.username
            WHERE r.username GLOB 'gh_*'
              AND (r.type & 1) != 0
              AND (r.verifyFlag & 8) != 0
              AND b.type IN (0, 1)
            """.trimIndent()
        )
        val times = WeDatabaseApi.getLastMessageTimes()
        val result = ArrayList<BizAccount>(rows.size)
        for (row in rows) {
            val username = row["username"]?.toString().orEmpty()
            if (username.isEmpty()) continue
            result += BizAccount(
                username = username,
                nickname = row["nickname"]?.toString().orEmpty(),
                remark = row["conRemark"]?.toString().orEmpty(),
                lastMessage = times[username] ?: 0L,
                kind = OfficialAccountKind.fromBizType(row["bizType"]),
                avatarUrl = row["avatarUrl"]?.toString().orEmpty(),
            )
        }
        return result.distinctBy { it.username }
    }

    // ------------------------------------------------------------------ UI

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var native by remember { mutableStateOf(useNative) }
            var loading by remember { mutableStateOf(false) }
            var accounts by remember { mutableStateOf<List<BizAccount>?>(null) }
            var selecting by remember { mutableStateOf(false) }
            val scope = androidx.compose.runtime.rememberCoroutineScope()

            if (selecting && accounts != null) {
                val loaded = accounts.orEmpty()
                val formatter = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
                val times = remember(loaded) { loaded.associate { it.username to it.lastMessage } }
                val contacts = remember(loaded) { loaded.map { WeOfficialAccount(it.username, it.title, it.avatarUrl, it.kind) } }
                ContactsSelector(
                    title = "公众号批量取关（${loaded.size} 个）",
                    contacts = contacts,
                    initialSelectedWxIds = emptySet(),
                    confirmLabel = "确认取关",
                    subtitleProvider = { contact ->
                        val time = times[contact.wxId] ?: 0L
                        val kind = (contact as? WeOfficialAccount)?.kind?.label.orEmpty()
                        if (time > 0L) "$kind · 最近消息 ${formatter.format(Date(time))}"
                        else "$kind · 暂无消息记录"
                    },
                    initialRecentTimes = times,
                    initialSortMode = SortMode.ALPHABETICAL,
                    preferenceKey = "batch_unsub_official_picker_v2",
                    onDismiss = { selecting = false; accounts = null },
                    onConfirm = { selected ->
                        if (selected.isEmpty()) {
                            showToast("请先选择要取关的公众号")
                            return@ContactsSelector
                        }
                        onDismiss()
                        confirmUnsubscribe(context, selected.toList(), native)
                    },
                )
            } else {
                AlertDialogContent(
                    title = { Text("公众号批量取关") },
                    text = {
                        AppearanceSettingsColumn {
                            AppearanceSettingsListItem(
                                headlineContent = { Text(if (loading) "正在读取公众号…" else "选择公众号") },
                                supportingContent = { Text("选择需要取消关注的公众号") },
                                modifier = Modifier.clickable(enabled = !loading) {
                                    loading = true
                                    scope.launch {
                                        val loaded = withContext(Dispatchers.IO) {
                                            runCatching { loadAccounts() }
                                                .onFailure { WeLogger.e(TAG, "读取公众号列表失败", it) }
                                                .getOrDefault(emptyList())
                                        }
                                        loading = false
                                        if (loaded.isEmpty()) showToast("没有读到关注的公众号")
                                        else { accounts = loaded; selecting = true }
                                    }
                                },
                                opensPicker = true,
                            )
                            AppearanceSettingsSection {
                                AppearanceSettingsSwitch("使用微信原生批量取关", native, "关闭后仅解除本地关注，可能被服务端还原") {
                                    native = it
                                    useNative = it
                                }
                            }
                        }
                    },
                    dismissButton = { TextButton(onDismiss) { Text("关闭") } },
                )
            }
        }
    }

    private fun confirmUnsubscribe(
        context: ComponentActivity,
        usernames: List<String>,
        native: Boolean
    ) {
        showComposeDialog(context) {
            AlertDialogContent(
                title = { Text("确认取关") },
                text = {
                    Text(
                        "将取消关注选中的 ${usernames.size} 个公众号。" +
                            if (native) {
                                "\n\n走微信原生批量取关（服务端生效，会弹出微信自己的进度框）。"
                            } else {
                                "\n\n当前为本地解绑降级方案：只删本地记录，可能被服务端还原。"
                            }
                    )
                },
                dismissButton = { TextButton(onDismiss) { Text("取消") } },
                confirmButton = {
                    Button(onClick = {
                        onDismiss()
                        startUnsubscribe(context, usernames, native)
                    }) { Text("开始") }
                }
            )
        }
    }

    // ------------------------------------------------------------- 批量执行

    private class ProgressState {
        val processed = mutableStateOf(0)
        val total = mutableStateOf(0)
        val finished = mutableStateOf(false)
        val cancelled = mutableStateOf(false)
        val message = mutableStateOf("准备中…")
    }

    private fun startUnsubscribe(
        context: ComponentActivity,
        usernames: List<String>,
        native: Boolean
    ) {
        val sc = ensureScope()
        val state = ProgressState()
        state.total.value = usernames.size

        showComposeDialog(context) {
            val processed by state.processed
            val total by state.total
            val finished by state.finished
            val message by state.message

            AlertDialogContent(
                title = { Text("公众号批量取关") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(message)
                        if (!native) {
                            Text("已处理 $processed / $total")
                        }
                    }
                },
                dismissButton = {
                    if (!finished) {
                        TextButton(onClick = {
                            state.cancelled.value = true
                            runningJob?.cancel()
                            WeLogger.i(TAG, "用户取消批量取关")
                        }) { Text("取消") }
                    }
                },
                confirmButton = {
                    if (finished) {
                        Button(onClick = onDismiss) { Text("完成") }
                    }
                }
            )
        }

        runningJob = sc.launch {
            try {
                if (native) {
                    state.message.value = "正在调用微信原生批量取关…"
                    val ok = withContext(Dispatchers.Main) {
                        nativeBatchUnsubscribe(context, usernames)
                    }
                    if (ok) {
                        state.message.value = "已提交，正在核对结果…"
                        delay(VERIFY_DELAY_MS)
                        val remain = withContext(Dispatchers.IO) { countStillFollowed(usernames) }
                        state.processed.value = usernames.size - remain.size
                        state.message.value = if (remain.isEmpty()) {
                            "微信原生取关成功：${usernames.size} 个已全部取关"
                        } else {
                            "已提交 ${usernames.size} 个，仍有 ${remain.size} 个在列表里" +
                                "（可能被服务端拒绝或网络未完成，可改用本地解绑）"
                        }
                        WeLogger.i(TAG, "native unsubscribe done, remaining=${remain.size}")
                    } else {
                        state.message.value = "原生取关不可用，已自动改用本地解绑…"
                        WeLogger.w(TAG, "nativeBatchUnsubscribe unavailable, falling back to local unbind")
                        val result = localUnbind(usernames, state)
                        state.message.value = "本地解绑完成：成功 ${result.first} 个，失败 ${result.second} 个"
                    }
                    state.finished.value = true
                    refreshConversationList()
                    showToastSuspend(state.message.value)
                } else {
                    state.message.value = "正在本地解绑…"
                    val result = localUnbind(usernames, state)
                    state.message.value =
                        "本地解绑完成：成功 ${result.first} 个，失败 ${result.second} 个（可能被服务端还原）"
                    state.finished.value = true
                    refreshConversationList()
                    showToastSuspend("本地解绑完成：成功 ${result.first} 个，失败 ${result.second} 个")
                }
            } catch (e: CancellationException) {
                state.message.value = "已取消"
                state.finished.value = true
                // 协程已被取消，普通 withContext 会立刻再次抛 CancellationException，
                // 这里用 NonCancellable 保证取消路径上的列表刷新能跑完。
                runCatching { withContext(NonCancellable) { refreshConversationList() } }
                throw e
            } catch (e: Throwable) {
                state.message.value = "执行失败：${e.javaClass.simpleName}"
                state.finished.value = true
                WeLogger.e(TAG, "批量取关失败", e)
                showToastSuspend("批量取关失败：${e.javaClass.simpleName}")
            }
        }
    }

    /**
     * 调用微信原生批量取关。必须在主线程调用（内部会弹微信自己的进度框）。
     *
     * 反射约定（8.0.80 实测，见 ANCHORS.md）：
     * - 构造器 (I)V；
     * - 类里唯一一个 Activity 类型字段用来绑定当前页面（8.0.80 名为 e）；
     * - 方法 unSubscribeAllContacts(List)。
     */
    private fun nativeBatchUnsubscribe(activity: Activity, usernames: List<String>): Boolean {
        if (classBizConversationPlugin.isPlaceholder) {
            WeLogger.w(TAG, "原生取关锚点未解析，跳过")
            return false
        }
        return runCatching {
            val clazz = classBizConversationPlugin.clazz
            val ctor = clazz.declaredConstructors.firstOrNull { candidate ->
                // 8.0.80 = hy.f0.<init>(I)V：唯一的单参构造器，参数是 int。
                candidate.parameterCount == 1 &&
                    candidate.parameterTypes.getOrNull(0) == Int::class.javaPrimitiveType
            } ?: run {
                WeLogger.w(TAG, "未找到 (I)V 构造器")
                return@runCatching false
            }
            ctor.isAccessible = true
            val plugin = ctor.newInstance(0)
            val container = plugin ?: return@runCatching false

            val activityField = clazz.declaredFields.firstOrNull { it.type == Activity::class.java }
            if (activityField == null) {
                WeLogger.w(TAG, "未找到 Activity 字段")
                return@runCatching false
            }
            activityField.isAccessible = true
            activityField.set(container, activity)

            val method = clazz.declaredMethods.firstOrNull { it.name == "unSubscribeAllContacts" }
            if (method == null) {
                WeLogger.w(TAG, "未找到 unSubscribeAllContacts(List)")
                return@runCatching false
            }
            method.isAccessible = true
            method.invoke(container, ArrayList(usernames))
            WeLogger.i(TAG, "已提交微信原生批量取关：${usernames.size} 个")
            true
        }.onFailure {
            WeLogger.e(TAG, "调用微信原生批量取关异常", it)
        }.getOrDefault(false)
    }

    /** 降级：删除 rcontact / bizinfo 记录并把会话从列表移除。返回 (成功数, 失败数)。 */
    private suspend fun localUnbind(usernames: List<String>, state: ProgressState): Pair<Int, Int> {
        val gate = Semaphore(CONCURRENCY)
        var done = 0
        var failed = 0
        val completed = withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
            usernames.forEach { username ->
                gate.withPermit {
                    if (state.cancelled.value) return@withPermit
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            WeDatabaseApi.delete("rcontact", "username=?", arrayOf(username))
                            WeDatabaseApi.delete("bizinfo", "username=?", arrayOf(username))
                            true
                        }.onFailure { WeLogger.w(TAG, "本地删除公众号记录失败：$username", it) }
                            .getOrDefault(false)
                    }
                    withContext(Dispatchers.Main) {
                        runCatching { WeConversationApi.hideConversation(username) }
                            .onFailure { WeLogger.w(TAG, "隐藏公众号会话失败：$username", it) }
                    }
                    if (ok) done++ else failed++
                    state.processed.value = done + failed
                    delay(PACE_MS)
                }
            }
            true
        }
        if (completed == null) {
            WeLogger.w(TAG, "本地解绑超时：已处理 ${done + failed} / ${usernames.size}")
        }
        return done to failed
    }

    /** 原生请求是异步的：等一会儿回头看还有哪些人留在 rcontact 里。IO 线程调用。 */
    private fun countStillFollowed(usernames: List<String>): List<String> {
        if (usernames.isEmpty()) return emptyList()
        val holders = usernames.joinToString(",") { "?" }
        val rows = runCatching {
            WeDatabaseApi.executeQuery(
                "SELECT username FROM rcontact WHERE username IN ($holders)",
                usernames.map { it as Any }.toTypedArray()
            )
        }.getOrElse { e ->
            WeLogger.w(TAG, "核对取关结果失败", e)
            return emptyList()
        }
        return rows.mapNotNull { it["username"]?.toString() }
    }

    private suspend fun refreshConversationList() {
        withContext(Dispatchers.Main) {
            runCatching { WeConversationApi.reloadConversations() }
                .onFailure { WeLogger.w(TAG, "刷新会话列表失败", it) }
        }
    }
}
