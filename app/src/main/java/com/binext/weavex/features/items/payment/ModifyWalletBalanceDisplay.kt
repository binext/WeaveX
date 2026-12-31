package com.binext.weavex.features.items.payment

import com.binext.weavex.ui.content.AppearanceSettingsListItem
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.doOnAttach
import androidx.core.view.doOnPreDraw
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import com.binext.weavex.ui.content.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.binext.weavex.ui.content.TextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.dexkit.dsl.dexMethod
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature
import com.binext.weavex.preferences.WePrefs.Companion.prefOption
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.Button
import com.binext.weavex.ui.content.DefaultColumn
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.HostInfo
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.nul
import com.binext.weavex.utils.reflection.BString
import com.binext.weavex.utils.reflection.bool
import de.robv.android.xposed.XposedBridge
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicReference

@Feature(name = "修改显示余额", categories = ["红包与支付"], description = "伪装钱包余额文字\n零钱与零钱通分开设置：各自支持固定文本或实时增减（发红包后自动变化）")
object ModifyWalletBalanceDisplay : ClickableFeature(), IResolveDex {

    private const val TAG = "ModifyWalletBalanceDisplay"
    private const val KINDA_PAGE = "com.tencent.mm.framework.app.UIPageFragmentActivity"
    private const val WECHAT_8080 = 3220L
    private const val MONEY_VIEW = "com.tencent.mm.plugin.wallet_core.ui.view.WcPayMoneyLoadingView"
    private const val KINDA_MONEY_VIEW = "com.tencent.kinda.framework.widget.base.KindaMoneyLoadingView"
    private const val KINDA_MAIN_FRAGMENT = "com.tencent.kinda.framework.app.MainFragment"
    private const val WALLET_MALL = "com.tencent.mm.plugin.mall.ui.MallIndexUI"
    private const val WALLET_CELL = "com.tencent.mm.plugin.mall.ui.MallWalletSectionCellView"
    private const val WALLET_LAUNCH_TIMEOUT_MS = 2_500L

    /** 零钱 */
    private const val KEY_BALANCE = "fake_wallet_balance"
    private const val KEY_REALTIME = "fake_wallet_balance_realtime"
    private const val KEY_REALTIME_OFFSET = "fake_wallet_balance_realtime_offset"

    /** 零钱通 */
    private const val KEY_LQT_BALANCE = "fake_wallet_lqt_balance"
    private const val KEY_LQT_REALTIME = "fake_wallet_lqt_realtime"
    private const val KEY_LQT_REALTIME_OFFSET = "fake_wallet_lqt_realtime_offset"

    /** 零钱余额显示 setter（微信 8.0.69-8.0.77 实测：WcPayMoneyLoadingView.setFirstMoney）。 */
    private val methodSetFirstMoney by dexMethod {
        matcher {
            declaredClass = "com.tencent.mm.plugin.wallet_core.ui.view.WcPayMoneyLoadingView"
            name = "setFirstMoney"
            paramTypes(BString)
        }
    }

    /** 零钱通余额显示 setter（微信 8.0.69-8.0.77 实测：WcPayMoneyLoadingView.setNewMoney）。 */
    private val methodSetNewMoney by dexMethod {
        matcher {
            declaredClass = "com.tencent.mm.plugin.wallet_core.ui.view.WcPayMoneyLoadingView"
            name = "setNewMoney"
            paramTypes(BString)
        }
    }

    /**
     * 8.0.77 实测：网络结算场景返回后（onGYNetEnd/doScene 回调）会用真实余额再次调用
     * WcPayMoneyLoadingView.e(String, boolean) 刷新显示，导致伪装金额"显示一秒后恢复"。
     * 该入口按零钱配置覆盖；匹配不到时静默跳过（allowFailure），不影响其它版本。
     */
    private val methodE by dexMethod(allowFailure = true) {
        matcher {
            declaredClass = "com.tencent.mm.plugin.wallet_core.ui.view.WcPayMoneyLoadingView"
            name = "e"
            paramTypes(BString, bool)
        }
    }

