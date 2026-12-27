package com.binext.weavex.features.items.chat

import com.binext.weavex.ui.content.AppearanceSettingsListItem
import com.binext.weavex.ui.content.AppearanceSettingsColumn
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.AppearanceSettingsSegments
import com.binext.weavex.ui.content.ContactsSelector
import com.binext.weavex.ui.content.GlobalImageLoader
import com.binext.weavex.ui.content.LocalMediaPreviewDialog
import com.binext.weavex.ui.content.LocalPreviewMedia
import com.binext.weavex.features.api.core.models.IWeContact
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import coil3.compose.AsyncImage
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Edit
import com.composables.icons.materialsymbols.outlined.Delete
import com.composables.icons.materialsymbols.outlined.Arrow_upward
import com.composables.icons.materialsymbols.outlined.Arrow_downward
import com.composables.icons.materialsymbols.outlined.Chevron_right
import com.composables.icons.materialsymbols.outlined.Chevron_left
import com.composables.icons.materialsymbols.outlined.Broken_image
import com.composables.icons.materialsymbols.outlined.Play_arrow
import com.composables.icons.materialsymbols.outlined.Graphic_eq
import com.composables.icons.materialsymbols.outlined.Description
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.Instant
import java.util.UUID
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import com.binext.weavex.ui.content.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.binext.weavex.activity.TransparentActivity
import com.binext.weavex.features.api.core.WeDatabaseApi
import com.binext.weavex.features.api.core.WeMessageApi
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.utils.HostInfo
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.DefaultColumn
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.showToast
import com.binext.weavex.utils.fs.KnownPaths
import com.binext.weavex.utils.fs.createDirsSafe
import com.binext.weavex.utils.strings.isGroupChatWxId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import android.util.AtomicFile
import java.io.File
import com.binext.weavex.ui.content.CompactTimePickerDialog
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CancellationException
import kotlin.io.path.absolutePathString
import kotlin.io.path.div

@Feature(
    name = "定时发送消息",
    categories = ["聊天"],
    description = "向选定的好友或群聊定时发送多个消息段，支持每天、每周、每月和指定日期"
)
object ScheduledMessage : ClickableFeature() {

    private const val TAG = "ScheduledMessage"

    private const val ALARM_ACTION = "com.binext.weavex.SCHEDULED_MESSAGE"
    private const val EXTRA_SCHEDULE_ID = "schedule_id"
    private const val EXTRA_SLOT = "schedule_slot"

    /** 异常退出后遗留的无引用附件，保留 24 小时作为兜底扫描的宽限期。 */
    private const val ORPHAN_MEDIA_GRACE_MS = 24L * 60 * 60 * 1000

    /**
     * 定时任务附件目录。放在 moduleData 而不是 moduleCache：系统"清除缓存"会整目录删掉
     * cache/WeaveX，任务素材必须活到触发时刻。
     */
    private val mediaDir by lazy { (KnownPaths.moduleData / "scheduled_media").createDirsSafe() }

    @Serializable
    data class MessageSegment(
        val type: MessageType,
        val content: String = "",
        val filePath: String = "",
        val duration: Int = 0,
        /** 挑选时的原始文件名；落盘名带 uuid 前缀，展示和发送都该用它。 */
        val displayName: String = "",
        /** 落盘后实测字节数，用于任务界面的体积提示。 */
        val sizeBytes: Long = 0L
    ) : java.io.Serializable

    /** 挑选完成的附件：落盘路径、原始文件名与体积。 */
    data class PickedFile(val path: String, val displayName: String, val sizeBytes: Long)

    @Serializable
    data class Recipient(val wxId: String, val name: String)

    @Serializable
    data class RecipientResult(val wxId: String, val name: String, val accepted: Int, val total: Int)

    enum class SchedulePeriod(val title: String) {
        DAILY("每天"), WEEKLY("每周"), MONTHLY("每月"), DATES("指定日期"),
    }

    @Serializable
    data class ScheduleConfig(
        val id: String,
        val recipients: List<Recipient>,
        val hour: Int = 9,
        val minute: Int = 0,
        val period: SchedulePeriod = SchedulePeriod.DAILY,
        /** ISO 星期：周一=1，周日=7。 */
        val weekdays: Set<Int> = emptySet(),
        val monthDays: Set<Int> = emptySet(),
        val lastDay: Boolean = false,
        /** ISO yyyy-MM-dd，支持跨月跨年。 */
        val dates: Set<String> = emptySet(),
        val enabled: Boolean = true,
        val nextSendTime: Long = 0,
        val lastRun: Long = 0,
        val lastResult: String = "",
        val lastRecipientResults: List<RecipientResult> = emptyList(),
        val segments: List<MessageSegment> = emptyList(),
    )

    enum class MessageType(val description: String) {
        TEXT("文本"),
        IMAGE("图片"),
        VOICE("语音"),
        VIDEO("视频"),
        FILE("文件"),
        LINK("链接")
    }

    private val scheduleLock = Any()
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val storage by lazy { AtomicFile(File(HostInfo.application.filesDir, "weavex_scheduled_messages_v3.json")) }
    private var storageLoadFailed = false
    private val scheduleState by lazy { MutableStateFlow(loadSchedules()) }
    private val schedules: List<ScheduleConfig> get() = scheduleState.value

    private fun loadSchedules(): List<ScheduleConfig> = try {
        val decoded = json.decodeFromString<List<ScheduleConfig>>(storage.readFully().decodeToString())
        storageLoadFailed = false
        decoded
    } catch (e: java.io.FileNotFoundException) {
        if (storage.baseFile.exists() || File(storage.baseFile.path + ".bak").exists()) {
            storageLoadFailed = true
            WeLogger.e(TAG, "定时任务文件不可读取", e)
        } else storageLoadFailed = false
        emptyList()
    } catch (e: Exception) {
        storageLoadFailed = true
        WeLogger.e(TAG, "定时任务文件读取失败，禁止覆盖", e)
        emptyList()
    }

    private fun storeSchedules(next: List<ScheduleConfig>): Boolean {
        if (storageLoadFailed) return false
        if (next == schedules) return true
        var stream: java.io.FileOutputStream? = null
        return try {
            val bytes = json.encodeToString(next).encodeToByteArray()
            check(json.decodeFromString<List<ScheduleConfig>>(bytes.decodeToString()) == next)
            val output = storage.startWrite()
            stream = output
            output.write(bytes)
            output.fd.sync()
            storage.finishWrite(output)
            stream = null
            check(json.decodeFromString<List<ScheduleConfig>>(storage.readFully().decodeToString()) == next)
            scheduleState.value = next
            true
        } catch (e: Exception) {
            stream?.let { storage.failWrite(it) }
            WeLogger.e(TAG, "定时任务持久化失败", e)
            false
        }
    }
    private val activeAlarms = ConcurrentHashMap<String, PendingIntent>()
    private val timerJobs = ConcurrentHashMap<String, Job>()


    private lateinit var alarmReceiver: BroadcastReceiver

