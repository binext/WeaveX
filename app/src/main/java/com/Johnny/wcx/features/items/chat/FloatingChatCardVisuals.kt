package com.Johnny.wcx.features.items.chat

import android.graphics.Canvas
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
import androidx.annotation.RequiresApi
import com.Johnny.wcx.utils.android.isDarkMode
import java.util.WeakHashMap
import kotlin.math.ceil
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
        val original = if (previous?.replacement === current && previous != null) previous.original else current
        backgrounds[view] = Background(original, appearance)
        setBackgroundWithPadding(view, appearance)
    }

    fun clearForeground(view: View) {
        val foreground = view.foreground ?: return
        foregrounds[view] = foreground
        view.foreground = null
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

/** 在标题栏范围内重绘壁纸及聊天消息，一体式和分段式共用取样。 */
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
    private val blur = 4f * density
    private val blurEffect = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
    private val glassSource = RenderEffect.createChainEffect(
        blurEffect,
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

    fun draw(canvas: Canvas, rect: RectF, radius: Float, glass: Boolean): Boolean {
        if (!hasSample || pieceIndex >= pieces.size) return false
        outline.rewind()
        outline.addRoundRect(rect, radius, radius, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(outline)
        if (!glass) {
            canvas.translate((captureBounds.left - padding).toFloat(), (captureBounds.top - padding).toFloat())
            canvas.drawRenderNode(sample)
        } else {
            drawGlass(canvas, rect, radius)
        }
        canvas.restoreToCount(save)
        return true
    }

    private fun drawGlass(canvas: Canvas, rect: RectF, radius: Float) {
        val piece = pieces[pieceIndex++]
        val width = ceil(rect.width()).toInt() + 2 * padding
        val height = ceil(rect.height()).toInt() + 2 * padding
        val node = piece.node
        if (piece.width != width || piece.height != height || piece.radius != radius) {
            node.setPosition(0, 0, width, height)
            node.setRenderEffect(
                if (Build.VERSION.SDK_INT >= 33) {
                    GlassRefraction.effect(rect.width(), rect.height(), radius, padding, density, glassSource)
                } else {
                    blurEffect
                }
            )
            piece.width = width
            piece.height = height
            piece.radius = radius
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
        var width = 0
        var height = 0
        var radius = -1f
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
                float2 normal = max(edge, 0.0);
                if (dot(normal, normal) < 0.0001) {
                    normal = edge.x > edge.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
                }
                float bend = 1.0 - sqrt(max(0.0, 1.0 - rim * rim));
                float2 displacement = normalize(normal) * sign(centered) * bend * strength;
                float2 lens = position - displacement;
                float dispersion = clamp(centered.x * centered.y / (halfSize.x * halfSize.y), -1.0, 1.0);
                float2 chromaticStep = displacement * dispersion / 3.0;
                half4 samples = content.eval(lens + chromaticStep * 3.0) + content.eval(lens + chromaticStep * 2.0)
                    + content.eval(lens + chromaticStep);
                half4 middle = content.eval(lens);
                half4 far = content.eval(lens - chromaticStep) + content.eval(lens - chromaticStep * 2.0)
                    + content.eval(lens - chromaticStep * 3.0);
                half alpha = (samples.a + middle.a + far.a) / 7.0;
                half3 rgb = half3((samples.r + middle.r * 0.5) / 3.5,
                    (samples.g + middle.g * 2.0 + far.g) / 8.0,
                    (far.b + middle.b * 0.5) / 3.5);
                return half4(min(rgb, half3(alpha)), alpha);
            }
        """
    }

    companion object {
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
