package com.binext.weavex.features.items.payment

import android.content.SharedPreferences
import h.Hchat.hooks.items.payment.core.RedPacketSettings as Engine
import java.lang.reflect.Proxy

// 仅模拟 SharedPreferences。没有宿主、支付或网络调用。
fun main() {
    val data = mutableMapOf<String, Any>("templates" to "preserve", "bindings" to "preserve")
    var fail = false
    val editor = Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
        arrayOf(SharedPreferences.Editor::class.java)) { self, method, args ->
        when (method.name) {
            "putBoolean" -> { data[args[0] as String] = args[1]; self }
            "commit" -> !fail
            else -> error(method.name)
        }
    }
    val prefs = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
        arrayOf(SharedPreferences::class.java)) { _, method, args ->
        when (method.name) {
            "contains" -> data.containsKey(args[0])
            "getBoolean" -> data[args[0]] ?: args[1]
            "edit" -> editor
            else -> error(method.name)
        }
    } as SharedPreferences
    for (inner in listOf(false, true)) for (outer in listOf(false, true)) {
        data[Engine.KEY_ENABLE] = inner
        check(RedPacketSwitch.resolve(prefs) { outer } == (inner && outer))
    }
    check(!RedPacketSwitch.resolve(prefs) { error("legacy unavailable") })
    check(RedPacketSwitch.save(prefs, true))
    check(RedPacketSwitch.resolve(prefs) { false })
    check(RedPacketSwitch.save(prefs, false))
    check(!RedPacketSwitch.resolve(prefs) { true })
    fail = true
    check(!RedPacketSwitch.save(prefs, true))
    check(!RedPacketSwitch.resolve(prefs) { true })
    check(data["templates"] == "preserve" && data["bindings"] == "preserve")
    println("RedPacketSwitch OK")
}
