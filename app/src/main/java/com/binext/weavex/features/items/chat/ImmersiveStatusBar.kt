package com.binext.weavex.features.items.chat

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsets
import androidx.core.view.WindowCompat
import androidx.recyclerview.widget.RecyclerView
import com.binext.weavex.ui.utils.allViews
import com.binext.weavex.ui.utils.findViewWhich
import com.binext.weavex.utils.android.runOnUiThread
import com.binext.weavex.features.core.Feature
import com.binext.weavex.features.core.SwitchFeature
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.HostInfo
import com.tencent.mm.pluginsdk.ui.chat.ChattingUILayout
import com.tencent.mm.ui.chatting.ChattingUI
import com.tencent.mm.view.recyclerview.WxRecyclerView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge

@Feature(
    name = "聊天页沉浸式透明状态栏",
    categories = ["界面美化"],
    description = "与悬浮标题栏同时开启时，聊天内容延伸到透明状态栏后方"
)
@Suppress("DEPRECATION")
object ImmersiveStatusBar : SwitchFeature() {
    override val defaultEnabled: Boolean = false

    private const val TAG = "ImmersiveStatusBar"
    private const val LAUNCHER_TAB_CONTAINER = 2131377614
    private const val ACTION_BAR = "androidx.appcompat.widget.ActionBarContainer"
    private const val WINDOW_ACTION_BAR = "androidx.appcompat.widget.ActionBarOverlayLayout"
    private const val EDGE_WRAPPER = "com.tencent.mm.ui.widget.EdgeToEdgeWrapperLayout"
    private const val HOST_STATUS_LAYOUT = "com.tencent.mm.ui.statusbar.DrawStatusBarFrameLayout"

    private data class ChatWindow(
        val layout: ChattingUILayout,
        val color: Int,
        val contrast: Boolean?,
        val originalLayoutFlags: Int,
        val changedWindowLayout: Boolean,
        val wrapper: View?,
        val statusPainter: View?,
        val standalone: Boolean,
        var statusTop: Int,
        val launcherList: View? = null,
        var waitedForHomeRows: Boolean = false,
        var launcherWasCovered: Boolean = false,
        var launcherChromeActive: Boolean = false,
        var returningToLauncher: Boolean = false,
        val clearedTopPadding: MutableMap<View, Int> = mutableMapOf(),
        var lastGeometry: String? = null,
        var title: View? = null,
        var titleOffset: TitleOffset? = null,
        val location: IntArray = IntArray(2),
    )

    private data class TitleOffset(val view: View, val original: Float, val applied: Float)
    private val windowBars = java.util.WeakHashMap<View, Boolean>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var restoreWrapperInsets: java.lang.reflect.Method? = null
    private var setWindowOverlay: java.lang.reflect.Method? = null

    private val activeChats = mutableMapOf<Activity, ChatWindow>()
    private val listeners = mutableMapOf<ChattingUILayout, ViewTreeObserver.OnPreDrawListener>()

    internal val isEffective: Boolean
        get() = isActive && FloatingChatHeader.isActive

    override fun onEnable() {
        if (HostInfo.versionCode == 3220L) {
            suppressHostStatusBarPaint()
            installStandaloneLayout()
            installLauncherReturn()
        }
    }

    private fun installLauncherReturn() {
        runCatching {
            val controller = HostInfo.application.classLoader.loadClass("com.tencent.mm.ui.NewChattingTabUI")
            val launcherField = controller.getDeclaredField("a").apply { isAccessible = true }
            val boolean = Boolean::class.javaPrimitiveType
            controller.getDeclaredMethod("g", boolean).hookAfter {
                if (result == false) return@hookAfter
                val activity = launcherField.get(thisObject) as? Activity ?: return@hookAfter
                restoreLauncherChromeForReturn(activity)
            }
            controller.getDeclaredMethod("a", boolean, Int::class.javaPrimitiveType).hookAfter {
                if (args[0] != true) return@hookAfter
                val activity = launcherField.get(thisObject) as? Activity ?: return@hookAfter
                restoreLauncherChromeForReturn(activity)
            }
        }.onFailure { WeLogger.w(TAG, "无法提前恢复内嵌聊天的共享状态栏", it) }
    }

