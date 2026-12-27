package com.binext.weavex.features.items.moments

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ListView
import android.os.Bundle
import java.util.WeakHashMap
import android.widget.TextView
import com.binext.weavex.features.core.Feature
import com.binext.weavex.features.core.SwitchFeature
import com.binext.weavex.utils.WeLogger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import dev.ujhhgtg.reflekt.utils.toClass

/**
 * 朋友圈相关的「入口 / 分组」隐藏。
 *
 * 两个页面在 8.0.79 都是 **Preference 列表**（发现页 `FindMoreFriendsUI` 继承
 * `AbstractTabChildPreference`，分组页 `SnsTagDetailUI` 继承 `MMPreference`），
 * 但它们的 Preference 适配器是微信内部实现（混淆名每版都变），直接 hook 适配器不稳。
 *
 * 这里换一条更稳的路：在 `onResume` 之后遍历 ListView 的**已渲染子项**，按显示文字命中后
 * 把整行 `GONE`。这两个列表都很短（十来项、不滚动），在布局更新时重新检查，而且：
 * - 不改任何数据或适配器，关掉开关重进页面即恢复原样；
 * - 匹配不到就什么都不做，最坏情况是「没隐藏」，不会把页面搞坏。
 */

private const val TAG = "MomentsHider"

// ── 发现页「朋友圈」入口 ─────────────────────────────────────────────────────

@Feature(
    name = "发现页朋友圈入口隐藏",
    categories = ["朋友圈"],
    description = "「发现」页里的「朋友圈」一行不再显示（不影响朋友圈本身的数据与其它入口）",
)
object HideDiscoverMomentsEntry : SwitchFeature() {

    override fun onEnable() {
        hookListFilter(this, "com.tencent.mm.ui.FindMoreFriendsUI") { label ->
            label == "朋友圈"
        }
    }
}

// ── 朋友圈「谁可以看」分组 ───────────────────────────────────────────────────

@Feature(
    name = "朋友圈分组图标隐藏",
    categories = ["朋友圈"],
    description = "朋友圈「谁可以看 / 部分可见」里的分组（标签）项不再显示",
)
object HideMomentsGroupTag : SwitchFeature() {

    private val PAGES = listOf(
        "com.tencent.mm.plugin.sns.ui.SnsTagDetailUI",
        "com.tencent.mm.plugin.sns.ui.SnsTagPartlyUI",
    )

    override fun onEnable() {
        PAGES.forEach { page ->
            hookListFilter(this, page) { label -> label.contains("分组") }
        }
    }
}

// ── 公共实现 ────────────────────────────────────────────────────────────────

/** 只处理目标页面；生命周期方法可能声明在父类而非目标类。 */
private fun hookListFilter(
    feature: SwitchFeature,
    className: String,
    predicate: (label: String) -> Boolean,
) {
    val clazz = runCatching { className.toClass() }.getOrElse { ex ->
        WeLogger.w(TAG, "$className 未找到，跳过", ex)
        return
    }
    fun install(name: String, vararg types: Class<*>) {
        val method = generateSequence(clazz as Class<*>?) { it.superclass }
            .mapNotNull { runCatching { it.getDeclaredMethod(name, *types) }.getOrNull() }
            .firstOrNull() ?: return
        runCatching {
            feature.registerUnhook(XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val page = param.thisObject ?: return
                    if (!clazz.isInstance(page) || !feature.isEnabled) return
                    runCatching {
                        val root = (param.args.firstOrNull() as? View)
                            ?: if (page is Activity) page.window.decorView
                            else page.javaClass.methods.firstOrNull {
                                it.name == "getView" && it.parameterCount == 0
                            }?.invoke(page) as? View
                        root?.let { watchRows(it, feature, predicate) }
                    }.onFailure { WeLogger.w(TAG, "页面列表读取失败（$className）", it) }
                }
            }))
        }.onFailure { WeLogger.w(TAG, "hook $className.$name 失败", it) }
    }
    install("onResume")
    install("onViewCreated", View::class.java, Bundle::class.java)
}

private val watchingRoots = WeakHashMap<View, MutableSet<SwitchFeature>>()

private fun watchRows(root: View, feature: SwitchFeature, predicate: (String) -> Boolean) {
    if (!watchingRoots.getOrPut(root) { mutableSetOf() }.add(feature)) return
    val changed = WeakHashMap<View, Int>()
    var observer: ViewTreeObserver? = null
    fun scan() {
        val list = root.findViewById<View>(android.R.id.list) as? ListView
            ?: findList(root) ?: return
        for (index in 0 until list.childCount) {
            val row = list.getChildAt(index) ?: continue
            val label = firstText(row)?.trim().orEmpty()
            val hide = feature.isEnabled && label.isNotEmpty() && predicate(label)
            if (hide && row.visibility != View.GONE) {
                changed[row] = row.visibility
                row.visibility = View.GONE
                WeLogger.d(TAG, "hidden row: $label")
            } else if (!hide) {
                changed.remove(row)?.let { if (row.visibility == View.GONE) row.visibility = it }
            }
        }
    }
    val listener = ViewTreeObserver.OnGlobalLayoutListener { runCatching { scan() } }
    fun stop() {
        observer?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(listener)
        observer = null
        changed.forEach { (row, original) -> if (row.visibility == View.GONE) row.visibility = original }
        changed.clear()
    }
    val attach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            observer = v.viewTreeObserver.also { it.addOnGlobalLayoutListener(listener) }
            v.post { runCatching { scan() } }
        }
        override fun onViewDetachedFromWindow(v: View) {
            stop()
            watchingRoots[v]?.remove(feature)
            v.removeOnAttachStateChangeListener(this)
        }
    }
    root.addOnAttachStateChangeListener(attach)
    if (root.isAttachedToWindow) attach.onViewAttachedToWindow(root)
}

private fun findList(view: View): ListView? {
    if (view is ListView) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) findList(view.getChildAt(i))?.let { return it }
    }
    return null
}

private fun firstText(view: View): String? {
    if (view is TextView) {
        val text = view.text?.toString()
        if (!text.isNullOrBlank()) return text
    }
    if (view is ViewGroup) {
        for (index in 0 until view.childCount) {
            firstText(view.getChildAt(index))?.let { return it }
        }
    }
    return null
}
