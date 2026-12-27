package com.binext.weavex.features.items.chat

import android.content.Context
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.os.Build
import android.text.Html
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.graphics.toColorInt
import androidx.core.graphics.withTranslation
import com.tencent.mm.ui.widget.MMNeat7extView
import dev.ujhhgtg.reflekt.reflekt
import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.dexkit.dsl.dexClass
import com.binext.weavex.features.api.core.WeMessageApi
import com.binext.weavex.features.api.core.models.MessageInfo
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.preferences.WePrefs
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.AppearanceSettingsColumn
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.AppearanceSettingsSegments
import com.binext.weavex.ui.content.AppearanceSettingsSwitch
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.isDarkMode
import com.binext.weavex.utils.strings.replaceEmojis
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.Markwon
import io.noties.markwon.MarkwonSpansFactory
import io.noties.markwon.core.spans.LastLineSpacingSpan
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tasklist.TaskListPlugin
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Heading
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph

@Feature(name = "Markdown 渲染", categories = ["聊天"], description = "渲染 Markdown 消息")
object MarkdownRendering : ClickableFeature(), IResolveDex {

    private const val TAG = "MarkdownRendering"

    private const val KEY_USE_MARKWON = "use_markwon"
    private const val KEY_COMPACT_HTML = "compact_html"
    private const val KEY_NO_TEXT_SIZING = "no_text_sizing"

    private lateinit var markwon: Markwon

    private external fun convertMarkdownToHtmlNative(markdown: String): String?

    // Apply a small compensation to the max width to prevent unnecessary text wrapping
    private const val MAX_WIDTH_BUFFER = 40

    override fun onEnable() {
        MMNeat7extView::class.reflekt()
            .firstMethod { name = "onDraw" }
            .hookBefore {
                runCatching {
                    val neatTextView = thisObject as? View ?: return@runCatching
                    if (!::markwon.isInitialized) {
                        markwon = buildMarkwon(neatTextView.context)
                    }

                    val origText = (neatTextView.reflekt()
                        .firstFieldOrNull {
                            type = CharSequence::class
                            superclass()
                        }?.get() as? CharSequence)?.toString() ?: return@runCatching
                    if (origText.isBlank()) return@runCatching
                    val processedText = origText.replaceEmojis()

                    val tag = neatTextView.tag ?: return@runCatching
                    val msgInfoObj: Any = run {
                        val fMsgInfoWrapper = tag.reflekt()
                            .firstFieldOrNull {
                                type = classMsgInfoWrapper.clazz
                                superclass()
                            }

                        if (fMsgInfoWrapper != null) {
                            val msgInfoWrapper = fMsgInfoWrapper.get() ?: return@runCatching
                            msgInfoWrapper.reflekt()
                                .firstFieldOrNull { superclass() }
                                ?.get()
                                ?.reflekt()
                                ?.firstFieldOrNull { type = WeMessageApi.classMsgInfo.clazz }
                                ?.get() ?: return@runCatching
                        } else {
                            tag.reflekt()
                                .firstFieldOrNull {
                                    type = WeMessageApi.classMsgInfo.clazz
                                    superclass()
                                }?.get() ?: return@runCatching
                        }
                    }

                    val msgInfo = MessageInfo(msgInfoObj)
                    if (!(msgInfo.type?.isText ?: false)) return@runCatching
                    val isSelfSender = msgInfo.isSelfSender

                    val canvas = args[0] as? Canvas ?: return@runCatching
                    val context = neatTextView.context

                    val isDarkMode = context.isDarkMode

                    val textPaint = TextPaint().apply {
                        color =
                            if (isDarkMode && !isSelfSender) "#CDCDCD".toColorInt() else "#282828".toColorInt()

                        val spSize = 17f
                        textSize = TypedValue.applyDimension(
                            TypedValue.COMPLEX_UNIT_SP,
                            spSize,
                            context.resources.displayMetrics
                        )

                        isAntiAlias = true
                        typeface = Typeface.DEFAULT
                    }

                    // Respecting bubble constraints
                    val horizontalPadding = neatTextView.paddingLeft + neatTextView.paddingRight
                    val maxWidth = neatTextView.width - horizontalPadding + MAX_WIDTH_BUFFER

                    if (maxWidth <= 0) return@runCatching

                    if (WePrefs.getBoolOrFalse(KEY_USE_MARKWON)) {
                        drawMarkdownWithMarkwon(
                            canvas,
                            processedText,
                            neatTextView.paddingLeft.toFloat(),
                            neatTextView.paddingTop.toFloat(),
                            maxWidth,
                            textPaint
                        )
                        try {
                            // 仅当原方法返回 void 时才设置 result = null
                            if (method is java.lang.reflect.Method) {
                                val returnType = (method as java.lang.reflect.Method).returnType
                                if (returnType == Void.TYPE) {
                                    result = null
                                }
                            }
                        } catch (e: Throwable) {
                            // 兜底异常捕获，防止单条 Hook 异常导致微信主线程崩溃
                        }
                    } else {
                        val html = convertMarkdownToHtmlNative(processedText)

                        if (html != null) {
                            drawHtmlOnCanvas(
                                canvas,
                                html,
                                neatTextView.paddingLeft.toFloat(),
                                neatTextView.paddingTop.toFloat(),
                                maxWidth,
                                textPaint
                            )
                            try {
                                // 仅当原方法返回 void 时才设置 result = null
                                if (method is java.lang.reflect.Method) {
                                    val returnType = (method as java.lang.reflect.Method).returnType
                                    if (returnType == Void.TYPE) {
                                        result = null
                                    }
                                }
                            } catch (e: Throwable) {
                                // 兜底异常捕获，防止单条 Hook 异常导致微信主线程崩溃
                            }
                        } else {
                            WeLogger.e(TAG, "convertMarkdownToHtmlNative returned nullptr, falling back to original rendering")
                        }
                    }
                }.onFailure {
                    WeLogger.e(TAG, "onDraw hook failed", it)
                }
            }
    }

