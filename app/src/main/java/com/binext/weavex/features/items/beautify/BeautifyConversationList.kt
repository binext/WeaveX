package com.binext.weavex.features.items.beautify

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.InsetDrawable
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.widget.AbsListView
import android.os.Looper
import com.binext.weavex.ui.utils.findViewWhich
import com.tencent.mm.view.recyclerview.WxRecyclerView
import androidx.core.view.doOnPreDraw
import androidx.core.view.doOnAttach
import android.widget.AdapterView
import android.widget.ListView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

import dev.ujhhgtg.reflekt.reflekt
import dev.ujhhgtg.reflekt.reflected.ReflectedField
import com.binext.weavex.features.api.core.WeConversationApi
import com.binext.weavex.features.api.ui.WeConversationListViewApi
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature

import com.binext.weavex.preferences.WePrefs.Companion.prefOption
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.AppearanceSettingsColumn
import com.binext.weavex.ui.content.AppearanceSettingsSection
import com.binext.weavex.ui.content.AppearanceSettingsSwitch
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.dpToPx
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.HostInfo
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.isDarkMode
import com.binext.weavex.utils.android.runOnUiThread
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

private enum class ConversationListPreset(
    val title: String,
    val rowRadiusDp: Int,
    val horizontalInsetDp: Int,
    val verticalInsetDp: Int,
    val lightBackgroundColor: Int,
    val darkBackgroundColor: Int,
) {
    NO_LAYOUT("跟随微信", 0, 0, 0, 0, 0),
    COMFORT_CARD("舒适卡片", 14, 10, 4, 0xFFF8F9FA.toInt(), 0xFF252628.toInt()),
    PINNED_GROUPED_CARD("置顶分组卡片", 14, 10, 4, 0xFFF8F9FA.toInt(), 0xFF252628.toInt()),
    COMPACT_ROUNDED("紧凑圆角", 10, 6, 2, 0xFFF8F9FA.toInt(), 0xFF252628.toInt()),
    MINIMAL_LIST("简洁列表", 6, 0, 0, 0xFFF8F9FA.toInt(), 0xFF252628.toInt()),
}

@Feature(
    name = "美化对话列表",
    categories = ["界面美化"],
    description = "为主页会话列表提供卡片布局、未读突出和分隔线设置"
)
object BeautifyConversationList : ClickableFeature() {

    private const val TAG = "BeautifyConversationList"
    private const val LAUNCHER_CLASS = "com.tencent.mm.ui.LauncherUI"

    private var presetName by prefOption(
        "beautify_conversation_list_preset",
        ConversationListPreset.NO_LAYOUT.name,
    )
    private var highlightUnreadEnabled by prefOption("beautify_conversation_list_highlight_unread", false)
    private var hideDividersEnabled by prefOption("beautify_conversation_list_hide_dividers", false)

    private val selectedPreset: ConversationListPreset
        get() = ConversationListPreset.entries.firstOrNull { it.name == presetName }
            ?: ConversationListPreset.COMFORT_CARD

    private enum class GroupPosition { SINGLE, FIRST, MIDDLE, LAST }

    private data class RowBackgroundKey(
        val preset: ConversationListPreset,
        val pinned: Boolean,
        val unread: Boolean,
        val isDark: Boolean,
        val density: Float,
        val groupPosition: GroupPosition,
    )

    private data class RowVisualState(
        var baselineBackground: Drawable?,
        var baselinePaddingLeft: Int,
        var baselinePaddingTop: Int,
        var baselinePaddingRight: Int,
        var baselinePaddingBottom: Int,
        var moduleBackground: ConversationCardDrawable? = null,
        var backgroundKey: RowBackgroundKey? = null,
        var conversationKey: Any? = null,
        var isRecycler: Boolean = false,
        var applyingBackground: Boolean = false,
    )

    private sealed interface RowFieldAccessor {
        data class Field(val get: (Any) -> Any?) : RowFieldAccessor
        data object Missing : RowFieldAccessor
    }

    private data class SelectorState(val original: Drawable?, val clipped: Drawable?, val transparent: Drawable)

    private var clickedRow: WeakReference<View>? = null
    private var clickedList: WeakReference<ListView>? = null
    private var clickedKey: Any? = null
    private var releaseGeneration = 0L
    private var protectingReturn = false
    private var interactionRow: WeakReference<View>? = null
    private var interactionKey: Any? = null
    private var downRow: WeakReference<View>? = null
    private var downList: WeakReference<ListView>? = null
    private var downX = 0f
    private var downY = 0f
    private data class ListWatch(
        val observer: ViewTreeObserver,
        val listener: ViewTreeObserver.OnPreDrawListener,
    )
    private val watches = WeakHashMap<ListView, ListWatch>()
    private val attachListeners = WeakHashMap<ListView, View.OnAttachStateChangeListener>()

    private val recyclerWatches = WeakHashMap<ViewGroup, ListWatch>()
    private val recyclerAttachListeners = WeakHashMap<ViewGroup, View.OnAttachStateChangeListener>()
    private val recyclerRowClasses = mutableSetOf<Class<*>>()
    private var recyclerTouchRow: WeakReference<View>? = null
    private var recyclerTouchKey: Any? = null
    private var recyclerDownX = 0f
    private var recyclerDownY = 0f

    private val rowStates = WeakHashMap<View, RowVisualState>()
    private val selectors = WeakHashMap<ListView, SelectorState>()
    private val unreadAccessorCache = ConcurrentHashMap<Class<*>, RowFieldAccessor>()
    private val unreadFailuresLogged = ConcurrentHashMap.newKeySet<Class<*>>()
    private val flagAccessorCache = ConcurrentHashMap<Class<*>, RowFieldAccessor>()
    private val usernameAccessorCache = ConcurrentHashMap<Class<*>, RowFieldAccessor>()
    private val usernameFailuresLogged = ConcurrentHashMap.newKeySet<Class<*>>()

