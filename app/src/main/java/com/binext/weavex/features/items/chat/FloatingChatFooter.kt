package com.binext.weavex.features.items.chat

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
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.tencent.mm.pluginsdk.ui.chat.ChatFooter
import com.tencent.mm.pluginsdk.ui.chat.ChattingScrollLayout
import com.tencent.mm.ui.chatting.ChattingUI
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import dev.ujhhgtg.reflekt.reflekt
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.features.core.ILateAttach
import com.binext.weavex.preferences.WePrefs.Companion.prefOption
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.AppearanceSettingsColumn
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.AppearanceSettingsSegments
import com.binext.weavex.ui.content.AppearanceSettingsSlider
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.findViewWhich
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.HostInfo
import com.binext.weavex.utils.android.getTopMostActivity
import com.binext.weavex.utils.android.isDarkMode
import com.binext.weavex.utils.android.runOnUiThread
import kotlin.math.roundToInt

@Feature(
    name = "悬浮输入框",
    categories = ["界面美化"],
    description = "将聊天输入框改为悬浮卡片形式, 带有圆角、阴影和侧边距"
)
object FloatingChatFooter : ClickableFeature(), ILateAttach {

    private const val TAG = "FloatingChatFooter"
    // ss.xml 的 ChattingContent 和 MMChattingListView 动态赋给内部列表的 ID。
    private class ChatLayoutIds(val content: Int, val list: Int)
    private val chatLayoutIds by lazy {
        when (HostInfo.versionCode) {
            3220L -> ChatLayoutIds(0x7f0a0f7a, 0x7f0a1053)
            3240L -> ChatLayoutIds(0x7f0a0f98, 0x7f0a1072)
            else -> null
        }
    }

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

    private const val STYLE_CUSTOM = 0
    private const val STYLE_TG_LIGHT = 1
    private const val STYLE_TG_DARK = 2

    private var styleIndex by prefOption("floating_chat_footer_style", STYLE_CUSTOM)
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

    @Volatile
    private var healthIssue: String? = null

    override fun runtimeIssue(): String? = if (isEnabled) healthIssue else null

    override fun onEnable() {
        FloatingChatMediaVisibility.install()
        healthIssue = null
        val reflekt = ChatFooter::class.reflekt()

        // Outline + elevation can be set immediately after construction (no LayoutParams needed).
        //
        // 不能用 ChatFooter::class.constructor：reflekt 默认按「无参构造器」匹配，而 ChatFooter
        // 只有 (Context, AttributeSet) / (Context, AttributeSet, int)，会抛
        // "No constructor matching conditions" —— onEnable 直接失败，整个悬浮输入框就不生效。
        // 这里直接遍历所有构造器逐个挂（和聊天工具栏那次踩的是同一个坑）。
        var hookedConstructors = 0
        try {
            ChatFooter::class.java.declaredConstructors.forEach { ctor ->
                runCatching {
                    registerUnhook(XposedBridge.hookMethod(
                        ctor,
                        object : XC_MethodHook() {
                            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                                (param.thisObject as? ChatFooter)?.let(::applyDrawingStyle)
                            }
                        },
                    ))
                }.onSuccess {
                    hookedConstructors++
                }.onFailure {
                    WeLogger.w(TAG, "挂 ChatFooter 构造器失败", it)
                }
            }
        } catch (error: ReflectiveOperationException) {
            WeLogger.w(TAG, "读取 ChatFooter 构造器失败", error)
        }
        if (hookedConstructors == 0) healthIssue = "未能挂载 ChatFooter 构造器"

