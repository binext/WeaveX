package com.Johnny.wcx.features.items.chat

import android.graphics.Canvas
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

/** 只记录标题栏背后的一条区域，一体式和三段式共用采样结果。 */
@RequiresApi(31)
internal class FloatingChatGlass(private val host: View, val source: View) {
    private val sample = RenderNode("Floating chat title backdrop")
    private val pieces = Array(3) { GlassPiece() }
    private val outline = Path()
    private val hostPosition = IntArray(2)
    private val sourcePosition = IntArray(2)
    private val capturedOffset = Point()
    private val density = host.resources.displayMetrics.density
    private val padding = (20 * density).roundToInt()
    private val blur = (if (Build.VERSION.SDK_INT >= 33) 2.4f else 5f) * density
    private val blurEffect = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
    private var pieceIndex = 0
    private var hasSample = false
    private var captureAttempted = false

    private fun locate() {
        host.getLocationInWindow(hostPosition)
        source.getLocationInWindow(sourcePosition)
    }

    fun needsUpdate(): Boolean {
        locate()
        return !captureAttempted || source.isDirty ||
            capturedOffset.x != sourcePosition[0] - hostPosition[0] ||
            capturedOffset.y != sourcePosition[1] - hostPosition[1]
    }

    fun record(canvas: Canvas, bounds: Rect) {
        hasSample = false
        pieceIndex = 0
        if (!canvas.isHardwareAccelerated || !source.isShown || source.width <= 0 || source.height <= 0) return
        locate()
        val x = sourcePosition[0] - hostPosition[0]
        val y = sourcePosition[1] - hostPosition[1]
        capturedOffset.set(x, y)
        captureAttempted = true
        if (x >= bounds.right || x + source.width <= bounds.left ||
            y >= bounds.bottom || y + source.height <= bounds.top
        ) return

        val width = bounds.width() + 2 * padding
        val height = bounds.height() + 2 * padding
        sample.setPosition(0, 0, width, height)
        val layer = sample.beginRecording(width, height)
        try {
            layer.translate(
                (x - bounds.left + padding - source.scrollX).toFloat(),
                (y - bounds.top + padding - source.scrollY).toFloat(),
            )
            source.draw(layer)
        } finally {
            sample.endRecording()
        }
        hasSample = true
    }

    fun draw(canvas: Canvas, rect: RectF, radius: Float): Boolean {
        if (!hasSample || pieceIndex >= pieces.size) return false
        val piece = pieces[pieceIndex++]
        val width = ceil(rect.width()).toInt() + 2 * padding
        val height = ceil(rect.height()).toInt() + 2 * padding
        val node = piece.node
        if (piece.width != width || piece.height != height || piece.radius != radius) {
            node.setPosition(0, 0, width, height)
            node.setRenderEffect(
                if (Build.VERSION.SDK_INT >= 33) {
                    GlassRefraction.effect(width, height, radius, padding, density, blurEffect)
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
            layer.translate(-rect.left, -rect.top)
            layer.drawRenderNode(sample)
        } finally {
            node.endRecording()
        }
        outline.rewind()
        outline.addRoundRect(rect, radius, radius, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(outline)
        canvas.translate(rect.left - padding, rect.top - padding)
        canvas.drawRenderNode(node)
        canvas.restoreToCount(save)
        return true
    }

    private class GlassPiece {
        val node = RenderNode("Floating chat title glass")
        var width = 0
        var height = 0
        var radius = -1f
    }

    @RequiresApi(33)
    private object GlassRefraction {
        fun effect(width: Int, height: Int, radius: Float, padding: Int, density: Float, blur: RenderEffect): RenderEffect {
            val shader = RuntimeShader(SHADER)
            shader.setFloatUniform("size", width.toFloat(), height.toFloat())
            shader.setFloatUniform("corner", radius)
            shader.setFloatUniform("padding", padding.toFloat())
            shader.setFloatUniform("depth", 11 * density)
            shader.setFloatUniform("strength", 15 * density)
            return RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(shader, "content"),
                blur,
            )
        }

        // 中央轻度模糊，弧形折射和轻微色散集中在边缘，保留背景轮廓。
        private const val SHADER = """
            uniform shader content;
            uniform float2 size;
            uniform float corner;
            uniform float padding;
            uniform float depth;
            uniform float strength;

            half4 main(float2 position) {
                float2 centered = position - size * 0.5;
                float2 inset = abs(centered) - (size * 0.5 - padding - corner);
                float edgeDistance = length(max(inset, 0.0)) + min(max(inset.x, inset.y), 0.0) - corner;
                float rim = clamp(1.0 + edgeDistance / depth, 0.0, 1.0);
                if (rim <= 0.0) {
                    return content.eval(position);
                }
                float bend = 1.0 - sqrt(max(0.0, 1.0 - rim * rim));
                float2 normal = max(inset, 0.0);
                if (length(normal) < 0.0001) {
                    normal = inset.x > inset.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
                }
                float2 offset = normalize(normal) * sign(centered) * bend * strength;
                float2 refracted = position - offset;
                half4 middle = content.eval(refracted);
                float2 spread = offset * (0.11 * rim);
                half4 red = content.eval(refracted + spread);
                half4 blue = content.eval(refracted - spread);
                return half4(min(half3(red.r, middle.g, blue.b), half3(middle.a)), middle.a);
            }
        """
    }
}