    internal fun prepareLayout(layout: ChattingUILayout) {
        if (!isEffective || !layout.isAttachedToWindow || !layout.isShown) return
        val activity = activityFor(layout) ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        val decor = activity.window.decorView
        val statusTop = statusBarTop(decor) ?: return
        if (statusTop == 0) return
        val current = activeChats[activity]
        val state = if (current?.layout === layout) current else {
            restore(activity)
            val flags = decor.systemUiVisibility
            // 列表和聊天共享的窗口保留原来的布局标志，避免返回时整页重新计算边距。
            val folder = activity.javaClass.simpleName == "ConvBoxServiceConversationUI"
            val sharedLauncher = HostInfo.versionCode == 3220L &&
                activity.javaClass.name == "com.tencent.mm.ui.LauncherUI"
            val changeWindow = !folder && !sharedLauncher && flags and View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN == 0
            val parents = generateSequence(layout.parent as? View) { it.parent as? View }
            val wrapper = parents.firstOrNull { it.javaClass.name == EDGE_WRAPPER }
            val statusPainter = if (HostInfo.versionCode == 3220L) {
                parents.firstOrNull { view ->
                    generateSequence<Class<*>>(view.javaClass) { it.superclass }
                        .any { it.name == HOST_STATUS_LAYOUT }
                }
            } else null
            val window = activity.window
            val launcherList = if (sharedLauncher) {
                decor.findViewById<View>(LAUNCHER_TAB_CONTAINER)
                    ?.findViewWhich<View> { it is WxRecyclerView }
                    ?: decor.findViewWhich<View> { it is WxRecyclerView }
            } else null
            ChatWindow(
                layout, window.statusBarColor,
                if (Build.VERSION.SDK_INT >= 29) window.isStatusBarContrastEnforced else null,
                flags and LAYOUT_FLAGS, changeWindow, wrapper, statusPainter, activity is ChattingUI, statusTop,
                launcherList = launcherList, launcherWasCovered = launcherList?.isShown == false,
            ).also {
                activeChats[activity] = it
                if (changeWindow) WindowCompat.setDecorFitsSystemWindows(window, false)
                statusPainter?.invalidate()
            }
        }
        observeChat(activity, layout)
        if (state.launcherChromeActive) return
        state.statusTop = statusTop
        if (!state.standalone) {
            state.wrapper?.takeIf { it === layout.parent }?.let { clearTopInset(state, it) }
            clearTopInset(state, layout)
        }
        applyChatStatusBar(activity)
    }