        // Side margins must wait until onAttachedToWindow: LayoutParams is set by the parent
        // ViewGroup (ChattingScrollLayout) when it calls addView(), which happens after the
        // constructor returns. It is guaranteed to be non-null by the time the view attaches.
        runCatching {
            reflekt.firstMethod { name = "onAttachedToWindow" }.hookAfter {
                val footer = thisObject as ChatFooter
                applySideMargins(footer)
                watchBottomGap(footer)
            }
        }.onFailure { com.binext.weavex.utils.WeLogger.w(TAG, "挂 onAttachedToWindow 失败", it) }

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
        }.onFailure { com.binext.weavex.utils.WeLogger.w(TAG, "挂 ChattingUI.onResume 失败", it) }

        // footer 销毁时摘掉逐帧监听，否则会话关掉后监听仍挂在游离 observer 上空转
        runCatching {
            ChatFooter::class.reflekt().firstMethod { name = "onDetachedFromWindow" }.hookAfter {
                (thisObject as? ChatFooter)?.let { unwatchBottomGap(it) }
            }
        }.onFailure { com.binext.weavex.utils.WeLogger.w(TAG, "挂 onDetachedFromWindow 失败", it) }

        WeLogger.i(TAG, "悬浮输入框已挂载 ${hookedConstructors} 个构造器，背景样式=$styleIndex")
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
                // 输入区的圆角由玻璃底板绘制，收起面板时不要用外圆角裁剪两侧按钮。
                val radius = if (watchedGap[footer]?.background?.useRectangularClip == true) 0f else radiusPx
                outline.setRoundRect(0, 0, view.width.coerceAtLeast(1), bottom, radius)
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
        private val rim = FloatingChatGlassRim()
        private var backdrop: FloatingChatBackdrop? = null
        private var sourceHost: ViewGroup? = null
        private var surfaceColor = Color.TRANSPARENT
        private var visibleBottom = 0
        private var panelExpanded = false
        private var radius = 0f
        private var density = 1f
        private var dark = false

        fun update(footer: ChatFooter, color: Int, visible: Int, expanded: Boolean) {
            if (Build.VERSION.SDK_INT < 31) return
            val parent = footer.parent as? ViewGroup
            val existingSource = backdrop?.source?.takeIf { sourceHost === parent && it.isAttachedToWindow }
            val source = (existingSource ?: chatLayoutIds?.let { parent?.findViewById<View>(it.content) }
                ?: parent?.findViewWhich { it.javaClass.name == "com.tencent.mm.pluginsdk.ui.chat.ChattingContent" })
                ?.takeIf { FloatingChatBackdrop.canSample(footer, it) }
            sourceHost = parent
            // 壁纸可能在输入条挂载后才出现，因此源或壁纸换了就重建这一帧的采样层。
            val wallpaper = source?.let(FloatingChatBackdrop::findWallpaper)
            val updateSource = backdrop?.source !== source || backdrop?.wallpaper !== wallpaper
            if (updateSource) backdrop = source?.let { FloatingChatBackdrop(footer, it, wallpaper) }

            val scale = footer.resources.displayMetrics.density
            val corner = cornerRadiusDp * scale
            val darkMode = footer.context.isDarkMode
            val updateGeometry = visibleBottom != visible || panelExpanded != expanded || radius != corner ||
                density != scale || surfaceColor != color || dark != darkMode
            visibleBottom = visible
            panelExpanded = expanded
            radius = corner
            density = scale
            surfaceColor = color
            dark = darkMode
            if (updateGeometry || updateSource || backdrop?.needsUpdate() == true) invalidateSelf()
        }

        fun release() {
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
            backdrop?.draw(canvas, section, corner, glass = true, softBlur = panelExpanded)
            paint.color = surfaceColor
            canvas.drawRoundRect(section, corner, corner, paint)
            rim.draw(canvas, section, corner, density, dark)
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
        private val presetFill = GradientDrawable()
        private var appliedPreset = STYLE_CUSTOM
        private var presetRadius = -1f
        private val glassFill = FooterGlassBackground()
        private data class InputSurface(val dark: Boolean, val voiceButton: Boolean, val glass: Boolean, val background: StateListDrawable)

        private data class SendSurface(
            val dark: Boolean,
            val useGlass: Boolean,
            val background: StateListDrawable?,
            val textColors: ColorStateList,
            val nativeTextColors: ColorStateList,
            val nativeTint: ColorStateList?,
        )

        private val sendSurfaces = java.util.WeakHashMap<Button, SendSurface>()
        private val quoteSurfaces = java.util.WeakHashMap<ViewGroup, Pair<Boolean, Drawable>>()
        private val inputSurfaces = java.util.WeakHashMap<TextView, InputSurface>()
        private class InputHint(val native: ColorStateList, val applied: ColorStateList)
        private val inputHints = java.util.WeakHashMap<EditText, InputHint>()
        private val pressFeedback = java.util.WeakHashMap<View, RippleDrawable>()
        private data class SpeechTint(val original: ColorFilter?, val applied: ColorFilter, val dark: Boolean)
        private val speechTints = java.util.WeakHashMap<ImageView, SpeechTint>()
        private val sharedInputSurfaces = java.util.WeakHashMap<ViewGroup, Pair<Boolean, Drawable>>()
        private val panelBackgroundImages = java.util.WeakHashMap<ImageView, Drawable>()
        var isTranslucent = false
            private set
        var useRectangularClip = false
            private set

        private fun updateOutlineStyle(footer: ChatFooter, translucent: Boolean, rectangular: Boolean) {
            if (isTranslucent == translucent && useRectangularClip == rectangular) return
            isTranslucent = translucent
            useRectangularClip = rectangular
            footer.invalidateOutline()
        }

        fun apply(footer: ChatFooter, appPanel: View?, outlineBottom: Int?) {
            val useGlass = glassEnabled
            val transparency = surfaceTransparency
            val preset = if (useGlass) STYLE_CUSTOM else styleIndex.coerceIn(STYLE_CUSTOM, STYLE_TG_DARK)
            if (!useGlass && preset == STYLE_CUSTOM && transparency == 0) {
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
            )), elevationDp, softened = useGlass, lightGlass = useGlass && !footer.context.isDarkMode)
            val panelTop = appPanel?.takeIf { it.isShown && it.height > 0 }
                ?.let { findPanelTop(footer, it) }
                ?: findEmojiPanelTop(footer, footer, 0f, visibleBottom, allowGeometry = appPanel?.isShown != true)
            if (useGlass) {
                glassFill.update(footer, color, visibleBottom, panelTop != null)
                nativeSurface.updateBackground(footer, glassFill)
            } else {
                glassFill.release()
                if (preset == STYLE_CUSTOM) {
                    if (fill.color != color) fill.color = color
                    nativeSurface.updateBackground(footer, fill)
                } else {
                    if (preset != appliedPreset || radius != presetRadius) {
                        val light = preset == STYLE_TG_LIGHT
                        presetFill.cornerRadius = radius
                        presetFill.setColor(if (light) 0xF7FFFFFF.toInt() else 0xE62B2B2B.toInt())
                        presetFill.setStroke(density.roundToInt().coerceAtLeast(1),
                            if (light) 0x1F000000 else 0x33FFFFFF)
                        appliedPreset = preset
                        presetRadius = radius
                    }
                    nativeSurface.updateBackground(footer, presetFill)
                }
            }
            nativeSurface.clearForeground(footer)
            updateOutlineStyle(footer, translucent = true, rectangular = useGlass && panelTop == null)
            val toolbarHeight = panelTop ?: (84 * density).roundToInt()
            val hasQuote = runCatching { footer.lastQuoteMsgId > 0L }.getOrDefault(false)
            updateChildren(footer, footer, 0, toolbarHeight, appPanel, inPanel = false, dark = dark, hasQuote = hasQuote)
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
            // Only merge the border if edit and speech controls really share a compact field.
            val shared = if (!inPanel && parentTop < toolbarHeight) sharedSpeechField(group, dark) else null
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
                    if (view.javaClass.name == "com.tencent.mm.pluginsdk.ui.SpeechInputLayout") {
                        if (shared != null) nativeSurface.updateBackground(view, null)
                        else nativeSurface.restore(view)
                        // Preserve native recording animation, state changes and touch target.
                        tintSpeechIcons(view, dark)
                        continue
                    }
                    if (view is Button && ChatFooterHooks.isSendButton(view)) {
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
                            view is EditText -> {
                                if (glassEnabled) applyInputHint(view, dark) else restoreInputHint(view)
                                if (shared != null) null else inputSurface(view, dark, voiceButton = false)
                            }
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
                        if (view !is ViewGroup || sharedInputSurfaces[view] == null) {
                            nativeSurface.updateBackground(view, background)
                        }
                        nativeSurface.clearForeground(view)
                    }
                    if (view is ViewGroup) {
                        updateChildren(footer, view, top, toolbarHeight, appPanel, false, dark, hasQuote)
                    }
                }
            }
        }

        private fun sharedSpeechField(group: ViewGroup, dark: Boolean): ViewGroup? {
            val children = (0 until group.childCount).map(group::getChildAt)
                .filter { it.visibility == View.VISIBLE && it.width > 0 }
            val edit = children.filterIsInstance<EditText>().singleOrNull()
            val speech = children.singleOrNull { it.javaClass.name == "com.tencent.mm.pluginsdk.ui.SpeechInputLayout" }
            if (edit == null || speech == null || children.size != 2 ||
                group.height > 80 * group.resources.displayMetrics.density ||
                edit.right > speech.right || speech.left - edit.right > 10 * group.resources.displayMetrics.density) {
                sharedInputSurfaces.remove(group)?.let { nativeSurface.restore(group) }
                return null
            }
            val cached = sharedInputSurfaces[group]
            val drawable = if (cached?.first == dark) cached.second else {
                fieldShape(group, if (dark) 0x52242424 else 0x6AFFFFFF,
                    if (dark) 0x2AFFFFFF else 0x18000000).also { sharedInputSurfaces[group] = dark to it }
            }
            nativeSurface.updateBackground(group, drawable)
            return group
        }

        private fun tintSpeechIcons(root: View, dark: Boolean) {
            if (root is ImageView && root.alpha > 0f && root.visibility == View.VISIBLE && root.drawable != null) {
                val old = speechTints[root]
                val current = root.colorFilter
                if (old == null || old.dark != dark || current !== old.applied) {
                    val original = if (old != null && current === old.applied) old.original else current
                    val applied = android.graphics.PorterDuffColorFilter(
                        if (dark) 0xFFF3F3F3.toInt() else 0xFF353535.toInt(),
                        android.graphics.PorterDuff.Mode.SRC_IN,
                    )
                    root.colorFilter = applied
                    speechTints[root] = SpeechTint(original, applied, dark)
                }
            }
            if (root is ViewGroup) for (i in 0 until root.childCount) tintSpeechIcons(root.getChildAt(i), dark)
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
                val background = if (useGlass) StateListDrawable().apply {
                    // 与输入框同一套材质：同样的填充、同样的 1dp 淡描边，看起来是同一块玻璃上的凹槽。
                    addState(
                        intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed),
                        fieldShape(view, if (dark) 0x5E242424 else 0x7EFFFFFF, if (dark) 0x48FFFFFF else 0x30000000),
                    )
                    addState(
                        intArrayOf(android.R.attr.state_enabled),
                        fieldShape(view, if (dark) 0x52242424 else 0x6AFFFFFF, if (dark) 0x2AFFFFFF else 0x18000000),
                    )
                    addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
                } else StateListDrawable().apply {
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

        private fun applyInputHint(view: EditText, dark: Boolean) {
            val previous = inputHints[view]
            val color = if (dark) 0xFFD6D6D6.toInt() else 0xFF252525.toInt()
            val current = view.hintTextColors ?: return
            if (previous?.applied === current && current.defaultColor == color) return
            val applied = ColorStateList.valueOf(color)
            val native = if (previous != null && previous.applied === current) previous.native else current
            inputHints[view] = InputHint(native, applied)
            view.setHintTextColor(applied)
        }

        private fun restoreInputHint(view: EditText) {
            val state = inputHints.remove(view) ?: return
            if (view.hintTextColors === state.applied) view.setHintTextColor(state.native)
        }

        private fun inputSurface(view: TextView, dark: Boolean, voiceButton: Boolean): Drawable {
            inputSurfaces[view]?.takeIf { it.dark == dark && it.voiceButton == voiceButton && it.glass == glassEnabled }
                ?.let { return it.background }
            val glassField = glassEnabled && !voiceButton
            val idleFill = when {
                glassField && dark -> 0x52242424
                glassField -> 0x6AFFFFFF
                dark -> 0x12FFFFFF
                else -> 0x08000000
            }
            val idleStroke = if (dark) 0x2AFFFFFF else 0x18000000
            val activeStroke = if (dark) 0x48FFFFFF else 0x30000000
            val background = StateListDrawable().apply {
                addState(
                    intArrayOf(if (voiceButton) android.R.attr.state_pressed else android.R.attr.state_focused),
                    fieldShape(view, if (glassField) idleFill else if (dark) 0x26FFFFFF else 0x11000000, activeStroke),
                )
                addState(intArrayOf(), fieldShape(view, idleFill, idleStroke))
            }
            inputSurfaces[view] = InputSurface(dark, voiceButton, glassEnabled, background)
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
            sharedInputSurfaces.clear()
            speechTints.forEach { (view, state) ->
                if (view.colorFilter === state.applied) view.colorFilter = state.original
            }
            speechTints.clear()
            inputHints.keys.toList().forEach(::restoreInputHint)
            quoteSurfaces.clear()
            sendSurfaces.keys.toList().forEach(::restoreSendSurface)
            updateOutlineStyle(footer, translucent = false, rectangular = false)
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
        return updateContentOverlap(footer, state, layoutTop)
    }

    private fun updateContentOverlap(footer: ChatFooter, state: WatchedGap, layoutTop: Int): Boolean {
        val ids = chatLayoutIds ?: return false
        val host = footer.parent as? ChattingScrollLayout ?: return false
        val params = footer.layoutParams as? LinearLayout.LayoutParams ?: return false
        val content = host.findViewById<ViewGroup>(ids.content) ?: return false
        if (content.parent !== host) return false
        val list = state.overlap?.list?.takeIf { it.isAttachedToWindow }
            ?: content.findViewById<View>(ids.list) ?: return false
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
            if (isActive && FloatingChatMediaVisibility.watch(footer)) return@OnPreDrawListener true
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
        FloatingChatMediaVisibility.forget(footer)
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
                FloatingChatMediaVisibility.forget(footer)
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
        showSettingsDialog(context) {
            var cornerInput by remember { mutableIntStateOf(cornerRadiusDp) }
            var sideInput by remember { mutableIntStateOf(sideMarginDp) }
            var gapInput by remember { mutableIntStateOf(bottomGapDp) }
            var elevInput by remember { mutableIntStateOf(elevationDp) }
            var useGlassInput by remember { mutableStateOf(glassEnabled) }
            var styleInput by remember { mutableIntStateOf(styleIndex.coerceIn(STYLE_CUSTOM, STYLE_TG_DARK)) }
            var transparentInput by remember {
                mutableIntStateOf(backgroundTransparency.coerceIn(0, 100))
            }
            var glassTransparencyInput by remember {
                mutableIntStateOf(glassTransparency.coerceIn(0, 100))
            }
            val transparencyInput = if (useGlassInput) glassTransparencyInput else transparentInput

            AlertDialogContent(
                title = { Text("悬浮输入框") },
                text = {
                    AppearanceSettingsColumn {
                        AppearanceSettingsSection("背景") {
                            AppearanceSettingsSegments(
                                options = listOf("透明", floatingChatGlassLabel()),
                                selectedIndex = if (useGlassInput) 1 else 0,
                                enabled = { it == 0 || Build.VERSION.SDK_INT >= 31 },
                                onSelect = { useGlassInput = it == 1 },
                            )
                            if (!useGlassInput) {
                                AppearanceSettingsSegments(
                                    options = listOf("自定义", "TG 浅色", "TG 深色"),
                                    selectedIndex = styleInput,
                                    onSelect = { styleInput = it },
                                )
                            }
                            AppearanceSettingsSlider(
                                title = "背景透明度",
                                value = transparencyInput,
                                range = 0..100,
                                suffix = "%",
                                enabled = useGlassInput || styleInput == STYLE_CUSTOM,
                                onValueChange = {
                                    if (useGlassInput) glassTransparencyInput = it else transparentInput = it
                                },
                            )
                        }
                        AppearanceSettingsSection("布局") {
                            AppearanceSettingsSlider("侧边距", sideInput, MIN_SIDE_MARGIN..MAX_SIDE_MARGIN) {
                                sideInput = it
                            }
                            AppearanceSettingsSlider("底部间距", gapInput, MIN_BOTTOM_GAP..MAX_BOTTOM_GAP) {
                                gapInput = it
                            }
                        }
                        AppearanceSettingsSection("轮廓") {
                            AppearanceSettingsSlider("圆角半径", cornerInput, MIN_CORNER_RADIUS..MAX_CORNER_RADIUS) {
                                cornerInput = it
                            }
                            AppearanceSettingsSlider("阴影强度", elevInput, MIN_ELEVATION..MAX_ELEVATION) {
                                elevInput = it
                            }
                        }
                    }
                },
                dismissButton = { TextButton(onDismiss) { Text("取消") } },
                confirmButton = {
                    Button(onClick = {
                        cornerRadiusDp = cornerInput
                        sideMarginDp = sideInput
                        bottomGapDp = gapInput
                        elevationDp = elevInput
                        liquidGlass = useGlassInput
                        styleIndex = styleInput
                        backgroundTransparency = transparentInput
                        glassTransparency = glassTransparencyInput
                        reapplyToLiveFooters()
                        onDismiss()
                    }) { Text("保存") }
                }
            )
        }
    }
}
