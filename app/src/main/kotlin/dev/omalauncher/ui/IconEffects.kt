package dev.omalauncher.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.toArgb
import dev.omalauncher.theme.ColorSpec
import dev.omalauncher.theme.Style

@Immutable
data class IconLook(
    val pack: String? = null,
    val shape: String = SHAPE_SYSTEM,
    val backdrop: Boolean = true,
    val grayscale: Boolean = false,
    val tintArgb: Int? = null,
) {
    companion object {
        const val SHAPE_SYSTEM = "system"
        const val SHAPE_CIRCLE = "circle"
        const val SHAPE_SQUIRCLE = "squircle"
        const val SHAPE_SQUARE = "square"

        fun of(
            style: Style,
            palette: ThemePalette = Palette.current,
        ): IconLook {
            val spec = style[Style.ICON_TINT]
            val tint =
                when (spec) {
                    ColorSpec.NONE -> null
                    ColorSpec.THEME -> palette.accent
                    else -> hexColor(spec) ?: palette.named[spec]
                }?.toArgb()
            return IconLook(
                pack = style[Style.ICON_PACK],
                shape = style[Style.ICON_SHAPE],
                backdrop = style[Style.ICON_BACKDROP],
                grayscale = style[Style.ICON_GRAYSCALE],
                tintArgb = tint,
            )
        }
    }
}

fun drawAppDrawable(
    d: Drawable,
    px: Int,
    backdrop: Boolean,
): Bitmap {
    val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val fg = if (!backdrop && d is AdaptiveIconDrawable) d.foreground else null
    if (fg != null) {
        val inset = (-px * 0.22f).toInt()
        fg.setBounds(inset, inset, px - inset, px - inset)
        fg.draw(canvas)
    } else {
        d.setBounds(0, 0, px, px)
        d.draw(canvas)
    }
    return bmp
}

fun finishIcon(
    source: Bitmap,
    look: IconLook,
): Bitmap {
    var bmp = source
    val shape = look.shape
    if (shape != IconLook.SHAPE_SYSTEM && shape != IconLook.SHAPE_SQUARE) {
        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        val path = Path()
        val half = bmp.width / 2f
        if (shape == IconLook.SHAPE_CIRCLE) {
            path.addCircle(half, half, half, Path.Direction.CW)
        } else {
            path.addRoundRect(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat(), half * 0.6f, half * 0.6f, Path.Direction.CW)
        }
        Canvas(out).run {
            drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG))
            drawBitmap(bmp, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) })
        }
        bmp = out
    }
    if (look.grayscale) {
        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }
        Canvas(out).drawBitmap(bmp, 0f, 0f, paint)
        bmp = out
    }
    look.tintArgb?.let { argb ->
        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { colorFilter = PorterDuffColorFilter(argb, PorterDuff.Mode.MULTIPLY) }
        Canvas(out).drawBitmap(bmp, 0f, 0f, paint)
        bmp = out
    }
    return bmp
}
