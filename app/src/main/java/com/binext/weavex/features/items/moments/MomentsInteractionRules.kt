package com.binext.weavex.features.items.moments

import com.binext.weavex.features.api.net.models.protobuf.TimelineObjectProto
import com.binext.weavex.preferences.WePrefs
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/** 空筛选条件保持现有点赞行为，屏蔽词优先。 */
internal data class MomentsInteractionRules(
    val blocked: String, val allowed: String, val types: Set<String>,
    val start: String, val end: String, val ageHours: Int, val dailyLimit: Int
) {
    private fun words(s: String) = s.split(Regex("[\\r\\n,，;；]+"))
        .map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.distinct()
    val needsProto get() = blocked.isNotBlank() || allowed.isNotBlank() || types.isNotEmpty() || ageHours > 0

    fun skip(proto: TimelineObjectProto?, like: Boolean, now: LocalTime, seconds: Long): String? {
        if (start.isNotBlank() || end.isNotBlank()) {
            val a = parseTime(start) ?: return "生效时段无效"
            val b = parseTime(end) ?: return "生效时段无效"
            if (!(if (a == b) true else if (a < b) now >= a && now < b else now >= a || now < b))
                return "不在生效时段"
        }
        if (ageHours > 0) {
            val created = proto?.createTime?.toLong() ?: 0
            if (created <= 0 || created > seconds) return "发布时间未知"
            if (seconds - created > ageHours * 3600L) return "超过有效期"
        }
        MomentContentFilter.mismatch(proto?.contentObj?.type, types, proto?.contentObj?.description)?.let { return it }
        val block = words(blocked)
        val allow = if (like) words(allowed) else emptyList()
        if (block.isNotEmpty() || allow.isNotEmpty()) {
            if (proto == null) return "正文解析失败"
            val text = listOfNotNull(proto.contentDesc, proto.contentObj?.title).joinToString("\n").lowercase(Locale.ROOT)
            if (block.any { it in text }) return "命中屏蔽关键词"
            if (allow.isNotEmpty() && allow.none { it in text }) return "未命中点赞关键词"
        }
        return null
    }

    companion object {
        val typeOptions = MomentContentFilter.entries
        private fun parseTime(v: String): LocalTime? = runCatching {
            if (!Regex("[0-2]\\d:[0-5]\\d").matches(v)) return null
            LocalTime.parse(v)
        }.getOrNull()
        fun validRange(a: String, b: String) =
            (a.isBlank() && b.isBlank()) || (parseTime(a) != null && parseTime(b) != null)
    }
}

/** 当前账号当日预算与展示日志分别持久化；清记录不清预算。 */
internal object MomentsInteractionLedger {
    private fun key(account: String) = "moments_interaction_records_$account"
    private fun counter(account: String, action: String) = "moments_${action}_daily_$account"

    private fun likeKey(account: String) = "moments_like_claims_$account"
    @Synchronized
    fun likeState(account: String, snsId: Long): String? = runCatching {
        JSONObject(WePrefs.getStringOrDef(likeKey(account), "{}")).optJSONObject(snsId.toString())?.optString("state")
    }.getOrElse { "unknown" }

    @Synchronized
    fun likePending(account: String, snsId: Long): Boolean = runCatching {
        val entry = JSONObject(WePrefs.getStringOrDef(likeKey(account), "{}")).optJSONObject(snsId.toString())
        entry != null && entry.optString("state") == "pending" && System.currentTimeMillis() - entry.optLong("time") in 0L..20000L
    }.getOrDefault(false)

    @Synchronized
    fun setLikeState(account: String, snsId: Long, state: String, onlyNew: Boolean = false): Boolean = runCatching {
        val key = likeKey(account)
        val map = JSONObject(WePrefs.getStringOrDef(key, "{}"))
        val id = snsId.toString()
        if (onlyNew && map.has(id)) return false
        // 容量满时保守停止提交，清展示日志不影响去重。
        if (!map.has(id) && map.length() >= 10000) return false
        map.put(id, JSONObject().put("state", state).put("time", System.currentTimeMillis()))
        val encoded = map.toString()
        WePrefs.putString(key, encoded)
        WePrefs.getString(key) == encoded
    }.getOrDefault(false)

    @Synchronized
    fun removeLikeState(account: String, snsId: Long) {
        runCatching {
            val key = likeKey(account)
            val map = JSONObject(WePrefs.getStringOrDef(key, "{}"))
            map.remove(snsId.toString())
            WePrefs.putString(key, map.toString())
        }
    }