    private val bindListener = WeConversationListViewApi.IBindViewListener { _, row, conversation, context ->
        val preset = selectedPreset
        context.listView?.let { list ->
            updateListSelector(list, preset)
            if (preset != ConversationListPreset.NO_LAYOUT) {
                observeList(list)
            }
        }
        applyRowVisuals(row, conversation, context, preset)
    }

    override fun onEnable() {
        WeConversationListViewApi.addListener(bindListener)
        installConversationClickCleanup()
        if (HostInfo.versionCode == 3220L) installLiveConversationReturn()
        installRecyclerConversationReturn()
        updateDividerRequest()
    }

    /** 点击监听不依赖单一父类实现。触摸只记录，不吞事件或提前解除按压。 */
    private fun installConversationClickCleanup() {
        val signature = arrayOf(View::class.java, Int::class.javaPrimitiveType!!, Long::class.javaPrimitiveType!!)
        listOf(AdapterView::class.java, AbsListView::class.java).forEach { type ->
            runCatching {
                type.getDeclaredMethod("performItemClick", *signature).hookBefore {
                    val list = thisObject as? ListView ?: return@hookBefore
                    if (!isActive || list !in selectors) return@hookBefore
                    val row = args[0] as? View ?: return@hookBefore
                    rememberClick(list, row)
                }
            }.onFailure { WeLogger.w(TAG, "会话点击态 hook ${type.simpleName} unavailable: ${it.message}") }
        }
        runCatching {
            // 8.0.80 真实列表可能使用自定义点击监听，ViewGroup 分发是独立的记录入口。
            ViewGroup::class.java.getDeclaredMethod("dispatchTouchEvent", MotionEvent::class.java).hookBefore {
                val target = thisObject as? ViewGroup ?: return@hookBefore
                if (!isActive) return@hookBefore
                val event = args[0] as? MotionEvent ?: return@hookBefore
                if (target in recyclerWatches) {
                    trackRecyclerTouch(target, event)
                    return@hookBefore
                }
                val list = target as? ListView ?: return@hookBefore
                if (list !in selectors) return@hookBefore
                fun rowAt(): View? {
                    val position = list.pointToPosition(event.x.toInt(), event.y.toInt())
                    return if (position == AdapterView.INVALID_POSITION) null else list.getChildAt(position - list.firstVisiblePosition)
                }
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        clearClick()
                        clearInteraction()
                        downList = WeakReference(list)
                        downRow = rowAt()?.let { WeakReference(it) }
                        interactionRow = downRow
                        interactionKey = downRow?.get()?.let { rowStates[it]?.conversationKey }
                        downX = event.x; downY = event.y
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val slop = ViewConfiguration.get(list.context).scaledTouchSlop
                        if (kotlin.math.abs(event.x - downX) > slop || kotlin.math.abs(event.y - downY) > slop) {
                            downRow = null
                            clearInteraction()
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        val row = rowAt()
                        if (downList?.get() === list && row != null && row === downRow?.get() &&
                            event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()) {
                            rememberClick(list, row)
                        }
                        downRow = null; downList = null
                    }
                    MotionEvent.ACTION_CANCEL -> { downRow = null; downList = null }
                    MotionEvent.ACTION_POINTER_DOWN -> { downRow = null; downList = null; clearInteraction() }
                }
            }
        }.onFailure { WeLogger.w(TAG, "会话点击态 touch hook unavailable", it) }
        // 正常点击/长按仍交给微信；纯色写入转为卡片内着色。返回保护优先，阻止旧点击色覆盖。
        View::class.java.getDeclaredMethod("setBackgroundColor", Int::class.javaPrimitiveType!!).hookBefore {
            val row = thisObject as? View ?: return@hookBefore
            if (!isActive || Looper.myLooper() != Looper.getMainLooper()) return@hookBefore
            if (routeRecyclerBackground(row, args[0] as Int, null)) {
                result = null
                return@hookBefore
            }
            if (row.parent !is ListView) return@hookBefore
            if (shouldProtectBackground(row)) {
                result = null
            } else if (routeInteractionColor(row, args[0] as Int)) {
                result = null
            }
        }
        View::class.java.getDeclaredMethod("setBackgroundDrawable", Drawable::class.java).hookBefore {
            val row = thisObject as? View ?: return@hookBefore
            if (!isActive || Looper.myLooper() != Looper.getMainLooper()) return@hookBefore
            val drawable = args[0] as? Drawable
            val color = (drawable as? ColorDrawable)?.color ?: if (drawable == null) Color.TRANSPARENT else null
            if (routeRecyclerBackground(row, color, drawable)) {
                result = null
                return@hookBefore
            }
            if (row.parent !is ListView || color == null) return@hookBefore
            if (shouldProtectBackground(row)) {
                result = null
            } else if (routeInteractionColor(row, color)) {
                result = null
            }
        }
    }

    /** 只观察真实绑定列表的短按、长按及滚动，不吞触摸事件。 */
    private fun trackRecyclerTouch(list: ViewGroup, event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                finishRecyclerInteraction()
                val row = (list.childCount - 1 downTo 0).asSequence().map { list.getChildAt(it) }
                    .firstOrNull { child ->
                        event.x >= child.x && event.x < child.x + child.width &&
                            event.y >= child.y && event.y < child.y + child.height &&
                            rowStates[child]?.isRecycler == true
                    } ?: return
                val state = rowStates[row] ?: return
                val key = state.conversationKey ?: return
                state.moduleBackground?.setReturnSuppressed(false)
                recyclerTouchRow = WeakReference(row)
                recyclerTouchKey = key
                recyclerDownX = event.x
                recyclerDownY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (recyclerTouchRow?.get()?.parent !== list) return
                val slop = ViewConfiguration.get(list.context).scaledTouchSlop
                if (kotlin.math.abs(event.x - recyclerDownX) > slop ||
                    kotlin.math.abs(event.y - recyclerDownY) > slop) finishRecyclerInteraction()
            }
            MotionEvent.ACTION_POINTER_DOWN -> finishRecyclerInteraction()
            // 保留长按菜单打开期间的高亮，宿主清色、返回或下一次触摸负责结束。
        }
    }

    private fun finishRecyclerInteraction() {
        recyclerTouchRow?.get()?.let { row ->
            val state = rowStates[row]
            if (state != null && state.conversationKey == recyclerTouchKey) {
                state.moduleBackground?.setInteractionColor(null)
                state.moduleBackground?.setReturnSuppressed(true)
            }
        }
        recyclerTouchRow = null
        recyclerTouchKey = null
    }

    /** 卡片已绑定时，宿主背景写入只改变卡片内的交互反馈，不再移除卡片本身。
     * 绑定期间和模块主动恢复原生背景时原样放行，避免干扰复用、关闭功能。 */
    private fun routeRecyclerBackground(row: View, color: Int?, drawable: Drawable?): Boolean {
        // 全局 View Hook 首先用已绑定行类型过滤，其他界面不查 rowStates 或配置。
        if (row.javaClass !in recyclerRowClasses) return false
        val state = rowStates[row] ?: return false
        val preset = selectedPreset
        if (!state.isRecycler || state.applyingBackground || !row.isAttachedToWindow ||
            state.backgroundKey?.preset != preset ||
            preset == ConversationListPreset.NO_LAYOUT ||
            WeConversationListViewApi.isRecyclerBindingRow(row)) return false
        val card = state.moduleBackground ?: return false
        if (row.background !== card || drawable === card) return false
        val touched = recyclerTouchRow?.get() === row && recyclerTouchKey != null &&
            recyclerTouchKey == state.conversationKey
        val baselineColor = (state.baselineBackground as? ColorDrawable)?.color
        val reset = color == null || Color.alpha(color) == 0 || color == baselineColor ||
            color == Color.WHITE || color == Color.BLACK
        // 非纯色 Drawable 不猜测颜色，卡片自身 Android pressed/selected 状态仍负责高亮。
        card.setInteractionColor(if (touched && !reset) color else null)
        return true
    }

    private fun clearInteraction() {
        interactionRow?.get()?.let { rowStates[it]?.moduleBackground?.setInteractionColor(null) }
        interactionRow = null
        interactionKey = null
    }

    /** 微信普通行可能直接 setBackgroundColor，而不是使用 stateful 背景。
     * 只处理刚触摸且仍绑定同一会话的美化行；原生设置/还原颜色仍决定反馈时机。 */
    private fun routeInteractionColor(row: View, color: Int): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper() || !isActive ||
            selectedPreset == ConversationListPreset.NO_LAYOUT || protectingReturn) return false
        if (interactionRow?.get() !== row || interactionKey == null) return false
        val list = row.parent as? ListView ?: return false
        if (list !in selectors) return false
        val state = rowStates[row] ?: return false
        if (state.conversationKey != interactionKey) return false
        val card = state.moduleBackground ?: return false
        if (row.background !== card) return false
        val baselineColor = (state.baselineBackground as? ColorDrawable)?.color
        val reset = Color.alpha(color) == 0 || color == baselineColor ||
            color == Color.WHITE || color == Color.BLACK
        card.setInteractionColor(if (reset) null else color)
        return true
    }

    private fun shouldProtectBackground(row: View): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper() || !isActive ||
            selectedPreset == ConversationListPreset.NO_LAYOUT) return false
        if (!protectingReturn) return false
        val list = clickedList?.get() ?: return false
        val key = clickedKey ?: return false
        val state = rowStates[row] ?: return false
        return row.parent === list && state.conversationKey == key && state.moduleBackground != null
    }

    private fun releaseAfter(list: ListView, delay: Long) {
        val generation = ++releaseGeneration
        list.postDelayed({
            if (generation == releaseGeneration && clickedList?.get() === list) {
                if (protectingReturn) cleanClickedRow()
                clearClick()
            }
        }, delay)
    }

    private fun rememberClick(list: ListView, row: View) {
        val state = rowStates[row] ?: return
        val key = state.conversationKey ?: return
        if (clickedList?.get() === list && clickedKey == key) return
        clearClick()
        clickedRow = WeakReference(row)
        clickedList = WeakReference(list)
        clickedKey = key
        // 仅记录目标，不提前清除微信正常按压或长按样式。
        // 若点击未进入会话（例如弹出菜单），及时释放标记而不清理正常反馈。
        releaseAfter(list, 1800L)
    }

    private fun beginReturnProtection() {
        val list = clickedList?.get() ?: return
        if (!isActive || selectedPreset == ConversationListPreset.NO_LAYOUT || clickedKey == null) return
        if (!protectingReturn) {
            protectingReturn = true
            releaseGeneration++
            updateListSelector(list, selectedPreset)
        }
        cleanClickedRow()
    }

    private fun observeList(list: ListView) {
        if (list !in attachListeners) {
            val attach = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { (v as? ListView)?.let(::observeList) }
                override fun onViewDetachedFromWindow(v: View) { (v as? ListView)?.let(::removeWatch) }
            }
            attachListeners[list] = attach
            list.addOnAttachStateChangeListener(attach)
        }
        if (!list.isAttachedToWindow || list in watches) return
        val observed = list.viewTreeObserver
        val listRef = WeakReference(list)
        // 与 FAB 相同的首页可见性探针，但同时监测真实 ListView。
        val probeRef = WeakReference(list.rootView.findViewWhich<View> { it is WxRecyclerView })
        fun shown(target: ListView): Boolean = target.isShown && (probeRef.get()?.isShown ?: true)
        var visible = shown(list)
        val listener = ViewTreeObserver.OnPreDrawListener {
            val target = listRef.get() ?: return@OnPreDrawListener true
            if (!isActive || selectedPreset == ConversationListPreset.NO_LAYOUT) return@OnPreDrawListener true
            val now = shown(target)
            // 微信可能在菜单前后重新设置 selector；仅在实例变化时重新包装。
            val selection = selectors[target]
            if (selection != null && target.selector !== selection.clipped &&
                target.selector !== selection.transparent) updateListSelector(target, selectedPreset)
            if (now != visible) {
                visible = now
                if (clickedList?.get() === target) {
                    if (!now) beginReturnProtection()
                    else {
                        beginReturnProtection()
                        releaseAfter(target, 1800L)
                    }
                }
            }
            true
        }
        observed.addOnPreDrawListener(listener)
        watches[list] = ListWatch(observed, listener)
    }

    private fun removeWatch(list: ListView) {
        watches.remove(list)?.let { watch ->
            if (watch.observer.isAlive) watch.observer.removeOnPreDrawListener(watch.listener)
        }
    }

    private fun clearClick() {
        val list = clickedList?.get()
        releaseGeneration++
        protectingReturn = false
        clickedRow = null; clickedList = null; clickedKey = null
        // 返回结束或新触摸开始时恢复原生选择层，不能影响下一次点击或长按。
        if (list != null) updateListSelector(list, selectedPreset)
    }

    /** 不改变选中、激活、置顶或未读状态，只结束按压及 Drawable 的退出动画。 */
    private fun clearPressedTree(view: View) {
        if (view.isPressed) view.isPressed = false
        view.jumpDrawablesToCurrentState()
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) clearPressedTree(view.getChildAt(i))
        }
    }

    private fun cleanClickedRow() {
        if (!protectingReturn || !isActive || selectedPreset == ConversationListPreset.NO_LAYOUT) return
        val key = clickedKey
        val list = clickedList?.get()
        if (key == null || list == null) {
            return
        }
        val row = clickedRow?.get()?.takeIf { it.parent === list && rowStates[it]?.conversationKey == key }
            ?: (0 until list.childCount).asSequence().map { list.getChildAt(it) }
                .firstOrNull { rowStates[it]?.conversationKey == key }
        val state = row?.let { rowStates[it] }
        if (row == null || state == null || !row.isAttachedToWindow) return
        if (list.isPressed) list.isPressed = false
        list.jumpDrawablesToCurrentState()
        clearPressedTree(row)
        state.moduleBackground?.setInteractionColor(null)
        val replaced = state.moduleBackground != null && row.background !== state.moduleBackground
        if (replaced) setRowBackground(row, state, state.moduleBackground)
        updateListSelector(list, selectedPreset)
    }

    private fun installLiveConversationReturn() {
        // 8.0.80 的两种返回共用 closeChatting；不再强行删除微信的返回预览层。
        val (activityField, settle, close) = runCatching {
            val controller = HostInfo.application.classLoader.loadClass("com.tencent.mm.ui.NewChattingTabUI")
            val activityField = controller.getDeclaredField("a").apply { isAccessible = true }
            val boolean = Boolean::class.javaPrimitiveType!!
            Triple(activityField, controller.getDeclaredMethod("a", boolean, Int::class.javaPrimitiveType!!),
                controller.getDeclaredMethod("g", boolean))
        }.getOrElse {
            WeLogger.w(TAG, "会话返回点击态入口不可用", it)
            return
        }
        settle.hookBefore {
            if (args[0] == true) beginReturnProtection()
        }
        close.hookBefore { beginReturnProtection() }
        close.hookAfter {
            if (result == false) return@hookAfter
            beginReturnProtection()
            clickedList?.get()?.let { releaseAfter(it, 700L) }
            val activity = activityField.get(thisObject) as? Activity ?: return@hookAfter
            if (activity.javaClass.name != LAUNCHER_CLASS) return@hookAfter
            val decor = activity.window.decorView
            if (!decor.isAttachedToWindow) return@hookAfter
            val generation = releaseGeneration
            decor.doOnPreDraw {
                if (generation == releaseGeneration) cleanClickedRow()
            }
        }
    }

    /** RecyclerView 不经过 ListView 的点击保护。只在实际返回/重新显示时修复已绑定的卡片。 */
    private fun installRecyclerConversationReturn() {
        val launcher = runCatching { HostInfo.application.classLoader.loadClass(LAUNCHER_CLASS) }.getOrElse {
            WeLogger.w(TAG, "RecyclerView 返回入口不可用", it)
            return
        }
        listOf(
            "closeChatting" to arrayOf(Boolean::class.javaPrimitiveType!!),
            "onResume" to emptyArray<Class<*>>(),
        ).forEach { (name, types) ->
            val method = runCatching { launcher.getDeclaredMethod(name, *types) }.getOrElse {
                WeLogger.w(TAG, "RecyclerView 返回入口 $name unavailable", it)
                return@forEach
            }
            method.hookBefore {
                if (isActive && recyclerWatches.isNotEmpty()) finishRecyclerInteraction()
            }
            method.hookAfter {
                if (!isActive || recyclerWatches.isEmpty() || result == false) return@hookAfter
                val activity = thisObject as? Activity ?: return@hookAfter
                val decor = activity.window.decorView
                if (!decor.isAttachedToWindow) return@hookAfter
                // 等待宿主完成本帧布局/背景更新，不要求 adapter 重新绑定，也不清除按压状态。
                decor.doOnPreDraw {
                    if (!isActive) return@doOnPreDraw
                    val lists = recyclerWatches.keys.toList().filter { it.rootView === decor }
                    lists.forEach(::repairRecyclerRows)
                }
            }
        }
    }

    private fun observeRecyclerList(list: ViewGroup) {
        if (list !in recyclerAttachListeners) {
            val listener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    val target = v as? ViewGroup ?: return
                    observeRecyclerList(target)
                    repairRecyclerRows(target)
                }
                override fun onViewDetachedFromWindow(v: View) {
                    (v as? ViewGroup)?.let(::removeRecyclerWatch)
                }
            }
            recyclerAttachListeners[list] = listener
            list.addOnAttachStateChangeListener(listener)
        }
        if (!list.isAttachedToWindow || list in recyclerWatches) return
        val observer = list.viewTreeObserver
        val listRef = WeakReference(list)
        var wasShown = list.isShown
        val listener = ViewTreeObserver.OnPreDrawListener {
            val target = listRef.get() ?: return@OnPreDrawListener true
            // 日常滚动只检查可见性；仅从不可见恢复时遍历少量可见子项。
            val shown = target.isShown
            if (!shown && wasShown && recyclerTouchRow?.get()?.parent === target) finishRecyclerInteraction()
            if (shown && !wasShown) repairRecyclerRows(target)
            wasShown = shown
            true
        }
        observer.addOnPreDrawListener(listener)
        recyclerWatches[list] = ListWatch(observer, listener)
    }

    private fun removeRecyclerWatch(list: ViewGroup) {
        recyclerWatches.remove(list)?.let { watch ->
            if (watch.observer.isAlive) watch.observer.removeOnPreDrawListener(watch.listener)
        }
    }

    private fun repairRecyclerRows(list: ViewGroup) {
        val preset = selectedPreset
        if (!isActive || preset == ConversationListPreset.NO_LAYOUT || !list.isShown) return
        for (index in 0 until list.childCount) {
            val row = list.getChildAt(index)
            val state = rowStates[row] ?: continue
            if (!state.isRecycler || state.backgroundKey?.preset != preset) continue
            val card = state.moduleBackground ?: continue
            // 仅恢复被宿主替换的底图；不改会话选中态、原生长按反馈或未读状态。
            if (row.background === card) continue
            setRowBackground(row, state, card)
        }
    }

    override fun onDisable() {
        WeConversationListViewApi.removeListener(bindListener)
        downRow = null; downList = null
        runOnUiThread {
            if (isActive) return@runOnUiThread
            clearClick()
            clearInteraction()
            finishRecyclerInteraction()
            watches.keys.toList().forEach(::removeWatch)
            attachListeners.forEach { (list, listener) -> list.removeOnAttachStateChangeListener(listener) }
            attachListeners.clear()
            recyclerWatches.keys.toList().forEach(::removeRecyclerWatch)
            recyclerAttachListeners.forEach { (list, listener) -> list.removeOnAttachStateChangeListener(listener) }
            recyclerAttachListeners.clear()
            recyclerRowClasses.clear()
            rowStates.forEach(::restoreRowBaseline)
            rowStates.clear()
            restoreListSelectors()
            WeConversationListViewApi.removeDividerOwner(this)
        }
        unreadAccessorCache.clear()
        flagAccessorCache.clear()
        usernameAccessorCache.clear()
        unreadFailuresLogged.clear()
        usernameFailuresLogged.clear()
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var preset by remember { mutableStateOf(selectedPreset) }
            var highlightUnread by remember { mutableStateOf(highlightUnreadEnabled) }
            var hideDividers by remember { mutableStateOf(hideDividersEnabled) }

            fun applyChanges(highlight: Boolean, dividers: Boolean) {
                highlightUnreadEnabled = highlight
                hideDividersEnabled = dividers
                if (preset == ConversationListPreset.NO_LAYOUT) restoreListSelectors()
                updateDividerRequest()
            }

            AlertDialogContent(
                title = { Text("美化对话列表") },
                text = {
                    AppearanceSettingsColumn {
                        AppearanceSettingsSection("卡片布局") {
                            val color = MaterialTheme.colorScheme
                            Column(
                                Modifier.fillMaxWidth().selectableGroup(),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                ConversationListPreset.entries.forEach { entry ->
                                    val selected = preset == entry
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                            .then(if (selected) Modifier.background(
                                                color.primaryContainer.copy(alpha = 0.48f),
                                            ) else Modifier)
                                            .selectable(selected, role = Role.RadioButton, onClick = {
                                                if (preset != entry) {
                                                    preset = entry
                                                    if (entry == ConversationListPreset.NO_LAYOUT) highlightUnread = false
                                                    presetName = entry.name
                                                    applyChanges(highlightUnread, hideDividers)
                                                }
                                            })
                                            .heightIn(min = 44.dp).padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(entry.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                        RadioButton(selected = selected, onClick = null)
                                    }
                                }
                            }
                        }
                        AppearanceSettingsSection("列表显示") {
                            if (preset != ConversationListPreset.NO_LAYOUT) {
                                AppearanceSettingsSwitch("突出未读会话", highlightUnread) {
                                    highlightUnread = it
                                    applyChanges(it, hideDividers)
                                }
                            }
                            AppearanceSettingsSwitch("隐藏分隔线", hideDividers) {
                                hideDividers = it
                                applyChanges(highlightUnread, it)
                            }
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text("关闭") }
                },
            )
        }
    }

    private fun updateListSelector(list: ListView, preset: ConversationListPreset) {
        if (preset == ConversationListPreset.NO_LAYOUT) {
            selectors.remove(list)?.let { restoreListSelector(list, it) }
            return
        }
        val previous = selectors[list]
        val shouldSuppress = protectingReturn && clickedList?.get() === list
        val current = list.selector
        if (previous != null && (current === previous.transparent || current === previous.clipped ||
                    current === previous.original)) {
            val next = if (shouldSuppress) previous.transparent else previous.clipped
            if (current !== next) {
                current?.jumpToCurrentState()
                list.selector = next
                if (next === previous.clipped) previous.original?.callback = previous.clipped as? Drawable.Callback
            }
            return
        }
        val padding = Rect()
        current?.getPadding(padding)
        val transparent = InsetDrawable(
            ColorDrawable(Color.TRANSPARENT), padding.left, padding.top, padding.right, padding.bottom,
        )
        val listRef = WeakReference(list)
        // 裁剪真实选择层而不是猜测 mSelectorRect；未美化的行保持原样。
        val clipped = current?.let { original ->
            CardSelectorDrawable(original) { selectorBounds ->
                val target = listRef.get() ?: return@CardSelectorDrawable null
                val row = (0 until target.childCount).asSequence().map { target.getChildAt(it) }
                    .firstOrNull { selectorBounds.centerY() >= it.top && selectorBounds.centerY() < it.bottom }
                    ?: return@CardSelectorDrawable null
                val card = rowStates[row]?.moduleBackground ?: return@CardSelectorDrawable null
                if (row.background !== card) return@CardSelectorDrawable null
                card.selectorClip(row.left, row.top)
            }
        }
        selectors[list] = SelectorState(current, clipped, transparent)
        list.selector = if (shouldSuppress) transparent else clipped
        // AbsListView.setSelector 会清除旧 selector callback，重新接回 wrapper 的转发。
        if (!shouldSuppress && clipped is Drawable.Callback) current?.callback = clipped
    }

    private fun restoreListSelectors() {
        selectors.forEach(::restoreListSelector)
        selectors.clear()
    }

    private fun restoreListSelector(list: ListView, state: SelectorState) {
        if (list.selector === state.transparent || list.selector === state.clipped) list.selector = state.original
    }

    private fun applyRowVisuals(
        row: View,
        conversation: Any,
        context: WeConversationListViewApi.BindContext,
        preset: ConversationListPreset,
    ) {
        if (preset == ConversationListPreset.NO_LAYOUT) {
            rowStates.remove(row)?.let { restoreRowBaseline(row, it) }
            WeConversationListViewApi.setRowDividerHidden(this, row, false)
            return
        }

        val pinned = isPinnedConversation(conversation)
        val grouped = preset == ConversationListPreset.PINNED_GROUPED_CARD
        val previousPinned = if (grouped) context.previousConversation?.let(::isPinnedConversation) else null
        val nextPinned = if (grouped) context.nextConversation?.let(::isPinnedConversation) else null
        val groupPosition = if (grouped) groupPosition(pinned, previousPinned, nextPinned) else GroupPosition.SINGLE
        WeConversationListViewApi.setRowDividerHidden(
            owner = this,
            row = row,
            hidden = grouped && pinned && nextPinned == false,
        )

        val backgroundKey = RowBackgroundKey(
            preset = preset,
            pinned = pinned,
            unread = highlightUnreadEnabled && isUnread(conversation),
            isDark = row.context.isDarkMode,
            density = row.resources.displayMetrics.density,
            groupPosition = groupPosition,
        )
        val state = rowStates[row]
            ?: RowVisualState(row.background, row.paddingLeft, row.paddingTop, row.paddingRight, row.paddingBottom)
                .also { rowStates[row] = it }
        val firstRecyclerBind = context.isRecycler && !state.isRecycler
        state.isRecycler = context.isRecycler
        if (context.isRecycler) {
            recyclerRowClasses.add(row.javaClass)
            val parent = row.parent as? ViewGroup
            if (parent != null) observeRecyclerList(parent)
            else if (firstRecyclerBind) row.doOnAttach { attached ->
                if (isActive && rowStates[attached]?.isRecycler == true) {
                    (attached.parent as? ViewGroup)?.let(::observeRecyclerList)
                }
            }
        }
        val previousKey = state.conversationKey
        state.conversationKey = runCatching {
            val accessor = usernameAccessorCache.computeIfAbsent(conversation.javaClass, ::findUsernameAccessor)
            (accessor as? RowFieldAccessor.Field)?.get?.invoke(conversation) as? String
        }.getOrNull() ?: conversation
        if (previousKey != state.conversationKey) {
            state.moduleBackground?.setInteractionColor(null)
            state.moduleBackground?.setReturnSuppressed(false)
            if (recyclerTouchRow?.get() === row) {
                recyclerTouchRow = null
                recyclerTouchKey = null
            }
            if (interactionRow?.get() === row) clearInteraction()
        }
        if (state.moduleBackground != null && row.background !== state.moduleBackground) {
            // 短暂的点击纯色不是正常原生底图，避免把高亮保存成基础外观。
            if (row.background !is ColorDrawable || state.baselineBackground == null) {
                state.baselineBackground = row.background
            }
            state.baselinePaddingLeft = row.paddingLeft
            state.baselinePaddingTop = row.paddingTop
            state.baselinePaddingRight = row.paddingRight
            state.baselinePaddingBottom = row.paddingBottom
        }
        val background = state.moduleBackground?.takeIf { state.backgroundKey == backgroundKey }
            ?: buildRowBackground(row.context, backgroundKey).also {
                if (state.isRecycler && previousKey == state.conversationKey &&
                    state.moduleBackground?.isReturnSuppressed == true) it.setReturnSuppressed(true)
                state.backgroundKey = backgroundKey
                state.moduleBackground = it
            }
        // 重绑同一外观时保留当前背景，避免先切回微信底色再切回卡片。
        if (row.background !== background) setRowBackground(row, state, background)
    }

    private fun restoreRowBaseline(row: View, state: RowVisualState) {
        if (state.moduleBackground != null && row.background === state.moduleBackground) {
            setRowBackground(row, state, state.baselineBackground)
        }
    }

    private fun setRowBackground(row: View, state: RowVisualState, background: Drawable?) {
        state.applyingBackground = true
        try {
            row.background = background
            row.setPadding(
                state.baselinePaddingLeft,
                state.baselinePaddingTop,
                state.baselinePaddingRight,
                state.baselinePaddingBottom,
            )
        } finally {
            state.applyingBackground = false
        }
    }

    private fun buildRowBackground(context: Context, key: RowBackgroundKey): ConversationCardDrawable {
        val (preset, pinned, unread, isDark, _, groupPosition) = key
        val fill = when {
            pinned && unread && isDark -> 0xFF303F55.toInt()
            pinned && unread -> 0xFFDCE8F7.toInt()
            pinned && isDark -> 0xFF343538.toInt()
            pinned -> 0xFFE8E9EC.toInt()
            unread && isDark -> 0xFF233345.toInt()
            unread -> 0xFFE7F1FC.toInt()
            isDark -> preset.darkBackgroundColor
            else -> preset.lightBackgroundColor
        }
        val horizontalInset = preset.horizontalInsetDp.dpToPx(context)
        val verticalInset = preset.verticalInsetDp.dpToPx(context)
        val topInset = if (preset == ConversationListPreset.PINNED_GROUPED_CARD &&
            groupPosition in listOf(GroupPosition.MIDDLE, GroupPosition.LAST)) 0 else verticalInset
        val bottomInset = if (preset == ConversationListPreset.PINNED_GROUPED_CARD &&
            groupPosition in listOf(GroupPosition.FIRST, GroupPosition.MIDDLE)) 0 else verticalInset
        return ConversationCardDrawable(
            fill, if (isDark) 0x22FFFFFF else 0x16161D1C,
            if (isDark) 0xFF41454B.toInt() else 0xFFD5D9DE.toInt(),
            Rect(horizontalInset, topInset, horizontalInset, bottomInset),
            cardRadii(context, key), 1.dpToPx(context).coerceAtLeast(1).toFloat(),
        )
    }

    /** 与卡片自身一致的圆角，用来把原生高亮裁进卡片形状。 */
    private fun cardRadii(context: Context, key: RowBackgroundKey): FloatArray {
        val (preset, _, _, _, _, groupPosition) = key
        if (preset == ConversationListPreset.PINNED_GROUPED_CARD) {
            return cornerRadii(context, preset.rowRadiusDp, groupPosition)
        }
        val radius = preset.rowRadiusDp.dpToPx(context).toFloat()
        return floatArrayOf(radius, radius, radius, radius, radius, radius, radius, radius)
    }

    private fun cornerRadii(context: Context, radiusDp: Int, position: GroupPosition): FloatArray {
        val radius = radiusDp.dpToPx(context).toFloat()
        val zero = 0f
        return when (position) {
            GroupPosition.SINGLE -> floatArrayOf(radius, radius, radius, radius, radius, radius, radius, radius)
            GroupPosition.FIRST -> floatArrayOf(radius, radius, radius, radius, zero, zero, zero, zero)
            GroupPosition.MIDDLE -> floatArrayOf(zero, zero, zero, zero, zero, zero, zero, zero)
            GroupPosition.LAST -> floatArrayOf(zero, zero, zero, zero, radius, radius, radius, radius)
        }
    }

    private fun groupPosition(
        pinned: Boolean,
        previousPinned: Boolean?,
        nextPinned: Boolean?,
    ): GroupPosition {
        return when {
            previousPinned != pinned && nextPinned != pinned -> GroupPosition.SINGLE
            previousPinned != pinned -> GroupPosition.FIRST
            nextPinned != pinned -> GroupPosition.LAST
            else -> GroupPosition.MIDDLE
        }
    }

    private fun isPinnedConversation(conversation: Any): Boolean {
        val modelClass = conversation.javaClass
        val flag = runCatching {
            val accessor = flagAccessorCache.computeIfAbsent(modelClass) { findRowAccessor(it, "field_flag") }
            (accessor as? RowFieldAccessor.Field)?.get?.invoke(conversation) as? Number
        }.getOrNull()
        if (flag != null) return flag.toLong() and WeConversationApi.PLACED_TOP_BIT != 0L

        return try {
            val accessor = usernameAccessorCache.computeIfAbsent(modelClass, ::findUsernameAccessor)
            val talker = (accessor as? RowFieldAccessor.Field)?.get?.invoke(conversation) as? String ?: return false
            WeConversationApi.isPinned(talker)
        } catch (error: Exception) {
            logUsernameFailureOnce(modelClass, "could not read field_username", error)
            false
        }
    }

    private fun findRowAccessor(modelClass: Class<*>, fieldName: String): RowFieldAccessor {
        val field = modelClass.reflekt().firstFieldOrNull {
            name = fieldName
            superclass()
        } ?: return RowFieldAccessor.Missing
        @Suppress("UNCHECKED_CAST")
        val accessor = field as ReflectedField<Any>
        return RowFieldAccessor.Field { conversation -> accessor.get(conversation) }
    }

    private fun findUsernameAccessor(modelClass: Class<*>): RowFieldAccessor = try {
        findRowAccessor(modelClass, "field_username").also {
            if (it === RowFieldAccessor.Missing) logUsernameFailureOnce(modelClass, "field_username is absent", null)
        }
    } catch (error: Exception) {
        logUsernameFailureOnce(modelClass, "could not resolve field_username", error)
        RowFieldAccessor.Missing
    }

    private fun logUsernameFailureOnce(modelClass: Class<*>, message: String, error: Exception?) {
        if (!usernameFailuresLogged.add(modelClass)) return
        if (error == null) WeLogger.w(TAG, "$message on ${modelClass.name}")
        else WeLogger.w(TAG, "$message on ${modelClass.name}", error)
    }

    private fun isUnread(conversation: Any): Boolean {
        val modelClass = conversation.javaClass
        val accessor = unreadAccessorCache.computeIfAbsent(modelClass, ::findRowFieldAccessor)
        if (accessor === RowFieldAccessor.Missing) return false
        return try {
            val unreadCount = ((accessor as RowFieldAccessor.Field).get(conversation) as? Number)
                ?.toInt() ?: return false
            unreadCount > 0
        } catch (error: Exception) {
            logUnreadFailureOnce(modelClass, "could not read field_unReadCount", error)
            false
        }
    }

    private fun findRowFieldAccessor(modelClass: Class<*>): RowFieldAccessor = try {
        findRowAccessor(modelClass, "field_unReadCount").also {
            if (it === RowFieldAccessor.Missing) logUnreadFailureOnce(modelClass, "field_unReadCount is absent", null)
        }
    } catch (error: Exception) {
        logUnreadFailureOnce(modelClass, "could not resolve field_unReadCount", error)
        RowFieldAccessor.Missing
    }

    private fun logUnreadFailureOnce(modelClass: Class<*>, message: String, error: Exception?) {
        if (!unreadFailuresLogged.add(modelClass)) return
        if (error == null) WeLogger.w(TAG, "$message on ${modelClass.name}")
        else WeLogger.w(TAG, "$message on ${modelClass.name}", error)
    }

    private fun updateDividerRequest() {
        WeConversationListViewApi.setDividerHidden(owner = this, hidden = isEnabled && hideDividersEnabled)
    }
}

