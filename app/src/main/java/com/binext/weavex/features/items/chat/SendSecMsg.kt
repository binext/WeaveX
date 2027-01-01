package com.binext.weavex.features.items.chat

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Lock
import com.tencent.mm.pluginsdk.ui.chat.ChatFooter
import dev.ujhhgtg.reflekt.reflekt

import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.dexkit.dsl.dexMethod
import com.binext.weavex.features.api.core.models.MessageInfo
import com.binext.weavex.features.api.ui.WeChatInputBarMenuApi
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.features.core.Feature

import com.binext.weavex.features.items.chat.localizedChatString
import com.binext.weavex.preferences.WePrefs.Companion.prefOption
import com.binext.weavex.ui.content.AlertDialogContent
import com.binext.weavex.ui.content.TextButton
import com.binext.weavex.ui.content.m3.RadioButtonWidget
import com.binext.weavex.ui.content.m3.SegmentedColumn
import com.binext.weavex.ui.content.m3.TextFieldDialogWidget
import com.binext.weavex.ui.utils.showSettingsDialog
import com.binext.weavex.utils.android.showToast
import com.binext.weavex.utils.WeLogger

/**
 * 安全消息发送器。
 *
 * 在自己发出的文本消息入库前向 msgsource 合并
 * `<sec_msg_node><sfn>1</sfn><bubble-type>2</bubble-type></sec_msg_node>` 标记
 * (微信 8.0.72 已验证实现)。消息带标记入库后, doScene 组装发送请求时
 * MsgSource 即包含 sec_msg_node, 双方长按该消息时菜单只剩"删除"。
 *
 * 故意不带 fold-reduce 字段, 否则微信会把长文本折叠成"…更多信息";
 * "只剩删除"菜单由 sfn=1 / bubble-type=2 触发即可。
 *
 * 两种工作模式:
 * - 被动模式 (默认): 功能开启时, 所有自己发出的文本消息一律注入标记;
 * - 主动模式: 平时不注入; 长按发送按钮弹出输入栏菜单, 点击"发送安全消息"
 *   后模拟点击原生发送按钮 (保留引用、@ 等全部原生能力), 仅对这一次
 *   发送流程内入库的文本消息注入标记。
 *
 * 跨版本锚点 (8.0.65–8.0.77 混淆名各不相同, 不使用类名/方法名):
 * - 消息入库方法: MsgInfoStorage 中 "Error insert message msg:%s talker:%s"
 *   日志唯一 (8.0.72 为 h9.ta(f9, boolean), 其余版本名不同但签名一致);
 * - sec_msg_node 合并方法: MsgSourceHelper 中唯一的
 *   "(?s)<sec_msg_node[^>]*>.*?</sec_msg_node>" 正则字面量 (8.0.72 为 az0.ia.O,
 *   8.0.65 为 zt0.t9.N), 签名均为 static (msgInfo, String, boolean) -> void。
 */
@Feature(
    name = "安全消息发送",
    categories = ["聊天"],
    description = "在自己发出的文本消息 msgsource 中注入 sec_msg_node 标记，双方长按该消息只剩「删除」选项。被动模式：对所有发出的文本消息生效；主动模式：长按发送按钮或使用触发前缀，仅对特定消息生效"
)
object SendSecMsg : ClickableFeature(), IResolveDex {

    private const val TAG = "SendSecMsg"

    /** 被动模式: 所有自己发出的文本消息一律注入标记 */
    private const val MODE_PASSIVE = 0

    /** 主动模式 (长按发送): 长按发送按钮, 通过输入栏菜单主动发送 */
    private const val MODE_ACTIVE_MENU = 1

    /** 主动模式 (触发前缀): 以触发前缀开头的文本剥去前缀后注入标记 */
    private const val MODE_ACTIVE_PREFIX = 2

    private var mode by prefOption("sec_msg_mode", MODE_PASSIVE)
    private var triggerPrefix by prefOption("sec_msg_trigger_prefix", "#sec")

