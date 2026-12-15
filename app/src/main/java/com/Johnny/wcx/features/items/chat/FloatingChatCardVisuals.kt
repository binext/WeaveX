package com.Johnny.wcx.features.items.chat

import android.graphics.Canvas
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Paint
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.Point
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.Johnny.wcx.utils.android.isDarkMode
import java.util.WeakHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Shared visual treatment for floating chat cards.
 *
 * Light mode keeps WeChat's own backgrounds intact. Dark mode needs an explicit surface and a
 * hairline border because Android elevation is barely visible on near-black chat backgrounds.
 */
internal object FloatingChatCardVisuals {

    private const val DARK_SURFACE_COLOR = 0xFF242424.toInt()
    private const val DARK_STROKE_COLOR = 0x24FFFFFF
    private const val DARK_STROKE_WIDTH_DP = 1

    private data class AppliedStyle(val cornerRadiusDp: Int, val strokeWidthPx: Int)

    private val originalBackgrounds = WeakHashMap<View, Drawable?>()
    private val appliedBackgrounds = WeakHashMap<View, Drawable>()
    private val appliedStyles = WeakHashMap<View, AppliedStyle>()

    fun applyDarkSurface(view: View, cornerRadiusDp: Int) {
        if (!view.context.isDarkMode) {
            restoreOriginalBackground(view)
            return
        }

        if (!originalBackgrounds.containsKey(view)) {
            originalBackgrounds[view] = view.background
        }

        val density = view.resources.displayMetrics.density
        val strokeWidthPx = (DARK_STROKE_WIDTH_DP * density).roundToInt().coerceAtLeast(1)
        val style = AppliedStyle(cornerRadiusDp, strokeWidthPx)
        val appliedBackground = appliedBackgrounds[view]
        if (appliedStyles[view] == style && view.background === appliedBackground) return

        val radiusPx = cornerRadiusDp * density
        val background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(DARK_SURFACE_COLOR)
            setStroke(strokeWidthPx, DARK_STROKE_COLOR)
        }
        view.background = background
        appliedBackgrounds[view] = background
        appliedStyles[view] = style
    }

    fun restoreOriginalBackground(view: View) {
        if (!originalBackgrounds.containsKey(view)) return
        val appliedBackground = appliedBackgrounds[view]
        if (view.background === appliedBackground) {
            view.background = originalBackgrounds[view]
        }
        originalBackgrounds.remove(view)
        appliedBackgrounds.remove(view)
        appliedStyles.remove(view)
    }
}

/** 保存接管过的宿主底图，归还时保留宿主后来设置的 Drawable。 */
internal class FloatingChatNativeSurface {
    private data class Background(val original: Drawable?, val replacement: Drawable?)
    private val backgrounds = WeakHashMap<View, Background>()
    private val foregrounds = WeakHashMap<View, Drawable>()

    fun updateBackground(view: View, appearance: Drawable?) {
        val current = view.background
        val previous = backgrounds[view]
        if (current === appearance) return
        val original = if (previous != null && previous.replacement === current) previous.original else current
        backgrounds[view] = Background(original, appearance)
        setBackgroundWithPadding(view, appearance)
    }

    fun clearForeground(view: View) {
        val foreground = view.foreground ?: return
        foregrounds[view] = foreground
        view.foreground = null
    }

    fun restore(view: View) {
        backgrounds.remove(view)?.let { state ->
            if (view.background === state.replacement) setBackgroundWithPadding(view, state.original)
        }
        foregrounds.remove(view)?.let { original ->
            if (view.foreground == null) view.foreground = original
        }
    }

    fun restore() {
        backgrounds.forEach { (view, state) ->
            if (view.background === state.replacement) setBackgroundWithPadding(view, state.original)
        }
        backgrounds.clear()
        foregrounds.forEach { (view, foreground) ->
            if (view.foreground == null) view.foreground = foreground
        }
        foregrounds.clear()
    }

    private fun setBackgroundWithPadding(view: View, background: Drawable?) {
        val start = view.paddingStart
        val top = view.paddingTop
        val end = view.paddingEnd
        val bottom = view.paddingBottom
        view.background = background
        if (start != view.paddingStart || top != view.paddingTop ||
            end != view.paddingEnd || bottom != view.paddingBottom
        ) {
            view.setPaddingRelative(start, top, end, bottom)
        }
    }
}

