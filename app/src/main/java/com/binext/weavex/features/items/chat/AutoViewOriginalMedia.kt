package com.binext.weavex.features.items.chat

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.binext.weavex.dexkit.abc.IResolveDex
import com.binext.weavex.dexkit.dsl.dexMethod
import com.binext.weavex.features.core.Feature
import com.binext.weavex.features.core.SwitchFeature
import com.binext.weavex.utils.HostInfo
import com.binext.weavex.utils.WeLogger
import org.luckypray.dexkit.DexKitBridge
import java.util.WeakHashMap

@Feature(name = "自动查看原图", categories = ["媒体与文件"], description = "在打开图片和视频时自动点击查看原图")
object AutoViewOriginalMedia : SwitchFeature(), IResolveDex {

    private const val TAG = "AutoViewOriginalMedia"

    /** 原图 / 原视频按钮的文案（中英文都认），只在本页面视图树内匹配。 */
    private val IMAGE_BUTTON_KEYWORDS = listOf("查看原图", "Full Image")
    private val VIDEO_BUTTON_KEYWORDS = listOf("查看原视频", "View Full Video", "Original quality")
    private val BUTTON_KEYWORDS = IMAGE_BUTTON_KEYWORDS + VIDEO_BUTTON_KEYWORDS

    /** 命中即节流：这两个方法在图片查看页每切一张图都会触发。 */
    @Volatile
    private var lastHitAt = 0L

    private const val CLICK_THROTTLE_MS = 1200L
    private const val GALLERY_CLASS = "com.tencent.mm.ui.chatting.gallery.ImageGalleryUI"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lastImageClicks = WeakHashMap<Activity, ImageClick>()

    private class ImageClick(val page: Int, val time: Long)

    // 只绑定已逐项核对的 3220 / 3240 操作层。
    private val galleryImageControls by lazy {
        val v81 = HostInfo.versionCode == 3240L
        if (!v81 && HostInfo.versionCode != 3220L) return@lazy null
        runCatching {
            GalleryImageControls(HostInfo.application.classLoader.loadClass(GALLERY_CLASS), v81)
        }.onFailure { WeLogger.w(TAG, "读取图片预览的原图控件失败", it) }.getOrNull()
    }

    private class GalleryImageControls(gallery: Class<*>, v81: Boolean) {
        val updateOverlay = gallery.getDeclaredMethod(if (v81) "h8" else "M7", Int::class.javaPrimitiveType)
        private val currentPage = gallery.getDeclaredMethod(if (v81) "Q8" else "v8")
        private val footerButton = gallery.getDeclaredField(if (v81) "Q1" else "O1")
        private val videoFooterButton = gallery.getDeclaredField(if (v81) "Q" else "P")
        private val overlays = gallery.getDeclaredField(if (v81) "s3" else "q3")
        private val overlayAt = overlays.type.getDeclaredMethod("e", Int::class.javaPrimitiveType)
        private val binding = overlayAt.returnType.getDeclaredField("a")
        private val imageFooter = binding.type.getDeclaredField("u")
        private val overlayButton = imageFooter.type.getDeclaredField("b")
        private val videoControls = binding.type.getDeclaredField("v")
        private val videoOverlayButton = videoControls.type.getDeclaredField("c")

        init {
            listOf(currentPage, footerButton, videoFooterButton, overlays, overlayAt,
                binding, imageFooter, overlayButton, videoControls, videoOverlayButton)
                .forEach { it.isAccessible = true }
        }

        fun page(gallery: Activity): Int? =
            runCatching { currentPage.invoke(gallery) as? Int }.getOrNull()

        fun footer(gallery: Activity, video: Boolean): TextView? =
            (if (video) videoFooterButton else footerButton).get(gallery) as? TextView

