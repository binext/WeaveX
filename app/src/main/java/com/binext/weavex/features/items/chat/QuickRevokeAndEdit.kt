package com.binext.weavex.features.items.chat

import android.content.Context
import android.view.View
import android.view.inputmethod.InputMethodManager
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Edit
import dev.ujhhgtg.reflekt.reflekt
import com.binext.weavex.features.api.core.WeMessageApi
import com.binext.weavex.features.api.core.models.MessageInfo
import com.binext.weavex.features.api.core.models.MessageType
import com.binext.weavex.features.api.ui.WeChatMessageContextMenuApi
import com.binext.weavex.features.api.ui.WeCurrentConversationApi
import com.binext.weavex.features.core.Feature
import com.binext.weavex.features.core.SwitchFeature
import com.binext.weavex.ui.utils.EditIcon
import com.binext.weavex.utils.android.getSystemService
import com.binext.weavex.utils.now
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@Feature(name = "一键撤回并重新编辑", categories = ["聊天"], description = "向消息长按菜单添加菜单项, 可快捷撤回消息并将文本内容加入输入框")
object QuickRevokeAndEdit : SwitchFeature(), WeChatMessageContextMenuApi.IMenuItemsProvider {

    override fun onEnable() {
        WeChatMessageContextMenuApi.addProvider(this)
    }

    override fun onDisable() {
        WeChatMessageContextMenuApi.removeProvider(this)
    }

    fun isSupported(msgInfo: MessageInfo): Boolean {
        return msgInfo.type?.isText == true && msgInfo.isSelfSender && now() - Instant.fromEpochMilliseconds(msgInfo.createTime) <= 2.minutes
    }

    override fun getMenuItems(): List<WeChatMessageContextMenuApi.MenuItem> {
        return listOf(
            WeChatMessageContextMenuApi.MenuItem(
                777016, "编辑", EditIcon, MaterialSymbols.Outlined.Edit,
                isSupported = { isSupported(it) },
                // revokes then loads one message's text into the input box; single-message only
                multiSelect = WeChatMessageContextMenuApi.MultiSelectSupport.Unsupported
            ) { view, _, msgInfo ->
                quickRevokeAndEdit(view.context, msgInfo)
            }
        )
    }

    fun quickRevokeAndEdit(context: Context, msgInfo: MessageInfo) {
        val chatFooter = WeCurrentConversationApi.chatFooter
        if (chatFooter == null || !chatFooter.isAttachedToWindow || WeCurrentConversationApi.value != msgInfo.talker) {
            com.binext.weavex.utils.android.showToast(context, "当前会话输入框未就绪，请重新进入会话")
            return
        }
        val text = if (msgInfo.type == MessageType.QUOTE) msgInfo.quoteMsgActualContent else msgInfo.actualContent
        if (text.isNullOrBlank() || chatFooter.lastText.isNotEmpty()) {
            com.binext.weavex.utils.android.showToast(context, "请确认消息可编辑，且输入框没有草稿")
            return
        }
        // 先验证原文能够写回，再发起撤回，避免输入控件不兼容时丢失内容。
        chatFooter.setMode(1)
        chatFooter.lastText = text
        if (chatFooter.lastText.isBlank() || !WeMessageApi.revokeMsg(msgInfo)) {
            com.binext.weavex.utils.android.showToast(context, "未能发起撤回，请检查原消息")
            return
        }
        if (msgInfo.type == MessageType.QUOTE) {
            runCatching {
                val quote = msgInfo.toQuoteMessage() ?: return@runCatching
                WeMessageApi.setReferringMessage(
                    chatFooter, WeMessageApi.getMsgInfoInstanceByMsgSvrId(quote.svrid, msgInfo.talker)
                )
            }.onFailure { com.binext.weavex.utils.android.showToast(context, "已填入正文，原引用未恢复") }
        }
        val etView = runCatching {
            val editor = chatFooter.reflekt().invokeMethod("getToSendEt") ?: return@runCatching null
            editor.reflekt().firstMethod { returnType = View::class }.invoke() as? View
        }.getOrNull() ?: return
        etView.requestFocus()
        val im = context.getSystemService<InputMethodManager>()
        etView.post {
            im.showSoftInput(etView, 0)
        }
    }
}