/** 在浮层范围内重绘壁纸及聊天消息，多个玻璃片共用该帧取样。 */
@RequiresApi(31)
internal class FloatingChatBackdrop(
    private val host: View,
    val source: View,
    val wallpaper: View?,
) {
    private val sample = RenderNode("Chat backdrop")
    private val pieces = Array(3) { GlassPiece() }
    private val outline = Path()
    private val hostPosition = IntArray(2)
    private val sourcePosition = IntArray(2)
    private val drawPosition = IntArray(2)
    private val capturedOffset = Point()
    private val captureBounds = Rect()
    private val density = host.resources.displayMetrics.density
    private val padding = (36 * density).roundToInt()
    private val softBlurEffect = RenderEffect.createBlurEffect(4f * density, 4f * density, Shader.TileMode.CLAMP)
    private val glassSource by lazy(LazyThreadSafetyMode.NONE) {
        colorize(RenderEffect.createBlurEffect(2f * density, 2f * density, Shader.TileMode.CLAMP))
    }
    private val softGlassSource by lazy(LazyThreadSafetyMode.NONE) { colorize(softBlurEffect) }

    private fun colorize(blur: RenderEffect): RenderEffect = RenderEffect.createChainEffect(
        blur,
        RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.5f) })),
    )

    private var pieceIndex = 0
    private var hasSample = false
    private var captureAttempted = false

    private fun locate() {
        host.getLocationInWindow(hostPosition)
        source.getLocationInWindow(sourcePosition)
    }

    fun needsUpdate(): Boolean {
        locate()
        return !captureAttempted || source.isDirty || wallpaper?.isDirty == true ||
            capturedOffset.x != sourcePosition[0] - hostPosition[0] ||
            capturedOffset.y != sourcePosition[1] - hostPosition[1]
    }

    fun record(canvas: Canvas, bounds: Rect) {
        hasSample = false
        pieceIndex = 0
        if (!canvas.isHardwareAccelerated || !source.isShown || source.width <= 0 || source.height <= 0) return
        locate()
        capturedOffset.set(sourcePosition[0] - hostPosition[0], sourcePosition[1] - hostPosition[1])
        captureAttempted = true
        captureBounds.set(bounds)
        val width = bounds.width() + 2 * padding
        val height = bounds.height() + 2 * padding
        sample.setPosition(0, 0, width, height)
        val layer = sample.beginRecording(width, height)
        try {
            layer.translate(
                (padding - bounds.left - hostPosition[0]).toFloat(),
                (padding - bounds.top - hostPosition[1]).toFloat(),
            )
            // 先取壁纸和祖先底色，再绘制消息。玻璃折射时边缘露出的仍是同一张壁纸。
            val ancestors = generateSequence(source.parent as? View) { it.parent as? View }.toList()
            ancestors.asReversed().forEach { view ->
                val background = view.background ?: return@forEach
                view.getLocationInWindow(drawPosition)
                val save = layer.save()
                layer.translate(drawPosition[0].toFloat(), drawPosition[1].toFloat())
                background.draw(layer)
                layer.restoreToCount(save)
            }
            wallpaper?.takeIf { it.isShown && it.width > 0 && it.height > 0 }?.let { drawView(layer, it) }
            drawView(layer, source)
        } finally {
            sample.endRecording()
        }
        hasSample = true
    }

    private fun drawView(canvas: Canvas, view: View) {
        view.getLocationInWindow(drawPosition)
        val save = canvas.save()
        try {
            canvas.translate((drawPosition[0] - view.scrollX).toFloat(), (drawPosition[1] - view.scrollY).toFloat())
            canvas.clipRect(view.scrollX, view.scrollY, view.scrollX + view.width, view.scrollY + view.height)
            view.draw(canvas)
        } finally {
            canvas.restoreToCount(save)
        }
    }

    fun draw(canvas: Canvas, rect: RectF, radius: Float, glass: Boolean, softBlur: Boolean = false): Boolean {
        if (!hasSample || pieceIndex >= pieces.size) return false
        outline.rewind()
        outline.addRoundRect(rect, radius, radius, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(outline)
        if (!glass) {
            canvas.translate((captureBounds.left - padding).toFloat(), (captureBounds.top - padding).toFloat())
            canvas.drawRenderNode(sample)
        } else {
            drawGlass(canvas, rect, radius, softBlur)
        }
        canvas.restoreToCount(save)
        return true
    }

    private fun drawGlass(canvas: Canvas, rect: RectF, radius: Float, softBlur: Boolean) {
        val piece = pieces[pieceIndex++]
        val w = rect.width()
        val h = rect.height()
        val width = ceil(w).toInt() + 2 * padding
        val height = ceil(h).toInt() + 2 * padding
        val node = piece.node
        if (piece.width != w || piece.height != h || piece.radius != radius || piece.softBlur != softBlur) {
            node.setPosition(0, 0, width, height)
            node.setRenderEffect(
                if (Build.VERSION.SDK_INT >= 33) {
                    GlassRefraction.effect(w, h, radius, padding, density, if (softBlur) softGlassSource else glassSource)
                } else {
                    softBlurEffect
                }
            )
            piece.width = w
            piece.height = h
            piece.radius = radius
            piece.softBlur = softBlur
        }
        val layer = node.beginRecording(width, height)
        try {
            layer.translate(captureBounds.left - rect.left, captureBounds.top - rect.top)
            layer.drawRenderNode(sample)
        } finally {
            node.endRecording()
        }
        canvas.translate(rect.left - padding, rect.top - padding)
        canvas.drawRenderNode(node)
    }

    private class GlassPiece {
        val node = RenderNode("Refracted chat glass")
        var width = 0f
        var height = 0f
        var radius = -1f
        var softBlur = false
    }

    @RequiresApi(33)
    private object GlassRefraction {
        fun effect(width: Float, height: Float, radius: Float, padding: Int, density: Float, input: RenderEffect): RenderEffect {
            val shader = RuntimeShader(SHADER)
            shader.setFloatUniform("halfSize", width * 0.5f, height * 0.5f)
            shader.setFloatUniform("corner", radius)
            shader.setFloatUniform("padding", padding.toFloat())
            shader.setFloatUniform("depth", 12f * density)
            shader.setFloatUniform("strength", 24f * density)
            return RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(shader, "content"), input,
            )
        }

        // 玻璃中央直透，边缘按圆弧曲线折射。色散沿边缘法线在七个采样点之间展开。
        private const val SHADER = """
            uniform shader content;
            uniform float2 halfSize;
            uniform float corner;
            uniform float padding;
            uniform float depth;
            uniform float strength;

            half4 main(float2 position) {
                float2 centered = position - halfSize - padding;
                float2 edge = abs(centered) - (halfSize - corner);
                float edgeDistance = length(max(edge, 0.0)) + min(max(edge.x, edge.y), 0.0) - corner;
                float rim = clamp(1.0 + edgeDistance / depth, 0.0, 1.0);
                if (rim <= 0.0) return content.eval(position);
                float normalRadius = min(corner * 1.5, min(halfSize.x, halfSize.y));
                float2 normalEdge = abs(centered) - (halfSize - normalRadius);
                float2 normal = max(normalEdge, 0.0);
                if (dot(normal, normal) < 0.0001) {
                    normal = normalEdge.x > normalEdge.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
                }
                float bend = 1.0 - sqrt(max(0.0, 1.0 - rim * rim));
                float2 displacement = normalize(normal) * sign(centered) * bend * strength;
                float2 lens = position - displacement;
                float dispersion = clamp(centered.x * centered.y / (halfSize.x * halfSize.y), -1.0, 1.0);
                float2 band = displacement * dispersion / 3.0;
                half4 r = content.eval(lens + band * 3.0);
                half4 o = content.eval(lens + band * 2.0);
                half4 y = content.eval(lens + band);
                half4 g = content.eval(lens);
                half4 c = content.eval(lens - band);
                half4 b = content.eval(lens - band * 2.0);
                half4 v = content.eval(lens - band * 3.0);
                half alpha = (r.a + o.a + y.a + g.a + c.a + b.a + v.a) / 7.0;
                half3 rgb = half3(
                    (r.r + o.r + y.r + v.r * 0.5) / 3.5,
                    (o.g * 0.5 + y.g + g.g + c.g) / 3.5,
                    (c.b + b.b + v.b) / 3.0
                );
                return half4(min(rgb, half3(alpha)), alpha);
            }
        """
    }

    companion object {
        fun canSample(host: View, source: View): Boolean {
            // 壁纸与消息层应和浮层分开，避免录制时递归调用同一张底图。
            return host.isHardwareAccelerated && source.isAttachedToWindow &&
                generateSequence(host) { it.parent as? View }.none { it === source } &&
                generateSequence(source) { it.parent as? View }.none { it === host }
        }

        fun findWallpaper(source: View): View? {
            var branch = source
            while (true) {
                val parent = branch.parent as? ViewGroup ?: return null
                for (i in 0 until parent.indexOfChild(branch)) {
                    val candidate = parent.getChildAt(i)
                    if (candidate.javaClass.name == "com.tencent.mm.ui.chatting.ChattingImageBGView") return candidate
                    if (candidate is ViewGroup) {
                        for (k in 0 until candidate.childCount) {
                            val child = candidate.getChildAt(k)
                            if (child.javaClass.name == "com.tencent.mm.ui.chatting.ChattingImageBGView") return child
                        }
                    }
                }
                branch = parent
            }
        }
    }
}