    /**
     * 8.0.77 实测：动画统一入口 WcPayMoneyLoadingView.Ti(String) 一次调用同时设置
     * setFirstMoney + setNewMoney + g(String, boolean)。为防动画层直接用真实值刷新，
     * g 亦按零钱配置覆盖；匹配不到时静默跳过。
     */
    private val methodG by dexMethod(allowFailure = true) {
        matcher {
            declaredClass = "com.tencent.mm.plugin.wallet_core.ui.view.WcPayMoneyLoadingView"
            name = "g"
            paramTypes(BString, bool)
        }
    }

    /** 兜底：WcPayMoneyLoadingView.setMoney(String)（8.0.77 亦有调用者），按零钱配置覆盖。 */
    private val methodSetMoney by dexMethod(allowFailure = true) {
        matcher {
            declaredClass = "com.tencent.mm.plugin.wallet_core.ui.view.WcPayMoneyLoadingView"
            name = "setMoney"
            paramTypes(BString)
        }
    }

    private val methodStartLqtDetail by dexMethod(allowFailure = true) {
        matcher {
            declaredClass = "com.tencent.kinda.framework.WxCrossServices"
            name = "startLqtDetailUseCase"
            paramTypes("android.content.Context", "com.tencent.kinda.gen.ITransmitKvData")
        }
    }

    private val methodOpenLqtDetail by dexMethod(allowFailure = true) {
        matcher {
            declaredClass = "com.tencent.kinda.framework.WxCrossServices"
            name = "startLqtDetailUseCaseWithBalanceInMMProcess"
            paramTypes("android.content.Context", "long")
        }
    }

    /** 零钱固定伪装文本（实时模式关闭时生效）。 */
    private var balance by prefOption(KEY_BALANCE, nul<String>())

    /** 零钱实时增减开关：显示 = 真实零钱余额 ± 金额。 */
    private var realtimeEnabled by prefOption(KEY_REALTIME, false)

    /** 零钱实时增减金额（元），正加负减，支持小数；留空视为 0。 */
    private var realtimeOffsetYuan by prefOption(KEY_REALTIME_OFFSET, "")

    /** 零钱通固定伪装文本（实时模式关闭时生效）。 */
    private var lqtBalance by prefOption(KEY_LQT_BALANCE, nul<String>())

    /** 零钱通实时增减开关：显示 = 真实零钱通余额 ± 金额。 */
    private var lqtRealtimeEnabled by prefOption(KEY_LQT_REALTIME, false)

    /** 零钱通实时增减金额（元），正加负减，支持小数；留空视为 0。 */
    private var lqtRealtimeOffsetYuan by prefOption(KEY_LQT_REALTIME_OFFSET, "")

    override fun onEnable() {
        if (HostInfo.versionCode == WECHAT_8080 || HostInfo.versionCode == 3240L) {
            installRowAwareWallet()
            return
        }
        installLegacyWallet()
    }

    private fun installLegacyWallet() {
        val lqtEntry = if (methodStartLqtDetail.isPlaceholder) methodOpenLqtDetail else methodStartLqtDetail
        if (!lqtEntry.isPlaceholder) {
            lqtEntry.hookBefore { rememberWalletEntry(true) }
        }
        trackWalletEntryClicks()
        Activity::class.java.getDeclaredMethod("onCreate", Bundle::class.java).hookBefore {
            val activity = thisObject as Activity
            if (activity.javaClass.name == KINDA_PAGE) bindWalletPage(activity)
        }
        methodSetFirstMoney.hookBefore {
            val raw = args[0] as? String ?: return@hookBefore
            args[0] = applyConfig(raw, isLqt = false)
        }
        methodSetNewMoney.hookBefore {
            val raw = args[0] as? String ?: return@hookBefore
            args[0] = applyConfig(raw, isLqt = true)
        }

        // 通用刷新入口在新旧钱包里共用，独立挂载，避免一个锚点缺失时跳过另一个。
        for (entry in listOf(methodE, methodG, methodSetMoney)) {
            if (entry.isPlaceholder) continue
            entry.hookBefore {
                val raw = args[0] as? String ?: return@hookBefore
                args[0] = applyConfig(raw, isLqt = isLqtRefresh(thisObject as? View))
            }
        }
    }

