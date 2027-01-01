package com.binext.weavex.features.items.chat

import com.binext.weavex.ui.content.WeColorField
import android.annotation.SuppressLint
import android.graphics.Color
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.AlignmentSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.binext.weavex.ui.content.TextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import androidx.core.view.isVisible
import de.robv.android.xposed.XC_MethodHook
import dev.ujhhgtg.reflekt.reflekt
import com.binext.weavex.features.api.core.models.MessageInfo
import com.binext.weavex.features.api.ui.WeChatMessageViewApi
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.preferences.WePrefs.Companion.prefOption
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.DefaultColumn
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.android.isDarkMode
import com.binext.weavex.utils.android.showToast
import com.binext.weavex.utils.formatEpoch


@Feature(name = "消息时间增强", categories = ["聊天"], description = "显示精确消息发送时间并允许显示更多详情")
object MessageTimeEnhancements : ClickableFeature(),
    WeChatMessageViewApi.ICreateViewListener, WeChatMessageViewApi.BeforeBindListener {

    private var keepNative by prefOption("msg_time_keep_native", false)
    private class Original(time: TextView) {
        val text = time.text
        val maxLines = time.maxLines
        val maxHeight = time.maxHeight
        val transformation = time.transformationMethod
        val horizontal = if (android.os.Build.VERSION.SDK_INT >= 29) time.isHorizontallyScrollable
            else transformation is android.text.method.SingleLineTransformationMethod
        val colors = time.textColors
        val size = time.textSize
        val visibility = time.visibility
        val gravity = time.gravity
        val top = time.paddingTop
        val bottom = time.paddingBottom
        val layout = (time.layoutParams as? RelativeLayout.LayoutParams)?.let { RelativeLayout.LayoutParams(it) }

        fun restore(time: TextView) {
            if (horizontal) time.setHorizontallyScrolling(true)
            if (time.transformationMethod !== transformation) time.transformationMethod = transformation
            if (maxLines >= 0 && time.maxLines != maxLines) time.maxLines = maxLines
            if (maxHeight >= 0 && time.maxHeight != maxHeight) time.maxHeight = maxHeight
            time.text = text
            time.visibility = visibility
            time.setTextColor(colors)
            time.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            time.gravity = gravity
            time.setPadding(time.paddingLeft, top, time.paddingRight, bottom)
            if (layout != null) time.layoutParams = layout
        }
    }

    private val originals = java.util.WeakHashMap<TextView, Original>()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun timeView(holder: Any): TextView? = holder.reflekt().firstFieldOrNull {
        name = "timeTV"
        superclass()
    }?.get() as? TextView

    override fun beforeBind(view: View) {
        if (originals.isEmpty()) return
        val time = timeView(view.tag ?: return) ?: return
        originals.remove(time)?.restore(time)
    }

    private fun refreshTimes() {
        main.post {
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

    private var timeFormat by prefOption("msg_time_pattern", "yyyy/MM/dd HH:mm:ss")
    private var textSize by prefOption("msg_time_text_size", 11)
    private var displayFormat by prefOption("msg_time_display_format", $$"$time | $type")
    private var isAlwaysCentered by prefOption("msg_time_always_centered", false)
    private var isAlwaysVisible by prefOption("msg_time_always_visible", false)
    private var textColorLight by prefOption("msg_time_color_light", "gray")
    private var textColorDark by prefOption("msg_time_color_dark", "gray")

    private fun getFormattedText(msgInfo: MessageInfo): String {
        var result = displayFormat

        if (result.contains($$"$time")) {
            val timeStr = formatEpoch(msgInfo.createTime, timeFormat)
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

    @SuppressLint("SetTextI18n")
    override fun onCreateView(
        param: XC_MethodHook.MethodHookParam,
        view: View
    ) {
        decorate(view, WeChatMessageViewApi.getMsgInfoFromParam(param))
    }

    private fun decorate(view: View, msgInfo: MessageInfo) {
        val time = timeView(view.tag ?: return) ?: return
        val preserve = keepNative && time.isVisible && time.text.isNotBlank()
        if (preserve && !isAlwaysVisible) return
        if (!isAlwaysVisible && !time.isVisible) return
        val text = getFormattedText(msgInfo)
        val original = originals.getOrPut(time) { Original(time) }
        val context = time.context

        if (isAlwaysVisible) time.visibility = View.VISIBLE

        if (preserve) {
            // 微信复用同一个时间控件。只从绑定时的快照取原文，避免重复追加。
            if (original.horizontal) time.setHorizontallyScrolling(false)
            time.transformationMethod = null
            time.maxLines = Int.MAX_VALUE
            time.text = SpannableStringBuilder(original.text).apply {
                val end = length
                append('\n')
                append(text)
                val flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                setSpan(AbsoluteSizeSpan(original.size.toInt()), 0, end, flags)
                setSpan(ForegroundColorSpan(time.currentTextColor), 0, end, flags)
                setSpan(AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER), 0, end + 1, flags)
            }
        } else {
            time.text = text
        }

        // Dynamic text color configuration based on system theme
        val rawColor = if (context.isDarkMode) textColorDark else textColorLight
        val parsedColor = runCatching { rawColor.toColorInt() }.getOrElse { Color.GRAY }
        time.setTextColor(parsedColor)

        time.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize.toFloat())

        // 1. Convert 12dp to pixels dynamically so it matches standard screen-edge spacing
        val edgeMarginPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            12f,
            context.resources.displayMetrics
        ).toInt()

        // 2. Make the paddings above and below the time smaller (2dp)
        val verticalPaddingPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            2f,
            context.resources.displayMetrics
        ).toInt()
        // 每条消息 bind 都无条件 setPadding 会触发 requestLayout，
        // 而这里是在 onBindView(after) 里调用，改高度会让列表滚动锚点在测量后漂移。
        if (time.paddingTop != verticalPaddingPx || time.paddingBottom != verticalPaddingPx) {
            time.setPadding(time.paddingLeft, verticalPaddingPx, time.paddingRight, verticalPaddingPx)
        }

        val lp = time.layoutParams as? RelativeLayout.LayoutParams
        if (lp != null) {
            val newMarginStart: Int
            val newMarginEnd: Int
            val newGravity: Int
            var rulesChanged = false
            val rules = lp.getRules()
            fun hasRule(rule: Int) = rule != 0 && rules[rule] != 0
            if (isAlwaysCentered || msgInfo.type?.isSystem == true) {
                if (!hasRule(RelativeLayout.CENTER_HORIZONTAL)) { lp.addRule(RelativeLayout.CENTER_HORIZONTAL, -1); rulesChanged = true }
                if (hasRule(RelativeLayout.ALIGN_PARENT_START)) { lp.removeRule(RelativeLayout.ALIGN_PARENT_START); rulesChanged = true }
                if (hasRule(RelativeLayout.ALIGN_PARENT_END)) { lp.removeRule(RelativeLayout.ALIGN_PARENT_END); rulesChanged = true }
                newMarginStart = 0
                newMarginEnd = 0
                newGravity = Gravity.CENTER_HORIZONTAL
            } else {
                if (hasRule(RelativeLayout.CENTER_HORIZONTAL)) { lp.removeRule(RelativeLayout.CENTER_HORIZONTAL); rulesChanged = true }
                if (msgInfo.isSelfSender) {
                    if (hasRule(RelativeLayout.ALIGN_PARENT_START)) { lp.removeRule(RelativeLayout.ALIGN_PARENT_START); rulesChanged = true }
                    if (!hasRule(RelativeLayout.ALIGN_PARENT_END)) { lp.addRule(RelativeLayout.ALIGN_PARENT_END, -1); rulesChanged = true }
                    newMarginEnd = edgeMarginPx
                    newMarginStart = 0
                    newGravity = Gravity.END
                } else {
                    if (hasRule(RelativeLayout.ALIGN_PARENT_END)) { lp.removeRule(RelativeLayout.ALIGN_PARENT_END); rulesChanged = true }
                    if (!hasRule(RelativeLayout.ALIGN_PARENT_START)) { lp.addRule(RelativeLayout.ALIGN_PARENT_START, -1); rulesChanged = true }
                    newMarginStart = edgeMarginPx
                    newMarginEnd = 0
                    newGravity = Gravity.START
                }
            }
            // 只有规则/边距/重力真的变了才写回；setter 每次都会 requestLayout，
            // 无条件写回会让 bind 后的 RecyclerView 反复重排、滚动位置漂移。
            if (rulesChanged || lp.marginStart != newMarginStart || lp.marginEnd != newMarginEnd ||
                time.gravity != newGravity
            ) {
                lp.marginStart = newMarginStart
                lp.marginEnd = newMarginEnd
                time.gravity = newGravity
                time.layoutParams = lp
            }
        }
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var displayFormatInput by remember { mutableStateOf(TextFieldValue(displayFormat)) }
            var timeFormatInput by remember { mutableStateOf(timeFormat) }
            var textSizeInputRaw by remember { mutableStateOf(textSize.toString()) }
            var isAlwaysCenteredInput by remember { mutableStateOf(isAlwaysCentered) }
            var keepInput by remember { mutableStateOf(keepNative) }
            var isAlwaysVisibleInput by remember { mutableStateOf(isAlwaysVisible) }
            var textColorLightInput by remember { mutableStateOf(textColorLight) }
            var textColorDarkInput by remember { mutableStateOf(textColorDark) }
            var isFocused by remember { mutableStateOf(false) }

            val insertPlaceholder = { placeholder: String ->
                val selection = displayFormatInput.selection
                val text = displayFormatInput.text
                if (isFocused) {
                    val newText = text.substring(0, selection.start) + placeholder + text.substring(selection.end)
                    val newSelection = TextRange(selection.start + placeholder.length)
                    displayFormatInput = TextFieldValue(newText, newSelection)
                } else {
                    val newText = text + placeholder
                    val newSelection = TextRange(newText.length)
                    displayFormatInput = TextFieldValue(newText, newSelection)
                }
            }

            AlertDialogContent(
                title = { Text("消息时间增强") },
                text = {
                    DefaultColumn(Modifier.verticalScroll(rememberScrollState())) {
                        TextField(
                            value = displayFormatInput,
                            onValueChange = { displayFormatInput = it },
                            label = { Text("显示格式模板") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { isFocused = it.isFocused }
                        )

                        Text("点击插入占位符:")

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            val placeholders = listOf(
                                $$"$time",
                                $$"$relativeTime",
                                $$"$type",
                                $$"$msgId",
                                $$"$msgSvrId",
                                $$"$mentionedUsers"
                            )
                            placeholders.forEach { ph ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.secondaryContainer)
                                        .clickable { insertPlaceholder(ph) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = ph,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }

                        TextField(
                            value = timeFormatInput,
                            onValueChange = { timeFormatInput = it },
                            label = { Text("时间格式") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        TextField(
                            value = textSizeInputRaw,
                            onValueChange = { textSizeInputRaw = it.filter { c -> c.isDigit() } },
                            label = { Text("字体大小") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )

                        WeColorField(label = "字体颜色 (亮色模式)", value = textColorLightInput,
                            onValueChange = { textColorLightInput = it },
                            modifier = Modifier.fillMaxWidth())

                        WeColorField(label = "字体颜色 (暗色模式)", value = textColorDarkInput,
                            onValueChange = { textColorDarkInput = it },
                            modifier = Modifier.fillMaxWidth())

                        ListItem(
                            modifier = Modifier.clickable {
                                isAlwaysCenteredInput = !isAlwaysCenteredInput
                            },
                            trailingContent = {
                                Switch(
                                    checked = isAlwaysCenteredInput,
                                    onCheckedChange = null
                                )
                            },
                            supportingContent = { Text("时间是否始终居中, 不根据发送方居左居右") },
                            headlineContent = { Text("时间居中显示") },
                        )
                        ListItem(
                            modifier = Modifier.clickable { keepInput = !keepInput },
                            headlineContent = { Text("保留微信原生时间") },
                            supportingContent = { Text("同时开启每条消息显示时，原生时间下方也会显示增强时间。") },
                            trailingContent = { Switch(checked = keepInput, onCheckedChange = null) }
                        )
                        ListItem(
                            modifier = Modifier.clickable {
                                isAlwaysVisibleInput = !isAlwaysVisibleInput
                            },
                            trailingContent = {
                                Switch(
                                    checked = isAlwaysVisibleInput,
                                    onCheckedChange = null
                                )
                            },
                            supportingContent = { Text("是否强制显示每条消息的时间") },
                            headlineContent = { Text("显示每条消息时间") },
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val textSizeInput = textSizeInputRaw.toIntOrNull()
                        if (textSizeInput == null || textSizeInput <= 0) {
                            showToast(context, "数字格式不正确!")
                            return@Button
                        }

                        displayFormat = displayFormatInput.text
                        timeFormat = timeFormatInput
                        textSize = textSizeInput
                        isAlwaysCentered = isAlwaysCenteredInput
                        keepNative = keepInput
                        isAlwaysVisible = isAlwaysVisibleInput
                        refreshTimes()
                        textColorLight = textColorLightInput
                        textColorDark = textColorDarkInput
                        onDismiss()
                    }) { Text("保存") }
                },
                dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
            )
        }
    }
}
