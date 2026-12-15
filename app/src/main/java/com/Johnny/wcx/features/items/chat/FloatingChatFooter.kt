package com.Johnny.wcx.features.items.chat

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.material3.ListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.tencent.mm.pluginsdk.ui.chat.ChatFooter
import com.tencent.mm.pluginsdk.ui.chat.ChattingScrollLayout
import com.tencent.mm.ui.chatting.ChattingUI
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import dev.ujhhgtg.reflekt.reflekt
import com.Johnny.wcx.features.core.ClickableFeature
import com.Johnny.wcx.features.core.Feature
import com.Johnny.wcx.features.core.ILateAttach
import com.Johnny.wcx.preferences.WePrefs.Companion.prefOption
import com.Johnny.wcx.ui.content.AlertDialogContent
import com.Johnny.wcx.ui.content.Button
import com.Johnny.wcx.ui.content.DefaultColumn
import com.Johnny.wcx.ui.content.TextButton
import com.Johnny.wcx.ui.utils.findViewWhich
import com.Johnny.wcx.ui.utils.showComposeDialog
import com.Johnny.wcx.utils.WeLogger
import com.Johnny.wcx.utils.HostInfo
import com.Johnny.wcx.utils.android.getTopMostActivity
import com.Johnny.wcx.utils.android.isDarkMode
import com.Johnny.wcx.utils.android.runOnUiThread
import kotlin.math.roundToInt

@Feature(
    name = "悬浮输入框",
    categories = ["界面美化"],
    description = "将聊天输入框改为悬浮卡片形式, 带有圆角、阴影和侧边距"
)
object FloatingChatFooter : ClickableFeature(), ILateAttach {

    private const val TAG = "FloatingChatFooter"
    private const val CHAT_CONTENT_ID = 0x7f0a0f7a
    private const val CHAT_LIST_ID = 0x7f0a1053

    private const val DEFAULT_CORNER_RADIUS = 20
    private const val DEFAULT_SIDE_MARGIN = 12
    private const val DEFAULT_BOTTOM_GAP = 6
    private const val DEFAULT_ELEVATION = 8

    private const val MIN_CORNER_RADIUS = 0
    private const val MAX_CORNER_RADIUS = 32
    private const val MIN_SIDE_MARGIN = 0
    private const val MAX_SIDE_MARGIN = 32
    private const val MIN_BOTTOM_GAP = 0
    private const val MAX_BOTTOM_GAP = 24
    private const val MIN_ELEVATION = 0
    private const val MAX_ELEVATION = 16

    private var cornerRadiusDp by prefOption("floating_chat_footer_corner_radius", DEFAULT_CORNER_RADIUS)
    private var sideMarginDp by prefOption("floating_chat_footer_side_margin", DEFAULT_SIDE_MARGIN)
    private var bottomGapDp by prefOption("floating_chat_footer_bottom_gap", DEFAULT_BOTTOM_GAP)
    private var backgroundTransparency by prefOption("floating_chat_footer_background_transparency", 0)
    private var liquidGlass by prefOption("floating_chat_footer_liquid_glass", false)
    private var glassTransparency by prefOption("floating_chat_footer_glass_transparency", 82)
    private val glassEnabled: Boolean
        get() = liquidGlass && Build.VERSION.SDK_INT >= 31
    private val surfaceTransparency: Int
        get() = (if (glassEnabled) glassTransparency else backgroundTransparency).coerceIn(0, 100)
    private var elevationDp by prefOption("floating_chat_footer_elevation", DEFAULT_ELEVATION)

    // 使用微信保留的 getter，避免绑定 8.0.80 的混淆字段名或资源 ID。
    private val appPanelGetter by lazy {
        runCatching { ChatFooter::class.java.getMethod("getAppPanel") }.getOrNull()
    }

    override fun onEnable() {
        val reflekt = ChatFooter::class.reflekt()

        // Outline + elevation can be set immediately after construction (no LayoutParams needed).
        //
        // 不能用 ChatFooter::class.constructor：reflekt 默认按「无参构造器」匹配，而 ChatFooter
        // 只有 (Context, AttributeSet) / (Context, AttributeSet, int)，会抛
        // "No constructor matching conditions" —— onEnable 直接失败，整个悬浮输入框就不生效。
        // 这里直接遍历所有构造器逐个挂（和聊天工具栏那次踩的是同一个坑）。
        runCatching {
            ChatFooter::class.java.declaredConstructors.forEach { ctor ->
                runCatching {
                    XposedBridge.hookMethod(
                        ctor,
                        object : XC_MethodHook() {
                            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                                (param.thisObject as? ChatFooter)?.let(::applyDrawingStyle)
                            }
                        },
                    )
                }
            }
        }.onFailure { com.Johnny.wcx.utils.WeLogger.w(TAG, "挂 ChatFooter 构造器失败", it) }

        // Side margins must wait until onAttachedToWindow: LayoutParams is set by the parent
        // ViewGroup (ChattingScrollLayout) when it calls addView(), which happens after the
        // constructor returns. It is guaranteed to be non-null by the time the view attaches.
        runCatching {
            reflekt.firstMethod { name = "onAttachedToWindow" }.hookAfter {
                val footer = thisObject as ChatFooter
                applySideMargins(footer)
                watchBottomGap(footer)
            }
        }.onFailure { com.Johnny.wcx.utils.WeLogger.w(TAG, "挂 onAttachedToWindow 失败", it) }