/** 投影放在窗口叠层，绕开宿主的圆角裁剪，并挖掉卡片内部以免给玻璃背景染色。 */
internal class FloatingChatShadow(
    private val host: View,
    private val isCurrent: () -> Boolean = { true },
) : Drawable(), ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    data class Piece(val rect: RectF, val radius: Float)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val outline = Path()
    private val expanded = RectF()
    private val area = RectF()
    private val hostPosition = IntArray(2)
    private val rootPosition = IntArray(2)
    private var pieces = emptyList<Piece>()
    private var spread = 0f
    private var strength = 0f
    private var observer: ViewTreeObserver? = null
    private var overlayHost: View? = null
    private var x = 0
    private var y = 0

    fun update(shapes: List<Piece>, elevationDp: Int) {
        if (elevationDp <= 0 || shapes.isEmpty() || !host.isAttachedToWindow) {
            clear()
            return
        }
        val pixels = elevationDp * host.resources.displayMetrics.density
        val newSpread = pixels * 0.60f
        val newStrength = (elevationDp / 10f).coerceAtMost(1.6f)
        if (pieces != shapes || spread != newSpread || strength != newStrength) {
            pieces = shapes.toList()
            spread = newSpread
            strength = newStrength
            outline.rewind()
            area.setEmpty()
            for ((rect, radius) in pieces) {
                outline.addRoundRect(rect, radius, radius, Path.Direction.CW)
                area.union(rect)
            }
            invalidateSelf()
        }
        if (observer == null) {
            observer = host.viewTreeObserver.also { it.addOnPreDrawListener(this) }
            host.addOnAttachStateChangeListener(this)
        }
        syncPosition()
    }

    override fun onPreDraw(): Boolean {
        if (isCurrent()) syncPosition() else clear()
        return true
    }

    private fun syncPosition() {
        val root = host.rootView
        if (!host.isShown || area.isEmpty) {
            overlayHost?.overlay?.remove(this)
            overlayHost = null
            return
        }
        host.getLocationInWindow(hostPosition)
        root.getLocationInWindow(rootPosition)
        x = hostPosition[0] - rootPosition[0]
        y = hostPosition[1] - rootPosition[1]
        val margin = ceil(spread * 1.4f).toInt() + 1
        val left = floor(area.left).toInt() + x - margin
        val top = floor(area.top).toInt() + y - margin
        val right = ceil(area.right).toInt() + x + margin
        val bottom = ceil(area.bottom).toInt() + y + margin
        if (bounds.left != left || bounds.top != top || bounds.right != right || bounds.bottom != bottom) {
            setBounds(left, top, right, bottom)
        }
        if (overlayHost !== root) {
            overlayHost?.overlay?.remove(this)
            overlayHost = root
            root.overlay.add(this)
        }
    }

    override fun draw(canvas: Canvas) {
        val save = canvas.save()
        canvas.translate(x.toFloat(), y.toFloat())
        canvas.clipOutPath(outline)
        for ((rect, radius) in pieces) {
            // 外层更淡，内层逐步叠加，使投影沿圆角柔和地衰减。
            for (layer in 12 downTo 1) {
                val fade = layer / 12f
                val expansion = spread * fade
                paint.alpha = ((1f - fade) * 8f * strength).roundToInt()
                expanded.set(rect)
                expanded.inset(-expansion, -expansion)
                expanded.offset(0f, spread * 0.36f)
                canvas.drawRoundRect(expanded, radius + expansion, radius + expansion, paint)
            }
        }
        canvas.restoreToCount(save)
    }

    fun clear() {
        observer?.let { if (it.isAlive) it.removeOnPreDrawListener(this) }
        observer = null
        host.removeOnAttachStateChangeListener(this)
        overlayHost?.overlay?.remove(this)
        overlayHost = null
        pieces = emptyList()
        area.setEmpty()
    }

    override fun onViewAttachedToWindow(view: View) = Unit
    override fun onViewDetachedFromWindow(view: View) = clear()
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** 按轮廓法线计算对角光，高光随圆端转向，直边保持连续。 */
internal class FloatingChatGlassRim {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
    }

    private val directionalLight by lazy(LazyThreadSafetyMode.NONE) {
        if (Build.VERSION.SDK_INT >= 33) DirectionalLight() else null
    }

    fun draw(canvas: Canvas, rect: RectF, radius: Float, density: Float) {
        val save = canvas.save()
        canvas.translate(rect.left, rect.top)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                paint.style = Paint.Style.FILL
                paint.shader = directionalLight?.shader(rect.width(), rect.height(), radius, density)
            } else {
                paint.strokeWidth = density
                paint.alpha = 128
            }
            canvas.drawRoundRect(0f, 0f, rect.width(), rect.height(), radius, radius, paint)
        } finally {
            canvas.restoreToCount(save)
        }
    }

    @RequiresApi(33)
    private class DirectionalLight {
        // 亮边沿轮廓向内衰减，背光侧的浅阴影让白底上也能辨认边缘。
        private val shader by lazy(LazyThreadSafetyMode.NONE) {
            RuntimeShader("""
                uniform float2 halfSize;
                uniform float radius;
                uniform float rimWidth;
                half4 main(float2 position) {
                    float2 p = position - halfSize;
                    float corner = min(radius, min(halfSize.x, halfSize.y));
                    float2 edge = abs(p) - (halfSize - corner);
                    float2 n = max(edge, 0.0);
                    if (dot(n, n) < 0.0001) {
                        n = edge.x >= edge.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
                    }
                    float2 normal = normalize(n) * sign(p);
                    float distance = length(max(edge, 0.0)) + min(max(edge.x, edge.y), 0.0) - corner;
                    float falloff = 1.0 - smoothstep(0.0, rimWidth, max(0.0, -distance));
                    float facing = dot(normal, float2(-0.6, -0.8));
                    float light = pow(max(facing, 0.0), 1.4);
                    float shade = pow(max(-facing, 0.0), 1.4);
                    float white = falloff * (0.05 + 0.84 * light);
                    float shadow = falloff * 0.24 * shade;
                    return half4(half3(white), white + shadow);
                }
            """.trimIndent())
        }

        fun shader(width: Float, height: Float, radius: Float, density: Float): Shader {
            shader.setFloatUniform("halfSize", width * 0.5f, height * 0.5f)
            shader.setFloatUniform("radius", radius)
            shader.setFloatUniform("rimWidth", 1.8f * density)
            return shader
        }
    }
}