        fun overlay(gallery: Activity, page: Int, video: Boolean): TextView? {
            val layer = overlays.get(gallery) ?: return null
            val holder = overlayAt.invoke(layer, page) ?: return null
            val root = binding.get(holder) ?: return null
            if (video) return videoControls.get(root)?.let { videoOverlayButton.get(it) as? TextView }
            val footer = imageFooter.get(root) ?: return null
            return overlayButton.get(footer) as? TextView
        }
    }

    private val methodSetImageHdImgBtnVisibility by dexMethod()
    private val methodCheckNeedShowOriginVideoBtn by dexMethod()

    override fun resolveDex(dexKit: DexKitBridge) {
        val results = dexKit.findMethod {
            matcher {
                declaredClass = GALLERY_CLASS
                usingEqStrings("setHdImageActionDownloadable")
            }
        }.ifEmpty {
            dexKit.findMethod {
                matcher {
                    declaredClass = GALLERY_CLASS
                    usingEqStrings("setImageHdImgBtnVisibility")
                }
            }
        }
        // 原实现用 single()：results 为空抛 NoSuchElementException、多结果抛 IllegalArgumentException，
        // 均发生在 resolveDex 阶段且无兜底。改为空安全、多候选取首个。
        results.firstOrNull()?.let { methodSetImageHdImgBtnVisibility.setDescriptor(it) }

        methodCheckNeedShowOriginVideoBtn.find(dexKit) {
            matcher {
                declaredClass = GALLERY_CLASS
                usingEqStrings("checkNeedShowOriginVideoBtn")
            }
        }
    }

    override fun onEnable() {
        val imageViews = galleryImageControls
        if (imageViews != null) {
            imageViews.updateOverlay.hookAfter {
                val gallery = thisObject as? Activity ?: return@hookAfter
                val page = args.getOrNull(0) as? Int ?: return@hookAfter
                // 等微信更新完当前图片的操作层，再检查按钮是否可点击。
                // 首帧可能尚未取得焦点。延迟检查仍需核对当前页，快速翻页不能点到上一页。
                val checkPage = Runnable {
                    clickCurrentOriginalMedia(gallery, page, imageViews, video = false)
                    clickCurrentOriginalMedia(gallery, page, imageViews, video = true, allowFooter = false)
                }
                mainHandler.post(checkPage)
                mainHandler.postDelayed(checkPage, 450L)
            }
        }

        listOf(
            "image-anchor" to methodSetImageHdImgBtnVisibility,
            "video-anchor" to methodCheckNeedShowOriginVideoBtn,
        ).forEach { (source, method) ->
            if (method.isPlaceholder) {
                WeLogger.w(TAG, "锚点未解析 source=$source")
                return@forEach
            }

            method.hookAfter {
                val gallery = thisObject as? Activity
                if (gallery != null && imageViews != null) {
                    val page = imageViews.page(gallery) ?: return@hookAfter
                    mainHandler.post { clickCurrentOriginalMedia(gallery, page, imageViews, video = source == "video-anchor") }
                    return@hookAfter
                }

                val now = SystemClock.elapsedRealtime()
                // 命中即节流（不管有没有点到）：之前只在点击成功后才节流，
                // 没找到按钮时每次命中都做全树遍历，图片查看页连滑几张就明显卡顿。
                if (now - lastHitAt < CLICK_THROTTLE_MS) return@hookAfter
                lastHitAt = now
                scan(thisObject)
            }
        }

        // 已绑定操作层时无需全局监听 Activity，旧版继续使用页面扫描兜底。
        if (imageViews != null) return
        runCatching {
            val onResume = Activity::class.java.getDeclaredMethod("onResume")
            onResume.hookAfter {
                val activity = thisObject as? Activity ?: return@hookAfter
                if (activity.javaClass.name != GALLERY_CLASS) return@hookAfter
                val decor = activity.window?.decorView ?: return@hookAfter
                decor.post { if (isActive) scan(activity) }
                decor.postDelayed({ if (isActive) scan(activity) }, 800L)
            }
        }.onFailure { WeLogger.w(TAG, "挂 Activity.onResume 失败", it) }
    }