        // Notification jump (and other non-standard entry paths) can bypass the normal
        // ChatFooter creation lifecycle. Re-check on every ChattingUI.onResume and re-apply
        // the floating style if the footer exists but hasn't been styled yet.
        runCatching {
            ChattingUI::class.reflekt().firstMethod { name = "onResume" }.hookAfter {
                val activity = thisObject as? ChattingUI ?: return@hookAfter
                val footer = findChatFooter(activity) ?: return@hookAfter
                applyDrawingStyle(footer)
                applySideMargins(footer)
                watchBottomGap(footer)
            }
        }.onFailure { com.Johnny.wcx.utils.WeLogger.w(TAG, "挂 ChattingUI.onResume 失败", it) }

        // footer 销毁时摘掉逐帧监听，否则会话关掉后监听仍挂在游离 observer 上空转
        runCatching {
            ChatFooter::class.reflekt().firstMethod { name = "onDetachedFromWindow" }.hookAfter {
                (thisObject as? ChatFooter)?.let { unwatchBottomGap(it) }
            }
        }.onFailure { com.Johnny.wcx.utils.WeLogger.w(TAG, "挂 onDetachedFromWindow 失败", it) }
    }

    /**
     * 装载完成后的补挂（见 [ILateAttach]）：v349 起装载在后台线程进行，冷启动时
     * ChatFooter 可能先于我们的 hook 建好。这里给已经创建的输入框补上样式和监听。
     */
    override fun onLoaderReady() {
        if (!isActive) return
        runCatching {
            val activity = getTopMostActivity() ?: return@runCatching
            // 只在聊天页做遍历：首页等其他页面的视图树不扫（避免无谓的主线程开销）。
            if (!activity.javaClass.name.contains("Chatting")) return@runCatching
            val footer = findChatFooter(activity) ?: return@runCatching
            applyDrawingStyle(footer)
            applySideMargins(footer)
            watchBottomGap(footer)
            WeLogger.i(TAG, "late attach: applied floating style to existing footer (${activity.javaClass.simpleName})")
        }.onFailure { WeLogger.w(TAG, "onLoaderReady failed", it) }
    }

    /** Sets the outline provider, corner clipping, and elevation — all drawing properties
     *  that don't require LayoutParams. Safe to call from the constructor hook. */
    private fun applyDrawingStyle(footer: ChatFooter) {
        val density = footer.resources.displayMetrics.density
        // getOutline 每帧都调用，先把 dp 换算成像素快照，不要在里面读 MMKV。
        val radiusPx = cornerRadiusDp * density

        footer.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val height = view.height.coerceAtLeast(1)
                val bottom = (watchedGap[footer]?.outlineBottom ?: height).coerceIn(1, height)
                outline.setRoundRect(0, 0, view.width.coerceAtLeast(1), bottom, radiusPx)
                if (watchedGap[footer]?.background?.isTranslucent == true) outline.alpha = 0f
            }
        }
        footer.clipToOutline = true
        footer.elevation = elevationDp * density
        WeLogger.d(TAG, "applied drawing style: corner=${cornerRadiusDp}dp elev=${elevationDp}dp")
    }

    /** 当前窗口是否正在显示输入法（API 30 以下拿不到，返回 false 走「按位移判断」的旧分支）。 */
    private fun isImeVisible(view: View): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 30) return false
        val insets = view.rootWindowInsets ?: return false
        return try {
            insets.isVisible(android.view.WindowInsets.Type.ime())
        } catch (t: Throwable) {
            false
        }
    }

    /** Applies left/right margins so the footer appears as a floating card inset from the
     *  screen edges. Called from onAttachedToWindow where LayoutParams is guaranteed non-null. */
    private fun applySideMargins(footer: ChatFooter) {
        val lp = footer.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val sideMarginPx = (sideMarginDp * footer.resources.displayMetrics.density).toInt()
        if (lp.leftMargin == sideMarginPx && lp.rightMargin == sideMarginPx) return
        lp.leftMargin = sideMarginPx
        lp.rightMargin = sideMarginPx
        footer.requestLayout()
    }

    private class FooterGlassBackground : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val capture = Rect()
        private val section = RectF()
        private val outerClip = android.graphics.Path()
        private val sendBounds = RectF()
        private val sendPiece = RectF()
        private val footerPosition = IntArray(2)
        private val sendPosition = IntArray(2)
        private var sendTint = Color.TRANSPARENT
        private val rim = FloatingChatGlassRim()
        private var backdrop: FloatingChatBackdrop? = null
        private var sourceHost: ViewGroup? = null
        private var surfaceColor = Color.TRANSPARENT
        private var visibleBottom = 0
        private var panelExpanded = false
        private var radius = 0f
        private var density = 1f

        fun update(footer: ChatFooter, color: Int, visible: Int, expanded: Boolean) {
            if (Build.VERSION.SDK_INT < 31) return
            val parent = footer.parent as? ViewGroup
            val existingSource = backdrop?.source?.takeIf { sourceHost === parent && it.isAttachedToWindow }
            val source = (existingSource ?: parent?.findViewById<View>(CHAT_CONTENT_ID)
                ?: parent?.findViewWhich { it.javaClass.name == "com.tencent.mm.pluginsdk.ui.chat.ChattingContent" })
                ?.takeIf { FloatingChatBackdrop.canSample(footer, it) }
            sourceHost = parent
            // 壁纸可能在输入条挂载后才出现，因此源或壁纸换了就重建这一帧的采样层。
            val wallpaper = source?.let(FloatingChatBackdrop::findWallpaper)
            val updateSource = backdrop?.source !== source || backdrop?.wallpaper !== wallpaper
            if (updateSource) backdrop = source?.let { FloatingChatBackdrop(footer, it, wallpaper) }

            val scale = footer.resources.displayMetrics.density
            val corner = cornerRadiusDp * scale
            val updateGeometry = visibleBottom != visible || panelExpanded != expanded || radius != corner ||
                density != scale || surfaceColor != color
            visibleBottom = visible
            panelExpanded = expanded
            radius = corner
            density = scale
            surfaceColor = color
            if (updateGeometry || updateSource || backdrop?.needsUpdate() == true) invalidateSelf()
        }

        fun updateSend(footer: ChatFooter, button: Button?, dark: Boolean) {
            sendPiece.setEmpty()
            val tint = if (button == null) Color.TRANSPARENT else {
                // 与输入栏共用背景采样，按钮仅用中性色保证文字对比度。
                footer.getLocationInWindow(footerPosition)
                button.getLocationInWindow(sendPosition)
                val x = (sendPosition[0] - footerPosition[0]).toFloat()
                val y = (sendPosition[1] - footerPosition[1]).toFloat()
                sendPiece.set(x, y, x + button.width, y + button.height)
                when {
                    !button.isEnabled -> if (dark) 0xB02C2C2C.toInt() else 0xB0EEEEEE.toInt()
                    button.isPressed -> if (dark) 0xBD181818.toInt() else 0xA8E2E2E2.toInt()
                    else -> if (dark) 0xA6242424.toInt() else 0x8CFFFFFF.toInt()
                }
            }
            if (sendBounds != sendPiece || sendTint != tint) {
                sendBounds.set(sendPiece)
                sendTint = tint
                invalidateSelf()
            }
        }

        fun release() {
            sendBounds.setEmpty()
            backdrop = null
            sourceHost = null
        }

        override fun draw(canvas: Canvas) {
            if (Build.VERSION.SDK_INT < 31 || bounds.isEmpty) return
            val bottom = minOf(bounds.bottom, bounds.top + visibleBottom)
            if (bottom <= bounds.top) return
            // 展开面板后使用同一个外轮廓，输入条与面板之间没有圆角或高光接缝。
            capture.set(bounds.left, bounds.top, bounds.right, bottom)
            backdrop?.record(canvas, capture)
            section.set(capture)
            val corner = minOf(radius, section.width() / 2f, section.height() / 2f)
            val refracted = backdrop?.draw(canvas, section, corner, glass = true, softBlur = panelExpanded) == true
            paint.color = surfaceColor
            canvas.drawRoundRect(section, corner, corner, paint)
            if (refracted) rim.draw(canvas, section, corner, density)
            sendPiece.set(sendBounds)
            if (!sendPiece.isEmpty && sendPiece.intersect(section)) {
                val sendRadius = minOf(10f * density, sendPiece.width() / 2f, sendPiece.height() / 2f)
                val save = canvas.save()
                outerClip.rewind()
                outerClip.addRoundRect(section, corner, corner, android.graphics.Path.Direction.CW)
                canvas.clipPath(outerClip)
                val sampled = backdrop?.draw(canvas, sendPiece, sendRadius, glass = true) == true
                paint.color = sendTint
                canvas.drawRoundRect(sendPiece, sendRadius, sendRadius, paint)
                if (sampled) rim.draw(canvas, sendPiece, sendRadius, density)
                canvas.restoreToCount(save)
            }
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private class FooterBackground(footer: ChatFooter) {
        private val shadow = FloatingChatShadow(footer)
        private val nativeSurface = FloatingChatNativeSurface()
        private val fill = ColorDrawable()
        private val glassFill = FooterGlassBackground()
        private data class InputSurface(val dark: Boolean, val voiceButton: Boolean, val background: StateListDrawable)

        private data class SendSurface(
            val dark: Boolean,
            val useGlass: Boolean,
            val background: StateListDrawable?,
            val textColors: ColorStateList,
            val nativeTextColors: ColorStateList,
            val nativeTint: ColorStateList?,
        )

        private var visibleSend: Button? = null
        private val sendSurfaces = java.util.WeakHashMap<Button, SendSurface>()
        private val quoteSurfaces = java.util.WeakHashMap<ViewGroup, Pair<Boolean, Drawable>>()
        private val inputSurfaces = java.util.WeakHashMap<TextView, InputSurface>()
        private val pressFeedback = java.util.WeakHashMap<View, RippleDrawable>()
        private val panelBackgroundImages = java.util.WeakHashMap<ImageView, Drawable>()
        var isTranslucent = false
            private set

        fun apply(footer: ChatFooter, appPanel: View?, outlineBottom: Int?) {
            val useGlass = glassEnabled
            val transparency = surfaceTransparency
            if (!useGlass && transparency == 0) {
                restore(footer)
                return
            }
            val dark = footer.context.isDarkMode
            val density = footer.resources.displayMetrics.density
            val opacity = (100 - transparency) * 255 / 100
            val color = (opacity shl 24) or (if (dark) 0x242424 else 0xFFFFFF)
            val visibleBottom = (outlineBottom ?: footer.height).coerceIn(0, footer.height)
            val radius = minOf(cornerRadiusDp * density, footer.width / 2f, visibleBottom / 2f)
            shadow.update(listOf(FloatingChatShadow.Piece(
                RectF(0f, 0f, footer.width.toFloat(), visibleBottom.toFloat()), radius,
            )), elevationDp)
            val panelTop = appPanel?.takeIf { it.isShown && it.height > 0 }
                ?.let { findPanelTop(footer, it) }
                ?: findEmojiPanelTop(footer, footer, 0f, visibleBottom, allowGeometry = appPanel?.isShown != true)
            if (useGlass) {
                glassFill.update(footer, color, visibleBottom, panelTop != null)
                nativeSurface.updateBackground(footer, glassFill)
            } else {
                glassFill.release()
                if (fill.color != color) fill.color = color
                nativeSurface.updateBackground(footer, fill)
            }
            nativeSurface.clearForeground(footer)
            if (!isTranslucent) {
                isTranslucent = true
                footer.invalidateOutline()
            }
            val toolbarHeight = panelTop ?: (84 * density).roundToInt()
            val hasQuote = runCatching { footer.lastQuoteMsgId > 0L }.getOrDefault(false)
            visibleSend = null
            updateChildren(footer, footer, 0, toolbarHeight, appPanel, inPanel = false, dark = dark, hasQuote = hasQuote)
            if (useGlass) glassFill.updateSend(footer, visibleSend, dark)
            visibleSend = null
        }

        private fun updateChildren(
            footer: ChatFooter,
            group: ViewGroup,
            parentTop: Int,
            toolbarHeight: Int,
            appPanel: View?,
            inPanel: Boolean,
            dark: Boolean,
            hasQuote: Boolean,
        ) {
            for (index in 0 until group.childCount) {
                val view = group.getChildAt(index)
                if (view.visibility != View.VISIBLE || view.width == 0 || view.height == 0) continue
                val top = parentTop + view.top - group.scrollY
                val name = view.javaClass.simpleName
                val wide = view.width >= footer.width * 0.55f
                val knownPanel = view === appPanel ||
                    (wide && (name.contains("SmileyPanel") || name.contains("EmojiPanel")))
                val panel = inPanel || knownPanel ||
                    (view is ViewGroup && wide && top >= toolbarHeight * 0.58f &&
                        view.height >= toolbarHeight)
                if (!inPanel && !knownPanel && view is ViewGroup && isQuotePreview(view, hasQuote)) {
                    // 引用区共用外层玻璃，保留文字和关闭按钮，只替换自身底板。
                    val cached = quoteSurfaces[view]
                    val background = if (cached?.first == dark) cached.second else {
                        val surface = fieldShape(view, if (dark) 0x0FFFFFFF else 0x08000000,
                            if (dark) 0x32FFFFFF else 0x25000000)
                        quoteSurfaces[view] = dark to surface
                        surface
                    }
                    nativeSurface.updateBackground(view, background)
                    continue
                }
                if (panel) {
                    // 面板只接管底板和贯穿整行的容器，保留表情位、分页及功能图标的交互。
                    if (wide || view === appPanel) {
                        nativeSurface.updateBackground(view, null)
                        nativeSurface.clearForeground(view)
                        if (index == 0 && view is ImageView && !view.isClickable && !view.isFocusable &&
                            view.contentDescription.isNullOrEmpty() &&
                            view.width >= group.width && view.height >= group.height
                        ) {
                            view.drawable?.let { original ->
                                panelBackgroundImages[view] = original
                                view.setImageDrawable(null)
                            }
                        }
                        if (view is ViewGroup) {
                            updateChildren(footer, view, top, toolbarHeight, appPanel, true, dark, hasQuote)
                        }
                    }
                } else if (top < toolbarHeight) {
                    if (view is Button && ChatFooterHooks.isSendButton(view)) {
                        visibleSend = view
                        applySendSurface(view, dark, glassEnabled)
                        continue
                    }
                    if (view is Button && !isVoiceRecordButton(view)) {
                        // 未识别的文字按钮保留成对的原生底色和文字。
                        restoreSendSurface(view)
                        nativeSurface.restore(view)
                        continue
                    }
                    val control = view is TextView || view is ImageView
                    val eligible = view is ViewGroup || control || !view.isClickable
                    if (eligible) {
                        val background = when {
                            view is EditText -> inputSurface(view, dark, voiceButton = false)
                            view is TextView && isVoiceRecordButton(view) -> inputSurface(view, dark, voiceButton = true)
                            control && view.isClickable -> {
                                pressFeedback.getOrPut(view) {
                                    val pressed = ColorStateList.valueOf(if (dark) 0x26FFFFFF else 0x19000000)
                                    val mask = GradientDrawable().apply {
                                        setColor(Color.WHITE)
                                        cornerRadius = 10 * view.resources.displayMetrics.density
                                    }
                                    RippleDrawable(pressed, null, mask)
                                }
                            }
                            else -> null
                        }
                        nativeSurface.updateBackground(view, background)
                        nativeSurface.clearForeground(view)
                    }
                    if (view is ViewGroup) {
                        updateChildren(footer, view, top, toolbarHeight, appPanel, false, dark, hasQuote)
                    }
                }
            }
        }

        private fun isQuotePreview(view: ViewGroup, hasQuote: Boolean): Boolean {
            val name = view.javaClass.simpleName.lowercase()
            val id = ChatFooterHooks.resourceEntryName(view).orEmpty()
            if (name.contains("quotepreview") || name.contains("refermsgview") ||
                id.contains("quote_preview") || id.contains("refer_msg")
            ) return true
            if (!hasQuote || view.height > 96 * view.resources.displayMetrics.density) return false
            // 混淆后资源名可能丢失。仅在有引用时识别同时带摘要和关闭图标的独立容器。
            if (view.findViewWhich<TextView> {
                    it is EditText || (it is TextView && (isVoiceRecordButton(it) || ChatFooterHooks.isSendButton(it)))
                } != null
            ) return false
            return view.findViewWhich<TextView> {
                it is TextView && it.isShown && !it.text.isNullOrBlank()
            } != null && view.findViewWhich<ImageView> {
                it is ImageView && it.isShown && it.width in 1 until view.width / 3 &&
                    (it.isClickable || (it.parent as? View)?.isClickable == true)
            } != null
        }

        private fun applySendSurface(view: Button, dark: Boolean, useGlass: Boolean) {
            val previous = sendSurfaces[view]
            val surface = if (previous?.dark == dark && previous.useGlass == useGlass && view.textColors === previous.textColors &&
                view.backgroundTintList == null
            ) previous else {
                val background = if (useGlass) null else StateListDrawable().apply {
                    addState(intArrayOf(-android.R.attr.state_enabled),
                        fieldShape(view, if (dark) 0xDA3A4540.toInt() else 0xDDE0E5E2.toInt(), Color.TRANSPARENT))
                    addState(intArrayOf(android.R.attr.state_pressed),
                        fieldShape(view, if (dark) 0xF0365346.toInt() else 0xEBCADBD0.toInt(), 0x50688875))
                    addState(intArrayOf(),
                        fieldShape(view, if (dark) 0xE8364640.toInt() else 0xE8E2EBE5.toInt(), 0x40688875))
                }
                val colors = ColorStateList(
                    arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                    intArrayOf(
                        if (dark) 0xFFC9C9C9.toInt() else 0xFF454545.toInt(),
                        if (dark) 0xFFF8F8F8.toInt() else 0xFF181818.toInt(),
                    ),
                )
                SendSurface(
                    dark, useGlass, background, colors,
                    if (previous != null && view.textColors === previous.textColors) previous.nativeTextColors else view.textColors,
                    view.backgroundTintList ?: previous?.nativeTint,
                ).also { sendSurfaces[view] = it }
            }
            if (view.backgroundTintList != null) view.backgroundTintList = null
            if (view.textColors !== surface.textColors) view.setTextColor(surface.textColors)
            nativeSurface.updateBackground(view, surface.background)
            nativeSurface.clearForeground(view)
        }

        private fun restoreSendSurface(view: Button) {
            val surface = sendSurfaces.remove(view) ?: return
            if (view.textColors === surface.textColors) view.setTextColor(surface.nativeTextColors)
            if (view.backgroundTintList == null) view.backgroundTintList = surface.nativeTint
        }

        private fun fieldShape(view: View, fill: Int, stroke: Int): GradientDrawable {
            val density = view.resources.displayMetrics.density
            return GradientDrawable().apply {
                cornerRadius = 10f * density
                setColor(fill)
                setStroke(density.roundToInt().coerceAtLeast(1), stroke)
            }
        }

        private fun isVoiceRecordButton(view: TextView): Boolean {
            // 微信会在录音时改写文案，同一控件沿用首次识别的外观。
            if (inputSurfaces[view]?.voiceButton == true) return true
            val label = view.text?.filterNot { it.isWhitespace() }?.toString()
            return when (label?.lowercase()) {
                "按住说话", "按住讲话", "按住說話", "按住講話", "holdtotalk", "holdtospeak" -> true
                else -> false
            }
        }

        private fun inputSurface(view: TextView, dark: Boolean, voiceButton: Boolean): Drawable {
            inputSurfaces[view]?.takeIf { it.dark == dark && it.voiceButton == voiceButton }
                ?.let { return it.background }
            val background = StateListDrawable().apply {
                addState(
                    intArrayOf(if (voiceButton) android.R.attr.state_pressed else android.R.attr.state_focused),
                    fieldShape(view, if (dark) 0x1FFFFFFF else 0x0D000000, if (dark) 0x3DFFFFFF else 0x29000000),
                )
                addState(
                    intArrayOf(),
                    fieldShape(view, if (dark) 0x12FFFFFF else 0x08000000, if (dark) 0x24FFFFFF else 0x17000000),
                )
            }
            inputSurfaces[view] = InputSurface(dark, voiceButton, background)
            return background
        }

        private fun findEmojiPanelTop(
            footer: ChatFooter,
            group: ViewGroup,
            offset: Float,
            visibleBottom: Int,
            allowGeometry: Boolean,
        ): Int? {
            val density = footer.resources.displayMetrics.density
            if (visibleBottom < 120 * density) return null
            var first: Int? = null
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i) as? ViewGroup ?: continue
                if (child.visibility != View.VISIBLE || child.width < footer.width * 0.55f ||
                    child.height < 68 * density
                ) continue
                val top = offset + child.y - group.scrollY
                if (top >= visibleBottom) continue
                val type = child.javaClass.simpleName
                val isPanel = type.contains("SmileyPanel") || type.contains("EmojiPanel") ||
                    (allowGeometry && child.height >= 140 * density && top in (30f * density)..(110f * density))
                val candidate = if (isPanel && top > 0f) {
                    top.roundToInt()
                } else {
                    findEmojiPanelTop(footer, child, top, visibleBottom, allowGeometry)
                }
                if (candidate != null && (first == null || candidate < first)) first = candidate
            }
            return first
        }

        private fun findPanelTop(footer: ChatFooter, panel: View): Int? {
            var child = panel
            var top = 0f
            while (child !== footer) {
                val parent = child.parent as? View ?: return null
                top += child.y - parent.scrollY
                child = parent
            }
            return top.roundToInt().takeIf { it > 0 }
        }

        fun restore(footer: ChatFooter) {
            shadow.clear()
            if (!isTranslucent) return
            nativeSurface.restore()
            glassFill.release()
            panelBackgroundImages.forEach { (view, original) ->
                if (view.drawable == null) view.setImageDrawable(original)
            }
            panelBackgroundImages.clear()
            pressFeedback.clear()
            inputSurfaces.clear()
            quoteSurfaces.clear()
            sendSurfaces.keys.toList().forEach(::restoreSendSurface)
            isTranslucent = false
            footer.invalidateOutline()
        }
    }

    private class WatchedGap(val observer: ViewTreeObserver, footer: ChatFooter) {
        val background = FooterBackground(footer)
        lateinit var preDraw: ViewTreeObserver.OnPreDrawListener
        lateinit var onLayout: View.OnLayoutChangeListener
        var gap = 0
        var outlineBottom: Int? = null
        var appPanel: View? = null
        var appPanelLookupFailed = false
        var overlap: ContentOverlap? = null
        var firstDraw = true
    }

    private class ContentOverlap(val list: View) {
        var originalTopMargin = 0
        var appliedTopMargin: Int? = null
        var originalBottomPadding = list.paddingBottom
        var appliedBottomPadding: Int? = null
    }

    private val watchedGap = java.util.WeakHashMap<ChatFooter, WatchedGap>()

    internal fun bottomOverlayHeight(footer: ChatFooter): Int {
        val state = watchedGap[footer] ?: return 0
        val overlap = state.overlap ?: return 0
        val topMargin = overlap.appliedTopMargin ?: return 0
        return overlap.originalTopMargin - topMargin + state.gap
    }

    private fun appPanelBottom(footer: ChatFooter, state: WatchedGap): Int? {
        if (state.appPanelLookupFailed) return null
        val panel = state.appPanel ?: runCatching { appPanelGetter?.invoke(footer) as? View }
            .onFailure {
                state.appPanelLookupFailed = true
                WeLogger.w(TAG, "读取微信加号面板失败", it)
            }
            .getOrNull()?.also { state.appPanel = it } ?: return null
        if (panel.height <= 0) return null
        var child = panel
        var bottom = panel.height.toFloat()
        while (child !== footer) {
            if (child.visibility != View.VISIBLE) return null
            val parent = child.parent as? View ?: run {
                state.appPanel = null
                return null
            }
            bottom += child.y - parent.scrollY
            child = parent
        }
        return bottom.roundToInt()
    }

    private fun updateFloatingBounds(footer: ChatFooter, state: WatchedGap): Boolean {
        val parent = footer.parent as? View ?: return false
        if (parent.height <= 0 || footer.height <= 0) return false

        val layoutTop = footer.top + state.gap
        val hostShift = footer.translationY
        val viewport = parent.height + parent.scrollY - layoutTop
        val panelBottom = appPanelBottom(footer, state)
        val imeVisible = isImeVisible(footer)
        val outlineBottom = when {
            // 加号面板开始展开时输入法还可能可见，优先按可见面板的真实底边算。
            // 仅裁掉宿主当前视口之外的部分，整块内容随微信原有动画展开。
            panelBottom != null -> minOf(panelBottom, (viewport - hostShift).roundToInt())
            imeVisible || hostShift >= -1f -> viewport
            else -> footer.height
        }.coerceIn(1, footer.height)

        val gap = (bottomGapDp * footer.resources.displayMetrics.density).roundToInt()
        if (gap != state.gap) {
            // 微信用 translationY 驱动面板和聊天列表联动。间距使用独立的位置偏移，
            // 不改 bottomMargin，不参与下一次测量，也不会写进微信的动画起点。
            footer.offsetTopAndBottom(state.gap - gap)
            state.gap = gap
        }
        if (outlineBottom != state.outlineBottom) {
            state.outlineBottom = outlineBottom
            footer.invalidateOutline()
        }
        return HostInfo.versionCode == 3220L && updateContentOverlap(footer, state, layoutTop)
    }

    private fun updateContentOverlap(footer: ChatFooter, state: WatchedGap, layoutTop: Int): Boolean {
        val host = footer.parent as? ChattingScrollLayout ?: return false
        val params = footer.layoutParams as? LinearLayout.LayoutParams ?: return false
        val content = host.findViewById<ViewGroup>(CHAT_CONTENT_ID) ?: return false
        if (content.parent !== host) return false
        val list = state.overlap?.list?.takeIf { it.isAttachedToWindow }
            ?: content.findViewById<View>(CHAT_LIST_ID) ?: return false
        if (state.overlap?.list !== list) restoreContentOverlap(footer, state)
        val overlap = state.overlap ?: ContentOverlap(list).also { state.overlap = it }

        if (params.topMargin != overlap.appliedTopMargin) overlap.originalTopMargin = params.topMargin
        if (list.paddingBottom != overlap.appliedBottomPadding) overlap.originalBottomPadding = list.paddingBottom

        // 减少输入区在纵向布局中占用的空间，带权重的原生消息区就会向下延伸。
        // 同量的列表留白保留宿主的底部滚动余量，面板位移仍由微信计算。
        val nativeSpace = (footer.height + overlap.originalTopMargin + params.bottomMargin).coerceAtLeast(0)
        val available = (host.height - host.paddingBottom - layoutTop + overlap.originalTopMargin).coerceAtLeast(0)
        val depth = minOf(nativeSpace, available)
        val topMargin = overlap.originalTopMargin - depth
        val padding = overlap.originalBottomPadding + depth + state.gap
        val marginChanged = params.topMargin != topMargin
        val paddingChanged = list.paddingBottom != padding
        overlap.appliedTopMargin = topMargin
        overlap.appliedBottomPadding = padding
        if (marginChanged) {
            params.topMargin = topMargin
            footer.requestLayout()
        }
        if (paddingChanged) list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, padding)
        return marginChanged || paddingChanged
    }

    private fun restoreContentOverlap(footer: ChatFooter, state: WatchedGap) {
        val overlap = state.overlap ?: return
        state.overlap = null
        val params = footer.layoutParams as? LinearLayout.LayoutParams
        if (params != null && params.topMargin == overlap.appliedTopMargin &&
            params.topMargin != overlap.originalTopMargin
        ) {
            params.topMargin = overlap.originalTopMargin
            footer.requestLayout()
        }
        val list = overlap.list
        if (list.paddingBottom == overlap.appliedBottomPadding && list.paddingBottom != overlap.originalBottomPadding) {
            list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, overlap.originalBottomPadding)
        }
    }

    private fun watchBottomGap(footer: ChatFooter) {
        if (watchedGap.containsKey(footer) || !footer.isAttachedToWindow) return
        val observer = footer.viewTreeObserver
        if (!observer.isAlive) return

        val state = WatchedGap(observer, footer)
        state.preDraw = ViewTreeObserver.OnPreDrawListener {
            if (!footer.isShown) restoreContentOverlap(footer, state)
            if (isActive && footer.isShown) {
                applySideMargins(footer)
                if (!footer.clipToOutline) applyDrawingStyle(footer)
                val changed = updateFloatingBounds(footer, state)
                state.background.apply(footer, state.appPanel, state.outlineBottom)
                if (state.firstDraw && state.overlap != null) {
                    state.firstDraw = false
                    if (changed) return@OnPreDrawListener false
                }
            }
            true
        }
        state.onLayout = View.OnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            // 父布局重新写入了纵向坐标，下一次绘制时从新坐标应用间距。
            if (top != oldTop || bottom != oldBottom) state.gap = 0
        }
        observer.addOnPreDrawListener(state.preDraw)
        footer.addOnLayoutChangeListener(state.onLayout)
        watchedGap[footer] = state
    }

    private fun unwatchBottomGap(footer: ChatFooter) {
        val state = watchedGap.remove(footer) ?: return
        if (state.observer.isAlive) state.observer.removeOnPreDrawListener(state.preDraw)
        footer.removeOnLayoutChangeListener(state.onLayout)
        state.background.restore(footer)
        restoreContentOverlap(footer, state)
        if (state.gap != 0) footer.offsetTopAndBottom(state.gap)
    }

    override fun onDisable() {
        runOnUiThread {
            watchedGap.toList().forEach { (footer, state) ->
                state.background.restore(footer)
                restoreContentOverlap(footer, state)
            }
        }
    }

    /** 设置页改完后立即对当前还活着的输入框生效，不用退出聊天页。 */
    private fun reapplyToLiveFooters() {
        watchedGap.toList().forEach { (footer, state) ->
            if (!footer.isAttachedToWindow) return@forEach
            applyDrawingStyle(footer)
            applySideMargins(footer)
            updateFloatingBounds(footer, state)
            state.background.apply(footer, state.appPanel, state.outlineBottom)
        }
    }

    /** Walks the view hierarchy of [activity] to find the ChatFooter instance. */
    private fun findChatFooter(activity: Activity): ChatFooter? {
        val root = activity.window?.decorView ?: return null
        return findChatFooterInView(root)
    }

    private fun findChatFooterInView(view: View): ChatFooter? {
        if (view is ChatFooter) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val result = findChatFooterInView(view.getChildAt(i))
                if (result != null) return result
            }
        }
        return null
    }

    override fun onClick(context: ComponentActivity) {
        showComposeDialog(context) {
            var cornerInput by remember { mutableFloatStateOf(cornerRadiusDp.toFloat()) }
            var sideInput by remember { mutableFloatStateOf(sideMarginDp.toFloat()) }
            var gapInput by remember { mutableFloatStateOf(bottomGapDp.toFloat()) }
            var elevInput by remember { mutableFloatStateOf(elevationDp.toFloat()) }
            var useGlassInput by remember { mutableStateOf(glassEnabled) }
            var transparentInput by remember {
                mutableFloatStateOf(backgroundTransparency.coerceIn(0, 100).toFloat())
            }
            var glassTransparencyInput by remember {
                mutableFloatStateOf(glassTransparency.coerceIn(0, 100).toFloat())
            }
            val transparencyInput = if (useGlassInput) glassTransparencyInput else transparentInput

            AlertDialogContent(
                title = { Text("悬浮输入框") },
                text = {
                    DefaultColumn(scrollable = true) {
                        FloatingChatAppearanceChoice(
                            title = "背景效果",
                            first = "透明",
                            second = if (Build.VERSION.SDK_INT >= 33) "液态玻璃" else "磨砂玻璃",
                            secondSelected = useGlassInput,
                            secondEnabled = Build.VERSION.SDK_INT >= 31,
                            onSelect = { useGlassInput = it },
                        )
                        ListItem(
                            headlineContent = { Text("背景透明度 · ${transparencyInput.roundToInt()}%") },
                            supportingContent = {
                                Slider(
                                    value = transparencyInput,
                                    onValueChange = {
                                        if (useGlassInput) glassTransparencyInput = it else transparentInput = it
                                    },
                                    valueRange = 0f..100f,
                                    steps = 99,
                                )
                            }
                        )
                        ListItem(
                            headlineContent = { Text("圆角半径: ${cornerInput.roundToInt()} dp") },
                            supportingContent = {
                                Slider(
                                    value = cornerInput,
                                    onValueChange = { cornerInput = it },
                                    valueRange = MIN_CORNER_RADIUS.toFloat()..MAX_CORNER_RADIUS.toFloat(),
                                    steps = MAX_CORNER_RADIUS - MIN_CORNER_RADIUS - 1
                                )
                            }
                        )
                        ListItem(
                            headlineContent = { Text("侧边距: ${sideInput.roundToInt()} dp") },
                            supportingContent = {
                                Slider(
                                    value = sideInput,
                                    onValueChange = { sideInput = it },
                                    valueRange = MIN_SIDE_MARGIN.toFloat()..MAX_SIDE_MARGIN.toFloat(),
                                    steps = MAX_SIDE_MARGIN - MIN_SIDE_MARGIN - 1
                                )
                            }
                        )
                        ListItem(
                            headlineContent = { Text("底部间距: ${gapInput.roundToInt()} dp") },
                            supportingContent = {
                                Slider(
                                    value = gapInput,
                                    onValueChange = { gapInput = it },
                                    valueRange = MIN_BOTTOM_GAP.toFloat()..MAX_BOTTOM_GAP.toFloat(),
                                    steps = MAX_BOTTOM_GAP - MIN_BOTTOM_GAP - 1
                                )
                            }
                        )
                        ListItem(
                            headlineContent = { Text("阴影强度: ${elevInput.roundToInt()} dp") },
                            supportingContent = {
                                Slider(
                                    value = elevInput,
                                    onValueChange = { elevInput = it },
                                    valueRange = MIN_ELEVATION.toFloat()..MAX_ELEVATION.toFloat(),
                                    steps = MAX_ELEVATION - MIN_ELEVATION - 1
                                )
                            }
                        )
                    }
                },
                dismissButton = { TextButton(onDismiss) { Text("取消") } },
                confirmButton = {
                    Button(onClick = {
                        cornerRadiusDp = cornerInput.roundToInt()
                        sideMarginDp = sideInput.roundToInt()
                        bottomGapDp = gapInput.roundToInt()
                        elevationDp = elevInput.roundToInt()
                        liquidGlass = useGlassInput
                        backgroundTransparency = transparentInput.roundToInt()
                        glassTransparency = glassTransparencyInput.roundToInt()
                        reapplyToLiveFooters()
                        onDismiss()
                    }) { Text("确定") }
                }
            )
        }
    }
}
