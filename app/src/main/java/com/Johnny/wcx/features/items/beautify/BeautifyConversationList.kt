package com.Johnny.wcx.features.items.beautify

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
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.widget.AbsListView
import android.os.Looper
import com.Johnny.wcx.ui.utils.findViewWhich
import com.tencent.mm.view.recyclerview.WxRecyclerView
import androidx.core.view.doOnPreDraw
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
import com.Johnny.wcx.features.api.core.WeConversationApi
import com.Johnny.wcx.features.api.ui.WeConversationListViewApi
import com.Johnny.wcx.features.core.ClickableFeature
import com.Johnny.wcx.features.core.Feature

import com.Johnny.wcx.preferences.WePrefs.Companion.prefOption
import com.Johnny.wcx.ui.content.AlertDialogContent
import com.Johnny.wcx.ui.content.AppearanceSettingsColumn
import com.Johnny.wcx.ui.content.AppearanceSettingsSection
import com.Johnny.wcx.ui.content.AppearanceSettingsSwitch
import com.Johnny.wcx.ui.content.TextButton
import com.Johnny.wcx.ui.utils.dpToPx
import com.Johnny.wcx.ui.utils.showComposeDialog
import com.Johnny.wcx.utils.HostInfo
import com.Johnny.wcx.utils.WeLogger
import com.Johnny.wcx.utils.android.isDarkMode
import com.Johnny.wcx.utils.android.runOnUiThread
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
    COMFORT_CARD("舒适卡片", 14, 10, 4, 0xFFF7FAF9.toInt(), 0xFF252827.toInt()),
    PINNED_GROUPED_CARD("置顶分组卡片", 14, 10, 4, 0xFFF7FAF9.toInt(), 0xFF252827.toInt()),
    COMPACT_ROUNDED("紧凑圆角", 10, 6, 2, 0xFFF9FBFA.toInt(), 0xFF272928.toInt()),
    MINIMAL_LIST("简洁列表", 6, 0, 0, 0xFFFCFCFC.toInt(), 0xFF232323.toInt()),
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
        var moduleBackground: Drawable? = null,
        var backgroundKey: RowBackgroundKey? = null,
        var conversationKey: Any? = null,
        var tintOverride: Boolean = false,
    )

    private sealed interface RowFieldAccessor {
        data class Field(val get: (Any) -> Any?) : RowFieldAccessor
        data object Missing : RowFieldAccessor
    }

    private data class SelectorState(val original: Drawable?, val transparent: Drawable)

    private var clickedRow: WeakReference<View>? = null
    private var clickedList: WeakReference<ListView>? = null
    private var clickedKey: Any? = null
    private var releaseGeneration = 0L
    private var protectingReturn = false
    private var blockedBackgrounds = 0
    private val nativeBackgroundLogged = ConcurrentHashMap.newKeySet<String>()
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

    private val rowStates = WeakHashMap<View, RowVisualState>()
    private val selectors = WeakHashMap<ListView, SelectorState>()
    private val unreadAccessorCache = ConcurrentHashMap<Class<*>, RowFieldAccessor>()
    private val unreadFailuresLogged = ConcurrentHashMap.newKeySet<Class<*>>()
    private val flagAccessorCache = ConcurrentHashMap<Class<*>, RowFieldAccessor>()
    private val usernameAccessorCache = ConcurrentHashMap<Class<*>, RowFieldAccessor>()
    private val usernameFailuresLogged = ConcurrentHashMap.newKeySet<Class<*>>()

    private val bindListener = WeConversationListViewApi.IBindViewListener { param, row, conversation, context ->
        val preset = selectedPreset
        (param.args[2] as? ListView)?.let { list ->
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
                val list = thisObject as? ListView ?: return@hookBefore
                if (!isActive || list !in selectors) return@hookBefore
                val event = args[0] as? MotionEvent ?: return@hookBefore
                fun rowAt(): View? {
                    val position = list.pointToPosition(event.x.toInt(), event.y.toInt())
                    return if (position == AdapterView.INVALID_POSITION) null else list.getChildAt(position - list.firstVisiblePosition)
                }
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        clearClick()
                        downList = WeakReference(list)
                        downRow = rowAt()?.let { WeakReference(it) }
                        downX = event.x; downY = event.y
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val slop = ViewConfiguration.get(list.context).scaledTouchSlop
                        if (kotlin.math.abs(event.x - downX) > slop || kotlin.math.abs(event.y - downY) > slop) downRow = null
                    }
                    MotionEvent.ACTION_UP -> {
                        val row = rowAt()
                        if (downList?.get() === list && row != null && row === downRow?.get() &&
                            event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()) {
                            rememberClick(list, row)
                        }
                        downRow?.get()?.let { touched -> touched.post { restoreStatefulBackground(touched) } }
                        downRow = null; downList = null
                    }
                    MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                        downRow?.get()?.let { touched -> touched.post { restoreStatefulBackground(touched) } }
                        downRow = null; downList = null
                    }
                }
            }
        }.onFailure { WeLogger.w(TAG, "会话点击态 touch hook unavailable", it) }
        // 正常点击/长按仍交给微信。仅在已进入会话、即将返回时阻止旧点击色覆盖卡片。
        View::class.java.getDeclaredMethod("setBackgroundColor", Int::class.javaPrimitiveType!!).hookBefore {
            val row = thisObject as? View ?: return@hookBefore
            if (shouldProtectBackground(row)) {
                logBlockedBackground()
                result = null
                return@hookBefore
            }
            val tint = GradientDrawable().apply { setColor(args[0] as Int) }
            if (applyNativeBackground(row, tint)) result = null
        }
        View::class.java.getDeclaredMethod("setBackgroundDrawable", Drawable::class.java).hookBefore {
            val row = thisObject as? View ?: return@hookBefore
            if (shouldProtectBackground(row)) {
                if (args[0] is ColorDrawable) {
                    logBlockedBackground()
                    result = null
                }
                return@hookBefore
            }
            val incoming = args[0] as? Drawable
            if (applyNativeBackground(row, incoming)) result = null
        }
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

    private fun logBlockedBackground() {
        // 暂留一次命中统计，便于最终真机验证；不再采集调用栈或逐帧刷屏。
        blockedBackgrounds++
    }

    /**
     * 普通行、未读行按下时微信不走状态型底图（置顶行走，所以那边看着是对的），而是直接给视图换一块
     * 底色，方形铺满整行，卡片圆角和描边就被盖掉。这里把这块底色按卡片重排：卡片垫底，底色裁进
     * 卡片形状叠上去，用的仍是微信自己的颜色，不另画高亮。
     */
    private fun applyNativeBackground(view: View, incoming: Drawable?): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper() || !isActive) return false
        if (selectedPreset == ConversationListPreset.NO_LAYOUT) return false
        if (incoming is CardClipDrawable || incoming is LeftAccentBar) return false
        val row = trackedRowFor(view) ?: return false
        val state = rowStates[row] ?: return false
        val key = state.backgroundKey ?: return false
        // 模块自己塞的背景、以及关闭美化时要还原的原生底图，都不重新包一层。
        if (incoming === state.moduleBackground || incoming === state.baselineBackground) return false
        // incoming 为空说明微信在收掉按压色，直接还原成卡片，别把行留成空白或留着灰。
        val layered: Drawable = if (incoming == null) {
            buildRowBackground(row.context, key)
        } else {
            val tint = runCatching {
                incoming.constantState?.newDrawable(row.resources, row.context.theme)?.mutate()
            }.getOrNull() ?: incoming
            LayerDrawable(
                arrayOf(
                    buildRowBackground(row.context, key),
                    CardClipDrawable(tint, cardRadii(row.context, key)) { view.drawableState },
                ),
            )
        }
        state.moduleBackground = layered
        state.backgroundKey = key
        state.tintOverride = true
        setRowBackground(row, state, layered)
        if (incoming != null) logNativeBackgroundOnce(view, row, incoming)
        return true
    }

    /**
     * 微信按下时塞的那块底色不会自己撤，松手后要靠状态型背景重新走一遍：被选中的行继续由原生
     * 状态底图着色，没被选中的直接回到卡片。否则点进会话再返回，这一行会一直亮着。
     */
    private fun restoreStatefulBackground(row: View) {
        if (!isActive || selectedPreset == ConversationListPreset.NO_LAYOUT) return
        val state = rowStates[row] ?: return
        if (!state.tintOverride) return
        val key = state.backgroundKey ?: return
        state.tintOverride = false
        val restored = withNativePressedBackground(row, state, key)
        state.moduleBackground = restored
        setRowBackground(row, state, restored)
    }

    /** 从触点视图往上最多找三层，定位已美化的会话行。 */
    private fun trackedRowFor(view: View): View? {
        var current: View? = view
        var depth = 0
        while (current != null && depth <= 3) {
            if (current in rowStates && current.parent is ListView) return current
            current = current.parent as? View
            depth++
        }
        return null
    }

    private fun logNativeBackgroundOnce(view: View, row: View, incoming: Drawable) {
        val tag = "${view.javaClass.simpleName}/${incoming.javaClass.simpleName}"
        if (!nativeBackgroundLogged.add(tag)) return
        WeLogger.i(
            TAG,
            if (view === row) {
                "按压底色落在行上：$tag"
            } else {
                "按压底色落在子视图上：$tag（已改到行上着色）"
            },
        )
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
        blockedBackgrounds = 0
        protectingReturn = false
        clickedRow = null; clickedList = null; clickedKey = null
        // 返回结束或新触摸开始时恢复原生选择层，不能影响下一次点击或长按。
        if (list != null) selectors[list]?.let { restoreListSelector(list, it) }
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

    override fun onDisable() {
        WeConversationListViewApi.removeListener(bindListener)
        downRow = null; downList = null
        runOnUiThread {
            if (isActive) return@runOnUiThread
            clearClick()
            watches.keys.toList().forEach(::removeWatch)
            attachListeners.forEach { (list, listener) -> list.removeOnAttachStateChangeListener(listener) }
            attachListeners.clear()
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
        showComposeDialog(context) {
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
        if (previous != null && (current === previous.transparent || current === previous.original)) {
            if (shouldSuppress && current !== previous.transparent) {
                previous.original?.jumpToCurrentState()
                list.selector = previous.transparent
            } else if (!shouldSuppress) restoreListSelector(list, previous)
            return
        }
        // 原生选择层常驻，仅在这一条会话的返回保护窗口暂时透明。
        val padding = Rect()
        current?.getPadding(padding)
        val transparent = InsetDrawable(
            ColorDrawable(Color.TRANSPARENT), padding.left, padding.top, padding.right, padding.bottom,
        )
        selectors[list] = SelectorState(current, transparent)
        if (shouldSuppress) {
            current?.jumpToCurrentState()
            list.selector = transparent
        }
    }

    private fun restoreListSelectors() {
        selectors.forEach(::restoreListSelector)
        selectors.clear()
    }

    private fun restoreListSelector(list: ListView, state: SelectorState) {
        if (list.selector === state.transparent) list.selector = state.original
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
        state.conversationKey = runCatching {
            val accessor = usernameAccessorCache.computeIfAbsent(conversation.javaClass, ::findUsernameAccessor)
            (accessor as? RowFieldAccessor.Field)?.get?.invoke(conversation) as? String
        }.getOrNull() ?: conversation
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
            ?: withNativePressedBackground(row, state, backgroundKey).also {
                state.backgroundKey = backgroundKey
                state.moduleBackground = it
            }
        // 重绑同一外观时保留当前背景，避免先切回微信底色再切回卡片。
        if (row.background !== background) setRowBackground(row, state, background)
    }

    private fun withNativePressedBackground(row: View, state: RowVisualState, key: RowBackgroundKey): Drawable {
        state.tintOverride = false
        fun cardCopy() = buildRowBackground(row.context, key)
        val card = cardCopy()
        // 不改变微信选择器的层级；卡片不透明时，正常按压和菜单选中都交给原生行的状态型背景。
        val baseline = state.baselineBackground?.takeIf { it.isStateful } ?: return card
        fun nativeCopy() = runCatching {
            baseline.constantState?.newDrawable(row.resources, row.context.theme)?.mutate()
        }.getOrNull()
        // 原生状态底图是铺满整行的，直接叠在卡片上会把圆角、内缩整个盖掉，长按就退回一条灰带。
        // 高亮仍然用微信自己那张状态底图，只把它裁进卡片形状里再叠上去。
        val radii = cardRadii(row.context, key)
        fun overlay() = nativeCopy()?.let { CardClipDrawable(it, radii) { row.drawableState } }
        val pressed = overlay()?.let { LayerDrawable(arrayOf(cardCopy(), it)) } ?: return card
        return StateListDrawable().apply {
            // 菜单弹出后按下态已撤掉，微信靠行的 selected 维持这一行高亮。
            overlay()?.let { addState(intArrayOf(android.R.attr.state_activated), LayerDrawable(arrayOf(cardCopy(), it))) }
            overlay()?.let { addState(intArrayOf(android.R.attr.state_selected), LayerDrawable(arrayOf(cardCopy(), it))) }
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), card)
        }
    }

    private fun restoreRowBaseline(row: View, state: RowVisualState) {
        if (state.moduleBackground != null && row.background === state.moduleBackground) {
            setRowBackground(row, state, state.baselineBackground)
        }
    }

    private fun setRowBackground(row: View, state: RowVisualState, background: Drawable?) {
        row.background = background
        row.setPadding(
            state.baselinePaddingLeft,
            state.baselinePaddingTop,
            state.baselinePaddingRight,
            state.baselinePaddingBottom,
        )
    }

    private fun buildRowBackground(context: Context, key: RowBackgroundKey): Drawable {
        val (preset, pinned, unread, isDark, _, groupPosition) = key
        val card = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            if (preset == ConversationListPreset.PINNED_GROUPED_CARD) {
                setCornerRadii(cornerRadii(context, preset.rowRadiusDp, groupPosition))
            } else {
                cornerRadius = preset.rowRadiusDp.dpToPx(context).toFloat()
            }
            setColor(
                when {
                    pinned && unread && isDark -> 0xFF2E3A48.toInt()
                    pinned && unread -> 0xFFDCE9F8.toInt()
                    pinned && isDark -> 0xFF303A47.toInt()
                    pinned -> 0xFFE8EDF4.toInt()
                    unread && isDark -> 0xFF28323E.toInt()
                    unread -> 0xFFE8F1FC.toInt()
                    isDark -> preset.darkBackgroundColor
                    else -> preset.lightBackgroundColor
                },
            )
            setStroke(1.dpToPx(context).coerceAtLeast(1), if (isDark) 0x22FFFFFF else 0x16161D1C)
        }
        val horizontalInset = preset.horizontalInsetDp.dpToPx(context)
        val verticalInset = preset.verticalInsetDp.dpToPx(context)
        val topInset = if (preset == ConversationListPreset.PINNED_GROUPED_CARD) {
            when (groupPosition) {
                GroupPosition.SINGLE, GroupPosition.FIRST -> verticalInset
                GroupPosition.MIDDLE, GroupPosition.LAST -> 0
            }
        } else {
            verticalInset
        }
        val bottomInset = if (preset == ConversationListPreset.PINNED_GROUPED_CARD) {
            when (groupPosition) {
                GroupPosition.SINGLE, GroupPosition.LAST -> verticalInset
                GroupPosition.FIRST, GroupPosition.MIDDLE -> 0
            }
        } else {
            verticalInset
        }
        // 未读行再加一条左侧强调条：只靠底色深浅，不跟置顶行并排时几乎看不出来。
        val content: Drawable = if (unread) {
            val bar = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 2.dpToPx(context).toFloat()
                setColor(if (isDark) 0xFF5B9BFF.toInt() else 0xFF3B82F6.toInt())
            }
            LayerDrawable(
                arrayOf(
                    card,
                    LeftAccentBar(bar, 5.dpToPx(context), 3.dpToPx(context), 12.dpToPx(context)),
                ),
            )
        } else {
            card
        }
        return InsetDrawable(content, horizontalInset, topInset, horizontalInset, bottomInset)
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

