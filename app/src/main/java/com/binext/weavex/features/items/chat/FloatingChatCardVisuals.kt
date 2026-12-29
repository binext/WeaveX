package com.binext.weavex.features.items.chat

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.PixelFormat
import android.graphics.Paint
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Path
import android.graphics.Point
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
import com.binext.weavex.utils.android.isDarkMode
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
        RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.04f) })),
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

    /** 单独的磨砂材质，不运行折射 shader；只对当前条目的采样矩形做模糊。 */
    private val frostEffect by lazy(LazyThreadSafetyMode.NONE) {
        RenderEffect.createBlurEffect(10f * density, 10f * density, Shader.TileMode.CLAMP)
    }

    private var frostConfigured = false

    fun drawFrosted(canvas: Canvas, rect: RectF, radius: Float): Boolean {
        if (!hasSample || !canvas.isHardwareAccelerated) return false
        // 这个实例只服务于磨砂卡片，不与液态玻璃实例混用。
        if (!frostConfigured) {
            sample.setRenderEffect(frostEffect)
            frostConfigured = true
        }
        outline.rewind()
        outline.addRoundRect(rect, radius, radius, Path.Direction.CW)
        val save = canvas.save()
        try {
            canvas.clipPath(outline)
            canvas.translate((captureBounds.left - padding).toFloat(), (captureBounds.top - padding).toFloat())
            canvas.drawRenderNode(sample)
        } finally {
            canvas.restoreToCount(save)
        }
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
            shader.setFloatUniform("depth", 7f * density)
            shader.setFloatUniform("strength", 10f * density)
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
                float2 band = displacement * dispersion * 0.12;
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
    private var localOverlay = false
    private val folderWindow by lazy(LazyThreadSafetyMode.NONE) { FloatingChatHeader.isFolderWindow(host) }

    // 内嵌聊天由宿主平移整个页面，窗口根叠层不会跟随。选能容纳投影的最近父层，
    // 避免与标题或输入栏等高的容器裁掉阴影。外层文件夹标题仍沿用原有父层。
    private fun shadowRoot(): View {
        if (localOverlay) return host.parent as? View ?: host
        if (!folderWindow) return host.rootView
        var parent = host.parent as? View ?: return host
        val margin = ceil(spread * 1.4f).toInt() + 1
        while (parent.height < host.height + 2 * margin) {
            parent = parent.parent as? View ?: break
        }
        return parent
    }

    fun update(shapes: List<Piece>, elevationDp: Int, softened: Boolean = false, lightGlass: Boolean = false,
               localOverlay: Boolean = false) {
        this.localOverlay = localOverlay
        if (elevationDp <= 0 || shapes.isEmpty() || !host.isAttachedToWindow) {
            clear()
            return
        }
        val pixels = elevationDp * host.resources.displayMetrics.density
        val newSpread = pixels * when {
            lightGlass -> 0.68f
            softened -> 0.45f
            else -> 0.60f
        }
        val newStrength = (elevationDp / 10f).coerceAtMost(1.6f) * when {
            lightGlass -> 0.30f
            softened -> 0.62f
            else -> 1f
        }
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
        val root = shadowRoot()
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
        if (!host.isShown) return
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

/** 玻璃上缘的直接高光与下缘的反光，沿圆端自然变弱。 */
internal class FloatingChatGlassRim {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var fallbackHeight = 0f
    private var fallbackLight: LinearGradient? = null

    private val edgeLight by lazy(LazyThreadSafetyMode.NONE) {
        if (Build.VERSION.SDK_INT >= 33) EdgeLight() else null
    }

    fun draw(canvas: Canvas, rect: RectF, radius: Float, density: Float, dark: Boolean) {
        val width = rect.width()
        val height = rect.height()
        if (width <= 0f || height <= 0f) return

        val save = canvas.save()
        canvas.translate(rect.left, rect.top)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                paint.style = Paint.Style.FILL
                paint.shader = edgeLight?.shader(width, height, radius, density, dark)
                canvas.drawRoundRect(0f, 0f, width, height, radius, radius, paint)
            } else {
                if (fallbackLight == null || fallbackHeight != height) {
                    fallbackHeight = height
                    fallbackLight = LinearGradient(
                        0f, 0f, 0f, height,
                        intArrayOf(0xAFFFFFFF.toInt(), 0x06FFFFFF, 0x06FFFFFF, 0x72FFFFFF),
                        floatArrayOf(0f, 0.18f, 0.82f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 0.8f * density
                paint.shader = fallbackLight
                val inset = paint.strokeWidth / 2f
                val innerRadius = (radius - inset).coerceAtLeast(0f)
                canvas.drawRoundRect(inset, inset, width - inset, height - inset, innerRadius, innerRadius, paint)
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }

    @RequiresApi(33)
    private class EdgeLight {
        private val shader by lazy(LazyThreadSafetyMode.NONE) {
            RuntimeShader("""
                uniform float2 halfSize;
                uniform float radius;
                uniform float rimWidth;
                uniform float lightTheme;
                half4 main(float2 position) {
                    float2 p = position - halfSize;
                    float corner = min(radius, min(halfSize.x, halfSize.y));
                    float2 edge = abs(p) - (halfSize - corner);
                    float2 n = max(edge, 0.0);
                    if (dot(n, n) < 0.0001) {
                        n = edge.x >= edge.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
                    }
                    float verticalNormal = normalize(n).y * sign(p.y);
                    float distance = length(max(edge, 0.0)) + min(max(edge.x, edge.y), 0.0) - corner;
                    float inside = max(0.0, -distance) / rimWidth;
                    float falloff = 1.0 - smoothstep(0.18, 1.25, inside);
                    float upper = pow(max(-verticalNormal, 0.0), 1.7);
                    float lower = pow(max(verticalNormal, 0.0), 1.9);
                    float white = falloff * (0.025 + 0.87 * upper + 0.65 * lower);
                    // 白底上的内沿保留很浅的中性过渡，避免亮线融进背景。
                    float shoulder = smoothstep(0.30, 0.67, inside) * (1.0 - smoothstep(0.67, 1.36, inside));
                    float neutral = shoulder * (0.09 + 0.035 * max(upper, lower));
                    // 浅色用一道渐隐亮边。取消灰色内沿，让玻璃深度来自底图和外部软阴影。
                    white = mix(white, falloff * (0.045 + 0.88 * upper + 0.52 * lower), lightTheme);
                    neutral *= (1.0 - lightTheme) * (1.0 - white);
                    return half4(half3(white + 0.38 * neutral), white + neutral);
                }
            """.trimIndent())
        }

        fun shader(width: Float, height: Float, radius: Float, density: Float, dark: Boolean): Shader {
            shader.setFloatUniform("halfSize", width * 0.5f, height * 0.5f)
            shader.setFloatUniform("radius", radius)
            shader.setFloatUniform("rimWidth", (if (dark) 1.9f else 1.5f) * density)
            shader.setFloatUniform("lightTheme", if (dark) 0f else 1f)
            return shader
        }
    }
}

internal fun floatingChatGlassLabel(): String =
    if (Build.VERSION.SDK_INT >= 33) "液态玻璃" else "磨砂玻璃"
