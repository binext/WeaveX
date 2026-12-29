package com.binext.weavex.features.items.chat

import android.os.SystemClock
import android.os.Bundle
import android.database.Cursor
import com.binext.weavex.utils.HostInfo
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.tencent.mm.pluginsdk.ui.chat.ChatFooter
import com.tencent.mm.pluginsdk.ui.chat.ChattingContent
import com.tencent.mm.pluginsdk.ui.chat.ChattingScrollLayout
import com.tencent.mm.pluginsdk.ui.tools.ChattingRecyclerView
import com.tencent.mm.ui.chatting.view.MMChattingListView
import com.tencent.mm.ui.widget.imageview.WeImageView
import dev.ujhhgtg.reflekt.reflekt
import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.dexkit.dsl.data
import com.binext.weavex.dexkit.dsl.dexClass
import com.binext.weavex.dexkit.dsl.dexMethod
import com.binext.weavex.features.api.core.WeServiceApi
import com.binext.weavex.features.core.Feature

import com.binext.weavex.features.core.SwitchFeature
import com.binext.weavex.ui.utils.findViewWhich
import com.binext.weavex.utils.WeLogger
import java.util.WeakHashMap

@Feature(
    name = "快捷回底",
    categories = ["聊天"],
    description = "聊天界面离最新消息超过一定距离时, 复用右下角「x条新消息」气泡显示「回到最新」, 点击一键回到最新消息"
)
object QuickBackToBottom : SwitchFeature(), IResolveDex {

    private const val TAG = "QuickBackToBottom"

    /** 距最新消息超过该值 (dp) 时显示气泡, 小于等于该值时隐藏。 */
    private const val TRIGGER_DISTANCE_DP = 240

    /** 微信原生「x条新消息」气泡的底边距 (H0 在 i16=5 状态写入 R.dimen.dd)。 */
    private const val BUBBLE_BOTTOM_MARGIN_DP = 44

    /**
     * 气泡图标是双上箭头, 微信显示「x条新消息」时 rotation=0 (gd.java:321);
     * 「回到最新」语义是向下, 与微信同图标的「回到引用位置」气泡 (XML rotation=180) 一致。
     */
    private const val BUBBLE_ICON_ROTATION = 180f

    private const val BUBBLE_TEXT = "回到最新"
    private const val INSTANT_AGGREGATE_POSITION = "com.binext.weavex.INSTANT_AGGREGATE_POSITION"
    private val aggregatePositionScope = ThreadLocal<Boolean>()

    /** 点击后的原生加载链路完成窗口, 期间抑制「以下为新消息」分隔条。 */
    // TODO: rewrite this ai slop
    private const val SUPPRESS_HISTORY_MSG_TIP_WINDOW_MS = 5_000L

    /** 每个 footer 对应的消息列表 RecyclerView, 避免每帧做整树 DFS。 */
    private val chatListRecyclers = WeakHashMap<View, ChattingRecyclerView>()

    /** 每个 footer 对应的「x条新消息」气泡, 避免每帧做整树 DFS。 */
    private val newMessageBubbles = WeakHashMap<View, View>()

    /** 已注册的 pre-draw 监听, 重进会话时先摘掉旧的再挂新的, 避免监听失效。 */
    private val preDrawListeners = WeakHashMap<View, ViewTreeObserver.OnPreDrawListener>()

    private class BubbleMargin(var native: Int, var applied: Int)
    private val bubbleMargins = WeakHashMap<View, BubbleMargin>()

    /** 已经报过"找不到列表/气泡"警告的 footer, 避免反复刷日志。 */
    private val lookupWarned = WeakHashMap<View, Boolean>()

    /** 每个会话的 HistoryMsgTongueComponent 实例, key 是它的气泡 View。 */
    private val components = WeakHashMap<View, Any>()

    /** 每个会话的 ChattingContext 实例, key 是它的气泡 View。 */
    private val contexts = WeakHashMap<View, Any>()

    // View 上这三个方法是 protected，桩类外部访问不到，只能反射（见 distanceToBottom）。
    private val scrollRangeMethod: java.lang.reflect.Method by lazy {
        View::class.java.getDeclaredMethod("computeVerticalScrollRange").apply { isAccessible = true }
    }
    private val scrollOffsetMethod: java.lang.reflect.Method by lazy {
        View::class.java.getDeclaredMethod("computeVerticalScrollOffset").apply { isAccessible = true }
    }
    private val scrollExtentMethod: java.lang.reflect.Method by lazy {
        View::class.java.getDeclaredMethod("computeVerticalScrollExtent").apply { isAccessible = true }
    }