    private enum class MoneyRole { BALANCE, LQT }

    private data class MoneyRefresh(val text: String, val stopLoading: Boolean, val useNewMoneySetter: Boolean)

    private val nativeRows = WeakHashMap<View, MoneyRole>()
    private val serviceWalletAmountFields = mutableMapOf<Class<*>, Field>()
    private val kindaIds = WeakHashMap<View, String>()
    private val kindaPages = WeakHashMap<View, String>()
    private val kindaMoney = WeakHashMap<View, Unit>()
    private val deferredMoney = WeakHashMap<View, MoneyRefresh>()

    private fun installRowAwareWallet() {
        val loader = HostInfo.application.classLoader
        val widget = loader.loadClass(MONEY_VIEW)
        val primitiveBoolean = Boolean::class.javaPrimitiveType!!
        val refresh = widget.getDeclaredMethod(
            "f", String::class.java, primitiveBoolean, primitiveBoolean, primitiveBoolean,
        )
        // 8.0.80：服务页的余额由 updateBalanceNum 直接写入自己的金额控件。
        for ((owner, fieldName) in listOf(WALLET_MALL to "F", "${WALLET_MALL}v2" to "K")) {
            runCatching {
                val page = loader.loadClass(owner)
                val field = page.getDeclaredField(fieldName)
                check(field.type == widget)
                field.isAccessible = true
                serviceWalletAmountFields[page] = field
            }.onFailure { WeLogger.w(TAG, "服务页的钱包金额控件不可用：$owner", it) }
        }
        runCatching { installNativeRowBinding(loader) }
            .onFailure { WeLogger.w(TAG, "钱包条目模型不可用", it) }
        runCatching { installKindaViewBinding(loader) }
            .onFailure { WeLogger.w(TAG, "Kinda 余额标识不可用", it) }

        for (setter in listOf(methodSetFirstMoney, methodSetNewMoney, methodG)) {
            if (setter.isPlaceholder) continue
            setter.hookBefore {
                val view = thisObject as? View ?: return@hookBefore
                val raw = (args[0] as? String)?.takeIf(String::isNotBlank) ?: return@hookBefore
                val page = kindaPageOf(view)
                val target = identifyWalletTarget(view, page) ?: return@hookBefore
                args[0] = applyConfig(raw, isLqt = target == MoneyRole.LQT)
            }
        }

        refresh.hookBefore {
            val view = thisObject as? View ?: return@hookBefore
            deferredMoney.remove(view)
            val raw = (args[0] as? String)?.takeIf(String::isNotBlank) ?: return@hookBefore
            val page = kindaPageOf(view)
            val target = identifyWalletTarget(view, page)
            if (target != null) {
                args[0] = applyConfig(raw, isLqt = target == MoneyRole.LQT)
            } else if (kindaMoney.containsKey(view)) {
                // Kinda 可以在父布局和文案创建前先设置金额，首帧前用完整视图树再判断一次。
                deferKindaMoney(view, refresh, MoneyRefresh(raw, args[1] == true, args[3] == true))
            }
        }
    }

    override fun onDisable() {
        pendingWalletEntry.set(null)
        synchronized(walletPages) { walletPages.clear() }
        walletCells.clear()
        nativeRows.clear()
        serviceWalletAmountFields.clear()
        kindaIds.clear()
        kindaPages.clear()
        kindaMoney.clear()
        deferredMoney.clear()
    }

