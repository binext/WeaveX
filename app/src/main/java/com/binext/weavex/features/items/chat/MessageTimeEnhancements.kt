package com.binext.weavex.features.items.chat

import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.core.graphics.toColorInt
import androidx.core.view.isVisible
import de.robv.android.xposed.XC_MethodHook
import dev.ujhhgtg.reflekt.reflekt
import com.binext.weavex.features.api.core.models.MessageInfo
import com.binext.weavex.features.api.ui.WeChatMessageViewApi
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.preferences.WePrefs.Companion.prefOption
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.android.isDarkMode
import com.binext.weavex.utils.android.showToast
import com.binext.weavex.utils.formatEpoch


@Feature(name = "消息时间增强", categories = ["聊天"], description = "显示精确消息发送时间并允许显示更多详情")
object MessageTimeEnhancements : ClickableFeature(),
    WeChatMessageViewApi.ICreateViewListener, WeChatMessageViewApi.BeforeBindListener {

    private var keepNative by prefOption("msg_time_keep_native", MessageTimeDefaults.keep)
    private class Original(time: TextView) {
        val text = time.text
        val colors = time.textColors
        val size = time.textSize
        val visibility = time.visibility
        val gravity = time.gravity
        val top = time.paddingTop
        val bottom = time.paddingBottom
        val layout = (time.layoutParams as? RelativeLayout.LayoutParams)?.let { RelativeLayout.LayoutParams(it) }

        fun restore(time: TextView) {
            time.text = text
            time.visibility = visibility
            time.setTextColor(colors)
            time.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            time.gravity = gravity
            time.setPadding(time.paddingLeft, top, time.paddingRight, bottom)
            if (layout != null) time.layoutParams = layout
        }
    }

    private val nativeRows = NativeTimeRows()
    private val originals = java.util.WeakHashMap<TextView, Original>()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun timeView(holder: Any): TextView? = holder.reflekt().firstFieldOrNull {
        name = "timeTV"
        superclass()
    }?.get() as? TextView

    override fun beforeBind(view: View) {
        val time = timeView(view.tag ?: return) ?: return
        nativeRows.detach(time)
        originals.remove(time)?.restore(time)
    }

    private fun refreshTimes() {
        main.post {
            nativeRows.clear()
            originals.toMap().forEach { (view, original) -> original.restore(view) }
            originals.clear()
            if (isActive) WeChatMessageViewApi.findBoundViews { true }.forEach { (view, message) ->
                if (view.isAttachedToWindow) runCatching { decorate(view, message) }
            }
        }
    }

    override fun onEnable() {
        WeChatMessageViewApi.addListener(this)
        refreshTimes()
    }

    override fun onDisable() {
        WeChatMessageViewApi.removeListener(this)
        refreshTimes()
    }

    private var timeFormat by prefOption("msg_time_pattern", MessageTimeDefaults.pattern)
    private var textSize by prefOption("msg_time_text_size", MessageTimeDefaults.size)
    private var displayFormat by prefOption("msg_time_display_format", MessageTimeDefaults.template)
    private var isAlwaysCentered by prefOption("msg_time_always_centered", MessageTimeDefaults.centered)
    private var isAlwaysVisible by prefOption("msg_time_always_visible", MessageTimeDefaults.every)
    private var textColorLight by prefOption("msg_time_color_light", MessageTimeDefaults.light)
    private var textColorDark by prefOption("msg_time_color_dark", MessageTimeDefaults.dark)

    private fun getFormattedText(msgInfo: MessageInfo): String {
        var result = displayFormat

        if (result.contains($$"$time")) {
            val timeStr = runCatching { formatEpoch(msgInfo.createTime, timeFormat) }
                .getOrElse { formatEpoch(msgInfo.createTime, includeDate = true) }
            result = result.replace($$"$time", timeStr)
        }

        if (result.contains($$"$relativeTime")) {
            val createTime = msgInfo.createTime
            val zoneId = java.time.ZoneId.systemDefault()
            val epochDay = java.time.LocalDate.now(zoneId).toEpochDay() -
                    java.time.Instant.ofEpochMilli(createTime).atZone(zoneId).toLocalDate().toEpochDay()
            val relTimeStr = when {
                epochDay > 1 -> "$epochDay 天前"
                epochDay == 1L -> "昨天"
                else -> {
                    val diff = System.currentTimeMillis() - createTime
                    when {
                        diff <= 0 -> "刚刚"
                        else -> {
                            val mins = diff / 60000
                            val hours = diff / 3600000
                            when {
                                mins < 1 -> "刚刚"
                                hours < 1 -> "$mins 分钟前"
                                else -> "${maxOf(hours, 1L)} 小时前"
                            }
                        }
                    }
                }
            }
            result = result.replace($$"$relativeTime", relTimeStr)
        }

        if (result.contains($$"$type")) {
//            val typeStr = "0x${msgInfo.typeCode.toString(16).uppercase(Locale.ROOT)}"
//            result = result.replace($$"$type", typeStr)
            result = result.replace($$"$type", msgInfo.typeCode.toString())
        }

        if (result.contains($$"$msgId")) {
            result = result.replace($$"$msgId", msgInfo.id.toString())
        }

        if (result.contains($$"$msgSvrId")) {
            result = result.replace($$"$msgSvrId", msgInfo.serverId.toString())
        }

        if (result.contains($$"$mentionedUsers")) {
            val atStr = when {
                msgInfo.mentionedUsers.isEmpty() -> ""
                msgInfo.isAnnounceAll -> "群公告"
                msgInfo.isNotifyAll -> "@所有人"
                msgInfo.isAtMe -> "@我"
                else -> "@${msgInfo.mentionedUsers.size}人"
            }
            result = result.replace($$"$mentionedUsers", atStr)
        }

        return result
    }

    override fun onCreateView(
        param: XC_MethodHook.MethodHookParam,
        view: View
    ) {
        decorate(view, WeChatMessageViewApi.getMsgInfoFromParam(param))
    }

    private fun decorate(view: View, msgInfo: MessageInfo) {
        val time = timeView(view.tag ?: return) ?: return
        val every = isAlwaysVisible
        val keep = keepNative
        if (!every && (keep || !time.isVisible)) return
        val text = getFormattedText(msgInfo)
        val context = time.context
        val center = isAlwaysCentered || msgInfo.type?.isSystem == true
        val enhancedGravity = when {
            center -> Gravity.CENTER_HORIZONTAL
            msgInfo.isSelfSender -> Gravity.END
            else -> Gravity.START
        }
        val rawColor = if (context.isDarkMode) textColorDark else textColorLight
        val parsedColor = runCatching { rawColor.toColorInt() }.getOrElse { Color.GRAY }
        val density = context.resources.displayMetrics.density
        val edgeMarginPx = (12 * density).toInt()
        val verticalPaddingPx = (2 * density).toInt()

        if (keep) {
            val extra = nativeRows.obtain(time).apply {
                isSaveEnabled = false
                this.text = text
                textAlignment = View.TEXT_ALIGNMENT_GRAVITY
                gravity = enhancedGravity
                setTextColor(parsedColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, this@MessageTimeEnhancements.textSize.toFloat())
                val edge = if (center) 0 else edgeMarginPx
                setPaddingRelative(edge, verticalPaddingPx, edge, verticalPaddingPx)
            }
            if (nativeRows.attach(time, extra) || time.isVisible) return
            // 未识别的布局只允许复用被微信隐藏的空位。
        }

        originals.getOrPut(time) { Original(time) }
        if (every) time.visibility = View.VISIBLE
        time.text = text
        time.setTextColor(parsedColor)
        time.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize.toFloat())
        if (time.paddingTop != verticalPaddingPx || time.paddingBottom != verticalPaddingPx) {
            time.setPadding(time.paddingLeft, verticalPaddingPx, time.paddingRight, verticalPaddingPx)
        }

        val lp = time.layoutParams as? RelativeLayout.LayoutParams
        if (lp != null) {
            val newMarginStart: Int
            val newMarginEnd: Int
            var rulesChanged = false
            val rules = lp.getRules()
            fun hasRule(rule: Int) = rule != 0 && rules[rule] != 0
            if (center) {
                if (!hasRule(RelativeLayout.CENTER_HORIZONTAL)) { lp.addRule(RelativeLayout.CENTER_HORIZONTAL, -1); rulesChanged = true }
                if (hasRule(RelativeLayout.ALIGN_PARENT_START)) { lp.removeRule(RelativeLayout.ALIGN_PARENT_START); rulesChanged = true }
                if (hasRule(RelativeLayout.ALIGN_PARENT_END)) { lp.removeRule(RelativeLayout.ALIGN_PARENT_END); rulesChanged = true }
                newMarginStart = 0
                newMarginEnd = 0
            } else {
                if (hasRule(RelativeLayout.CENTER_HORIZONTAL)) { lp.removeRule(RelativeLayout.CENTER_HORIZONTAL); rulesChanged = true }
                if (msgInfo.isSelfSender) {
                    if (hasRule(RelativeLayout.ALIGN_PARENT_START)) { lp.removeRule(RelativeLayout.ALIGN_PARENT_START); rulesChanged = true }
                    if (!hasRule(RelativeLayout.ALIGN_PARENT_END)) { lp.addRule(RelativeLayout.ALIGN_PARENT_END, -1); rulesChanged = true }
                    newMarginEnd = edgeMarginPx
                    newMarginStart = 0
                } else {
                    if (hasRule(RelativeLayout.ALIGN_PARENT_END)) { lp.removeRule(RelativeLayout.ALIGN_PARENT_END); rulesChanged = true }
                    if (!hasRule(RelativeLayout.ALIGN_PARENT_START)) { lp.addRule(RelativeLayout.ALIGN_PARENT_START, -1); rulesChanged = true }
                    newMarginStart = edgeMarginPx
                    newMarginEnd = 0
                }
            }
            // 只有规则/边距/重力真的变了才写回；setter 每次都会 requestLayout，
            // 无条件写回会让 bind 后的 RecyclerView 反复重排、滚动位置漂移。
            if (rulesChanged || lp.marginStart != newMarginStart || lp.marginEnd != newMarginEnd ||
                time.gravity != enhancedGravity
            ) {
                lp.marginStart = newMarginStart
                lp.marginEnd = newMarginEnd
                time.gravity = enhancedGravity
                time.layoutParams = lp
            }
        }
    }

    private fun snapshot() = MessageTimeSettings(
        template = displayFormat, pattern = timeFormat, size = textSize,
        centered = isAlwaysCentered, keep = keepNative, every = isAlwaysVisible,
        light = textColorLight, dark = textColorDark,
    )

    private fun applyChanges(next: MessageTimeSettings): String? {
        val failures = mutableListOf<String>()
        fun <T> update(label: String, value: T, read: () -> T, write: (T) -> Unit) {
            val ok = runCatching {
                if (read() != value) write(value)
                read() == value
            }.getOrDefault(false)
            if (!ok) failures += label
        }
        update("显示模板", next.template, { displayFormat }) { displayFormat = it }
        update("时间格式", next.pattern, { timeFormat }) { timeFormat = it }
        update("字号", next.size, { textSize }) { textSize = it }
        update("增强时间居中", next.centered, { isAlwaysCentered }) { isAlwaysCentered = it }
        update("保留原生时间", next.keep, { keepNative }) { keepNative = it }
        update("每条显示", next.every, { isAlwaysVisible }) { isAlwaysVisible = it }
        update("浅色颜色", next.light, { textColorLight }) { textColorLight = it }
        update("深色颜色", next.dark, { textColorDark }) { textColorDark = it }
        return failures.takeIf { it.isNotEmpty() }?.joinToString("、")
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            val initial = remember { snapshot() }
            MessageTimeEditor(initial, onCancel = onDismiss) { next ->
                val before = snapshot()
                val failed = applyChanges(next)
                if (failed == null) {
                    refreshTimes()
                    onDismiss()
                } else {
                    val remaining = applyChanges(before)
                    val result = if (remaining == null) "已恢复原值" else "未能恢复 $remaining"
                    showToast(context, "$failed 保存失败，$result")
                }
            }
        }
    }
}