    /**
     * 我们的点击触发的原生加载链路是否还在进行中: 那条链路会在 presenter 里调
     * adapter.setShowHistoryMsgTipId (V0/U0), 给最新消息前面插"以下为新消息"分隔条,
     * 只对我们自己的点击生效时抑制, 微信原生点击不受影响。
     */
    @Volatile
    private var suppressHistoryMsgTipUntil = 0L

    /** ChattingContext (8.0.65 是 az4.c, 8.0.76 是 fd5.d)。 */
    private val classChattingContext by dexClass {
        matcher {
            usingEqStrings("MicroMsg.ChattingContext", "[notifyDataSetChange]")
        }
    }

    /**
     * HistoryMsgTongueComponent 的初始化方法 (8.0.65 叫 a(), 8.0.76 叫 b()):
     * 在这里把组件实例与它的气泡 View 关联起来, 用稳定日志/追踪字符串锚定。
     */
    private val methodComponentInit by dexMethod {
        searchPackages("com.tencent.mm.ui.chatting.component")
        matcher {
            usingStrings("HistoryMsgTongueComponent", "onChattingInit")
        }
    }

    /**
     * 微信存储的全量消息数: 8.0.65 是 f8.Xa, 8.0.76 是 f9.S7, 共用同一日志字符串
     * ("select msgCount from rconversation")。滚进历史后 adapter 只保留已加载窗口,
     * 只有这个存储计数能给出"最后一条消息"的全量位置; 微信每次加载/更新舌头都会调它。
     */
    private val methodGetMsgCount by dexMethod {
        matcher {
            usingEqStrings("MicroMsg.MsgInfoStorage", "getMsgCount conversationStorage.getMsgCountByUsername count:%d")
        }
    }

    /** ChattingContext.getTalker()。 */
    private val methodChattingContextGetTalker by dexMethod {
        matcher {
            declaredClass(classChattingContext.data.name)
            usingEqStrings("getTalker returns null.")
        }
    }

    /**
     * HistoryMsgTongueComponent.m0/p0 (locationByMsgId) —— 「x条新消息」点击的完整加载链路:
     * provider → loader 按 SCENE=2 重新加载消息尾部 (深历史时最新消息不在当前窗口, 必须靠
     * 它加载), presenter 再滚动到目标。两个版本的日志字符串略有差异, 用 usingStrings 取公共子串。
     */
    private val methodLocationByMsgId by dexMethod(allowFailure = true) {
        searchPackages("com.tencent.mm.ui.chatting.component")
        matcher {
            usingStrings("MicroMsg.ChattingDataAdapterV3", "[locationByMsgId] position:%s mode:%s")
        }
    }

    /** ChattingDataAdapterV3.setShowHistoryMsgTipId (8.0.65 U0 / 8.0.76 V0)。 */
    private val methodSetShowHistoryMsgTipId by dexMethod(allowFailure = true) {
        searchPackages("com.tencent.mm.ui.chatting.adapter")
        matcher {
            usingStrings("[setShowHistoryMsgTipId] pos:%s")
        }
    }

    /**
     * 日志串会随版本往后追加字段，DexKit 是「字符串常量精确匹配」，
     * 多一个字就命中不到，所以按版本逐级回落：
     *   - 8.0.79：`[locationByMsgId] position:%s mode:%s msgId:%s` / `[setShowHistoryMsgTipId] pos:%s msgId:%s`
     *   - 8.0.71~8.0.78：`[locationByMsgId] position:%s mode:%s` / `[setShowHistoryMsgTipId] pos:%s`
     */
    override fun resolveDex(dexKit: org.luckypray.dexkit.DexKitBridge) {
        if (methodLocationByMsgId.isPlaceholder) {
            methodLocationByMsgId.find(dexKit, allowFailure = true) {
                searchPackages("com.tencent.mm.ui.chatting.component")
                matcher {
                    usingStrings("MicroMsg.ChattingDataAdapterV3", "[locationByMsgId] position:%s mode:%s msgId:%s")
                }
            }
        }
        if (methodSetShowHistoryMsgTipId.isPlaceholder) {
            methodSetShowHistoryMsgTipId.find(dexKit, allowFailure = true) {
                searchPackages("com.tencent.mm.ui.chatting.adapter")
                matcher {
                    usingStrings("[setShowHistoryMsgTipId] pos:%s msgId:%s")
                }
            }
            if (methodSetShowHistoryMsgTipId.isPlaceholder) {
                methodSetShowHistoryMsgTipId.find(dexKit, allowFailure = true) {
                    matcher {
                        usingStrings("[setShowHistoryMsgTipId] pos:%s msgId:%s")
                    }
                }
            }
        }
    }

