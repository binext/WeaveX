package com.binext.weavex.features.items.chat

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewStub
import android.view.ViewTreeObserver
import android.widget.AdapterView
import android.widget.ListView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.doOnPreDraw
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.isGone
import androidx.core.view.isVisible
import com.tencent.mm.pluginsdk.ui.chat.ChatFooter
import com.tencent.mm.pluginsdk.ui.chat.ChattingUILayout
import dev.ujhhgtg.reflekt.reflekt
import dev.ujhhgtg.reflekt.utils.toClass

import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.dexkit.dsl.dexMethod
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
import com.binext.weavex.ui.utils.allViews
import com.binext.weavex.ui.utils.findViewWhich
import com.binext.weavex.ui.utils.findViewsWhich
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.HostInfo
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.getTopMostActivity
import com.binext.weavex.utils.android.isDarkMode
import com.binext.weavex.utils.reflection.int
import java.lang.reflect.Field
import java.util.WeakHashMap
import kotlin.math.roundToInt

@Suppress("DEPRECATION")
@Feature(
    name = "悬浮标题栏",
    categories = ["界面美化"],
    description = "将聊天界面顶部标题栏及标题下方挂件改为悬浮卡片形式, 带有圆角、阴影和侧边距\n"
)
object FloatingChatHeader : ClickableFeature(), IResolveDex, ILateAttach {

    private const val TAG = "FloatingChatHeader"

    private const val DEFAULT_CORNER_RADIUS = 20
    private const val DEFAULT_SIDE_MARGIN = 12
    private const val DEFAULT_TOP_GAP = 6
    private const val DEFAULT_EXTRA_GAP = 8
    private const val DEFAULT_ELEVATION = 8

    private const val MIN_CORNER_RADIUS = 0
    private const val MAX_CORNER_RADIUS = 32
    private const val MIN_SIDE_MARGIN = 0
    private const val MAX_SIDE_MARGIN = 32
    private const val MIN_TOP_GAP = 0
    private const val MAX_TOP_GAP = 24
    private const val MIN_EXTRA_GAP = 0
    private const val MAX_EXTRA_GAP = 24
    private const val MIN_ELEVATION = 0
    private const val MAX_ELEVATION = 16

    private const val HEADER_STYLE_INTEGRATED = "INTEGRATED"
    private const val HEADER_STYLE_SEPARATED = "SEPARATED"

    private const val RECONCILE_LAYOUT = 1
    private const val RECONCILE_TIPS = 1 shl 1
    private const val RECONCILE_QUICK_SELECT = 1 shl 2

    /** 标题栏容器, 微信把 ViewStub(bkr) inflate 成这个 androidx 控件。 */
    private const val ACTION_BAR_CONTAINER_CLASS = "androidx.appcompat.widget.ActionBarContainer"

    /** 独立聊天 Activity 的公共基类; 这类页面使用窗口级标题栏。 */
    private const val CHATTING_UI_ACTIVITY_CLASS = "com.tencent.mm.ui.chatting.ChattingUI"

    private const val CONV_BOX_ACTIVITY_CLASS =
        "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI"

    private const val BASE_CONVERSATION_ACTIVITY_CLASS =
        "com.tencent.mm.ui.conversation.BaseConversationUI"

    /** 半屏弹窗宿主 (会话内点开新会话等)。窗口顶部带圆角, 标题卡不能贴到最上沿。 */
    private const val HALF_SCREEN_ACTIVITY_CLASS =
        "com.tencent.mm.ui.halfscreen.HalfScreenTransparentActivity"

    /** 半屏弹窗顶部圆角高度, 标题卡在此基础上再留出自己配置的 topGap。 */
    private const val HALF_SCREEN_TOP_GAP_DP = 20

    /** 企业微信会话页，不应应用悬浮标题栏。 */
    private const val ENTERPRISE_CONVERSATION_UI_CLASS =
        "com.tencent.mm.ui.conversation.EnterpriseConversationUI"

    /** 消息列表所在的内容区宿主, 标题区挂件之外的直接子 View 才需要做成悬浮卡。 */
    private const val CHATTING_SCROLL_LAYOUT_CLASS = "com.tencent.mm.pluginsdk.ui.chat.ChattingScrollLayout"

    /** 消息列表与多选快捷按钮所在的内容区 (layout ss 的 bki)。 */
    private const val CHATTING_CONTENT_CLASS = "com.tencent.mm.pluginsdk.ui.chat.ChattingContent"

    /** 内容宿主里这些子 View 不是"标题下挂件", 排除在悬浮卡之外。 */
    private const val ME_HOLDER_VIEW_CLASS = "com.tencent.mm.magicbrush.plugin.emoji.ui.MEHolderView"
    private const val TALK_ROOM_POPUP_NAV_CLASS = "com.tencent.mm.ui.base.TalkRoomPopupNav"

    /** 置顶消息等提示条的宿主 (ViewStub p2f 展开, s3.xml)。 */
    private const val TIPS_BAR_GROUP_CLASS = "com.tencent.mm.ui.tipsbar.ChatTipsBarGroup"

    private val methodTipsExpandAnimationUpdate by dexMethod {
        searchPackages("com.tencent.mm.ui.tipsbar")
        matcher {
            name = "onAnimationUpdate"
            paramTypes("android.animation.ValueAnimator")
            returnType = "void"
            declaredClass {
                addInterface {
                    className = "android.animation.ValueAnimator\$AnimatorUpdateListener"
                }
                addFieldForType(TIPS_BAR_GROUP_CLASS)
                addFieldForType(int)
                fieldCount(2)
            }
            addInvoke {
                declaredClass = "android.animation.ValueAnimator"
                name = "getAnimatedFraction"
                paramTypes()
            }
            addInvoke {
                declaredClass = "android.view.View"
                name = "setOutlineProvider"
                paramTypes("android.view.ViewOutlineProvider")
            }
            addInvoke {
                declaredClass = "android.view.View"
                name = "invalidate"
                paramTypes()
            }
        }
    }

    private val methodTipsFoldAnimationUpdate by dexMethod {
        searchPackages("com.tencent.mm.ui.tipsbar")
        matcher {
            name = "onAnimationUpdate"
            paramTypes("android.animation.ValueAnimator")
            returnType = "void"
            declaredClass {
                addInterface {
                    className = "android.animation.ValueAnimator\$AnimatorUpdateListener"
                }
                addFieldForType(TIPS_BAR_GROUP_CLASS)
                addFieldForType(int)
                addFieldForType(int)
                fieldCount(3)
            }
            addInvoke {
                declaredClass = "android.animation.ValueAnimator"
                name = "getAnimatedFraction"
                paramTypes()
            }
            addInvoke {
                declaredClass = "android.view.View"
                name = "setOutlineProvider"
                paramTypes("android.view.ViewOutlineProvider")
            }
            addInvoke {
                declaredClass = "android.view.View"
                name = "invalidate"
                paramTypes()
            }
        }
    }

    private var cornerRadiusDp by prefOption("floating_chat_header_corner_radius", DEFAULT_CORNER_RADIUS)
    private var sideMarginDp by prefOption("floating_chat_header_side_margin", DEFAULT_SIDE_MARGIN)
    private var topGapDp by prefOption("floating_chat_header_top_gap", DEFAULT_TOP_GAP)
    private var extraGapDp by prefOption("floating_chat_header_extra_gap", DEFAULT_EXTRA_GAP)
    private var elevationDp by prefOption("floating_chat_header_elevation", DEFAULT_ELEVATION)
    private var capsuleLengthDp by prefOption("floating_chat_header_capsule_length", 300)
    private var liquidGlass by prefOption("floating_chat_header_liquid_glass", false)
    private var backgroundTransparency by prefOption("floating_chat_header_background_transparency", 5)
    private var glassTransparency by prefOption("floating_chat_header_glass_transparency", 82)
    private val surfaceTransparency: Int
        get() = (if (liquidGlass) glassTransparency else backgroundTransparency).coerceIn(0, 100)
    /**
     * 标题栏布局：一体式（整块悬浮卡片）/ 分段式（返回、标题、更多三段独立胶囊 + 顶部渐变遮罩）。
     * 空字符串表示还没选过，沿用旧键 [legacySegmentedHeader] 的值。
     */
    private var headerLayoutStyleName by prefOption("floating_chat_header_layout_style", "")

    /** 旧配置键：升级前用「三段式标题栏」开关设置过的人沿用其状态。 */
    private var legacySegmentedHeader by prefOption("floating_chat_header_segmented", false)

    // 分段式依赖微信标题栏内部结构，换个微信版本就可能不生效，默认仍是一体式。
    private val segmentedHeader: Boolean
        get() = when (headerLayoutStyleName) {
            HEADER_STYLE_SEPARATED -> true
            HEADER_STYLE_INTEGRATED -> false
            else -> legacySegmentedHeader
        }

    private fun setHeaderLayoutStyle(name: String) {
        headerLayoutStyleName = name
        // 同步旧键，回退到旧版本时状态不会错位
        legacySegmentedHeader = name == HEADER_STYLE_SEPARATED
    }

    private val convBoxHeaderMargins = WeakHashMap<View, ConvBoxHeaderMargins>()
    private val folderHeaders = WeakHashMap<Activity, View>()
    private val folderTransitionAlphas = WeakHashMap<View, Float>()
    private data class FolderListPadding(val original: Int, val clip: Boolean, var applied: Int)
    private val folderListPaddings = WeakHashMap<ViewGroup, FolderListPadding>()
    private val folderContentTops = WeakHashMap<View, Int>()
    private val folderOverlayModes = WeakHashMap<View, Boolean>()
    private val folderHeaderMissing = java.util.Collections.newSetFromMap(WeakHashMap<Activity, Boolean>())
    private val folderTransitions = WeakHashMap<Activity, Any>()
    private val folderHeaderLayoutListeners = WeakHashMap<View, View.OnLayoutChangeListener>()

    /** 每个会话页布局 (ChattingUILayout) 对应的标题栏容器。 */
    private val headerViews = WeakHashMap<View, View>()

    /** 由半屏弹窗承载的会话布局: 标题卡需要额外让出弹窗顶部圆角高度。 */
    private val halfScreenLayouts = WeakHashMap<View, Boolean>()

    /** 归拢分组页标题栏的原始 topMargin（AppCompat 已把状态栏 inset 算在里面）。 */

    /** 标题栏重挂前在根布局里的原始顶部偏移 (含状态栏 inset), 重挂后当 topMargin 的基准。 */
    private val headerTopOffsets = WeakHashMap<View, Int>()

    /** 每个会话页布局对应的消息列表 RecyclerView, 避免每次高度刷新都做整树 DFS。 */
    private val chatListRecyclers = WeakHashMap<View, View>()

    /** 动画帧直接验证消息列表归属, 普通 reconciliation 负责维护。 */
    private val chatListRecyclerLayouts = WeakHashMap<View, View>()

    /** 消息列表相对 ChattingUILayout 的顶部偏移, 避免动画帧沿父链计算。 */
    private val chatListTopOffsets = WeakHashMap<View, Int>()

    /** 每个会话页布局对应的聊天内容区 (ChattingContent), 多选快捷按钮的宿主。 */
    private val chatContents = WeakHashMap<View, View>()

    /** 每个会话页布局对应的顶部"选择到这里"按钮, inflate 后缓存, 失效则重找。 */
    private val quickSelectUpViews = WeakHashMap<View, View>()

    /** 每个会话页布局对应的内容区宿主 (包含 ChattingScrollLayout 的那个直接子 View)。 */
    private val contentHosts = WeakHashMap<View, View>()

    /** 内容宿主里的悬浮覆盖卡当前最下沿 (ChattingUILayout 坐标系), 列表 padding 用它对齐。 */
    private val overlayCardBottoms = WeakHashMap<View, Int>()

    /** 每个会话页布局对应的 ChatTipsBarGroup, 构造时登记, 不依赖它在树里的具体位置。 */
    private val tipsBarGroups = WeakHashMap<View, View>()

    /** ChatTipsBarGroup 到所属布局的直接映射, 动画回调只读这份缓存。 */
    private val tipsBarGroupLayouts = WeakHashMap<View, View>()

    /** 半屏路径下使用窗口级 ActionBarContainer 时, 已把它所在 ActionBarOverlayLayout 切成 overlay。 */
    private data class WindowBarOverlay(
        val parent: View,
        var background: Drawable?,
        var chatContainer: RelativeLayout? = null,
        var originalTopPadding: Int = 0,
    )
    private val windowBarOverlays = WeakHashMap<View, WindowBarOverlay>()

    /** 标题栏来自窗口级 ActionBarContainer 的布局, 边距按 overlay 坐标算, 不再叠加 layout.paddingTop。 */
    private val windowBarHeaders = WeakHashMap<View, Boolean>()

    /** 已输出过内容宿主子 View 诊断日志的布局。 */
    private val overlayDiagLogged = WeakHashMap<View, Boolean>()

    /** 已报过"组内找不到 dim"的 ChatTipsBarGroup。 */
    private val dimWarned = WeakHashMap<View, Boolean>()

    /** 每个 ChatTipsBarGroup 对应的 dim 子 View 列表 (递归找到后缓存, 避免每帧扫整树)。 */
    private val tipsBarDims = WeakHashMap<View, List<View>>()

    /** 每个 ChatTipsBarGroup 内容列表 (MaxHeightWxRecyclerView), 过渡动画期间用它算高度。 */
    private val tipsBarRecyclers = WeakHashMap<View, View>()

    /** 每个 ChatTipsBarGroup 上次生效的样式 (圆角/阴影值), 变化才重建 outline。 */
    private val tipsBarStyles = WeakHashMap<View, HeaderStyle>()

    /** 置顶消息挂件的卡片体 (s3.xml 的 hyi, RelativeLayout), 重排用。 */
    private val tipsBarCardBodies = WeakHashMap<View, View>()

    /** 已报过"找不到置顶消息卡片体"的组, 避免每帧刷日志。 */
    private val tipsBarBodyWarned = WeakHashMap<View, Boolean>()

    /** 置顶消息"多条"样式的重叠圆角矩形 (s3.xml 的 ovt), 找到后永久压掉。 */
    private val tipsBarOverlapRects = WeakHashMap<View, View>()

    /** 置顶消息挂件的原生分割线 (s3.xml 的 ovu), 颜色借给每行底部的自定义分割线。 */
    private val tipsBarDividers = WeakHashMap<View, View>()

    /** 置顶消息挂件的折叠 handle (s3.xml 的 b1n), 只读可见性判断展开态。 */
    private val tipsBarHandles = WeakHashMap<View, View>()

    /** 每个提示条组取到的分割线颜色 (原生 ovu 的 ColorDrawable)。 */
    private val tipsBarDividerColors = WeakHashMap<View, Int>()

    /** 已装过 adapter 数量 Hook 的置顶消息列表。 */
    private val tipsBarRowHooks = WeakHashMap<View, Boolean>()

    /** 每个置顶消息行根对应的 ×N 角标。 */
    private val tipsBarRowBadges = WeakHashMap<View, TextView>()

    /** 每个置顶消息行根对应的消息 TextView, 角标颜色随它走。 */
    private val tipsBarRowTexts = WeakHashMap<View, TextView>()

    /** 每个置顶消息行根对应的横向 LinearLayout, 展开态上下边距靠它。 */
    private val tipsBarRowLines = WeakHashMap<View, LinearLayout>()

    /** 每个注入行装饰所属的提示条 RecyclerView, 用于精确回收旧列表。 */
    private val tipsBarRowRecyclers = WeakHashMap<View, View>()

    /** 每行横向内容布局被本特性调整前的原始上下边距。 */
    private val tipsBarRowOriginalLineMargins = WeakHashMap<View, IntArray>()

    /** 每个置顶消息行根底部的横向分割线。 */
    private val tipsBarRowDividers = WeakHashMap<View, View>()

    /** 每个提示条组的折叠动画占位层 (s3.xml 的 ovv)。 */
    private val tipsBarPlaceholders = WeakHashMap<View, View>()

    /** 已摘掉微信 item offset 装饰的置顶消息列表。 */
    private val tipsBarOffsetsRemoved = WeakHashMap<View, Boolean>()

    /** adapter 类 → 指向 ChatTipsBarGroup 的字段, getItemCount hook 里反查组用。 */
    private val tipsBarAdapterGroupFields = HashMap<Class<*>, Field>()

    /** 已 hook 过 getItemCount 的 adapter 类, 避免重复 hook。 */
    private val tipsBarAdapterHooked = HashSet<Class<*>>()

    /** 动画监听器类 → 唯一的 ChatTipsBarGroup 字段, 每类只解析一次。 */
    private val animationGroupFields = HashMap<Class<*>, Field>()

    /** 完整叠放计算中使用的提示条有效高度, 动画帧只按差量更新。 */
    private val tipsBarEffectiveHeights = WeakHashMap<View, Int>()

    /** 折叠时 hyi (内容卡) 上次套用的裁剪轮廓高度。 */
    private val tipsBarBodyOutlineHeights = WeakHashMap<View, Int>()

    /** 每个提示条组上次套用的卡片轮廓高度。 */
    private val tipsBarCardOutlineHeights = WeakHashMap<View, Int>()

    /** 主线程轮廓读取复用的 scratch, 动画帧不分配临时 Outline/Rect。 */
    private val outlineScratch = Outline()
    private val outlineRectScratch = Rect()

    /** 折叠稳态的卡片高, 展开动画的起点/折叠动画的终点。 */
    private val tipsBarFoldHeights = WeakHashMap<View, Int>()

    /** 提示条组的动画轮廓: 高度跟随展开/折叠进度, 阴影和行裁剪共用。 */
    private class TipsBarCardOutline : ViewOutlineProvider() {
        var height: Int = 0
        var customShadow = false

        override fun getOutline(view: View, outline: Outline) {
            val r = view.resources.displayMetrics.density * cornerRadiusDp
            outline.setRoundRect(0, 0, view.width, height.coerceAtLeast(1), r)
            outline.alpha = if (customShadow) 0f else 1f
        }
    }