/**
 * 发送按钮的玻璃层。
 *
 * 材质与悬浮输入框一致: 折射背景来自输入条那一份采样层, 轮廓光用的是同一支笔,
 * 只在上面多压一层很淡的强调色, 让白字落在有底色的玻璃上。
 * 轮廓按原生按钮自己的尺寸与圆角推导, 不额外收放。
 */
internal class FloatingChatSendButton(
    private val source: Drawable,
    private val density: Float,
    private val glass: (Canvas, RectF, Float) -> Boolean,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = FloatingChatGlassRim()
    private val shape = Path()
    private val rect = RectF()
    private var corner = -1f
    private var left = 0
    private var top = 0
    private var tint = 0
    private var pressed = false

    /** 按钮在输入条里的位置, 采样层按同一坐标系取景。 */
    fun anchor(left: Int, top: Int) {
        if (this.left == left && this.top == top) return
        this.left = left
        this.top = top
        invalidateSelf()
    }

    /** 强调色取自原生底色, 灰色禁用态返回 false 交回原生渲染。 */
    fun applyTint(color: Int): Boolean {
        if (this.tint != color) {
            this.tint = color
            invalidateSelf()
        }
        return color != 0
    }

    override fun draw(canvas: Canvas) {
        val width = bounds.width()
        val height = bounds.height()
        if (width <= 0 || height <= 0 || tint == 0) return
        if (corner < 0f) corner = measureCorner(width, height)
        val x = left.toFloat()
        val y = top.toFloat()
        rect.set(x, y, x + width, y + height)
        shape.rewind()
        shape.addRoundRect(rect, corner, corner, Path.Direction.CW)
        val save = canvas.save()
        canvas.translate(-x, -y)
        canvas.clipPath(shape)
        glass(canvas, rect, corner)
        // 染色压得很淡, 玻璃本身透出的背景仍然看得见
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = surface()
        canvas.drawRect(rect, paint)
        rim.draw(canvas, rect, corner, density)
        canvas.restoreToCount(save)
    }

    private fun surface(): Int {
        val base = if (!pressed) tint else scale(tint, 0.9f)
        val alpha = (0.72f * 255).toInt()
        return (alpha shl 24) or (base and 0x00FFFFFF)
    }

    private fun scale(color: Int, factor: Float): Int {
        val red = (Color.red(color) * factor).toInt()
        val green = (Color.green(color) * factor).toInt()
        val blue = (Color.blue(color) * factor).toInt()
        return Color.rgb(red, green, blue)
    }

    /** 从原生底图的不透明边界量出圆角, 保证轮廓与原按钮一致。 */
    private fun measureCorner(width: Int, height: Int): Float {
        val fallback = minOf(4f * density, height / 2f)
        val bitmap = runCatching {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val saved = Rect()
            source.copyBounds(saved)
            source.setBounds(0, 0, width, height)
            source.draw(Canvas(bitmap))
            source.bounds = saved
            bitmap
        }.getOrNull() ?: return fallback
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()
        var rowX = -1
        for (x in 0 until width) {
            if (Color.alpha(pixels[x]) > 128) {
                rowX = x
                break
            }
        }
        var columnY = -1
        for (y in 0 until height) {
            if (Color.alpha(pixels[y * width]) > 128) {
                columnY = y
                break
            }
        }
        if (rowX <= 0 && columnY <= 0) return fallback
        val measured = maxOf(rowX, 0) + maxOf(columnY, 0)
        val half = measured / 2f
        return half.coerceIn(0f, minOf(width, height) / 2f)
    }

    fun binds(drawable: Drawable?): Boolean = source === drawable

    override fun isStateful(): Boolean = true

    override fun onStateChange(state: IntArray): Boolean {
        val nowPressed = state.contains(android.R.attr.state_pressed)
        if (nowPressed == pressed) return false
        pressed = nowPressed
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FloatingChatAppearanceChoice(
    title: String,
    first: String,
    second: String,
    secondSelected: Boolean,
    secondEnabled: Boolean = true,
    onSelect: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            listOf(first, second).forEachIndexed { index, label ->
                val isSecond = index == 1
                SegmentedButton(
                    selected = isSecond == secondSelected,
                    onClick = { if (isSecond != secondSelected) onSelect(isSecond) },
                    enabled = !isSecond || secondEnabled,
                    shape = SegmentedButtonDefaults.itemShape(index, 2),
                    label = { Text(label) },
                )
            }
        }
    }
}