    override fun onEnable() {
        if (HostInfo.versionCode == 3240L) installAggregateInstantPosition()
        methodSetShowHistoryMsgTipId.hookBefore {
            if (SystemClock.elapsedRealtime() < suppressHistoryMsgTipUntil) {
                suppressHistoryMsgTipUntil = 0
                result = null
            }
        }
        methodComponentInit.hookAfter {
            val component = thisObject!!
            val fieldValues = component.reflekt().fields { superclass = true }.map { it.get() }
            val bubble = fieldValues
                .filterIsInstance<View>()
                .firstOrNull { it.isNewMessageBubble() } ?: return@hookAfter
            components[bubble] = component
            contexts[bubble] = fieldValues.firstOrNull {
                classChattingContext.clazz.isInstance(it)
            } ?: return@hookAfter
        }
        ChatFooter::class.reflekt().firstMethod { name = "onAttachedToWindow" }.hookAfter {
            attachToChat(thisObject as ChatFooter)
        }
    }

    /**
     * 汇总通知的 SCENE=2 最终进入 sp5.d.R，再由 ChattingRecyclerView 调用 smoothScroll。
     * 分离查询窗口与最终定位，保留宿主的列表更新、位置换算与气泡状态。
     */
    private fun installAggregateInstantPosition() {
        val loader = ChattingRecyclerView::class.java.classLoader
        val sourceClass = Class.forName("ds5.i", false, loader)
        val totalField = sourceClass.getDeclaredField("b").apply { isAccessible = true }
        val latest = sourceClass.getConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        Class.forName("gs5.l", false, loader).getDeclaredMethod(
            "e", Class.forName("dr5.n", false, loader), Bundle::class.java, Class.forName("dr5.q", false, loader)
        ).hookAfter {
            val bundle = args[1] as? Bundle ?: return@hookAfter
            if (!bundle.getBoolean(INSTANT_AGGREGATE_POSITION, false) || bundle.getInt("SCENE") != 2 ||
                (args[0] as? Enum<*>)?.name != "ACTION_POSITION") return@hookAfter
            val source = result ?: return@hookAfter
            if (!sourceClass.isInstance(source)) return@hookAfter
            // 原生 POSITION 只查 total - position 条。按 ENTER 的最小窗口查询最新批次，
            // 以建源时的计数校正点击后新增或删除消息造成的偏差，apply 仍指向最后一条。
            val total = totalField.getInt(source)
            if (total <= 0) return@hookAfter
            val window = minOf(total, 16)
            result = latest.newInstance(window, total)
            bundle.putInt("MSG_POSITION", total - 1)
            WeLogger.i(TAG, "汇总服务通知回底：原生尾页查询 (window=$window, total=$total)")
        }
        val task = Class.forName("gs5.k", false, loader)
        val argsField = task.getDeclaredField("d").apply { isAccessible = true }
        val taskRun = task.getDeclaredMethod("run")
        val listClass = ChattingRecyclerView::class.java
        val select = listClass.getMethod("setSelectionFromTop", Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType)
        taskRun.hookBefore {
            val bundle = argsField.get(thisObject) as? Bundle
            if (bundle?.getBoolean(INSTANT_AGGREGATE_POSITION, false) == true) {
                aggregatePositionScope.set(true)
            }
        }
        taskRun.hookAfter { aggregatePositionScope.remove() }
        listClass.getDeclaredMethod("smoothScrollToPositionFromTop", Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType).hookBefore {
            if (aggregatePositionScope.get() != true) return@hookBefore
            val list = thisObject as? ChattingRecyclerView ?: return@hookBefore
            if (!list.isAttachedToWindow) return@hookBefore
            // 该位置已由原生 R() 加上消息列表头部数量，直接复用，不重复换算。
            select.invoke(list, args[0], args[1])
            result = null
            WeLogger.i(TAG, "汇总服务通知回底：即时定位 (position=${args[0]})")
        }
    }

