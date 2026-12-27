package com.binext.weavex.dexkit.cache

import com.binext.weavex.BuildConfig
import com.binext.weavex.constants.Preferences
import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.features.core.BaseFeature
import com.binext.weavex.preferences.WePrefs
import com.binext.weavex.utils.WeLogger
import com.binext.weavex.utils.fs.KnownPaths
import com.binext.weavex.utils.fs.createDirsSafe
import org.json.JSONException
import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption
import java.nio.file.Path
import kotlin.io.path.deleteIfExists
import kotlin.io.path.div
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * Dex 缓存管理器
 * 负责管理 Dex 查找结果的缓存，支持版本控制和增量更新。
 *
 * 缓存的 key → value 由各 [com.binext.weavex.dexkit.dsl.BaseDexDelegate] 直接提供
 */
object DexCacheManager {

    private const val TAG = "DexCacheManager"

    private const val CACHE_DIR_NAME = "dex_cache"
    private const val CACHE_FILE_SUFFIX = ".json"
    private const val KEY_HOST_VERSION = "host_version"

    private val cacheDir: Path by lazy {
        (KnownPaths.moduleData / CACHE_DIR_NAME).createDirsSafe()
    }

    fun init(currentVer: String) {
        val cachedVer = WePrefs.getString(KEY_HOST_VERSION)
        if (cachedVer != currentVer) {
            WeLogger.i(TAG, "host version changed: $cachedVer -> $currentVer, resetting all cache")
            clearAllCache()
            Preferences.noDexResolve = false
            WeLogger.i(TAG, "disabling NO_DEX_RESOLVE due to host version change")
        }

        WePrefs.putString(KEY_HOST_VERSION, currentVer)
    }

    enum class CacheStatus {
        VALID, MISSING, CORRUPT, READ_ERROR, HASH_CHANGED, INCOMPLETE
    }

    data class CacheRead(
        val status: CacheStatus,
        val descriptors: Map<String, Any> = emptyMap(),
    )

    /**
     * 区分存储故障、定位实现变化与缺少锚点。哈希变化时绝不恢复旧描述符；
     * 同哈希的部分缓存只恢复非空字符串委托。保留既有占位符语义。
     */
    fun readItemCache(item: IResolveDex): CacheRead {
        require(item is BaseFeature)
        val text = try {
            getCacheFile(item.name).readText()
        } catch (e: NoSuchFileException) {
            WeLogger.d(TAG, "cache not found for ${item.name}")
            return CacheRead(CacheStatus.MISSING)
        } catch (e: Exception) {
            WeLogger.e(TAG, "failed to read cache for ${item.displayName}", e)
            return CacheRead(CacheStatus.READ_ERROR)
        }

        val json = try {
            JSONObject(text)
        } catch (e: JSONException) {
            // 不在读取时删除：可能其他进程正完成重建，成功写入会原子替换旧文件。
            WeLogger.e(TAG, "invalid cache JSON for ${item.displayName}", e)
            return CacheRead(CacheStatus.CORRUPT)
        }

        val currentHash = calculateMethodHash(item)
        if (currentHash != null && json.opt("methodHash") != currentHash) {
            WeLogger.d(TAG, "resolveDex of ${item.displayName} changed")
            return CacheRead(CacheStatus.HASH_CHANGED)
        }

        val descriptors = buildMap<String, Any> {
            for (delegate in item.dexDelegates) {
                val raw = json.opt(delegate.key) ?: continue
                // 缺少锚点在现有写入格式中是空字符串；非字符串属于异常缓存，
                // 不得借用之前缺锚点的抑制记录跳过修复。
                if (raw !is String) {
                    WeLogger.w(TAG, "invalid descriptor type for ${item.displayName}:${delegate.key}")
                    return CacheRead(CacheStatus.CORRUPT)
                }
                if (raw.isNotBlank() && raw != "null") put(delegate.key, raw)
            }
        }
        val missing = item.dexDelegates.map { it.key }.filterNot(descriptors::containsKey)
        if (missing.isNotEmpty()) {
            WeLogger.d(TAG, "cache incomplete for ${item.displayName}, missing keys: $missing")
            return CacheRead(CacheStatus.INCOMPLETE, descriptors)
        }
        return CacheRead(CacheStatus.VALID, descriptors)
    }

    fun isItemCacheValid(item: IResolveDex): Boolean =
        readItemCache(item).status == CacheStatus.VALID

