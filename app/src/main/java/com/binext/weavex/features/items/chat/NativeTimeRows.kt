package com.binext.weavex.features.items.chat

import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** 微信负责原生时间。增强行只接管原生时间与其下方内容之间的间隔。 */
internal class NativeTimeRows {
    // 子控件持有父布局，不能让 map 的值经由 parent 强引用 key。
    private val rows = WeakHashMap<TextView, WeakReference<TextView>>()

    private val spare = WeakHashMap<TextView, WeakReference<TextView>>()

    fun obtain(native: TextView): TextView {
        detach(native)
        return spare.remove(native)?.get()?.takeIf { it.parent == null } ?: TextView(native.context)
    }

    fun attach(native: TextView, row: TextView): Boolean {
        if (native in rows) detach(native)
        val parent = native.parent as? ViewGroup ?: return false
        when (parent) {
            is LinearLayout -> {
                if (parent.orientation != LinearLayout.VERTICAL) return false
                val index = parent.indexOfChild(native)
                if (index < 0) return false
                parent.addView(row, index + 1, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
            is RelativeLayout -> {
                if (native.id == View.NO_ID || native.id == 0) return false
                // 没有明确的下方锚点时不可把文字叠在气泡上。
                val dependents = below(parent, native.id)
                if (dependents.isEmpty() && parent.childCount != 1) return false
                row.id = View.generateViewId()
                parent.addView(row, RelativeLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    addRule(RelativeLayout.BELOW, native.id)
                })
                rows[native] = WeakReference(row)
                dependents.forEach { anchor(it, row.id) }
                return true
            }
            else -> return false
        }
        rows[native] = WeakReference(row)
        return true
    }

    private fun below(parent: RelativeLayout, id: Int): List<View> = buildList {
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            val lp = child.layoutParams as? RelativeLayout.LayoutParams ?: continue
            if (lp.getRule(RelativeLayout.BELOW) == id) add(child)
        }
    }

    private fun anchor(child: View, id: Int) {
        val lp = child.layoutParams as RelativeLayout.LayoutParams
        lp.addRule(RelativeLayout.BELOW, id)
        child.layoutParams = lp
    }

    fun detach(native: TextView) {
        val row = rows.remove(native)?.get() ?: return
        val parent = row.parent as? ViewGroup ?: return
        if (parent is RelativeLayout) {
            below(parent, row.id).forEach { anchor(it, native.id) }
        }
        parent.removeView(row)
        row.text = null
        spare[native] = WeakReference(row)
    }

    fun clear() {
        rows.keys.toList().forEach(::detach)
        spare.clear()
    }
}