    // 不能带 fold-reduce 字段, 否则微信会把长文本折叠成"…更多信息"
    private const val SEC_XML = "<sec_msg_node><sfn>1</sfn><bubble-type>2</bubble-type></sec_msg_node>"

    // 发送与入库可能跨线程。仅消费本会话、本次发送的文本，避免失败后误标下一条普通消息。
    private data class Pending(val talker: String, val text: String, val started: Long)
    private val pending = java.util.concurrent.atomic.AtomicReference<Pending?>(null)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun markPending(text: String) {
        val token = Pending(com.binext.weavex.features.api.ui.WeCurrentConversationApi.value,
            text.trim(), android.os.SystemClock.elapsedRealtime())
        pending.set(token)
        main.postDelayed({ pending.compareAndSet(token, null) }, 10000L)
    }

    // 消息入库方法 (文本发送 NetSceneSendMsg 构造时调用)。
    // 8.0.79 = storage.f9.Nb(msgInfo, boolean) -> long（2 参，8.0.76 同族）；
    // 8.0.80 = storage.g9.a(msgInfo, boolean, boolean) -> long（3 参）。
    // 同一串的另两个候选是 1 参（g9.mc / g9.qc），故用 2..3 的区间：既排除 1 参候选，
    // 又保留旧版本兼容。hook 侧只读 args[0]，两种参数表都适用。
    private val methodInsertMessage by dexMethod {
        searchPackages("com.tencent.mm.storage")
        matcher {
            usingEqStrings("Error insert message msg:%s talker:%s")
            paramCount(3)  // 8.0.80：入库方法 2 参扩为 3 参 (f9,Z,Z)
            returnType("long")
        }
    }

    // MsgSourceHelper 合并方法: static (msgInfo, String secXml, boolean) -> void
    private val methodMergeSecNode by dexMethod {
        matcher {
            usingEqStrings("(?s)<sec_msg_node[^>]*>.*?</sec_msg_node>")
            paramCount(3)
            returnType("void")
        }
    }

    internal val showSendAction get() = isActive && mode == MODE_ACTIVE_MENU

    private val provider = WeChatInputBarMenuApi.IActionItemsProvider {
        if (mode != MODE_ACTIVE_MENU) return@IActionItemsProvider emptyList()

        listOf(
            WeChatInputBarMenuApi.ActionItem(
                id = "send_sec_msg",
                icon = MaterialSymbols.Outlined.Lock,
                label = ("发送安全消息"),
                onClick = { context, chatFooter ->
                    if (chatFooter.lastText.isBlank()) {
                        showToast(context, ("输入框内容为空"))
                        return@ActionItem
                    }

                    // 走用户点击发送键时的原生路径 (见 WeChatInputBarMenuApi.performSend),
                    // 保留引用、@ 等全部原生能力; 标记由异步入库流程消费
                    markPending(chatFooter.lastText)
                    runCatching { WeChatInputBarMenuApi.performSend(chatFooter) }.onFailure {
                        pending.set(null)
                        showToast(context, "发送按钮不可用，请返回会话重试")
                    }
                }
            )
        )
    }