    private fun installNativeRowBinding(loader: ClassLoader) {
        val cell = loader.loadClass(WALLET_CELL)
        val bind = cell.declaredMethods.singleOrNull {
            val parameters = it.parameterTypes
            it.name == "c" && parameters.size == 7 &&
                parameters[1].name == "org.json.JSONObject" && parameters[3] == String::class.java
        }
        val rowKey = bind?.parameterTypes?.firstOrNull()?.getDeclaredField("i")?.apply { isAccessible = true }
        if (bind == null || rowKey == null) {
            WeLogger.w(TAG, "钱包条目绑定未找到，余额按可确认的标签处理")
            return
        }
        val amountView = cell.getDeclaredField("t").apply { isAccessible = true }
        bind.hookBefore {
            val view = amountView.get(thisObject) as? View ?: return@hookBefore
            val model = args[0]
            val role = roleForViewId(model?.let { rowKey.get(it) as? String })
            if (role != null) nativeRows[view] = role else nativeRows.remove(view)
        }
    }

    private fun installKindaViewBinding(loader: ClassLoader) {
        val kinda = loader.loadClass("com.tencent.kinda.framework.widget.base.MMKView")
        val getView = kinda.getDeclaredMethod("getView")
        kinda.getDeclaredMethod("setViewId", String::class.java).hookAfter {
            val id = args[0] as? String ?: return@hookAfter
            val view = getView.invoke(thisObject) as? View ?: return@hookAfter
            if (roleForViewId(id) != null) kindaIds[view] = id else kindaIds.remove(view)
        }

        val loading = loader.loadClass(KINDA_MONEY_VIEW)
        val loadingView = loading.getDeclaredField("loadingView").apply { isAccessible = true }
        loading.getDeclaredMethod("createView", Context::class.java).hookAfter {
            val view = loadingView.get(thisObject) as? View ?: return@hookAfter
            kindaMoney[view] = Unit
        }

        val baseFragment = loader.loadClass("com.tencent.kinda.framework.widget.base.BaseFragment")
        val mainFragment = loader.loadClass(KINDA_MAIN_FRAGMENT)
        val getReportUrl = mainFragment.getDeclaredMethod("getReportUrl")
        baseFragment.getDeclaredMethod("onViewCreated", View::class.java, Bundle::class.java).hookBefore {
            if (!mainFragment.isInstance(thisObject)) return@hookBefore
            val root = args[0] as? View ?: return@hookBefore
            val page = (getReportUrl.invoke(thisObject) as? String)?.takeIf(String::isNotBlank) ?: return@hookBefore
            kindaPages[root] = page.substringBefore('?').substringBefore('#').take(80)
        }
    }

    private fun roleForViewId(id: String?): MoneyRole? = when (id) {
        "balance_cell", "balance_entry_balnce_detail" -> MoneyRole.BALANCE
        "lqt_cell" -> MoneyRole.LQT
        else -> null
    }

    private fun kindaPageOf(view: View): String? {
        var node: View? = view
        while (node != null) {
            kindaPages[node]?.let { return it }
            node = node.parent as? View
        }
        return null
    }

