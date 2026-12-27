package h.Hchat

/**
 * 上游 h.Hchat.BuildConfig（AGP 生成类）的 WCX 兼容层：
 * 上游代码按编译期常量引用模块包名/版本号，WCX 的模块包名不同，这里统一转发
 * com.binext.weavex.BuildConfig。字段语义与上游一致。
 */
object BuildConfig {
    val APPLICATION_ID: String = com.binext.weavex.BuildConfig.APPLICATION_ID
    val VERSION_CODE: Int = com.binext.weavex.BuildConfig.VERSION_CODE
    val VERSION_NAME: String = com.binext.weavex.BuildConfig.VERSION_NAME
}
