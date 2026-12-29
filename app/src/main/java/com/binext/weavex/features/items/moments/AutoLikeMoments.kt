package com.binext.weavex.features.items.moments

import com.binext.weavex.ui.content.AppearanceSettingsListItem
import com.binext.weavex.features.items.contacts.HideContacts
import android.content.ContentValues
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.binext.weavex.ui.content.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.ujhhgtg.reflekt.reflekt
import com.binext.weavex.features.api.core.WeApi
import com.binext.weavex.features.api.core.WeDatabaseApi
import com.binext.weavex.features.api.core.WeDatabaseListenerApi
import com.binext.weavex.features.api.ui.WeMomentsApi
import com.binext.weavex.features.core.Feature
import com.binext.weavex.preferences.WePrefs
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.SettingsGroupStyle
import com.binext.weavex.ui.content.AppearanceSettingsEntry
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.ContactsSelector
import com.binext.weavex.ui.content.DefaultColumn
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.showToast
import java.util.concurrent.ConcurrentHashMap
import java.time.LocalTime
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.layout.Row

@Feature(
    name = "自动点赞",
    categories = ["朋友圈"],
    description = "浏览或后台刷新时自动点赞"
)
object AutoLikeMoments : AutoMomentsBase(),
    WeDatabaseListenerApi.IInsertListener,
    WeDatabaseListenerApi.IUpdateListener,
    AutoRefresh.IRefreshListener {

    override val TAG = "AutoLikeMoments"

    private const val MODE_WHEN_SEEN = 0
    private const val MODE_ALL_LOADED = 1
    private const val ACTION_LIKE = 0
    private const val ACTION_UNLIKE = 1
    private const val RETRY_INTERVAL_MS = 30_000L

    private const val MAX_ACTION_DELAY_MS = 300_000L

    private val handledSnsIds = ConcurrentHashMap.newKeySet<String>()
    private val lastAttemptAt = ConcurrentHashMap<String, Long>()
    private val actionLock = Any()
    private val generation = AtomicLong()
    private val discovery = MomentsDiscoveryDelay()
    private var discoveryMinutes by WePrefs.prefOption("moments_like_discovery_minutes", 5)
    private val pending = ConcurrentHashMap.newKeySet<String>()
    private val worker = ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS,
        ArrayBlockingQueue<Runnable>(128), { r -> Thread(r, "AutoLikeMomentWorker") }).apply {
        allowCoreThreadTimeOut(true)
    }
    private fun rules() = MomentsInteractionRules(blockedWords, allowedWords, contentTypes,
        activeStart, activeEnd, maxAgeHours, dailyLimit)
    private fun allowed(account: String, linked: Boolean) = if (linked) AutoCommentMoments.canLink(account) && currentAction == ACTION_LIKE else isActive && isEnabled
    internal fun isPendingLike(account: String, snsId: Long) = currentAction == ACTION_LIKE && (pending.any { it.startsWith("$account:") && it.endsWith(":moment:$snsId") } || MomentsInteractionLedger.likePending(account, snsId))
    private fun enqueue(key: String, linked: Boolean = false, block: () -> Unit) {
        val account = WeApi.selfWxId
        val token = generation.get()
        val fullKey = "$account:$token:$key"
        if (!allowed(account, linked) || account.isBlank() || !pending.add(fullKey)) return
        try {
            worker.execute {
                try {
                    if (allowed(account, linked) && token == generation.get() && WeApi.selfWxId == account) block()
                } catch (e: Exception) {
                    WeLogger.w(TAG, "auto like task failed", e)
                } finally { pending.remove(fullKey) }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            pending.remove(fullKey)
        }
    }

    @Volatile
    private var lastActionSentAt = 0L

    /** 候选计数只在全量模式下参与「无待点赞动态时减少刷新」判断；其余情况返回 -1（不参与，刷新照旧）。 */
    internal fun checksCandidates() = isActive && isEnabled && currentMode == MODE_ALL_LOADED

    private val candidateProvider = AutoRefresh.ICandidateProvider {
        if (currentMode != MODE_ALL_LOADED) -1
        else runCatching { countPendingCandidates() }.getOrDefault(-1)
    }

    override fun onEnable() {
        WeDatabaseListenerApi.addListener(this)
        AutoRefresh.addListener(this)
        AutoRefresh.addCandidateProvider(candidateProvider)

        installTimelineHooks()

        // 用户手动关闭再次打开时，水位要从「此刻」重算；进程重启不经过 onDisable，不会误触。
        if (consumeWatermarkResetPending()) {
            resetWatermark("re_enable")
        }

        if (currentMode == MODE_ALL_LOADED) {
            scanCachedTargetMoments()
        }
    }

    override fun onDisable() {
        generation.incrementAndGet()
        discovery.cancelAll()
        handledSnsIds.clear()
        lastAttemptAt.clear()
        WeDatabaseListenerApi.removeListener(this)
        AutoRefresh.removeListener(this)
        AutoRefresh.removeCandidateProvider(candidateProvider)
        markWatermarkResetPending()
    }

    /** Called by [AutoRefresh] on every scheduled refresh cycle. */
    override fun onRefresh() {
        if (currentMode == MODE_ALL_LOADED) {
            scanCachedTargetMoments()
        }
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var mode by remember { mutableIntStateOf(currentMode) }
            var action by remember { mutableIntStateOf(currentAction) }
            var waitMinutes by remember { mutableStateOf(discoveryMinutes.toString()) }
            var delayInput by remember { mutableStateOf(actionDelayMs.toString()) }
            var useWhitelist by remember { mutableStateOf(momentsUseWhitelist) }
            var whites by remember { mutableStateOf(momentsWhitelist) }
            var blacks by remember { mutableStateOf(momentsBlacklist) }
            var optimistic by remember { mutableStateOf(optimisticEnabled) }
            var blocked by remember { mutableStateOf(blockedWords) }
            var allowed by remember { mutableStateOf(allowedWords) }
            var types by remember { mutableStateOf(MomentContentFilter.expand(contentTypes)) }
            var start by remember { mutableStateOf(activeStart) }
            var end by remember { mutableStateOf(activeEnd) }
            var age by remember { mutableStateOf(maxAgeHours.toString()) }
            var limit by remember { mutableStateOf(dailyLimit.toString()) }

            AlertDialogContent(
                title = { MomentsTitle("自动点赞") { showRecords(context) } },
                text = {
                    MomentsPages(listOf("模式", "范围", "时间")) { page ->
                        when (page) {
                            0 -> MomentsSection("处理方式", style = SettingsGroupStyle.Grouped) {
                                Text("操作类型", style = MaterialTheme.typography.labelMedium)
                                MomentsSingleChoice(listOf("自动点赞", "取消点赞"), action) { action = it }
                                Text("处理模式", style = MaterialTheme.typography.labelMedium)
                                MomentsSingleChoice(listOf("刷到时处理", "后台自动"), mode) { mode = it }
                                if (mode == MODE_ALL_LOADED) {
                                    Text("增量处理启用后的新动态，需启用自动刷新。", style = MaterialTheme.typography.bodySmall)
                                    if (action == ACTION_LIKE) MomentsSwitch("先显示点赞状态", optimistic, description = "提交前先更新本地显示") { optimistic = it }
                                }
                            }
                            1 -> {
                                MomentsSection("好友范围", style = SettingsGroupStyle.Grouped) {
                                    MomentsSingleChoice(listOf("黑名单", "白名单"), if (useWhitelist) 1 else 0) { useWhitelist = it == 1 }
                                    MomentsEntry(if (useWhitelist) "配置白名单" else "配置黑名单",
                                        "已选 ${if (useWhitelist) whites.size else blacks.size} 人",
                                        audienceHint(useWhitelist, if (useWhitelist) whites.size else blacks.size)) {
                                        showSettingsDialog(context) {
                                            ContactsSelector(title = "选择好友", contacts = WeDatabaseApi.getFriends() + WeDatabaseApi.getGroups(),
                                                initialSelectedWxIds = if (useWhitelist) whites else blacks, confirmLabel = "确定", onDismiss = onDismiss) { ids ->
                                                if (useWhitelist) whites = ids else blacks = ids
                                                onDismiss()
                                            }
                                        }
                                    }
                                }
                                MomentsSection("内容筛选", style = SettingsGroupStyle.Grouped) {
                                    MomentsKeywordEntry(context, "屏蔽关键词", blocked) { blocked = it }
                                    if (action == ACTION_LIKE) MomentsKeywordEntry(context, "仅关键词点赞", allowed) { allowed = it }
                                    MomentsTypes(context, types) { types = it }
                                }
                            }
                            else -> MomentsFrequency(context, start, end, { a, b -> start = a; end = b },
                                age, { age = it }, limit, { limit = it }, delayInput, { delayInput = it }, true, waitMinutes) { waitMinutes = it }
                        }
                    }
                },
                dismissButton = {
                    TextButton(onDismiss) { Text("取消") }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (!MomentsInteractionRules.validRange(start, end)) {
                                showToast("请输入完整且有效的开始与结束时刻")
                                return@Button
                            }
                            generation.incrementAndGet()
                            discovery.cancelAll()
                            discoveryMinutes = (waitMinutes.toIntOrNull() ?: 0).coerceIn(0, 1440)
                            blockedWords = blocked
                            allowedWords = allowed
                            contentTypes = types
                            activeStart = start
                            activeEnd = end
                            maxAgeHours = age.toIntOrNull() ?: 0
                            dailyLimit = limit.toIntOrNull() ?: 0
                            momentsUseWhitelist = useWhitelist
                            momentsWhitelist = whites; momentsBlacklist = blacks
                            // 只有用户主动从「刷到时即时处理」切回后台模式才重算水位；改其它参数不动。
                            val switchedToAllLoaded = mode == MODE_ALL_LOADED && currentMode != MODE_ALL_LOADED
                            currentMode = mode
                            currentAction = action
                            actionDelayMs = (delayInput.toLongOrNull() ?: 0L).coerceIn(0L, MAX_ACTION_DELAY_MS)
                            optimisticEnabled = optimistic
                            handledSnsIds.clear()
                            lastAttemptAt.clear()
                            if (switchedToAllLoaded) {
                                resetWatermark("mode_switch")
                            }
                            generation.incrementAndGet()
                            showToast("已保存")
                            if (mode == MODE_ALL_LOADED) {
                                scanCachedTargetMoments()
                            }
                            onDismiss()
                        }
                    ) {
                        Text("保存")
                    }
                }
            )
        }
    }

    override fun onInsert(table: String, values: ContentValues) {
        processSnsInfoValues(table, values)
    }

    override fun onUpdate(table: String, values: ContentValues, whereClause: String?, whereArgs: Array<String>?, conflictAlgorithm: Int) {
        processSnsInfoValues(table, values)
    }

    override fun processVisibleItems(list: ViewGroup) {
        // In whitelist mode, bail if the list is empty. In blacklist mode, an empty blacklist means
        // "process everyone" so we must not bail.
        if (momentsUseWhitelist && momentsWhitelist.isEmpty()) return
        for (i in 0 until list.childCount) {
            runCatching {
                locateSnsInfo(list.getChildAt(i))?.let { processSnsInfoAsync(it, "visible") }
            }.onFailure {
                WeLogger.w(TAG, "failed to process visible Moments item", it)
            }
        }
    }

    private fun processSnsInfoValues(table: String, values: ContentValues) {
        if (table != "SnsInfo") return
        if (currentMode != MODE_ALL_LOADED) return

        val owner = values.getAsString("userName")?.trim().orEmpty()
        if (!isTarget(owner) || HideContacts.isHiddenNow(owner)) return

        // 水位过滤：启用前的历史动态不补赞（与扫描 SQL 同一语义）。
        // sourceType 不再在这里筛（语义未吃透，交给对象级门控 isDieItem/isSourceExist 判）。
        val createTime = values.getAsLong("createTime") ?: 0L
        val watermark = WePrefs.getLongOrDef(watermarkKey(WeApi.selfWxId), 0L)
        if (watermark > 0L && createTime <= watermark) return

        val action = currentAction
        val likeFlag = values.getAsInteger("likeFlag") ?: 0
        if (action == ACTION_LIKE && likeFlag != 0) return
        if (action == ACTION_UNLIKE && likeFlag == 0) return

        val snsId = values.getAsLong("snsId") ?: return
        if (AntiMomentsDelete.wasIntercepted(WeApi.selfWxId, snsId) ||
            AntiMomentsDelete.hasInterceptMarker(values.getAsByteArray("content"))
        ) {
            return
        }
        val snsInfo = WeMomentsApi.getSnsInfoBySnsId(snsId) ?: return
        processSnsInfoAsync(snsInfo, "database")
    }

    private fun scanCachedTargetMoments() {
        if (momentsUseWhitelist && momentsWhitelist.isEmpty()) return
        enqueue("scan") {
            val token = generation.get()
            val account = WeApi.selfWxId
            val snsIds = runCatching {
                queryCachedTargetSnsIds()
            }.onFailure {
                WeLogger.w(TAG, "failed to query cached target moments", it)
            }.getOrDefault(emptyList())

            WeLogger.d(TAG, "scanCachedTargetMoments: found ${snsIds.size} cached moments")
            for (snsId in snsIds) {
                if (!isActive || !isEnabled || token != generation.get() || account != WeApi.selfWxId) break
                val snsInfo = WeMomentsApi.getSnsInfoBySnsId(snsId) ?: run {
                    WeLogger.w(TAG, "scanCachedTargetMoments: failed to get snsInfo for snsId=$snsId")
                    continue
                }
                processSnsInfo(snsInfo, "cached")
            }
        }
    }

    // ── 增量水位（createTime > 启用时刻，按账号持久化，不补历史） ──────────

    private fun watermarkKey(wxid: String) = "moments_auto_like_watermark_$wxid"
    private fun watermarkPendingKey(wxid: String) = "moments_auto_like_watermark_pending_$wxid"

    /** 把水位改写成「此刻」：此前发布的动态一律不再补赞。 */
    private fun resetWatermark(reason: String): Long {
        val self = WeApi.selfWxId
        if (self.isEmpty()) return 0L
        val now = System.currentTimeMillis() / 1000
        WePrefs.putLong(watermarkKey(self), now)
        WeLogger.i(TAG, "al.watermark reset at=$now reason=$reason (不补历史)")
        return now
    }

    /** 记录「功能被手动关闭」，供下次 onEnable 判断是否要重算水位。 */
    private fun markWatermarkResetPending() {
        val self = WeApi.selfWxId
        if (self.isEmpty()) return
        WePrefs.putBool(watermarkPendingKey(self), true)
    }

    private fun consumeWatermarkResetPending(): Boolean {
        val self = WeApi.selfWxId
        if (self.isEmpty()) return false
        val key = watermarkPendingKey(self)
        if (!WePrefs.containsKey(key)) return false
        WePrefs.remove(key)
        return true
    }

    /** 首次启用把水位定为当前时刻；换账号各自独立。createTime 单位为秒（与微信一致）。 */
    private fun ensureWatermark(): Long {
        val self = WeApi.selfWxId
        if (self.isEmpty()) return 0L
        val key = watermarkKey(self)
        val existing = WePrefs.getLongOrDef(key, 0L)
        if (existing > 0L) {
            WeLogger.i(TAG, "al.watermark keep at=$existing")
            return existing
        }
        val now = System.currentTimeMillis() / 1000
        WePrefs.putLong(key, now)
        WeLogger.i(TAG, "al.watermark init at=$now (不补历史)")
        return now
    }

    /** 点赞/取消点赞谓词 + 黑白名单过滤（扫描与候选计数共用，保证两者口径一致）。白名单模式且名单为空返回 null。 */
    private fun targetFilters(): Pair<String, Array<Any>>? {
        val likePredicate = if (currentAction == ACTION_UNLIKE) {
            "IFNULL(likeFlag, 0) != 0"
        } else {
            "IFNULL(likeFlag, 0) = 0"
        }

        val (userFilter, args) = if (momentsUseWhitelist) {
            val whitelist = momentsWhitelist
            if (whitelist.isEmpty()) return null
            val placeholders = whitelist.joinToString(",") { "?" }
            "AND userName IN ($placeholders)" to whitelist.map { it as Any }.toTypedArray()
        } else {
            val blacklist = momentsBlacklist
            if (blacklist.isEmpty()) {
                "" to emptyArray()
            } else {
                val placeholders = blacklist.joinToString(",") { "?" }
                "AND userName NOT IN ($placeholders)" to blacklist.map { it as Any }.toTypedArray()
            }
        }
        return "$likePredicate $userFilter" to args
    }

    /** 「无待点赞动态时减少刷新」用的轻量计数：只查库不加载对象；广告等对象级门控数不进去（粗筛，宁可多刷不漏刷）。 */
    private fun countPendingCandidates(): Int {
        val (filters, filterArgs) = targetFilters() ?: return 0
        val self = WeApi.selfWxId
        if (self.isEmpty()) return 0
        val watermark = WePrefs.getLongOrDef(watermarkKey(self), 0L)
        if (watermark <= 0L) return 0
        val now = System.currentTimeMillis() / 1000
        val sql = """
            SELECT COUNT(*) FROM SnsInfo
            WHERE $filters
              AND snsId != 0
              AND createTime > ? AND createTime <= ?
              AND userName <> ?
              AND userName NOT LIKE '%@stranger'
        """.trimIndent()
        val args: Array<Any> = arrayOf<Any>(*filterArgs, watermark, now, self)
        // querySnsDb 返回 List<Map>（整行转 Map），COUNT(*) 取第一列。
        val rows = runCatching {
            WeMomentsApi.querySnsDb(sql, args.map { it.toString() }.toTypedArray())
        }.getOrDefault(emptyList())
        return (rows.firstOrNull()?.values?.firstOrNull() as? Number)?.toInt() ?: 0
    }

    private fun queryCachedTargetSnsIds(): List<Long> {
        val (filters, filterArgs) = targetFilters() ?: return emptyList()
        val watermark = ensureWatermark()
        if (watermark <= 0L) return emptyList()
        val now = System.currentTimeMillis() / 1000
        val self = WeApi.selfWxId


        val sql = """
            SELECT snsId
            FROM SnsInfo
            WHERE $filters
              AND snsId != 0
              AND createTime > ? AND createTime <= ?
              AND userName <> ?
              AND userName NOT LIKE '%@stranger'
            ORDER BY createTime ASC, snsId ASC
        """.trimIndent()
        val args: Array<Any> = arrayOf<Any>(*filterArgs, watermark, now, self)


        val stringArgs = args.map { it.toString() }.toTypedArray()

        // 朋友圈数据在独立的 SnsMicroMsg.db 里，主库查 SnsInfo 会报 no such table。
        if (WeMomentsApi.isSnsDbAvailable()) {
            val rows = runCatching { WeMomentsApi.querySnsDb(sql, stringArgs) }.getOrDefault(emptyList())
            return rows.mapNotNull { (it["snsId"] as? Number)?.toLong() }
        }

        // 回退主库（老版本/定位失败时行为保持原样，且不缓存失败，下次还会重试）
        val result = mutableListOf<Long>()
        runCatching {
            WeDatabaseApi.rawQuery(sql, args).use { cursor ->
                while (cursor.moveToNext()) {
                    result += cursor.getLong(0)
                }
            }
        }.onFailure { WeLogger.w(TAG, "queryCachedTargetSnsIds: 主库回退查询失败（SnsInfo 不在主库）: ${it.message}") }
        return result
    }

    private fun processSnsInfo(snsInfo: Any, source: String, due: Boolean = false) {
        val account = WeApi.selfWxId
        val token = generation.get()
        val linked = source == "linked"
        if (!allowed(account, linked) || account.isEmpty()) return
        val owner = WeMomentsApi.getOwnerWxId(snsInfo)?.trim().orEmpty()
        // 库里还躺着「推荐/陌生人」动态（userName 形如 v3_xxx@stranger）：微信不接受对它们的点赞，
        // 每轮都会回一条「点赞发送失败」。这条过滤和「主库 no such table」都是 dev 基线上另补的修复。
        if (owner.endsWith("@stranger")) {
            return
        }
        if (!isTarget(owner) || HideContacts.isHiddenNow(owner)) return
        if (owner == WeApi.selfWxId) return

        if (source == "visible") {
            // 广告位只被「拦截朋友圈广告」设成 GONE 隐藏，SnsInfo 行仍在列表里，可见路径照样会遍历到它。
            // 不跳过就会对这条隐藏广告每次滚动都发一次注定失败的写库（al.opt saved=false / writeSnsInfo failed）。
            if (WeMomentsApi.isAd(snsInfo)) {
                return
            }
            // 可见项路径其余判定保持原样（该模式已验证有效，不改行为）。
            if (WeMomentsApi.isDeleted(snsInfo)) {
                return
            }
        } else {
            // 缓存/DB 行不再用 isDeadSource 判死（会把正常缓存行误判成已删）。
            // 四门控：广告 / 已死条目 / 上传中 / 来源不完整，任一命中即跳过。
            val skipReason = when {
                WeMomentsApi.isAd(snsInfo) -> "ad"
                WeMomentsApi.isDieItem(snsInfo) -> "dieItem"
                WeMomentsApi.isWaitPost(snsInfo) -> "waitPost"
                !WeMomentsApi.isSourceExist(snsInfo, 2) -> "srcNotExist"
                else -> null
            }
            if (skipReason != null) {
                return
            }
        }

        val snsTableId = WeMomentsApi.getSnsTableId(snsInfo) ?: run {
            WeLogger.w(TAG, "processSnsInfo: failed to get snsTableId for owner=$owner")
            return
        }

        val snsId = WeMomentsApi.getSnsNumericId(snsInfo) ?: snsTableId.removePrefix("sns_table_").toLongOrNull()
        val actionName = if (currentAction == ACTION_LIKE) "点赞" else "取消点赞"
        fun recordSkip(reason: String) = MomentsInteractionLedger.record(account, snsTableId, owner, actionName, "跳过", reason, snsId, WeMomentsApi.momentSummary(snsInfo))
        val rule = rules()
        val proto = if (rule.needsProto || currentMode == MODE_ALL_LOADED) WeMomentsApi.getTimelineProto(snsInfo) else null
        if (currentMode == MODE_ALL_LOADED && !linked) {
            val watermark = ensureWatermark()
            val created = proto?.createTime?.toLong() ?: 0L
            if (watermark <= 0 || created <= watermark || created > System.currentTimeMillis() / 1000) return
        }
        rule.skip(proto, currentAction == ACTION_LIKE, LocalTime.now(), System.currentTimeMillis() / 1000)?.let {
            if (it == "不在生效时段" && currentMode == MODE_ALL_LOADED && currentAction == ACTION_LIKE && snsId != null) MomentsInteractionLedger.setLikeState(account, snsId, "out_of_time", onlyNew = true)
            recordSkip(it)
            return
        }
        if (FakeMomentsLikes.hasSimulatedList(snsInfo)) {
            recordSkip("当前动态含模拟点赞，无法确认真实点赞状态")
            return
        }
        if (skipInterceptedMoment(snsId, snsInfo)) {
            return
        }


        // 会话级去重只保留给可见项路径；后台增量不再永久去重：
        // likeFlag 本身即判重依据，失败行被下次刷新覆盖回 0 后自然重试（30s 节流防狂刷）。
        val accountSnsKey = "$account:$snsTableId"
        if (handledSnsIds.size >= 4096) handledSnsIds.clear()
        if (source == "visible" && accountSnsKey in handledSnsIds) return
        val action = currentAction
        val liked = WeMomentsApi.isLiked(snsInfo)
        if (action == ACTION_LIKE && liked) {
            if (source == "visible") handledSnsIds.add(accountSnsKey)
            if (snsId != null && MomentsInteractionLedger.likeState(account, snsId) == "pending" &&
                AutoCommentMoments.hasConfirmedLike(snsInfo, account)) {
                MomentsInteractionLedger.setLikeState(account, snsId, "observed")
                MomentsInteractionLedger.record(account, snsTableId, owner, actionName, "观察到新点赞", "本人点赞已入库", snsId, WeMomentsApi.momentSummary(snsInfo))
            } else if (snsId == null || MomentsInteractionLedger.likeState(account, snsId) == null) recordSkip("已点赞")
            return
        }
        if (action == ACTION_UNLIKE && !liked) {
            if (source == "visible") handledSnsIds.add(accountSnsKey)
            return
        }
        if (action == ACTION_LIKE && snsId != null && MomentsInteractionLedger.likeState(account, snsId) != null) { recordSkip("已有点赞处理记录"); return }
        val minutes = discoveryMinutes
        if (!due && minutes > 0 && snsId != null) {
            val linkToken = if (linked) AutoCommentMoments.linkGeneration() else null
            fun current() = token == generation.get() && account == WeApi.selfWxId && allowed(account, linked) &&
                (linkToken == null || linkToken == AutoCommentMoments.linkGeneration())
            val result = discovery.schedule("$account:$token:$snsId:$linkToken", minutes) {
                if (current()) enqueue("due:$snsId:$linkToken", linked) {
                    if (!current()) return@enqueue
                    val fresh = WeMomentsApi.getSnsInfoBySnsId(snsId) ?: return@enqueue
                    if (WeMomentsApi.getOwnerWxId(fresh) == owner) processSnsInfo(fresh, source, due = true)
                }
            }
            if (result == MomentsDiscoveryDelay.Result.FULL) recordSkip("延迟操作队列已满或不可用")
            return
        }
        if (!canAttempt(accountSnsKey)) return

        val result = sendWithDelay {
            if (!allowed(account, linked) || token != generation.get() || account != WeApi.selfWxId ||
                action != currentAction) return@sendWithDelay null
            val latest = snsId?.let { WeMomentsApi.getSnsInfoBySnsId(it) } ?: return@sendWithDelay null
            if (skipInterceptedMoment(snsId, latest) || WeMomentsApi.isAd(latest) ||
                (source == "visible" && WeMomentsApi.isDeleted(latest)) || WeMomentsApi.isWaitPost(latest)) return@sendWithDelay null
            val latestOwner = WeMomentsApi.getOwnerWxId(latest)?.trim().orEmpty()
            if (latestOwner != owner || !isTarget(latestOwner) || latestOwner == account || HideContacts.isHiddenNow(owner)) return@sendWithDelay null
            val latestRule = rules()
            val latestProto = if (latestRule.needsProto || currentMode == MODE_ALL_LOADED) WeMomentsApi.getTimelineProto(latest) else null
            if (currentMode == MODE_ALL_LOADED && !linked) {
                val created = latestProto?.createTime?.toLong() ?: 0L
                val watermark = ensureWatermark()
                if (watermark <= 0 || created <= watermark || created > System.currentTimeMillis() / 1000 ||
                    WeMomentsApi.isDieItem(latest) || !WeMomentsApi.isSourceExist(latest, 2)) return@sendWithDelay null
            }
            latestRule.skip(latestProto, action == ACTION_LIKE, LocalTime.now(), System.currentTimeMillis() / 1000)?.let {
                if (it == "不在生效时段" && currentMode == MODE_ALL_LOADED && action == ACTION_LIKE && snsId != null) MomentsInteractionLedger.setLikeState(account, snsId, "out_of_time", onlyNew = true)
                recordSkip(it)
                return@sendWithDelay null
            }
            if (FakeMomentsLikes.hasSimulatedList(latest)) {
                recordSkip("当前动态含模拟点赞，无法确认真实点赞状态")
                return@sendWithDelay null
            }
            val latestLiked = WeMomentsApi.isLiked(latest)
            if (action == ACTION_LIKE && latestLiked || action == ACTION_UNLIKE && !latestLiked) {
                recordSkip(if (latestLiked) "已点赞" else "未点赞")
                return@sendWithDelay null
            }
            val reservation = if (action == ACTION_LIKE) {
                MomentsInteractionLedger.reserve(account, owner, latestRule.dailyLimit) ?: run {
                    recordSkip("每日点赞上限或预算保存失败")
                    return@sendWithDelay null
                }
            } else null
            if (action == ACTION_LIKE && (snsId == null || !MomentsInteractionLedger.setLikeState(account, snsId, "pending", onlyNew = true))) {
                if (reservation != null) MomentsInteractionLedger.release(account, owner, reservation)
                recordSkip("已有点赞处理记录或无法保存")
                return@sendWithDelay null
            }
            val dispatched = when {
                action == ACTION_UNLIKE -> WeMomentsApi.unlike(latest)
                currentMode == MODE_ALL_LOADED && optimisticEnabled && !linked -> optimisticLike(latest)
                else -> WeMomentsApi.like(latest)
            }
            if (!dispatched.sent && dispatched.error == null && reservation != null) {
                MomentsInteractionLedger.release(account, owner, reservation)
                if (snsId != null) MomentsInteractionLedger.removeLikeState(account, snsId)
            }
            dispatched
        }
        if (result == null) return
        // 互动记录只展示中文；原生 API 的原始诊断保留在下方运行日志。
        // 仅请求已提交不能等同于服务端已确认点赞。
        val reason = when {
            result.sent -> "${actionName}请求已提交"
            result.error != null -> "${actionName}调用异常，结果未知"
            result.success -> if (action == ACTION_LIKE) "已点赞" else "未点赞"
            else -> when (result.message) {
                "snsInfo is null or unsupported" -> "动态对象不可用"
                "sns table id is unavailable", "snsId unavailable for optimistic like" -> "动态标识不可用"
                "snsInfo is invalid" -> "动态对象无效"
                "native like returned false" -> "宿主返回点赞失败"
                "setLikeFlag failed" -> "本地点赞状态设置失败"
                "writeSnsInfo failed" -> "动态写入失败"
                else -> "${actionName}请求发送失败"
            }
        }
        MomentsInteractionLedger.record(account, snsTableId, owner, actionName,
            if (result.sent) "已提交" else if (result.error != null) "结果未知" else if (result.success) "跳过" else "失败", reason, snsId, WeMomentsApi.momentSummary(snsInfo))
        if (result.sent && snsId != null) {
            for (ms in listOf(2000L, 10000L, 30000L)) {
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    if (WeApi.selfWxId == account && token == generation.get() && allowed(account, linked)) {
                        enqueue("read:$snsId", linked) {
                            val fresh = WeMomentsApi.getSnsInfoBySnsId(snsId) ?: return@enqueue
                            if (WeMomentsApi.getOwnerWxId(fresh) != owner || FakeMomentsLikes.hasSimulatedList(fresh)) return@enqueue
                            if (action == ACTION_LIKE && MomentsInteractionLedger.likeState(account, snsId) == "pending" &&
                                AutoCommentMoments.hasConfirmedLike(fresh, account)) {
                                MomentsInteractionLedger.setLikeState(account, snsId, "observed")
                                MomentsInteractionLedger.record(account, snsTableId, owner, actionName, "观察到新点赞",
                                    "本人点赞已入库", snsId, WeMomentsApi.momentSummary(fresh))
                            } else if (action == ACTION_UNLIKE && !WeMomentsApi.isLiked(fresh)) {
                                val obj = WeMomentsApi.readSnsObject(fresh) ?: return@enqueue
                                if (obj.LikeFlag == 0 && obj.LikeCount == obj.LikeUserList?.size &&
                                    obj.LikeUserList.orEmpty().all { entry ->
                                        (entry.reflekt().firstFieldOrNull { name = "d" }?.get() as? String)
                                            ?.let { it.isNotBlank() && it != account } == true
                                    }) MomentsInteractionLedger.record(account, snsTableId, owner, actionName,
                                        "已取消点赞", "回读已无本人点赞", snsId, WeMomentsApi.momentSummary(fresh))
                            }
                        }
                    }
                }, ms)
            }
        }
        if (source == "visible" && result.success) handledSnsIds.add(accountSnsKey)
        // 日志只记事实三态，不把 success 当服务端受理判据（原生方法是 void，返回 null 不代表失败）。
        WeLogger.i(TAG, "al.act $source action=${actionLabel(action)} sent=${result.sent} msg=${result.message}")
        if (!result.success) {
            result.error?.let { WeLogger.w(TAG, "al.act error sns=$snsTableId", it) }
        }
    }

    /**
     * 乐观置位（仅后台全量模式）：先把 likeFlag 置 1 并整行写回存储，成功后才发原生请求。
     * 写回失败则回滚为 0 且不发请求。服务端若拒绝，下一次时间线刷新会把 likeFlag 覆盖回 0，
     * 该行重新满足扫描条件，形成天然重试；界面不会出现永久假赞。
     */
    private fun optimisticLike(snsInfo: Any): WeMomentsApi.ActionResult {
        // 全量模式下可见项（ImproveSnsInfo 包装）也会走这里：直读字段失败时回退 getSnsTableId（内部会解包）。
        val snsId = snsInfo.reflekt().firstFieldOrNull { name = "field_snsId"; superclass() }
            ?.get()?.let { (it as? Number)?.toLong() }
            ?: WeMomentsApi.getSnsTableId(snsInfo)?.toLongOrNull() ?: 0L
        if (snsId == 0L) {
            return WeMomentsApi.ActionResult(success = false, sent = false, message = "snsId unavailable for optimistic like")
        }
        if (!WeMomentsApi.setLikeFlag(snsInfo, 1)) {
            WeMomentsApi.setLikeFlag(snsInfo, 0)
            WeLogger.w(TAG, "al.opt sns=$snsId local=set-fail rollback")
            return WeMomentsApi.ActionResult(success = false, sent = false, message = "setLikeFlag failed")
        }
        val saved = WeMomentsApi.writeSnsInfo(snsId, snsInfo)
        if (!saved) {
            WeMomentsApi.setLikeFlag(snsInfo, 0)
            WeLogger.w(TAG, "al.opt sns=$snsId local=1 saved=false rollback")
            return WeMomentsApi.ActionResult(success = false, sent = false, message = "writeSnsInfo failed")
        }
        // 必须 forceLike：like() 见到 likeFlag != 0 会直接短路返回 already liked。
        return WeMomentsApi.forceLike(snsInfo)
    }


    private fun canAttempt(snsTableId: String): Boolean {
        synchronized(lastAttemptAt) {
            val now = System.currentTimeMillis()
            val last = lastAttemptAt[snsTableId] ?: 0L
            if (now - last < RETRY_INTERVAL_MS) return false
            if (lastAttemptAt.size >= 4096) lastAttemptAt.entries.removeIf { now - it.value >= RETRY_INTERVAL_MS }
            if (lastAttemptAt.size >= 4096 && !lastAttemptAt.containsKey(snsTableId)) return false
            lastAttemptAt[snsTableId] = now
            return true
        }
    }

    /** 评论联动复用点赞规则、预算和唯一队列；取消赞模式时绝不绕过，联动由评论开关控制。 */
    internal fun requestLinkedLike(account: String, snsId: Long) {
        if (!allowed(account, true) || account != WeApi.selfWxId) return
        enqueue("moment:$snsId", linked = true) {
            if (currentAction != ACTION_LIKE || account != WeApi.selfWxId) return@enqueue
            val fresh = WeMomentsApi.getSnsInfoBySnsId(snsId) ?: return@enqueue
            processSnsInfo(fresh, "linked")
        }
    }

    private fun processSnsInfoAsync(snsInfo: Any, source: String) {
        val id = WeMomentsApi.getSnsNumericId(snsInfo) ?: return
        enqueue("moment:$id") {
            val fresh = WeMomentsApi.getSnsInfoBySnsId(id) ?: return@enqueue
            processSnsInfo(fresh, source)
        }
    }

    private fun skipInterceptedMoment(snsId: Long?, snsInfo: Any): Boolean {
        val recorded = snsId != null && (WeMomentsApi.receivedDelete(WeApi.selfWxId, snsId) ||
            AntiMomentsDelete.wasIntercepted(WeApi.selfWxId, snsId))
        return recorded || isIntercepted(snsInfo)
    }

    private fun sendWithDelay(block: () -> WeMomentsApi.ActionResult?): WeMomentsApi.ActionResult? =
        synchronized(actionLock) {
            val delay = actionDelayMs
            if (delay > 0) {
                val wait = delay - (System.currentTimeMillis() - lastActionSentAt)
                if (wait > 0) Thread.sleep(wait)
            }

            val result = block()
            if (result?.sent == true) {
                lastActionSentAt = System.currentTimeMillis()
            }
            result
        }

    private fun actionLabel(action: Int): String =
        if (action == ACTION_UNLIKE) "unlike" else "like"

    private fun isTarget(wxId: String): Boolean {
        if (wxId.isBlank()) return false
        return if (momentsUseWhitelist) wxId in momentsWhitelist else wxId !in momentsBlacklist
    }

    internal fun showRecords(context: ComponentActivity) {
        val account = WeApi.selfWxId
        showMomentsHistory(context, "自动互动记录", account, true,
            { MomentsInteractionLedger.records(account) }, { MomentsInteractionLedger.clear(account, it) })
    }

    private var blockedWords by WePrefs.prefOption("moments_like_blocked_words", "")
    private var allowedWords by WePrefs.prefOption("moments_like_allowed_words", "")
    private var contentTypes by WePrefs.prefOption("moments_like_content_types", emptySet())
    private var activeStart by WePrefs.prefOption("moments_like_active_start", "")
    private var activeEnd by WePrefs.prefOption("moments_like_active_end", "")
    private var maxAgeHours by WePrefs.prefOption("moments_like_max_age_hours", 0)
    private var dailyLimit by WePrefs.prefOption("moments_like_daily_limit", 0)

    private var currentMode by WePrefs.prefOption("moments_auto_like_mode", MODE_WHEN_SEEN)
    private var currentAction by WePrefs.prefOption("moments_auto_like_action", ACTION_LIKE)
    private var actionDelayMs by WePrefs.prefOption("moments_auto_like_action_delay_ms", 0L)

    /** 乐观置位：仅后台全量模式生效；默认开。关闭后只发请求、不置位，用于对照。 */
    private var optimisticEnabled by WePrefs.prefOption("moments_auto_like_optimistic", true)

    private var momentsUseWhitelist by WePrefs.prefOption("moments_use_whitelist", true)
    private var momentsWhitelist by WePrefs.prefOption("moments_whitelist", emptySet())
    private var momentsBlacklist by WePrefs.prefOption("moments_blacklist", emptySet())
}

@Composable
private fun ModeRow(
    title: String,
    summary: String,
    checked: Boolean,
    onClick: () -> Unit
) {
    AppearanceSettingsListItem(
        opensPicker = true,
        modifier = Modifier
            .clickable(onClick = onClick)
            .fillMaxWidth(),
        leadingContent = {
            RadioButton(
                selected = checked,
                onClick = null
            )
        },
        supportingContent = { Text(summary) },
        headlineContent = { Text(title) },
    )
}