    private fun identifyWalletTarget(view: View, page: String?): MoneyRole? {
        var node: View? = view
        while (node != null) {
            nativeRows[node]?.let { return it }
            roleForViewId(kindaIds[node])?.let { return it }
            if (kindaPages.containsKey(node)) break
            node = node.parent as? View
        }

        val activity = findActivity(view.context)
        val serviceAmount = activity?.let { serviceWalletAmountFields[it.javaClass]?.get(it) }
        if (serviceAmount === view) {
            return MoneyRole.BALANCE
        }
        val isWalletMall = activity?.javaClass?.name?.startsWith(WALLET_MALL) == true
        val isLqtDetail = page.equals("LQT|DetailUIPage", ignoreCase = true) ||
            page.equals("lqtDetailUIPage", ignoreCase = true)
        val isBalanceDetail = page.equals("balanceEntryUIPage", ignoreCase = true)
        val isWalletPage = page.equals("wallet_page", ignoreCase = true)
        if (isWalletMall || isWalletPage || isBalanceDetail || isLqtDetail ||
            (page != null && kindaMoney.containsKey(view))
        ) {
            val role = walletRowLabel(view)
            if (role != null) return role
        }
        // 只使用控件所属的实际 Fragment，零钱入口页仍可能混有零钱通条目。
        if (isLqtDetail) return MoneyRole.LQT
        if (isBalanceDetail) {
            val root = generateSequence(view) { it.parent as? View }.firstOrNull { kindaPages.containsKey(it) }
            if (root != null && countMoneyViews(root, depth = 16) == 1) {
                return MoneyRole.BALANCE
            }
        }
        val screen = activity?.javaClass?.name.orEmpty()
        return when (screen.substringAfterLast('.')) {
            "WalletBalanceManagerUI", "WalletBalanceDetailUI" -> MoneyRole.BALANCE
            "WalletLqtDetailUI" -> MoneyRole.LQT
            else -> null
        }
    }

    private fun walletRowLabel(view: View): MoneyRole? {
        var group = view.parent as? ViewGroup
        repeat(4) {
            val row = group ?: return null
            if (kindaPages.containsKey(row) || countMoneyViews(row, depth = 8) > 1) return null
            val role = walletLabelIn(row, depth = 3)
            if (role != null) return if (role) MoneyRole.LQT else MoneyRole.BALANCE
            group = row.parent as? ViewGroup
        }
        return null
    }

    private fun countMoneyViews(view: View, depth: Int): Int {
        if (view.javaClass.name == MONEY_VIEW) return 1
        if (depth == 0 || view !is ViewGroup) return 0
        var count = 0
        for (index in 0 until view.childCount) {
            count += countMoneyViews(view.getChildAt(index), depth - 1)
            if (count > 1) return count
        }
        return count
    }

    private fun deferKindaMoney(view: View, method: Method, refresh: MoneyRefresh) {
        deferredMoney[view] = refresh
        view.doOnAttach {
            view.doOnPreDraw {
                if (deferredMoney[view] !== refresh || !isActive) return@doOnPreDraw
                deferredMoney.remove(view)
                val page = kindaPageOf(view)
                val target = identifyWalletTarget(view, page)
                if (target == null) return@doOnPreDraw
                val adjusted = applyConfig(refresh.text, isLqt = target == MoneyRole.LQT)
                if (adjusted != refresh.text) {
                    XposedBridge.invokeOriginalMethod(
                        method, view, arrayOf<Any>(adjusted, refresh.stopLoading, false, refresh.useNewMoneySetter),
                    )
                }
            }
        }
    }

    private data class WalletEntry(val isLqt: Boolean, val deadline: Long)
    private val pendingWalletEntry = AtomicReference<WalletEntry>()
    private val walletPages = WeakHashMap<Activity, Boolean>()
    private val walletCells = WeakHashMap<View, Boolean>()

    private fun rememberWalletEntry(isLqt: Boolean) {
        pendingWalletEntry.set(WalletEntry(isLqt, SystemClock.uptimeMillis() + WALLET_LAUNCH_TIMEOUT_MS))
    }

    private fun bindWalletPage(activity: Activity): Boolean? {
        val entry = pendingWalletEntry.get() ?: return null
        if (!pendingWalletEntry.compareAndSet(entry, null) || SystemClock.uptimeMillis() > entry.deadline) {
            return null
        }
        synchronized(walletPages) { walletPages[activity] = entry.isLqt }
        return entry.isLqt
    }

