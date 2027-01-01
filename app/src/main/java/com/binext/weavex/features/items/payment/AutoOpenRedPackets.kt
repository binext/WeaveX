package com.binext.weavex.features.items.payment

import android.annotation.SuppressLint
import android.content.Context
import androidx.activity.ComponentActivity
import com.binext.weavex.utils.HostInfo
import h.Hchat.hooks.items.payment.core.AutoRedPacketFeature
import h.Hchat.ui.SettingsUI
import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.dexkit.dsl.dexClass
import com.binext.weavex.dexkit.dsl.dexMethod
import com.binext.weavex.features.core.Feature
import com.binext.weavex.features.core.ClickableFeature
import com.binext.weavex.preferences.WePrefs
import com.binext.weavex.utils.android.showToast
import java.util.concurrent.ConcurrentHashMap

@SuppressLint("DiscouragedApi")
@Feature(name = "自动抢红包", categories = ["红包与支付"], description = "监听消息并自动拆开红包")
object AutoOpenRedPackets : ClickableFeature(), IResolveDex {

    private const val TAG = "AutoOpenRedPackets"

    private val classReceiveLuckyMoney by dexClass {
        matcher {
            methods {
                add {
                    name = "<init>"
                    usingEqStrings("MicroMsg.NetSceneReceiveLuckyMoney")
                }
            }
        }
    }
    private val classOpenLuckyMoney by dexClass {
        matcher {
            methods {
                add {
                    name = "<init>"
                    usingEqStrings("MicroMsg.NetSceneOpenLuckyMoney")
                }
            }
        }
    }
    private val methodReceiveOnGYNetEnd by dexMethod {
        matcher {
            declaredClass(classReceiveLuckyMoney.clazz)
            name = "onGYNetEnd"
            paramCount = 3
        }
    }
    private val methodOpenOnGYNetEnd by dexMethod {
        matcher {
            declaredClass(classOpenLuckyMoney.clazz)
            name = "onGYNetEnd"
            paramCount = 3
        }
    }

    private val currentRedPacketMap = ConcurrentHashMap<String, RedPacketInfo>()

    private var packetNotif by WePrefs.prefOption("red_packet_notification", false)
    private var packetSelf by WePrefs.prefOption("red_packet_self", false)
    private var packetUseWhitelist by WePrefs.prefOption("red_packet_use_whitelist", false)
    private var packetWhitelist by WePrefs.prefOption("red_packet_whitelist", emptySet())
    private var packetBlacklist by WePrefs.prefOption("red_packet_blacklist", emptySet())
    private var packetDelayCustom by WePrefs.prefOption("red_packet_delay_custom", "0")
    private var packetDelayRandomRange by WePrefs.prefOption("red_packet_delay_random_range", "300")
    private var packetAutoReply by WePrefs.prefOption("red_packet_auto_reply", "")

    // ── 新增：私聊/群聊分离延迟配置 ─────────────────────────────────────────────────
    private var packetDelayMinPrivate by WePrefs.prefOption("red_packet_delay_min_private", "200")
    private var packetDelayMaxPrivate by WePrefs.prefOption("red_packet_delay_max_private", "500")
    private var packetDelayMinGroup by WePrefs.prefOption("red_packet_delay_min_group", "300")
    private var packetDelayMaxGroup by WePrefs.prefOption("red_packet_delay_max_group", "800")

    // ── 极速模式 ──────────────────────────────────────────────────────────────────
    private var packetSpeedMode by WePrefs.prefOption("red_packet_speed_mode", false)

    // ── 去重与重试 ────────────────────────────────────────────────────────────────
    private val processedSendIds = ConcurrentHashMap.newKeySet<String>()
    private val retryCountMap = ConcurrentHashMap<String, Int>()
    private const val MAX_RETRIES = 3
    private const val MIN_DELAY_MS = 100L // 内置最小延迟保护

    private data class RedPacketInfo(
        val sendId: String,
        val nativeUrl: String,
        val talker: String,
        val msgType: Int,
        val channelId: Int,
        val headImg: String = "",
        val nickName: String = "",
        /** 这个红包是不是自己发的：自己发的红包即使被抢（「抢自己的红包」开启）也不自动回复、不计入统计。 */
        val isSelfSender: Boolean = false,
    )

    // 启动和功能生命周期只回读。旧外层值不得写回引擎、覆盖用户的关闭操作。
    internal override val savedSelection: Boolean
        get() = runCatching {
            RedPacketSwitch.enabled(RedPacketSwitch.preferences(HostInfo.application))
        }.getOrDefault(false)

    override fun onDisable() {
        currentRedPacketMap.clear()
        processedSendIds.clear()
        retryCountMap.clear()
    }

    override fun onClick(context: ComponentActivity) {
        // 打开模板引擎的完整设置页（多模板/按群绑定/关键词/通知/回复等）。
        val opened = runCatching {
            SettingsUI.showFeature(context, AutoRedPacketFeature.ID)
        }.getOrDefault(false)
        if (!opened) {
            // 引擎设置页依赖模板引擎完成加载；刚启动时可能还没就绪，给出明确提示而不是「点了没反应」。
            showToast("自动抢红包设置页还没准备好，请稍后重试（或重启微信）")
        }
    }

    override fun onBeforeToggle(newState: Boolean, context: Context): Boolean {
        RedPacketSwitch.request(context, newState)
        return false
    }
}