    @Synchronized
    fun reserve(account: String, owner: String, limit: Int, action: String = "like"): String? = runCatching {
        val k = counter(account, action)
        val date = LocalDate.now().toString()
        val old = JSONObject(WePrefs.getStringOrDef(k, "{}"))
        val counts = if (old.optString("date") == date) old.getJSONObject("counts") else JSONObject()
        val n = counts.optInt(owner)
        if (limit > 0 && n >= limit) return null
        counts.put(owner, n + 1)
        val encoded = JSONObject().put("date", date).put("counts", counts).toString()
        WePrefs.putString(k, encoded)
        if (WePrefs.getString(k) == encoded) date else null
    }.getOrNull()

    @Synchronized
    fun release(account: String, owner: String, date: String, action: String = "like") {
        runCatching {
            val k = counter(account, action)
            val old = JSONObject(WePrefs.getStringOrDef(k, "{}"))
            if (old.optString("date") != date) return
            val counts = old.getJSONObject("counts")
            val n = counts.optInt(owner)
            if (n <= 1) counts.remove(owner) else counts.put(owner, n - 1)
            WePrefs.putString(k, old.toString())
        }
    }

    /** 先落盘再发送；不允许日志清空、重启或超时造成重复评论。只清理已落在启用水位前的 ID。 */
    @Synchronized
    fun claimComment(account: String, snsId: Long, created: Long, watermark: Long): Boolean = runCatching {
        val k = "moments_comment_claims_$account"
        val old = JSONObject(WePrefs.getStringOrDef(k, "{}"))
        val id = snsId.toString()
        if (old.has(id)) return false
        val keys = old.keys().asSequence().toList()
        keys.filter { old.optLong(it, Long.MAX_VALUE) <= watermark }.forEach { old.remove(it) }
        if (old.length() >= 10000) return false
        old.put(id, created)
        val encoded = old.toString()
        WePrefs.putString(k, encoded)
        WePrefs.getString(k) == encoded
    }.getOrDefault(false)

    @Synchronized
    fun hasCommentClaim(account: String, snsId: Long): Boolean = runCatching {
        JSONObject(WePrefs.getStringOrDef("moments_comment_claims_$account", "{}")).has(snsId.toString())
    }.getOrDefault(true)

    @Synchronized
    fun record(account: String, id: String, owner: String, action: String, status: String, reason: String, snsId: Long? = null, summary: String = "", request: String? = null, time: Long = System.currentTimeMillis()) {
        if (account.isBlank()) return
        runCatching {
            val arr = JSONArray(WePrefs.getStringOrDef(key(account), "[]"))
            if (status == "跳过") for (i in 0 until arr.length()) {
                val r = arr.getJSONObject(i)
                if (r.optString("id") == id && r.optString("action") == action &&
                    r.optString("status") == status && r.optString("reason") == reason) return
            }
            // 回读只更新同一动态同一动作的待确认记录，已被清空的记录不能重新出现。
            val confirmation = MomentsHistoryFilter.confirmed(status)
            val pendingIndex = if (!confirmation) -1 else (0 until arr.length()).firstOrNull { i ->
                val r = arr.getJSONObject(i)
                r.optString("id") == id && r.optString("owner") == owner && r.optString("action") == action &&
                    r.optString("status") in setOf("已提交", "结果未知")
            } ?: return
            val detail = if (confirmation) {
                val before = arr.getJSONObject(pendingIndex)
                if (before.optString("status") == "结果未知") reason
                else before.optString("reason").replaceFirst("${action}请求已提交", reason)
            } else reason
            val out = if (confirmation) {
                arr.getJSONObject(pendingIndex).put("status", status).put("reason", detail)
                arr
            } else {
                val entry = JSONObject().put("time", time)
                    .apply { if (!request.isNullOrBlank()) put("request", request) }
                    .put("id", id).put("snsId", snsId?.toString().orEmpty()).put("owner", owner)
                    .put("action", action).put("status", status).put("reason", detail).put("summary", summary.take(120))
                JSONArray().put(entry).also { result ->
                    for (i in 0 until minOf(arr.length(), 299)) result.put(arr.get(i))
                }
            }
            WePrefs.putString(key(account), out.toString())
            MomentsDiscoveryDelay.changed()
            snsId?.let { MomentsDiscoveryDelay.trace(account, it, action, status) }
        }
    }