    private fun trackWalletEntryClicks() {
        runCatching {
            val cells = HostInfo.application.classLoader.loadClass(WALLET_CELL)
            cells.declaredMethods.filter { method ->
                val types = method.parameterTypes
                method.returnType == Void.TYPE && types.size == 7 &&
                    types[1].name == "org.json.JSONObject" && types[2] == Boolean::class.javaPrimitiveType &&
                    types[3] == String::class.java && types[4] == Boolean::class.javaPrimitiveType
            }.forEach { method ->
                method.hookBefore {
                    val view = thisObject as? View ?: return@hookBefore
                    val model = args.firstOrNull()
                    val key = model?.let {
                        runCatching {
                            it.javaClass.getDeclaredField("i").apply { isAccessible = true }.get(it) as? String
                        }.getOrNull()
                    }
                    when (key) {
                        "lqt_cell" -> walletCells[view] = true
                        "balance_cell" -> walletCells[view] = false
                        else -> walletCells.remove(view)
                    }
                }
            }
        }.onFailure { WeLogger.d(TAG, "钱包入口绑定不可用，继续使用可见标签: ${it.message}") }
        View::class.java.getDeclaredMethod("performClick").hookBefore {
            val view = thisObject as View
            val activity = findActivity(view.context) ?: return@hookBefore
            if (!activity.javaClass.name.startsWith(WALLET_MALL)) return@hookBefore
            var current: View? = view
            repeat(5) {
                val node = current ?: return@hookBefore
                val entry = walletCells[node] ?: walletLabelIn(node, depth = 2)
                if (entry != null) {
                    rememberWalletEntry(entry)
                    return@hookBefore
                }
                current = node.parent as? View
            }
        }
    }

    private fun walletLabelIn(view: View, depth: Int): Boolean? {
        if (view.visibility != View.VISIBLE) return null
        balanceLabel((view as? TextView)?.text)?.let { return it }
        balanceLabel(view.contentDescription)?.let { return it }
        if (depth == 0 || view !is ViewGroup) return null
        var result: Boolean? = null
        for (index in 0 until view.childCount) {
            val found = walletLabelIn(view.getChildAt(index), depth - 1) ?: continue
            if (result != null && result != found) return null
            result = found
        }
        return result
    }

    private tailrec fun findActivity(context: Context?): Activity? = when (context) {
        is Activity -> context
        is ContextWrapper -> findActivity(context.baseContext)
        else -> null
    }

    private fun balanceLabel(text: CharSequence?): Boolean? {
        val label = text?.toString()?.filterNot(Char::isWhitespace) ?: return null
        return when (label) {
            "零钱通", "零钱通余额", "零钱通总额" -> true
            "零钱", "零钱余额", "钱包余额" -> false
            else -> null
        }
    }

    private fun nearbyBalanceLabel(view: View?): Boolean? {
        balanceLabel(view?.contentDescription)?.let { return it }
        val group = view?.parent as? ViewGroup ?: return null
        var found: Boolean? = null
        for (index in 0 until group.childCount) {
            val sibling = group.getChildAt(index)
            if (sibling === view || sibling.visibility != View.VISIBLE) continue
            val role = balanceLabel((sibling as? TextView)?.text) ?: balanceLabel(sibling.contentDescription)
            if (role == null) continue
            if (found != null && found != role) return null
            found = role
        }
        return found
    }

