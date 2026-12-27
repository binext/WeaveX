package com.binext.weavex.features.api.ui

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Looper
import android.view.View
import android.widget.BaseAdapter
import android.widget.ListView
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.isGone
import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.dexkit.dsl.DexMethodDelegate
import com.binext.weavex.dexkit.dsl.dexMethod
import com.binext.weavex.features.core.ApiFeature
import com.binext.weavex.features.core.Feature

import com.binext.weavex.ui.utils.findViewByChildIndexes
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.android.runOnUiThread
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.CopyOnWriteArrayList

@Feature(
    name = "会话列表 View 绑定监听服务",
    categories = ["API"],
    description = "提供会话列表 View 绑定监听能力"
)
object WeConversationListViewApi : ApiFeature(), IResolveDex {

    data class BindContext(
        val position: Int,
        val itemCount: Int,
        val previousConversation: Any?,
        val nextConversation: Any?,
        val listView: ListView? = null,
        val isRecycler: Boolean = false,
    )

    fun interface IBindViewListener {
        fun onBind(param: de.robv.android.xposed.XC_MethodHook.MethodHookParam, row: View, conversation: Any, context: BindContext)
    }

    private const val TAG = "WeConversationListViewApi"

    private val listeners = CopyOnWriteArrayList<IBindViewListener>()
    private var latestAdapter: WeakReference<BaseAdapter>? = null
    private var latestListView: WeakReference<ListView>? = null
    private var latestRecyclerAdapter: WeakReference<Any>? = null
    private var latestRecyclerNotify: Method? = null
    // 主线程绑定期间允许宿主重置真实背景，避免拦截正常的 RecyclerView 复用。
    private val recyclerBindingRows = IdentityHashMap<View, Int>()
    internal fun isRecyclerBindingRow(row: View): Boolean = recyclerBindingRows.containsKey(row)

    private data class RecyclerAccess(
        val conversationField: Field,
        val count: Method,
        val getItem: Method,
        val notify: Method,
    )

    // 仅主线程访问；同一 Adapter / 数据项类型只解析一次反射字段。
    private val recyclerAccess = mutableMapOf<Pair<Class<*>, Class<*>>, RecyclerAccess?>()

    private val methodLegacyGetView by dexMethod(allowFailure = true) {
        // 8.0.80 适配：ConversationWithCacheAdapter 的 TAG 已从该 Adapter 移走，且 Adapter 本身
        // 迁到 cp5 包（不在 ui.conversation 下），原 searchPackages 会把它整体过滤掉。
        // 现在靠 getView 日志串（全 APK 唯一）+ 完整签名约束定位，不再限制包名。
        matcher {
            name = "getView"
            paramTypes("int", "android.view.View", "android.view.ViewGroup")
            returnType = "android.view.View"
            usingEqStrings(
                "Get Item duplicated: positionMaps: %s username [%s, %d] Map: %s datas: %d",
            )
        }
    }
    private val methodMvvmGetView by dexMethod {
        matcher {
            declaredClass {
                usingEqStrings(
                    "MicroMsg.ConversationAdapter.MvvmConversationAdapter",
                    "Get Item duplicated: positionMaps: %s username [%s, %d] Map: %s datas: %d",
                )
            }
            name = "getView"
            paramTypes("int", "android.view.View", "android.view.ViewGroup")
            returnType = "android.view.View"
        }
    }

    // 已核实 8.0.80 (3220) / 8.0.81 (3240)：MainUI 在 ListView 与 RecyclerView 两条路径间选择。
    // RecyclerView 的会话转换器在完整绑定后返回 void，不调用传统 getView。
    private val methodRecyclerBind by dexMethod(allowFailure = true) {
        matcher {
            paramTypes(null, null, "int", "int", "boolean", "java.util.List")
            returnType = "void"
            usingEqStrings("holder", "item", "itemView", "GROUP_KEY_TOP", "viewWrapper")
        }
    }