    override fun onDisable() {
        // 摘掉 pre-draw 监听; 已写过的气泡文本/可见性按 best-effort 处理, 重启微信即复原
        preDrawListeners.forEach { (footer, listener) ->
            runCatching { footer.viewTreeObserver.removeOnPreDrawListener(listener) }
        }
        preDrawListeners.clear()
        bubbleMargins.keys.toList().forEach { bubble ->
            val lp = bubble.layoutParams as? FrameLayout.LayoutParams ?: return@forEach
            if (applyBottomMargin(bubble, lp, 0)) bubble.requestLayout()
        }
    }

    /**
     * 会话页会复用同一个 footer 实例: 每次 attach 都先摘旧监听再挂新监听, 否则旧 observer
     * 失效后新会话里不会再触发。列表/气泡晚于 footer attach 也没关系, pre-draw 每帧都会
     * 重新查找, 找到后立刻接管。
     */
    private fun attachToChat(footer: ChatFooter) {
        val old = preDrawListeners.remove(footer)
        if (old != null) {
            runCatching { footer.viewTreeObserver.removeOnPreDrawListener(old) }
        }
        val listener = ViewTreeObserver.OnPreDrawListener {
            val bubble = footer.newMessageBubble() ?: return@OnPreDrawListener true
            updateBubble(footer.chatRecycler(), bubble, FloatingChatFooter.bottomOverlayHeight(footer))
            true
        }
        preDrawListeners[footer] = listener
        footer.viewTreeObserver.addOnPreDrawListener(listener)
    }

    /**
     * 每帧对齐气泡状态: 距最新消息超过阈值时显示并接管文字/点击, 否则隐藏。
     * 微信自己改写文本、替换点击监听或改可见性后, 下一帧会被纠正回来。
     */
    private fun updateBubble(recycler: ChattingRecyclerView, bubble: View, bottomOverlay: Int) {
        val remaining = distanceToBottom(recycler)
        val threshold = (TRIGGER_DISTANCE_DP * bubble.resources.displayMetrics.density).toInt()
        if (remaining <= threshold) {
            if (bubble.visibility != View.GONE) bubble.visibility = View.GONE
            return
        }
        if (bubble.visibility != View.VISIBLE) bubble.visibility = View.VISIBLE
        // 微信只在它自己显示气泡时才会把 layout_gravity 从 XML 的 top|right 改成 bottom|end;
        // 我们强制显示时它没走这套逻辑, 气泡会停在屏幕右上角, 这里主动钉回右下角。
        ensureBottomRight(bubble, bottomOverlay)
        val icon = bubble.findViewWhich<WeImageView> { it is WeImageView }!!
        if (icon.rotation != BUBBLE_ICON_ROTATION) icon.rotation = BUBBLE_ICON_ROTATION
        // 每帧都接管点击: 微信 H0/update 随时会重挂 zf/eg 等监听, 只在文本变化时替换会漏掉,
        // 点到旧的 zf (D 为空) 会 NPE, 点到旧的 eg 会用过期位置跳到错误消息。
        bubble.setOnClickListener { scrollToLatest(bubble) }
        val textView = bubble.findViewWhich<TextView> { it is TextView }!!
        if (textView.text.toString() != BUBBLE_TEXT) {
            textView.text = BUBBLE_TEXT
        }
    }

    /** 把气泡定位到右下角, 与微信 H0(i16=5) 的 gravity (BOTTOM|END) 一致。 */
    private fun ensureBottomRight(bubble: View, bottomOverlay: Int) {
        val lp = bubble.layoutParams as? FrameLayout.LayoutParams ?: return
        var changed = false
        if (lp.gravity and Gravity.VERTICAL_GRAVITY_MASK != Gravity.BOTTOM) {
            lp.gravity = Gravity.BOTTOM or Gravity.END
            lp.topMargin = 0
            if (lp.bottomMargin <= 0) {
                lp.bottomMargin = (BUBBLE_BOTTOM_MARGIN_DP * bubble.resources.displayMetrics.density).toInt()
            }
            changed = true
        }
        val marginChanged = applyBottomMargin(bubble, lp, bottomOverlay)
        if (changed || marginChanged) bubble.requestLayout()
    }

