package com.binext.weavex.features.items.chat

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.res.Resources
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import com.binext.weavex.utils.HostInfo
import com.binext.weavex.utils.WeLogger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** 两条悬浮栏随聊天媒体页的生命周期一起隐藏，聊天布局继续保留原占位。 */
internal object FloatingChatMediaVisibility : Application.ActivityLifecycleCallbacks {
    private const val TAG = "FloatingChatMediaVisibility"
    private const val IMAGE_GALLERY_PAGE = "com.tencent.mm.ui.chatting.gallery.ImageGalleryUI"
    private const val GALLERY_PAGER_ID_8080 = 0x7f0a34b8
    private const val LAUNCH_TIMEOUT_MS = 1800L

    private val mediaPages = WeakHashMap<Activity, Unit>()
    private val bars = WeakHashMap<View, Boolean>()
    private val inlineMedia = WeakHashMap<View, InlineMedia>()
    private val viewerBounds = Rect()
    private val viewerIds = setOf("image_gallery", "image_gallery_view", "gallery_view_pager", "media_gallery_container")

    private class InlineMedia {
        var nextCheckAt = 0L
        var viewer: WeakReference<View>? = null
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingLaunch: String? = null
    private var lastTimeoutWarningAt = -1L
    private val launchTimeout = Runnable {
        val name = pendingLaunch ?: return@Runnable
        pendingLaunch = null
        val now = SystemClock.uptimeMillis()
        if (lastTimeoutWarningAt < 0 || now - lastTimeoutWarningAt >= 60_000L) {
            lastTimeoutWarningAt = now
            WeLogger.w(TAG, "媒体页面未进入，恢复悬浮栏: $name")
        }
        refresh()
    }
    private var installed = false

    private val shouldHide get() = pendingLaunch != null || mediaPages.isNotEmpty()