    private fun isLqtRefresh(view: View?): Boolean {
        val callers = Thread.currentThread().stackTrace.map { it.className }
        // 先按明确页面归类，Kinda 本身是公共渲染层。
        val page = callers.firstOrNull { name ->
            val simple = name.substringAfterLast('.').substringBefore('$')
            name.startsWith("com.tencent.mm.") && (
                simple.startsWith("MallIndexUI") ||
                    simple.startsWith("WalletBalanceManagerUI") ||
                    simple.startsWith("WalletBalanceDetailUI") ||
                    simple == "WeCoinRechargeView" ||
                    (name.startsWith("com.tencent.mm.plugin.wallet") &&
                        (simple.contains("Lqt", ignoreCase = true) || simple.contains("Lingqiantong", ignoreCase = true)))
                )
        }
        val simple = page?.substringAfterLast('.')?.substringBefore('$')
        val activity = findActivity(view?.context)
        val pageEntry = activity?.takeIf { it.javaClass.name == KINDA_PAGE }?.let {
            synchronized(walletPages) { walletPages[it] } ?: bindWalletPage(it)
        }
        val isLqt = pageEntry ?: when {
            simple != null -> simple == "WeCoinRechargeView" ||
                simple.contains("Lqt", ignoreCase = true) ||
                simple.contains("Lingqiantong", ignoreCase = true)
            else -> balanceLabel(activity?.title) ?: nearbyBalanceLabel(view) ?: false
        }
        return isLqt
    }

    /**
     * 实时模式：在微信真实余额数字上增减并保留原格式；否则用固定文本。
     *
     * 幂等防护（raw→输出 映射）：服务页等路径的余额文本会经过多个 hook 点，两条独立路径
     * 收到同一份原始文本会各自变换（叠加成双倍）——对同一原始文本**重放返回同一输出**；
     * 收到的文本是某次变换的输出（链式下发）时直接放行。碰撞（真实余额恰好等于输出）无害。
     */
    private fun applyConfig(raw: String, isLqt: Boolean): String {
        val fixed = if (isLqt) lqtBalance else balance
        val realtime = if (isLqt) lqtRealtimeEnabled else realtimeEnabled
        val offsetText = if (isLqt) lqtRealtimeOffsetYuan else realtimeOffsetYuan
        if (realtime) {
            val rawToOutput = if (isLqt) lqtOutputs else walletOutputs
            val offset = offsetText.trim().toDoubleOrNull() ?: return raw
            // key 含配置组合: 改 offset/开关后旧输出自动失效(修复"改配置要重启微信才生效")
            val key = "$offset|$raw"
            synchronized(rawToOutput) {
                rawToOutput[key]?.let { return it }
                if (rawToOutput.any { (key, value) -> value == raw && key.startsWith("$offset|") }) return raw
            }
            val out = applyRealtimeOffset(raw, offset) ?: return raw
            synchronized(rawToOutput) {
                rawToOutput[key] = out
                while (rawToOutput.size > 64) {
                    val it = rawToOutput.entries.iterator()
                    if (it.hasNext()) { it.next(); it.remove() } else break
                }
            }
            return out
        }
        return fixed ?: raw
    }

    /** raw→输出 LRU（access-order，64 条上限），见 [applyConfig]。 */
    private val walletOutputs = LinkedHashMap<String, String>(64, 0.75f, true)
    private val lqtOutputs = LinkedHashMap<String, String>(64, 0.75f, true)

    /** 金额数字：兼容千分位逗号（"1,234.56"）与普通数字（"1234.56"）。 */
    private val AMOUNT_RE = Regex("(\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?|\\d+(?:\\.\\d+)?)")

