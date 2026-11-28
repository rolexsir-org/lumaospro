package com.lumaos.pro.launcher.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.RectF
import com.lumaos.pro.launcher.ui.theme.ColorMath
import com.lumaos.pro.launcher.ui.theme.RadiusRole
import com.lumaos.pro.launcher.ui.theme.ResolvedTheme
import com.lumaos.pro.launcher.ui.theme.ThemeColors

/**
 * Pure-Kotlin Liquid Glass palette for `RemoteViews` all bundled AppWidgets.
 *
 * Because Android AppWidgets can be placed on external launcher hosts over an
 * arbitrary bright or dark wallpaper without real-time `RenderEffect` blur, the
 * plate maintains a high-clarity ~94% glass fill tinted by [ResolvedTheme.colors]
 * and guarantees WCAG AA (>= 4.5:1) contrast for both primary and muted text
 * when composited over pure white *and* pure black backgrounds.
 */
data class WidgetGlassColors(
    val fillTop: Int,
    val fillBottom: Int,
    val edgeTop: Int,
    val edgeBottom: Int,
    val specular: Int,
    val primaryText: Int,
    val mutedText: Int,
    val accent: Int
)

object WidgetGlassPalette {

    fun fromTheme(theme: ResolvedTheme): WidgetGlassColors {
        val c = theme.colors
        val accentOpaque = ColorMath.opaque(c.accent)
        val rawTop = ColorMath.lerp(
            ColorMath.opaque(c.surface2),
            accentOpaque,
            if (theme.isDark) 0.08f else 0.05f
        )
        val rawBottom = ColorMath.lerp(
            ColorMath.opaque(c.surface1),
            accentOpaque,
            if (theme.isDark) 0.04f else 0.025f
        )

        // Clamp luminance so a very pale or ultra-deep dynamic surface still yields
        // >= 4.5:1 for muted text even after 94% alpha compositing over WHITE or BLACK.
        val clampedTop = clampPlateLuminance(rawTop, theme.isDark)
        val clampedBottom = clampPlateLuminance(rawBottom, theme.isDark)

        val fillTop = ColorMath.withAlpha(clampedTop, 0.94f)
        val fillBottom = ColorMath.withAlpha(clampedBottom, 0.95f)

        val edgeAnchor = if (theme.isDark) ColorMath.WHITE else ColorMath.BLACK
        val edgeTop = ColorMath.withAlpha(
            ColorMath.lerp(edgeAnchor, accentOpaque, 0.16f),
            if (theme.isDark) 0.34f else 0.18f
        )
        val edgeBottom = ColorMath.withAlpha(
            edgeAnchor,
            if (theme.isDark) 0.10f else 0.08f
        )
        val specular = ColorMath.withAlpha(
            ColorMath.WHITE,
            if (theme.isDark) 0.24f else 0.62f
        )

        val worstCaseBackgrounds = listOf(
            ColorMath.composite(fillTop, ColorMath.WHITE),
            ColorMath.composite(fillTop, ColorMath.BLACK),
            ColorMath.composite(fillBottom, ColorMath.WHITE),
            ColorMath.composite(fillBottom, ColorMath.BLACK)
        )

        val primary = ensureAcrossAll(ColorMath.opaque(c.onSurface), worstCaseBackgrounds, 7.0)
        val muted = ensureAcrossAll(ColorMath.opaque(c.onSurfaceMuted), worstCaseBackgrounds, 4.7)
        val accent = ensureAcrossAll(accentOpaque, worstCaseBackgrounds, 3.2)

        return WidgetGlassColors(
            fillTop = fillTop,
            fillBottom = fillBottom,
            edgeTop = edgeTop,
            edgeBottom = edgeBottom,
            specular = specular,
            primaryText = primary,
            mutedText = muted,
            accent = accent
        )
    }

    private fun clampPlateLuminance(color: Int, isDark: Boolean): Int {
        val lum = ColorMath.luminance(color)
        return when {
            isDark && lum > 0.10 -> ColorMath.lerp(color, ColorMath.BLACK, 0.45f)
            !isDark && lum < 0.72 -> ColorMath.lerp(color, ColorMath.WHITE, 0.45f)
            else -> color
        }
    }

    private fun ensureAcrossAll(fg: Int, backgrounds: List<Int>, minRatio: Double): Int {
        var resolved = fg
        for (bg in backgrounds) {
            resolved = ColorMath.ensureContrast(resolved, bg, minRatio)
        }
        return resolved
    }
}

/**
 * Renders a lightweight, parcel-safe Luma Glass rounded plate bitmap for AppWidgets,
 * cached per resolved theme so repeated metadata or battery updates allocate nothing.
 */
object WidgetGlassRenderer {

    private data class CacheKey(
        val colors: ThemeColors,
        val isDark: Boolean,
        val radiusDp: Float,
        val widthDp: Int,
        val heightDp: Int,
        val usesBlur: Boolean
    )

    // Multiple widgets/radii/sizes coexist. Bound retained software pixels (at most 8 × 512² × 4 bytes)
    // without recycling bitmaps still referenced by a RemoteViews parcel.
    private val cache = object : LinkedHashMap<CacheKey, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, Bitmap>?) = size > 8
    }

    @Synchronized
    fun clearCache() { cache.clear() }

    @Synchronized
    fun plateBitmap(context: Context, theme: ResolvedTheme, customRadiusDp: Float? = null,
                    options: android.os.Bundle? = null): Bitmap {
        val radiusDp = customRadiusDp ?: theme.radius(RadiusRole.LARGE)
        val requestedWidth = options?.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320)
            ?.takeIf { it > 0 } ?: 320
        val requestedHeight = options?.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180)
            ?.takeIf { it > 0 } ?: 180
        // Rasterize at a bounded resolution while retaining the actual aspect ratio.
        val scale = minOf(1f, 512f / maxOf(requestedWidth, requestedHeight))
        val width = (requestedWidth * scale).toInt().coerceAtLeast(1)
        val height = (requestedHeight * scale).toInt().coerceAtLeast(1)
        val key = CacheKey(theme.colors, theme.isDark, radiusDp, requestedWidth, requestedHeight, theme.usesBlur)
        cache[key]?.takeUnless { it.isRecycled }?.let { return it }

        val palette = WidgetGlassPalette.fromTheme(theme)
        // RemoteViews stretches this plate to the host's widget bounds. Keep the
        // actual theme geometry: Monolith must remain architectural, not a pill.
        val radius = (radiusDp.coerceIn(2f, 38f) * scale).coerceAtMost(minOf(width, height) / 2f)
        val stroke = scale.coerceAtLeast(0.25f)

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.density = Bitmap.DENSITY_NONE
        val canvas = Canvas(bitmap)
        val rect = RectF(stroke, stroke, width - stroke, height - stroke)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(),
            palette.fillTop, palette.fillBottom, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, radius, radius, paint)
        val clip = android.graphics.Path().apply { addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW) }
        val save = canvas.save()
        canvas.clipPath(clip)
        if (theme.usesBlur) {
            paint.shader = RadialGradient(width * 0.23f, height * 0.12f, width * 0.61f,
                ColorMath.withAlpha(palette.accent, 0.075f), 0, Shader.TileMode.CLAMP)
            canvas.drawRect(rect, paint)
        }
        canvas.restoreToCount(save)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(),
            if (theme.usesBlur) palette.specular else palette.edgeTop, palette.edgeBottom, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, radius, radius, paint)

        cache[key] = bitmap
        return bitmap
    }
}