/** 统一绘制卡片、反馈、边框和未读底色；不依赖原生背景是否有 ConstantState。 */
private class ConversationCardDrawable(
    private val fill: Int,
    private val border: Int,
    private val highlightFill: Int,
    private val insets: Rect,
    private val radii: FloatArray,
    private val stroke: Float,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val card = RectF()
    private val outline = Path()
    private var interactionHighlighted = false
    private var returnSuppressed = false
    val isReturnSuppressed: Boolean get() = returnSuppressed
    private var highlighted = false
    private var drawableAlpha = 255

    fun setInteractionColor(color: Int?) {
        // 宿主颜色只用于判断高亮是否存在，不再参与最终颜色计算。
        val active = color != null
        if (interactionHighlighted == active) return
        interactionHighlighted = active
        invalidateSelf()
    }

    fun setReturnSuppressed(suppressed: Boolean) {
        if (returnSuppressed == suppressed) return
        returnSuppressed = suppressed
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        card.set(
            (bounds.left + insets.left).toFloat(), (bounds.top + insets.top).toFloat(),
            (bounds.right - insets.right).toFloat(), (bounds.bottom - insets.bottom).toFloat(),
        )
        outline.reset()
        if (card.isEmpty) return
        outline.addRoundRect(card, radii, Path.Direction.CW)
    }

    override fun isStateful(): Boolean = true

    override fun onStateChange(state: IntArray): Boolean {
        val next = state.any { it == android.R.attr.state_pressed ||
            it == android.R.attr.state_selected || it == android.R.attr.state_activated }
        if (next == highlighted) return false
        highlighted = next
        invalidateSelf()
        return true
    }

    private fun color(value: Int) {
        paint.color = value
        paint.alpha = Color.alpha(value) * drawableAlpha / 255
    }

    override fun draw(canvas: Canvas) {
        if (card.isEmpty) return
        val save = canvas.save()
        canvas.clipPath(outline)
        paint.style = Paint.Style.FILL
        // 四种会话高亮直接使用同一个不透明填充；不与基础底色或宿主颜色混合。
        color(if (isHighlightVisible) highlightFill else fill)
        canvas.drawPath(outline, paint)
        color(border)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke * 2 // 外半边被圆角裁去，留下 1dp 内描边。
        canvas.drawPath(outline, paint)
        paint.style = Paint.Style.FILL
        canvas.restoreToCount(save)
    }

    private val isHighlightVisible: Boolean
        get() = !returnSuppressed && (highlighted || interactionHighlighted)

    /** 行已经高亮时不再叠加 selector；只在原生 selector 独立反馈时保留其状态及透明度。 */
    fun selectorClip(x: Int, y: Int): CardSelectorClip {
        val interior = RectF(card).apply { inset(stroke, stroke); offset(x.toFloat(), y.toFloat()) }
        val path = Path()
        if (!interior.isEmpty) {
            path.addRoundRect(interior, FloatArray(8) { (radii[it] - stroke).coerceAtLeast(0f) }, Path.Direction.CW)
        }
        return CardSelectorClip(path, highlightFill, isHighlightVisible)
    }

    override fun setAlpha(alpha: Int) { drawableAlpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

private data class CardSelectorClip(
    val interior: Path,
    val color: Int,
    val alreadyHighlighted: Boolean,
)

/** 保留原生 selector 的状态、padding 和动画；仅美化行的回退选择层统一颜色。 */
private class CardSelectorDrawable(
    original: Drawable,
    private val clipForBounds: (Rect) -> CardSelectorClip?,
) : DrawableWrapper(original) {
    private val tintPaint = Paint()
    private var lastTint: Int? = null

    override fun draw(canvas: Canvas) {
        val clip = clipForBounds(bounds)
        if (clip == null) {
            super.draw(canvas)
            return
        }
        // 行自己的不透明填充已经画出高亮，禁止原生选择层再次压暗它。
        if (clip.alreadyHighlighted) return
        if (lastTint != clip.color) {
            lastTint = clip.color
            tintPaint.colorFilter = PorterDuffColorFilter(clip.color, PorterDuff.Mode.SRC_IN)
        }
        val save = canvas.save()
        canvas.clipPath(clip.interior)
        // 在独立图层统一 selector 的色调，保留原生透明度及出现/消失时机，
        // 不修改宿主 Drawable，关闭美化时可以原样还原。
        val layer = canvas.saveLayer(RectF(bounds), tintPaint)
        super.draw(canvas)
        canvas.restoreToCount(layer)
        canvas.restoreToCount(save)
    }
}