    @Synchronized
    fun install() {
        if (installed) return
        HostInfo.application.registerActivityLifecycleCallbacks(this)
        installed = true
        installGalleryLifecycle()
        runCatching {
            val startActivity = Activity::class.java.getDeclaredMethod(
                "startActivityForResult", Intent::class.java, Int::class.javaPrimitiveType, Bundle::class.java,
            )
            XposedBridge.hookMethod(startActivity, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val owner = param.thisObject as Activity
                    val target = (param.args.firstOrNull() as? Intent)?.component?.className ?: return
                    if (!isChatMediaPage(target) || Looper.myLooper() != Looper.getMainLooper()) return
                    val root = owner.window.peekDecorView() ?: return
                    if (bars.keys.none { it.isShown && it.rootView === root }) return
                    beforeMediaLaunch(target)
                }
            })
        }.onFailure { WeLogger.w(TAG, "未能提前捕捉媒体打开，继续使用页面生命周期", it) }
    }

    private fun installGalleryLifecycle() {
        runCatching {
            // VAS 模式通过 Fragment 手动触发页面生命周期，系统 Activity 回调不会收到这条路径。
            val page = HostInfo.application.classLoader.loadClass(IMAGE_GALLERY_PAGE)
            val created = page.getDeclaredMethod("onCreate", Bundle::class.java)
            val started = page.getDeclaredMethod("onStart")
            val stopped = page.getDeclaredMethod("onStop")
            val destroyed = page.getDeclaredMethod("onDestroy")
            val entering = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    enter(param.thisObject as Activity)
                }
            }
            val leaving = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    leave(param.thisObject as Activity)
                }
            }
            XposedBridge.hookMethod(created, entering)
            XposedBridge.hookMethod(started, entering)
            XposedBridge.hookMethod(stopped, leaving)
            XposedBridge.hookMethod(destroyed, leaving)
        }.onFailure { WeLogger.w(TAG, "聊天媒体页原生生命周期不可用，使用窗口检测", it) }
    }

    fun watch(view: View): Boolean {
        if (!bars.containsKey(view)) bars[view] = false
        val root = view.rootView
        if (!shouldHide && view.isAttachedToWindow) inspectInlineMedia(root)
        update(view, bars.getValue(view))
        return suppresses(view)
    }

    private fun suppresses(view: View): Boolean =
        shouldHide || inlineMedia[view.rootView]?.viewer?.get()?.isShown == true

    /** 同窗预览没有 Activity 跳转，只匹配覆盖聊天区域的明确媒体容器。 */
    private fun inspectInlineMedia(root: View) {
        if (root.width == 0 || root.height == 0) return
        val state = inlineMedia.getOrPut(root, ::InlineMedia)
        val now = SystemClock.uptimeMillis()
        if (now < state.nextCheckAt) return
        state.nextCheckAt = now + 240L

        val previous = state.viewer?.get()
        val current = findInlineViewer(root, root.width * 8 / 10, root.height * 7 / 10)
        if (previous === current) return
        state.viewer = current?.let(::WeakReference)
        refresh()
        if (current != null) {
            WeLogger.d(TAG, "检测到聊天窗口内的全屏媒体容器: ${current.javaClass.name}")
        } else {
            WeLogger.d(TAG, "聊天窗口内的全屏媒体容器已退出")
        }
    }

    private fun findInlineViewer(view: View, minWidth: Int, minHeight: Int): View? {
        if (!view.isShown || view.alpha < 0.1f || view.width < minWidth || view.height < minHeight) return null
        val name = view.javaClass.name
        val knownViewer = name.startsWith("com.tencent.mm.ui.chatting.gallery.") ||
            name.endsWith("ImageGalleryView") || name.endsWith("GalleryViewPager") ||
            name.endsWith("MediaGalleryContainerView") || hasViewerId(view)
        if (knownViewer && view.getGlobalVisibleRect(viewerBounds) &&
            viewerBounds.width() >= minWidth && viewerBounds.height() >= minHeight
        ) {
            return view
        }
        if (view is ViewGroup) {
            for (index in view.childCount - 1 downTo 0) {
                findInlineViewer(view.getChildAt(index), minWidth, minHeight)?.let { return it }
            }
        }
        return null
    }

    private fun hasViewerId(view: View): Boolean {
        if (view.id == View.NO_ID) return false
        if (HostInfo.versionCode == 3220L && view.id == GALLERY_PAGER_ID_8080 &&
            view.javaClass.name == "com.tencent.mm.ui.mogic.WxViewPager"
        ) return true
        return try {
            view.resources.getResourceEntryName(view.id) in viewerIds
        } catch (_: Resources.NotFoundException) {
            false
        }
    }

    fun forget(view: View) {
        if (bars.remove(view) == true && view.visibility == View.INVISIBLE) {
            view.visibility = View.VISIBLE
        }
    }

    private fun update(view: View, suppressed: Boolean) {
        if (suppresses(view)) {
            if (view.visibility == View.VISIBLE) {
                bars[view] = true
                view.visibility = View.INVISIBLE
                view.rootView.invalidate()
            }
        } else if (suppressed) {
            bars[view] = false
            if (view.visibility == View.INVISIBLE) view.visibility = View.VISIBLE
        }
    }

    private fun isChatMediaPage(name: String): Boolean =
        name.startsWith("com.tencent.mm.ui.chatting.gallery.") ||
            name == "com.tencent.mm.ui.media.MediaGalleryContainerUI" ||
            name == "com.tencent.mm.view.activity.ImageQueryGalleryUI"

    private fun beforeMediaLaunch(name: String) {
        pendingLaunch = name
        mainHandler.removeCallbacks(launchTimeout)
        mainHandler.postDelayed(launchTimeout, LAUNCH_TIMEOUT_MS)
        WeLogger.d(TAG, "打开媒体前暂隐悬浮栏: $name")
        refresh()
    }

    private fun enter(activity: Activity) {
        val name = activity.javaClass.name
        if (!isChatMediaPage(name)) return
        if (pendingLaunch != null) {
            pendingLaunch = null
            mainHandler.removeCallbacks(launchTimeout)
        }
        if (mediaPages.put(activity, Unit) == null) {
            refresh()
            WeLogger.d(TAG, "媒体页面进入: $name")
        }
    }

    private fun leave(activity: Activity) {
        if (mediaPages.remove(activity) == null) return
        WeLogger.d(TAG, "媒体页面退出: ${activity.javaClass.name}，仍需隐藏=$shouldHide")
        refresh()
    }

    private fun refresh() {
        bars.toList().forEach { (view, suppressed) -> update(view, suppressed) }
    }

    override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) = enter(activity)
    override fun onActivityStarted(activity: Activity) = enter(activity)
    override fun onActivityStopped(activity: Activity) = leave(activity)
    override fun onActivityDestroyed(activity: Activity) = leave(activity)
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = enter(activity)
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}