    private fun applyBottomMargin(bubble: View, lp: FrameLayout.LayoutParams, overlay: Int): Boolean {
        val previous = bubbleMargins[bubble]
        val native = if (previous != null && lp.bottomMargin == previous.applied) previous.native else lp.bottomMargin
        val target = native + overlay
        if (overlay == 0) {
            bubbleMargins.remove(bubble)
        } else if (previous == null) {
            bubbleMargins[bubble] = BubbleMargin(native, target)
        } else {
            previous.native = native
            previous.applied = target
        }
        if (lp.bottomMargin == target) return false
        lp.bottomMargin = target
        return true
    }

    /**
     * 距最新消息还剩多少像素可滚。
     *
     * 直接调桩上声明的方法，不写 `as? RecyclerView`：模块自带一份 androidx.recyclerview，
     * 与宿主那份未必是同一个类，cast 失败会静默返回 0 —— 气泡就再也不出现。
     * computeVerticalScroll* 在 android.view.View 上是 protected，桩类外部只能反射调；
     * Method.invoke 走的是虚拟分派，宿主 RecyclerView 的 override 照样生效。
     * 读不到只可能是宿主结构变了：打一行 D，按「已贴底」处理（不显示气泡）。
     */
    private fun distanceToBottom(recycler: ChattingRecyclerView): Int = runCatching {
        val view = recycler as View
        val range = scrollRangeMethod.invoke(view) as Int
        val offset = scrollOffsetMethod.invoke(view) as Int
        val extent = scrollExtentMethod.invoke(view) as Int
        (range - offset - extent).coerceAtLeast(0)
    }.getOrElse {
        WeLogger.d(TAG, "读取滚动位置失败（${it.javaClass.simpleName}），气泡按贴底处理")
        0
    }

    /**
     * 完整复用「x条新消息」的点击链路 (m0/p0 → loader SCENE=2)。位置 = 全量消息数 - 1
     * (最后一条消息的全量位置): 深历史时最新消息不在当前 adapter 窗口, 直接按窗口 count
     * 滚动只会停在历史窗口末尾; loader 会按 S7 - position 重新加载消息尾部再滚动。
     * 不能用 Int.MAX_VALUE: S7 - MAX 是负数, SQLite LIMIT 负数 = 不限, 外层再按 ASC
     * 排序, 取到的是最老消息。
     */
    private fun scrollToLatest(bubble: View) {
        val component = components[bubble]
        val context = contexts[bubble]
        if (component == null || context == null) {
            WeLogger.w(TAG, "component/context not captured, click ignored")
            return
        }
        if (HostInfo.versionCode == 3240L && scrollServiceNotificationToLatest(context)) return
        if (methodLocationByMsgId.isPlaceholder || methodGetMsgCount.isPlaceholder) {
            WeLogger.w(TAG, "原生消息定位入口不可用")
            return
        }
        // 独立聊天页未必会预先查询消息总数；点击时直接向原生存储查询当前会话，
        // 不依赖可能尚未捕获、被回收或已经过期的计数缓存。
        runCatching {
            val talker = methodChattingContextGetTalker.method.invoke(context) as? String
            if (talker.isNullOrBlank()) return
            val countMethod = methodGetMsgCount.method
            val storage = WeServiceApi.msgInfoStorage
            if (!countMethod.declaringClass.isInstance(storage)) {
                WeLogger.w(TAG, "消息存储类型不匹配，已跳过回底")
                return
            }
            val totalCount = (countMethod.invoke(storage, talker) as? Number)?.toInt() ?: return
            if (totalCount <= 0) {
                val loaderType = if (HostInfo.versionCode == 3240L) runCatching {
                    context.javaClass.getMethod("h").invoke(context)?.javaClass?.name
                }.getOrNull() else null
                WeLogger.w(TAG, "普通会话消息计数为空，未执行回底 (loader=$loaderType)")
                return
            }
            val target = methodLocationByMsgId.method
            // 复用原生深历史加载链路，不把已加载窗口的最后一条误当成全量末尾。
            suppressHistoryMsgTipUntil = SystemClock.elapsedRealtime() + SUPPRESS_HISTORY_MSG_TIP_WINDOW_MS
            target.invoke(null, component, totalCount - 1)
        }.onFailure {
            suppressHistoryMsgTipUntil = 0L
            WeLogger.w(TAG, "快捷回底原生定位失败", it)
        }
    }