    override fun onEnable() {
        val hooked = mutableSetOf<Method>()
        listOf(methodLegacyGetView, methodMvvmGetView).forEach { delegate ->
            if (!delegate.isPlaceholder && hooked.add(delegate.method)) {
                hookBinding(delegate)
            }
        }
        if (!methodRecyclerBind.isPlaceholder) installRecyclerBinding(methodRecyclerBind.method)
        else WeLogger.i(TAG, "RecyclerView binding target unavailable")
    }

    fun addListener(listener: IBindViewListener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener)
        }
    }

    fun removeListener(listener: IBindViewListener) {
        val removed = listeners.remove(listener)
        WeLogger.i(TAG, "listener remove ${if (removed) "succeeded" else "failed"}, current listener count: ${listeners.size}")
    }

    fun refresh() {
        runOnUiThread {
            latestRecyclerAdapter?.get()?.let { recycler ->
                val notify = latestRecyclerNotify ?: return@runOnUiThread
                try {
                    notify.invoke(recycler)
                } catch (error: ReflectiveOperationException) {
                    WeLogger.w(TAG, "RecyclerView refresh failed", error)
                }
                return@runOnUiThread
            }
            val adapter = latestAdapter?.get() ?: return@runOnUiThread
            val listView = latestListView?.get()
            if (listView != null && listView.adapter !== adapter) return@runOnUiThread
            dividerCoordinator.applyListView(listView)
            adapter.notifyDataSetChanged()
        }
    }

    fun setDividerHidden(owner: Any, hidden: Boolean) {
        dividerCoordinator.setHidden(owner, hidden)
        refresh()
    }

    fun setRowDividerHidden(owner: Any, row: View, hidden: Boolean) {
        dividerCoordinator.setRowHidden(owner, row, hidden)
        dividerCoordinator.apply(row, latestListView?.get())
    }

    fun removeDividerOwner(owner: Any) {
        dividerCoordinator.removeOwner(owner)
        refresh()
    }

    private fun hookBinding(method: DexMethodDelegate) {
        if (method.isPlaceholder) return
        method.hookAfter {
            // 8.0.77 加固: 异步绑定路径上 result/thisObject 可能为 null, 直接放行避免 NPE 刷日志
            val row = result as? View ?: return@hookAfter
            val adapter = thisObject as? BaseAdapter ?: return@hookAfter
            val position = args[0] as? Int ?: return@hookAfter
            val conversation = adapter.getItem(position) ?: return@hookAfter
            val count = adapter.count
            val list = args[2] as? ListView
            val bindContext = BindContext(
                position = position,
                itemCount = count,
                previousConversation = if (position > 0) adapter.getItem(position - 1) else null,
                nextConversation = if (position + 1 < count) adapter.getItem(position + 1) else null,
                listView = list,
            )
            latestRecyclerAdapter = null
            latestRecyclerNotify = null
            if (latestAdapter?.get() !== adapter) latestAdapter = WeakReference(adapter)
            list?.let { listView ->
                if (latestListView?.get() !== listView) latestListView = WeakReference(listView)
            }

            dispatchBinding(this, row, conversation, bindContext)
            dividerCoordinator.apply(row, latestListView?.get())
        }
    }

    private fun installRecyclerBinding(method: Method) {
        // holder.itemView 为公共字段；Adapter 字段按其接口能力辨认，避免写死混淆名。
        val holderClass = method.parameterTypes[0]
        val holderFields = holderClass.fields.filterNot { Modifier.isStatic(it.modifiers) }
        val rowField = holderFields.singleOrNull {
            it.name == "itemView" && View::class.java.isAssignableFrom(it.type)
        }
        val adapterField = holderFields.singleOrNull { field ->
            val methods = field.type.methods
            methods.any { it.name == "getItemCount" && it.parameterCount == 0 &&
                it.returnType == Int::class.javaPrimitiveType } &&
                methods.any { it.name == "notifyDataSetChanged" && it.parameterCount == 0 }
        }
        if (rowField == null || adapterField == null) {
            WeLogger.w(TAG, "RecyclerView holder fields not uniquely identified: ${holderClass.name}")
            return
        }
        val bindingKey = "wcx.conversation.recycler.bindingRow"
        registerUnhook(XposedBridge.hookMethod(method, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) = executeHookAction(param) {
                if (Looper.myLooper() != Looper.getMainLooper() || listeners.isEmpty()) return@executeHookAction
                val holder = args[0] ?: return@executeHookAction
                val row = rowField.get(holder) as? View ?: return@executeHookAction
                setObjectExtra(bindingKey, row)
                recyclerBindingRows[row] = (recyclerBindingRows[row] ?: 0) + 1
            }

            override fun afterHookedMethod(param: MethodHookParam) = executeHookAction(param) {
                // 即使宿主绑定抛异常或提前返回，也先释放绑定标记。
                (getObjectExtra(bindingKey) as? View)?.let { row ->
                    val depth = recyclerBindingRows[row] ?: 0
                    if (depth <= 1) recyclerBindingRows.remove(row) else recyclerBindingRows[row] = depth - 1
                    setObjectExtra(bindingKey, null)
                }
                if (hasThrowable() || Looper.myLooper() != Looper.getMainLooper()) return@executeHookAction
                // 参数 2 是实际绑定位置；第二个 int 不是会话位置。
                val holder = args[0] ?: return@executeHookAction
                val item = args[1] ?: return@executeHookAction
                val position = args[2] as? Int ?: return@executeHookAction
                val row = rowField.get(holder) as? View ?: return@executeHookAction
                // 宿主遇到无会话 holder 时会提前返回；不要给空行套用卡片。
                if (row.tag == null) return@executeHookAction
                val adapter = adapterField.get(holder) ?: return@executeHookAction
                val access = resolveRecyclerAccess(adapter.javaClass, item.javaClass) ?: return@executeHookAction
                latestAdapter = null
                latestListView = null
                if (latestRecyclerAdapter?.get() !== adapter) latestRecyclerAdapter = WeakReference(adapter)
                latestRecyclerNotify = access.notify
                if (listeners.isNotEmpty()) {
                    val conversation = access.conversationField.get(item)
                    val count = access.count.invoke(adapter) as? Int
                    if (conversation != null && count != null && position in 0 until count) {
                        val context = BindContext(
                            position = position,
                            itemCount = count,
                            previousConversation = if (position > 0) readRecyclerNeighbor(access.getItem, adapter, position - 1) else null,
                            nextConversation = if (position + 1 < count) readRecyclerNeighbor(access.getItem, adapter, position + 1) else null,
                            isRecycler = true,
                        )
                        dispatchBinding(this, row, conversation, context)
                    }
                }
                dividerCoordinator.apply(row, null)
            }
        }))
    }

    private fun readRecyclerNeighbor(getItem: Method, adapter: Any, position: Int): Any? =
        try {
            getItem.invoke(adapter, position)
        } catch (_: ReflectiveOperationException) {
            // 邻行可能在列表更新时短暂不存在，当前行仍然可以独立美化。
            null
        }

    private fun resolveRecyclerAccess(adapter: Class<*>, item: Class<*>): RecyclerAccess? {
        val key = adapter to item
        if (recyclerAccess.containsKey(key)) return recyclerAccess[key]
        val methods = adapter.methods
        val getItem = methods.singleOrNull {
            it.name == "getItem" && it.parameterCount == 1 && it.parameterTypes[0] == Int::class.javaPrimitiveType &&
                !it.isBridge && it.returnType != Any::class.java && !it.returnType.isPrimitive
        }
        val count = methods.singleOrNull {
            it.name == "getCount" && it.parameterCount == 0 && it.returnType == Int::class.javaPrimitiveType
        }
        val notify = methods.singleOrNull {
            it.name == "notifyDataSetChanged" && it.parameterCount == 0
        }
        // 会话数据包装项的唯一字段与 Adapter.getItem(int) 的具体返回类型相同。
        val conversation = getItem?.let { getter ->
            item.fields.singleOrNull { !Modifier.isStatic(it.modifiers) && it.type == getter.returnType }
        }
        val access = if (getItem != null && count != null && notify != null && conversation != null) {
            RecyclerAccess(conversation, count, getItem, notify)
        } else {
            WeLogger.w(TAG, "RecyclerView data access not uniquely identified: adapter=${adapter.name}, item=${item.name}")
            null
        }
        recyclerAccess[key] = access
        return access
    }

    private fun dispatchBinding(param: de.robv.android.xposed.XC_MethodHook.MethodHookParam, row: View, conversation: Any, context: BindContext) {
        for (listener in listeners) {
            try {
                listener.onBind(param, row, conversation, context)
            } catch (error: Exception) {
                WeLogger.e(TAG, "listener ${listener.javaClass.name} threw", error)
            }
        }
    }

    @Suppress("ClassName")
    private object dividerCoordinator {
        private data class RowDividerState(val originalVisibility: Int)
        private data class ListDividerState(
            val originalDivider: Drawable?,
            val originalDividerHeight: Int,
            val moduleDivider: ColorDrawable,
        )

        private val hiddenOwners = Collections.synchronizedSet(
            Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()),
        )
        private val rowStates = WeakHashMap<View, RowDividerState>()
        private val rowHiddenOwners = WeakHashMap<View, MutableSet<Any>>()
        private val listStates = WeakHashMap<ListView, ListDividerState>()

        fun setHidden(owner: Any, hidden: Boolean) {
            if (hidden) hiddenOwners.add(owner) else hiddenOwners.remove(owner)
        }

        fun setRowHidden(owner: Any, row: View, hidden: Boolean) {
            val owners = rowHiddenOwners[row]
            if (hidden) {
                (owners ?: Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()).also {
                    rowHiddenOwners[row] = it
                }).add(owner)
            } else {
                owners?.remove(owner)
                if (owners != null && owners.isEmpty()) rowHiddenOwners.remove(row)
            }
        }

        fun removeOwner(owner: Any) {
            hiddenOwners.remove(owner)
            val iterator = rowHiddenOwners.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                entry.value.remove(owner)
                if (entry.value.isEmpty()) iterator.remove()
            }
        }

        fun apply(row: View, listView: ListView?) {
            applyRowDivider(row)
            applyListView(listView)
        }

        fun applyListView(listView: ListView?) {
            listView ?: return
            if (hiddenOwners.isNotEmpty()) {
                val state = listStates.getOrPut(listView) {
                    ListDividerState(listView.divider, listView.dividerHeight, Color.TRANSPARENT.toDrawable())
                }
                if (listView.divider !== state.moduleDivider) listView.divider = state.moduleDivider
                if (listView.dividerHeight != 0) listView.dividerHeight = 0
            } else {
                val state = listStates.remove(listView) ?: return
                if (listView.divider === state.moduleDivider) {
                    listView.divider = state.originalDivider
                    listView.dividerHeight = state.originalDividerHeight
                }
            }
        }

        private fun applyRowDivider(row: View) {
            val divider: View = row.findViewByChildIndexes<View>(0, 1, 1, 1)
                ?: row.findViewByChildIndexes<View>(0, 1, 1)
                ?: return
            if (isHidden(row)) {
                rowStates.getOrPut(divider) { RowDividerState(divider.visibility) }
                if (divider.visibility != View.GONE) divider.visibility = View.GONE
            } else {
                val state = rowStates.remove(divider) ?: return
                if (divider.isGone) divider.visibility = state.originalVisibility
            }
        }

        private fun isHidden(row: View): Boolean =
            hiddenOwners.isNotEmpty() || rowHiddenOwners[row]?.isNotEmpty() == true
    }
}