    override fun onEnable() {
        alarmReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val scheduleId = intent?.getStringExtra(EXTRA_SCHEDULE_ID) ?: return
                val slot = intent.getLongExtra(EXTRA_SLOT, 0)
                if (slot <= 0) return
                val pending = goAsync()
                val released = java.util.concurrent.atomic.AtomicBoolean(false)
                fun release() { if (released.compareAndSet(false, true)) pending.finish() }
                CoroutineScope(Dispatchers.IO).launch {
                    try { handleScheduleTrigger(scheduleId, slot, "alarm", ::release) }
                    finally { release() }
                }
            }
        }

        runCatching {
            val filter = IntentFilter(ALARM_ACTION).apply { addDataScheme("weavex-schedule") }
            // Android 13+ 必须声明接收器导出标志，否则注册抛 SecurityException
            ContextCompat.registerReceiver(
                HostInfo.application,
                alarmReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }.onFailure {
            WeLogger.e(TAG, "failed to register alarm receiver", it)
        }

        runCatching {
            synchronized(scheduleLock) {
                scheduleState.value = loadSchedules()
                if (storageLoadFailed) return@synchronized
                WeLogger.i(TAG, "定时任务存储读取 count=${schedules.size}")
                if (schedules.any { it.lastResult == "执行中" }) {
                    if (!storeSchedules(schedules.map {
                        if (it.lastResult == "执行中") it.copy(lastResult = "上次执行中断，未自动重发") else it
                    })) return@synchronized
                }
                schedules.filter { it.enabled }.forEach { schedule ->
                    scheduleAlarm(schedule, allowCatchUp = true)
                }
            }
        }.onFailure {
            WeLogger.e(TAG, "failed to schedule alarms", it)
        }
    }

    override fun onDisable() {
        activeAlarms.values.forEach { it.cancel() }
        activeAlarms.clear()
        timerJobs.values.forEach { it.cancel() }
        timerJobs.clear()
        runCatching {
            HostInfo.application.unregisterReceiver(alarmReceiver)
        }.onFailure {
            WeLogger.e(TAG, "failed to unregister alarm receiver", it)
        }
    }

    private const val CATCH_UP_WINDOW_MS = 15 * 60 * 1000L

    /** 自然日历计算，而不是简单加 24h；月末规则与固定日期重合时仅返回一次。 */
    private fun nextOccurrence(schedule: ScheduleConfig, after: Long = System.currentTimeMillis()): Long =
        ScheduledMessageCalendar.next(
            after, schedule.hour, schedule.minute, schedule.period.name,
            schedule.weekdays, schedule.monthDays, schedule.lastDay, schedule.dates,
        )

    private fun scheduleAlarm(schedule: ScheduleConfig, allowCatchUp: Boolean = false): Unit = synchronized(scheduleLock) {
        if (!isActive || !schedule.enabled || schedules.none { it == schedule }) return@synchronized
        val now = System.currentTimeMillis()
        // 只对已经持久化、未领取且刚错过的时刻补发；新建/重新启用不补发历史任务。
        val previous = schedule.nextSendTime
        if (allowCatchUp && previous > schedule.lastRun && now - previous >= CATCH_UP_WINDOW_MS) {
            val next = nextOccurrence(schedule, now)
            val skipped = schedule.copy(lastRun = previous, nextSendTime = next.coerceAtLeast(0),
                enabled = next > 0, lastResult = "已跳过错过的发送时刻")
            WeLogger.i(TAG, "定时任务 ${schedule.id} startup skipped slot=$previous lateMs=${now - previous}")
            if (updateSchedule(skipped, expected = schedule)) {
                if (skipped.enabled) scheduleAlarm(skipped, allowCatchUp = true) else cancelAlarm(skipped)
            }
            return@synchronized
        }
        val slot = if (allowCatchUp && previous > schedule.lastRun &&
            previous > 0L && now - previous < CATCH_UP_WINDOW_MS) previous
        else nextOccurrence(schedule, maxOf(now, schedule.lastRun))
        if (slot <= 0) {
            if (updateSchedule(schedule.copy(enabled = false, nextSendTime = 0), expected = schedule)) cancelAlarm(schedule)
            return@synchronized
        }
        val scheduled = schedule.copy(nextSendTime = slot)
        if (!updateSchedule(scheduled, expected = schedule)) return@synchronized
        val triggerTime = maxOf(slot, now + 200L)

        val context = HostInfo.application
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(ALARM_ACTION).apply {
            setPackage(context.packageName)
            data = Uri.parse("weavex-schedule://task/${schedule.id}")
            putExtra(EXTRA_SCHEDULE_ID, schedule.id)
            putExtra(EXTRA_SLOT, slot)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        timerJobs.remove(schedule.id)?.cancel()
        timerJobs[schedule.id] = CoroutineScope(Dispatchers.IO).launch {
            delay(maxOf(0L, triggerTime - System.currentTimeMillis()))
            handleScheduleTrigger(schedule.id, slot, "timer")
        }
        runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()) {
                WeLogger.i(TAG, "定时任务 ${schedule.id} alarm=exact slot=$slot trigger=$triggerTime")
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
            } else {
                WeLogger.i(TAG, "定时任务 ${schedule.id} alarm=inexact slot=$slot trigger=$triggerTime")
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
            }
            activeAlarms[schedule.id] = pendingIntent
        }.onFailure {
            WeLogger.e(TAG, "定时任务闹钟设置失败", it)
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
                activeAlarms[schedule.id] = pendingIntent
            }.onFailure { error -> WeLogger.e(TAG, "定时任务备用闹钟设置失败", error) }
        }
        Unit
    }

    private suspend fun handleScheduleTrigger(scheduleId: String, slot: Long, source: String, onClaimed: () -> Unit = {}) {
        WeLogger.i(TAG, "定时任务 $scheduleId trigger=$source slot=$slot lateMs=${System.currentTimeMillis() - slot}")
        // 双触发源在同一锁内领取同一个自然时刻，并在任何消息发送之前落库。
        // 即使进程随后退出，也不会把已领取的任务整批重复发送。
        val claimed = synchronized(scheduleLock) {
            val current = schedules.find { it.id == scheduleId }
            if (current == null || !isActive || !current.enabled || current.nextSendTime != slot || slot <= current.lastRun) {
                // 同一自然时刻已领取是双源调度的正常去重，不必输出重复日志。
                if (current == null || (isActive && current.enabled && slot > current.lastRun)) {
                    WeLogger.i(TAG, "定时任务 $scheduleId ignored active=$isActive enabled=${current?.enabled} expected=${current?.nextSendTime} lastRun=${current?.lastRun}")
                }
                return
            }
            val now = System.currentTimeMillis()
            if (now < slot - 1000L) {
                WeLogger.i(TAG, "定时任务 $scheduleId ignored early")
                return
            }
            val next = nextOccurrence(current, maxOf(now, slot))
            if (now - slot >= CATCH_UP_WINDOW_MS) {
                WeLogger.i(TAG, "定时任务 $scheduleId skipped lateMs=${now - slot}")
                val skipped = current.copy(nextSendTime = next.coerceAtLeast(0), enabled = next > 0,
                    lastRun = slot, lastResult = "已跳过错过的发送时刻")
                if (updateSchedule(skipped, expected = current) && skipped.enabled) scheduleAlarm(skipped, allowCatchUp = true)
                return
            }
            val running = current.copy(
                nextSendTime = next.coerceAtLeast(0),
                enabled = next > 0,
                lastRun = slot,
                lastResult = "执行中",
                lastRecipientResults = emptyList(),
            )
            if (!updateSchedule(running, expected = current)) {
                WeLogger.e(TAG, "定时任务 $scheduleId claim persistence failed; not sending")
                return
            }
            WeLogger.i(TAG, "定时任务 $scheduleId claimed source=$source")
            current to running
        }

        onClaimed()
        val (schedule, running) = claimed
        val results = mutableListOf<RecipientResult>()
        var complete = 0
        var partial = 0
        var failed = 0
        var missing = 0
        for (recipient in schedule.recipients.distinctBy { it.wxId }) {
            var delivered = 0
            for (segment in schedule.segments) {
                // 停用、编辑、删除或关闭总开关后，不继续发送剩余消息段。
                if (!isActive || schedules.find { it.id == scheduleId } != running) break
                // 附件可能在等待期间被清理或手动删除，先判定再发送，别让异常吞掉具体原因。
                if (segment.requiresFile() && !File(segment.filePath).isFile) {
                    WeLogger.w(TAG, "定时任务附件缺失 name=${segment.displayLabel()}")
                    missing++
                    continue
                }
                val ok = try {
                    sendSegment(recipient.wxId, segment)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    WeLogger.e(TAG, "定时发送段失败", e)
                    false
                }
                if (ok) delivered++
                delay(500)
            }
            when {
                delivered == schedule.segments.size && delivered > 0 -> complete++
                delivered > 0 -> partial++
                else -> failed++
            }
            results += RecipientResult(recipient.wxId, recipient.name, delivered, schedule.segments.size)
            WeLogger.i(TAG, "定时任务 ${schedule.id} 对象发送接口结果：$delivered/${schedule.segments.size}")
        }
        // 发送接口成功不等于服务端送达。记录实际接口结果，不自动重试失败消息。
        synchronized(scheduleLock) {
            val resultText = buildString {
                append("成功 $complete · 部分成功 $partial · 失败 $failed")
                if (missing > 0) append(" · 附件缺失 $missing")
            }
            val finished = running.copy(lastResult = resultText, lastRecipientResults = results)
            if (updateSchedule(finished, expected = running)) {
                if (finished.enabled) scheduleAlarm(finished, allowCatchUp = true)
                else cancelAlarm(finished)
            }
        }
    }

    private fun sendSegment(talker: String, segment: MessageSegment): Boolean = when (segment.type) {
        MessageType.TEXT, MessageType.LINK -> WeMessageApi.sendText(talker, segment.content)
        MessageType.IMAGE -> WeMessageApi.sendImage(talker, segment.filePath)
        MessageType.VOICE -> WeMessageApi.sendVoice(talker, segment.filePath, segment.duration)
        MessageType.VIDEO -> WeMessageApi.sendVideo(talker, segment.filePath)
        // 落盘名带 uuid 前缀，发送文件名必须用原始名，否则对方收到 sched_xxx_ 开头的文件。
        MessageType.FILE -> WeMessageApi.sendFile(talker, segment.filePath, segment.displayLabel())
    }

    private fun cancelAlarm(schedule: ScheduleConfig) {
        timerJobs.remove(schedule.id)?.cancel()
        val pi = activeAlarms.remove(schedule.id) ?: return
        pi.cancel()
        runCatching {
            val am = HostInfo.application.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(pi)
        }.onFailure { WeLogger.w(TAG, "cancel alarm failed for ${schedule.id}", it) }
    }

    private fun addSchedule(schedule: ScheduleConfig) = synchronized(scheduleLock) {
        val prepared = prepareSchedule(schedule)
        if (!storeSchedules(schedules + prepared)) return@synchronized false
        if (prepared.enabled) scheduleAlarm(prepared, allowCatchUp = true)
        true
    }

    private fun prepareSchedule(schedule: ScheduleConfig): ScheduleConfig =
        schedule.copy(nextSendTime = if (schedule.enabled) nextOccurrence(schedule, maxOf(System.currentTimeMillis(), schedule.lastRun)).coerceAtLeast(0) else 0)


    private fun updateSchedule(schedule: ScheduleConfig, expected: ScheduleConfig? = null): Boolean =
        synchronized(scheduleLock) {
            val current = schedules.firstOrNull { it.id == schedule.id } ?: return@synchronized false
            if (expected != null && current != expected) return@synchronized false
            storeSchedules(schedules.map { if (it.id == schedule.id) schedule else it })
        }

    private fun replaceSchedule(schedule: ScheduleConfig) = synchronized(scheduleLock) {
        val current = schedules.firstOrNull { it.id == schedule.id } ?: return@synchronized false
        val updated = prepareSchedule(schedule.copy(nextSendTime = 0, lastRun = maxOf(schedule.lastRun, current.lastRun),
            lastResult = current.lastResult, lastRecipientResults = current.lastRecipientResults))
        if (!updateSchedule(updated, expected = current)) return@synchronized false
        cancelAlarm(updated)
        if (updated.enabled) scheduleAlarm(updated, allowCatchUp = true)
        // 编辑时被替换掉的附件已经没有任何任务引用，保存成功后立刻释放。
        releaseMedia(current.segments.map { it.filePath } - updated.segments.map { it.filePath }.toSet())
        true
    }

    private fun deleteSchedule(schedule: ScheduleConfig) = synchronized(scheduleLock) {
        if (!storeSchedules(schedules.filter { it.id != schedule.id })) return@synchronized false
        cancelAlarm(schedule)
        // 任务已删除，它独占的附件立刻释放，不必等兜底扫描的宽限期。
        releaseMedia(schedule.segments.map { it.filePath })
        true
    }

    private fun mediaPaths(segments: List<MessageSegment>): Set<String> =
        segments.mapNotNull { it.filePath.takeIf(String::isNotBlank) }.toSet()

    // All draft registrations, ownership changes and reference checks use the same lock as
    // schedule persistence. Different task editors may be open at the same time.
    private val activeDrafts = mutableSetOf<DraftAttachmentSession>()

    private class DraftAttachmentSession(initial: List<MessageSegment>) {
        private val created = mutableSetOf<String>()
        private var mainPaths = mediaPaths(initial)
        private var pendingPaths = emptySet<String>()
        private var child: Any? = null
        private var closed = false

        fun open(): Unit = synchronized(scheduleLock) {
            if (!closed) activeDrafts.add(this)
        }

        fun references(): Set<String> = mainPaths + pendingPaths

        fun startChild(token: Any, initial: List<PickedFile>): Unit = synchronized(scheduleLock) {
            if (!closed) {
                child = token
                pendingPaths = initial.map { it.path }.toSet()
                sweepUnusedLocked()
            }
        }

        /** Called only for files newly copied by the picker, never for a persisted attachment. */
        fun acceptPicked(token: Any, files: List<PickedFile>, stillCurrent: Boolean): Boolean {
            val paths = files.map { it.path }.toSet()
            val accepted = synchronized(scheduleLock) {
                if (closed || child !== token || !stillCurrent) false
                else {
                    created.addAll(paths)
                    pendingPaths = paths
                    sweepUnusedLocked()
                    true
                }
            }
            // The picker can return after the user changed type, selected again or exited.
            if (!accepted) releaseMedia(paths)
            return accepted
        }

        fun clearPending(token: Any): Unit = synchronized(scheduleLock) {
            if (!closed && child === token) {
                pendingPaths = emptySet()
                sweepUnusedLocked()
            }
        }

        fun endChild(token: Any): Unit = synchronized(scheduleLock) {
            if (!closed && child === token) {
                child = null
                pendingPaths = emptySet()
                sweepUnusedLocked()
            }
        }

        fun updateMain(segments: List<MessageSegment>): Unit = synchronized(scheduleLock) {
            if (!closed) {
                mainPaths = mediaPaths(segments)
                sweepUnusedLocked()
            }
        }

        private fun sweepUnusedLocked() {
            val unused = created - references()
            created.removeAll(unused)
            releaseMedia(unused)
        }

        fun close(): Unit = synchronized(scheduleLock) {
            if (closed) return@synchronized
            closed = true
            activeDrafts.remove(this)
            child = null
            mainPaths = emptySet()
            pendingPaths = emptySet()
            // A successful save is already persisted before disposal; shared/saved files are
            // retained by the final reference check. A failed save keeps this editor alive.
            val unused = created.toSet()
            created.clear()
            releaseMedia(unused)
        }
    }

    /**
     * Read the durable reference set too: if a previous atomic write failed during verification,
     * memory alone may not reflect what is actually on disk. If persistence is unreadable,
     * refuse cleanup rather than guessing which attachments belong to tasks.
     */
    private fun persistedMediaPathsOrNull(): Set<String>? {
        return try {
            json.decodeFromString<List<ScheduleConfig>>(storage.readFully().decodeToString())
                .flatMap { it.segments }.let(::mediaPaths)
        } catch (_: java.io.FileNotFoundException) {
            if (storage.baseFile.exists() || File(storage.baseFile.path + ".bak").exists() ||
                File(storage.baseFile.path + ".new").exists()) null
            else emptySet()
        } catch (e: Exception) {
            WeLogger.w(TAG, "无法核对附件持久化引用，暂停附件清理", e)
            null
        }
    }

    /** Both immediate release and orphan scanning use this final guarded deletion path. */
    private fun deleteUnreferencedMedia(candidates: Set<String>, olderThan: Long? = null) {
        if (candidates.isEmpty()) return
        synchronized(scheduleLock) {
            val referenced = schedules.flatMap { it.segments }.let(::mediaPaths).toMutableSet()
            if (storageLoadFailed) return@synchronized
            referenced.addAll(persistedMediaPathsOrNull() ?: return@synchronized)
            activeDrafts.forEach { referenced.addAll(it.references()) }
            val normalizedReferences = referenced.mapNotNull { path ->
                runCatching { File(path).toPath().toAbsolutePath().normalize() }.getOrNull()
            }.toSet()
            val root = mediaDir.toAbsolutePath().normalize()
            for (candidate in candidates) {
                runCatching {
                    val path = File(candidate).toPath().toAbsolutePath().normalize()
                    if (path.parent != root || !path.fileName.toString().startsWith("sched_")) return@runCatching
                    if (path in normalizedReferences || Files.isSymbolicLink(path) || !Files.isRegularFile(path)) return@runCatching
                    if (olderThan != null && Files.getLastModifiedTime(path).toMillis() >= olderThan) return@runCatching
                    if (Files.deleteIfExists(path)) WeLogger.i(TAG, "已释放附件 ${path.fileName}")
                }.onFailure { WeLogger.w(TAG, "释放定时任务附件失败", it) }
            }
        }
    }

    private fun releaseMedia(paths: Collection<String>) {
        val candidates = paths.filter { it.isNotBlank() }.toSet()
        if (candidates.isEmpty()) return
        CoroutineScope(Dispatchers.IO).launch { deleteUnreferencedMedia(candidates) }
    }

    private fun MessageSegment.requiresFile(): Boolean =
        type != MessageType.TEXT && type != MessageType.LINK && filePath.isNotBlank()

    /** 段标题：文本取正文，其余取挑选时的原始文件名。 */
    private fun MessageSegment.displayLabel(): String = when (type) {
        MessageType.TEXT -> content.take(40).ifBlank { "空文本" }
        MessageType.LINK -> content.take(40)
        else -> displayName.ifBlank { filePath.substringAfterLast('/') }.ifBlank { type.description }
    }

    /** 段副标题：体积（语音追加时长），没有可显示的内容时返回空串。 */
    private fun MessageSegment.metaLabel(): String {
        val size = formatBytes(sizeBytes)
        return when (type) {
            MessageType.VOICE -> listOf(
                if (duration > 0) "%.1f 秒".format(duration / 1000f) else "",
                size,
            )
            MessageType.IMAGE, MessageType.VIDEO, MessageType.FILE -> listOf(size)
            MessageType.TEXT, MessageType.LINK -> emptyList()
        }.filter { it.isNotBlank() }.joinToString(" · ")
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes >= 1L shl 30 -> "%.2f GB".format(bytes / 1073741824f)
        bytes >= 1L shl 20 -> "%.1f MB".format(bytes / 1048576f)
        bytes >= 1L shl 10 -> "%d KB".format(bytes / 1024)
        else -> "$bytes B"
    }

    private fun segmentsSummary(segments: List<MessageSegment>): String {
        if (segments.isEmpty()) return ""
        val typesStr = segments.groupingBy { it.type.description }.eachCount().entries
            .joinToString("+") { (type, count) -> if (count > 1) "$type×$count" else type }
        return "${segments.size}段消息: $typesStr"
    }

    /**
     * 通过 TransparentActivity 拉起系统文件选择器，把选中的 Uri 内容拷贝到 moduleData 下的
     * scheduled_media 并把落盘结果回调给调用方。IMAGE/VIDEO 走 PickVisualMedia，VOICE/FILE 走 OpenDocument。
     *
     * 图片 / 视频支持**一次多选**（上限取系统相册允许的最大值，通常 100）：巡检类任务常常要在同一时间
     * 往群里一口气发十几张图，逐个添加太费事。语音 / 普通文件仍为单选。
     */
    private fun pickMediaFiles(
        type: MessageType,
        onPicked: (List<PickedFile>) -> Unit
    ) {
        TransparentActivity.launch(HostInfo.application) {
            if (type == MessageType.IMAGE || type == MessageType.VIDEO) {
                val launcher = registerForActivityResult(
                    ActivityResultContracts.PickMultipleVisualMedia()
                ) { uris ->
                    finish()
                    if (uris.isNullOrEmpty()) return@registerForActivityResult
                    // 逐个拷进 scheduled_media：系统给的 Uri 只是临时授权，任务要等定时触发后才发送，
                    // 必须先把内容落到自己的目录里，否则到点时读不到。
                    val picked = uris.mapNotNull { copyUriToCache(it, type) }
                    if (picked.isNotEmpty()) onPicked(picked)
                }
                val visualMediaType = if (type == MessageType.IMAGE) {
                    ActivityResultContracts.PickVisualMedia.ImageOnly
                } else {
                    ActivityResultContracts.PickVisualMedia.VideoOnly
                }
                launcher.launch(PickVisualMediaRequest(visualMediaType))
            } else {
                val mimeTypes = when (type) {
                    MessageType.VOICE -> arrayOf("audio/*")
                    else -> arrayOf("*/*")
                }
                val launcher = registerForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    finish()
                    if (uri == null) return@registerForActivityResult
                    copyUriToCache(uri, type)?.let { onPicked(listOf(it)) }
                }
                launcher.launch(mimeTypes)
            }
        }
    }

    private fun FragmentActivity.copyUriToCache(uri: Uri, type: MessageType): PickedFile? {
        var partialPath: String? = null
        var completed = false
        return try {
            val resolver = contentResolver
            val displayName = resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: "picked_${System.currentTimeMillis()}"
            val safeName = displayName.substringAfterLast('/').substringAfterLast('\\').ifBlank { "picked_file" }
            val destFile = mediaDir.resolve("sched_${UUID.randomUUID()}_$safeName")
            partialPath = destFile.absolutePathString()
            resolver.openInputStream(uri)?.use { input ->
                Files.copy(input, destFile, StandardCopyOption.REPLACE_EXISTING)
            } ?: run {
                WeLogger.e(TAG, "copyUriToCache: openInputStream returned null for type=$type")
                return null
            }
            val size = runCatching { Files.size(destFile) }.getOrDefault(0L)
            WeLogger.i(TAG, "定时任务附件已落盘 name=$safeName size=$size")
            completed = true
            PickedFile(destFile.absolutePathString(), safeName, size)
        } catch (e: Exception) {
            WeLogger.e(TAG, "copyUriToCache failed for type=$type", e)
            null
        } finally {
            if (!completed) partialPath?.let { releaseMedia(listOf(it)) }
        }
    }

    /** Abnormal exits may leave untracked drafts. Only scan old, module-owned files. */
    private fun cleanupOrphanMedia() {
        runCatching {
            val cutoff = System.currentTimeMillis() - ORPHAN_MEDIA_GRACE_MS
            val candidates = mutableSetOf<String>()
            Files.list(mediaDir).use { paths ->
                paths.forEach { path ->
                    if (path.fileName.toString().startsWith("sched_") &&
                        Files.isRegularFile(path) && !Files.isSymbolicLink(path) &&
                        runCatching { Files.getLastModifiedTime(path).toMillis() < cutoff }.getOrDefault(false)
                    ) candidates.add(path.absolutePathString())
                }
            }
            deleteUnreferencedMedia(candidates, olderThan = cutoff)
        }.onFailure { WeLogger.w(TAG, "清理定时任务附件失败", it) }
    }

    private fun ScheduleConfig.timeLabel() = "%02d:%02d".format(hour, minute)
    private val weekLabels = listOf("一", "二", "三", "四", "五", "六", "日")
    private fun ScheduleConfig.periodLabel(): String = when (period) {
        SchedulePeriod.DAILY -> "每天"
        SchedulePeriod.WEEKLY -> "每周" + weekdays.sorted().joinToString("、") { weekLabels[it - 1] }
        SchedulePeriod.MONTHLY -> "每月" + (monthDays.sorted().map { "${it}日" } +
            if (lastDay) listOf("最后一天") else emptyList()).joinToString("、")
        SchedulePeriod.DATES -> "指定日期 · ${dates.size} 天"
    }
    private fun ScheduleConfig.recipientLabel(groupNames: Map<String, String>): String =
        recipients.take(2).joinToString("、") { groupNames[it.wxId] ?: it.name } +
            if (recipients.size > 2) "等${recipients.size}个对象" else ""
    private fun nextTimeLabel(value: Long): String = Instant.ofEpochMilli(value)
        .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM月dd日 HH:mm"))

    override fun onClick(context: ComponentActivity) {
        // 打开面板时顺手回收无引用附件，和贴纸/语音面板的清理时机一致，不另外起机制。
        CoroutineScope(Dispatchers.IO).launch { cleanupOrphanMedia() }
        showSettingsDialog(context) {
            var showAddDialog by remember { mutableStateOf(false) }
            var editingSchedule by remember { mutableStateOf<ScheduleConfig?>(null) }
            var pendingDeletion by remember { mutableStateOf<ScheduleConfig?>(null) }
            val visibleSchedules by scheduleState.collectAsState()
            val groupIds = visibleSchedules.flatMap { it.recipients }.map { it.wxId }
                .filter { it.isGroupChatWxId }.distinct()
            var groupNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
            LaunchedEffect(groupIds) {
                groupNames = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    groupIds.mapNotNull { id ->
                        runCatching { WeDatabaseApi.getGroup(id)?.displayName }.getOrNull()?.let { id to it }
                    }.toMap()
                }
            }
            val deletion = pendingDeletion
            when {
                deletion != null -> AlertDialogContent(
                    title = { Text("删除定时任务？") },
                    text = { Text("发给 ${deletion.recipientLabel(groupNames)} 的任务将被取消。") },
                    dismissButton = { TextButton({ pendingDeletion = null }) { Text("取消") } },
                    confirmButton = {
                        Button(onClick = {
                            if (!deleteSchedule(deletion)) { showToast("删除失败：任务未保存"); return@Button }
                            editingSchedule = null
                            pendingDeletion = null
                            showToast("定时任务已删除")
                            CoroutineScope(Dispatchers.IO).launch { cleanupOrphanMedia() }
                        }) { Text("删除") }
                    },
                )
                showAddDialog || editingSchedule != null -> ScheduleEditorDialog(
                    onDismiss = { showAddDialog = false; editingSchedule = null },
                    onSave = { schedule ->
                        val saved = if (editingSchedule == null) addSchedule(schedule) else replaceSchedule(schedule)
                        if (saved) {
                            showAddDialog = false
                            editingSchedule = null
                            showToast("定时任务已保存")
                        } else showToast("保存失败，请查看日志")
                    },
                    existing = editingSchedule,
                    onDelete = editingSchedule?.let { current -> { pendingDeletion = current } },
                )
                else -> AlertDialogContent(
                    title = { Text("定时发送消息") },
                    text = {
                        AppearanceSettingsColumn {
                            if (storageLoadFailed) Text("任务文件读取失败，请查看日志", color = MaterialTheme.colorScheme.error)
                            if (visibleSchedules.isEmpty()) Text("还没有定时任务", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            visibleSchedules.forEach { schedule ->
                                AppearanceSettingsListItem(
                                    modifier = Modifier.clickable { editingSchedule = schedule },
                                    headlineContent = {
                                        Text("${schedule.timeLabel()}  ${schedule.periodLabel()}",
                                            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    },
                                    supportingContent = {
                                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(schedule.recipientLabel(groupNames), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(segmentsSummary(schedule.segments), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(when {
                                                schedule.enabled && schedule.nextSendTime > 0 -> "下次发送：${nextTimeLabel(schedule.nextSendTime)}"
                                                schedule.enabled -> "等待调度"
                                                schedule.period == SchedulePeriod.DATES && nextOccurrence(schedule) <= 0 -> "已结束"
                                                else -> "已暂停"
                                            })
                                            if (schedule.lastResult.isNotBlank()) Text(schedule.lastResult, style = MaterialTheme.typography.labelSmall)
                                        }
                                    },
                                    trailingContent = {
                                        Switch(checked = schedule.enabled, onCheckedChange = { enabled ->
                                            if (enabled && nextOccurrence(schedule) <= 0) {
                                                showToast("没有未来的发送日期，请先编辑任务")
                                            } else if (!replaceSchedule(schedule.copy(enabled = enabled))) showToast("保存失败，请查看日志")
                                        })
                                    },
                                )
                            }
                        }
                    },
                    dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
                    confirmButton = { Button(onClick = { showAddDialog = true }) { Text("添加任务") } },
                )
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun ScheduleEditorDialog(
        onDismiss: () -> Unit,
        onSave: (ScheduleConfig) -> Unit,
        existing: ScheduleConfig? = null,
        onDelete: (() -> Unit)? = null,
    ) {
        var contacts by remember { mutableStateOf<List<IWeContact>>(emptyList()) }
        var contactsLoaded by remember { mutableStateOf(false) }
        var contactsLoadFailed by remember { mutableStateOf(false) }
        var contactsLoadAttempt by remember { mutableStateOf(0) }
        LaunchedEffect(contactsLoadAttempt) {
            contactsLoadFailed = false
            try {
                contacts = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    WeDatabaseApi.getFriends() + WeDatabaseApi.getGroups()
                }
                contactsLoaded = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                contactsLoaded = false
                contactsLoadFailed = true
                WeLogger.e(TAG, "failed to load contacts for schedule editor", e)
            }
        }
        var recipients by remember { mutableStateOf(existing?.recipients.orEmpty()) }
        var segments by remember { mutableStateOf(existing?.segments.orEmpty()) }
        val draft = remember { DraftAttachmentSession(existing?.segments.orEmpty()) }
        DisposableEffect(draft) {
            draft.open()
            onDispose { draft.close() }
        }
        var previewSegment by remember { mutableStateOf<MessageSegment?>(null) }
        var hour by remember { mutableStateOf(existing?.hour ?: 9) }
        var minute by remember { mutableStateOf(existing?.minute ?: 0) }
        var period by remember { mutableStateOf(existing?.period ?: SchedulePeriod.DAILY) }
        var weekdays by remember { mutableStateOf(existing?.weekdays.orEmpty()) }
        var monthDays by remember { mutableStateOf(existing?.monthDays.orEmpty()) }
        var lastDay by remember { mutableStateOf(existing?.lastDay ?: false) }
        var dates by remember { mutableStateOf(existing?.dates.orEmpty()) }
        var editor by remember { mutableStateOf("") }
        var segmentIndex by remember { mutableStateOf(-1) }
        var mediaPreviewIndex by remember { mutableStateOf(-1) }

        // 子编辑器与主编辑器互斥显示，不在同一 Compose 窗口叠两张卡片，避免贴边与重复标题。
        when (editor) {
            "contacts" -> {
                ContactsSelector(
                    title = "选择发送对象",
                    contacts = contacts,
                    initialSelectedWxIds = recipients.map { it.wxId }.toSet(),
                    onDismiss = { editor = "" },
                    onConfirm = { ids ->
                        recipients = ids.mapNotNull { id ->
                            contacts.firstOrNull { it.wxId == id }?.let { Recipient(id, it.displayName) }
                                ?: recipients.firstOrNull { it.wxId == id }
                        }
                        editor = ""
                    },
                )
                return
            }
            "time" -> {
                CompactTimePickerDialog(hour, minute, { editor = "" }) { h, m ->
                    hour = h; minute = m; editor = ""
                }
                return
            }
            "month" -> {
                var picked by remember { mutableStateOf(monthDays) }
                var last by remember { mutableStateOf(lastDay) }
                AlertDialogContent(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    title = { Text("每月发送日期") },
                    text = {
                        DefaultColumn(scrollable = true) {
                            ChoiceGrid((1..31).toList(), picked, { it.toString() }) { value ->
                                picked = if (value in picked) picked - value else picked + value
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(last, { last = it })
                                Text("每月最后一天", Modifier.weight(1f).clickable { last = !last })
                                TextButton({ picked = emptySet(); last = false }) { Text("清空") }
                            }
                            Text("当月没有所选日期时跳过；与最后一天重合仅发送一次。", style = MaterialTheme.typography.bodySmall)
                        }
                    },
                    dismissButton = { TextButton({ editor = "" }) { Text("取消") } },
                    confirmButton = { Button(onClick = { monthDays = picked; lastDay = last; editor = "" }) { Text("确定") } },
                )
                return
            }
            "dates" -> {
                DateSelectionDialog(dates, onDismiss = { editor = "" }) { dates = it; editor = "" }
                return
            }
            "segment" -> {
                SegmentEditorDialog(segments.getOrNull(segmentIndex), draft, { editor = "" }) { edited ->
                    segments = if (segmentIndex in segments.indices) {
                        segments.take(segmentIndex) + edited + segments.drop(segmentIndex + 1)
                    } else segments + edited
                    draft.updateMain(segments)
                    editor = ""
                }
                return
            }
        }

        AlertDialogContent(
            title = { Text(if (existing == null) "添加定时任务" else "编辑定时任务") },
            text = {
                AppearanceSettingsColumn {
                    AppearanceSettingsSection("发送对象") {
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = contactsLoaded || contactsLoadFailed) {
                                if (contactsLoadFailed) contactsLoadAttempt++ else editor = "contacts"
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(when {
                                contactsLoadFailed -> "联系人读取失败，点击重试"
                                !contactsLoaded -> "正在读取联系人…"
                                recipients.isEmpty() -> "选择好友或群聊"
                                else -> "已选 ${recipients.size} 个对象"
                            },
                                Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Icon(MaterialSymbols.Outlined.Chevron_right, "选择发送对象", Modifier.size(20.dp))
                        }
                        if (recipients.isNotEmpty()) {
                            Row(Modifier.fillMaxWidth().clickable { if (contactsLoaded) editor = "contacts" },
                                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                recipients.take(4).forEach { recipient ->
                                    val contact = contacts.firstOrNull { it.wxId == recipient.wxId }
                                    val avatar = contact?.avatarUrl
                                    val displayName = if (recipient.wxId.isGroupChatWxId) contact?.displayName ?: recipient.name
                                        else recipient.name
                                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(Modifier.size(34.dp).clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                                            if (avatar.isNullOrBlank()) Text(displayName.take(1)) else AsyncImage(
                                                model = avatar, contentDescription = displayName, imageLoader = GlobalImageLoader,
                                                contentScale = ContentScale.Crop, modifier = Modifier.size(34.dp))
                                        }
                                        Text(displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp)
                                    }
                                }
                                if (recipients.size > 4) Box(Modifier.weight(1f).height(34.dp), contentAlignment = Alignment.Center) {
                                    Text("+${recipients.size - 4}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    AppearanceSettingsSection("发送计划") {
                        CompactEntry("发送时间", "%02d:%02d".format(hour, minute)) { editor = "time" }
                        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            SchedulePeriod.entries.forEach { candidate ->
                                val checked = candidate == period
                                Surface(
                                    modifier = Modifier.weight(1f).heightIn(min = 36.dp)
                                        .selectable(checked, role = Role.RadioButton) { period = candidate },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (checked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = if (checked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                ) {
                                    Box(Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
                                        Text(if (candidate == SchedulePeriod.DATES) "指定" else candidate.title,
                                            maxLines = 1, softWrap = false, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        when (period) {
                            SchedulePeriod.DAILY -> Unit
                            SchedulePeriod.WEEKLY -> ChoiceGrid((1..7).toList(), weekdays, { weekLabels[it - 1] }) { day ->
                                weekdays = if (day in weekdays) weekdays - day else weekdays + day
                            }
                            SchedulePeriod.MONTHLY -> CompactEntry("发送日期",
                                (monthDays.sorted().map { "${it}日" } + if (lastDay) listOf("最后一天") else emptyList())
                                    .joinToString("、").ifBlank { "请选择" }) { editor = "month" }
                            SchedulePeriod.DATES -> CompactEntry("发送日期", if (dates.isEmpty()) "请选择" else "已选 ${dates.size} 个日期") { editor = "dates" }
                        }
                    }
                    AppearanceSettingsSection("消息内容（${segments.size} 段）") {
                        if (segments.isNotEmpty()) {
                            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 160.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                items(segments.size) { index ->
                                    val segment = segments[index]
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (segment.requiresFile()) SegmentThumb(segment, onOpen = {
                                            if (it.type == MessageType.IMAGE || it.type == MessageType.VIDEO) {
                                                mediaPreviewIndex = index
                                            } else previewSegment = it
                                        })
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                            Text("${index + 1}. ${segment.displayLabel()}", maxLines = 1,
                                                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                            val meta = segment.metaLabel()
                                            if (meta.isNotBlank()) Text(meta, maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        IconButton({ changeOrder(segments, index, index - 1)?.let { segments = it } },
                                            enabled = index > 0, modifier = Modifier.size(30.dp)) {
                                            Icon(MaterialSymbols.Outlined.Arrow_upward, "上移", Modifier.size(17.dp))
                                        }
                                        IconButton({ changeOrder(segments, index, index + 1)?.let { segments = it } },
                                            enabled = index < segments.lastIndex, modifier = Modifier.size(30.dp)) {
                                            Icon(MaterialSymbols.Outlined.Arrow_downward, "下移", Modifier.size(17.dp))
                                        }
                                        IconButton({ segmentIndex = index; editor = "segment" }, modifier = Modifier.size(30.dp)) {
                                            Icon(MaterialSymbols.Outlined.Edit, "编辑", Modifier.size(17.dp))
                                        }
                                        IconButton({
                                            segments = segments.filterIndexed { i, _ -> i != index }
                                            draft.updateMain(segments)
                                        }, modifier = Modifier.size(30.dp)) {
                                            Icon(MaterialSymbols.Outlined.Delete, "删除", Modifier.size(17.dp))
                                        }
                                    }
                                }
                            }
                        }
                        TextButton({ segmentIndex = -1; editor = "segment" }, modifier = Modifier.fillMaxWidth()) {
                            Text("＋ 添加消息段")
                        }
                    }
                    if (onDelete != null) TextButton(onDelete, modifier = Modifier.fillMaxWidth()) { Text("删除任务", color = MaterialTheme.colorScheme.error) }
                }
            },
            dismissButton = { TextButton(onDismiss) { Text("取消") } },
            confirmButton = {
                Button(onClick = {
                    if (recipients.isEmpty()) { showToast("请选择发送对象"); return@Button }
                    if (segments.isEmpty()) { showToast("请至少添加一个消息段"); return@Button }
                    val schedule = ScheduleConfig(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        recipients = recipients.distinctBy { it.wxId }.map { recipient ->
                            if (recipient.wxId.isGroupChatWxId) {
                                contacts.firstOrNull { it.wxId == recipient.wxId }?.let { recipient.copy(name = it.displayName) }
                                    ?: recipient
                            } else recipient
                        },
                        hour = hour, minute = minute, period = period,
                        weekdays = weekdays, monthDays = monthDays, lastDay = lastDay, dates = dates,
                        enabled = existing?.enabled ?: true,
                        lastRun = existing?.lastRun ?: 0,
                        lastResult = existing?.lastResult.orEmpty(),
                        segments = segments,
                    )
                    if (nextOccurrence(schedule) <= 0) {
                        showToast("请选择未来的发送日期或有效的发送周期")
                        return@Button
                    }
                    onSave(schedule)
                }) { Text("保存任务") }
            },
        )
        if (mediaPreviewIndex >= 0) {
            val media = segments.withIndex().filter {
                it.value.type == MessageType.IMAGE || it.value.type == MessageType.VIDEO
            }
            val initialPage = media.indexOfFirst { it.index == mediaPreviewIndex }
            if (initialPage >= 0) {
                LocalMediaPreviewDialog(
                    media = media.map { (_, segment) ->
                        LocalPreviewMedia(segment.filePath, segment.displayLabel(), segment.type == MessageType.VIDEO)
                    },
                    initialPage = initialPage,
                    onDismiss = { mediaPreviewIndex = -1 },
                    onOpenExternal = { page -> openSegmentExternally(media[page].value) },
                )
            } else {
                LaunchedEffect(Unit) { mediaPreviewIndex = -1 }
            }
        }
        previewSegment?.let { SegmentPreview(it) { previewSegment = null } }
    }

    /** 32dp 附件缩略图：与行内按钮同一高度带，不额外撑高消息段列表。 */
    @Composable
    private fun SegmentThumb(segment: MessageSegment, onOpen: (MessageSegment) -> Unit) {
        val missing = !File(segment.filePath).isFile
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .then(if (missing) Modifier else Modifier.clickable(role = Role.Button) { onOpen(segment) }),
            contentAlignment = Alignment.Center,
        ) {
            when {
                missing -> Icon(MaterialSymbols.Outlined.Broken_image, "附件已缺失", Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                segment.type == MessageType.IMAGE -> AsyncImage(
                    model = File(segment.filePath), contentDescription = segment.displayLabel(),
                    imageLoader = GlobalImageLoader, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                segment.type == MessageType.VIDEO -> Box(Modifier.fillMaxSize().background(Color(0xFF2B2B2B)), Alignment.Center) {
                    Icon(MaterialSymbols.Outlined.Play_arrow, "视频", Modifier.size(16.dp), tint = Color.White)
                }
                segment.type == MessageType.VOICE -> Icon(MaterialSymbols.Outlined.Graphic_eq, "语音", Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> Icon(MaterialSymbols.Outlined.Description, "文件", Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    /** 语音及普通文件仍使用系统播放器/查看器。 */
    @Composable
    private fun SegmentPreview(segment: MessageSegment, onDismiss: () -> Unit) {
        LaunchedEffect(segment) { openSegmentExternally(segment); onDismiss() }
    }

    private fun openSegmentExternally(segment: MessageSegment) {
        val context = HostInfo.application
        val file = File(segment.filePath)
        if (!file.isFile) { showToast("附件已缺失，无法打开"); return }
        val mime = if (segment.type == MessageType.VIDEO) "video/*" else "*/*"
        // 附件在 Android/data 下的模块目录，只有 external 授权方声明了这个范围（其路径覆盖外部存储
        // 与根目录）；普通 fileprovider 取 uri 会直接抛异常，不再尝试它。
        runCatching {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                context, "${HostInfo.packageName}.external.fileprovider", file
            )
            context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.onFailure {
            WeLogger.e(TAG, "打开定时任务附件失败 type=${segment.type} name=${segment.displayLabel()}", it)
            showToast("无法打开该附件：${it.message ?: it.javaClass.simpleName}")
        }
    }

    private fun changeOrder(list: List<MessageSegment>, from: Int, to: Int): List<MessageSegment>? =
        if (from !in list.indices || to !in list.indices) null else list.toMutableList().apply { add(to, removeAt(from)) }

    @Composable
    private fun CompactEntry(title: String, value: String, onClick: () -> Unit) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(value, Modifier.weight(1f).padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.End, style = MaterialTheme.typography.bodySmall)
            Icon(MaterialSymbols.Outlined.Chevron_right, null, Modifier.size(20.dp))
        }
    }

    @Composable
    private fun ChoiceGrid(values: List<Int>, selected: Set<Int>, label: (Int) -> String, toggle: (Int) -> Unit) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            values.chunked(7).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    row.forEach { value ->
                        val checked = value in selected
                        Surface(onClick = { toggle(value) }, modifier = Modifier.weight(1f).height(34.dp),
                            shape = RoundedCornerShape(7.dp),
                            color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant) {
                            Box(contentAlignment = Alignment.Center) { Text(label(value), style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                    repeat(7 - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }

    @Composable
    private fun DateSelectionDialog(initial: Set<String>, onDismiss: () -> Unit, onConfirm: (Set<String>) -> Unit) {
        var selected by remember { mutableStateOf(initial) }
        var month by remember { mutableStateOf(YearMonth.now()) }
        val today = LocalDate.now()
        AlertDialogContent(
            modifier = Modifier.padding(horizontal = 12.dp),
            title = { Text("指定发送日期") },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ month = month.minusMonths(1) }, enabled = month > YearMonth.from(today), modifier = Modifier.size(34.dp)) {
                            Icon(MaterialSymbols.Outlined.Chevron_left, "上月")
                        }
                        Text("${month.year}年${month.monthValue}月", Modifier.weight(1f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        IconButton({ month = month.plusMonths(1) }, modifier = Modifier.size(34.dp)) { Icon(MaterialSymbols.Outlined.Chevron_right, "下月") }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        weekLabels.forEach { day -> Text(day, Modifier.weight(1f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelSmall) }
                    }
                    val leading = month.atDay(1).dayOfWeek.value - 1
                    val cells = List(leading) { 0 } + (1..month.lengthOfMonth()).toList()
                    cells.chunked(7).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            row.forEach { d ->
                                if (d == 0) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                                else {
                                    val date = month.atDay(d)
                                    val chosen = date.toString() in selected
                                    val available = date >= today
                                    Surface(onClick = {
                                        val key = date.toString()
                                        selected = if (chosen) selected - key else selected + key
                                    }, modifier = Modifier.weight(1f).height(30.dp),
                                        enabled = available, shape = RoundedCornerShape(7.dp),
                                        color = when { !available -> MaterialTheme.colorScheme.surface; chosen -> MaterialTheme.colorScheme.primary; else -> MaterialTheme.colorScheme.surfaceVariant },
                                        contentColor = when { !available -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.30f); chosen -> MaterialTheme.colorScheme.onPrimary; else -> MaterialTheme.colorScheme.onSurfaceVariant }) {
                                        Box(contentAlignment = Alignment.Center) { Text(d.toString(), style = MaterialTheme.typography.bodySmall) }
                                    }
                                }
                            }
                            repeat(7 - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("已选 ${selected.size} 个日期", Modifier.weight(1f))
                        TextButton({ selected = emptySet() }) { Text("清空") }
                    }
                    if (selected.isNotEmpty()) CompactDateList(selected.sorted()) { selected = selected - it }
                }
            },
            dismissButton = { TextButton(onDismiss) { Text("取消") } },
            confirmButton = { Button(onClick = { onConfirm(selected) }) { Text("确定") } },
        )
    }

    @Composable
    private fun CompactDateList(dates: List<String>, onRemove: (String) -> Unit) {
        val scroll = rememberScrollState()
        var viewport by remember { mutableStateOf(0) }
        Box(Modifier.fillMaxWidth().heightIn(max = 120.dp)) {
            Column(Modifier.fillMaxWidth().onSizeChanged { viewport = it.height }
                .verticalScroll(scroll).padding(end = 9.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                dates.forEach { date ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(date, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Text("移除", Modifier.clickable(role = Role.Button) { onRemove(date) }.padding(horizontal = 10.dp, vertical = 7.dp),
                            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            val max = scroll.maxValue
            if (max > 0 && max < Int.MAX_VALUE && viewport > 0) {
                val density = LocalDensity.current
                val thumb = (viewport.toFloat() * viewport / (viewport.toFloat() + max)).coerceIn(minOf(24f, viewport.toFloat()), viewport.toFloat())
                val offset = (viewport - thumb) * scroll.value.toFloat() / max
                Box(Modifier.align(Alignment.TopEnd).width(3.dp).height(with(density) { thumb.toDp() })
                    .offset(y = with(density) { offset.toDp() })
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f), RoundedCornerShape(2.dp)))
            }
        }
    }

    @Composable
    private fun SegmentEditorDialog(
        existing: MessageSegment?,
        draft: DraftAttachmentSession,
        onDismiss: () -> Unit,
        onConfirm: (List<MessageSegment>) -> Unit,
    ) {
        var type by remember { mutableStateOf(existing?.type ?: MessageType.TEXT) }
        var content by remember { mutableStateOf(existing?.content.orEmpty()) }
        var picked by remember {
            mutableStateOf(
                existing?.takeIf { it.filePath.isNotBlank() }?.let {
                    listOf(PickedFile(it.filePath, it.displayName.ifBlank { it.filePath.substringAfterLast('/') }, it.sizeBytes))
                }.orEmpty()
            )
        }
        var duration by remember { mutableStateOf(existing?.duration?.toString() ?: "0") }
        val token = remember { Any() }
        var attempt by remember { mutableStateOf(0) }
        DisposableEffect(draft, token) {
            draft.startChild(token, picked)
            onDispose { draft.endChild(token) }
        }
        AlertDialogContent(
            modifier = Modifier.padding(horizontal = 12.dp),
            title = { Text(if (existing == null) "添加消息段" else "编辑消息段") },
            text = {
                DefaultColumn(scrollable = true) {
                    // 六种类型同窗选择，采用两行小型选项避免挤压标签。
                    MessageType.entries.chunked(3).forEach { types ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            types.forEach { candidate ->
                                Surface(onClick = {
                                    if (type != candidate) {
                                        type = candidate
                                        attempt++
                                        content = ""; picked = emptyList(); duration = "0"
                                        draft.clearPending(token)
                                    }
                                }, modifier = Modifier.weight(1f).height(36.dp), shape = RoundedCornerShape(8.dp),
                                    color = if (type == candidate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = if (type == candidate) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant) {
                                    Box(contentAlignment = Alignment.Center) { Text(candidate.description) }
                                }
                            }
                        }
                    }
                    if (type == MessageType.TEXT || type == MessageType.LINK) {
                        OutlinedTextField(content, { content = it }, label = { Text(if (type == MessageType.TEXT) "消息内容" else "链接URL") },
                            minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
                    } else {
                        val multiple = type == MessageType.IMAGE || type == MessageType.VIDEO
                        Button(onClick = {
                            val picking = type
                            val request = ++attempt
                            pickMediaFiles(picking) { files ->
                                if (draft.acceptPicked(token, files, type == picking && attempt == request)) picked = files
                            }
                        },
                            modifier = Modifier.fillMaxWidth()) { Text("选择${type.description}" + if (multiple) "（可多选）" else "") }
                        if (picked.isNotEmpty()) Text(
                            "已选 ${picked.size} 个文件\n" + picked.take(2).joinToString("\n") { "${it.displayName}（${formatBytes(it.sizeBytes)}）" } +
                                if (picked.size > 2) "\n…" else "",
                            maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        if (type == MessageType.VOICE) OutlinedTextField(duration, { duration = it.filter(Char::isDigit) },
                            label = { Text("语音时长（毫秒）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            dismissButton = { TextButton(onDismiss) { Text("取消") } },
            confirmButton = {
                Button(onClick = {
                    if (type == MessageType.TEXT || type == MessageType.LINK) {
                        if (content.isBlank()) { showToast("请输入消息内容"); return@Button }
                        onConfirm(listOf(MessageSegment(type, content = content)))
                    } else {
                        if (picked.isEmpty()) { showToast("请选择文件"); return@Button }
                        val voiceDuration = duration.toIntOrNull() ?: 0
                        onConfirm(picked.map {
                            MessageSegment(type, filePath = it.path, duration = voiceDuration,
                                displayName = it.displayName, sizeBytes = it.sizeBytes)
                        })
                    }
                }) { Text("确定") }
            },
        )
    }
}