    /**
     * 8.0.81 以实际 presenter 区分汇总通知与单来源通知，不能仅凭 Intent 参数判断。
     * 部分 presenter 使用 SCENE=1 消息 ID 定位，ECS 汇总通知使用 SCENE=2 位置定位。
     */
    private fun scrollServiceNotificationToLatest(context: Any): Boolean {
        val loader = runCatching { context.javaClass.getMethod("h").invoke(context) }.getOrNull()
        val loaderName = loader?.javaClass?.name
        val talker = runCatching {
            methodChattingContextGetTalker.method.invoke(context) as? String
        }.getOrNull()
        if (loaderName == "gs5.l" && loader != null) {
            // BrandEcsTmpl 汇总服务通知：独立的原生计数与位置定位，不读普通会话的消息表。
            runCatching {
                val classLoader = loader.javaClass.classLoader
                val serviceType = Class.forName("hx.j", false, classLoader)
                val provider = Class.forName("dn5.n0", false, classLoader)
                    .getMethod("c", Class::class.java).invoke(null, serviceType)
                val count = (Class.forName("fx.u0", false, classLoader)
                    .getMethod("Yj").invoke(provider) as Number).toInt()
                if (count <= 0) {
                    WeLogger.w(TAG, "汇总服务通知回底：原生消息计数为空 (loader=$loaderName)")
                    return true
                }
                val actionClass = Class.forName("dr5.n", false, classLoader)
                val action = actionClass.enumConstants?.firstOrNull { (it as Enum<*>).name == "ACTION_POSITION" }
                    ?: error("原生通知定位动作不可用")
                val args = Bundle().apply {
                    putInt("SCENE", 2)
                    putInt("MSG_POSITION", count - 1)
                    putBoolean(INSTANT_AGGREGATE_POSITION, true)
                    putBoolean("IS_SMOOTH_SCROLL", false)
                    putBoolean("IS_HIGHLIGHT_ITEM", false)
                    putBoolean("IS_LOAD_ALL", false)
                }
                suppressHistoryMsgTipUntil = SystemClock.elapsedRealtime() + SUPPRESS_HISTORY_MSG_TIP_WINDOW_MS
                Class.forName("gs5.g0", false, classLoader)
                    .getMethod("d", actionClass, Boolean::class.javaPrimitiveType, Bundle::class.java)
                    .invoke(loader, action, false, args)
                WeLogger.i(TAG, "汇总服务通知回底：已提交原生位置定位 (count=$count)")
            }.onFailure {
                suppressHistoryMsgTipUntil = 0L
                WeLogger.w(TAG, "汇总服务通知回底定位失败", it)
            }
            return true
        }
        if (loaderName != "gs5.y" && loaderName != "gs5.z") {
            if (talker == "notifymessage" || talker == "notification_messages") {
                WeLogger.w(TAG, "服务通知回底：未匹配原生加载器 $loaderName")
                return true
            }
            return false
        }
        runCatching {
            val classLoader = loader.javaClass.classLoader
            val storageProvider = Class.forName("o61.i9", false, classLoader).getMethod("b").invoke(null)
            val latest = if (loaderName == "gs5.y") {
                // 汇总通知使用消息存储的 getLastMsgBeforeTime（G7 传入 Long.MAX_VALUE），
                // 由宿主自行选择消息表和分片，避免依赖可能为零的会话计数。
                val aggregateTalker = Class.forName("gs5.a", false, classLoader)
                    .getDeclaredField("c").apply { isAccessible = true }.get(loader) as? String
                if (aggregateTalker.isNullOrBlank()) {
                    WeLogger.w(TAG, "服务通知回底：汇总会话标识不可用")
                    return true
                }
                val storage = storageProvider.javaClass.getMethod("v").apply { isAccessible = true }.invoke(storageProvider)
                val msg = Class.forName("com.tencent.mm.storage.j9", false, classLoader)
                    .getMethod("G7", String::class.java).invoke(storage, aggregateTalker)
                val id = (msg?.javaClass?.getMethod("getMsgId")?.invoke(msg) as? Number)?.toLong() ?: 0L
                id to aggregateTalker
            } else {
                // 单来源通知的真实来源由 presenter 构造时保存，不依赖 Activity Intent 是否仍可读取。
                val realTalker = loader.javaClass.getDeclaredField("j").apply { isAccessible = true }
                    .get(loader) as? String
                if (realTalker.isNullOrBlank()) {
                    WeLogger.w(TAG, "服务通知回底：来源标识不可用")
                    return true
                }
                val storage = storageProvider.javaClass.getMethod("w").apply { isAccessible = true }.invoke(storageProvider)
                val database = Class.forName("com.tencent.mm.storage.ha", false, classLoader)
                    .getDeclaredField("d").apply { isAccessible = true }.get(storage)
                val query = Class.forName("el5.k0", false, classLoader)
                    .getMethod("C", String::class.java, Array<String>::class.java)
                (query.invoke(database,
                    "SELECT n.msgId, m.talker FROM NotifyMessageRecord n JOIN message m ON n.msgId=m.msgId " +
                        "WHERE n.talker=? ORDER BY n.createTime DESC, n.msgId DESC LIMIT 1",
                    arrayOf(realTalker)) as Cursor).use { cursor ->
                    if (cursor.moveToFirst()) cursor.getLong(0) to cursor.getString(1) else null
                }
            }
            if (latest == null || latest.first <= 0 || latest.second.isNullOrBlank()) {
                WeLogger.w(TAG, "服务通知回底：未找到最新记录 ($loaderName)")
                return true
            }
            val actionClass = Class.forName("dr5.n", false, classLoader)
            val action = actionClass.enumConstants?.firstOrNull { (it as Enum<*>).name == "ACTION_POSITION" }
                ?: error("原生通知定位动作不可用")
            val args = Bundle().apply {
                putInt("SCENE", 1)
                putLong("MSG_ID", latest.first)
                putString("MSG_TALKER", latest.second)
                putBoolean("IS_LOAD_ALL", false)
            }
            suppressHistoryMsgTipUntil = SystemClock.elapsedRealtime() + SUPPRESS_HISTORY_MSG_TIP_WINDOW_MS
            Class.forName("gs5.g0", false, classLoader)
                .getMethod("d", actionClass, Boolean::class.javaPrimitiveType, Bundle::class.java)
                .invoke(loader, action, false, args)
            WeLogger.i(TAG, "服务通知回底：已提交原生定位 ($loaderName)")
        }.onFailure {
            suppressHistoryMsgTipUntil = 0L
            WeLogger.w(TAG, "服务通知回底定位失败 ($loaderName)", it)
        }
        return true
    }

