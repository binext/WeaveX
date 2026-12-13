package com.Johnny.wcx.features.items.beautify

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.AdapterView
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal class ChatBubbleGlass(
    private val style: Style,
    private val tint: Int,
    private val dark: Boolean,
    private val radius: Float,
    private val density: Float,
    private val target: View? = null,
    private val preview: Preview? = null,
) : Drawable() {
    enum class Style { LIQUID, FROSTED }

    private val body = Path()
    private val inner = Path()
    private val outline = Path()
    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private var sampleBitmap: Bitmap? = null
    private var sampleShader: BitmapShader? = null
    private var dim = false
    private var alphaValue = 255
    private var colorFilterValue: ColorFilter? = null
    private var wallpaper: Wallpaper? = null
    private var nextLookup = 0L
    private var fill: LinearGradient? = null
    private var highlight: LinearGradient? = null

    override fun onBoundsChange(bounds: Rect) {
        if (bounds.isEmpty) return
        rect.set(bounds)
        val corner = minOf(radius, rect.width() / 2, rect.height() / 2)
        body.reset()
        body.addRoundRect(rect, corner, corner, Path.Direction.CW)
        val rim = minOf(2.5f * density, corner / 2)
        rect.inset(rim, rim)
        inner.reset()
        inner.addRoundRect(rect, corner - rim, corner - rim, Path.Direction.CW)
        rect.set(bounds)
        rect.inset(density / 2, density / 2)
        outline.reset()
        val strokeCorner = (corner - density / 2).coerceAtLeast(0f)
        outline.addRoundRect(rect, strokeCorner, strokeCorner, Path.Direction.CW)
        updateFill()
        highlight = LinearGradient(
            0f, bounds.top.toFloat(), 0f, bounds.bottom.toFloat(),
            intArrayOf(
                ColorUtils.setAlphaComponent(Color.WHITE, if (style == Style.LIQUID) 168 else 120),
                ColorUtils.setAlphaComponent(Color.WHITE, 24),
                ColorUtils.setAlphaComponent(if (dark) Color.WHITE else tint, 92),
            ),
            floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP,
        )
    }

    private fun updateFill() {
        if (bounds.isEmpty) return
        val base = if (dim) ColorUtils.blendARGB(tint, Color.BLACK, 0.10f) else tint
        val highlightMix = when {
            dark -> 0.07f
            style == Style.FROSTED -> 0.40f
            else -> 0.28f
        }
        val top = ColorUtils.blendARGB(base, Color.WHITE, highlightMix)
        fill = LinearGradient(
            0f, bounds.top.toFloat(), 0f, bounds.bottom.toFloat(),
            intArrayOf(ColorUtils.setAlphaComponent(top, 225), ColorUtils.setAlphaComponent(base, 198)),
            null, Shader.TileMode.CLAMP,
        )
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val view = target
        if (wallpaper?.isAttached == false) wallpaper = null
        if (wallpaper == null && view?.isAttachedToWindow == true) {
            val now = SystemClock.uptimeMillis()
            if (now >= nextLookup) {
                wallpaper = Wallpaper.find(view)
                nextLookup = now + 1000L
            }
        }
        val image = preview?.bitmap(style) ?: view?.let { wallpaper?.sample(it, style) }
        if (image != null) {
            val offsetX = if (preview != null) 0f else wallpaper?.offsetX ?: 0f
            val offsetY = if (preview != null) 0f else wallpaper?.offsetY ?: 0f
            val sourceWidth = preview?.width ?: wallpaper?.width ?: 0
            val sourceHeight = preview?.height ?: wallpaper?.height ?: 0
            if (sourceWidth > 0 && sourceHeight > 0) {
                if (sampleBitmap !== image) {
                    sampleBitmap = image
                    sampleShader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                }
                val shader = checkNotNull(sampleShader)
                matrix.setScale(sourceWidth.toFloat() / image.width, sourceHeight.toFloat() / image.height)
                matrix.postTranslate(offsetX, offsetY)
                shader.setLocalMatrix(matrix)
                paint.shader = shader
                paint.alpha = alphaValue
                canvas.drawPath(body, paint)

                if (style == Style.LIQUID) {
                    val scaleX = 1f + 5f * density / bounds.width()
                    val scaleY = 1f + 4f * density / bounds.height()
                    matrix.postScale(scaleX, scaleY, bounds.exactCenterX(), bounds.exactCenterY())
                    shader.setLocalMatrix(matrix)
                    val saved = canvas.save()
                    canvas.clipOutPath(inner)
                    canvas.drawPath(body, paint)
                    canvas.restoreToCount(saved)
                }
            }
        }

        paint.shader = fill
        paint.alpha = alphaValue
        paint.colorFilter = colorFilterValue
        if (style == Style.LIQUID && image != null) {
            val interior = canvas.save()
            canvas.clipPath(inner)
            canvas.drawPath(body, paint)
            canvas.restoreToCount(interior)

            val edge = canvas.save()
            canvas.clipOutPath(inner)
            paint.alpha = alphaValue * 65 / 100
            canvas.drawPath(body, paint)
            canvas.restoreToCount(edge)
            paint.alpha = alphaValue
        } else {
            canvas.drawPath(body, paint)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density
        paint.shader = highlight
        canvas.drawPath(outline, paint)
        paint.style = Paint.Style.FILL
        paint.colorFilter = null
        paint.shader = null
    }

    override fun isStateful() = true

    override fun onStateChange(stateSet: IntArray): Boolean {
        val pressed = stateSet.any { it == android.R.attr.state_pressed || it == android.R.attr.state_focused }
        if (dim == pressed) return false
        dim = pressed
        updateFill()
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) {
        alphaValue = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        colorFilterValue = colorFilter
        invalidateSelf()
    }

    @Deprecated("Android 不再读取 Drawable 的不透明度")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    internal class Preview(dark: Boolean) {
        private val clear = Bitmap.createBitmap(128, 72, Bitmap.Config.ARGB_8888).apply {
            val canvas = Canvas(this)
            canvas.drawColor(if (dark) 0xFF262C42.toInt() else 0xFFDAE4F1.toInt())
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = if (dark) 0xFF58668A.toInt() else 0xFF95ADCC.toInt()
            val band = Path().apply {
                moveTo(62f, 0f)
                lineTo(103f, 0f)
                lineTo(55f, 72f)
                lineTo(14f, 72f)
                close()
            }
            canvas.drawPath(band, paint)
        }
        private val frosted = blur(clear)
        private val destination = Rect()
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        var width = 0
        var height = 0

        fun bitmap(style: Style) = if (style == Style.LIQUID) clear else frosted

        fun draw(canvas: Canvas) {
            destination.set(0, 0, width, height)
            canvas.drawBitmap(clear, null, destination, paint)
        }
    }

    private class Wallpaper(image: ImageView) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private val view = WeakReference(image)
        private var observer = WeakReference<ViewTreeObserver>(null)
        private val tracked = WeakHashMap<View, IntArray>()
        private val windowPosition = IntArray(2)
        private val imagePosition = IntArray(2)
        private var source = WeakReference<Drawable>(null)
        private var failed = false
        private val imageMatrix = Matrix()
        private var clear: Bitmap? = null
        private var frosted: Bitmap? = null
        var width = 0
            private set
        var height = 0
            private set
        var offsetX = 0f
            private set
        var offsetY = 0f
            private set
        val isAttached get() = view.get()?.isAttachedToWindow == true

        init {
            image.addOnAttachStateChangeListener(this)
        }

        fun sample(target: View, style: Style): Bitmap? {
            val image = view.get() ?: return null
            if (!image.isAttachedToWindow || !image.isShown) return null
            val position = tracked.getOrPut(target) { IntArray(2) }
            target.getLocationInWindow(position)
            if (observer.get()?.isAlive != true) {
                image.viewTreeObserver.addOnPreDrawListener(this)
                observer = WeakReference(image.viewTreeObserver)
            }
            image.getLocationInWindow(imagePosition)
            offsetX = (imagePosition[0] - position[0]).toFloat()
            offsetY = (imagePosition[1] - position[1]).toFloat()
            refresh(image)
            val bitmap = clear ?: return null
            if (style == Style.LIQUID) return bitmap
            return frosted ?: blur(bitmap).also { frosted = it }
        }

        private fun refresh(image: ImageView): Boolean {
            val drawable = image.drawable
            val matrix = image.imageMatrix
            if (width == image.width && height == image.height && source.get() === drawable &&
                imageMatrix == matrix && (clear != null || failed)
            ) return false

            width = image.width
            height = image.height
            source = WeakReference(drawable)
            imageMatrix.set(matrix)
            clear = null
            frosted = null
            failed = false
            if (drawable == null || width <= 0 || height <= 0) return false

            // 只采集微信的壁纸 ImageView。所有可见气泡共享图像，避免截取聊天内容或逐条截图。
            val scale = minOf(1f, 640f / maxOf(width, height))
            clear = runCatching {
                val bitmap = Bitmap.createBitmap(
                    (width * scale).roundToInt().coerceAtLeast(1),
                    (height * scale).roundToInt().coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
                val canvas = Canvas(bitmap)
                canvas.scale(bitmap.width.toFloat() / width, bitmap.height.toFloat() / height)
                val hardware = (drawable as? BitmapDrawable)?.bitmap?.takeIf { it.config == Bitmap.Config.HARDWARE }
                if (hardware != null) {
                    val software = checkNotNull(hardware.copy(Bitmap.Config.ARGB_8888, false))
                    try {
                        image.background?.draw(canvas)
                        canvas.translate(image.paddingLeft.toFloat(), image.paddingTop.toFloat())
                        canvas.concat(matrix)
                        canvas.drawBitmap(software, null, drawable.bounds, Paint(Paint.FILTER_BITMAP_FLAG))
                    } finally {
                        software.recycle()
                    }
                } else {
                    image.draw(canvas)
                }
                bitmap
            }.getOrElse {
                failed = true
                null
            }
            return true
        }

        override fun onPreDraw(): Boolean {
            val image = view.get() ?: return true
            if (tracked.isEmpty()) {
                stopTracking()
                return true
            }
            val changed = refresh(image)
            val oldX = imagePosition[0]
            val oldY = imagePosition[1]
            image.getLocationInWindow(imagePosition)
            val wallpaperMoved = oldX != imagePosition[0] || oldY != imagePosition[1]
            val iterator = tracked.entries.iterator()
            while (iterator.hasNext()) {
                val (target, old) = iterator.next()
                if (!target.isAttachedToWindow || target.background !is ChatBubbleGlass) {
                    iterator.remove()
                    continue
                }
                target.getLocationInWindow(windowPosition)
                if (changed || wallpaperMoved || !old.contentEquals(windowPosition)) {
                    windowPosition.copyInto(old)
                    target.invalidate()
                }
            }
            return true
        }

        private fun stopTracking() {
            observer.get()?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer.clear()
        }

        override fun onViewAttachedToWindow(v: View) = Unit

        override fun onViewDetachedFromWindow(v: View) {
            stopTracking()
            tracked.clear()
            clear = null
            frosted = null
            failed = false
        }

        companion object {
            private val cache = WeakHashMap<ImageView, Wallpaper>()

            fun find(target: View): Wallpaper? {
                var branch = target
                var parent = branch.parent as? ViewGroup
                while (parent != null) {
                    val messageList = generateSequence<Class<*>>(parent.javaClass) { it.superclass }
                        .any { it.name == "androidx.recyclerview.widget.RecyclerView" }
                    if (!messageList && parent !is AdapterView<*>) {
                        val index = parent.indexOfChild(branch)
                        for (i in index - 1 downTo 0) {
                            val image = findImage(parent.getChildAt(i)) ?: continue
                            return cache.getOrPut(image) { Wallpaper(image) }
                        }
                    }
                    branch = parent
                    parent = branch.parent as? ViewGroup
                }
                return null
            }

            private fun findImage(candidate: View): ImageView? {
                if (candidate.visibility != View.VISIBLE) return null
                if (candidate is ImageView &&
                    candidate.javaClass.name == "com.tencent.mm.ui.chatting.ChattingImageBGView"
                ) {
                    val drawable = candidate.drawable
                    if (drawable != null && drawable !is ColorDrawable) return candidate
                    // 微信壁纸组件可能把自定义图片放在同容器的第一张图片视图。
                    val first = (candidate.parent as? ViewGroup)?.getChildAt(0) as? ImageView
                    return if (first?.isShown == true && first.drawable is BitmapDrawable) first else candidate
                }
                if (candidate is ViewGroup) {
                    for (i in 0 until candidate.childCount) {
                        findImage(candidate.getChildAt(i))?.let { return it }
                    }
                }
                return null
            }
        }
    }

    companion object {
        /** 在缩小的共享壁纸上做两次分离盒式模糊，滚动时仅改变取样坐标。 */
        private fun blur(bitmap: Bitmap): Bitmap {
            val scale = minOf(1f, 160f / maxOf(bitmap.width, bitmap.height))
            val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
            val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            val small = Bitmap.createScaledBitmap(bitmap, width, height, true)
            val input = IntArray(width * height)
            val temp = IntArray(input.size)
            val output = IntArray(input.size)
            small.getPixels(input, 0, width, 0, 0, width, height)
            if (small !== bitmap) small.recycle()
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val i = y * width + x
                    temp[i] = ColorUtils.blendARGB(
                        ColorUtils.blendARGB(input[y * width + (x - 2).coerceAtLeast(0)], input[i], 0.5f),
                        input[y * width + (x + 2).coerceAtMost(width - 1)], 1f / 3f,
                    )
                }
            }
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val i = y * width + x
                    output[i] = ColorUtils.blendARGB(
                        ColorUtils.blendARGB(temp[(y - 2).coerceAtLeast(0) * width + x], temp[i], 0.5f),
                        temp[(y + 2).coerceAtMost(height - 1) * width + x], 1f / 3f,
                    )
                }
            }
            return Bitmap.createBitmap(output, width, height, Bitmap.Config.ARGB_8888)
        }
    }
}