    override fun onDisable() {
        mainHandler.removeCallbacksAndMessages(null)
        lastImageClicks.clear()
    }

    private fun clickCurrentOriginalMedia(
        gallery: Activity, page: Int, views: GalleryImageControls, video: Boolean, allowFooter: Boolean = true
    ) {
        if (!isActive || gallery.isFinishing || gallery.isDestroyed ||
            !gallery.hasWindowFocus() || views.page(gallery) != page
        ) return

        val lastClick = lastImageClicks[gallery]
        val now = SystemClock.uptimeMillis()
        if (lastClick?.page == page && now - lastClick.time < CLICK_THROTTLE_MS) return
        if (lastClick != null && lastClick.page != page) lastImageClicks.remove(gallery)

        runCatching {
            val keywords = if (video) VIDEO_BUTTON_KEYWORDS else IMAGE_BUTTON_KEYWORDS
            val overlay = views.overlay(gallery, page, video)?.takeIf { isReadyButton(it, keywords) }
            val footer = if (allowFooter && overlay == null) {
                views.footer(gallery, video)?.takeIf { isReadyButton(it, keywords) }
            } else null
            val button = overlay ?: footer ?: return
            val handled = button.performClick()
            if (handled) lastImageClicks[gallery] = ImageClick(page, now)
        }.onFailure { WeLogger.w(TAG, "自动点击原始媒体按钮失败", it) }
    }

    private fun isReadyButton(button: TextView, keywords: List<String>): Boolean =
        button.isAttachedToWindow && button.isShown && button.isEnabled && button.isClickable &&
            button.hasOnClickListeners() &&
            keywords.any { button.text?.contains(it, ignoreCase = true) == true }

    private fun scan(host: Any?) {
        runCatching { clickOriginalButton(host) }
            .onFailure { WeLogger.w(TAG, "自动点击原图或原视频按钮失败", it) }
    }

    /**
     * 在当前界面里找「查看原图 / 查看原视频」按钮并点击。
     *
     * 原实现只遍历 thisObject 里 `Button` 类型的字段：8.0.80 上这个按钮既可能不是 Button
     * （外面包一层 TextView/FrameLayout），也可能不再是字段而是动态 findViewById 出来的，
     * 结果永远点不到。改为「字段（任意 View 子类）+ Activity 视图树」两路查找，
     * 只点「可见 + 可点击 + 文案命中关键字」的 View，范围限定在当前 Activity 内。
     */
    private fun clickOriginalButton(host: Any?) {
        if (host == null) return
        val roots = mutableListOf<View>()
        roots += collectFieldViews(host)
        (host as? Activity)?.window?.decorView?.let { roots += it }
        roots.forEach { root -> if (clickInTree(root, BUTTON_KEYWORDS)) return }
    }

    private fun collectFieldViews(host: Any): List<View> {
        val out = mutableListOf<View>()
        var cls: Class<*>? = host.javaClass
        while (cls != null && cls != Any::class.java) {
            cls.declaredFields.forEach { field ->
                if (!View::class.java.isAssignableFrom(field.type)) return@forEach
                runCatching {
                    field.isAccessible = true
                    (field.get(host) as? View)?.let { out += it }
                }
            }
            cls = cls.superclass
        }
        return out
    }

    private fun clickInTree(root: View, keywords: List<String>): Boolean {
        var clicked = false

        fun walk(view: View) {
            if (clicked) return
            if (view.isShown && view.isClickable) {
                val text = (view as? TextView)?.text?.toString()
                if (!text.isNullOrBlank() && keywords.any { text.contains(it, ignoreCase = true) }) {
                    view.performClick()
                    clicked = true
                    return
                }
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) walk(view.getChildAt(i))
            }
        }

        walk(root)
        return clicked
    }
}
