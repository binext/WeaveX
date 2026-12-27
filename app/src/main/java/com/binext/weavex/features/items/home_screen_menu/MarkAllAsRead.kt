package com.binext.weavex.features.items.home_screen_menu

import de.robv.android.xposed.XC_MethodHook
import com.binext.weavex.features.api.core.WeConversationApi
import com.binext.weavex.features.api.ui.WeHomeScreenPopupMenuApi
import com.binext.weavex.features.core.Feature
import com.binext.weavex.features.core.SwitchFeature
import com.binext.weavex.ui.utils.CheckCircleIcon
import com.binext.weavex.utils.android.showToast

@Feature(name = "清空未读", categories = ["首页右上角菜单"], description = "在首页右上角菜单添加「清空未读」选项")
object MarkAllAsRead : SwitchFeature(), WeHomeScreenPopupMenuApi.IMenuItemsProvider {

    override fun onEnable() {
        WeHomeScreenPopupMenuApi.addProvider(this)
    }

    override fun onDisable() {
        WeHomeScreenPopupMenuApi.removeProvider(this)
    }

    override fun getMenuItems(param: XC_MethodHook.MethodHookParam): List<WeHomeScreenPopupMenuApi.MenuItem> {
        return listOf(
            WeHomeScreenPopupMenuApi.MenuItem(
                777012, "清空未读", CheckCircleIcon
            ) {
                WeConversationApi.markAllAsRead()
                showToast("已将全部未读消息标为已读")
            }
        )
    }
}
