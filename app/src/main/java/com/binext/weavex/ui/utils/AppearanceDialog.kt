package com.binext.weavex.ui.utils

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import com.binext.weavex.utils.android.isDarkMode
import kotlin.math.roundToInt

/** 保留系统列表、正文和输入框的交互，为模块的原生弹窗统一外观。 */
internal class AppearanceDialogBuilder(context: Context) : AlertDialog.Builder(
    context,
    if (context.isDarkMode) android.R.style.Theme_Material_Dialog_Alert
    else android.R.style.Theme_Material_Light_Dialog_Alert,
) {
    override fun show(): AlertDialog {
        val dialog = create()
        dialog.show()
        val window = dialog.window ?: return dialog
        val dark = dialog.context.isDarkMode
        val density = dialog.context.resources.displayMetrics.density
        val insets = Rect()
        window.decorView.background?.getPadding(insets)
        val card = GradientDrawable().apply {
            cornerRadius = 24 * density
            setColor(if (dark) 0xFF1A1D24.toInt() else Color.WHITE)
            setStroke(density.roundToInt().coerceAtLeast(1), if (dark) 0x26FFFFFF else 0x191C1C1E)
        }
        window.setBackgroundDrawable(InsetDrawable(card, insets.left, insets.top, insets.right, insets.bottom))
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(
            if (dark) 0xFFD2D4DA.toInt() else 0xFF565961.toInt(),
        )
        val actionColor = if (dark) 0xFF92DAB6.toInt() else 0xFF087642.toInt()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(actionColor)
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(actionColor)
        return dialog
    }
}