/** 未读行左侧的强调条：宽度固定，跟着卡片上下留白，不参与状态变化。 */
private class LeftAccentBar(
    private val bar: Drawable,
    private val leftPx: Int,
    private val widthPx: Int,
    private val verticalPx: Int,
) : Drawable() {
    override fun draw(canvas: Canvas) = bar.draw(canvas)

    override fun setAlpha(alpha: Int) {
        bar.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        bar.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun onBoundsChange(bounds: Rect) {
        bar.bounds = Rect(
            bounds.left + leftPx,
            bounds.top + verticalPx,
            bounds.left + leftPx + widthPx,
            bounds.bottom - verticalPx,
        )
    }
}

/** 把原生状态底图裁进卡片的圆角矩形里，外圈不再被整行刷灰。 */
private class CardClipDrawable(
    private val child: Drawable,
    private val radii: FloatArray,
    private val stateProvider: () -> IntArray,
) : Drawable() {
    private val path = Path()
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        // 拷贝出来的原生底图不跟着视图走，得把行当前的状态喂给它，否则画出来的永远是常态那一支。
        runCatching { child.state = stateProvider() }
        rect.set(bounds)
        path.reset()
        path.addRoundRect(rect, radii, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(path)
        child.draw(canvas)
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) {
        child.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        child.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun isStateful(): Boolean = true

    override fun onBoundsChange(bounds: Rect) {
        child.bounds = bounds
    }
}