    /** hyi 的裁剪轮廓: 折叠时由我们驱动, 把行从底部逐行裁掉。 */
    private class TipsBarBodyOutline : ViewOutlineProvider() {
        var height: Int = 0

        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, height.coerceAtLeast(1), 0f)
        }
    }

    /** 消息列表 RecyclerView 由微信自己设的原始 top padding。 */
    private val chatListBasePaddings = WeakHashMap<View, Int>()

    private class TrackedViewListeners(
        val attachListener: View.OnAttachStateChangeListener,
        val layoutListener: View.OnLayoutChangeListener,
    )

    private class LayoutTracker(val layout: View) {
        var active = true
        var pendingFlags = 0
        var observer: ViewTreeObserver? = null
        var oneShotPreDraw: ViewTreeObserver.OnPreDrawListener? = null
        var reparentRunnable: Runnable? = null
        val observedViews = WeakHashMap<View, TrackedViewListeners>()
    }

    private val layoutTrackers = WeakHashMap<View, LayoutTracker>()
    private val layoutAttachListeners = WeakHashMap<View, View.OnAttachStateChangeListener>()
    private val tipsGroupAttachListeners = WeakHashMap<View, View.OnAttachStateChangeListener>()

    /** 根布局不是 RelativeLayout 而放弃重挂的布局, 不再每帧重试。 */
    private val reparentBlocked = WeakHashMap<View, Boolean>()

    /** 已报过"找不到标题栏/消息列表"的布局, 避免每帧刷日志。 */
    private val lookupWarned = WeakHashMap<View, Boolean>()

    /** 上次实际套用的样式, 配置变化后下一帧自动重刷。 */
    private val headerStyles = WeakHashMap<View, HeaderStyle>()

    /** 三段式标题栏底图（背景 Drawable）, 以及它接管前的原背景。 */
    private val headerBackgrounds = WeakHashMap<View, HeaderBackground>()

    /** 标题栏上方/背后的渐变遮罩, 让消息从栏后透出来。 */
    private val headerScrims = WeakHashMap<View, View>()
    private var scrimGradient: GradientDrawable? = null
    private var scrimGradientDark: Boolean? = null

    /** 消息列表原始的 clipToPadding, 关闭特性时还原。 */
    private val chatListClipToPaddings = WeakHashMap<ViewGroup, Boolean>()

    private data class HeaderStyle(val cornerRadiusDp: Int, val elevationDp: Int, val transparent: Boolean = false)

    /**
     * 一体式绘制整块卡片，分段式沿用返回、标题和更多的独立胶囊。
     *
     * 画在背景 Drawable 里而不是额外加一个装饰子 View：ActionBarContainer 的 onMeasure
     * 只测量它认识的那几个子控件，塞进去的 View 会被量成 0×0；背景 Drawable 的 bounds
     * 天然等于标题栏自身，子控件坐标直接可用，也不需要改任何布局。
     */
    private class HeaderBackground(private val host: View) : Drawable() {
        private val cleared = FloatingChatNativeSurface()
        private val dividers = WeakHashMap<LinearLayout, Drawable>()
        private val separatorImages = WeakHashMap<ImageView, Drawable>()
        private data class WindowDivider(val field: Field, var original: Drawable? = null)
        private val windowDividers = WeakHashMap<View, WindowDivider?>()
        private var glass: FloatingChatBackdrop? = null
        private var observer: ViewTreeObserver? = null
        private var preDraw: ViewTreeObserver.OnPreDrawListener? = null
        var appliedTransparency = -1
        private var ownerLayout: java.lang.ref.WeakReference<View>? = null
        private var suspended = false
        private var suspendedElevation: Float? = null
        private var folderWindowHeader = false
        private var folderTransitioning = false
        private var folderTransitionElevation: Float? = null


        fun setFolderTransitioning(value: Boolean) {
            if (folderTransitioning == value) return
            folderTransitioning = value
            if (folderWindowHeader) {
                if (value) {
                    folderTransitionElevation = host.elevation
                    host.elevation = 0f
                } else {
                    folderTransitionElevation?.let { if (!suspended && host.elevation == 0f) host.elevation = it }
                    folderTransitionElevation = null
                }
            }
            shadow.clear()
            host.invalidateOutline()
            host.invalidate()
        }

        fun setFolderWindowHeader(value: Boolean) {
            if (folderWindowHeader == value) return
            setFolderTransitioning(false)
            folderWindowHeader = value
            shadow.clear()
            host.invalidate()
        }

        fun bindOwner(layout: View?) {
            ownerLayout = layout?.let { java.lang.ref.WeakReference(it) }
            setSuspended(false)
        }

        private fun ownerVisible(): Boolean = !suspended &&
            (ownerLayout == null || ownerLayout?.get()?.isShown == true)

        fun setSuspended(value: Boolean) {
            if (suspended == value) return
            suspended = value
            if (value) {
                stopSampling()
                restoreTitleWidths()
                shadow.clear()
                // 一体式还有系统 outline 投影，单纯停止 Drawable 绘制并不能消除它。
                suspendedElevation = host.elevation
                host.elevation = 0f
            } else {
                suspendedElevation?.let { if (host.elevation == 0f) host.elevation = it }
                suspendedElevation = null
                if (segmentedHeader && host.background === this) updateTitleWidths()
            }
            host.invalidateOutline()
            host.invalidate()
        }

        fun updateSource(source: View?) {
            if (Build.VERSION.SDK_INT < 31) return
            val wallpaper = source?.let(FloatingChatBackdrop::findWallpaper)
            if (glass?.source === source && glass?.wallpaper === wallpaper) return
            stopSampling()
            if (source == null || !FloatingChatBackdrop.canSample(host, source)) return
            val tree = source.viewTreeObserver.takeIf { it.isAlive } ?: return
            val backdrop = FloatingChatBackdrop(host, source, wallpaper)
            glass = backdrop
            var firstRow: View? = null
            var rowTop = Int.MIN_VALUE
            val listener = ViewTreeObserver.OnPreDrawListener {
                if (host.background !== this || !host.isAttachedToWindow || !source.isAttachedToWindow) {
                    stopSampling()
                } else if (ownerVisible()) {
                    // 列表滚动可只移动子项，列表自身的窗口坐标和 dirty 标记都可能不变。
                    val row = if (folderWindowHeader) (source as? ViewGroup)?.getChildAt(0) else null
                    val top = row?.top ?: Int.MIN_VALUE
                    val moved = firstRow !== row || rowTop != top
                    firstRow = row
                    rowTop = top
                    if (!FloatingChatMediaVisibility.watch(host) && host.isShown && (moved || backdrop.needsUpdate())) host.invalidate()
                }
                true
            }
            observer = tree
            preDraw = listener
            tree.addOnPreDrawListener(listener)
        }

        private fun stopSampling() {
            preDraw?.let { listener ->
                val tree = observer?.takeIf { it.isAlive } ?: host.viewTreeObserver
                if (tree.isAlive) tree.removeOnPreDrawListener(listener)
            }
            observer = null
            preDraw = null
            glass = null
        }

        fun clearDecoration(view: View, clearBackground: Boolean = true) {
            if (clearBackground) cleared.updateBackground(view, null)
            cleared.clearForeground(view)
            if (view is LinearLayout && view.orientation == LinearLayout.VERTICAL) {
                view.dividerDrawable?.let {
                    dividers[view] = it
                    view.dividerDrawable = null
                }
            }
        }

        fun clearSeparatorImage(view: ImageView) {
            view.drawable?.let {
                separatorImages[view] = it
                view.setImageDrawable(null)
            }
        }

        fun clearWindowDivider(view: View) {
            if (!windowDividers.containsKey(view)) {
                // AppCompat 在 draw 中单独画窗口分隔线，清空普通背景和前景影响不到这一层。
                val fields = view.javaClass.declaredFields.filter {
                    it.type == Drawable::class.java && !java.lang.reflect.Modifier.isStatic(it.modifiers)
                }
                val field = fields.firstOrNull { it.name == "mWindowContentOverlay" } ?: fields.singleOrNull()
                windowDividers[view] = field?.let { WindowDivider(it.apply { isAccessible = true }) }
            }
            val divider = windowDividers[view] ?: return
            val drawable = divider.field.get(view) as? Drawable ?: return
            divider.original = drawable
            divider.field.set(view, null)
            view.invalidate()
        }

        fun restore() {
            setSuspended(false)
            restoreTitleWidths()
            shadow.clear()
            stopSampling()
            cleared.restore()
            windowDividers.forEach { (view, divider) ->
                if (divider != null && divider.original != null && divider.field.get(view) == null) {
                    divider.field.set(view, divider.original)
                    view.invalidate()
                }
            }
            windowDividers.clear()
            dividers.forEach { (view, original) ->
                if (view.dividerDrawable == null) view.dividerDrawable = original
            }
            dividers.clear()
            separatorImages.forEach { (view, original) ->
                if (view.drawable == null) view.setImageDrawable(original)
            }
            separatorImages.clear()
            if (host.background === this) host.background = originalBackground
        }

        override fun getPadding(padding: Rect): Boolean =
            originalBackground?.getPadding(padding) ?: super.getPadding(padding)


        /** 接管前的原背景, 关闭特性时还原。 */
        val originalBackground: Drawable? = host.background

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val leftSegment = RectF()
        private val rightSegment = RectF()
        private data class TitleWidth(val original: Int, val applied: Int)
        private val titleWidths = WeakHashMap<TextView, TitleWidth>()
        private var segmentRoles: SegmentRoles? = null
        private var titleBudget: TitleBudget? = null
        private val unreadSurface = FloatingChatNativeSurface()
        private var unreadView: TextView? = null
        private var unreadDark: Boolean? = null
        private var unreadDrawable: GradientDrawable? = null
        private val unreadPattern = Regex("""[0-9]+\+?""")

        private fun styleUnread(view: TextView?) {
            if (unreadView !== view) {
                unreadView?.let(unreadSurface::restore)
                unreadView = view
            }
            if (view == null) return
            val dark = host.context.isDarkMode
            if (unreadDrawable == null || unreadDark != dark) {
                unreadDark = dark
                unreadDrawable = GradientDrawable().apply {
                    cornerRadius = 24 * host.resources.displayMetrics.density
                    setColor(if (dark) 0x44FFFFFF else 0x20000000)
                }
            }
            unreadSurface.updateBackground(view, unreadDrawable)
        }
        private var titleObserver: ViewTreeObserver? = null
        private var titlePreDraw: ViewTreeObserver.OnPreDrawListener? = null

        private fun stopTitleTracking() {
            titlePreDraw?.let { listener ->
                val tree = titleObserver?.takeIf { it.isAlive } ?: host.viewTreeObserver
                if (tree.isAlive) tree.removeOnPreDrawListener(listener)
            }
            titleObserver = null
            titlePreDraw = null
        }

        private fun ensureTitleTracking() {
            if (!host.isAttachedToWindow) return
            val tree = host.viewTreeObserver
            if (!tree.isAlive) return
            if (titlePreDraw != null && titleObserver === tree) return
            stopTitleTracking()
            val listener = ViewTreeObserver.OnPreDrawListener {
                if (host.background !== this || !host.isAttachedToWindow) {
                    stopTitleTracking()
                } else if (ownerVisible()) {
                    updateTitleWidths()
                }
                true
            }
            titleObserver = tree
            titlePreDraw = listener
            tree.addOnPreDrawListener(listener)
        }

        fun restoreTitleWidths() {
            stopTitleTracking()
            styleUnread(null)
            segmentRoles = null
            titleBudget = null
            titleWidths.forEach { (view, state) ->
                if (view.maxWidth == state.applied) view.maxWidth = state.original
            }
            titleWidths.clear()
        }
        private val glassRim = FloatingChatGlassRim()
        private val shadow = FloatingChatShadow(host) { host.background === this && ownerVisible() }
        private val shadowPieces = ArrayList<FloatingChatShadow.Piece>(3)

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun draw(canvas: Canvas) {
            if (!ownerVisible()) {
                shadow.clear()
                return
            }
            shadowPieces.clear()
            try {
                drawCard(canvas)
            } finally {
                // 文件夹标题属于原生窗口切换动画；不得把它的投影留在该窗口根叠层。
                if (folderWindowHeader && folderTransitioning) shadow.clear()
                else shadow.update(
                    shadowPieces, elevationDp, softened = liquidGlass,
                    lightGlass = liquidGlass && !host.context.isDarkMode,
                    localOverlay = folderWindowHeader,
                )
            }
        }

        private fun drawCard(canvas: Canvas) {
            if (bounds.width() <= 0 || bounds.height() <= 0) return
            val density = host.resources.displayMetrics.density
            val dark = host.context.isDarkMode
            val opacity = (100 - surfaceTransparency) * 255 / 100
            val fill = (opacity shl 24) or (if (dark) 0x242424 else 0xFFFFFF)
            val stroke = ((opacity * (if (dark) 36 else 31) / 255) shl 24) or
                (if (dark) 0xFFFFFF else 0x000000)

            if (Build.VERSION.SDK_INT >= 31) glass?.record(canvas, bounds)
            if (!segmentedHeader) {
                rect.set(bounds)
                val radius = (cornerRadiusDp * density).coerceAtMost(minOf(rect.width(), rect.height()) / 2f)
                drawSurface(canvas, radius, fill, if (dark) stroke else Color.TRANSPARENT)
                return
            }

            val geometry = measureSegments(density) ?: return
            for (segment in listOf(leftSegment, rightSegment)) {
                if (segment.isEmpty) continue
                rect.set(segment)
                drawSurface(canvas, minOf(rect.height(), rect.width()) / 2f, fill, stroke)
            }
            drawTitlePill(canvas, geometry, fill, stroke, density)
        }

        /**
         * Role discovery is keyed by the visible native controls, NOT laid-out coordinates.
         * Changing a TextView's maxWidth moves adjacent badges; reclassifying those badges
         * on each pre-draw creates a two-state measure/layout feedback loop.
         */
        private data class SegmentRoles(
            val allTitles: List<TextView>,
            val allIcons: List<View>,
            val hostWidth: Int,
            val direction: Int,
            val titles: List<TextView>,
            val badges: List<View>,
            val leftIcons: List<View>,
            val rightIcons: List<View>,
            val unread: TextView?,
            val unreadWidth: Int,
        )

        private data class TitleBudget(
            val roles: SegmentRoles,
            val capsuleDp: Int,
            val density: Float,
            val limit: Int,
        )

        private data class TitleGeometry(
            val roles: SegmentRoles,
            val safeLeft: Float,
            val safeRight: Float,
        ) {
            val titles get() = roles.titles
            val badges get() = roles.badges
        }

        private fun ancestry(view: View): List<View> {
            val path = ArrayList<View>()
            var current: View? = view
            while (current != null) {
                path += current
                if (current === host) break
                current = current.parent as? View
            }
            return path
        }

        /** Smaller distance = closer native container; unrelated branches meet at the host. */
        private fun commonDistance(a: List<View>, b: List<View>): Int {
            for ((i, node) in a.withIndex()) {
                val j = b.indexOfFirst { it === node }
                if (j >= 0) return i + j
            }
            return Int.MAX_VALUE
        }

        private fun resourceName(view: View): String =
            if (view.id == View.NO_ID) "" else runCatching {
                view.resources.getResourceEntryName(view.id)
            }.getOrDefault("").lowercase(java.util.Locale.ROOT)

        private fun isTitleBadge(view: View): Boolean {
            val name = resourceName(view)
            val description = view.contentDescription?.toString().orEmpty().lowercase(java.util.Locale.ROOT)
            return listOf("mute", "silent", "silence", "disturb", "enterprise", "wework", "workwx", "chatroom_count")
                .any { name.contains(it) || description.contains(it) } ||
                listOf("免打扰", "静音", "企业微信", "群人数").any { description.contains(it) }
        }

        private fun hasIndependentAction(path: List<View>, titlePath: List<View>): Boolean {
            // A click listener on the shared title container is not a navigation action.
            return path.takeWhile { node -> titlePath.none { it === node } }
                .any { it.isClickable || it.isLongClickable }
        }

        private fun resolveSegmentRoles(density: Float): SegmentRoles? {
            val group = host as? ViewGroup ?: return null
            val width = bounds.width().toFloat()
            if (width <= 0f || bounds.height() <= 0) return null
            val icons = ArrayList<View>(6)
            val titles = ArrayList<TextView>(3)
            for (i in 0 until group.childCount) collect(group.getChildAt(i), icons, titles, 0)
            val returnIcon = icons.filterNot(::isTitleBadge).minByOrNull(::centerXInHost)
                ?.takeIf { centerXInHost(it) < width * .22f }
            // 微信原生返回区的未读数字，不额外创建控件，也不把它当作标题。
            val unread = returnIcon?.let { back ->
                titles.firstOrNull {
                    unreadPattern.matches(it.text.toString().trim()) &&
                        it.width <= 56 * density &&
                        centerXInHost(it) < width * .30f &&
                        centerXInHost(it) >= centerXInHost(back) &&
                        centerXInHost(it) - centerXInHost(back) <= 56 * density
                }
            }
            val previous = segmentRoles
            if (previous != null && previous.hostWidth == bounds.width() &&
                previous.direction == host.layoutDirection && previous.allIcons == icons &&
                previous.allTitles == titles && previous.unread === unread &&
                previous.unreadWidth == (unread?.width ?: 0)) return previous

            val central = titles.filter { it !== unread && centerXInHost(it) in width * .30f..width * .70f }
            // Keep the same primary title when a mute/subtitle icon is toggled. A long
            // title may be moved by native layout after being capped, but its role is unchanged.
            val title = previous?.titles?.firstOrNull { it in titles && it !== unread }
                ?: central.maxByOrNull { it.width.toLong() * it.height }
            val sameTitle = title != null && previous != null && previous.titles.firstOrNull() === title &&
                previous.hostWidth == bounds.width() && previous.direction == host.layoutDirection
            val candidates = icons.filterNot { isTitleBadge(it) || (sameTitle && it in previous?.badges.orEmpty()) }
            val leftmost = candidates.minByOrNull(::centerXInHost)?.takeIf { centerXInHost(it) < width * .30f }
            val rightmost = candidates.maxByOrNull(::centerXInHost)?.takeIf { it !== leftmost && centerXInHost(it) > width * .70f }
            val titlePath = title?.let(::ancestry).orEmpty()
            val leftPath = leftmost?.let(::ancestry).orEmpty()
            val rightPath = rightmost?.let(::ancestry).orEmpty()

            val titleLines = if (title == null) emptyList() else listOf(title) + central.filter {
                it !== title && kotlin.math.abs(centerXInHost(it) - centerXInHost(title)) <= 36 * density &&
                    kotlin.math.abs(offsetInHost(it, false) + it.height / 2f -
                        offsetInHost(title, false) - title.height / 2f) <= 32 * density
            }
            val left = ArrayList<View>()
            val right = ArrayList<View>()
            val badges = ArrayList<View>()
            for (icon in icons) {
                when {
                    icon === leftmost -> left += icon
                    icon === rightmost -> right += icon
                    title == null -> {
                        if (centerXInHost(icon) < width * .30f) left += icon
                        else if (centerXInHost(icon) > width * .70f) right += icon
                    }
                    isTitleBadge(icon) -> badges += icon
                    sameTitle && icon in previous?.badges.orEmpty() -> badges += icon
                    sameTitle && icon in previous?.leftIcons.orEmpty() -> left += icon
                    sameTitle && icon in previous?.rightIcons.orEmpty() -> right += icon
                    else -> {
                        val path = ancestry(icon)
                        val titleDistance = commonDistance(path, titlePath)
                        val leftDistance = commonDistance(path, leftPath)
                        val rightDistance = commonDistance(path, rightPath)
                        val x = centerXInHost(icon)
                        val independent = hasIndependentAction(path, titlePath)
                        // Prefer structural affiliation with the title over a coordinate
                        // threshold. Non-action inline images belong to the center even
                        // when a long title has pushed them into the old right-side zone.
                        when {
                            titleDistance < minOf(leftDistance, rightDistance) -> badges += icon
                            independent && x < width * .30f && leftDistance <= rightDistance -> left += icon
                            independent && x > width * .70f && rightDistance <= leftDistance -> right += icon
                            else -> badges += icon
                        }
                    }
                }
            }
            unread?.let { left += it }
            return SegmentRoles(titles, icons, bounds.width(), host.layoutDirection,
                titleLines, badges, left, right, unread, unread?.width ?: 0).also {
                segmentRoles = it
                titleBudget = null
                if (previous != null && (previous.badges != it.badges ||
                        previous.leftIcons != it.leftIcons || previous.rightIcons != it.rightIcons)) {
                    WeLogger.d(TAG, "segment roles changed: titles=${it.titles.size}, badges=${it.badges.size}, left=${it.leftIcons.size}, right=${it.rightIcons.size}")
                }
            }
        }

        private fun measureSegments(density: Float): TitleGeometry? {
            val roles = resolveSegmentRoles(density) ?: return null
            measureIconSegment(roles.leftIcons, leftSegment, density)
            measureIconSegment(roles.rightIcons, rightSegment, density)
            val gap = 6 * density
            val safeLeft = (if (leftSegment.isEmpty) bounds.left.toFloat() else leftSegment.right) + gap
            val safeRight = (if (rightSegment.isEmpty) bounds.right.toFloat() else rightSegment.left) - gap
            return TitleGeometry(roles, safeLeft, safeRight)
        }

        private fun textBounds(title: TextView): RectF {
            val x = offsetInHost(title, true) + title.totalPaddingLeft
            val y = offsetInHost(title, false)
            val line = title.layout
            val left = x + (line?.getLineLeft(0) ?: 0f)
            val right = x + (line?.getLineRight(0) ?: (title.width - title.totalPaddingLeft).toFloat())
            return RectF(left, y, right, y + title.height)
        }

        /**
         * Allocate the title width once per visible-role/host-size/configuration change.
         * Sampling the backdrop and moving inline badges must never change the width budget.
         */
        fun updateTitleWidths() {
            if (!segmentedHeader) {
                restoreTitleWidths()
                return
            }
            if (!ownerVisible()) return
            ensureTitleTracking()
            val density = host.resources.displayMetrics.density
            val geometry = measureSegments(density) ?: return
            styleUnread(geometry.roles.unread)
            val available = geometry.safeRight - geometry.safeLeft
            if (available <= 0f || geometry.titles.isEmpty()) return
            val cached = titleBudget
            val budget = if (cached != null && cached.roles === geometry.roles &&
                cached.capsuleDp == capsuleLengthDp && cached.density == density) cached
            else {
                val preferred = if (capsuleLengthDp > 0) minOf(available, capsuleLengthDp * density) else available
                // Full native badge footprints (including padding), reserved before text.
                val reserved = geometry.badges.sumOf { badge ->
                    val image = badge as? ImageView
                    val drawableWidth = image?.drawable?.intrinsicWidth?.coerceIn(0, (48 * density).toInt()) ?: 0
                    maxOf(badge.width, drawableWidth + badge.paddingLeft + badge.paddingRight).toLong()
                }.toFloat()
                val limit = (preferred - 28 * density - reserved).toInt().coerceAtLeast(1)
                TitleBudget(geometry.roles, capsuleLengthDp, density, limit).also { titleBudget = it }
            }
            titleWidths.keys.toList().filter { it !in geometry.titles }.forEach { view ->
                val state = titleWidths.remove(view) ?: return@forEach
                if (view.maxWidth == state.applied) view.maxWidth = state.original
            }
            for (view in geometry.titles) {
                val state = titleWidths[view]
                val original = if (state != null && view.maxWidth == state.applied) state.original else view.maxWidth
                // maxWidth=-1 denotes no pixel limit (ems mode). Do not override native ems settings.
                if (original < 0) continue
                val next = minOf(original, budget.limit)
                // Never fight the host by writing the same maxWidth on every pre-draw.
                // A new budget or a genuinely changed native limit gets one new application.
                val changed = cached !== budget || state == null || state.original != original || state.applied != next
                if (changed && view.maxWidth != next) view.maxWidth = next
                titleWidths[view] = TitleWidth(original, next)
            }
        }

        private fun collect(
            view: View,
            icons: MutableList<View>,
            titles: MutableList<TextView>,
            depth: Int,
        ) {
            if (depth > 6 || view.visibility != View.VISIBLE || view.alpha == 0f || view.width <= 0 || view.height <= 0) return
            if (view is ImageView && view.drawable != null) icons += view
            if (view is TextView && !view.text.isNullOrBlank()) titles += view
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    collect(view.getChildAt(i), icons, titles, depth + 1)
                }
            }
        }

        /** 子控件坐标是相对直接父容器的, 沿着父链累加到标题栏坐标系。 */
        private fun offsetInHost(view: View, horizontal: Boolean): Float {
            var value = 0f
            var current: View? = view
            while (current != null && current !== host) {
                value += if (horizontal) {
                    current.left + current.translationX
                } else {
                    current.top + current.translationY
                }
                current = current.parent as? View
            }
            return value
        }

        private fun centerXInHost(view: View): Float =
            offsetInHost(view, true) + view.width / 2f

        // 按每侧实际可见的图标范围确定底板，适配返回键旁有额外按钮的会话。
        private fun measureIconSegment(icons: List<View>, result: RectF, density: Float) {
            result.setEmpty()
            for (icon in icons) {
                val x = centerXInHost(icon)
                val y = offsetInHost(icon, false) + icon.height * 0.5f
                val drawable = (icon as? ImageView)?.drawable
                val w = (drawable?.intrinsicWidth ?: 0).takeIf { it > 0 } ?: icon.width
                val h = (drawable?.intrinsicHeight ?: 0).takeIf { it > 0 } ?: icon.height
                val halfWidth = if (icon is TextView) icon.width * 0.5f
                    else minOf(w.toFloat(), icon.width.toFloat(), 28 * density) * 0.5f
                val halfHeight = minOf(h.toFloat(), icon.height.toFloat(), 28 * density) * 0.5f
                result.union(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight)
            }
            if (result.isEmpty) return
            val halfHeight = maxOf(20 * density, result.height() * 0.5f)
                .coerceAtMost(bounds.height() * 0.5f)
            val halfWidth = maxOf(halfHeight, result.width() * 0.5f + 8 * density)
                .coerceAtMost(bounds.width() * 0.5f)
            val x = result.centerX().coerceIn(bounds.left + halfWidth, bounds.right - halfWidth)
            val y = result.centerY().coerceIn(bounds.top + halfHeight, bounds.bottom - halfHeight)
            result.set(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight)
        }

        private fun drawTitlePill(
            canvas: Canvas,
            geometry: TitleGeometry,
            fill: Int,
            stroke: Int,
            density: Float,
        ) {
            if (geometry.titles.isEmpty() || geometry.safeRight <= geometry.safeLeft) return
            val content = RectF()
            geometry.titles.forEach { content.union(textBounds(it)) }
            geometry.badges.forEach { icon ->
                val x = offsetInHost(icon, true)
                val y = offsetInHost(icon, false)
                content.union(x, y, x + icon.width, y + icon.height)
            }
            if (content.isEmpty) return
            val left = content.left - 14 * density
            val right = content.right + 14 * density
            val available = geometry.safeRight - geometry.safeLeft
            val desired = if (capsuleLengthDp > 0) maxOf(capsuleLengthDp * density, right - left) else right - left
            val width = minOf(desired, available)
            val pillLeft = (content.centerX() - width / 2f).coerceIn(geometry.safeLeft, maxOf(geometry.safeLeft, geometry.safeRight - width))
            // One capsule contains both native title lines; the single-line appearance remains unchanged.
            val height = maxOf(44 * density, content.height() + 4 * density)
                .coerceAtMost((bounds.height() - 2 * density).coerceAtLeast(0f))
            if (height <= 0f) return
            val top = (content.centerY() - height / 2f).coerceIn(bounds.top + density, maxOf(bounds.top + density, bounds.bottom - density - height))
            rect.set(pillLeft, top, pillLeft + width, top + height)
            drawSurface(canvas, minOf(rect.height(), rect.width()) / 2f, fill, stroke)
        }

        private fun drawSurface(canvas: Canvas, radius: Float, fill: Int, stroke: Int) {
            if (elevationDp > 0 && (segmentedHeader || liquidGlass || surfaceTransparency > 0)) {
                shadowPieces += FloatingChatShadow.Piece(RectF(rect), radius)
            }
            if (Build.VERSION.SDK_INT >= 31) glass?.draw(canvas, rect, radius, liquidGlass)
            paint.style = Paint.Style.FILL
            paint.color = fill
            canvas.drawRoundRect(rect, radius, radius, paint)
            val density = host.resources.displayMetrics.density
            if (liquidGlass && Build.VERSION.SDK_INT >= 31) {
                glassRim.draw(canvas, rect, radius, density, dark = host.context.isDarkMode)
            } else if (stroke != Color.TRANSPARENT) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = density
                paint.color = stroke
                canvas.drawRoundRect(rect, radius, radius, paint)
            }
        }
    }

    override fun onEnable() {
        FloatingChatMediaVisibility.install()
        cacheAnimationGroupFields()
        methodTipsExpandAnimationUpdate.hookAfter {
            val group = animationGroup(thisObject!!) ?: return@hookAfter
            onTipsAnimationFrame(group)
        }
        methodTipsFoldAnimationUpdate.hookAfter {
            val group = animationGroup(thisObject!!) ?: return@hookAfter
            onTipsAnimationFrame(group)
        }

        hookViewConstructors(ChattingUILayout::class.java, ::ensureLayoutAttachListener)

        // 通知半屏/全屏路径下 ChatFooter 一定存在且稳定 attach, 借它兜底追踪 ChattingUILayout:
        // 这些路径的 ChattingUILayout 可能由微信布局预取线程提前 inflate, 构造 hook/attach 监听会漏。
        ChatFooter::class.reflekt().firstMethodOrNull { name = "onAttachedToWindow" }?.hookAfter {
            val footer = thisObject as? ChatFooter ?: return@hookAfter
            footer.findAncestorChattingUILayout()?.let { layout ->
                ensureLayoutAttachListener(layout)
                trackLayout(layout)
            }
        } ?: WeLogger.w(TAG, "ChatFooter.onAttachedToWindow hook target not found")

        // 运行中才打开本特性时, 已有会话的布局早已构造完, attach 监听不会再触发;
        // 下一次布局 (切会话/键盘/旋转) 到来时补挂追踪, 之后的 pre-draw 完成全部改造。
        // onLayout 沿继承链命中 KeyboardLinearLayout.onLayout —— ChattingUILayout 运行时
        // 实际派发的 override, 只影响这一小簇布局类, 不会波及全进程。
        ChattingUILayout::class.reflekt().firstMethodOrNull {
            name = "onLayout"
            superclass()
        }?.hookAfter {
            val layout = thisObject
            if (layout !is ChattingUILayout) return@hookAfter
            trackLayout(layout)
            scheduleReconcile(layout, RECONCILE_LAYOUT)
        } ?: WeLogger.w(TAG, "onLayout hook target not found")

        ChattingUILayout::class.reflekt().firstMethodOrNull { name = "fitSystemWindows" }
            ?.hookAfter {
                val layout = thisObject as? ChattingUILayout ?: return@hookAfter
                prepareImmersiveLayout(layout, layout.context.activityOrNull())
            }

        CONV_BOX_ACTIVITY_CLASS.toClass().reflekt().firstMethodOrNull {
            name = "onCreate"
            parameters(Bundle::class)
        }?.hookAfter {
            applyConvBoxCardWhenReady(thisObject as Activity)
        } ?: WeLogger.w(TAG, "ConvBoxServiceConversationUI.onCreate hook target not found")

        BASE_CONVERSATION_ACTIVITY_CLASS.toClass().reflekt().firstMethodOrNull {
            name = "resumeMainFragment"
            parameters()
        }?.hookAfter {
            val activity = thisObject as Activity
            folderTransitions.remove(activity)
            // 等正文重新可见、内嵌聊天退出后，由 reconcileFolderHeader 恢复外层标题。
            applyConvBoxCardWhenReady(activity)
        } ?: WeLogger.w(TAG, "BaseConversationUI.resumeMainFragment hook target not found")

        if (HostInfo.versionCode == 3240L) {
            val folderFragment = (CONV_BOX_ACTIVITY_CLASS + "\$ConvBoxServiceConversationFmUI").toClass()
            folderFragment.getDeclaredMethod("initView").hookAfter {
                val activity = runCatching {
                    thisObject?.javaClass?.getMethod("getActivity")?.invoke(thisObject) as? Activity
                }.getOrNull() ?: return@hookAfter
                applyConvBoxCardWhenReady(activity)
            }
            // 宿主 fitSystemWindows 会重写 ActionBarContainer 的三边 margin。
            // 在原生写入之后及本轮测量之前恢复用户值，限定已认领的文件夹窗口。
            val overlayClass = "androidx.appcompat.widget.ActionBarOverlayLayout".toClass()
            // 3240 的 onMeasure 在 w 的副本上叠加标题高度，再分发给 ContentFrameLayout。
            // 仅还原已接管窗口的原始 inset，不改宿主的 Rect 或其它窗口。
            val baseInsets = overlayClass.getDeclaredField("w").apply { isAccessible = true }
            "androidx.appcompat.widget.ContentFrameLayout".toClass()
                .getDeclaredMethod("a", Rect::class.java).hookBefore {
                    val overlay = (thisObject as? View)?.parent as? View ?: return@hookBefore
                    if (!isActive || !folderOverlayModes.containsKey(overlay)) return@hookBefore
                    val header = folderHeaders[overlay.context.activityOrNull()] ?: return@hookBefore
                    if (header.parent !== overlay) return@hookBefore
                    val raw = baseInsets.get(overlay) as Rect
                    val sent = args[0] as Rect
                    if (sent.top > raw.top) args[0] = Rect(sent).apply { top = raw.top }
                }
            overlayClass.getDeclaredMethod("fitSystemWindows", Rect::class.java).hookAfter {
                val overlay = thisObject as? View ?: return@hookAfter
                reapplyFolderWindowMargins(overlay, requestLayout = true)
            }
            overlayClass.getDeclaredMethod("onMeasure", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .hookBefore {
                    val overlay = thisObject as? View ?: return@hookBefore
                    reapplyFolderWindowMargins(overlay, requestLayout = false)
                }
            // 容器初始化也会准备折叠会话，不能用 prepareChattingFragment 判断用户点击。
            // 在 reconcileFolderHeader 中只绑定当前文件夹的实际列表。
        }

        val tipsGroupClass = TIPS_BAR_GROUP_CLASS.toClass()
        tipsGroupClass.reflekt().firstMethodOrNull {
            name = "setListViewPaddingTop"
        }?.hookBefore {
            val group = thisObject as? View ?: return@hookBefore
            if (!group.isAttachedToWindow) return@hookBefore
            ensureTipsGroupAttachListener(group)
            val layout = ownerLayoutForTipsGroup(group) ?: return@hookBefore
            if (layoutTrackers[layout]?.active != true || tipsBarGroups[layout] !== group) return@hookBefore
            scheduleReconcile(layout, RECONCILE_TIPS)

            // 在插件已算出卡片高度并接管消息列表留白后，才跳过微信的补偿。
            val recycler = chatListRecyclers[layout] ?: return@hookBefore
            if (recycler.isAttachedToWindow && chatListBasePaddings.containsKey(recycler) &&
                tipsBarEffectiveHeights.containsKey(group)
            ) {
                result = null
            }
        } ?: WeLogger.w(TAG, "ChatTipsBarGroup.setListViewPaddingTop hook target not found")

        hookViewConstructors(tipsGroupClass, ::ensureTipsGroupAttachListener)
    }

    private fun hookViewConstructors(viewClass: Class<*>, onConstructed: (View) -> Unit) {
        val constructors = viewClass.reflekt().constructors()
        val installed = constructors.count { constructor ->
            runCatching {
                constructor.hookAfter {
                    if (hasThrowable()) return@hookAfter
                    val view = thisObject as? View ?: return@hookAfter
                    onConstructed(view)
                }
            }.onFailure {
                WeLogger.d(TAG, "failed to hook ${constructor.self.toGenericString()}", it)
            }.isSuccess
        }
        if (installed == 0) {
            WeLogger.w(TAG, "${viewClass.simpleName} constructor hooks unavailable")
        }
    }

    /**
     * 装载完成后的补挂（见 [ILateAttach]）：v349 起装载在后台线程进行，冷启动时
     * 聊天页布局可能先于 hook 建好，构造 / attach 两条路径都错过，悬浮标题栏要等
     * 下一次 onLayout 才恢复。这里对当前已存在的 ChattingUILayout 直接走一遍
     * track + reconcile，不用等用户操作。
     */
    override fun onLoaderReady() {
        if (!isActive) return
        runCatching {
            val activity = getTopMostActivity() ?: return@runCatching
            // 只在聊天页做遍历：首页等其他页面的视图树不扫（避免无谓的主线程开销）。
            if (!activity.javaClass.name.contains("Chatting")) return@runCatching
            val decor = activity.window?.decorView ?: return@runCatching
            val layout = findChattingUILayout(decor) ?: return@runCatching
            ensureLayoutAttachListener(layout)
            trackLayout(layout)
            scheduleReconcile(layout, RECONCILE_LAYOUT)
            WeLogger.i(TAG, "late attach: reconciled existing chat layout (${activity.javaClass.simpleName})")
        }.onFailure { WeLogger.w(TAG, "onLoaderReady failed", it) }
    }

    /** 在页面树里找 ChattingUILayout（只在补挂时调用一次，页面层级有限）。 */
    private fun findChattingUILayout(view: View): ChattingUILayout? {
        if (view is ChattingUILayout) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findChattingUILayout(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun cacheAnimationGroupFields() {
        listOf(
            methodTipsExpandAnimationUpdate.method.declaringClass,
            methodTipsFoldAnimationUpdate.method.declaringClass,
        ).forEach { clazz ->
            animationGroupFields[clazz] = clazz.declaredFields.single {
                it.type.name == TIPS_BAR_GROUP_CLASS
            }.apply {
                isAccessible = true
            }
        }
    }

    private fun animationGroup(listener: Any): View? {
        return animationGroupFields[listener.javaClass]?.get(listener) as? View
    }

    private fun ensureLayoutAttachListener(layout: View) {
        if (layoutAttachListeners[layout] != null) return
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                trackLayout(v)
            }

            override fun onViewDetachedFromWindow(v: View) {
                disposeTracker(v)
            }
        }
        layoutAttachListeners[layout] = listener
        layout.addOnAttachStateChangeListener(listener)
        if (layout.isAttachedToWindow) trackLayout(layout)
    }

    private fun ensureTipsGroupAttachListener(group: View) {
        if (tipsGroupAttachListeners[group] != null) return
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                val layout = v.findAncestorChattingUILayout() ?: return
                trackLayout(layout)
                registerTipsGroupOwnership(layout, v)
                scheduleReconcile(layout, RECONCILE_LAYOUT)
            }

            override fun onViewDetachedFromWindow(v: View) {
                val layout = ownerLayoutForTipsGroup(v) ?: return
                val tracker = layoutTrackers[layout]
                val recycler = tipsBarRecyclers[v]
                if (tipsBarGroups[layout] === v) tipsBarGroups.remove(layout)
                if (tracker != null) {
                    unobserveTrackedView(tracker, v)
                }
                clearTipsGroupCaches(v, recycler)
                tipsBarGroupLayouts.remove(v)
                scheduleReconcile(layout, RECONCILE_LAYOUT)
            }
        }
        tipsGroupAttachListeners[group] = listener
        group.addOnAttachStateChangeListener(listener)
        if (group.isAttachedToWindow) listener.onViewAttachedToWindow(group)
    }

    private fun ownerLayoutForTipsGroup(group: View): View? {
        return tipsBarGroupLayouts[group]
            ?: tipsBarGroups.entries.firstOrNull { it.value === group }?.key
            ?: group.findAncestorChattingUILayout()
    }

    /** 保留微信给当前容器计算的边距，只叠加用户的卡片留白。 */
    private class ConvBoxHeaderMargins {
        private class Margin {
            private var native = 0
            private var applied: Int? = null

            fun update(current: Int, extra: Int, absolute: Boolean = false): Int {
                if (current != applied) native = current
                return (if (absolute) extra else native + extra).also { applied = it }
            }

            fun restore(current: Int): Int = if (current == applied) native else current
        }

        private val left = Margin()
        private val top = Margin()
        private val right = Margin()

        fun apply(header: View, side: Int, gap: Int, absoluteSide: Boolean = false, requestLayout: Boolean = true) {
            val lp = header.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            // 横向与普通聊天保持一致；状态栏避让仍以宿主原始纵向位置为基准。
            write(header, lp, left.update(lp.leftMargin, side, absoluteSide), top.update(lp.topMargin, gap),
                right.update(lp.rightMargin, side, absoluteSide), requestLayout)
        }

        fun restore(header: View) {
            val lp = header.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            write(header, lp, left.restore(lp.leftMargin), top.restore(lp.topMargin),
                right.restore(lp.rightMargin))
        }

        private fun write(header: View, lp: ViewGroup.MarginLayoutParams, l: Int, t: Int, r: Int, requestLayout: Boolean = true) {
            if (lp.leftMargin == l && lp.topMargin == t && lp.rightMargin == r) return
            lp.leftMargin = l
            lp.topMargin = t
            lp.rightMargin = r
            if (requestLayout) header.requestLayout()
        }
    }

    private fun applyHeaderStyle(header: View, source: View? = null) {
        FloatingChatMediaVisibility.watch(header)
        val current = headerBackgrounds[header]
        val backdrop = if (current != null && header.background === current) {
            current
        } else {
            current?.restore()
            FloatingChatCardVisuals.restoreOriginalBackground(header)
            HeaderBackground(header).also {
                headerBackgrounds[header] = it
                header.background = it
            }
        }
        backdrop.updateSource(source.takeIf { liquidGlass || surfaceTransparency > 0 })
        clearBarBackgrounds(header, backdrop)
        backdrop.updateTitleWidths()
        if (backdrop.appliedTransparency != surfaceTransparency) {
            backdrop.appliedTransparency = surfaceTransparency
            header.invalidate()
        }
        if (segmentedHeader) {
            if (header.elevation != 0f) header.elevation = 0f
            if (header.clipToOutline) header.clipToOutline = false
            if (header.outlineProvider != null) header.outlineProvider = null
            headerStyles.remove(header)
        } else {
            applyCardStyle(header, applySurface = false)
        }
    }

    private fun reapplyFolderWindowMargins(overlay: View, requestLayout: Boolean) {
        if (!isActive) return
        val activity = overlay.context.activityOrNull() ?: return
        val header = folderHeaders[activity] ?: return
        if (header.parent !== overlay || !header.isAttachedToWindow) return
        val margins = convBoxHeaderMargins[header] ?: return
        val density = header.resources.displayMetrics.density
        margins.apply(header, (sideMarginDp * density).toInt(), (topGapDp * density).toInt(),
            absoluteSide = true, requestLayout = requestLayout)
    }

    private fun applyConvBoxHeader(header: View, owner: View? = null, source: View? = null) {
        applyHeaderStyle(header, source)
        headerBackgrounds[header]?.let {
            it.setFolderWindowHeader(owner != null)
            it.setFolderTransitioning(false)
            it.bindOwner(owner)
        }
        val density = header.resources.displayMetrics.density
        convBoxHeaderMargins.getOrPut(header, ::ConvBoxHeaderMargins).apply(
            header, (sideMarginDp * density).toInt(), (topGapDp * density).toInt(),
            absoluteSide = owner != null,
        )
    }

    private fun trackLayout(layout: View) {
        // 企业微信会话页不应应用悬浮标题栏/三段式，直接跳过。
        val activity = layout.context.activityOrNull()
        if (activity?.javaClass?.name == ENTERPRISE_CONVERSATION_UI_CLASS) return
        val folderChat = isConvBoxFolder(activity)
        if (folderChat && !layout.isShown) return
        // 半屏弹窗：窗口本身带顶部圆角，且不是整屏窗口。
        // 若照搬会话页的 edge-to-edge + 顶部 padding 清零，标题卡会紧贴圆角上沿。
        // 标记出来，边距计算时额外让出圆角高度。
        if (activity != null && activity.javaClass.name == HALF_SCREEN_ACTIVITY_CLASS) {
            halfScreenLayouts[layout] = true
        }
        if (layout is ChattingUILayout) prepareImmersiveLayout(layout, activity)
        if (animationGroupFields.isEmpty()) cacheAnimationGroupFields()
        val existing = layoutTrackers[layout]
        if (existing?.active == true) return
        val tracker = LayoutTracker(layout)
        layoutTrackers[layout] = tracker
        observeTrackedView(tracker, layout, RECONCILE_LAYOUT)
        // 尽早排队重挂已加载的标题栏，避免等到第一次绘制才开始迁移。
        val children = layout as? ViewGroup
        if (children != null) {
            for (index in 0 until children.childCount) {
                val child = children.getChildAt(index)
                if (child.javaClass.name != ACTION_BAR_CONTAINER_CLASS) continue
                headerViews[layout] = child
                reparentIfNeeded(layout, child)
                break
            }
        }
        scheduleReconcile(layout, RECONCILE_LAYOUT)
    }

    private fun prepareImmersiveLayout(layout: ChattingUILayout, activity: Activity?) {
        val host = activity?.javaClass?.name
        if (host == ENTERPRISE_CONVERSATION_UI_CLASS || host == HALF_SCREEN_ACTIVITY_CLASS) return
        ImmersiveStatusBar.prepareLayout(layout)
    }

    private fun registerTipsGroupOwnership(layout: View, group: View) {
        val tracker = layoutTrackers[layout] ?: return
        tipsBarGroups[layout]?.takeIf { it !== group }?.let { previous ->
            val recycler = tipsBarRecyclers[previous]
            unobserveTrackedView(tracker, previous)
            clearTipsGroupCaches(previous, recycler)
            tipsBarGroupLayouts.remove(previous)
        }
        tipsBarGroups[layout] = group
        tipsBarGroupLayouts[group] = layout
        observeTrackedView(tracker, group, RECONCILE_TIPS)
        tipsBarRecycler(group)?.let { observeTrackedView(tracker, it, RECONCILE_TIPS) }
    }

    private fun observeTrackedView(tracker: LayoutTracker, view: View, flags: Int) {
        if (tracker.observedViews[view] != null) return
        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                scheduleReconcile(tracker.layout, flags)
            }

            override fun onViewDetachedFromWindow(v: View) {
                unobserveTrackedView(tracker, v)
                if (v === tracker.layout) {
                    disposeTracker(tracker.layout)
                } else {
                    scheduleReconcile(tracker.layout, flags)
                }
            }
        }
        val layoutListener = View.OnLayoutChangeListener { _, left, top, right, bottom,
                                                           oldLeft, oldTop, oldRight, oldBottom ->
            if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) {
                scheduleReconcile(tracker.layout, flags)
            }
        }
        tracker.observedViews[view] = TrackedViewListeners(attachListener, layoutListener)
        view.addOnAttachStateChangeListener(attachListener)
        view.addOnLayoutChangeListener(layoutListener)
    }

    private fun unobserveTrackedView(tracker: LayoutTracker, view: View) {
        val listeners = tracker.observedViews.remove(view) ?: return
        view.removeOnAttachStateChangeListener(listeners.attachListener)
        view.removeOnLayoutChangeListener(listeners.layoutListener)
    }

    private fun scheduleReconcile(layout: View, flags: Int = RECONCILE_LAYOUT) {
        val tracker = layoutTrackers[layout] ?: return
        if (!tracker.active || !layout.isAttachedToWindow) return
        tracker.pendingFlags = tracker.pendingFlags or flags
        if (tracker.oneShotPreDraw != null) return

        val observer = layout.viewTreeObserver
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (observer.isAlive) observer.removeOnPreDrawListener(this)
                if (tracker.oneShotPreDraw === this) {
                    tracker.oneShotPreDraw = null
                    tracker.observer = null
                }
                val pending = tracker.pendingFlags
                tracker.pendingFlags = 0
                if (tracker.active && layout.isAttachedToWindow) {
                    runReconciliation(layout, pending)
                    val reparent = tracker.reparentRunnable
                    if (reparent != null && layout.isShown && !layout.isInLayout) {
                        // 标题栏晚于聊天根节点出现时，在当前绘制前完成重挂。
                        // 只在层级确实改变时重新测量，避免先画一帧旧位置。
                        layout.removeCallbacks(reparent)
                        reparent.run()
                        if (headerTopOffsets[layout] != null) return false
                    }
                }
                return true
            }
        }
        tracker.observer = observer
        tracker.oneShotPreDraw = listener
        observer.addOnPreDrawListener(listener)
    }

    internal fun onImmersiveLayoutReady(layout: View) {
        scheduleReconcile(layout, RECONCILE_LAYOUT)
    }

    private fun runReconciliation(layout: View, flags: Int) {
        val covered = if (flags and RECONCILE_LAYOUT != 0) applyIfReady(layout) else 0
        if (flags and RECONCILE_TIPS != 0 && covered and RECONCILE_TIPS == 0) reconcileTips(layout)
        if (flags and RECONCILE_QUICK_SELECT != 0 && covered and RECONCILE_QUICK_SELECT == 0) {
            reconcileQuickSelect(layout)
        }
    }

    private fun applyIfReady(layout: View): Int {
        val folderActivity = layout.context.activityOrNull()?.takeIf(::isConvBoxFolder)
        if (folderActivity != null && !layout.isShown) {
            headerViews[layout]?.let { headerBackgrounds[it]?.setSuspended(true) }
            reconcileFolderHeader(folderActivity)
            return 0
        }
        val header = currentHeader(layout) ?: return 0
        // 文件夹与内嵌会话同时挂在一个窗口，先暂停外层卡片，再接管内层。
        // 与卡片模式无关，也不能等标题栏完成重挂后才暂停。
        folderActivity?.let { activity ->
            folderHeaders[activity]?.takeIf { it !== header }?.let { headerBackgrounds[it]?.setSuspended(true) }
        }
        reparentIfNeeded(layout, header)
        if (folderActivity != null && headerTopOffsets[layout] == null) {
            if (reparentBlocked[layout] == true || header.parent !== layout) {
                applyConvBoxHeader(header)
                headerBackgrounds[header]?.bindOwner(layout)
            }
            return 0
        }
        val source = if (liquidGlass || surfaceTransparency > 0) chatContent(layout) ?: layout.chatRecycler() else null
        applyHeaderStyle(header, source)
        headerBackgrounds[header]?.let {
            it.setFolderWindowHeader(false)
            it.bindOwner(layout)
        }
        if (segmentedHeader) {
            if (windowBarHeaders[layout] != true) applyHeaderScrim(layout, header)
        } else {
            headerScrims.remove(layout)?.let { (it.parent as? ViewGroup)?.removeView(it) }
        }
        applyMargins(layout, header)
        applyHeaderZoneCards(layout, header)
        val tipsCovered = applyHeaderZoneOverlays(layout, header)
        suppressTipsBarDimFor(layout)
        applyChatListPadding(layout, header)
        val quickSelectCovered = applyQuickSelectOffset(layout, header)
        val covered = (if (quickSelectCovered) RECONCILE_QUICK_SELECT else 0) or
            if (tipsCovered) RECONCILE_TIPS else 0
        val tracker = layoutTrackers[layout] ?: return covered
        tipsBarGroups[layout]?.takeIf { it.isAttachedToWindow }?.let { group ->
            registerTipsGroupOwnership(layout, group)
        }
        trackQuickSelectInputs(tracker, layout)
        return covered
    }

    private fun isCachedHeaderValid(layout: View, header: View): Boolean {
        if (!header.isAttachedToWindow || header.rootView !== layout.rootView) return false
        if (!isConvBoxFolder(layout.context.activityOrNull())) return true
        return header.isDescendantOf(layout) ||
            (embeddedHeaderPositions.containsKey(layout) && header.parent === layout.parent)
    }

    private fun currentHeader(layout: View): View? {
        headerViews[layout]?.let { header ->
            if (isCachedHeaderValid(layout, header)) return header
            headerViews.remove(layout)
        }
        return findHeader(layout)
    }

    private fun reconcileTips(layout: View) {
        val header = currentHeader(layout) ?: return
        val group = tipsBarGroups[layout]?.takeIf { it.isAttachedToWindow } ?: return
        registerTipsGroupOwnership(layout, group)
        suppressTipsBarDim(group)
        applyTipsBarCardStyle(group)
        applyPinnedTipsBarLayout(group)
        applyHeaderZoneOverlays(layout, header)
        applyChatListPadding(layout, header)
        val tracker = layoutTrackers[layout] ?: return
        tipsBarRecycler(group)?.let { observeTrackedView(tracker, it, RECONCILE_TIPS) }
    }

    private fun reconcileQuickSelect(layout: View) {
        val header = currentHeader(layout) ?: return
        applyQuickSelectOffset(layout, header)
    }

    private fun findHeader(layout: View): View? {
        layout.allViews.firstOrNull { it.javaClass.name == ACTION_BAR_CONTAINER_CLASS }?.let {
            headerViews[layout] = it
            return it
        }
        // 独立 ChattingUI 路径中 ChattingUIFragment(true) 的 isCurrentActivity=true,
        // 所以布局内的 bkr ViewStub 不会 inflate; 无论是通知半屏还是全屏
        // ChattingMainUI, 标题栏都来自窗口级 ActionBarContainer。LauncherUI 中的
        // 聊天 Fragment 仍走上面的布局内标题栏, 避免误选主窗口标题栏。
        if (layout.isInStandaloneChattingUi()) {
            layout.rootView?.allViews?.firstOrNull {
                it.javaClass.name == ACTION_BAR_CONTAINER_CLASS
            }?.let {
                headerViews[layout] = it
                windowBarHeaders[layout] = true
                return it
            }
        }
        if (lookupWarned.put(layout, true) == null) {
            WeLogger.w(TAG, "ActionBarContainer not found, retrying on next layout event")
        }
        return null
    }

    /**
     * 把标题栏从 ChattingUILayout 摘出来, 重挂到会话页根 RelativeLayout (layout ss 的根)。
     * 标题栏因此脱离消息流的测量, 成为铺在整页之上的覆盖物; 微信对它的 findViewById /
     * setLayoutParams(height) 仍照常工作。pre-draw 里改层级不安全, 延迟到 post 里做。
     */
    private fun reparentIfNeeded(layout: View, header: View) {
        if (reparentBlocked[layout] != null) return
        val parent = header.parent as? ViewGroup ?: return
        if (parent !== layout) {
            // 窗口级 ActionBarContainer 不能重挂 (AppCompat 的 ActionBarOverlayLayout
            // 会继续用它的 LayoutParams, 重挂会类型崩溃), 改为原位 overlay 悬浮。
            if (windowBarHeaders[layout] == true) {
                headerTopOffsets[layout] = layout.top + layout.paddingTop
                ensureWindowBarOverlay(layout, header)
            }
            return
        }
        val tracker = layoutTrackers[layout] ?: return
        if (tracker.reparentRunnable != null) return
        val runnable = object : Runnable {
            override fun run() {
                if (!tracker.active) {
                    if (tracker.reparentRunnable === this) tracker.reparentRunnable = null
                    return
                }
                try {
                    performReparent(layout, header)
                } finally {
                    if (tracker.reparentRunnable === this) tracker.reparentRunnable = null
                }
                if (header.parent !== layout && layout.isShown) {
                    applyMargins(layout, header)
                    applyChatListPadding(layout, header)
                }
                scheduleReconcile(layout, RECONCILE_LAYOUT)
            }
        }
        tracker.reparentRunnable = runnable
        if (!layout.post(runnable)) tracker.reparentRunnable = null
    }

    /** 把窗口级标题栏所在的 ActionBarOverlayLayout 切成 overlay, 让消息内容延伸到标题卡背后。 */
    private fun ensureWindowBarOverlay(layout: View, header: View) {
        val activity = layout.context.activityOrNull() ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        windowBarOverlays[header]?.let { overlay ->
            overlay.parent.background?.let {
                overlay.background = it
                overlay.parent.background = null
            }
            clearWindowBarContentPadding(layout, header, overlay)
            return
        }
        var parent = header.parent
        while (parent != null) {
            if (parent.javaClass.name == "androidx.appcompat.widget.ActionBarOverlayLayout") {
                val overlay = parent as View
                val applied = runCatching {
                    overlay.javaClass.getMethod("setOverlayMode", Boolean::class.javaPrimitiveType)
                        .invoke(overlay, true)
                    true
                }.getOrDefault(false)
                if (applied) {
                    val state = WindowBarOverlay(overlay, overlay.background)
                    windowBarOverlays[header] = state
                    overlay.background = null
                    clearWindowBarContentPadding(layout, header, state)
                    WeLogger.d(TAG, "floating standalone chatting window action bar in place")
                }
                break
            }
            parent = parent.parent
        }
    }

    private fun clearWindowBarContentPadding(layout: View, header: View, state: WindowBarOverlay) {
        if (HostInfo.versionCode != 3220L || layout !is ChattingUILayout) return
        val container = layout.parent as? RelativeLayout ?: return
        val top = container.paddingTop
        if (top <= 0 || top != header.height) return
        // 独立聊天页已将标题作为覆盖层，去掉正文容器重复保留的标题高度。
        state.chatContainer = container
        state.originalTopPadding = top
        container.setPadding(container.paddingLeft, 0, container.paddingRight, container.paddingBottom)
    }

    private data class EmbeddedHeaderPosition(val index: Int, val params: ViewGroup.LayoutParams)

    private val embeddedHeaderPositions = WeakHashMap<View, EmbeddedHeaderPosition>()

    private fun performReparent(layout: View, header: View) {
        val parent = header.parent as? ViewGroup
        if (parent !== layout) return
        val root = layout.parent as? RelativeLayout
        if (root == null) {
            if (reparentBlocked.put(layout, true) == null) {
                WeLogger.w(
                    TAG,
                    "reparent skipped: expected RelativeLayout root, got ${layout.parent?.javaClass?.name}"
                )
            }
            return
        }
        // 重挂前捕获原位置: 标题栏是 ChattingUILayout 的第一个子 View, 它的原生 top 恒等于
        // layout.paddingTop (状态栏 inset 也吃在这里)。用 paddingTop 而不是 header.top,
        // 标题栏 GONE/尚未布局时也能拿到正确基准; 重挂后 LayoutParams 里拿不到这个偏移了。
        headerTopOffsets[layout] = layout.top + layout.paddingTop
        val originalParams = header.layoutParams
        val height = originalParams?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT
        if (originalParams != null && isConvBoxFolder(layout.context.activityOrNull())) {
            convBoxHeaderMargins.remove(header)?.restore(header)
            embeddedHeaderPositions[layout] = EmbeddedHeaderPosition(parent.indexOfChild(header), originalParams)
        }
        parent.removeView(header)
        val lp = RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
        lp.addRule(RelativeLayout.ALIGN_PARENT_TOP)
        root.addView(header, lp)
        WeLogger.d(TAG, "reparented title bar onto chat root (topOffset=${headerTopOffsets[layout]})")
    }

    /** 圆角 / 裁剪 / 阴影 / 暗色浮层, 与悬浮输入框同一套绘制属性; 标题栏和标题区挂件共用。 */
    private fun applyCardStyle(view: View, applySurface: Boolean = true) {
        val transparent = !applySurface && (liquidGlass || surfaceTransparency > 0)
        val style = HeaderStyle(cornerRadiusDp, elevationDp, transparent)
        val density = view.resources.displayMetrics.density
        val expectedElevation = elevationDp * density
        if (applySurface) FloatingChatCardVisuals.applyDarkSurface(view, cornerRadiusDp)
        // 半屏路径微信会在展开动画结束时清掉 ActionBarContainer 的 outline (m.a()),
        // 只按样式缓存判断会漏掉这次恢复, 所以 outline/elevation 被微信改掉时也要重刷。
        if (headerStyles[view] == style &&
            view.outlineProvider != null &&
            view.elevation == expectedElevation
        ) {
            return
        }
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val r = view.resources.displayMetrics.density * cornerRadiusDp
                // 高度为 0 时取 1, 避免空 outline 把整卡裁没
                outline.setRoundRect(0, 0, view.width, view.height.coerceAtLeast(1), r)
                // 保留悬浮层的绘制顺序，透明卡片背后不再杂入宿主投影。
                if (transparent) outline.alpha = 0f
            }
        }
        view.clipToOutline = true
        view.elevation = expectedElevation
        headerStyles[view] = style
        WeLogger.d(TAG, "applied drawing style: corner=${cornerRadiusDp}dp elev=${elevationDp}dp")
    }

    private fun restoreHeaderBackground(header: View) {
        FloatingChatMediaVisibility.forget(header)
        headerBackgrounds.remove(header)?.restore()
    }

    // 半透明会露出原生标题栏的前景和分隔层，需要和底图一起接管。
    private fun clearBarBackgrounds(header: View, backdrop: HeaderBackground) {
        val overlay = windowBarOverlays[header]?.parent ?: header.parent as? View
        if (overlay != null && overlay.javaClass.name == "androidx.appcompat.widget.ActionBarOverlayLayout") {
            backdrop.clearDecoration(overlay)
            backdrop.clearWindowDivider(overlay)
        }
        backdrop.clearDecoration(header, clearBackground = false)
        val maxLineHeight = 12 * header.resources.displayMetrics.density
        fun clearChildren(group: ViewGroup) {
            for (index in 0 until group.childCount) {
                val child = group.getChildAt(index)
                if (child is ViewGroup) {
                    backdrop.clearDecoration(child)
                    clearChildren(child)
                } else if (!child.isClickable && !child.isFocusable) {
                    val isLine = child.height > 0 && child.height <= maxLineHeight &&
                        child.width > 0 && child.width >= header.width * 0.6f
                    if (child.javaClass == View::class.java || isLine) backdrop.clearDecoration(child)
                    if (isLine && child is ImageView && child.contentDescription.isNullOrEmpty()) {
                        backdrop.clearSeparatorImage(child)
                    }
                }
            }
        }
        (header as? ViewGroup)?.let(::clearChildren)
    }

    /**
     * 标题栏上方/背后的渐变遮罩：从栏顶的颜色向下淡出到透明，
     * 配合消息列表 clipToPadding=false，滚动时消息会从遮罩下（以及标题栏缝隙里）透出来。
     */
    private fun applyHeaderScrim(layout: View, header: View) {
        val root = header.parent as? ViewGroup ?: return
        // 尚未重挂（标题栏还在 ChattingUILayout 里）时先不做，坐标对不上
        if (root === layout) return
        var scrim = headerScrims[layout]
        if (scrim == null || scrim.parent !== root) {
            scrim?.let { (it.parent as? ViewGroup)?.removeView(it) }
            scrim = object : View(root.context) {
                override fun draw(canvas: android.graphics.Canvas) {
                    // 遮罩重挂在聊天布局之外，不能沿用外部容器的可见性。
                    if (layout.isShown && header.isShown) super.draw(canvas)
                }
            }.apply {
                isClickable = false
                isFocusable = false
            }
            val index = root.indexOfChild(header).coerceAtLeast(0)
            root.addView(
                scrim,
                index,
                RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0),
            )
            headerScrims[layout] = scrim
        }
        val density = header.resources.displayMetrics.density
        val topMargin = (header.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin ?: 0
        val height = (topMargin + header.height + (extraGapDp * density).toInt()).coerceAtLeast(0)
        val lp = scrim.layoutParams as? RelativeLayout.LayoutParams ?: return
        if (lp.height != height) {
            lp.height = height
            scrim.layoutParams = lp
        }
        val dark = scrim.context.isDarkMode
        if (scrimGradient == null || scrimGradientDark != dark) {
            val top = if (dark) 0xB3101010.toInt() else 0xB3EDEDED.toInt()
            scrimGradient = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(top, Color.TRANSPARENT),
            )
            scrimGradientDark = dark
        }
        if (scrim.background !== scrimGradient) scrim.background = scrimGradient
    }

    /**
     * 提示条卡自己的样式: 投影/裁剪的轮廓只覆盖卡片区域, 而不是整组。
     *
     * 轮廓由一个可变高度的 TipsBarCardOutline 驱动: 展开/折叠动画期间高度跟着动画走,
     * 展开时镜像 hyi 的 outline、折叠时由动画驱动, 阴影实时跟随卡片而不是框住整张
     * 全高卡; 稳态时高度 = 组高 (真实卡片高)。elevation 用用户设置的固定值。
     */
    private val tipsSurfaces = WeakHashMap<View, FrostedTipsSurface>()

    private class FrostedTipsSurface(private val group: View) : Drawable() {
        private val native = FloatingChatNativeSurface()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val sampleBounds = Rect()
        private val shadow = FloatingChatShadow(group) { group.background === this && group.isShown }
        private var backdrop: FloatingChatBackdrop? = null
        private var observer: ViewTreeObserver? = null
        private var preDraw: ViewTreeObserver.OnPreDrawListener? = null
        private var transparency = -1
        private var dark = false
        private var radiusDp = -1
        private var lastElevation = -1
        private var sampleFailed = false

        fun apply(body: View, recycler: View, source: View?, expanded: Boolean) {
            val nextTransparency = minOf(surfaceTransparency, if (expanded) 15 else 25)
            val nextDark = group.context.isDarkMode
            if (transparency != nextTransparency || dark != nextDark || radiusDp != cornerRadiusDp ||
                lastElevation != elevationDp) {
                transparency = nextTransparency
                dark = nextDark
                radiusDp = cornerRadiusDp
                lastElevation = elevationDp
                invalidateSelf()
            }
            native.updateBackground(group, this)
            // 外层统一绘制。清除卡片结构层而非任意子 View，保留图标、文字、点击前景。
            clearContainerPath(body)
            clearContainerPath(recycler)
            val handle = tipsBarHandle(group)
            if (handle is ViewGroup) native.updateBackground(handle, null)
            if (recycler is ViewGroup) for (i in 0 until recycler.childCount) {
                val row = recycler.getChildAt(i)
                if (!row.isPinnedTipsRow()) continue
                native.updateBackground(row, null)
                (row as? ViewGroup)?.getChildAt(0)?.let { native.updateBackground(it, null) }
            }
            updateSource(source.takeIf { transparency > 0 })
        }

        private fun clearContainerPath(start: View) {
            var view: View? = start
            while (view != null && view !== group) {
                native.updateBackground(view, null)
                view = view.parent as? View
            }
        }

        private fun updateSource(source: View?) {
            if (Build.VERSION.SDK_INT < 31 || sampleFailed) return
            val candidate = source?.takeIf { FloatingChatBackdrop.canSample(group, it) }
            if (backdrop?.source === candidate) return
            stopSampling()
            val visibleSource = candidate ?: return
            val tree = visibleSource.viewTreeObserver.takeIf { it.isAlive } ?: return
            val sample = FloatingChatBackdrop(group, visibleSource, FloatingChatBackdrop.findWallpaper(visibleSource))
            backdrop = sample
            val listener = ViewTreeObserver.OnPreDrawListener {
                if (!group.isAttachedToWindow || !visibleSource.isAttachedToWindow || group.background !== this) {
                    stopSampling()
                } else if (group.isShown && sample.needsUpdate()) {
                    group.invalidate()
                }
                true
            }
            observer = tree
            preDraw = listener
            tree.addOnPreDrawListener(listener)
            invalidateSelf()
        }

        private fun stopSampling() {
            preDraw?.let { listener -> observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(listener) }
            preDraw = null
            observer = null
            backdrop = null
        }

        fun restore() {
            stopSampling()
            shadow.clear()
            native.restore()
        }

        override fun draw(canvas: Canvas) {
            if (!group.isShown || bounds.isEmpty) {
                shadow.clear()
                return
            }
            // 动画轮廓可能比组的测量高度小，只采样真实露出的卡片区。
            val height = (tipsBarCardOutlineHeights[group] ?: group.height).coerceIn(0, bounds.height())
            if (height <= 0) {
                shadow.clear()
                return
            }
            sampleBounds.set(bounds.left, bounds.top, bounds.right, bounds.top + height)
            rect.set(sampleBounds)
            val density = group.resources.displayMetrics.density
            val radius = minOf(radiusDp * density, rect.width() / 2f, rect.height() / 2f).coerceAtLeast(0f)
            var sampled = false
            if (Build.VERSION.SDK_INT >= 31 && transparency > 0 && canvas.isHardwareAccelerated) {
                backdrop?.let { sample ->
                    sampled = runCatching {
                        sample.record(canvas, sampleBounds)
                        sample.drawFrosted(canvas, rect, radius)
                    }.getOrElse {
                        sampleFailed = true
                        stopSampling()
                        WeLogger.w(TAG, "公告条磨砂采样失败，使用不透明背景", it)
                        false
                    }
                }
            }
            // 无硬件加速或无法安全采样时，使用不透明底板，不能让聊天文字穿透公告。
            val opacity = if (sampled) (100 - transparency) * 255 / 100 else 255
            paint.style = Paint.Style.FILL
            paint.color = (opacity shl 24) or if (dark) 0x242424 else 0xFFFFFF
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = density.coerceAtLeast(1f)
            paint.color = if (dark) 0x24FFFFFF else 0x18000000
            val inset = paint.strokeWidth / 2f
            rect.inset(inset, inset)
            val innerRadius = (radius - inset).coerceAtLeast(0f)
            if (!rect.isEmpty) canvas.drawRoundRect(rect, innerRadius, innerRadius, paint)
            rect.set(sampleBounds)
            shadow.update(listOf(FloatingChatShadow.Piece(RectF(rect), radius)),
                lastElevation, softened = true, lightGlass = !dark)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun applyTipsSurface(group: View, body: View, recycler: View, expanded: Boolean) {
        val source = ownerLayoutForTipsGroup(group)?.let { layout ->
            // 排除包含公告组自身的祖先，避免递归绘制背景。
            if (Build.VERSION.SDK_INT >= 31) {
                sequenceOf(chatContent(layout), layout.chatRecycler()).filterNotNull()
                    .firstOrNull { FloatingChatBackdrop.canSample(group, it) }
            } else null
        }
        FloatingChatCardVisuals.restoreOriginalBackground(group)
        FloatingChatCardVisuals.restoreOriginalBackground(body)
        val surface = tipsSurfaces.getOrPut(group) { FrostedTipsSurface(group) }
        surface.apply(body, recycler, source, expanded)
        (group.outlineProvider as? TipsBarCardOutline)?.let {
            if (!it.customShadow) {
                it.customShadow = true
                group.invalidateOutline()
            }
        }
    }

    private fun restoreTipsSurface(group: View) {
        tipsSurfaces.remove(group)?.restore()
        (group.outlineProvider as? TipsBarCardOutline)?.let {
            if (it.customShadow) {
                it.customShadow = false
                group.invalidateOutline()
            }
        }
        FloatingChatCardVisuals.restoreOriginalBackground(group)
    }

    private fun applyTipsBarCardStyle(group: View) {
        val style = HeaderStyle(cornerRadiusDp, elevationDp)
        if (tipsSurfaces[group] == null) FloatingChatCardVisuals.applyDarkSurface(group, cornerRadiusDp)
        if (tipsBarStyles[group] != style) {
            val density = group.resources.displayMetrics.density
            group.outlineProvider = group.outlineProvider as? TipsBarCardOutline
                ?: TipsBarCardOutline().also {
                    it.height = group.height
                    group.outlineProvider = it
                    tipsBarCardOutlineHeights[group] = group.height
                }
            group.clipToOutline = true
            group.elevation = elevationDp * density
            tipsBarStyles[group] = style
            WeLogger.d(TAG, "applied tips bar card style: corner=${cornerRadiusDp}dp elev=${elevationDp}dp")
        }
    }

    /** 左右留白 + 顶部间距; topMargin 以微信原本的位置为基准, 自动适配状态栏。 */
    private fun applyMargins(layout: View, header: View) {
        val lp = header.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val density = header.resources.displayMetrics.density
        val sidePx = (sideMarginDp * density).toInt()
        val statusInset = ImmersiveStatusBar.headerInset(layout)
        val topPx = if (windowBarHeaders[layout] == true) {
            // 窗口级标题由沉浸功能按标题栏自己的实际位置避让状态栏。
            (topGapDp * density).toInt()
        } else {
            layout.top + layout.paddingTop + statusInset + (topGapDp * density).toInt()
        }.let { base ->
            if (halfScreenLayouts[layout] == true) {
                base + (HALF_SCREEN_TOP_GAP_DP * density).toInt()
            } else {
                base
            }
        }
        if (lp.leftMargin != sidePx || lp.rightMargin != sidePx || lp.topMargin != topPx) {
            lp.leftMargin = sidePx
            lp.rightMargin = sidePx
            lp.topMargin = topPx
            header.requestLayout()
        }
    }

    /**
     * 标题栏下方还会挂其他东西 (置顶消息卡、服务通知条等): 微信把它们塞进 ChattingUILayout
     * 里、内容区宿主之前的直接子 View (典型是 ViewStub p2p 展开后的 g7j 容器)。这些挂件
     * 保持留在流内, 只给它们同样的侧边距 / 圆角 / 阴影, 并整体下移到悬浮标题卡下方。
     *
     * 边距算法 (LinearLayout 纵向流): 第一个可见挂件的 topMargin = 标题卡高 + 顶部间距 +
     * 卡片间距, 之后的每个可见挂件只需 topMargin = 卡片间距 —— 因为流式布局会把前面挂件的
     * 高度和边距都计入后续位置, 高度项互相抵消。
     */
    private fun applyHeaderZoneCards(layout: View, header: View) {
        // 标题栏还没重挂出去时它也是直接子 View, 此时不算挂件
        if (headerTopOffsets[layout] == null) return
        val host = contentHost(layout) ?: return
        val group = layout as? ViewGroup ?: return
        val density = layout.resources.displayMetrics.density
        val sidePx = (sideMarginDp * density).toInt()
        val gapPx = (extraGapDp * density).toInt()
        val baseOffsetPx = ImmersiveStatusBar.headerInset(layout) + header.height + (topGapDp * density).toInt() + gapPx
        var firstVisible = true
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child === host || child.isGone) continue
            if (child is ViewStub) continue
            applyCardStyle(child)
            val lp = child.layoutParams as? ViewGroup.MarginLayoutParams ?: continue
            val topPx = if (firstVisible) baseOffsetPx else gapPx
            firstVisible = false
            if (lp.leftMargin != sidePx || lp.rightMargin != sidePx || lp.topMargin != topPx) {
                lp.leftMargin = sidePx
                lp.rightMargin = sidePx
                lp.topMargin = topPx
                child.requestLayout()
                WeLogger.d(
                    TAG,
                    "styled header-zone card ${child.javaClass.simpleName}: " +
                        "top=${topPx}px side=${sidePx}px height=${child.height}px"
                )
            }
        }
    }

    /** 定位内容区宿主: 直接子 View 里包含 ChattingScrollLayout 的那个 (layout ss 的 bqh)。 */
    private fun contentHost(layout: View): View? {
        contentHosts[layout]?.takeIf { it.isAttachedToWindow }?.let { return it }
        val group = layout as? ViewGroup ?: return null
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child.javaClass.name == "android.view.ViewStub") continue
            val found = child.allViews.any { it.javaClass.name == CHATTING_SCROLL_LAYOUT_CLASS }
            if (found) {
                contentHosts[layout] = child
                return child
            }
        }
        return null
    }

    /**
     * 置顶消息卡等提示条并不在 ChattingUILayout 的流里: 微信把它们作为内容宿主 (bqh,
     * FrameLayout) 的直接子 View 盖在列表上方, 典型是 ViewStub p2f 展开的
     * ChatTipsBarGroup (com.tencent.mm.ui.tipsbar.ChatTipsBarGroup) 和 s7o 系列提示卡,
     * 并自行通过 setListViewPaddingTop 给消息列表补它们的高度。
     *
     * 这里把内容宿主里"可见、非滚动区、非全屏/特殊覆盖层"的子 View 都当悬浮卡处理:
     * 同样的侧边距/圆角/阴影, 并用 topMargin 把它们整体推到标题卡下方, 多张卡按顺序堆叠,
     * 互相之间间隔 extraGap。它们自己的入场动画走 translationY, 与 topMargin 互不干扰。
     */
    private fun applyHeaderZoneOverlays(layout: View, header: View): Boolean {
        if (headerTopOffsets[layout] == null) return false
        val host = contentHost(layout) ?: return false
        val hostGroup = host as? ViewGroup ?: return false
        val density = layout.resources.displayMetrics.density
        val sidePx = (sideMarginDp * density).toInt()
        val gapPx = (extraGapDp * density).toInt()
        val titleBottomPx = header.height + (topGapDp * density).toInt()
        // 下一张卡的期望顶部 (ChattingUILayout 坐标系)
        val hostTopPx = hostGroup.offsetTopIn(layout)
        // 流内挂件已把内容宿主推下去时, 期望位置不会高于宿主顶部
        var nextTopPx = (ImmersiveStatusBar.headerInset(layout) + layout.paddingTop +
            titleBottomPx + gapPx).coerceAtLeast(hostTopPx)
        var bottomPx: Int? = null
        var pinnedTipsApplied = false
        if (overlayDiagLogged.put(layout, true) == null) {
            val children = (0 until hostGroup.childCount).joinToString(", ") { i ->
                val c = hostGroup.getChildAt(i)
                "${c.javaClass.name}[v=${c.visibility} h=${c.height}]"
            }
            WeLogger.d(TAG, "content host children: $children")
        }
        for (i in 0 until hostGroup.childCount) {
            val child = hostGroup.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            val isTipsGroup = child.javaClass.name == TIPS_BAR_GROUP_CLASS
            if (isTipsGroup) {
                ensureTipsGroupAttachListener(child)
                registerTipsGroupOwnership(layout, child)
                // 展开态的 ChatTipsBarGroup 会被 dim 撑满整个内容区, 必须先摘掉 dim,
                // 否则后面的高度兜底检查会把它当成全屏覆盖层跳过。
                suppressTipsBarDim(child)
                applyTipsBarCardStyle(child)
                pinnedTipsApplied = applyPinnedTipsBarLayout(child) || pinnedTipsApplied
            }
            if (!isHeaderZoneOverlay(child, hostGroup)) continue
            if (!isTipsGroup) applyCardStyle(child)
            val lp = child.layoutParams as? ViewGroup.MarginLayoutParams ?: continue
            val topPx = (nextTopPx - hostTopPx).coerceAtLeast(0)
            if (lp.leftMargin != sidePx || lp.rightMargin != sidePx || lp.topMargin != topPx) {
                lp.leftMargin = sidePx
                lp.rightMargin = sidePx
                lp.topMargin = topPx
                child.requestLayout()
                WeLogger.d(
                    TAG,
                    "floated header-zone overlay ${child.javaClass.simpleName}: " +
                        "top=${topPx}px side=${sidePx}px height=${child.height}px"
                )
            }
            val cardHeight = if (isTipsGroup) effectiveTipsBarHeight(child) else child.height
            if (isTipsGroup) tipsBarEffectiveHeights[child] = cardHeight
            nextTopPx += cardHeight + gapPx
            bottomPx = nextTopPx - gapPx
        }
        // 构造登记的 ChatTipsBarGroup 不在内容宿主下时 (版本差异), 单独悬浮它
        val tracked = tipsBarGroups[layout]?.takeIf {
            it.isAttachedToWindow && it.isVisible && it.parent !== hostGroup
        }
        if (tracked != null) {
            suppressTipsBarDim(tracked)
            applyTipsBarCardStyle(tracked)
            pinnedTipsApplied = applyPinnedTipsBarLayout(tracked) || pinnedTipsApplied
            val parentTopPx = (tracked.parent as? View)?.offsetTopIn(layout) ?: hostTopPx
            val topPx = (nextTopPx - parentTopPx).coerceAtLeast(0)
            val lp = tracked.layoutParams as? ViewGroup.MarginLayoutParams
            if (lp != null && (lp.leftMargin != sidePx || lp.rightMargin != sidePx || lp.topMargin != topPx)) {
                lp.leftMargin = sidePx
                lp.rightMargin = sidePx
                lp.topMargin = topPx
                tracked.requestLayout()
                WeLogger.d(
                    TAG,
                    "floated tracked ChatTipsBarGroup: top=${topPx}px " +
                        "parent=${tracked.parent?.javaClass?.name} height=${tracked.height}px"
                )
            }
            val cardHeight = effectiveTipsBarHeight(tracked)
            tipsBarEffectiveHeights[tracked] = cardHeight
            nextTopPx += cardHeight + gapPx
            bottomPx = nextTopPx - gapPx
        }
        if (bottomPx != null) {
            overlayCardBottoms[layout] = bottomPx
        } else {
            overlayCardBottoms.remove(layout)
        }
        return pinnedTipsApplied
    }

    /** 用构造登记的实例压制 dim, 组在哪个父容器下都能生效。 */
    private fun suppressTipsBarDimFor(layout: View) {
        val group = tipsBarGroups[layout]?.takeIf {
            it.isAttachedToWindow && it.isVisible
        } ?: return
        suppressTipsBarDim(group)
    }

    /**
     * ChatTipsBarGroup 展开置顶消息列表时, 会在组内放一张全尺寸深色 View (s3.xml 的 ow1,
     * match_parent × match_parent, 背景 #80000000) 当 dim: 盖住列表背景, 点击它 (冒泡到
     * 组件的点击监听) 会折叠回卡片。改成悬浮后这张 dim 不可能再盖满整屏, 语义上应当整个
     * 去掉 —— 每帧把它压成 GONE: 视觉消失, 且 GONE 不参与命中测试, 点击原 dim 区域会落到
     * 消息列表而不是触发折叠。
     */
    private fun suppressTipsBarDim(group: View) {
        // 不同微信版本里组的内部结构不一样 (有的 s3.xml 直接挂 ow1, 有的套一层 FrameLayout),
        // 所以按特征递归找: 纯 View + 全尺寸参数。
        val cached = tipsBarDims[group]
        val dims = cached?.takeIf { list -> list.all { it.parent !== null } }
            ?: group.findViewsWhich<View> { it.isTipsBarDim() }.toList()
        if (dims.isEmpty()) {
            if (dimWarned.put(group, true) == null) {
                val tree = group.allViews.take(30).joinToString(", ") { v ->
                    val lp = v.layoutParams
                    "${v.javaClass.simpleName}[w=${lp?.width} h=${lp?.height} v=${v.visibility}]"
                }
                WeLogger.w(TAG, "tips bar dim not found, group tree: $tree")
            }
            return
        }
        tipsBarDims[group] = dims
        for (dim in dims) {
            if (dim.visibility != View.GONE) {
                dim.visibility = View.GONE
                WeLogger.d(TAG, "suppressed ChatTipsBarGroup dim layer")
            }
            // 兜底 1: 即使某帧微信把它重新点亮, alpha=0 也保证画不出来
            if (dim.alpha != 0f) dim.alpha = 0f
            // 兜底 2: 背景清空, 无论微信怎么改可见性/透明度都画不出那层全屏灰色
            if (dim.background != null) dim.background = null
        }
    }

    private fun View.isTipsBarDim(): Boolean {
        if (javaClass.name != "android.view.View") return false
        val lp = layoutParams ?: return false
        // 只按结构特征匹配, 不查资源表、不依赖混淆 id: 全尺寸的纯 View 就是 dim 层
        return lp.width == ViewGroup.LayoutParams.MATCH_PARENT &&
            lp.height == ViewGroup.LayoutParams.MATCH_PARENT
    }

    /** 提示条组内容列表 (MaxHeightWxRecyclerView), 找不到时返回 null。 */
    private fun tipsBarRecycler(group: View): View? {
        val cached = tipsBarRecyclers[group]
        cached?.takeIf { it.isAttachedToWindow && it.isDescendantOf(group) }?.let { return it }
        val found = group.findViewWhich<View> {
            it.javaClass.name == "com.tencent.mm.view.recyclerview.MaxHeightWxRecyclerView"
        }
        if (cached !== found) {
            cached?.let { retireTipsRecycler(group, it) }
            if (found != null) tipsBarRecyclers[group] = found
        }
        return found
    }

    /**
     * 返回"实际卡片"高度: 折叠动画期间轮廓随动画逐帧收缩、展开时镜像 hyi 的 reveal,
     * 列表 padding 跟着它平滑变化。之前按占位层撑起的组高算, 折叠结束瞬间 padding 会
     * 一次性掉几千像素, RecyclerView 锚定失效, 表现为列表跳到一条旧消息。
     */
    private fun effectiveTipsBarHeight(group: View): Int {
        return tipsBarCardOutlineHeights[group] ?: group.height
    }

    /** 折叠过渡占位层 (s3.xml 的 ovv): 纯 View, 宽 match_parent, 高 0 或动画期被微信
     * 撑到卡片全高; 和 dim (ow1, 全尺寸) 靠高度参数区分。 */
    private fun tipsBarPlaceholder(group: View): View? {
        tipsBarPlaceholders[group]?.takeIf { it.parent != null }?.let { return it }
        val found = group.findViewWhich<View> { view ->
            view.javaClass.name == "android.view.View" &&
                view.layoutParams?.width == ViewGroup.LayoutParams.MATCH_PARENT &&
                view.layoutParams?.height != ViewGroup.LayoutParams.MATCH_PARENT
        }
        if (found != null) tipsBarPlaceholders[group] = found
        return found
    }

    /**
     * 摘掉微信给置顶消息列表加的 item offset 装饰 (每行底部 8dp): 折叠态这 8dp 造成
     * 内容偏上、展开态造成第二条起每行上空隙, 统一改成行内上下 4dp, 让行结构一致。
     * 微信的 androidx 方法名被混淆 (构造器里 addItemDecoration 实际叫 N), 不能按名字
     * 找; 装饰列表是 RecyclerView 上唯一的"元素声明了 getItemOffsets"的 public
     * ArrayList 字段, 直接清空, 不依赖任何混淆名。
     */
    private fun removePinnedItemOffsets(recycler: View) {
        if (tipsBarOffsetsRemoved[recycler] != null) return
        runCatching {
            // 装饰列表是 RecyclerView 上唯一的"元素声明了 getItemOffsets"的 public
            // ArrayList 字段 (getItemDecorations/removeItemDecoration 被微信瘦身删掉了),
            // 直接清空
            var removed = 0
            var current: Class<*>? = recycler.javaClass
            while (current != null) {
                for (field in current.declaredFields) {
                    if (field.type != ArrayList::class.java) continue
                    val list = field.get(recycler) as? ArrayList<*> ?: continue
                    val sample = list.firstOrNull() ?: continue
                    if (sample.javaClass.declaredMethods.any { it.name == "getItemOffsets" }) {
                        removed = list.size
                        list.clear()
                        recycler.requestLayout()
                        break
                    }
                }
                if (removed > 0) break
                current = current.superclass
            }
            if (removed == 0) error("no item decoration list found")
            tipsBarOffsetsRemoved[recycler] = true
            WeLogger.d(TAG, "pinned tips bar native item offsets removed ($removed)")
        }.onFailure {
            WeLogger.w(TAG, "pinned tips bar offset decoration removal failed, keeping native spacing", it)
        }
    }

    /**
     * 置顶消息挂件 (ChatTipsBarGroup) 的完整重排, 只认置顶消息行 (s4.xml) 的结构:
     *
     * - 行背景 (bce 圆角矩形) 去掉, 内容直接显示在悬浮卡片上; 列表边距归零, 行铺满整卡;
     * - 微信的 item offset 装饰 (每行底部 8dp) 摘掉, 行距改到行内上下 4dp, 折叠/展开
     *   行结构一致且内容居中;
     * - 折叠态: 单条时整卡就是那一行, 点击走微信原生跳转; 多条时行右侧出现 ×N, 整卡
     *   点击由微信原生 selfClickListener 展开;
     * - 展开态: 每行底部画横向分割线 (消息间 + 最后一条后), ×N 消失, 下方保留微信原生
     *   胶囊 handle; 点 handle 折叠、点行跳转都走微信自己的监听, 这里不碰。
     */
    private fun applyPinnedTipsBarLayout(group: View): Boolean {
        // 早退 1: 找不到卡片体 (s3.xml 的 hyi)。注意 s3 的根 FrameLayout 才是组的直接子
        // View, hyi 在根 FrameLayout 下面, 必须递归找, 不能用 parent === group。
        val body = tipsBarCardBody(group)
        if (body == null) {
            if (tipsBarBodyWarned.put(group, true) == null) {
                val tree = group.allViews.take(24).joinToString(", ") { v ->
                    "${v.javaClass.simpleName}[p=${v.parent?.javaClass?.simpleName}]"
                }
                WeLogger.w(TAG, "pinned tips bar card body not found, group tree: $tree")
            }
            return false
        }
        // 早退 2: 找不到内容列表 (MaxHeightWxRecyclerView), 保留原生布局。
        val recycler = tipsBarRecycler(group) as? ViewGroup ?: return false
        // 早退 3: 只对置顶消息行 (s4.xml 结构) 生效; 直播等其它提示条共用同一组件, 不碰。
        if (tipsBarRowHooks[recycler] == null) {
            val list = recycler
            var isPinnedBar = false
            for (i in 0 until list.childCount) {
                if (list.getChildAt(i).isPinnedTipsRow()) {
                    isPinnedBar = true
                    break
                }
            }
            if (!isPinnedBar) return false
        }
        val expanded = tipsBarHandle(group)?.isVisible == true
        // 折叠动画中: handle 已藏、微信的 ovv 占位层还撑着全高
        val collapsing = !expanded && tipsBarPlaceholder(group)?.height ?: 0 > 0
        // 行 2+ 是否被 getItemCount hook 保住; 没保住就不做轮廓动画, 阴影直接贴内容卡
        val rowsKept = recycler.childCount > 1
        applyTipsSurface(group, body, recycler, expanded || collapsing)
        // 灰色占位层只是微信用来撑折叠动画的, 会连同阴影呈现成全屏灰色边框, 背景清掉
        tipsBarPlaceholder(group)?.background = null
        // 行没保住时把占位层高度也压掉: 组高、列表 padding 立即回到折叠卡, 不出现全屏边框
        if (collapsing && !rowsKept) {
            val placeholder = tipsBarPlaceholder(group)
            val placeholderLp = placeholder?.layoutParams
            if (placeholderLp != null && placeholderLp.height != 0) {
                placeholderLp.height = 0
                placeholder.requestLayout()
            }
        }
        // 摘掉微信每行底部 8dp 的 item offset, 行距统一改由行内上下边距承担
        removePinnedItemOffsets(recycler)
        installPinnedAdapterHook(recycler)
        refreshPinnedRows(recycler, group, expanded || collapsing)
        updateSteadyTipsBarOutline(group, expanded, collapsing, rowsKept)
        // 行铺满整卡: 去掉 s3.xml 里列表的 8dp 左右边距, 折叠单条时点击不会落在行外
        val lp = recycler.layoutParams as? ViewGroup.MarginLayoutParams
        if (lp != null && (lp.leftMargin != 0 || lp.rightMargin != 0 ||
            lp.topMargin != 0 || lp.bottomMargin != 0)
        ) {
            lp.leftMargin = 0
            lp.rightMargin = 0
            lp.topMargin = 0
            lp.bottomMargin = 0
            recycler.requestLayout()
        }
        // 多条重叠矩形和原生分割线都不再需要, 分割线统一画在每行底部
        tipsBarOverlapRect(group)?.visibility = View.GONE
        tipsBarDivider(group)?.visibility = View.GONE
        // 展开态若残留折叠动画的占位层 (动画被打断时微信可能没把它归零), 会变成卡片
        // 背后一块灰色, 直接压掉
        if (expanded) {
            val placeholder = tipsBarPlaceholder(group)
            val placeholderLp = placeholder?.layoutParams
            if (placeholderLp != null && placeholderLp.height != 0) {
                placeholderLp.height = 0
                placeholder.requestLayout()
            }
        }
        return true
    }

    /**
     * 卡片轮廓: 阴影和行裁剪共用一个可变高轮廓。
     *
     * - 折叠: getItemCount hook 保住行 2+, 轮廓从全高收缩到折叠稳态高, 行被升起的
     *   卡片下沿逐行盖住; 灰色占位层背景已清空, 不会出现全屏灰色边框; 行没保住时不做
     *   动画, 轮廓直接贴内容卡;
     * - 展开: 不跑自己的动画, 直接读 hyi 当前 outline 的实际高度 (微信自己的 reveal
     *   动画在驱动它), 阴影和内容来自同一个数值, 比例严格 1:1。
     * elevation 是用户设置的固定值; 全屏灰色边框来自微信 dim, 已由 suppressTipsBarDim
     * 清空背景处理。
     */
    private fun updateSteadyTipsBarOutline(
        group: View,
        expanded: Boolean,
        collapsing: Boolean,
        rowsKept: Boolean
    ) {
        val body = tipsBarCardBody(group) ?: return
        if (collapsing) {
            // 保留行时由微信折叠动画回调逐帧拥有轮廓; 行没保住则立即贴内容卡兜底。
            if (rowsKept) return
            setTipsBarBodyOutline(body, body.height)
            setTipsBarCardOutline(group, body.height)
            return
        }
        if (expanded) {
            setTipsBarCardOutline(group, outlineHeight(body) ?: body.height.takeIf { it > 0 } ?: group.height)
            return
        } else {
            // 行 2+ 还在时组高是展开高; 只有列表真正只剩 1 行 (行已被摘掉) 才记录折叠
            // 稳态高, 否则下一次展开动画会从全高起跳, 轮廓一帧就占满全屏
            val recycler = tipsBarRecycler(group) as? ViewGroup
            if (recycler == null || recycler.childCount <= 1) {
                tipsBarFoldHeights[group] = group.height
            }
            setTipsBarBodyOutline(body, body.height)
            setTipsBarCardOutline(group, group.height)
            return
        }
    }

    /** 读取 View 当前 outline 的实际高度。 */
    private fun outlineHeight(view: View): Int? {
        val provider = view.outlineProvider ?: return null
        outlineScratch.setEmpty()
        outlineRectScratch.setEmpty()
        provider.getOutline(view, outlineScratch)
        if (!outlineScratch.canClip()) return null
        outlineScratch.getRect(outlineRectScratch)
        return if (outlineRectScratch.height() > 0) outlineRectScratch.height() else null
    }

    private fun onTipsAnimationFrame(group: View) {
        val layout = tipsBarGroupLayouts[group] ?: return
        val tracker = layoutTrackers[layout] ?: return
        if (!tracker.active || tipsBarGroups[layout] !== group || !group.isAttachedToWindow) return
        val body = tipsBarCardBodies[group]?.takeIf { it.parent != null } ?: return
        val handle = tipsBarHandles[group]?.takeIf { it.parent != null } ?: return
        val placeholder = tipsBarPlaceholders[group]?.takeIf { it.parent != null } ?: return
        val header = headerViews[layout]?.takeIf { it.isAttachedToWindow } ?: return
        val recycler = chatListRecyclers[layout]?.takeIf {
            it.isAttachedToWindow && chatListRecyclerLayouts[it] === layout
        } ?: return
        val source = if (handle.isVisible) body else placeholder
        val height = outlineHeight(source) ?: return
        setTipsBarBodyOutline(body, height)
        setTipsBarCardOutline(group, height)
        updateAnimatedTipsGeometry(layout, group, header, recycler, height)
    }

    private fun updateAnimatedTipsGeometry(
        layout: View,
        group: View,
        header: View,
        recycler: View,
        height: Int,
    ) {
        val previous = tipsBarEffectiveHeights.put(group, height)
        if (previous == null) {
            scheduleReconcile(layout, RECONCILE_TIPS)
            return
        }
        overlayCardBottoms[layout]?.let { bottom ->
            overlayCardBottoms[layout] = bottom + height - previous
        }
        applyAnimatedChatListPadding(layout, recycler)
    }

    /** 折叠时驱动 hyi 的裁剪轮廓, 把行从底部逐行裁掉。 */
    private fun setTipsBarBodyOutline(body: View, height: Int) {
        if (tipsBarBodyOutlineHeights[body] == height) return
        tipsBarBodyOutlineHeights[body] = height
        val provider = body.outlineProvider as? TipsBarBodyOutline
            ?: TipsBarBodyOutline().also { body.outlineProvider = it }
        provider.height = height
        body.clipToOutline = true
        body.invalidateOutline()
    }

    private fun setTipsBarCardOutline(group: View, height: Int) {
        if (tipsBarCardOutlineHeights[group] == height) return
        tipsBarCardOutlineHeights[group] = height
        val provider = group.outlineProvider as? TipsBarCardOutline
            ?: TipsBarCardOutline().also { group.outlineProvider = it }
        provider.height = height
        group.invalidateOutline()
        if (tipsSurfaces[group] != null) group.invalidate()
    }

    private fun installPinnedAdapterHook(recycler: View) {
        if (tipsBarRowHooks[recycler] != null) return
        installTipsBarAdapterCountHook(recycler)
        tipsBarRowHooks[recycler] = true
        WeLogger.d(TAG, "pinned tips bar adapter hook installed")
    }

    /**
     * 折叠动画期间保住行 2+: 微信的 adapter getItemCount 在折叠态返回 1, 会立刻把多余
     * 行摘掉, 只留灰色占位层撑全高 (阴影跟着它就成了全屏边框)。占位层 ovv 还撑着全高时
     * 按完整数量返回, 行留着被升起的卡片下沿逐行盖住。方法名被混淆, 但 getItemCount 是
     * adapter 自身声明里唯一的"无参返回 int"。
     */
    private fun installTipsBarAdapterCountHook(recycler: View) {
        val adapter = tipsBarAdapter(recycler) ?: return
        val adapterClass = adapter.javaClass
        if (!tipsBarAdapterHooked.add(adapterClass)) return
        val getItemCount = adapterClass.declaredMethods.firstOrNull {
            !it.isSynthetic && it.parameterCount == 0 && it.returnType == Integer.TYPE
        }
        if (getItemCount == null) {
            WeLogger.w(TAG, "tips bar adapter getItemCount not found, collapse animation degrades")
            return
        }
        getItemCount.hookBefore {
            val hookAdapter = thisObject ?: return@hookBefore
            val group = tipsBarAdapterGroup(hookAdapter) ?: return@hookBefore
            if (tipsBarPlaceholder(group)?.height ?: 0 > 0) {
                val count = pinnedMessageCount(group)
                if (count > 1) result = count
            }
        }
        WeLogger.d(TAG, "tips bar adapter getItemCount hooked (${adapterClass.name})")
    }

    /**
     * 从列表上反查置顶消息 adapter: 遍历无参公开方法, 返回对象声明了 ChatTipsBarGroup
     * 类型字段的就是它 (getAdapter 等 androidx 方法名被混淆, 按返回对象结构识别)。
     */
    private fun tipsBarAdapter(recycler: View): Any? {
        for (method in recycler.javaClass.methods) {
            if (method.parameterCount != 0) continue
            val result = runCatching { method.invoke(recycler) }.getOrNull() ?: continue
            if (result.javaClass.declaredFields.any {
                    it.type.name == "com.tencent.mm.ui.tipsbar.ChatTipsBarGroup"
                }
            ) {
                return result
            }
        }
        return null
    }

    /** adapter 里指向 ChatTipsBarGroup 的字段 (按字段类型找, 不依赖混淆名)。 */
    private fun tipsBarAdapterGroup(adapter: Any): View? {
        val clazz = adapter.javaClass
        val field = tipsBarAdapterGroupFields[clazz] ?: clazz.declaredFields.firstOrNull {
            it.type.name == "com.tencent.mm.ui.tipsbar.ChatTipsBarGroup"
        }?.apply { isAccessible = true }?.also { tipsBarAdapterGroupFields[clazz] = it }
        return field?.get(adapter) as? View
    }

    /** 每帧把已挂载的置顶消息行刷成新布局: 去背景、补角标/分割线并更新可见性。
     * [showExpandedStyle] 在折叠动画期间也保持 true, 行距/分割线不提前切换。 */
    @SuppressLint("SetTextI18n")
    private fun refreshPinnedRows(recycler: View, group: View, showExpandedStyle: Boolean) {
        val dividerColor = tipsBarDividerColor(group)
        val count = if (showExpandedStyle) 0 else pinnedMessageCount(group)
        val list = recycler as ViewGroup
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i)
            if (!row.isPinnedTipsRow()) continue
            tipsBarRowRecyclers[row] = recycler
            val badge = tipsBarRowBadges[row] ?: ensurePinnedRowBadge(row) ?: continue
            val rowDivider = tipsBarRowDividers[row] ?: ensurePinnedRowDivider(row) ?: continue
            rowDivider.setBackgroundColor(dividerColor)
            rowDivider.visibility = if (showExpandedStyle) View.VISIBLE else View.GONE
            // 行距放进行内: 展开态内容上下各 4dp, 行高一致且内容居中, 分割线贴行底
            tipsBarRowLines[row]?.let { line ->
                val halfGapPx =
                    if (showExpandedStyle) (4 * row.resources.displayMetrics.density).toInt() else 0
                val lineLp = line.layoutParams as? ViewGroup.MarginLayoutParams
                if (lineLp != null && (lineLp.topMargin != halfGapPx || lineLp.bottomMargin != halfGapPx)) {
                    tipsBarRowOriginalLineMargins.putIfAbsent(
                        row,
                        intArrayOf(lineLp.topMargin, lineLp.bottomMargin),
                    )
                    lineLp.topMargin = halfGapPx
                    lineLp.bottomMargin = halfGapPx
                    line.requestLayout()
                }
            }
            if (showExpandedStyle || count < 2) {
                badge.visibility = View.GONE
            } else {
                badge.text = "×$count"
                badge.visibility = View.VISIBLE
            }
            tipsBarRowTexts[row]?.let { text ->
                val color = text.currentTextColor
                badge.setTextColor(color and 0x00FFFFFF or (0x99 shl 24))
            }
        }
    }

    /** 折叠态从微信的无障碍描述里拿置顶消息数量 (d() 每次刷新都会重设
     *  "群通知栏，共N条通知消息，双击展开列表"), 描述为空时按 1 处理。 */
    private fun pinnedMessageCount(group: View): Int {
        val parsed = group.contentDescription
            ?.let { Regex("\\d+").find(it)?.value?.toIntOrNull() }
        return if (parsed != null && parsed >= 2) parsed else 1
    }

    /** 给置顶消息行补 ×N 角标, 加在行内横向 LinearLayout 末尾 (消息文本 weight 之外)。 */
    private fun ensurePinnedRowBadge(row: View): TextView? {
        tipsBarRowBadges[row]?.let { return it }
        val line = row.findViewWhich<View> {
            it is LinearLayout && it.orientation == LinearLayout.HORIZONTAL
        } as? LinearLayout ?: return null
        tipsBarRowLines[row] = line
        val messageText = line.allViews.firstOrNull { view ->
            view is TextView &&
                (view.layoutParams as? LinearLayout.LayoutParams)?.weight?.let { it > 0f } == true
        } as? TextView
        if (messageText != null) tipsBarRowTexts[row] = messageText
        val badge = TextView(row.context).apply {
            text = "×"
            visibility = View.GONE
            isClickable = false
            isFocusable = false
            id = View.generateViewId()
            messageText?.let { text ->
                setTextSize(TypedValue.COMPLEX_UNIT_PX, text.textSize)
            }
        }
        line.addView(
            badge,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = (8 * row.resources.displayMetrics.density).toInt()
            }
        )
        tipsBarRowBadges[row] = badge
        return badge
    }

    /** 给置顶消息行底部加 1px 横向分割线 (展开态画在每行底部, 包括最后一行)。 */
    private fun ensurePinnedRowDivider(row: View): View? {
        tipsBarRowDividers[row]?.let { return it }
        if (row !is FrameLayout) return null
        val divider = View(row.context).apply {
            visibility = View.GONE
        }
        row.addView(
            divider,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                1,
                Gravity.BOTTOM
            )
        )
        tipsBarRowDividers[row] = divider
        return divider
    }

    /** 置顶消息行的结构特征: s4.xml 的根 FrameLayout + 横向 LinearLayout + 带 weight 的
     * TextView。其他提示条 (直播等) 的行根是 RelativeLayout 之类, 不会被误伤。 */
    private fun View.isPinnedTipsRow(): Boolean {
        if (javaClass.name != "android.widget.FrameLayout") return false
        val line = (this as FrameLayout).getChildAt(0) as? LinearLayout ?: return false
        if (line.orientation != LinearLayout.HORIZONTAL) return false
        return line.allViews.any { view ->
            view is TextView &&
                (view.layoutParams as? LinearLayout.LayoutParams)?.weight?.let { it > 0f } == true
        }
    }

    /** 提示条组的卡片体: 组内唯一的 RelativeLayout (s3.xml 的 hyi, 挂在 s3 根 FrameLayout
     * 下, 不是组的直接子 View, 必须整树找)。 */
    private fun tipsBarCardBody(group: View): View? {
        tipsBarCardBodies[group]?.takeIf { it.parent != null }?.let { return it }
        val found = group.findViewWhich<View> { it is RelativeLayout }
        if (found != null) tipsBarCardBodies[group] = found
        return found
    }

    /** 多条样式的重叠矩形: 卡片体里带负 topMargin 的子 View (s3.xml 的 ovt)。 */
    private fun tipsBarOverlapRect(group: View): View? {
        tipsBarOverlapRects[group]?.takeIf { it.parent != null }?.let { return it }
        val body = tipsBarCardBody(group) ?: return null
        val found = body.allViews.firstOrNull { view ->
            view.parent === body &&
                (view.layoutParams as? ViewGroup.MarginLayoutParams)
                    ?.topMargin?.let { it < 0 } == true
        }
        if (found != null) tipsBarOverlapRects[group] = found
        return found
    }

    /** 原生分割线: 卡片体里 1px 高的子 View (s3.xml 的 ovu)。 */
    private fun tipsBarDivider(group: View): View? {
        tipsBarDividers[group]?.takeIf { it.parent != null }?.let { return it }
        val body = tipsBarCardBody(group) ?: return null
        val found = body.allViews.firstOrNull { view ->
            view.parent === body && view.layoutParams?.height == 1
        }
        if (found != null) tipsBarDividers[group] = found
        return found
    }

    /** 折叠 handle: 卡片体里唯一的 FrameLayout 子 View (s3.xml 的 b1n), 可见即展开态。 */
    private fun tipsBarHandle(group: View): View? {
        tipsBarHandles[group]?.takeIf { it.parent != null }?.let { return it }
        val body = tipsBarCardBody(group) ?: return null
        val found = body.allViews.firstOrNull { view ->
            view.parent === body && view is FrameLayout
        }
        if (found != null) tipsBarHandles[group] = found
        return found
    }

    /** 分割线颜色取原生 ovu 的背景, 深浅色主题自动跟随。 */
    private fun tipsBarDividerColor(group: View): Int {
        tipsBarDividerColors[group]?.let { return it }
        val color = tipsBarDivider(group)?.background
            ?.let { (it as? ColorDrawable)?.color } ?: 0
        if (color != 0) {
            tipsBarDividerColors[group] = color
            return color
        }
        // 兜底: 用行内消息文本的前景色压 10% 透明度, 深浅色都能用
        val text = tipsBarRowTexts.values.firstOrNull { it.isAttachedToWindow } ?: return 0
        return text.currentTextColor and 0x00FFFFFF or (0x1A shl 24)
    }

    /** 内容宿主里值得做成悬浮卡的子 View: 排除滚动区、ViewStub、裸 View 和已知全屏/特殊覆盖层。 */
    private fun isHeaderZoneOverlay(child: View, host: ViewGroup): Boolean {
        val name = child.javaClass.name
        if (name == CHATTING_SCROLL_LAYOUT_CLASS) return false
        if (name == "android.view.ViewStub") return false
        if (name == "android.view.View") return false
        if (name == ME_HOLDER_VIEW_CLASS) return false
        if (name == TALK_ROOM_POPUP_NAV_CLASS) return false
        // 提示条组本身就是要悬浮的卡 (展开态高度可能很大), 不走高度兜底
        if (name == TIPS_BAR_GROUP_CLASS) return true
        // 兜底: 全屏覆盖层不可能是标题下挂件
        if (host.height > 0 && child.height > host.height * 0.9) return false
        return true
    }

    /** this 相对 [layout] 的顶部偏移 (沿父链累加 top)。 */
    private fun View.offsetTopIn(layout: View): Int {
        var offset = 0
        var current: View? = this
        while (current != null && current !== layout) {
            offset += current.top
            current = current.parent as? View
        }
        return offset
    }

    private fun View.findAncestorChattingUILayout(): ChattingUILayout? {
        var parent = parent
        while (parent != null) {
            if (parent is ChattingUILayout) return parent
            parent = parent.parent
        }
        return null
    }

    private fun View.isDescendantOf(ancestor: View): Boolean {
        var parent = parent
        while (parent != null) {
            if (parent === ancestor) return true
            parent = parent.parent
        }
        return false
    }

    /** 独立 ChattingUI 的 Fragment 不使用布局内标题栏, 必须走窗口级 ActionBarContainer。 */
    private fun View.isInStandaloneChattingUi(): Boolean {
        val activity = context.activityOrNull() ?: return false
        return CHATTING_UI_ACTIVITY_CLASS.toClass().isInstance(activity)
    }

    private tailrec fun Context.activityOrNull(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.activityOrNull()
        else -> null
    }

    private fun isConvBoxFolder(activity: Activity?): Boolean =
        activity?.javaClass?.name == CONV_BOX_ACTIVITY_CLASS &&
            ConversationAggregation.folderIdFromIntent(activity.intent) != null

    internal fun isFolderWindow(view: View): Boolean = isConvBoxFolder(view.context.activityOrNull())

    private fun hasVisibleFolderChat(decor: View): Boolean = layoutTrackers.keys.any {
        it.rootView === decor.rootView && it.isAttachedToWindow && it.isShown
    }

    private fun folderContent(activity: Activity): View? = runCatching {
        val base = BASE_CONVERSATION_ACTIVITY_CLASS.toClass()
        val fragment = base.getField("conversationFm").get(activity)
        val fragmentView = fragment?.javaClass?.getMethod("getView")?.invoke(fragment) as? View
        fragmentView ?: activity.javaClass.getDeclaredField("contentView").apply { isAccessible = true }
            .get(activity) as? View
    }.getOrNull()

    private class FolderRowClick(
        val original: AdapterView.OnItemClickListener,
    ) : AdapterView.OnItemClickListener {
        private var pending = false

        private fun sameConversation(old: Any, current: Any?, stableMatch: Boolean): Boolean {
            if (current == null) return false
            if (old === current) return true
            fun username(value: Any): String? = runCatching {
                value.reflekt().firstFieldOrNull { name = "field_username"; superclass() }?.get() as? String
            }.getOrNull()
            val oldName = username(old)
            return if (oldName.isNullOrEmpty()) stableMatch else oldName == username(current)
        }

        override fun onItemClick(parent: AdapterView<*>, row: View?, position: Int, id: Long) {
            val list = parent as? ListView
            val activity = parent.context.activityOrNull()
            val title = activity?.let { folderHeaders[it] }
            if (pending) return
            if (Build.VERSION.SDK_INT < 29 || !isActive || list == null || activity == null ||
                title == null || !isConvBoxFolder(activity) || !title.isShown || title.alpha <= 0f ||
                !list.isHardwareAccelerated || !list.isAttachedToWindow || row == null ||
                position !in list.headerViewsCount until (list.count - list.footerViewsCount) ||
                list.getPositionForView(row) != position) {
                original.onItemClick(parent, row, position, id)
                return
            }
            val observer = list.viewTreeObserver
            val adapter = list.adapter
            val item = list.getItemAtPosition(position)
            if (!observer.isAlive || adapter == null || item == null) {
                original.onItemClick(parent, row, position, id)
                return
            }
            // 只推迟用户的行点击，微信内部准备、截图和动画保持同步执行。
            pending = true
            val token = Any()
            folderTransitions[activity] = token
            suspendFolderTransitionHeader(activity)
            val main = Handler(Looper.getMainLooper())
            var delivered = false
            fun restore() {
                if (folderHeaders[activity] !== title || folderTransitions[activity] !== token) return
                folderTransitions.remove(activity)
                restoreFolderTransitionHeader(title)
                applyConvBoxCardWhenReady(activity)
            }
            val deliver = Runnable {
                if (delivered) return@Runnable
                delivered = true
                pending = false
                if (activity.isDestroyed || activity.isFinishing) return@Runnable
                // 等待期间若数据重排或页面退出，不能误开同位置的另一条会话。
                if (!list.isAttachedToWindow || !list.isShown || list.onItemClickListener !== this ||
                    folderTransitions[activity] !== token ||
                    list.adapter !== adapter || position !in 0 until list.count ||
                    list.getPositionForView(row) != position ||
                    !sameConversation(item, list.getItemAtPosition(position), adapter.hasStableIds() &&
                        adapter.getItemId(position) == id)) {
                    restore()
                    return@Runnable
                }
                original.onItemClick(parent, row, position, id)
                // 未进入内嵌页（例如打开独立 Activity）时，外层标题不能一直隐藏。
                main.postDelayed({
                    if (!activity.isDestroyed && !activity.isFinishing && folderTransitions.containsKey(activity) &&
                        !hasVisibleFolderChat(activity.window.decorView) && list.isShown) restore()
                }, 600L)
            }
            val committed = Runnable { main.post(deliver) }
            observer.registerFrameCommitCallback(committed)
            main.postDelayed({
                if (!delivered) {
                    if (observer.isAlive) observer.unregisterFrameCommitCallback(committed)
                    deliver.run()
                }
            }, 120L)
            list.invalidate()
        }
    }

    private fun suspendFolderTransitionHeader(activity: Activity) {
        val header = folderHeaders[activity] ?: return
        if (!folderTransitionAlphas.containsKey(header)) {
            folderTransitionAlphas[header] = header.alpha
            header.alpha = 0f
            headerBackgrounds[header]?.setFolderTransitioning(true)
            headerBackgrounds[header]?.setSuspended(true)
        }
    }

    private fun restoreFolderTransitionHeader(header: View) {
        folderTransitionAlphas.remove(header)?.let { header.alpha = it }
        headerBackgrounds[header]?.setSuspended(false)
        headerBackgrounds[header]?.setFolderTransitioning(false)
    }

    private fun refreshFolderInsets(overlay: View) {
        // setOverlayMode 本身不触发布局，z 缓存的是上次分发前的矩形。
        if (HostInfo.versionCode == 3240L) runCatching {
            val cache = overlay.javaClass.getDeclaredField("z").apply { isAccessible = true }
            (cache.get(overlay) as Rect).top = Int.MIN_VALUE
        }
        overlay.requestLayout()
    }

    /** 窗口级文件夹标题与普通独立聊天使用同一 overlay，正文首行只补实际遮挡量。 */
    private fun applyFolderWindowOverlay(header: View, owner: View, list: ViewGroup?) {
        val overlay = header.parent as? View ?: return
        if (overlay.javaClass.name != "androidx.appcompat.widget.ActionBarOverlayLayout") return
        val first = !folderOverlayModes.containsKey(overlay)
        if (first) {
            folderOverlayModes[overlay] = runCatching {
                if (HostInfo.versionCode == 3240L) {
                    overlay.javaClass.getDeclaredField("n").apply { isAccessible = true }.getBoolean(overlay)
                } else overlay.javaClass.getMethod("isInOverlayMode").invoke(overlay) as Boolean
            }.getOrDefault(false)
        }
        ensureWindowBarOverlay(owner, header)
        if (first) refreshFolderInsets(overlay)
        if (windowBarOverlays[header] == null || list == null || header.height <= 0 || list.height <= 0) return
        val barLocation = IntArray(2)
        val listLocation = IntArray(2)
        header.getLocationInWindow(barLocation)
        list.getLocationInWindow(listLocation)
        // 部分窗口在 ContentFrameLayout 下的 FrameLayout 又保留一份标题高度。
        // 只处理通向当前文件夹列表且间距完全吻合的父容器，保留状态栏 inset。
        if (HostInfo.versionCode == 3240L && listLocation[1] >= barLocation[1] + header.height - header.top) {
            var branch: View = list
            while (branch !== overlay) {
                val parent = branch.parent as? ViewGroup ?: break
                if (parent.id == android.R.id.content) break
                if (parent is FrameLayout && parent.parent === overlay.findViewById<View>(android.R.id.content) &&
                    parent.paddingTop == header.height && branch.top == header.height) {
                    folderContentTops[parent] = parent.paddingTop
                    parent.setPadding(parent.paddingLeft, 0, parent.paddingRight, parent.paddingBottom)
                    list.doOnPreDraw {
                        if (isActive && owner.isShown && header.isShown && header.parent === overlay &&
                            folderHeaders[header.context.activityOrNull()] === header && header.alpha > 0f) {
                            applyFolderWindowOverlay(header, owner, list)
                        }
                    }
                    break
                }
                branch = parent
            }
        }
        val state = folderListPaddings.getOrPut(list) {
            FolderListPadding(list.paddingTop, list.clipToPadding, list.paddingTop)
        }
        val extra = (barLocation[1] + header.height - listLocation[1]).coerceAtLeast(0)
        val target = maxOf(state.original, extra)
        if (list.paddingTop != target) list.setPadding(list.paddingLeft, target, list.paddingRight, list.paddingBottom)
        state.applied = target
        if (list.clipToPadding) list.clipToPadding = false
    }

    private fun reconcileFolderHeader(activity: Activity) {
        if (!isActive || !isConvBoxFolder(activity) || activity.isFinishing || activity.isDestroyed) return
        val decor = activity.window.decorView
        if (folderTransitions.containsKey(activity) || hasVisibleFolderChat(decor)) return
        val owner = folderContent(activity) ?: run {
            // Fragment 尚在提交时不接管其它窗口的标题。
            return
        }
        if (!owner.isShown) return
        // getActionBarCustomView() 是布局工厂，每次返回未挂载的新 View。
        // 从宿主已经持有的 ActionBar 获取窗口真正挂载的 custom view。
        val nativeTitle = runCatching {
            val field = BASE_CONVERSATION_ACTIVITY_CLASS.toClass().getDeclaredField("mActionBar")
                .apply { isAccessible = true }
            val actionBar = field.get(activity) ?: return@runCatching null
            val custom = field.type.methods.firstOrNull {
                it.parameterCount == 0 && View::class.java.isAssignableFrom(it.returnType) &&
                    it.name == if (HostInfo.versionCode == 3240L) "j" else "getCustomView"
            }?.invoke(actionBar) as? View
            generateSequence(custom) { it.parent as? View }
                .firstOrNull { it.javaClass.name == ACTION_BAR_CONTAINER_CLASS }
        }.getOrNull()
        fun valid(view: View): Boolean = view.isAttachedToWindow && view.isShown &&
            view.rootView === decor.rootView && view.findAncestorChattingUILayout() == null &&
            headerViews.values.none { it === view }
        val title = nativeTitle?.takeIf(::valid) ?: folderHeaders[activity]?.takeIf(::valid)
            ?: if (HostInfo.versionCode != 3240L) {
                decor.findViewWhich<View> { it.javaClass.name == ACTION_BAR_CONTAINER_CLASS && valid(it) }
            } else null
        if (title == null) {
            if (folderHeaderMissing.add(activity)) WeLogger.w(TAG, "归拢标题栏：原生窗口标题尚未挂载")
            return
        }
        folderHeaderMissing.remove(activity)
        folderHeaders.put(activity, title)?.takeIf { it !== title }?.let { old ->
            folderHeaderLayoutListeners.remove(old)?.let(old::removeOnLayoutChangeListener)
            headerBackgrounds[old]?.setSuspended(true)
        }
        val list = owner.allViews.filterIsInstance<ViewGroup>()
            .filter { it.isShown && (it is android.widget.AbsListView || it.javaClass.name.contains("RecyclerView") ||
                generateSequence<Class<*>>(it.javaClass) { cls -> cls.superclass }.any { cls -> cls.name == "androidx.recyclerview.widget.RecyclerView" }) }
            .maxByOrNull { it.width.toLong() * it.height }
        restoreFolderTransitionHeader(title)
        applyFolderWindowOverlay(title, owner, list)
        applyConvBoxHeader(title, owner, list ?: owner)
        if (HostInfo.versionCode == 3240L && list is ListView && list in folderListPaddings) {
            val click = list.onItemClickListener
            if (click != null && click !is FolderRowClick) {
                list.onItemClickListener = FolderRowClick(click)
            }
        }
        if (folderHeaderLayoutListeners[title] == null) {
            val activityRef = java.lang.ref.WeakReference(activity)
            val listener = View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                val current = activityRef.get() ?: return@OnLayoutChangeListener
                if (isActive && folderHeaders[current] === view && view.isShown &&
                    !folderTransitions.containsKey(current) && !hasVisibleFolderChat(current.window.decorView)
                ) {
                    reconcileFolderHeader(current)
                }
            }
            folderHeaderLayoutListeners[title] = listener
            title.addOnLayoutChangeListener(listener)
            decor.doOnPreDraw {
                if (!folderTransitions.containsKey(activity) && !hasVisibleFolderChat(decor)) {
                    // 首次接管可能早于列表测量或挂载，按最终可见列表重新绑定采样源。
                    reconcileFolderHeader(activity)
                }
            }
        }
    }

    private fun applyConvBoxCardWhenReady(activity: Activity) {
        if (!isActive || !isConvBoxFolder(activity)) return
        val decor = activity.window.decorView
        decor.post {
            reconcileFolderHeader(activity)
            // Fragment 事务和 ActionBar 挂载可能发生于首帧布局，补一次真实绘制前检查。
            if (decor.isAttachedToWindow && (folderHeaders[activity] == null ||
                    folderHeaders[activity]?.let { folderTransitionAlphas.containsKey(it) } == true)) {
                decor.doOnPreDraw { reconcileFolderHeader(activity) }
            }
        }
    }

    /**
     * 标题栏盖在整页之上后, 给消息列表补 [header.height + 顶部间距] 的 top padding,
     * 让第一条消息停在卡片下沿而不是藏在卡片后面。RecyclerView 本身 clipToPadding=false,
     * 滚动时消息会正常从卡片背后穿过; 顶部 padding 在 scrollY=0 时自动把首条消息放到
     * padding 之下, 不需要额外调整滚动位置 (与底部 padding 的语义不同)。
     *
     * 标题区挂件可见时, 它们在流内把消息列表整体推到卡片下方, 列表不会与任何悬浮卡重叠,
     * 此时不再补 padding; 挂件全部收起时才需要补标题卡那部分。
     */
    private fun applyChatListPadding(layout: View, header: View) {
        if (headerTopOffsets[layout] == null) return
        if (header.height <= 0) return
        val recycler = layout.chatRecycler() ?: return
        // 消息要能从顶部留白区（遮罩/标题栏后）透出来，不能按 padding 裁剪
        (recycler as? ViewGroup)?.let { group ->
            if (!chatListClipToPaddings.containsKey(group)) {
                chatListClipToPaddings[group] = group.clipToPadding
            }
            if (group.clipToPadding) group.clipToPadding = false
        }
        val base = chatListBasePaddings.getOrPut(recycler) { recycler.paddingTop }
        val density = layout.resources.displayMetrics.density
        val overlayBottom = overlayCardBottoms[layout]
        val extra = when {
            // 内容宿主里的覆盖卡: 微信只补它自身高度, 我们补它相对列表顶部的下移量
            overlayBottom != null -> (overlayBottom - recycler.offsetTopIn(layout)).coerceAtLeast(0)
            // 流内挂件已把列表整体推到卡片下方
            segmentedHeader -> {
                val headerPos = IntArray(2)
                val recyclerPos = IntArray(2)
                header.getLocationInWindow(headerPos)
                recycler.getLocationInWindow(recyclerPos)
                (headerPos[1] + header.height - recyclerPos[1]).coerceAtLeast(0)
            }
            hasVisibleHeaderExtras(layout, header) -> 0
            else -> ImmersiveStatusBar.headerInset(layout) + header.height + (topGapDp * density).toInt()
        }
        val target = base + extra
        if (recycler.paddingTop == target) return
        recycler.setPadding(recycler.paddingLeft, target, recycler.paddingRight, recycler.paddingBottom)
        WeLogger.d(TAG, "chat list top padding: ${recycler.paddingTop} -> $target (extra=$extra)")
    }

    private fun applyAnimatedChatListPadding(layout: View, recycler: View) {
        val overlayBottom = overlayCardBottoms[layout] ?: return
        val base = chatListBasePaddings[recycler] ?: return
        val recyclerTop = chatListTopOffsets[recycler] ?: return
        val extra = (overlayBottom - recyclerTop).coerceAtLeast(0)
        val target = base + extra
        if (recycler.paddingTop == target) return
        recycler.setPadding(recycler.paddingLeft, target, recycler.paddingRight, recycler.paddingBottom)
    }

    private fun hasVisibleHeaderExtras(layout: View, header: View): Boolean {
        val host = contentHost(layout) ?: return false
        val group = layout as? ViewGroup ?: return false
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child === host || child === header) continue
            if (child.isGone) continue
            if (child.javaClass.name == "android.view.ViewStub") continue
            return true
        }
        return false
    }

    /**
     * 多选模式顶部"选择到这里"按钮 (ChattingContent 里 top|left 的 wrap_content 小浮层)
     * 原生位于标题栏下方; 标题栏重挂成悬浮卡后内容区顶到屏幕上方, 按钮会被标题卡盖住。
     * 这里把它下推到标题卡下沿 + 卡片间距, 几何与列表 top padding 同一套。
     */
    private fun applyQuickSelectOffset(layout: View, header: View): Boolean {
        if (headerTopOffsets[layout] == null) return false
        val content = chatContent(layout) as? ViewGroup ?: return false
        val quickSelect = quickSelectUpView(content, layout) ?: return false
        val density = layout.resources.displayMetrics.density
        val gapPx = (extraGapDp * density).toInt()
        // 标题卡下沿 (ChattingUILayout 坐标系): 卡高 + 顶部间距
        val titleBottomPx = header.height + (topGapDp * density).toInt()
        // ChattingScrollLayout 滚动时用 translationY 移动内容区, 要一起算进按钮的屏幕位置
        val contentTopPx = content.offsetTopIn(layout) + content.translationY.roundToInt()
        val marginTop = (titleBottomPx + gapPx - contentTopPx).coerceAtLeast(0)
        val lp = quickSelect.layoutParams as? ViewGroup.MarginLayoutParams ?: return false
        if (lp.topMargin != marginTop) {
            lp.topMargin = marginTop
            quickSelect.requestLayout()
            WeLogger.d(TAG, "quick select up view top margin: ${lp.topMargin} -> $marginTop")
        }
        return true
    }

    private fun chatContent(layout: View): View? {
        chatContents[layout]?.takeIf { it.isAttachedToWindow }?.let { return it }
        val found = layout.allViews.firstOrNull {
            it.javaClass.name == CHATTING_CONTENT_CLASS
        }
        if (found != null) chatContents[layout] = found
        return found
    }

    private fun quickSelectUpView(content: ViewGroup, layout: View): View? {
        quickSelectUpViews[layout]?.takeIf { it.parent === content }?.let { return it }
        for (i in 0 until content.childCount) {
            val child = content.getChildAt(i)
            if (child.isQuickSelectUp()) {
                quickSelectUpViews[layout] = child
                return child
            }
        }
        return null
    }

    private fun trackQuickSelectInputs(tracker: LayoutTracker, layout: View) {
        val oldContent = chatContents[layout]
        val content = chatContent(layout)
        if (oldContent !== content) {
            oldContent?.let { unobserveTrackedView(tracker, it) }
            if (content == null) chatContents.remove(layout)
        }
        if (content == null) {
            quickSelectUpViews.remove(layout)?.let { unobserveTrackedView(tracker, it) }
            return
        }
        observeTrackedView(tracker, content, RECONCILE_QUICK_SELECT)

        val oldQuickSelect = quickSelectUpViews[layout]
        val quickSelect = (content as? ViewGroup)?.let { quickSelectUpView(it, layout) }
        if (oldQuickSelect !== quickSelect) {
            oldQuickSelect?.let { unobserveTrackedView(tracker, it) }
            if (quickSelect == null) quickSelectUpViews.remove(layout)
        }
        if (quickSelect != null) {
            observeTrackedView(tracker, quickSelect, RECONCILE_QUICK_SELECT)
        }
    }

    /** 结构特征: 内容区直接子 View 里 top|left 的 wrap_content 小浮层 (含未展开的 ViewStub)。 */
    @SuppressLint("RtlHardcoded")
    private fun View.isQuickSelectUp(): Boolean {
        val lp = layoutParams as? FrameLayout.LayoutParams ?: return false
        val topLeft = Gravity.TOP or Gravity.LEFT
        val topStart = Gravity.TOP or Gravity.START
        if (lp.gravity != topLeft && lp.gravity != topStart) return false
        if (lp.width != ViewGroup.LayoutParams.WRAP_CONTENT ||
            lp.height != ViewGroup.LayoutParams.WRAP_CONTENT
        ) return false
        return lp.topMargin > 0
    }

    private fun View.chatRecycler(): View? {
        val cached = chatListRecyclers[this]
        cached?.takeIf {
            it.isAttachedToWindow && it.findAncestorChattingUILayout() === this
        }?.let {
            chatListRecyclerLayouts[it] = this
            chatListTopOffsets[it] = it.offsetTopIn(this)
            return it
        }
        val listHost = allViews.firstOrNull {
            it.javaClass.name == "com.tencent.mm.ui.chatting.view.MMChattingListView"
        }
        val found = listHost?.allViews?.firstOrNull { it.isChatRecycler() }
        if (found != null) {
            if (cached !== found) cached?.let(::retireChatListRecycler)
            chatListRecyclers[this] = found
            chatListRecyclerLayouts[found] = this
            chatListTopOffsets[found] = found.offsetTopIn(this)
        } else {
            cached?.let(::retireChatListRecycler)
            chatListRecyclers.remove(this)
            if (lookupWarned.put(this, true) == null) {
                WeLogger.w(TAG, "chat list recycler not found, top blank skipped")
            }
        }
        return found
    }

    private fun retireChatListRecycler(recycler: View) {
        chatListRecyclerLayouts.remove(recycler)
        chatListTopOffsets.remove(recycler)
        chatListBasePaddings.remove(recycler)
    }

    private fun View.isChatRecycler(): Boolean {
        val name = javaClass.name
        if (name == "com.tencent.mm.pluginsdk.ui.tools.ScrollControlRecyclerView" ||
            name == "com.tencent.mm.pluginsdk.ui.tools.ChattingRecyclerView"
        ) {
            return true
        }
        // 兜底: 用视图自己的 classloader 判定宿主 RecyclerView 子类
        val hostRecycler = runCatching {
            "androidx.recyclerview.widget.RecyclerView".toClass(javaClass.classLoader)
        }.getOrNull() ?: return false
        return hostRecycler.isInstance(this)
    }

    private fun scheduleAllLayouts(flags: Int) {
        if (flags and RECONCILE_LAYOUT != 0) {
            folderHeaders.keys.toList().forEach(::reconcileFolderHeader)
            convBoxHeaderMargins.keys.toList().filter { header ->
                header.isAttachedToWindow && header.isShown && folderHeaders.values.none { it === header }
            }.forEach { header ->
                applyConvBoxHeader(header)
                headerViews.entries.firstOrNull { it.value === header }?.key?.let { owner ->
                    headerBackgrounds[header]?.bindOwner(owner)
                }
            }
        }
        layoutTrackers.keys.toList().forEach { layout ->
            if (layoutTrackers[layout]?.active == true) scheduleReconcile(layout, flags)
        }
    }

    private fun disposeTracker(layout: View) {
        headerScrims.remove(layout)?.let { scrim ->
            (scrim.parent as? ViewGroup)?.removeView(scrim)
        }
        val tracker = layoutTrackers.remove(layout) ?: return
        tracker.active = false
        tracker.oneShotPreDraw?.let { listener ->
            tracker.observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(listener)
        }
        tracker.reparentRunnable?.let(layout::removeCallbacks)
        tracker.observedViews.keys.toList().forEach { unobserveTrackedView(tracker, it) }
        tracker.pendingFlags = 0
        tracker.observer = null
        tracker.oneShotPreDraw = null
        tracker.reparentRunnable = null

        val header = headerViews.remove(layout)
        val embeddedPosition = embeddedHeaderPositions.remove(layout)
        if (header != null && embeddedPosition != null && layout is ViewGroup &&
            header.parent === layout.parent && header.parent != null
        ) {
            val parent = header.parent as ViewGroup
            // 退出回调后才恢复原生背景，避免仍在外层容器的一帧原生标题栏。
            headerBackgrounds[header]?.setSuspended(true)
            // detach 回调可能正遍历父容器的子 View，退出回调后再恢复原层级。
            Handler(Looper.getMainLooper()).post {
                if (layoutTrackers[layout]?.active == true && headerViews[layout] === header) {
                    headerBackgrounds[header]?.bindOwner(layout)
                    scheduleReconcile(layout, RECONCILE_LAYOUT)
                    return@post
                }
                if (header.parent === parent) {
                    parent.removeView(header)
                    layout.addView(header, embeddedPosition.index.coerceAtMost(layout.childCount), embeddedPosition.params)
                }
                restoreHeaderBackground(header)
            }
        } else {
            header?.let(::restoreHeaderBackground)
        }
        val recycler = chatListRecyclers.remove(layout)
        val group = tipsBarGroups.remove(layout)
        group?.let { tipsBarGroupLayouts.remove(it) }
        headerTopOffsets.remove(layout)
        if (isConvBoxFolder(layout.context.activityOrNull())) {
            layout.context.activityOrNull()?.let(::applyConvBoxCardWhenReady)
        }
        chatContents.remove(layout)
        quickSelectUpViews.remove(layout)
        contentHosts.remove(layout)
        overlayCardBottoms.remove(layout)
        windowBarHeaders.remove(layout)
        overlayDiagLogged.remove(layout)
        reparentBlocked.remove(layout)
        lookupWarned.remove(layout)
        header?.let {
            windowBarOverlays.remove(it)?.let { overlay ->
                val parent = overlay.parent
                // 独立聊天窗口退出时无需恢复底色，避免在 detach 遍历中修改窗口 View。
                Handler(Looper.getMainLooper()).post {
                    val activity = parent.context.activityOrNull()
                    if (activity == null || activity.isFinishing || activity.isDestroyed ||
                        !parent.isAttachedToWindow ||
                        windowBarOverlays.values.any { it.parent === parent }
                    ) return@post
                    if (parent.background == null) parent.background = overlay.background
                    val container = overlay.chatContainer
                    if (container?.isAttachedToWindow == true && container.paddingTop == 0) {
                        container.setPadding(
                            container.paddingLeft, overlay.originalTopPadding,
                            container.paddingRight, container.paddingBottom,
                        )
                    }
                }
            }
            headerStyles.remove(it)
        }
        recycler?.let {
            if (embeddedPosition != null) {
                chatListBasePaddings[it]?.let { top ->
                    it.setPadding(it.paddingLeft, top, it.paddingRight, it.paddingBottom)
                }
                if (it is ViewGroup) {
                    chatListClipToPaddings.remove(it)?.let { original -> it.clipToPadding = original }
                }
            }
            retireChatListRecycler(it)
        }
        group?.let { clearTipsGroupCaches(it, tipsBarRecyclers[it]) }
    }

    private fun clearTipsGroupCaches(group: View, recycler: View?) {
        recycler?.let { retireTipsRecycler(group, it) }
        val body = tipsBarCardBodies.remove(group)
        restoreTipsSurface(group)
        dimWarned.remove(group)
        tipsBarDims.remove(group)
        tipsBarStyles.remove(group)
        tipsBarBodyWarned.remove(group)
        tipsBarOverlapRects.remove(group)
        tipsBarDividers.remove(group)
        tipsBarHandles.remove(group)
        tipsBarDividerColors.remove(group)
        tipsBarPlaceholders.remove(group)
        tipsBarEffectiveHeights.remove(group)
        body?.let { tipsBarBodyOutlineHeights.remove(it) }
        tipsBarCardOutlineHeights.remove(group)
        tipsBarFoldHeights.remove(group)
        animationGroupFields.clear()
        if (layoutTrackers.isNotEmpty()) cacheAnimationGroupFields()
    }

    private fun retireTipsRecycler(group: View, recycler: View) {
        restoreTipsSurface(group)
        if (tipsBarRecyclers[group] === recycler) tipsBarRecyclers.remove(group)
        tipsBarGroupLayouts[group]?.let { layout ->
            layoutTrackers[layout]?.let { unobserveTrackedView(it, recycler) }
        }
        tipsBarRowHooks.remove(recycler)
        tipsBarOffsetsRemoved.remove(recycler)
        val rows = HashSet<View>()
        tipsBarRowRecyclers.entries
            .filter { it.value === recycler }
            .forEach { rows.add(it.key) }
        rows.forEach { row ->
            val line = tipsBarRowLines[row]
            val badge = tipsBarRowBadges[row]
            if (badge != null && badge.parent === line) line.removeView(badge)
            val divider = tipsBarRowDividers[row]
            if (divider != null && divider.parent === row && row is ViewGroup) row.removeView(divider)
            val margins = tipsBarRowOriginalLineMargins.remove(row)
            if (line != null && margins != null && line.parent != null) {
                val lp = line.layoutParams as? ViewGroup.MarginLayoutParams
                if (lp != null) {
                    lp.topMargin = margins[0]
                    lp.bottomMargin = margins[1]
                    line.layoutParams = lp
                }
            }
            tipsBarRowBadges.remove(row)
            tipsBarRowTexts.remove(row)
            tipsBarRowLines.remove(row)
            tipsBarRowDividers.remove(row)
            tipsBarRowRecyclers.remove(row)
        }
    }

    override fun onDisable() {
        ImmersiveStatusBar.restoreLayouts()
        layoutTrackers.keys.toList().forEach(::disposeTracker)
        layoutAttachListeners.entries.toList().forEach { (layout, listener) ->
            layout.removeOnAttachStateChangeListener(listener)
        }
        tipsGroupAttachListeners.entries.toList().forEach { (group, listener) ->
            group.removeOnAttachStateChangeListener(listener)
        }
        layoutAttachListeners.clear()
        tipsGroupAttachListeners.clear()
        layoutTrackers.clear()
        headerViews.clear()
        folderHeaderLayoutListeners.forEach { (view, listener) -> view.removeOnLayoutChangeListener(listener) }
        folderHeaderLayoutListeners.clear()
        folderTransitionAlphas.keys.toList().forEach(::restoreFolderTransitionHeader)
        folderListPaddings.forEach { (list, state) ->
            if (list is ListView) {
                (list.onItemClickListener as? FolderRowClick)?.let { list.onItemClickListener = it.original }
            }
            if (list.paddingTop == state.applied) {
                list.setPadding(list.paddingLeft, state.original, list.paddingRight, list.paddingBottom)
            }
            list.clipToPadding = state.clip
        }
        folderListPaddings.clear()
        folderContentTops.forEach { (parent, original) ->
            if (parent.paddingTop == 0) parent.setPadding(parent.paddingLeft, original, parent.paddingRight, parent.paddingBottom)
        }
        folderContentTops.clear()
        folderOverlayModes.forEach { (overlay, original) ->
            runCatching {
                overlay.javaClass.getMethod("setOverlayMode", Boolean::class.javaPrimitiveType).invoke(overlay, original)
                refreshFolderInsets(overlay)
            }
        }
        folderOverlayModes.clear()
        folderHeaders.values.forEach { header ->
            windowBarOverlays[header]?.let { state ->
                if (state.parent.background == null) state.parent.background = state.background
            }
        }
        folderHeaders.clear()
        folderHeaderMissing.clear()
        folderTransitions.clear()
        headerTopOffsets.clear()
        chatListRecyclers.clear()
        chatListRecyclerLayouts.clear()
        chatListTopOffsets.clear()
        chatContents.clear()
        quickSelectUpViews.clear()
        contentHosts.clear()
        overlayCardBottoms.clear()
        tipsBarGroups.clear()
        tipsBarGroupLayouts.clear()
        windowBarOverlays.clear()
        windowBarHeaders.clear()
        overlayDiagLogged.clear()
        dimWarned.clear()
        tipsBarDims.clear()
        tipsBarRecyclers.clear()
        tipsBarStyles.clear()
        tipsSurfaces.keys.toList().forEach(::restoreTipsSurface)
        tipsSurfaces.clear()
        tipsBarCardBodies.clear()
        tipsBarBodyWarned.clear()
        tipsBarOverlapRects.clear()
        tipsBarDividers.clear()
        tipsBarHandles.clear()
        tipsBarDividerColors.clear()
        tipsBarRowHooks.clear()
        tipsBarRowBadges.clear()
        tipsBarRowTexts.clear()
        tipsBarRowLines.clear()
        tipsBarRowDividers.clear()
        tipsBarRowRecyclers.clear()
        tipsBarRowOriginalLineMargins.clear()
        tipsBarPlaceholders.clear()
        tipsBarOffsetsRemoved.clear()
        tipsBarAdapterHooked.clear()
        tipsBarAdapterGroupFields.clear()
        animationGroupFields.clear()
        tipsBarEffectiveHeights.clear()
        tipsBarBodyOutlineHeights.clear()
        tipsBarCardOutlineHeights.clear()
        tipsBarFoldHeights.clear()
        chatListBasePaddings.clear()
        chatListClipToPaddings.entries.toList().forEach { (group, original) ->
            group.clipToPadding = original
        }
        chatListClipToPaddings.clear()
        headerScrims.values.toList().forEach { (it.parent as? ViewGroup)?.removeView(it) }
        headerScrims.clear()
        headerBackgrounds.keys.toList().forEach(::restoreHeaderBackground)
        scrimGradient = null
        scrimGradientDark = null
        reparentBlocked.clear()
        lookupWarned.clear()
        headerStyles.clear()
        convBoxHeaderMargins.forEach { (header, margins) -> margins.restore(header) }
        convBoxHeaderMargins.clear()
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var corner by remember { mutableIntStateOf(cornerRadiusDp) }
            var side by remember { mutableIntStateOf(sideMarginDp) }
            var topGap by remember { mutableIntStateOf(topGapDp) }
            var extraGap by remember { mutableIntStateOf(extraGapDp) }
            var elevation by remember { mutableIntStateOf(elevationDp) }
            var capsuleLength by remember { mutableIntStateOf(capsuleLengthDp) }
            var transparentInput by remember { mutableIntStateOf(backgroundTransparency) }
            var glassTransparencyInput by remember { mutableIntStateOf(glassTransparency) }
            var glassSelected by remember { mutableStateOf(liquidGlass && Build.VERSION.SDK_INT >= 31) }
            var segmentedSelected by remember { mutableStateOf(segmentedHeader) }

            AlertDialogContent(
                title = { Text("悬浮标题栏") },
                text = {
                    AppearanceSettingsColumn {
                        AppearanceSettingsSection("背景") {
                            AppearanceSettingsSegments(
                                options = listOf("透明", floatingChatGlassLabel()),
                                selectedIndex = if (glassSelected) 1 else 0,
                                enabled = { it == 0 || Build.VERSION.SDK_INT >= 31 },
                                onSelect = { glassSelected = it == 1 },
                            )
                            AppearanceSettingsSlider(
                                title = "背景透明度",
                                value = if (glassSelected) glassTransparencyInput else transparentInput,
                                range = 0..100,
                                suffix = "%",
                                onValueChange = {
                                    if (glassSelected) glassTransparencyInput = it else transparentInput = it
                                },
                            )
                        }
                        AppearanceSettingsSection("布局") {
                            AppearanceSettingsSegments(
                                options = listOf("一体式", "分段式"),
                                selectedIndex = if (segmentedSelected) 1 else 0,
                                onSelect = { segmentedSelected = it == 1 },
                            )
                            if (segmentedSelected) {
                                AppearanceSettingsSlider("中间胶囊长度（0 为自动）", capsuleLength, 0..320, step = 4) {
                                    capsuleLength = it
                                }
                            }
                            AppearanceSettingsSlider("侧边距", side, MIN_SIDE_MARGIN..MAX_SIDE_MARGIN) { side = it }
                            AppearanceSettingsSlider("顶部间距", topGap, MIN_TOP_GAP..MAX_TOP_GAP) { topGap = it }
                            AppearanceSettingsSlider("下方卡片间距", extraGap, MIN_EXTRA_GAP..MAX_EXTRA_GAP) {
                                extraGap = it
                            }
                        }
                        AppearanceSettingsSection("轮廓") {
                            AppearanceSettingsSlider("圆角半径", corner, MIN_CORNER_RADIUS..MAX_CORNER_RADIUS) {
                                corner = it
                            }
                            AppearanceSettingsSlider("阴影强度", elevation, MIN_ELEVATION..MAX_ELEVATION) {
                                elevation = it
                            }
                        }
                    }
                },
                dismissButton = { TextButton(onDismiss) { Text("取消") } },
                confirmButton = {
                    Button(onClick = {
                        setHeaderLayoutStyle(if (segmentedSelected) HEADER_STYLE_SEPARATED else HEADER_STYLE_INTEGRATED)
                        if (Build.VERSION.SDK_INT >= 31) liquidGlass = glassSelected
                        backgroundTransparency = transparentInput
                        glassTransparency = glassTransparencyInput
                        capsuleLengthDp = capsuleLength
                        cornerRadiusDp = corner
                        sideMarginDp = side
                        topGapDp = topGap
                        extraGapDp = extraGap
                        elevationDp = elevation
                        headerBackgrounds.keys.toList().forEach { it.invalidate() }
                        scheduleAllLayouts(RECONCILE_LAYOUT)
                        onDismiss()
                    }) { Text("保存") }
                },
            )
        }
    }
}