    /**
     * 从 footer 所在的 ChattingScrollLayout 里定位消息列表 RecyclerView。
     */
    private fun ChatFooter.chatRecycler(): ChattingRecyclerView {
        val cached = chatListRecyclers[this]
        if (cached != null && cached.isAttachedToWindow) return cached
        val found = (parent as ChattingScrollLayout)
            .findViewWhich<View> { it is ChattingRecyclerView }!!
            as ChattingRecyclerView
        chatListRecyclers[this] = found
        return found
    }

    /**
     * 从 ChattingContent 里定位「x条新消息」气泡 (bm4): 直接子 LinearLayout, 内容区居中,
     * 由 WeImageView + TextView 组成。同屏的「翻到顶部/底部」提示条用普通 ImageView,
     * 引用气泡嵌在更深层, 只查直接子节点即可排除。
     */
    private fun ChatFooter.newMessageBubble(): View? {
        val cached = newMessageBubbles[this]
        if (cached != null && cached.isAttachedToWindow && (cached.parent as ViewGroup).parent === parent) {
            return cached
        }
        val content = (parent as ChattingScrollLayout)
            .findViewWhich<View> { it is ChattingContent }!! as ChattingContent
        for (i in 0 until content.childCount) {
            val candidate = content.getChildAt(i)
            if (candidate.isNewMessageBubble()) {
                newMessageBubbles[this] = candidate
                return candidate
            }
        }
        if (lookupWarned.put(this, true) == null) {
            WeLogger.w(TAG, "new message bubble not found, 快捷回底 skipped")
        }
        return null
    }

    private fun View.isNewMessageBubble(): Boolean {
        if (this !is LinearLayout) return false
        val g = gravity
        if (g and Gravity.VERTICAL_GRAVITY_MASK != Gravity.CENTER_VERTICAL) return false
        if (g and Gravity.HORIZONTAL_GRAVITY_MASK != Gravity.CENTER_HORIZONTAL) return false
        var hasIcon = false
        var hasText = false
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (!hasIcon && child is WeImageView) hasIcon = true
            if (!hasText && child is TextView) hasText = true
            if (hasIcon && hasText) return true
        }
        return false
    }
}