    /**
     * 在同一目录写独占临时文件，再原子替换目标。失败时保留旧文件，
     * 不把 I/O 故障当作已完成适配。不同进程不会共用临时文件名。
     */
    fun saveItemCache(item: IResolveDex): Boolean {
        require(item is BaseFeature)
        var temporary: Path? = null
        return try {
            val cacheFile = getCacheFile(item.name)
            val json = JSONObject()
            calculateMethodHash(item)?.let { json.put("methodHash", it) }
            json.put("timestamp", System.currentTimeMillis())
            item.collectDescriptors().forEach { (key, value) -> json.put(key, value) }

            val staged = Files.createTempFile(cacheFile.parent, ".dex-", ".tmp")
            temporary = staged
            staged.writeText(json.toString(2))
            Files.move(staged, cacheFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            WeLogger.d(TAG, "cache saved for: ${item.displayName}")
            true
        } catch (e: Exception) {
            WeLogger.e(TAG, "failed to save cache for: ${item.displayName}", e)
            false
        } finally {
            temporary?.let { runCatching { it.deleteIfExists() } }
        }
    }

    fun clearAllCache() {
        cacheDir.listDirectoryEntries("*$CACHE_FILE_SUFFIX").forEach { path ->
            path.deleteIfExists()
        }
        clearSuppressed()
        WeLogger.i(TAG, "all cache cleared")
    }

    // 旧版只有 displayName，缺少定位代码版本，不能安全迁移为有效抑制。
    // 保留原键供旧版本兼容，新键只在当前适配版本及定位实现一致时生效。
    private const val KEY_SUPPRESSED_ITEMS = "dex_adapt_suppressed_items"
    private const val KEY_SUPPRESSED_VERSION = "dex_adapt_suppressed_version"
    private const val KEY_SUPPRESSED_V2 = "dex_adapt_suppressed_v2"

    private fun suppressionKey(item: IResolveDex): String {
        val version = WePrefs.getString(KEY_HOST_VERSION).orEmpty()
        val hash = calculateMethodHash(item)?.let { "hash:$it" }
            ?: "build:${BuildConfig.VERSION_NAME}:${BuildConfig.VERSION_CODE}"
        return "$version\t${item.javaClass.name}\t$hash"
    }

    // DexResolver 并行适配多个功能；串行化同进程的读/改/写，避免覆盖其他记录。
    @Synchronized
    fun suppressItem(item: IResolveDex) {
        if (item !is BaseFeature) return
        val key = suppressionKey(item)
        if (key.startsWith("\t")) return
        val prefix = key.substringBeforeLast('\t') + "\t"
        val versionPrefix = key.substringBefore('\t') + "\t"
        val items = readSuppressed().filterTo(mutableSetOf()) {
            it.startsWith(versionPrefix) && !it.startsWith(prefix)
        }
        items.add(key)
        WePrefs.putString(KEY_SUPPRESSED_V2, items.joinToString("\n"))
        WeLogger.w(TAG, "adapted but still incomplete: ${item.displayName} ($key)")
    }

    @Synchronized
    fun isSuppressed(item: IResolveDex): Boolean =
        item is BaseFeature && suppressionKey(item) in readSuppressed()

    @Synchronized
    fun clearItemSuppression(item: IResolveDex) {
        val prefix = suppressionKey(item).substringBeforeLast('\t') + "\t"
        val items = readSuppressed()
        if (items.removeAll { it.startsWith(prefix) }) {
            WePrefs.putString(KEY_SUPPRESSED_V2, items.joinToString("\n"))
        }
    }

    @Synchronized
    fun clearSuppressed() {
        runCatching {
            WePrefs.putString(KEY_SUPPRESSED_ITEMS, "")
            WePrefs.putString(KEY_SUPPRESSED_VERSION, "")
            WePrefs.putString(KEY_SUPPRESSED_V2, "")
        }.onFailure { WeLogger.w(TAG, "clearSuppressed failed", it) }
    }

    private fun readSuppressed(): MutableSet<String> =
        WePrefs.getString(KEY_SUPPRESSED_V2).orEmpty()
            .lineSequence().filter { it.isNotBlank() }.toMutableSet()

    // ---------------------------------------------------------------------------

    private fun getCacheFile(path: String): Path =
        cacheDir / (path.replace("/", "_") + CACHE_FILE_SUFFIX)

    /**
     * 获取 resolveDex 方法编译时生成的哈希，用于检测实现变化。
     * 返回 null 表示编译期未注册该 item 的 hash（构建期生成器漏注册）：
     * 调用方必须降级处理（跳过 hash 比对），绝不允许因此抛异常崩微信。
     */
    private fun calculateMethodHash(item: IResolveDex): String? {
        val className = item.javaClass.name
        val hash = GeneratedMethodHashes.HASHES[className]
        if (hash.isNullOrBlank()) {
            WeLogger.e(
                TAG,
                "no method hash registered for item $className; " +
                        "hash-based invalidation disabled for it, falling back to key-completeness check only"
            )
            return null
        }
        return hash
    }
}