    /** 只原位更新匹配的请求，清空后到达的回执不能重建记录。网络异常保留本地回读机会。 */
    @Synchronized
    fun receipt(account: String, request: String, type: Int, code: Int) {
        if (account.isBlank() || request.isBlank()) return
        runCatching {
            val arr = JSONArray(WePrefs.getStringOrDef(key(account), "[]"))
            val row = (0 until arr.length()).map { arr.getJSONObject(it) }
                .singleOrNull { it.optString("request") == request } ?: return
            val old = row.optString("status")
            if (old !in setOf("已提交", "结果未知", "观察到新点赞", "观察到新评论")) return
            val accepted = type == 0 && code == 0
            val rejected = type == 4 && code != 0
            if (!accepted && !rejected && MomentsHistoryFilter.confirmed(old)) return
            val status = when {
                accepted -> "服务端已确认"
                rejected -> "失败"
                else -> "结果未知"
            }
            val detail = when {
                accepted -> "微信返回成功"
                rejected -> "微信返回失败（$type / $code）"
                else -> "未确认网络结果（$type / $code）"
            }
            val previous = row.optString("reason")
            val marker = when (old) {
                "观察到新评论" -> "本人同文评论已入库"
                "观察到新点赞" -> "本人点赞已入库"
                else -> row.optString("action") + "请求已提交"
            }
            row.put("status", status).put("reason", if (marker in previous) previous.replaceFirst(marker, detail) else detail)
            row.remove("request")
            WePrefs.putString(key(account), arr.toString())
            MomentsDiscoveryDelay.changed()
            row.optString("snsId").toLongOrNull()?.let {
                MomentsDiscoveryDelay.trace(account, it, row.optString("action"), "回执 $status")
            }
        }
    }

    @Synchronized
    fun records(account: String): List<MomentsHistoryRow> = runCatching {
        val arr = JSONArray(WePrefs.getStringOrDef(key(account), "[]"))
        val rows = mutableListOf<MomentsHistoryRow>()
        // 旧版同一次提交和回读是两行。只合并同一好友同一动态近期的对应操作。
        val confirmations = mutableMapOf<Triple<String, String, String>, Int>()
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            val owner = r.optString("owner")
            val row = MomentsHistoryRow(r.optLong("time"), owner, owner, r.optString("action"), r.optString("status"),
                r.optString("reason"), r.optString("snsId").ifBlank { r.optString("id") }, r.optString("summary"),
                snapshots = listOf(r.toString()))
            val key = Triple(owner, row.rawId, row.action)
            if (row.status == "已提交" && row.rawId.isNotEmpty()) {
                val index = confirmations.remove(key)
                if (index != null && rows[index].time - row.time in 0L..300000L) {
                    val old = rows[index]
                    rows[index] = old.copy(snapshots = old.snapshots + row.snapshots,
                        reason = if (row.action == "评论") row.reason.replace("评论请求已提交", old.reason) else old.reason)
                    continue
                }
            }
            if (MomentsHistoryFilter.confirmed(row.status)) confirmations[key] = rows.size
            rows.add(row)
        }
        (rows + MomentsDiscoveryDelay.rows(account)).sortedByDescending { it.time }
    }.getOrDefault(emptyList())

    @Synchronized
    fun clear(account: String, selected: List<String>): Boolean {
        val (pending, saved) = selected.partition { it.startsWith("waiting:") }
        if (saved.isNotEmpty() && !removeHistorySnapshots(key(account), saved)) return false
        MomentsDiscoveryDelay.hide(pending)
        return true
    }
}

// 调用方持有各自记录写入锁。重新读取以保留确认框打开后新增或已更新的记录。
internal fun removeHistorySnapshots(key: String, selected: List<String>): Boolean = runCatching {
    val counts = selected.groupingBy { it }.eachCount().toMutableMap()
    val old = JSONArray(WePrefs.getStringOrDef(key, "[]"))
    val keep = JSONArray()
    for (i in 0 until old.length()) {
        val value = old.get(i)
        val id = value.toString()
        val n = counts[id] ?: 0
        if (n > 0) counts[id] = n - 1 else keep.put(value)
    }
    val encoded = keep.toString()
    WePrefs.putString(key, encoded)
    WePrefs.getString(key) == encoded
}.getOrDefault(false)
