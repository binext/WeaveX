package com.binext.weavex.loader.startup

import com.binext.weavex.loader.abc.IHookBridge
import com.binext.weavex.loader.abc.ILoaderService

object StartupInfo {

    lateinit var loaderService: ILoaderService
    var hookBridge: IHookBridge? = null

    /** 模块 APK 路径（资源注入用）。 */
    val modulePath: String
        get() = runCatching { com.binext.weavex.utils.HostInfo.appInfo.sourceDir }.getOrDefault("")
}
