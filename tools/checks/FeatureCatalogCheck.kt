package com.binext.weavex.features

// 与 FeatureIds.kt、FeatureCatalog.kt 一起编译。第一个参数为按旧扫描规则得到的类名和名称 TSV。
fun main(args: Array<String>) {
    val declarations = java.io.File(args.single()).readLines().map { line ->
        line.substringBefore('\t') to line.substringAfter('\t').substringBefore('\t')
    }
    val ordered = FeatureCatalog.resolve(declarations.reversed())
    check(ordered.map(FeatureCatalog::qualifiedName) == declarations.map { it.first })
    val first = ordered.first()
    val second = ordered[1]
    fun reject(entry: FeatureCatalog.Entry) {
        check(runCatching { FeatureCatalog.resolve(declarations, listOf(entry) + ordered.drop(1)) }.isFailure)
    }
    reject(first.copy(id = ""))
    reject(first.copy(id = second.id))
    reject(first.copy(id = "wx.0000"))
    reject(first.copy(order = second.order))
    reject(first.copy(legacyName = second.legacyName))
    reject(first.copy(legacyName = "脚本引擎 (Python)"))
    reject(first.copy(source = second.source))
    check(runCatching { FeatureCatalog.resolve(declarations.drop(1)) }.isFailure)
    check(runCatching { FeatureCatalog.resolve(declarations + ("other" to "额外功能")) }.isFailure)
    println("FeatureCatalog OK, ${ordered.size} declarations in baseline order")
}
