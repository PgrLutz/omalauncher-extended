package dev.omalauncher.theme

import android.app.WallpaperColors
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.Display
import android.view.SurfaceHolder
import androidx.core.graphics.toColorInt
import dev.omalauncher.ui.decodeForScreen
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Android 12+ derives the system color scheme (quick settings, notifications,
 * Settings, keyboard, dynamic-color apps) from the colors the wallpaper reports.
 */
class OmarchyWallpaperService : WallpaperService() {
    private var engine: OmarchyEngine? = null

    override fun onCreateEngine(): Engine = OmarchyEngine().also { engine = it }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        engine?.drawFromOutside()
    }

    override fun onDestroy() {
        engine = null
        super.onDestroy()
    }

    private inner class OmarchyEngine : Engine() {
        private val main = Handler(Looper.getMainLooper())
        private val decoder = Executors.newSingleThreadExecutor()
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val displays = getSystemService(DisplayManager::class.java)

        private var colors: Map<String, String> = emptyMap()
        private var bitmap: Bitmap? = null
        private var loadedPath: String? = null

        private var xOffset = 0.5f

        private val onThemeChanged: () -> Unit = { main.post { reload() } }

        private val onDisplayChanged =
            object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) = Unit

                override fun onDisplayRemoved(displayId: Int) = Unit

                override fun onDisplayChanged(displayId: Int) {
                    if (displayId == Display.DEFAULT_DISPLAY) main.post { draw() }
                }
            }

        fun drawFromOutside() = draw()

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setOffsetNotificationsEnabled(true)
            ThemeStore.changeListeners.add(onThemeChanged)
            displays?.registerDisplayListener(onDisplayChanged, main)
            reload()
        }

        override fun onDestroy() {
            displays?.unregisterDisplayListener(onDisplayChanged)
            ThemeStore.changeListeners.remove(onThemeChanged)
            decoder.shutdownNow()
            super.onDestroy()
        }

        override fun onSurfaceChanged(
            holder: SurfaceHolder,
            format: Int,
            width: Int,
            height: Int,
        ) {
            super.onSurfaceChanged(holder, format, width, height)
            draw()
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int,
        ) {
            if (xOffset == this.xOffset) return
            this.xOffset = xOffset
            if (isVisible) draw()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            if (visible) draw()
        }

        private fun reload() {
            if (decoder.isShutdown) return
            decoder.execute {
                val (themeColors, file) = ThemeStore.savedSelection(this@OmarchyWallpaperService) ?: (emptyMap<String, String>() to null)
                val decoded = if (file?.path != loadedPath) file?.let { decodeForScreen(it, this@OmarchyWallpaperService) } else null
                main.post {
                    val colorsChanged = themeColors != colors
                    colors = themeColors
                    if (file?.path != loadedPath) {
                        loadedPath = file?.path
                        bitmap?.recycle()
                        bitmap = decoded
                    }
                    draw()
                    if (colorsChanged) notifyColorsChanged()
                }
            }
        }

        private fun viewport(
            canvasWidth: Int,
            canvasHeight: Int,
        ): Pair<Int, Int> {
            val metrics = this@OmarchyWallpaperService.resources.displayMetrics
            val width = metrics.widthPixels
            val height = metrics.heightPixels
            return if (width > 0 && height > 0) width to height else canvasWidth to canvasHeight
        }

        private fun draw() {
            val holder = surfaceHolder
            val canvas = runCatching { holder.lockHardwareCanvas() }.getOrNull() ?: return
            try {
                canvas.drawColor(color("background", Color.BLACK))
                val bmp = bitmap ?: return
                val (viewWidth, viewHeight) = viewport(canvas.width, canvas.height)
                val scale = maxOf(viewWidth / bmp.width.toFloat(), viewHeight / bmp.height.toFloat())
                val drawWidth = (bmp.width * scale).roundToInt()
                val drawHeight = (bmp.height * scale).roundToInt()
                val window = ((canvas.width - viewWidth) * xOffset).roundToInt()
                val travel = minOf(drawWidth - viewWidth, viewWidth / 2).coerceAtLeast(0)
                val pan = ((xOffset - 0.5f) * travel).roundToInt()
                val left = window + (viewWidth - drawWidth) / 2 + pan
                val top = (canvas.height - drawHeight) / 2
                canvas.drawBitmap(bmp, null, Rect(left, top, left + drawWidth, top + drawHeight), paint)
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        }

        private fun color(
            key: String,
            fallback: Int,
        ): Int = colors[key]?.let { runCatching { it.toColorInt() }.getOrNull() } ?: fallback

        /** The theme palette, accent first: Android seeds its system colors from the most prominent one. */
        override fun onComputeColors(): WallpaperColors? {
            if (colors.isEmpty()) return null
            val primary = Color.valueOf(color("accent", Color.BLUE))
            val secondary = Color.valueOf(color("magenta", color("accent", Color.BLUE)))
            val tertiary = Color.valueOf(color("background", Color.BLACK))
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return WallpaperColors(primary, secondary, tertiary)
            val hints =
                if (colors["mode"] == "light") WallpaperColors.HINT_SUPPORTS_DARK_TEXT else WallpaperColors.HINT_SUPPORTS_DARK_THEME
            return WallpaperColors(primary, secondary, tertiary, hints)
        }
    }
}