    /**
     * 在真实余额文本的数字部分上增减 offset（元），保留前缀/后缀格式。
     * - 千分位：原串带逗号时按原格式回填（修复旧版只匹配到逗号前数字导致 "0,234.56"/"---" 的问题）；
     * - 结果为负：微信金额组件不支持负数（显示 ---），钳制为 0.00。
     */
    private fun applyRealtimeOffset(raw: String, offsetYuan: Double): String? {
        val m = AMOUNT_RE.find(raw) ?: return null
        val grouped = m.groupValues[1].contains(',')
        val realYuan = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        val prefix = raw.substring(0, m.range.first)
        val suffix = raw.substring(m.range.last + 1)
        val result = BigDecimal.valueOf(realYuan).add(BigDecimal.valueOf(offsetYuan))
        if (result.signum() < 0) return prefix + "0.00" + suffix
        val shown = result
            .setScale(2, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()
        return prefix + (if (grouped) withThousandsSeparator(shown) else shown) + suffix
    }

    /** "1234567.89" → "1,234,567.89"（仅整数部分加千分位，小数部分原样）。 */
    private fun withThousandsSeparator(amount: String): String {
        val dot = amount.indexOf('.')
        val intPart = if (dot >= 0) amount.substring(0, dot) else amount
        val fracPart = if (dot >= 0) amount.substring(dot) else ""
        val sb = StringBuilder(intPart.length + intPart.length / 3)
        for (i in intPart.indices) {
            sb.append(intPart[i])
            val remaining = intPart.length - 1 - i
            if (remaining > 0 && remaining % 3 == 0) sb.append(',')
        }
        return sb.toString() + fracPart
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var balanceInput by remember { mutableStateOf(balance ?: "") }
            var rtState by remember { mutableStateOf(realtimeEnabled) }
            var rtOffsetInput by remember { mutableStateOf(realtimeOffsetYuan) }
            var lqtBalanceInput by remember { mutableStateOf(lqtBalance ?: "") }
            var lqtRtState by remember { mutableStateOf(lqtRealtimeEnabled) }
            var lqtRtOffsetInput by remember { mutableStateOf(lqtRealtimeOffsetYuan) }

            AlertDialogContent(
                title = { Text("修改显示余额") },
                text = {
                    DefaultColumn(scrollable = true) {
                        // ===== 零钱 =====
                        Text(
                            "零钱",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        AppearanceSettingsListItem(
                            modifier = Modifier.clickable { rtState = !rtState },
                            trailingContent = { Switch(checked = rtState, onCheckedChange = null) },
                            headlineContent = { Text("实时增减") },
                            supportingContent = { Text("显示 = 真实零钱 ± 金额，发红包后自动变化") }
                        )
                        if (rtState) {
                            OutlinedTextField(
                                value = rtOffsetInput,
                                onValueChange = { rtOffsetInput = it },
                                label = { Text("增减金额(元)，正加负减，可小数，如 10 或 -5.5") }
                            )
                        } else {
                            TextField(
                                value = balanceInput,
                                onValueChange = { balanceInput = it },
                                label = { Text("零钱固定余额 (留空不修改)") })
                        }
                        // ===== 零钱通 =====
                        Text(
                            "零钱通",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                        AppearanceSettingsListItem(
                            modifier = Modifier.clickable { lqtRtState = !lqtRtState },
                            trailingContent = { Switch(checked = lqtRtState, onCheckedChange = null) },
                            headlineContent = { Text("实时增减") },
                            supportingContent = { Text("显示 = 真实零钱通 ± 金额，发红包后自动变化") }
                        )
                        if (lqtRtState) {
                            OutlinedTextField(
                                value = lqtRtOffsetInput,
                                onValueChange = { lqtRtOffsetInput = it },
                                label = { Text("增减金额(元)，正加负减，可小数，如 10 或 -5.5") }
                            )
                        } else {
                            TextField(
                                value = lqtBalanceInput,
                                onValueChange = { lqtBalanceInput = it },
                                label = { Text("零钱通固定余额 (留空不修改)") })
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        realtimeEnabled = rtState
                        realtimeOffsetYuan = rtOffsetInput
                        if (!rtState) {
                            balance = if (!balanceInput.isBlank()) balanceInput else null
                        }
                        lqtRealtimeEnabled = lqtRtState
                        lqtRealtimeOffsetYuan = lqtRtOffsetInput
                        if (!lqtRtState) {
                            lqtBalance = if (!lqtBalanceInput.isBlank()) lqtBalanceInput else null
                        }
                        onDismiss()
                    }) { Text("保存") }
                },
                dismissButton = { TextButton(onDismiss) { Text("取消") } }
            )
        }
    }
}