    override fun onEnable() {
        methodInsertMessage.hookBefore {
            // 只读 args[0] 的前提是「这个重载一定有参数」。实测 8.0.80 会被同串的无参/少参
            // 重载命中，args 为空时 args[0] 直接抛 ArrayIndexOutOfBoundsException:
            // length=0; index=0，表现为「安全消息发送开不了」。所以一律走安全取值。
            val raw = args.getOrNull(0) ?: return@hookBefore
            val msgInfo = runCatching { MessageInfo(raw) }.getOrNull() ?: return@hookBefore

            // 只处理自己发送的文本消息 (isSend=1, type=1)
            if (msgInfo.isSend != 1 || msgInfo.typeCode != 1) return@hookBefore

            if (mode != MODE_PASSIVE) {
                val token = pending.get() ?: return@hookBefore
                if (android.os.SystemClock.elapsedRealtime() - token.started > 10000L ||
                    (token.talker.isNotEmpty() && token.talker != msgInfo.talker) ||
                    token.text != msgInfo.content.trim() || !pending.compareAndSet(token, null)
                ) return@hookBefore
            }

            // z=false: 只改内存 msgsource, 随入库方法写入
            runCatching { methodMergeSecNode.method.invoke(null, raw, SEC_XML, false) }
                .onFailure { WeLogger.w(TAG, "注入安全消息标记失败", it) }
        }

        WeChatInputBarMenuApi.methodSendMessage.hookBefore {
            if (mode != MODE_ACTIVE_PREFIX) return@hookBefore

            val chatFooter = runCatching {
                thisObject?.reflekt()?.firstField { type = ChatFooter::class }?.get() as? ChatFooter
            }.getOrNull() ?: return@hookBefore

            val text = chatFooter.lastText

            // 上一次置位可能未被消费 (发送失败), 先清除
            pending.set(null)
            val prefix = triggerPrefix.ifBlank { "#sec" }
            if (!text.startsWith(prefix)) return@hookBefore
            if (text.removePrefix(prefix).isBlank()) {
                result = null
                showToast(chatFooter.context, "请在触发前缀后输入正文")
                return@hookBefore
            }

            // 剥掉前缀, 原生发送剩余内容; 消息入库发生在该流程内, 同步消费标记
            chatFooter.lastText = text.removePrefix(prefix)
            markPending(chatFooter.lastText)
        }

        WeChatInputBarMenuApi.addProvider(provider)
    }

    override fun onDisable() {
        pending.set(null)
        WeChatInputBarMenuApi.removeProvider(provider)
    }

    override fun onClick(context: ComponentActivity) {
        showSettingsDialog(context) {
            var prefix by remember { mutableStateOf(triggerPrefix.ifBlank { "#sec" }) }
            var currentMode by remember { mutableIntStateOf(mode) }

            AlertDialogContent(
                title = { Text("安全消息发送") },
                text = {
                    SegmentedColumn(contentPadding = PaddingValues(0.dp)) {
                        item {
                            RadioButtonWidget(
                                iconPlaceholder = false,
                                title = "被动模式",
                                description = "功能开启时，对所有自己发出的文本消息生效",
                                selected = currentMode == MODE_PASSIVE,
                                onClick = {
                                    currentMode = MODE_PASSIVE
                                    mode = MODE_PASSIVE
                                },
                            )
                        }
                        item {
                            RadioButtonWidget(
                                iconPlaceholder = false,
                                title = "主动模式 (长按发送)",
                                description = "默认不生效；长按发送按钮点击「发送安全消息」，将当前输入框内容作为安全消息发送",
                                selected = currentMode == MODE_ACTIVE_MENU,
                                onClick = {
                                    currentMode = MODE_ACTIVE_MENU
                                    mode = MODE_ACTIVE_MENU
                                },
                            )
                        }
                        item {
                            RadioButtonWidget(
                                iconPlaceholder = false,
                                title = "主动模式 (触发前缀)",
                                description = "默认前缀 #sec。输入「${prefix}你好」后点发送，正文仅为「你好」。前缀须放在开头，可在下方修改。",
                                selected = currentMode == MODE_ACTIVE_PREFIX,
                                onClick = {
                                    currentMode = MODE_ACTIVE_PREFIX
                                    mode = MODE_ACTIVE_PREFIX
                                },
                            )
                        }
                        item(key = "trigger_prefix", animatedVisibility = currentMode == MODE_ACTIVE_PREFIX) {
                            TextFieldDialogWidget(
                                title = "触发前缀",
                                value = prefix,
                                onValueChange = {
                                    prefix = it.trim().ifBlank { "#sec" }
                                    triggerPrefix = prefix
                                },
                                dialogTitle = "触发前缀",
                                confirmLabel = "确定",
                                dismissLabel = "取消",
                            )
                        }
                    }
                },
                dismissButton = {
                    TextButton(onDismiss) { Text("关闭") }
                },
            )
        }
    }
}