    private fun drawMarkdownWithMarkwon(
        canvas: Canvas,
        markdownString: String,
        x: Float,
        y: Float,
        maxWidth: Int,
        textPaint: TextPaint
    ) {
        val node = markwon.parse(markdownString)
        val spanned = markwon.render(node)
        val staticLayout = buildStaticLayout(spanned, textPaint, maxWidth)

        canvas.withTranslation(x, y) {
            staticLayout.draw(this)
        }
    }

    private fun drawHtmlOnCanvas(
        canvas: Canvas,
        htmlString: String,
        x: Float,
        y: Float,
        maxWidth: Int,
        textPaint: TextPaint
    ) {
        var spanned = Html.fromHtml(
            htmlString,
            if (WePrefs.getBoolOrFalse(KEY_COMPACT_HTML))
                Html.FROM_HTML_MODE_COMPACT
            else Html.FROM_HTML_MODE_LEGACY
        )

        if (WePrefs.getBoolOrFalse(KEY_NO_TEXT_SIZING)) {
            spanned = SpannableStringBuilder(spanned)

            val relativeSpans = spanned.getSpans(
                0, spanned.length,
                RelativeSizeSpan::class.java
            )
            for (span in relativeSpans) {
                spanned.removeSpan(span)
            }

            val absoluteSpans = spanned.getSpans(
                0, spanned.length,
                AbsoluteSizeSpan::class.java
            )
            for (span in absoluteSpans) {
                spanned.removeSpan(span)
            }
        }

        val staticLayout = buildStaticLayout(spanned, textPaint, maxWidth)

        canvas.withTranslation(x, y) {
            staticLayout.draw(this)
        }
    }

    private fun buildStaticLayout(spanned: Spanned, textPaint: TextPaint, maxWidth: Int): StaticLayout {
        return StaticLayout.Builder
            .obtain(spanned, 0, spanned.length, textPaint, maxWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.1f)
            .setIncludePad(true)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE)
                }
            }
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
    }

    private fun buildMarkwon(context: Context): Markwon {
        return Markwon.builder(context)
            .usePlugin(object : AbstractMarkwonPlugin() {
                override fun configureSpansFactory(builder: MarkwonSpansFactory.Builder) {
                    if (WePrefs.getBoolOrFalse(KEY_NO_TEXT_SIZING)) {
                        builder.setFactory(Heading::class.java) { _, _ ->
                            StyleSpan(Typeface.BOLD)
                        }
                    }
                    builder.setFactory(Paragraph::class.java) { _, _ ->
                        LastLineSpacingSpan(0)
                    }
                    builder.setFactory(BulletList::class.java) { _, _ ->
                        LastLineSpacingSpan(0)
                    }
                    builder.setFactory(OrderedList::class.java) { _, _ ->
                        LastLineSpacingSpan(0)
                    }
                    builder.setFactory(BlockQuote::class.java) { _, _ ->
                        LastLineSpacingSpan(0)
                    }
                }
            })
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(TablePlugin.create {})
            .usePlugin(TaskListPlugin.create(context))
            .build()
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            AlertDialogContent(
                title = { Text("Markdown 渲染") },
                text = {
                    AppearanceSettingsColumn {
                        var useMarkwon by remember { mutableStateOf(WePrefs.getBoolOrFalse(KEY_USE_MARKWON)) }
                        var noTextSizing by remember { mutableStateOf(WePrefs.getBoolOrFalse(KEY_NO_TEXT_SIZING)) }
                        var compactHtml by remember { mutableStateOf(WePrefs.getBoolOrFalse(KEY_COMPACT_HTML)) }
                        AppearanceSettingsSection("解析与渲染引擎") {
                            AppearanceSettingsSegments(
                                options = listOf("markdown-rs", "Markwon"),
                                selectedIndex = if (useMarkwon) 1 else 0,
                            ) {
                                useMarkwon = it == 1
                                WePrefs.putBool(KEY_USE_MARKWON, useMarkwon)
                            }
                            Text(
                                if (useMarkwon) "使用 Markwon 直接渲染 Markdown"
                                else "使用 markdown-rs 解析并转换为 HTML",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        AppearanceSettingsSection("显示") {
                            AppearanceSettingsSwitch(
                                "禁止改变字体大小", noTextSizing, "保留标题等元素原来的字号",
                            ) {
                                noTextSizing = it
                                WePrefs.putBool(KEY_NO_TEXT_SIZING, it)
                            }
                            AppearanceSettingsSwitch(
                                "紧凑 HTML 渲染", compactHtml, "markdown-rs 分段时只换一行",
                                enabled = !useMarkwon,
                            ) {
                                compactHtml = it
                                WePrefs.putBool(KEY_COMPACT_HTML, it)
                            }
                        }
                    }
                },
                confirmButton = { Button(onDismiss) { Text("关闭") } }
            )
        }
    }

    private val classMsgInfoWrapper by dexClass {
        matcher {
            usingEqStrings("other", "null cannot be cast to non-null type com.tencent.mm.storage.MsgInfo")
        }
    }
}
