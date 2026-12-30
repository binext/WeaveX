package com.binext.weavex.features.items.moments

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.vector.ImageVector
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.*
import com.binext.weavex.ui.style.WxPalette
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import com.binext.weavex.ui.content.TextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.binext.weavex.features.api.core.WeApi
import com.binext.weavex.features.api.core.WeDatabaseApi
import com.binext.weavex.features.api.ui.MomentReceipts
import com.binext.weavex.features.api.ui.WeMomentsApi
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.features.items.contacts.HideContacts
import com.binext.weavex.preferences.WePrefs
import com.binext.weavex.ui.content.*
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.showToast
import dev.ujhhgtg.reflekt.reflekt
import java.time.LocalTime
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

@Feature(name = "自动评论", categories = ["朋友圈"], description = "按评论库与规则处理启用后的好友新动态")
object AutoCommentMoments : ClickableFeature(), WeMomentsApi.PostStoredListener {
    private const val TAG = "AutoCommentMoments"
    private val generation = AtomicLong()
    private val discovery = MomentsDiscoveryDelay()
    private var discoveryMinutes by WePrefs.prefOption("moments_comment_discovery_minutes", 10)
    private val queued = ConcurrentHashMap.newKeySet<String>()
    private val worker = ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS,
        ArrayBlockingQueue<Runnable>(128), { r -> Thread(r, "MomentsCommentWorker") }).apply {
        allowCoreThreadTimeOut(true)
    }
    // 仅内存保留短时待确认：重启不补发评论或追加联动点赞。
    private data class Submitted(val owner: String, val text: String, val ownIds: Set<Int>, val expires: Long, val token: Long, val requestId: String)
    private val submitted = LinkedHashMap<String, Submitted>()
    private var exclusions by WePrefs.prefOption("moments_comment_exclusions", MomentsCommentRule.DEFAULT_EXCLUSIONS)
    private var rulesJson by WePrefs.prefOption("moments_comment_rules", "[]")
    private var useWhitelist by WePrefs.prefOption("moments_comment_use_whitelist", true)
    private var whitelist by WePrefs.prefOption("moments_comment_whitelist", emptySet())
    private var blacklist by WePrefs.prefOption("moments_comment_blacklist", emptySet())
    private var types by WePrefs.prefOption("moments_comment_content_types", emptySet())
    private var start by WePrefs.prefOption("moments_comment_start", "")
    private var end by WePrefs.prefOption("moments_comment_end", "")
    private var ageHours by WePrefs.prefOption("moments_comment_age_hours", 0)
    private var dailyLimit by WePrefs.prefOption("moments_comment_daily_limit", 0)
    private var delaySeconds by WePrefs.prefOption("moments_comment_interval_seconds", 10)
    private var lastSentAt = 0L
    private var skipOwn by WePrefs.prefOption("moments_comment_skip_own", true)
    private var alsoLike by WePrefs.prefOption("moments_comment_also_like", false)
    private var onlyLiked by WePrefs.prefOption("moments_comment_only_liked", false)
    private fun now() = System.currentTimeMillis() / 1000L
    private fun watermarkKey(account: String) = "moments_comment_watermark_$account"
    private fun resetPendingKey(account: String) = "moments_comment_reset_pending_$account"

    private fun watermark(account: String): Long {
        if (account.isBlank()) return 0L
        val key = watermarkKey(account)
        val saved = WePrefs.getLongOrDef(key, 0L)
        if (saved > 0 && !WePrefs.getBoolOrFalse(resetPendingKey(account))) return saved
        val current = now()
        WePrefs.putLong(key, current)
        if (WePrefs.getLongOrDef(key, 0L) != current) return 0L
        WePrefs.remove(resetPendingKey(account))
        return current
    }

    override fun onEnable() {
        discovery.markEnabled()
        watermark(WeApi.selfWxId)
        WeMomentsApi.addPostStoredListener(this)
    }

    override fun onDisable() {
        generation.incrementAndGet()
        discovery.cancelAll()
        AutoLikeMoments.cancelLinkedLikes()
        WeMomentsApi.removePostStoredListener(this)
        val account = WeApi.selfWxId
        if (account.isNotBlank()) WePrefs.putBool(resetPendingKey(account), true)
    }

    override fun onStored(snsId: Long) = queueComment(snsId)

    private fun queueComment(snsId: Long, dueOwner: String? = null, expectedToken: Long? = null, expectedAccount: String? = null, finish: () -> Unit = {}) {
        val account = WeApi.selfWxId
        if (!isActive || !isEnabled || account.isBlank()) return finish()
        val token = generation.get()
        if (dueOwner != null && (expectedToken != token || account != expectedAccount)) return finish()
        val key = "$account:$token:$snsId:${dueOwner != null}"
        if (!queued.add(key)) return finish()
        try {
            worker.execute {
                try {
                    if (stillActive(account, token)) process(account, snsId, token, dueOwner = dueOwner)
                } catch (e: Exception) {
                    WeLogger.w(TAG, "自动评论处理失败", e)
                } finally { queued.remove(key); finish() }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            queued.remove(key)
            finish()
        }
    }

    internal fun linkGeneration() = generation.get()

    internal fun canLink(account: String) = isActive && isEnabled && alsoLike && !onlyLiked && WeApi.selfWxId == account

    private fun stillActive(account: String, token: Long) = isActive && isEnabled &&
        generation.get() == token && WeApi.selfWxId == account

    private fun ownComments(info: Any, account: String): List<Pair<Int, String>>? {
        val obj = WeMomentsApi.readSnsObject(info) ?: return null
        val list = obj.CommentUserList ?: return null
        if (obj.CommentCount != list.size || obj.CommentUserListCount != list.size) return null
        val own = mutableListOf<Pair<Int, String>>()
        for (entry in list) {
            val actor = entry.reflekt().firstFieldOrNull { name = "d" }?.get() as? String ?: return null
            if (actor != account) continue
            val id = entry.reflekt().firstFieldOrNull { name = "m" }?.get() as? Int ?: return null
            val text = entry.reflekt().firstFieldOrNull { name = "h" }?.get() as? String ?: return null
            // 本人无服务端 ID 的条目可能仍在发送，也可能是本机模拟数据。
            if (id == 0) return null
            own.add(id to text)
        }
        return own
    }

    /** 本机伪集赞只填用户名，乐观置位也不能证明点赞已入库。 */
    internal fun hasConfirmedLike(info: Any, account: String): Boolean {
        val obj = WeMomentsApi.readSnsObject(info) ?: return false
        return obj.LikeFlag != 0 && obj.LikeUserList.orEmpty().any { entry ->
            entry.reflekt().firstFieldOrNull { name = "d" }?.get() == account &&
                ((entry.reflekt().firstFieldOrNull { name = "i" }?.get() as? Int) ?: 0) > 0
        }
    }

    private fun process(account: String, snsId: Long, token: Long, retry: Int = 0, delayed: Boolean = false, checkOnly: Boolean = false, dueOwner: String? = null) {
        val current = now()
        submitted.entries.removeIf { it.value.expires <= current || it.value.token != token }
        val id = snsId.toString()
        val claimKey = "$account:$snsId"
        val info = WeMomentsApi.getSnsInfoBySnsId(snsId) ?: return
        val owner = WeMomentsApi.getOwnerWxId(info)?.trim().orEmpty()
        if (dueOwner != null && owner != dueOwner) return
        if (owner.isBlank() || owner == account || owner.endsWith("@stranger") || HideContacts.isHiddenNow(owner)) return
        if (WeMomentsApi.receivedDelete(account, snsId) || AntiMomentsDelete.wasIntercepted(account, snsId) || WeMomentsApi.isAd(info) ||
            WeMomentsApi.isDieItem(info) || WeMomentsApi.isWaitPost(info) || !WeMomentsApi.isSourceExist(info, 2)) return
        val previous = submitted[claimKey]
        if (previous != null) {
            val own = ownComments(info, account) ?: return
            if (owner == previous.owner && own.any { (cid, text) -> cid != 0 && cid !in previous.ownIds && text == previous.text }) {
                submitted.remove(claimKey)
                MomentsInteractionLedger.record(account, id, owner, "评论", "观察到新评论", "本人同文评论已入库", snsId, WeMomentsApi.momentSummary(info))
                // 同文回读不代表服务端确认。微信已明确拒绝的请求会移出待回读队列。
                // 联动只在观察到新本人评论后请求，且沿用原点赞条件。
                if (alsoLike && !onlyLiked && stillActive(account, token)) AutoLikeMoments.requestLinkedLike(account, snsId)
            }
            return
        }
        if (checkOnly) return
        val boundary = watermark(account)
        val proto = WeMomentsApi.getTimelineProto(info) ?: return
        val created = proto.createTime.toLong()
        if (boundary <= 0L || created <= boundary || created > current) return
        if (proto.contentDesc.orEmpty().contains(AntiMomentsDelete.INTERCEPT_MARKER)) return
        if (useWhitelist && owner !in whitelist || !useWhitelist && owner in blacklist) return
        if (WeDatabaseApi.getFriend(owner)?.wxId != owner) return
        if (MomentsInteractionLedger.hasCommentClaim(account, snsId)) return
        if (dueOwner == null) {
            if (discovery.isQueued("$account:$token:$snsId")) return
            discovery.observe(account, snsId, "入库")
        }
        fun skip(reason: String) {
            val detail = if (dueOwner == null) reason else "等待后复核，$reason"
            MomentsInteractionLedger.record(account, id, owner, "评论", "跳过", detail, snsId, WeMomentsApi.momentSummary(info))
        }
        val filters = MomentsInteractionRules("", "", types, start, end, ageHours, dailyLimit)
        filters.skip(proto, false, LocalTime.now(), current)?.let { reason ->
            // 明确在时段外观察到的动态不在稍后刷新时补发评论。
            if (reason == "不在生效时段") MomentsInteractionLedger.claimComment(account, snsId, created, boundary)
            skip(reason)
            return
        }
        val text = listOfNotNull(proto.contentDesc, proto.contentObj?.title).joinToString("\n")
        val match = MomentsCommentRule.evaluate(MomentsCommentRule.decode(rulesJson), text, exclusions)
        val rule = match.rule ?: run { skip(match.reason); return }
        val own = ownComments(info, account) ?: run { skip("本人评论状态未知或列表不完整"); return }
        if (skipOwn && own.isNotEmpty()) { skip("已有本人评论"); return }
        val minutes = discoveryMinutes
        if (minutes > 0 && dueOwner == null) {
            val result = discovery.schedule("$account:$token:$snsId", minutes, account, snsId,
                owner, "评论", "入库", WeMomentsApi.momentSummary(info), shared = true) { finish ->
                queueComment(snsId, owner, token, account, finish)
            }
            if (result == MomentsDiscoveryDelay.Result.FULL) skip("延迟评论队列已满或不可用")
            return
        }
        if (onlyLiked && !hasConfirmedLike(info, account)) {
            if (FakeMomentsLikes.hasSimulatedList(info)) {
                skip("当前动态含模拟点赞，无法确认本人点赞")
                return
            }
            if (retry < 3 && AutoLikeMoments.isPendingLike(account, snsId)) {
                Thread.sleep(2000)
                if (stillActive(account, token)) process(account, snsId, token, retry + 1, delayed, dueOwner = dueOwner)
            } else skip("尚无可确认的本人点赞")
            return
        }
        val wait = delaySeconds.coerceIn(0, 300) * 1000L - (android.os.SystemClock.elapsedRealtime() - lastSentAt)
        if (!delayed && lastSentAt > 0 && wait > 0) {
            Thread.sleep(wait)
            if (stillActive(account, token)) process(account, snsId, token, retry, true, dueOwner = dueOwner)
            return
        }
        val choices = rule.choices()
        val cursorKey = "moments_comment_cursor_${account}_${rule.id}"
        val cursor = WePrefs.getIntOrDef(cursorKey, 0).coerceAtLeast(0) % choices.size
        val comment = if (rule.random) choices.random() else choices[cursor]
        if (!stillActive(account, token)) return
        val budget = MomentsInteractionLedger.reserve(account, owner, dailyLimit, "comment") ?: run {
            skip("每日评论上限或预算保存失败"); return
        }
        if (!MomentsInteractionLedger.claimComment(account, snsId, created, boundary)) {
            MomentsInteractionLedger.release(account, owner, budget, "comment")
            skip("已提交或防重复记录保存失败")
            return
        }
        // 持久化占位发生在调用之前，哪怕结果未知也不自动重发。
        if (!stillActive(account, token)) {
            MomentsInteractionLedger.release(account, owner, budget, "comment")
            skip("功能状态已变化")
            return
        }
        val request = receiptRequest(account, owner, snsId, 2, worker) { rejected ->
            if (submitted[claimKey]?.requestId == rejected) submitted.remove(claimKey)
        }
        val sentAt = System.currentTimeMillis()
        val result = MomentReceipts.submit(request) { WeMomentsApi.comment(info, comment) }
        if (result.sent) {
            lastSentAt = android.os.SystemClock.elapsedRealtime()
            if (!rule.random) WePrefs.putInt(cursorKey, (cursor + 1) % choices.size)
            if (submitted.size < 128) {
                submitted[claimKey] = Submitted(owner, comment, own.map { it.first }.toSet(), now() + 300, token, request.id)
                // 入库可能发生在首次回调尚未出队时。复核只读，不能再次触发发送。
                for (ms in listOf(2000L, 10000L, 30000L)) {
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        if (stillActive(account, token)) try {
                            worker.execute {
                                if (stillActive(account, token) && submitted[claimKey]?.token == token) {
                                    runCatching { process(account, snsId, token, checkOnly = true) }
                                        .onFailure { WeLogger.w(TAG, "评论状态回读失败", it) }
                                }
                            }
                        } catch (_: java.util.concurrent.RejectedExecutionException) {
                            // 后续入库事件仍可确认。
                        }
                    }, ms)
                }
            }
        } else if (result.error == null) {
            MomentsInteractionLedger.release(account, owner, budget, "comment")
        }
        MomentsInteractionLedger.record(account, id, owner, "评论",
            if (result.sent) "已提交" else if (result.error != null) "结果未知" else "失败",
            "${rule.title} · ${result.message}" + if (result.sent) " · $comment" else "", snsId, WeMomentsApi.momentSummary(info), request.id, sentAt)
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var blocked by remember { mutableStateOf(exclusions) }
            var localRules by remember { mutableStateOf(MomentsCommentRule.decode(rulesJson)) }
            var white by remember { mutableStateOf(useWhitelist) }
            var whites by remember { mutableStateOf(whitelist) }
            var blacks by remember { mutableStateOf(blacklist) }
            var selectedTypes by remember { mutableStateOf(MomentContentFilter.expand(types)) }
            var from by remember { mutableStateOf(start) }
            var until by remember { mutableStateOf(end) }
            var age by remember { mutableStateOf(ageHours.toString()) }
            var limit by remember { mutableStateOf(dailyLimit.toString()) }
            var waitMinutes by remember { mutableStateOf(discoveryMinutes.toString()) }
            var delay by remember { mutableStateOf(delaySeconds.toString()) }
            var skip by remember { mutableStateOf(skipOwn) }
            var linked by remember { mutableStateOf(alsoLike) }
            var liked by remember { mutableStateOf(onlyLiked) }
            AlertDialogContent(title = { MomentsTitle("自动评论") { AutoLikeMoments.showRecords(context) } }, text = {
                MomentsPages(listOf("内容", "范围", "时间")) { page ->
                    when (page) {
                        0 -> {
                            MomentsSection("评论内容", style = SettingsGroupStyle.Grouped) {
                                MomentsEntry("全局排除词", if (blocked.isBlank()) "未设置" else "已设置", "命中后不发评论") {
                                    showSettingsDialog(context) {
                                        var draft by remember { mutableStateOf(blocked) }
                                        AlertDialogContent(title = { Text("全局排除词") }, text = {
                                            OutlinedTextField(draft, { draft = it.take(2000) }, label = { Text("逗号或换行分隔") },
                                                modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 7)
                                        }, dismissButton = { TextButton(onDismiss) { Text("取消") } },
                                            confirmButton = { Button({ blocked = draft; onDismiss() }) { Text("确定") } })
                                    }
                                }
                                MomentsEntry("场景评论", "${localRules.count { !it.isGeneral }} 个", "按列表顺序匹配") {
                                    manageScenes(context, localRules) { localRules = it }
                                }
                                val general = localRules.firstOrNull { it.isGeneral }
                                MomentsEntry("通用评论库", if (general == null) "未设置" else "${general.choices().size} 条",
                                    "未命中场景时使用") {
                                    if (general == null && localRules.size >= 50) {
                                        showToast("最多 50 条规则，请先移除一个场景")
                                        return@MomentsEntry
                                    }
                                    editRule(context, general ?: MomentsCommentRule(title = "通用评论库", matchAll = true), true) { updated ->
                                        localRules = localRules.filterNot { it.isGeneral } + updated
                                    }
                                }
                                if (general != null) MomentsSwitch("启用通用评论库", general.enabled) { enabled ->
                                    localRules = localRules.map { if (it.id == general.id) it.copy(enabled = enabled) else it }
                                }
                                MomentsEntry("测试匹配", "预览", "预览命中结果，不发送评论") {
                                    showSettingsDialog(context) {
                                        var sample by remember { mutableStateOf("") }
                                        AlertDialogContent(title = { Text("测试匹配") }, text = {
                                            MomentsSettingsColumn {
                                                OutlinedTextField(sample, { sample = it.take(3000) }, label = { Text("动态正文或分享标题") },
                                                    modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5)
                                                val match = MomentsCommentRule.evaluate(localRules, sample, blocked)
                                                Text(match.details)
                                                match.rule?.let {
                                                    Text("可用 ${it.choices().size} 条 · 示例：${it.choices().first()}")
                                                }
                                            }
                                        }, confirmButton = { Button(onDismiss) { Text("关闭") } })
                                    }
                                }
                            }
                        }
                        1 -> {
                            MomentsSection("好友范围", style = SettingsGroupStyle.Grouped) {
                                MomentsSingleChoice(listOf("黑名单", "白名单"), if (white) 1 else 0) { white = it == 1 }
                                MomentsEntry(if (white) "配置白名单" else "配置黑名单",
                                    "已选 ${if (white) whites.size else blacks.size} 人",
                                    audienceHint(white, if (white) whites.size else blacks.size)) {
                                    showSettingsDialog(context) {
                                        ContactsSelector(title = "选择好友", contacts = WeDatabaseApi.getFriends(),
                                            initialSelectedWxIds = if (white) whites else blacks, confirmLabel = "确定", onDismiss = onDismiss) { ids ->
                                            if (white) whites = ids else blacks = ids; onDismiss()
                                        }
                                    }
                                }
                            }
                            MomentsTypes(context, selectedTypes) { selectedTypes = it }
                            MomentsSection("互动联动", style = SettingsGroupStyle.Grouped) {
                                MomentsSwitch("已有本人评论时跳过", skip) { skip = it }
                                MomentsSwitch("仅评论已点赞的动态", liked) { liked = it }
                                if (!liked) MomentsSwitch("评论后再点赞", linked, description = "沿用点赞筛选和延迟") { linked = it }
                            }
                        }
                        else -> MomentsFrequency(context, from, until, { a, b -> from = a; until = b },
                            age, { age = it }, limit, { limit = it }, delay, { delay = it }, false, waitMinutes) { waitMinutes = it }
                    }
                }
            }, dismissButton = { TextButton(onDismiss) { Text("取消") } }, confirmButton = {
                Button(onClick = {
                    if (!MomentsInteractionRules.validRange(from, until)) {
                        showToast("请输入完整有效的生效时段")
                        return@Button
                    }
                    generation.incrementAndGet()
                    discovery.cancelAll()
                    AutoLikeMoments.cancelLinkedLikes()
                    discoveryMinutes = (waitMinutes.toIntOrNull() ?: 0).coerceIn(0, 1440)
                    exclusions = blocked.trim()
                    rulesJson = MomentsCommentRule.encode(localRules)
                    useWhitelist = white; whitelist = whites; blacklist = blacks; types = selectedTypes
                    start = from; end = until; ageHours = age.toIntOrNull() ?: 0; dailyLimit = limit.toIntOrNull() ?: 0
                    skipOwn = skip; onlyLiked = liked; alsoLike = linked; delaySeconds = (delay.toIntOrNull() ?: 0).coerceIn(0, 300)
                    // 规则更改只适用于此后发布的动态。
                    val account = WeApi.selfWxId
                    if (account.isNotBlank()) WePrefs.putLong(watermarkKey(account), now())
                    generation.incrementAndGet()
                    showToast("已保存"); onDismiss()
                }) { Text("保存") }
            })
        }
    }

    private fun manageScenes(context: ComponentActivity, initial: List<MomentsCommentRule>, save: (List<MomentsCommentRule>) -> Unit) {
        showSettingsDialog(context) {
            var rules by remember { mutableStateOf(initial) }
            fun move(id: String, direction: Int) {
                val scenes = rules.filterNot { it.isGeneral }.toMutableList()
                val i = scenes.indexOfFirst { it.id == id }
                if (i < 0 || i + direction !in scenes.indices) return
                scenes.add(i + direction, scenes.removeAt(i))
                rules = scenes + rules.filter { it.isGeneral }
            }
            fun replace(rule: MomentsCommentRule) { rules = rules.map { if (it.id == rule.id) rule else it } }
            val scenes = rules.filterNot { it.isGeneral }
            val moveCurrent by rememberUpdatedState<(String, Int) -> Unit>({ id, direction -> move(id, direction) })
            val threshold = with(LocalDensity.current) { 62.dp.toPx() }
            AlertDialogContent(title = { Text("场景评论 · ${scenes.size} 个") }, text = {
                Column {
                    if (scenes.isEmpty()) Text("尚未添加场景", Modifier.padding(vertical = 8.dp))
                    else Text("按顺序匹配；长按左侧手柄拖动排序。", style = MaterialTheme.typography.bodySmall)
                    LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 280.dp)) {
                        items(scenes, key = { it.id }) { rule ->
                            var menu by remember { mutableStateOf(false) }
                            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(40.dp).pointerInput(rule.id, threshold) {
                                    var y = 0f
                                    detectDragGesturesAfterLongPress(onDragStart = { y = 0f }) { change, amount ->
                                        change.consume(); y += amount.y
                                        if (y > threshold) { moveCurrent(rule.id, 1); y -= threshold }
                                        else if (y < -threshold) { moveCurrent(rule.id, -1); y += threshold }
                                    }
                                }, contentAlignment = Alignment.Center) {
                                    Icon(MaterialSymbols.Outlined.Drag_handle, "长按拖动调整顺序")
                                }
                                Column(Modifier.weight(1f).clickable { editRule(context, rule) { replace(it) } }.padding(vertical = 7.dp)) {
                                    Text(rule.title, style = MaterialTheme.typography.bodyMedium)
                                    Text("${rule.choices().size} 条 · ${if (rule.random) "随机选择" else "顺序循环"}",
                                        style = MaterialTheme.typography.bodySmall, color = WxPalette.textPrimary().copy(alpha = .65f))
                                }
                                Switch(rule.enabled, { replace(rule.copy(enabled = it)) })
                                Box {
                                    IconButton({ menu = true }, modifier = Modifier.size(36.dp)) {
                                        Icon(MaterialSymbols.Outlined.More_vert, "更多")
                                    }
                                    DropdownMenu(menu, { menu = false }) {
                                        DropdownMenuItem(text = { Text("编辑") }, onClick = { menu = false; editRule(context, rule) { replace(it) } })
                                        DropdownMenuItem(text = { Text("上移") }, onClick = { menu = false; move(rule.id, -1) },
                                            enabled = scenes.firstOrNull()?.id != rule.id)
                                        DropdownMenuItem(text = { Text("下移") }, onClick = { menu = false; move(rule.id, 1) },
                                            enabled = scenes.lastOrNull()?.id != rule.id)
                                        val preset = MomentsCommentRule.presetFor(rule)
                                        if (preset != null) DropdownMenuItem(text = { Text("恢复默认模板") }, onClick = {
                                            menu = false
                                            showSettingsDialog(context) {
                                                AlertDialogContent(title = { Text("恢复默认模板？") }, text = { Text("将替换当前模板，保留关键词、名称及启用状态。") },
                                                    dismissButton = { TextButton(onDismiss) { Text("取消") } },
                                                    confirmButton = { Button({ replace(rule.copy(templates = preset.templates)); onDismiss() }) { Text("恢复") } })
                                            }
                                        })
                                        DropdownMenuItem(text = { Text("删除") }, onClick = {
                                            menu = false
                                            showSettingsDialog(context) {
                                                AlertDialogContent(title = { Text("删除场景？") }, text = { Text(rule.title) },
                                                    dismissButton = { TextButton(onDismiss) { Text("取消") } },
                                                    confirmButton = { Button({ rules = rules.filterNot { it.id == rule.id }; onDismiss() }) { Text("删除") } })
                                            }
                                        })
                                    }
                                }
                            }
                            androidx.compose.material3.HorizontalDivider(color = WxPalette.textPrimary().copy(alpha = .08f))
                        }
                    }
                    MomentsEntry("添加场景预设", "10 种") { choosePresets(context, rules) { rules = rules + it } }
                    MomentsEntry("新建自定义场景", "添加") {
                        if (rules.size >= 50) showToast("最多 50 条规则")
                        else editRule(context, MomentsCommentRule()) { if (rules.size < 50) rules = rules + it }
                    }
                }
            }, dismissButton = { TextButton(onDismiss) { Text("取消") } },
                confirmButton = { Button({ save(rules); onDismiss() }) { Text("确定") } })
        }
    }

    private fun choosePresets(context: ComponentActivity, current: List<MomentsCommentRule>, add: (List<MomentsCommentRule>) -> Unit) {
        showSettingsDialog(context) {
            val presets = remember { MomentsCommentRule.presets() }
            val added = remember(current) { current.mapNotNull { MomentsCommentRule.presetFor(it)?.id }.toSet() }
            val room = (50 - current.size).coerceAtLeast(0)
            val remaining = presets.filterNot { it.id in added }
            var selected by remember { mutableStateOf(emptySet<String>()) }
            val icons = listOf(MaterialSymbols.Outlined.Cake, MaterialSymbols.Outlined.Favorite, MaterialSymbols.Outlined.Child_care,
                MaterialSymbols.Outlined.Celebration, MaterialSymbols.Outlined.Landscape, MaterialSymbols.Outlined.Restaurant,
                MaterialSymbols.Outlined.Emoji_events, MaterialSymbols.Outlined.Fitness_center, MaterialSymbols.Outlined.Pets, MaterialSymbols.Outlined.Photo_camera)
            AlertDialogContent(title = { Text("添加场景预设") }, text = {
                MomentsSettingsColumn {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("已选 ${selected.size} 个 · 剩余容量 $room", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton({ selected = if (selected.isNotEmpty()) emptySet() else remaining.take(room).map { it.id }.toSet() }) {
                            Text(if (selected.isNotEmpty()) "清空" else "全选")
                        }
                    }
                    presets.chunked(2).forEachIndexed { rowIndex, row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEachIndexed { col, preset ->
                                val exists = preset.id in added
                                val checked = preset.id in selected
                                val color = MaterialTheme.colorScheme.primary
                                Surface(Modifier.weight(1f).heightIn(min = 86.dp).clickable(
                                    enabled = !exists && (checked || selected.size < room)) {
                                    selected = if (checked) selected - preset.id else selected + preset.id
                                }, shape = RoundedCornerShape(12.dp),
                                    color = if (checked) color.copy(alpha = .10f) else WxPalette.cardBackground(),
                                    border = BorderStroke(1.dp, if (checked) color else WxPalette.textPrimary().copy(alpha = .13f))) {
                                    Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(icons[rowIndex * 2 + col], null, tint = color, modifier = Modifier.size(24.dp))
                                            Spacer(Modifier.weight(1f))
                                            Text(if (exists) "已添加" else if (checked) "✓" else "+", color = color, style = MaterialTheme.typography.labelMedium)
                                        }
                                        Text(preset.title, style = MaterialTheme.typography.bodyMedium)
                                        Text("${preset.choices().size} 条模板", style = MaterialTheme.typography.bodySmall, color = WxPalette.textPrimary().copy(alpha = .65f))
                                    }
                                }
                            }
                        }
                    }
                }
            }, dismissButton = { TextButton(onDismiss) { Text("取消") } },
                confirmButton = { Button({ add(remaining.filter { it.id in selected }.take(room)); onDismiss() }, enabled = selected.isNotEmpty()) {
                    Text("添加所选场景（${selected.size}）")
                } })
        }
    }

    private fun editRule(context: ComponentActivity, original: MomentsCommentRule, general: Boolean = false, save: (MomentsCommentRule) -> Unit) {
        showSettingsDialog(context) {
            var title by remember { mutableStateOf(original.title) }
            var words by remember { mutableStateOf(original.keywords) }
            var excluded by remember { mutableStateOf(original.exclusions) }
            var templates by remember { mutableStateOf(original.templates) }
            var random by remember { mutableStateOf(original.random) }
            AlertDialogContent(title = { Text("评论规则") }, text = {
                DefaultColumn(Modifier.verticalScroll(rememberScrollState())) {
                    com.binext.weavex.ui.content.OutlinedTextField(title, { title = it.take(50) }, label = { Text("名称") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    if (!general) {
                    com.binext.weavex.ui.content.OutlinedTextField(words, { words = it.take(1000) }, label = { Text("触发词（逗号或换行分隔）") }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5)
                    com.binext.weavex.ui.content.OutlinedTextField(excluded, { excluded = it.take(1000) }, label = { Text("排除词") }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5)
                    }
                    com.binext.weavex.ui.content.OutlinedTextField(templates, { templates = it.take(4000) }, label = { Text("评论库（每行一条）") }, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 8)
                    MomentsSingleChoice(listOf("随机选择", "顺序循环"), if (random) 0 else 1) { random = it == 0 }
                }
            }, dismissButton = { TextButton(onDismiss) { Text("取消") } }, confirmButton = {
                Button(onClick = {
                    val rule = original.copy(title = title.trim(), keywords = if (general) "" else words, exclusions = if (general) "" else excluded,
                        templates = templates, random = random, matchAll = general)
                    if (rule.title.isBlank() || rule.choices().isEmpty() || (words.isBlank() && !general)) {
                        showToast("请填写名称、评论库及触发条件")
                        return@Button
                    }
                    save(rule); onDismiss()
                }) { Text("保存") }
            })
        }
    }
}
