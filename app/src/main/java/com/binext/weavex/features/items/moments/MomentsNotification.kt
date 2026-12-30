package com.binext.weavex.features.items.moments

import android.app.Activity
import android.app.Application
import android.app.Notification
import android.os.Bundle
import com.binext.weavex.features.api.core.models.WeContact
import com.tencent.mm.protocal.protobuf.SnsObject
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.ContentValues
import com.binext.weavex.features.api.core.WeDatabaseListenerApi
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import com.binext.weavex.ui.style.WxPalette
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Add
import com.composables.icons.materialsymbols.outlined.Chevron_right
import com.composables.icons.materialsymbols.outlined.Search
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.binext.weavex.ui.content.OutlinedTextField
import androidx.compose.material3.MaterialTheme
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
import com.binext.weavex.features.api.ui.WeMomentsApi
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.features.items.contacts.HideContacts
import com.binext.weavex.preferences.WePrefs
import com.binext.weavex.ui.content.*
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.HostInfo
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.showToast
import dev.ujhhgtg.reflekt.reflekt
import org.json.JSONObject
import java.time.LocalTime
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

@Feature(name = "通知提醒", categories = ["朋友圈"], description = "关注好友发布、点赞及评论的独立通知")
object MomentsNotification : ClickableFeature(), WeMomentsApi.PostStoredListener, WeMomentsApi.InteractionListener, WeDatabaseListenerApi.ISuccessfulInsertListener {
    private const val TAG = "MomentsNotification"
    private const val MAX_EVENT_AGE = 86400L
    private const val CHANNEL_PREFIX = "weavex_moments_follow_"
    private enum class Kind(val label: String) {
        POST("好友发布新动态"), MY_LIKE("点赞我的动态"), MY_COMMENT("评论我的动态"),
        RELATED_LIKE("点赞我互动过的动态"), RELATED_COMMENT("评论我互动过的动态"), REPLY("直接回复我的评论"),
        DELETE_POST("好友删除动态"), DELETE_COMMENT("好友删除自己的评论")
    }
    private val Kind.deletion get() = this == Kind.DELETE_POST || this == Kind.DELETE_COMMENT
    private val availableKinds get() = Kind.entries.filter { !it.deletion || HostInfo.versionCode == 3240L }
    private val knownPosts = android.util.LruCache<Pair<String, Long>, String>(512)
    private val knownComments = android.util.LruCache<Triple<String, Long, Long>, Pair<String, String>>(1024)
    private val gen = AtomicLong()
    private val queued = ConcurrentHashMap.newKeySet<String>()
    private val worker = ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(128),
        { r -> Thread(r, "MomentsNotificationWorker") }).apply { allowCoreThreadTimeOut(true) }
    private var targets by WePrefs.prefOption("moments_notification_targets", emptySet())
    private var kinds by WePrefs.prefOption("moments_notification_kinds", Kind.entries.filterNot { it.deletion }.map { it.name }.toSet())
    private var bar by WePrefs.prefOption("moments_notification_bar", true)
    private var postTypes by WePrefs.prefOption("moments_notification_post_types", emptySet())
    private var overrides by WePrefs.prefOption("moments_notification_overrides", "{}")
    private var manualOnly by WePrefs.prefOption("moments_notification_manual_only", false)
    private data class Policy(val events: Set<String>, val bar: Boolean, val play: Boolean, val vibrate: Boolean, val start: String, val end: String, val types: Set<String>? = null, val ownChannel: Boolean = false)
    private fun decodePolicy(o: JSONObject?, default: Policy): Policy {
        if (o == null) return default
        val a = o.optJSONArray("events") ?: return default
        return Policy((0 until a.length()).map { a.optString(it) }.toSet(), o.optBoolean("bar", true),
            o.optBoolean("sound", true), o.optBoolean("vibration"), o.optString("start"), o.optString("end"),
            o.optJSONArray("postTypes")?.let { list -> (0 until list.length()).map { list.optString(it) }.toSet() },
            o.optBoolean("ownChannel"))
    }
    private fun encodePolicy(p: Policy) = JSONObject().put("events", org.json.JSONArray(p.events.toList()))
        .put("bar", p.bar).put("sound", p.play).put("vibration", p.vibrate).put("start", p.start).put("end", p.end)
        .put("ownChannel", p.ownChannel)
        .apply { p.types?.let { put("postTypes", org.json.JSONArray(it.toList())) } }
    private fun policy(actor: String) = decodePolicy(runCatching { JSONObject(overrides).optJSONObject(actor) }.getOrNull(),
        Policy(kinds, bar, sound, vibration, from, until))
    private var sound by WePrefs.prefOption("moments_notification_sound", true)
    private var vibration by WePrefs.prefOption("moments_notification_vibrate", false)
    private var from by WePrefs.prefOption("moments_notification_start", "")
    private var until by WePrefs.prefOption("moments_notification_end", "")
    private var showText by WePrefs.prefOption("moments_notification_text", false)
    private fun now() = System.currentTimeMillis() / 1000L
    private fun startKey(account: String) = "moments_notification_start_$account"
    private fun pendingKey(account: String) = "moments_notification_reset_$account"
    private fun followKey(account: String) = "moments_notification_follow_$account"
    private fun dedupKey(account: String) = "moments_notification_seen_$account"

    @Synchronized
    private fun boundary(account: String): Long {
        if (account.isBlank()) return 0L
        val k = startKey(account)
        val saved = WePrefs.getLongOrDef(k, 0L)
        if (saved > 0 && !WePrefs.getBoolOrFalse(pendingKey(account))) return saved
        val current = now()
        WePrefs.putLong(k, current)
        if (WePrefs.getLongOrDef(k, 0L) != current) return 0
        WePrefs.remove(pendingKey(account))
        return current
    }

    @Synchronized
    private fun followBoundary(account: String, owner: String): Long = runCatching {
        val key = followKey(account)
        val map = JSONObject(WePrefs.getStringOrDef(key, "{}"))
        val saved = map.optLong(owner, 0)
        if (saved > 0) return saved
        val current = now()
        map.put(owner, current)
        val raw = map.toString()
        WePrefs.putString(key, raw)
        if (WePrefs.getString(key) == raw) current else 0L
    }.getOrDefault(0L)

    @Synchronized
    private fun updateFollow(account: String, selected: Set<String>) {
        if (account.isBlank()) return
        runCatching {
            val key = followKey(account)
            val old = JSONObject(WePrefs.getStringOrDef(key, "{}"))
            val map = JSONObject()
            selected.forEach { map.put(it, old.optLong(it, 0).takeIf { n -> n > 0 } ?: now()) }
            WePrefs.putString(key, map.toString())
        }
    }

    override fun onEnable() {
        val account = WeApi.selfWxId
        boundary(account)
        updateFollow(account, targets)
        HostInfo.application.registerActivityLifecycleCallbacks(tapCallbacks)
        WeMomentsApi.addPostStoredListener(this)
        WeMomentsApi.addInteractionListener(this)
        WeDatabaseListenerApi.addListener(this)
        enqueue("channels") { current, token ->
            val manager = manager()
            val existing = manager.notificationChannels.associateBy { it.id }
            for (actor in targets) {
                if (!active(current, token)) break
                if (!policy(actor).ownChannel || HideContacts.isHiddenNow(actor)) continue
                val suffix = friendSuffix(current, actor)
                val label = channelFriend(WeDatabaseApi.getFriend(actor))
                if (label.isBlank()) continue
                for (play in listOf(false, true)) for (vibrate in listOf(false, true)) {
                    val channel = existing[channelId(play, vibrate) + "_$suffix"] ?: continue
                    renameChannel(manager, channel, channelName(label, play, vibrate))
                }
            }
        }
    }
    override fun onDisable() {
        HostInfo.application.unregisterActivityLifecycleCallbacks(tapCallbacks)
        gen.incrementAndGet()
        knownPosts.evictAll()
        knownComments.evictAll()
        WeMomentsApi.removePostStoredListener(this)
        WeMomentsApi.removeInteractionListener(this)
        WeDatabaseListenerApi.removeListener(this)
        val account = WeApi.selfWxId
        if (account.isNotBlank()) WePrefs.putBool(pendingKey(account), true)
    }

    private fun enqueue(id: String, block: (String, Long) -> Unit) {
        val account = WeApi.selfWxId
        val token = gen.get()
        val key = "$account:$token:$id"
        if (!isActive || !isEnabled || account.isBlank() || !queued.add(key)) return
        try {
            worker.execute {
                try { if (active(account, token)) block(account, token) }
                catch (e: Exception) { WeLogger.w(TAG, "通知提醒处理失败", e) }
                finally { queued.remove(key) }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { queued.remove(key) }
    }
    private fun active(account: String, token: Long) = isActive && isEnabled && account == WeApi.selfWxId && gen.get() == token

    private fun eligible(account: String, actor: String, time: Long): Boolean {
        if (actor == account || actor !in targets || HideContacts.isHiddenNow(actor) || actor.endsWith("@stranger")) return false
        if (WeDatabaseApi.getFriend(actor)?.wxId != actor) return false
        val enabledAt = boundary(account)
        val followingAt = followBoundary(account, actor)
        if (enabledAt <= 0 || followingAt <= 0 || time <= maxOf(enabledAt, followingAt) ||
            time > now() || now() - time > MAX_EVENT_AGE) return false
        val p = policy(actor)
        val rule = MomentsInteractionRules("", "", emptySet(), p.start, p.end, 0, 0)
        val eventClock = java.time.Instant.ofEpochSecond(time).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
        return rule.skip(null, false, LocalTime.now(), now()) == null &&
            rule.skip(null, false, eventClock, time) == null
    }

    private fun validInfo(account: String, id: Long): Any? {
        val info = WeMomentsApi.getSnsInfoBySnsId(id) ?: return null
        val owner = WeMomentsApi.getOwnerWxId(info).orEmpty()
        if (owner.isBlank() || HideContacts.isHiddenNow(owner) || owner.endsWith("@stranger") ||
            WeMomentsApi.isAd(info) || WeMomentsApi.isDieItem(info) || WeMomentsApi.isWaitPost(info) ||
            WeMomentsApi.receivedDelete(account, id) || AntiMomentsDelete.wasIntercepted(account, id) ||
            (owner != account && !WeMomentsApi.isSourceExist(info, 2))) return null
        return info
    }

    override fun onStored(snsId: Long) {
        enqueue("post:$snsId") { account, token ->
            val info = validInfo(account, snsId) ?: return@enqueue
            val owner = WeMomentsApi.getOwnerWxId(info).orEmpty()
            val proto = WeMomentsApi.getTimelineProto(info) ?: return@enqueue
            if (proto.contentDesc.orEmpty().contains(AntiMomentsDelete.INTERCEPT_MARKER)) return@enqueue
            if (owner !in targets) return@enqueue
            knownPosts.put(account to snsId, owner)
            if (Kind.POST.name !in policy(owner).events || !eligible(account, owner, proto.createTime.toLong())) return@enqueue
            if (MomentContentFilter.mismatch(proto.contentObj?.type, policy(owner).types ?: postTypes, proto.contentObj?.description) != null) return@enqueue
            if (active(account, token)) publish(account, owner, Kind.POST, "post:$snsId",
                proto.createTime.toLong(), proto.contentDesc.orEmpty(), snsId, owner, WeMomentsApi.momentSummary(info))
        }
    }

    private fun actor(entry: Any) = entry.reflekt().firstFieldOrNull { name = "d" }?.get() as? String
    private fun time(entry: Any) = (entry.reflekt().firstFieldOrNull { name = "i" }?.get() as? Int)?.toLong() ?: 0
    private fun cid(entry: Any) = (entry.reflekt().firstFieldOrNull { name = "m" }?.get() as? Int)?.toLong() ?: 0
    private fun content(entry: Any) = entry.reflekt().firstFieldOrNull { name = "h" }?.get() as? String
    private fun retained(entry: Any) = content(entry).orEmpty().contains(AntiMomentsDelete.INTERCEPT_MARKER)

    // 原生同步优先；成功入库兜底仅在与实际 SNS 列表交叉验证后提示。
    override fun onSuccessfulInsert(table: String, values: ContentValues) {
        if (!table.equals("SnsComment", true) || HostInfo.versionCode !in setOf(3220L, 3240L)) return
        val sender = values.getAsString("talker") ?: return
        if (sender !in targets) return
        val id = values.getAsLong("snsID") ?: return
        val type = values.getAsInteger("type") ?: return
        val time = values.getAsLong("createTime") ?: return
        val cid = values.getAsLong("commentSvrID") ?: 0L
        if (type !in 1..2 || id == 0L || time <= 0L) return
        val account = WeApi.selfWxId
        val token = gen.get()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (active(account, token)) dispatchInteraction(WeMomentsApi.InteractionEvent(id, sender, type, time, cid, null, 0L), true)
        }, 1500L)
    }

    override fun onSyncedPost(obj: SnsObject) {
        val owner = obj.Username ?: return
        if (owner !in targets || HostInfo.versionCode != 3240L) return
        val id = obj.javaClass.getField("Id").getLong(obj)
        if (id == 0L || id == Long.MAX_VALUE) return
        enqueue("sync:$id") { account, token ->
            if (WeMomentsApi.receivedDelete(account, id) || obj.Username != owner ||
                obj.javaClass.getField("WeiShangFeedType").getInt(obj) != 0) return@enqueue
            val created = obj.javaClass.getField("CreateTime").getInt(obj).toLong()
            if (!eligible(account, owner, created)) return@enqueue
            // 新动态对象还没有 SnsInfo。缺字段或类型有歧义时等正常入库。
            val (style, preview, url) = syncedContent(obj) ?: return@enqueue
            val p = policy(owner)
            if (!active(account, token) || WeMomentsApi.receivedDelete(account, id)) return@enqueue
            knownPosts.put(account to id, owner)
            val selected = p.types ?: postTypes
            // 同步包不一定带落地页。只选了网页和文章其中一项时，等完整数据入库再判断。
            if (style == 3 && url.isNullOrBlank() && (("LINK" in selected) != ("ARTICLE" in selected))) return@enqueue
            if (Kind.POST.name !in p.events || MomentContentFilter.mismatch(style, selected, url) != null) return@enqueue
            // 通知栏是否展示正文由 publish 控制，记录摘要独立保存。
            val summary = preview.replace(Regex("\\s+"), " ").take(100)
                .ifBlank { MomentContentFilter.classify(style, url).label }
            publish(account, owner, Kind.POST, "post:$id", created, preview, id, owner, summary)
        }
    }

    private fun syncedContent(obj: SnsObject): Triple<Int, String, String?>? = runCatching {
        val desc = obj.javaClass.getField("ObjectDesc").get(obj) ?: return null
        val content = desc.javaClass.getField("f").get(desc) ?: return null
        val data = content.javaClass.getMethod("f").invoke(content) as? ByteArray ?: return null
        if (data.size !in 1..524288) return null
        val parser = android.util.Xml.newPullParser()
        parser.setInput(data.inputStream(), "UTF-8")
        var style: Int? = null
        var preview = ""
        var contentDepth = -1
        var url: String? = null
        while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == org.xmlpull.v1.XmlPullParser.END_TAG && parser.depth == contentDepth) contentDepth = -1
            if (parser.eventType != org.xmlpull.v1.XmlPullParser.START_TAG) continue
            when (parser.name) {
                "adxml", "adInfo", "adData" -> return null
                "ContentObject", "contentObject" -> contentDepth = parser.depth
                "contentUrl", "url" -> if (parser.depth == contentDepth + 1) {
                    if (url != null) return null
                    url = parser.nextText().trim()
                }
                "contentDesc" -> preview = parser.nextText().trim().take(120)
                "contentStyle" -> {
                    if (style != null) return null
                    style = parser.nextText().trim().toIntOrNull() ?: return null
                }
            }
        }
        style?.let { Triple(it, preview, url) }
    }.getOrNull()

    override fun onInteraction(event: WeMomentsApi.InteractionEvent) {
        if (event.type in 1..2) dispatchInteraction(event, false)
        else if (HostInfo.versionCode == 3240L && event.type in setOf(9, 11)) dispatchDelete(event)
    }

    private fun dispatchDelete(event: WeMomentsApi.InteractionEvent) {
        if (event.actor !in targets) return
        val id = event.snsId
        val kind = if (event.type == 11) Kind.DELETE_POST else Kind.DELETE_COMMENT
        val key = if (kind == Kind.DELETE_POST) "delete:post:$id" else "delete:comment:$id:${event.commentId}"
        enqueue(key) { account, token ->
            if (kind.name !in policy(event.actor).events || !eligible(account, event.actor, event.time)) return@enqueue
            // 评论可由动态作者代删。原作者与删除动作发起者必须同时一致，不能靠列表消失推断。
            val owner = if (kind == Kind.DELETE_POST) {
                knownPosts.get(account to id)?.takeIf { it == event.actor } ?: return@enqueue
            } else {
                val pair = knownComments.get(Triple(account, id, event.commentId)) ?: return@enqueue
                if (pair.second != event.actor || WeMomentsApi.receivedDelete(account, id)) return@enqueue
                pair.first
            }
            if (HideContacts.isHiddenNow(owner) || !active(account, token)) return@enqueue
            val summary = localSummary(account, id, owner)
            publish(account, event.actor, kind, key, event.time, "", id, owner, summary)
        }
    }

    private fun dispatchInteraction(event: WeMomentsApi.InteractionEvent, fallback: Boolean) {
        if (event.actor !in targets || event.type !in 1..2) return
        enqueue("${if (fallback) "fallback" else "action"}:${event.snsId}:${event.actor}:${event.type}:${event.time}:${event.commentId}") { account, token ->
            if (!eligible(account, event.actor, event.time)) return@enqueue
            val info = validInfo(account, event.snsId) ?: return@enqueue
            val owner = WeMomentsApi.getOwnerWxId(info).orEmpty()
            // 只采信原生事件与入库列表都能匹配的条目。伪评论没有服务端 ID，伪赞没有时间戳。
            if (event.time <= 0L) return@enqueue
            val obj = WeMomentsApi.readSnsObject(info) ?: return@enqueue
            if (obj.Username != owner) return@enqueue
            val likes = obj.LikeUserList.orEmpty()
            val comments = obj.CommentUserList.orEmpty()
            val eventEntry = (if (event.type == 1) likes else comments).firstOrNull {
                actor(it) == event.actor && time(it) == event.time && !retained(it) &&
                    (event.type == 1 || event.commentId != 0L && cid(it) == event.commentId)
            } ?: return@enqueue
            // 仅在原生同步与真实入库列表一致时判定；本人既往互动发生时间必须早于通知事件。
            val canUseComment = !manualOnly || !MomentsInteractionLedger.hasCommentClaim(account, event.snsId)
            val canUseLike = !manualOnly || MomentsInteractionLedger.likeState(account, event.snsId) == null
            val ownComments = comments.filter { actor(it) == account && cid(it) != 0L && !retained(it) && time(it) in 1L until event.time }
            val ownLiked = canUseLike && likes.any { actor(it) == account && time(it) in 1L until event.time }
            val replied = event.type == 2 && event.refActor == account && event.refCommentId != 0L &&
                ownComments.any { cid(it) == event.refCommentId }
            val selected = policy(event.actor).events
            if (fallback && owner != account) return@enqueue
            val kind = when {
                replied && Kind.REPLY.name in selected -> Kind.REPLY
                owner == account -> if (event.type == 1) Kind.MY_LIKE else Kind.MY_COMMENT
                ownLiked || (canUseComment && ownComments.isNotEmpty()) -> if (event.type == 1) Kind.RELATED_LIKE else Kind.RELATED_COMMENT
                else -> return@enqueue
            }
            if (event.type == 2 && Kind.DELETE_COMMENT.name in selected && active(account, token)) {
                knownComments.put(Triple(account, event.snsId, event.commentId), owner to event.actor)
            }
            if (kind.name !in selected || !active(account, token)) return@enqueue
            val eventKey = if (event.type == 2) "comment:${event.snsId}:${event.commentId}"
                else "like:${event.snsId}:${event.actor}:${event.time}"
            publish(account, event.actor, kind, eventKey, event.time, if (event.type == 2) content(eventEntry).orEmpty() else "", event.snsId, owner, WeMomentsApi.momentSummary(info))
        }
    }

    private fun manager(): NotificationManager = HostInfo.application.getSystemService(NotificationManager::class.java) ?: error("系统通知服务不可用")
    private fun channelId(play: Boolean, vibrate: Boolean) = CHANNEL_PREFIX + (if (play) "sound" else "silent") + (if (vibrate) "_vibrate" else "")
    private fun channelFriend(contact: WeContact?): String =
        contact?.remarkName.orEmpty().trim().ifBlank { contact?.nickname.orEmpty().trim() }

    private fun friendSuffix(account: String, actor: String) =
        java.util.UUID.nameUUIDFromBytes("$account:$actor".toByteArray()).toString()

    // 选铃声、测试提醒也可能先于保存创建渠道。只记录当前账号可确认归属的后缀。
    private val knownChannels = ConcurrentHashMap.newKeySet<String>()

    private fun cleanChannels(account: String, previous: Set<String>) {
        if (account.isBlank()) return
        val candidates = previous.mapTo(mutableSetOf()) { friendSuffix(account, it) }
        candidates += knownChannels.filter { it.startsWith("$account:") }.map { it.substringAfter(':') }
        if (candidates.isEmpty()) return
        // 与实际提醒串行，避免旧通知在清理后重建渠道。重新读取最新规则，保护快速重新开启的好友。
        runCatching {
            worker.execute {
                runCatching {
                    if (account != WeApi.selfWxId) return@execute
                    val rules = JSONObject(overrides)
                    for (actor in targets) {
                        if (rules.optJSONObject(actor)?.optBoolean("ownChannel") == true)
                            candidates.remove(friendSuffix(account, actor))
                    }
                    if (candidates.isEmpty()) return@execute
                    val nm = manager()
                    val existing = nm.notificationChannels.mapTo(hashSetOf()) { it.id }
                    for (suffix in candidates) {
                        for (play in listOf(false, true)) for (buzz in listOf(false, true)) {
                            val id = channelId(play, buzz) + "_$suffix"
                            if (id in existing) nm.deleteNotificationChannel(id)
                        }
                        knownChannels.remove("$account:$suffix")
                    }
                }.onFailure { WeLogger.w(TAG, "清理好友独立通知渠道失败", it) }
            }
        }.onFailure { WeLogger.w(TAG, "未能安排通知渠道清理", it) }
    }

    private fun channelName(friend: String, play: Boolean, vibrate: Boolean): String {
        val scope = if (friend.isBlank()) "朋友圈提醒" else "朋友圈好友 $friend"
        return "$scope · " + (if (play) "响铃" else "静音") + if (vibrate) "及振动" else ""
    }

    private fun renameChannel(manager: NotificationManager, channel: NotificationChannel, name: String) {
        if (channel.name?.toString() == name) return
        // 按原 ID 更新显示名称，保留用户在系统里选择的铃声、振动和重要程度。
        channel.name = name
        runCatching { manager.createNotificationChannel(channel) }
            .onFailure { WeLogger.w(TAG, "更新提醒渠道名称失败", it) }
    }

    private fun ensureChannel(account: String, actor: String, p: Policy, friend: String): String {
        val play = p.play
        val vibrate = p.vibrate
        // 渠道 ID 与显示名分离，好友改名时仍使用原渠道。
        val suffix = if (p.ownChannel) {
            require(account.isNotBlank() && actor.isNotBlank())
            friendSuffix(account, actor).also { knownChannels.add("$account:$it") }
        } else ""
        val id = channelId(play, vibrate) + if (suffix.isEmpty()) "" else "_$suffix"
        val manager = manager()
        val existing = manager.getNotificationChannel(id)
        val name = channelName(if (p.ownChannel) friend.ifBlank { "未命名好友" } else "", play, vibrate)
        if (existing != null) {
            if (p.ownChannel && friend.isNotBlank()) renameChannel(manager, existing, name)
        } else {
            val channel = NotificationChannel(id, name, NotificationManager.IMPORTANCE_DEFAULT)
            channel.enableVibration(vibrate)
            channel.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            channel.setSound(if (play) RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) else null,
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
            manager.createNotificationChannel(channel)
        }
        return id
    }

    /** 持久化去重独立于展示，过期后不补发；容量不足时保守停发。 */
    @Synchronized
    private fun claim(account: String, eventId: String, eventTime: Long): Boolean = runCatching {
        val k = dedupKey(account)
        val seen = JSONObject(WePrefs.getStringOrDef(k, "{}"))
        if (seen.has(eventId)) return false
        seen.keys().asSequence().toList().filter { seen.optLong(it) < now() - MAX_EVENT_AGE }.forEach { seen.remove(it) }
        if (seen.length() >= 4096) return false
        seen.put(eventId, eventTime)
        val raw = seen.toString()
        WePrefs.putString(k, raw)
        WePrefs.getString(k) == raw
    }.getOrDefault(false)

    private const val TIMELINE = "com.tencent.mm.plugin.sns.ui.improve.ImproveSnsTimelineUI"
    private const val MESSAGES = "com.tencent.mm.plugin.sns.ui.SnsMsgUI"
    private const val EXTRA_TAP = "com.binext.weavex.moments.TAP"

    // 新动态通知可能早于入库。只在点击后从当前账号的记录解析目标，普通打开列表不参与跳转。
    private val tapHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val pendingTaps = java.util.WeakHashMap<Activity, String>()
    private val tapCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            if (activity.javaClass.name != TIMELINE && activity.javaClass.name != MESSAGES) return
            val intent = activity.intent ?: return
            val tap = intent.getStringExtra(EXTRA_TAP)?.takeIf { it.length == 36 } ?: return
            intent.removeExtra(EXTRA_TAP)
            pendingTaps[activity] = tap
            resolveTap(activity, tap, retry = true)
        }

        override fun onActivityCreated(activity: Activity, state: Bundle?) {}
        override fun onActivityStarted(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) { pendingTaps.remove(activity) }
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }

    private fun resolveTap(activity: Activity, tap: String, retry: Boolean) {
        enqueue("tap:$tap:$retry") { account, token ->
            val records = org.json.JSONArray(WePrefs.getStringOrDef("moments_notification_records_$account", "[]"))
            val record = (0 until records.length()).firstNotNullOfOrNull { i ->
                records.optJSONObject(i)?.takeIf { it.optString("tap") == tap }
            } ?: return@enqueue
            val id = WeMomentsApi.parseMomentId(record.optString("snsId")) ?: return@enqueue
            val owner = record.optString("owner")
            val actor = record.optString("actor")
            if (owner.isBlank() || actor !in targets || HideContacts.isHiddenNow(actor) ||
                HideContacts.isHiddenNow(owner)) return@enqueue
            val retained = AntiMomentsDelete.wasIntercepted(account, id)
            if (!retained && (record.optString("action") == Kind.DELETE_POST.label ||
                    WeMomentsApi.receivedDelete(account, id))) return@enqueue
            val detail = WeMomentsApi.momentDetailIntent(id, owner, retained)
            val retryPost = retry && detail == null && record.optString("action") == Kind.POST.label
            if (detail == null && !retryPost) return@enqueue
            tapHandler.postDelayed({
                if (!active(account, token) || activity.isFinishing || activity.isDestroyed ||
                    pendingTaps[activity] != tap || actor !in targets ||
                    HideContacts.isHiddenNow(actor) || HideContacts.isHiddenNow(owner)) return@postDelayed
                if (detail == null) resolveTap(activity, tap, retry = false)
                else runCatching { activity.startActivity(detail) }
                    .onFailure { WeLogger.w(TAG, "无法打开动态详情，保留列表页") }
            }, if (retryPost) 350L else 0L)
        }
    }

    private fun publish(account: String, actor: String, kind: Kind, eventId: String, eventTime: Long, text: String, snsId: Long, owner: String, summary: String) {
        if (!isActive || !isEnabled || WeApi.selfWxId != account || actor !in targets || kind.name !in policy(actor).events) return
        val context = HostInfo.application
        val p = policy(actor)
        if (!claim(account, eventId, eventTime)) return
        val id = ("$account:$eventId").hashCode()
        val tapId = java.util.UUID.randomUUID().toString()
        val fallback = if (kind == Kind.POST || kind == Kind.DELETE_POST) TIMELINE else MESSAGES
        val intent = Intent().setClassName(HostInfo.packageName, fallback)
            .putExtra(EXTRA_TAP, tapId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val contact = WeDatabaseApi.getFriend(actor)
        val display = contact?.displayName.orEmpty().ifBlank { actor }
        val message = kind.label + if (showText && text.isNotBlank()) "：${text.take(120)}" else ""
        val status = deliver(account, actor, p, display, message, eventTime, id, pending, channelFriend(contact))
        notificationRecord(account, actor, kind.label, status, snsId, owner, summary, tapId)
    }

    // 测试与实际提醒共用下发逻辑。系统只确认请求已提交，不保证扬声器或振动马达实际工作。
    private fun deliver(account: String, actor: String, p: Policy, title: String, text: String,
        time: Long, id: Int, tap: PendingIntent?, friend: String): String = runCatching {
        val context = HostInfo.application
        val nm = manager()
        if (!nm.areNotificationsEnabled()) return "系统通知权限关闭"
        val channelId = ensureChannel(account, actor, p, friend)
        val channel = nm.getNotificationChannel(channelId) ?: return "通知渠道不可用"
        if (channel.importance == NotificationManager.IMPORTANCE_NONE) return "通知渠道关闭"
        if (!p.bar) return playWithoutBar(nm, channel, p)
        val builder = Notification.Builder(context, channelId).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(text).setWhen(time * 1000L)
            .setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE)
        if (tap != null) builder.setContentIntent(tap) else builder.setTimeoutAfter(10000L)
        nm.notify(if (tap == null) "weavex_moments_test" else "weavex_moments_follow", id, builder.build())
        "已提交系统通知"
    }.getOrElse { WeLogger.w(TAG, "朋友圈通知发布失败", it); "通知发送失败" }

    @Suppress("DEPRECATION")
    private fun playWithoutBar(nm: NotificationManager, channel: NotificationChannel, p: Policy): String {
        val context = HostInfo.application
        val audio = context.getSystemService(android.media.AudioManager::class.java)
        if (!p.play && !p.vibrate) return "无通知栏（静音）"
        if (channel.importance < NotificationManager.IMPORTANCE_DEFAULT) return "通知渠道静音"
        if (nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL || audio == null ||
            audio.ringerMode == android.media.AudioManager.RINGER_MODE_SILENT) return "系统静音或勿扰"
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
        val rang = p.play && audio.ringerMode == android.media.AudioManager.RINGER_MODE_NORMAL && runCatching {
            val uri = channel.sound ?: return@runCatching false
            val tone = RingtoneManager.getRingtone(context, uri) ?: return@runCatching false
            tone.audioAttributes = attributes
            tone.play()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ runCatching { tone.stop() } }, 5000L)
            true
        }.getOrDefault(false)
        val buzzed = p.vibrate && channel.shouldVibrate() && runCatching {
            val vibrator = context.getSystemService(android.os.Vibrator::class.java) ?: return@runCatching false
            if (!vibrator.hasVibrator()) return@runCatching false
            vibrator.vibrate(android.os.VibrationEffect.createOneShot(250L, android.os.VibrationEffect.DEFAULT_AMPLITUDE), attributes)
            true
        }.getOrDefault(false)
        return when {
            rang && buzzed -> "已请求铃声和振动"
            rang -> "已请求铃声"
            buzzed -> "已请求振动"
            else -> "未能请求铃声或振动，请检查系统设置"
        }
    }

    @androidx.compose.runtime.Composable
    private fun channelControls(context: ComponentActivity, actor: String, p: Policy, friend: String = "") {
        MomentsEntry("系统通知设置", "选铃声", if (p.ownChannel) "只调整该好友当前使用的渠道" else "同一渠道的好友共用铃声") {
            runCatching {
                val channel = ensureChannel(WeApi.selfWxId, actor, p, friend)
                context.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, HostInfo.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, channel))
            }.onFailure { showToast("无法打开通知设置") }
        }
        MomentsEntry("测试提醒", "试一下", "使用当前设置，忽略时段，不写记录") {
            showToast(deliver(WeApi.selfWxId, actor, p, "朋友圈提醒测试", "请检查通知、铃声和振动", now(), 1, null, friend))
        }
    }

    @Synchronized
    private fun notificationRecord(account: String, actor: String, kind: String, status: String, snsId: Long, owner: String, summary: String, tapId: String) {
        runCatching {
            val key = "moments_notification_records_$account"
            val old = org.json.JSONArray(WePrefs.getStringOrDef(key, "[]"))
            val next = org.json.JSONArray().put(JSONObject().put("tap", tapId).put("time", System.currentTimeMillis()).put("actor", actor)
                .put("owner", owner).put("action", kind).put("status", status).put("snsId", snsId.toString()).put("summary", summary.take(120)))
            for (i in 0 until minOf(old.length(), 199)) next.put(old.get(i))
            WePrefs.putString(key, next.toString())
        }
    }

    private fun localSummary(account: String, id: Long, owner: String): String = runCatching {
        if (account != WeApi.selfWxId || owner.isBlank() || HideContacts.isHiddenNow(owner)) return ""
        val info = WeMomentsApi.getSnsInfoBySnsId(id) ?: return ""
        if (WeMomentsApi.getOwnerWxId(info) != owner || WeMomentsApi.getSnsNumericId(info) != id ||
            WeMomentsApi.isAd(info) || account != WeApi.selfWxId) return ""
        WeMomentsApi.momentSummary(info).takeUnless { it == "动态内容不可用" }.orEmpty()
    }.getOrDefault("")

    // 旧通知可能只有类型，删除通知也可能缺少摘要。按动态复用查询，保留原始快照供筛选清空。
    private fun fillSummaries(account: String, rows: List<MomentsHistoryRow>): List<MomentsHistoryRow> {
        val labels = MomentContentFilter.entries.map { it.label }.toSet()
        fun hasSummary(text: String) = text.isNotBlank() && text !in labels && text != "动态内容不可用"
        val summaries = mutableMapOf<Pair<String, Long>, String>()
        for (row in rows) {
            val id = row.id ?: continue
            if (hasSummary(row.summary)) {
                summaries.putIfAbsent(row.owner to id, row.summary)
            }
        }
        return rows.map { row ->
            val id = row.id ?: return@map row
            if (hasSummary(row.summary)) return@map row
            val summary = summaries.getOrPut(row.owner to id) { localSummary(account, id, row.owner) }
            if (summary.isBlank()) row else row.copy(summary = summary)
        }
    }

    private fun showRecords(context: ComponentActivity) {
        val account = WeApi.selfWxId
        val key = "moments_notification_records_$account"
        showMomentsHistory(context, "通知记录", account, false, {
            runCatching {
                val a = org.json.JSONArray(WePrefs.getStringOrDef(key, "[]"))
                val rows = List(a.length()) { i ->
                    val o = a.optJSONObject(i)
                    if (o == null) MomentsHistoryRow(0, "", "", "", "", "", "", "", a.optString(i), listOf(a.get(i).toString()))
                    else MomentsHistoryRow(o.optLong("time"), o.optString("actor"), o.optString("owner"), o.optString("action"),
                        o.optString("status"), "", o.optString("snsId"), o.optString("summary"), snapshots = listOf(o.toString()))
                }
                fillSummaries(account, rows)
            }.getOrDefault(emptyList())
        }, { selected -> synchronized(this) { removeHistorySnapshots(key, selected) } })
    }

    @Composable
    private fun eventEntry(context: ComponentActivity, events: Set<String>, change: (Set<String>) -> Unit) {
        val active = availableKinds.filter { it.name in events }
        val summary = active.take(2).joinToString("、") { it.label } + if (active.size > 2) "等" else ""
        MomentsEntry("提醒事件", "已选 ${active.size} 项", summary.ifBlank { "未选择事件，不会提醒" }) {
            showSettingsDialog(context) {
                var draft by remember { mutableStateOf(events) }
                val groups = listOf(
                    "好友动态" to listOf(Kind.POST, Kind.DELETE_POST),
                    "与我相关" to listOf(Kind.MY_LIKE, Kind.MY_COMMENT, Kind.REPLY),
                    "参与过的动态" to listOf(Kind.RELATED_LIKE, Kind.RELATED_COMMENT),
                    "评论变化" to listOf(Kind.DELETE_COMMENT)
                )
                AlertDialogContent(title = { Text("提醒事件") }, text = {
                    MomentsSettingsColumn {
                        for ((name, entries) in groups) {
                            val visible = entries.filter { it in availableKinds }
                            if (visible.isEmpty()) continue
                            MomentsSection(name, style = SettingsGroupStyle.Grouped) {
                                visible.forEach { kind ->
                                    MomentsSwitch(kind.label, kind.name in draft) { checked ->
                                        draft = if (checked) draft + kind.name else draft - kind.name
                                    }
                                }
                            }
                        }
                    }
                }, dismissButton = { TextButton(onDismiss) { Text("取消") } }, confirmButton = {
                    Button({ change(draft); onDismiss() }) { Text("确定") }
                })
            }
        }
    }

    private fun editPolicy(context: ComponentActivity, actor: String, name: String, friend: String, original: Policy, independent: Boolean, defaultTypes: Set<String>, save: (Policy?) -> Unit) {
        showSettingsDialog(context) {
            var p by remember { mutableStateOf(original) }
            var own by remember { mutableStateOf(independent) }
            AlertDialogContent(title = { Text(name) }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MomentsSwitch("使用独立设置", own, description = if (own) null else "当前沿用默认提醒规则") { own = it }
                    if (own) MomentsPages(listOf("提醒规则", "通知方式")) { page ->
                        if (page == 0) {
                            MomentsSection("接收范围", style = SettingsGroupStyle.Grouped) {
                                eventEntry(context, p.events) { p = p.copy(events = it) }
                                if (Kind.POST.name in p.events) {
                                    MomentsSwitch("跟随默认动态类型", p.types == null) { follow ->
                                        p = p.copy(types = if (follow) null else defaultTypes)
                                    }
                                    p.types?.let { types -> MomentsTypes(context, types) { p = p.copy(types = it) } }
                                }
                                MomentsTimeEntry(context, p.start, p.end) { a, b -> p = p.copy(start = a, end = b) }
                            }
                        } else {
                            MomentsSection("提醒方式", style = SettingsGroupStyle.Grouped) {
                                MomentsSwitch("通知栏提醒", p.bar) { p = p.copy(bar = it) }
                                MomentsSwitch("响铃", p.play) { p = p.copy(play = it) }
                                MomentsSwitch("振动", p.vibrate) { p = p.copy(vibrate = it) }
                                MomentsSwitch("独立通知渠道", p.ownChannel, description = "开启后可单独选铃声。关闭或取消关注并保存后，将移除该好友的独立渠道。") {
                                    p = p.copy(ownChannel = it)
                                }
                            }
                            channelControls(context, actor, p, friend)
                        }
                    }
                }
            }, dismissButton = { TextButton(onDismiss) { Text("取消") } }, confirmButton = {
                Button({
                    if (own && !MomentsInteractionRules.validRange(p.start, p.end)) { showToast("请输入有效时段"); return@Button }
                    save(if (own) p else null); onDismiss()
                }) { Text("确定") }
            })
        }
    }

    private fun manageFriends(context: ComponentActivity, current: Set<String>, raw: String, defaults: Policy, defaultTypes: Set<String>,
        save: (Set<String>, String) -> Unit) {
        showSettingsDialog(context) {
            var selected by remember { mutableStateOf(current) }
            var json by remember { mutableStateOf(raw) }
            var query by remember { mutableStateOf("") }
            val contacts = remember { WeDatabaseApi.getFriends().associateBy { it.wxId } }
            val policies = remember(json) { runCatching { JSONObject(json) }.getOrElse { JSONObject() } }
            val independentCount = selected.count { policies.optJSONObject(it) != null }
            val shown = remember(selected, contacts, query) {
                val keyword = query.trim()
                selected.sortedBy { contacts[it]?.displayName ?: it }.filter {
                    keyword.isBlank() || (contacts[it]?.displayName ?: it).contains(keyword, ignoreCase = true)
                        || it.contains(keyword, ignoreCase = true)
                }
            }
            val primary = MaterialTheme.colorScheme.primary
            val foreground = WxPalette.textPrimary()
            val shape = RoundedCornerShape(12.dp)
            AlertDialogContent(title = { Text("关注好友") }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // 顶部概览 + 明确的选人入口；联系人选择器仍沿用项目通用组件。
                    Surface(Modifier.fillMaxWidth().clip(shape).clickable {
                        showSettingsDialog(context) {
                            ContactsSelector(title = "关注好友", contacts = contacts.values.toList(),
                                initialSelectedWxIds = selected, confirmLabel = "确定", onDismiss = onDismiss) {
                                selected = it
                                json = JSONObject(json).apply { keys().asSequence().toList().filter { id -> id !in selected }.forEach { remove(it) } }.toString()
                                onDismiss()
                            }
                        }
                    }, shape = shape, color = primary.copy(alpha = .07f),
                        border = BorderStroke(1.dp, primary.copy(alpha = .20f))) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("已关注 ${selected.size} 人", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("$independentCount 人使用独立规则", color = foreground.copy(alpha = .65f),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Icon(MaterialSymbols.Outlined.Add, null, Modifier.size(18.dp), tint = primary)
                            Text("选择好友", color = primary, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    if (selected.isNotEmpty()) {
                        OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                            shape = RoundedCornerShape(16.dp), placeholder = { Text("搜索已关注好友") },
                            leadingIcon = { Icon(MaterialSymbols.Outlined.Search, null, Modifier.size(18.dp)) })
                    }
                    if (shown.isEmpty()) Box(Modifier.fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
                        Text(if (selected.isEmpty()) "尚未关注好友" else "未找到匹配的好友",
                            color = foreground.copy(alpha = .65f), style = MaterialTheme.typography.bodySmall)
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 270.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(shown, key = { it }) { id ->
                            val contact = contacts[id]
                            val name = contact?.displayName.orEmpty().ifBlank { id }
                            val o = policies.optJSONObject(id)
                            val policy = decodePolicy(o, defaults)
                            val own = o != null
                            val methods = listOfNotNull(
                                "通知栏".takeIf { policy.bar }, "铃声".takeIf { policy.play }, "振动".takeIf { policy.vibrate }
                            ).joinToString("、").ifBlank { "不提醒" }
                            val subtitle = "${policy.events.size} 类事件 · $methods"
                            Surface(Modifier.fillMaxWidth().clip(shape).clickable {
                                editPolicy(context, id, name, channelFriend(contact), policy, own, defaultTypes) { updated ->
                                    json = JSONObject(json).apply { if (updated == null) remove(id) else put(id, encodePolicy(updated)) }.toString()
                                }
                            }, shape = shape, color = WxPalette.cardBackground(),
                                border = BorderStroke(1.dp, foreground.copy(alpha = .10f))) {
                                Row(Modifier.heightIn(min = 60.dp).padding(horizontal = 9.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.size(38.dp).clip(RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                                        Surface(Modifier.fillMaxSize(), color = primary.copy(alpha = .10f)) {
                                            Box(contentAlignment = Alignment.Center) { Text(name.take(1), color = primary, fontWeight = FontWeight.SemiBold) }
                                        }
                                        if (!contact?.avatarUrl.isNullOrBlank()) AsyncImage(model = contact?.avatarUrl,
                                            contentDescription = null, imageLoader = GlobalImageLoader,
                                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = foreground.copy(alpha = .65f),
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Surface(shape = RoundedCornerShape(50), color = if (own) primary.copy(alpha = .13f) else foreground.copy(alpha = .05f)) {
                                        Text(if (own) "独立规则" else "默认规则", Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                            color = if (own) primary else foreground.copy(alpha = .68f),
                                            maxLines = 1, style = MaterialTheme.typography.labelSmall)
                                    }
                                    Icon(MaterialSymbols.Outlined.Chevron_right, null, Modifier.size(15.dp), tint = foreground.copy(alpha = .50f))
                                }
                            }
                        }
                    }
                }
            }, dismissButton = { TextButton(onDismiss) { Text("取消") } }, confirmButton = { Button({ save(selected, json); onDismiss() }) { Text("确定") } })
        }
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            val editingAccount = remember { WeApi.selfWxId }
            var selected by remember { mutableStateOf(targets) }
            var events by remember { mutableStateOf(kinds) }
            var types by remember { mutableStateOf(postTypes) }
            var notifyBar by remember { mutableStateOf(bar) }
            var onlyManual by remember { mutableStateOf(manualOnly) }
            var localOverrides by remember { mutableStateOf(overrides) }
            var play by remember { mutableStateOf(sound) }
            var vibrate by remember { mutableStateOf(vibration) }
            var begin by remember { mutableStateOf(from) }
            var finish by remember { mutableStateOf(until) }
            var preview by remember { mutableStateOf(showText) }
            AlertDialogContent(title = { MomentsTitle("通知提醒") { showRecords(context) } }, text = {
                MomentsPages(listOf("关注与规则", "通知方式")) { page ->
                    if (page == 0) {
                        MomentsSection("接收范围", style = SettingsGroupStyle.Grouped) {
                            val overrideCount = runCatching { JSONObject(localOverrides).keys().asSequence().count { it in selected } }.getOrDefault(0)
                            MomentsEntry("关注好友", "${selected.size} 人", if (selected.isEmpty()) "先选择需要关注的好友" else "$overrideCount 人使用独立设置") {
                                manageFriends(context, selected, localOverrides, Policy(events, notifyBar, play, vibrate, begin, finish), types) { ids, json ->
                                    selected = ids; localOverrides = json
                                }
                            }
                        }
                        MomentsSection("默认规则", style = SettingsGroupStyle.Grouped) {
                            eventEntry(context, events) { events = it }
                            if (Kind.POST.name in events) MomentsTypes(context, types) { types = it }
                            MomentsTimeEntry(context, begin, finish) { a, b -> begin = a; finish = b }
                        }
                        MomentsSwitch("关联动态排除自动互动", onlyManual, description = "对所有关注好友生效") { onlyManual = it }
                    } else {
                        MomentsSection("默认方式", style = SettingsGroupStyle.Grouped) {
                            MomentsSwitch("通知栏提醒", notifyBar) { notifyBar = it }
                            MomentsSwitch("响铃", play) { play = it }
                            MomentsSwitch("振动", vibrate) { vibrate = it }
                        }
                        MomentsSwitch("显示动态或评论正文", preview, description = "对所有通知栏提醒生效") { preview = it }
                        channelControls(context, "", Policy(events, notifyBar, play, vibrate, begin, finish))
                    }
                }
            }, dismissButton = { TextButton(onDismiss) { Text("取消") } }, confirmButton = {
                Button(onClick = {
                    if (!MomentsInteractionRules.validRange(begin, finish)) {
                        showToast("请输入完整有效的提醒时段"); return@Button
                    }
                    if (editingAccount != WeApi.selfWxId || editingAccount.isBlank()) {
                        showToast("请登录后重新打开设置"); return@Button
                    }
                    val previous = targets.toSet()
                    gen.incrementAndGet()
                    updateFollow(editingAccount, selected)
                    postTypes = types
                    targets = selected; kinds = events; bar = notifyBar; manualOnly = onlyManual; overrides = JSONObject(localOverrides).apply { keys().asSequence().toList().filter { it !in selected }.forEach { remove(it) } }.toString(); sound = play; vibration = vibrate; from = begin; until = finish; showText = preview
                    gen.incrementAndGet()
                    cleanChannels(editingAccount, previous)
                    showToast("已保存"); onDismiss()
                }) { Text("保存") }
            })
        }
    }
}
