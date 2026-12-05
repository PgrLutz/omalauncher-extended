package dev.omalauncher

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.util.Log
import android.util.SizeF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.omalauncher.linux.KernelSu
import dev.omalauncher.widgets.AndroidWidget
import dev.omalauncher.widgets.WidgetLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil

class AppWidgetCatalog(
    private val context: Context,
) {
    private val manager by lazy { AppWidgetManager.getInstance(context) }
    private val host by lazy { AppWidgetHost(context, HOST_ID) }
    private val me = Process.myUserHandle()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watching = false
    private var listening = false
    private var homeActive = false

    var providers by mutableStateOf(emptyList<AppWidgetProviderInfo>())
        private set

    fun ensureLoaded() {
        if (!watching) {
            watching = true
            runCatching {
                context.getSystemService(LauncherApps::class.java).registerCallback(
                    object : LauncherApps.Callback() {
                        override fun onPackageAdded(packageName: String, user: UserHandle) = changed(user)

                        override fun onPackageRemoved(packageName: String, user: UserHandle) = changed(user)

                        override fun onPackageChanged(packageName: String, user: UserHandle) = changed(user)

                        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = changed(user)

                        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = changed(user)
                    },
                )
            }
        }
        reload()
    }

    private fun changed(user: UserHandle) {
        if (user == me) reload()
    }

    private fun reload() {
        scope.launch {
            providers =
                withContext(Dispatchers.IO) {
                    runCatching { manager.getInstalledProvidersForProfile(me) }
                        .onFailure { Log.w(TAG, "cannot list widgets", it) }
                        .getOrDefault(emptyList())
                        .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 && it.provider.packageName != context.packageName }
                }
        }
    }

    fun forgetAllBut(keep: Set<Int>) {
        if (keep.isEmpty() && !listening) return
        runCatching { host.appWidgetIds.filter { it !in keep }.forEach(host::deleteAppWidgetId) }
    }

    fun updateListening(
        active: Boolean = homeActive,
        hasWidgets: Boolean,
    ) {
        homeActive = active
        val want = active && hasWidgets
        if (want == listening) return
        listening = want
        if (want) {
            ensureLoaded()
            runCatching { host.startListening() }.onFailure { Log.w(TAG, "cannot listen for widget updates", it) }
        } else {
            runCatching { host.stopListening() }
        }
    }

    fun info(id: Int): AppWidgetProviderInfo? = if (id <= 0) null else runCatching { manager.getAppWidgetInfo(id) }.getOrNull()

    fun provider(component: ComponentName): AppWidgetProviderInfo? =
        providers.firstOrNull { it.provider == component }
            ?: runCatching { manager.getInstalledProvidersForProfile(me) }.getOrDefault(emptyList()).firstOrNull { it.provider == component }

    fun allocate() = host.allocateAppWidgetId()

    fun delete(id: Int) {
        if (id > 0) runCatching { host.deleteAppWidgetId(id) }
    }

    fun bind(
        id: Int,
        info: AppWidgetProviderInfo,
    ): Boolean {
        if (runCatching { manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) }.getOrDefault(false)) return true
        if (KernelSu.grantAppWidgetBind(context.packageName)) {
            return runCatching { manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) }.getOrDefault(false)
        }
        return false
    }

    fun bindIntent(
        id: Int,
        info: AppWidgetProviderInfo,
    ) = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)

    fun needsConfiguring(info: AppWidgetProviderInfo) =
        info.configure != null &&
            (Build.VERSION.SDK_INT < 31 || info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL == 0)

    fun reconfigurable(info: AppWidgetProviderInfo) =
        info.configure != null && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0

    fun configure(
        activity: Activity,
        id: Int,
        requestCode: Int,
    ): Boolean =
        runCatching { host.startAppWidgetConfigureActivityForResult(activity, id, 0, requestCode, null) }
            .onFailure { Log.w(TAG, "cannot configure widget $id", it) }
            .isSuccess

    fun createView(
        context: Context,
        id: Int,
        info: AppWidgetProviderInfo,
    ): AppWidgetHostView = host.createView(context, id, info)

    suspend fun preview(
        info: AppWidgetProviderInfo,
        maxPx: Int,
    ): ImageBitmap? =
        withContext(Dispatchers.IO) {
            val density = context.resources.displayMetrics.densityDpi
            runCatching { (info.loadPreviewImage(context, density) ?: info.loadIcon(context, density))?.let { bitmap(it, maxPx) } }.getOrNull()
        }

    private fun bitmap(
        d: Drawable,
        maxPx: Int,
    ): ImageBitmap {
        val w = d.intrinsicWidth.takeIf { it > 0 } ?: maxPx
        val h = d.intrinsicHeight.takeIf { it > 0 } ?: maxPx
        val scale = minOf(1f, maxPx.toFloat() / maxOf(w, h))
        val bmp = Bitmap.createBitmap((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, bmp.width, bmp.height)
        d.draw(Canvas(bmp))
        return bmp.asImageBitmap()
    }

    fun item(
        id: Int,
        info: AppWidgetProviderInfo,
        page: Int,
        layout: WidgetLayout,
    ): AndroidWidget {
        val metrics = context.resources.displayMetrics
        val gap = Math.round(6 * metrics.density)
        val cell = (metrics.widthPixels - gap) / layout.columns.toFloat()
        fun span(px: Int) = ceil((px + gap) / cell).toInt().coerceAtLeast(1)
        val w = span(info.minWidth).coerceAtMost(layout.columns)
        val h = span(info.minHeight).coerceAtMost(8)
        val minW =
            if (info.resizeMode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0 && info.minResizeWidth > 0) {
                span(info.minResizeWidth).coerceAtMost(w)
            } else {
                1
            }
        val minH =
            if (info.resizeMode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0 && info.minResizeHeight > 0) {
                span(info.minResizeHeight).coerceAtMost(h)
            } else {
                1
            }
        return AndroidWidget(id, page, info.provider, label(info), w to h, minW to minH)
    }

    fun label(info: AppWidgetProviderInfo): String = runCatching { info.loadLabel(context.packageManager) }.getOrNull() ?: info.provider.shortClassName

    companion object {
        private const val TAG = "AppWidgets"
        private const val HOST_ID = 1024
    }
}

fun sizeWidget(
    view: AppWidgetHostView,
    width: Float,
    height: Float,
) {
    if (Build.VERSION.SDK_INT >= 31) {
        view.updateAppWidgetSize(Bundle(), listOf(SizeF(width, height)))
    } else {
        @Suppress("DEPRECATION")
        view.updateAppWidgetSize(null, width.toInt(), height.toInt(), width.toInt(), height.toInt())
    }
}