    private fun applyChatStatusBar(activity: Activity) {
        val window = activity.window
        if (window.statusBarColor != Color.TRANSPARENT) window.statusBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29 && window.isStatusBarContrastEnforced) {
            window.isStatusBarContrastEnforced = false
        }
    }

    private fun updateLauncherChrome(activity: Activity, state: ChatWindow) {
        val list = state.launcherList ?: return
        if (state.returningToLauncher) return
        if (list.isShown) {
            if (state.launcherWasCovered && !state.launcherChromeActive) {
                state.launcherChromeActive = true
                restoreStatusBar(activity, state)
            }
        } else {
            state.launcherWasCovered = true
            if (state.launcherChromeActive) {
                // 侧滑返回取消后，实时列表会再次被遮住。
                state.launcherChromeActive = false
                state.statusPainter?.invalidate()
                applyChatStatusBar(activity)
            }
        }
    }

    private fun observeChat(activity: Activity, layout: ChattingUILayout) {
        if (layout in listeners) return
        val listener = ViewTreeObserver.OnPreDrawListener {
            val state = activeChats[activity]
            if (state?.layout === layout) {
                if (!isEffective || (!state.standalone && !layout.isShown)) {
                    val redrawLauncher = isEffective && state.changedWindowLayout &&
                        activity.javaClass.name == "com.tencent.mm.ui.LauncherUI"
                    restore(activity)
                    if (redrawLauncher) {
                        // 窗口刚从聊天的沉浸布局切回首页，等下一次布局完成才显示首页。
                        activity.window.decorView.postInvalidateOnAnimation()
                        return@OnPreDrawListener false
                    }
                } else if (state.standalone) {
                    // 独立窗口的标题仍由 AppCompat 排版，只平移标题卡以避开状态栏。
                    applyTitleInset(state)
                } else {
                    updateLauncherChrome(activity, state)
                    val list = state.launcherList as? RecyclerView
                    if (state.launcherChromeActive && !state.waitedForHomeRows && list != null &&
                        list.isShown && list.childCount == 0 && (list.adapter?.itemCount ?: 0) > 0
                    ) {
                        // 首页有数据但子行尚未排版时，保留上一帧，避免先画出空底。
                        state.waitedForHomeRows = true
                        list.postInvalidateOnAnimation()
                        return@OnPreDrawListener false
                    }
                }
            }
            true
        }
        listeners[layout] = listener
        layout.viewTreeObserver.addOnPreDrawListener(listener)
        layout.addOnAttachStateChangeListener(detachListener)
    }

    private fun activityFor(layout: View): Activity? =
        generateSequence(layout.context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()

    private fun installStandaloneLayout() {
        val loader = ChattingUILayout::class.java.classLoader ?: return
        runCatching {
            val wrapper = loader.loadClass(EDGE_WRAPPER)
            val strategy = wrapper.getDeclaredField("D").apply { isAccessible = true }
            val hide = strategy.type.enumConstants.first { (it as Enum<*>).name == "ALWAYS_HIDE" }
            val applyInsets = wrapper.declaredMethods.single { it.name == "V" && it.parameterCount == 4 }
            restoreWrapperInsets = wrapper.getDeclaredMethod("Y")
            // 让微信在应用 inset 时直接得出零顶部占位，底部与侧边继续走原逻辑。
            registerUnhook(XposedBridge.hookMethod(applyInsets, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as View
                    if (!isEffective || !isLiveStandaloneWindow(view)) return
                    param.setObjectExtra("weavex_status_strategy", strategy.get(view))
                    strategy.set(view, hide)
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val previous = param.getObjectExtra("weavex_status_strategy") ?: return
                    strategy.set(param.thisObject, previous)
                }
            }))
        }.onFailure { WeLogger.w(TAG, "未能接入独立聊天窗口顶部占位", it) }

        runCatching {
            val bar = loader.loadClass(WINDOW_ACTION_BAR)
            val overlay = bar.getDeclaredField("n").apply { isAccessible = true }
            val setter = bar.getMethod("setOverlayMode", Boolean::class.javaPrimitiveType)
            setWindowOverlay = setter
            val measure = bar.getDeclaredMethod("onMeasure", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            registerUnhook(XposedBridge.hookMethod(measure, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as View
                    if (!isEffective || !isLiveStandaloneWindow(view)) return
                    val original = overlay.getBoolean(view)
                    windowBars.putIfAbsent(view, original)
                    // 内容按全高测量，悬浮标题仍留在窗口原有的标题栏层级。
                    if (!original) setter.invoke(view, true)
                }
            }))
        }.onFailure { WeLogger.w(TAG, "未能让独立聊天内容延伸到标题栏下方", it) }
    }

    private fun isLiveStandaloneWindow(view: View): Boolean {
        val activity = activityFor(view) as? ChattingUI ?: return false
        return !activity.isFinishing && !activity.isDestroyed
    }

    private fun suppressHostStatusBarPaint() {
        runCatching {
            val hostClass = ChattingUILayout::class.java.classLoader!!.loadClass(HOST_STATUS_LAYOUT)
            val draw = hostClass.getDeclaredMethod("dispatchDraw", Canvas::class.java)
            val background = hostClass.getDeclaredField("i").apply { isAccessible = true }
            val foreground = hostClass.getDeclaredField("m").apply { isAccessible = true }
            val colorsKey = "wcx.immersive.statusBarColors"
            registerUnhook(XposedBridge.hookMethod(draw, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) = executeHookAction(param) {
                    val view = thisObject as? View ?: return@executeHookAction
                    if (!isEffective || activeChats.values.none { it.statusPainter === view && it.layout.isShown && !it.launcherChromeActive }) {
                        return@executeHookAction
                    }
                    // 只在当前聊天容器的这次绘制中透明化宿主色块。
                    setObjectExtra(colorsKey, intArrayOf(background.getInt(view), foreground.getInt(view)))
                    background.setInt(view, Color.TRANSPARENT)
                    foreground.setInt(view, Color.TRANSPARENT)
                }

                override fun afterHookedMethod(param: MethodHookParam) = executeHookAction(param) {
                    val colors = getObjectExtra(colorsKey) as? IntArray ?: return@executeHookAction
                    background.setInt(thisObject, colors[0])
                    foreground.setInt(thisObject, colors[1])
                }
            }))
        }.onFailure { WeLogger.w(TAG, "未能接入聊天容器状态栏绘制", it) }
    }

    private const val LAYOUT_FLAGS = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

    private fun clearTopInset(state: ChatWindow, view: View): Boolean {
        val top = view.paddingTop
        if (top !in 1..state.statusTop) return false
        state.clearedTopPadding[view] = top
        view.setPadding(view.paddingLeft, 0, view.paddingRight, view.paddingBottom)
        return true
    }

    private fun applyTitleInset(state: ChatWindow) {
        val layout = state.layout
        val title = state.title?.takeIf { it.isAttachedToWindow } ?: run {
            layout.rootView.allViews.firstOrNull { it.javaClass.name == ACTION_BAR && it.isAttachedToWindow }
                ?.also { state.title = it } ?: return
        }
        if (!title.isShown || title.height <= 0) return
        if (state.titleOffset?.view !== title) restoreTitle(state)

        val previous = state.titleOffset
        val current = title.translationY
        val original = if (previous != null && previous.applied == current) previous.original else current
        title.getLocationInWindow(state.location)
        val originalTop = state.location[1] - (current - original).toInt()
        val inset = (state.statusTop - originalTop).coerceIn(0, state.statusTop)
        val applied = original + inset
        if (current != applied) title.translationY = applied
        if (inset == 0) {
            state.titleOffset = null
        } else if (previous == null || previous.applied != applied || previous.original != original) {
            state.titleOffset = TitleOffset(title, original, applied)
        }

    }

    private fun restoreTitle(state: ChatWindow) {
        state.titleOffset?.let { offset ->
            if (offset.view.translationY == offset.applied) offset.view.translationY = offset.original
        }
        state.titleOffset = null
    }

    private fun statusBarTop(view: View): Int? {
        val insets = view.rootWindowInsets ?: return null
        return if (Build.VERSION.SDK_INT >= 30) {
            // 全屏图片过渡隐藏状态栏时，聊天布局仍保留原有占位。
            insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        } else {
            insets.systemWindowInsetTop
        }
    }

    // 标题栏可能先于沉浸监听完成布局，此时使用同一个窗口的实际 inset。
    internal fun headerInset(layout: View): Int {
        if (!isEffective || layout !is ChattingUILayout || !layout.isAttachedToWindow) return 0
        val statusTop = activeChats.values.firstOrNull { it.layout === layout }?.statusTop
            ?: statusBarTop(layout) ?: return 0
        val location = IntArray(2)
        layout.getLocationInWindow(location)
        return (statusTop - location[1] - layout.paddingTop).coerceIn(0, statusTop)
    }

    /**
     * 微信已确认离开聊天时先交还共享窗口的状态栏。
     * 聊天视图的 padding 等到原生动画结束、视图隐藏后再恢复。
     */
    private fun restoreLauncherChromeForReturn(activity: Activity) {
        if (activity.javaClass.name != "com.tencent.mm.ui.LauncherUI") return
        val state = activeChats[activity] ?: return
        if (state.standalone || state.returningToLauncher) return
        state.returningToLauncher = true
        if (!state.launcherChromeActive) {
            state.launcherChromeActive = true
            restoreStatusBar(activity, state)
        }
    }

    private fun restoreStatusBar(activity: Activity, state: ChatWindow) {
        state.statusPainter?.invalidate()
        val window = activity.window
        if (window.statusBarColor == Color.TRANSPARENT) window.statusBarColor = state.color
        if (Build.VERSION.SDK_INT >= 29 && state.contrast != null &&
            window.isStatusBarContrastEnforced != state.contrast
        ) {
            window.isStatusBarContrastEnforced = state.contrast
        }
    }

    private fun restore(activity: Activity) {
        val state = activeChats.remove(activity) ?: return
        if (activity.isFinishing || activity.isDestroyed || !activity.window.decorView.isAttachedToWindow) return
        restoreTitle(state)
        for ((view, top) in state.clearedTopPadding) {
            if (view.paddingTop == 0) {
                view.setPadding(view.paddingLeft, top, view.paddingRight, view.paddingBottom)
            }
        }
        if (state.changedWindowLayout) {
            restoreWindowLayout(activity, state.originalLayoutFlags)
        }
        if (!state.launcherChromeActive) restoreStatusBar(activity, state)
        if (state.layout.isAttachedToWindow && state.layout.isShown && FloatingChatHeader.isActive) {
            FloatingChatHeader.onImmersiveLayoutReady(state.layout)
        }
    }

    private fun restoreWindowLayout(activity: Activity, flags: Int) {
        val window = activity.window
        val decor = window.decorView
        WindowCompat.setDecorFitsSystemWindows(window, true)
        decor.systemUiVisibility = (decor.systemUiVisibility and LAYOUT_FLAGS.inv()) or flags
    }

    private val detachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit

        override fun onViewDetachedFromWindow(v: View) {
            val layout = v as? ChattingUILayout ?: return
            if (layout !in listeners) {
                layout.removeOnAttachStateChangeListener(this)
                return
            }
            unobserve(layout)
            val activity = activityFor(layout) ?: return
            val state = activeChats[activity]?.takeIf { it.layout === layout } ?: return
            // 窗口正在分发 detach，先让宿主遍历结束；已退出的窗口只释放状态。
            mainHandler.post {
                if (activeChats[activity] === state && !layout.isAttachedToWindow) restore(activity)
            }
        }
    }

    private fun unobserve(layout: ChattingUILayout) {
        val listener = listeners.remove(layout) ?: return
        if (layout.viewTreeObserver.isAlive) layout.viewTreeObserver.removeOnPreDrawListener(listener)
        layout.removeOnAttachStateChangeListener(detachListener)
    }

    override fun onDisable() = restoreLayouts()

    internal fun restoreLayouts() {
        runOnUiThread {
            listeners.keys.toList().forEach(::unobserve)
            val wrappers = activeChats.values.mapNotNull { it.wrapper }.distinct()
            activeChats.keys.toList().forEach(::restore)
            for ((view, originalOverlay) in windowBars) {
                if (!view.isAttachedToWindow || !isLiveStandaloneWindow(view)) continue
                runCatching { setWindowOverlay?.invoke(view, originalOverlay || FloatingChatHeader.isActive) }
                view.requestLayout()
            }
            windowBars.clear()
            for (wrapper in wrappers) {
                if (wrapper.isAttachedToWindow && isLiveStandaloneWindow(wrapper) && wrapper.javaClass.name == EDGE_WRAPPER) {
                    runCatching { restoreWrapperInsets?.invoke(wrapper) }
                }
            }
        }
    }
}
