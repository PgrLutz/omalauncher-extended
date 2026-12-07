package dev.omalauncher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.omalauncher.apps.AndroidApp
import dev.omalauncher.linux.LinuxApp
import dev.omalauncher.system.AppLanguage
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.LeftToRight
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.SystemBarsEffect
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.applySystemBars
import dev.omalauncher.widgets.WidgetSpec

private sealed interface HybridItem {
    val key: String
    val label: String
    val searchTarget: String
    val detail: String

    data class Linux(
        val app: LinuxApp,
    ) : HybridItem {
        override val key get() = "l:${app.id}"
        override val label get() = app.name
        override val searchTarget get() = "${app.id} ${app.exec}".lowercase()
        override val detail get() = app.exec
    }

    data class Desktop(
        override val label: String,
        override val detail: String,
    ) : HybridItem {
        override val key get() = "d:sway"
        override val searchTarget get() = "sway desktop omarchy linux tiling"
    }

    data class Owl(
        val spec: WidgetSpec,
    ) : HybridItem {
        override val key get() = "o:${spec.file.name}"
        override val label get() = spec.name
        override val searchTarget get() = spec.file.name.lowercase()
        override val detail get() = spec.file.name
    }

    data class Android(
        val app: AndroidApp,
    ) : HybridItem {
        override val key get() = "a:${app.key}"
        override val label get() = app.label
        override val searchTarget get() = "${app.english.orEmpty()} ${app.component.packageName}".lowercase()
        override val detail get() = app.component.packageName
    }
}

private fun handleSpotlightKeyEvent(
    event: KeyEvent,
    itemCount: Int,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onLaunch: () -> Unit,
    onDismiss: () -> Unit,
): Boolean {
    if (event.action != KeyEvent.ACTION_DOWN) return false
    val isAltSpace =
        event.keyCode == KeyEvent.KEYCODE_SPACE &&
            event.isAltPressed &&
            !event.isCtrlPressed &&
            !event.isMetaPressed
    if (event.keyCode == KeyEvent.KEYCODE_ESCAPE || event.keyCode == KeyEvent.KEYCODE_BACK || isAltSpace) {
        if (event.repeatCount == 0) onDismiss()
        return true
    }
    return when {
        event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            (event.keyCode == KeyEvent.KEYCODE_N && event.isCtrlPressed) ||
            (event.keyCode == KeyEvent.KEYCODE_TAB && !event.isShiftPressed) -> {
            if (itemCount > 0) onSelect((selectedIndex + 1).coerceAtMost(itemCount - 1))
            true
        }
        event.keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            (event.keyCode == KeyEvent.KEYCODE_P && event.isCtrlPressed) ||
            (event.keyCode == KeyEvent.KEYCODE_TAB && event.isShiftPressed) -> {
            if (itemCount > 0) onSelect((selectedIndex - 1).coerceAtLeast(0))
            true
        }
        event.keyCode == KeyEvent.KEYCODE_ENTER || event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER -> {
            if (event.repeatCount == 0) onLaunch()
            true
        }
        else -> false
    }
}

private fun spotlightIcon(
    item: HybridItem,
    runtime: Runtime,
): ImageBitmap? =
    when (item) {
        is HybridItem.Linux -> runtime.linuxApps.icons[item.app.id]
        is HybridItem.Desktop -> null
        is HybridItem.Owl -> runtime.owlIcon(item.spec, mono = false)
        is HybridItem.Android -> runtime.androidApps.icons[item.app.key]
    }

private fun buildHybridItems(
    query: String,
    linuxOnly: Boolean,
    linuxApps: List<HybridItem.Linux>,
    desktopItem: HybridItem.Desktop,
    otherApps: List<HybridItem>,
    recentRank: Map<String, Int>,
): List<HybridItem> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) {
        val base = if (linuxOnly) linuxApps else linuxApps + otherApps
        val sorted =
            base.sortedWith(
                compareBy<HybridItem> { recentRank[it.key] ?: Int.MAX_VALUE }
                    .thenBy { it.label.lowercase() },
            )
        return sorted + desktopItem
    }
    val linuxMatches = scoredMatches(linuxApps + desktopItem, q, recentRank)
    if (linuxOnly && linuxMatches.isNotEmpty()) return linuxMatches
    val extraMatches = scoredMatches(otherApps, q, recentRank)
    return linuxMatches + extraMatches
}

private fun scoredMatches(
    items: List<HybridItem>,
    queryLower: String,
    recentRank: Map<String, Int>,
): List<HybridItem> =
    items
        .mapNotNull { item ->
            val nameLower = item.label.lowercase()
            val score =
                when {
                    nameLower.startsWith(queryLower) -> 0
                    nameLower.contains(queryLower) -> 1
                    item.searchTarget.contains(queryLower) -> 2
                    else -> null
                }
            score?.let { it to item }
        }.sortedWith(
            compareBy<Pair<Int, HybridItem>> { it.first }
                .thenBy { recentRank[it.second.key] ?: Int.MAX_VALUE }
                .thenBy { it.second.label.lowercase() },
        ).map { it.second }

@Composable
internal fun SpotlightPanel(
    runtime: Runtime,
    targetDisplayId: Int,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    onItemCountChange: (Int) -> Unit,
    onRegisterLaunchCurrent: (() -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var linuxOnly by remember { mutableStateOf(true) }
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val desktopLabel = stringResource(R.string.linux_desktop_launcher_label)
    val desktopItem = remember(desktopLabel) { HybridItem.Desktop(desktopLabel, "omarchy desktop") }

    LaunchedEffect(Unit) {
        runtime.refreshApps()
        runCatching { focusRequester.requestFocus() }
    }

    val linuxApps = runtime.linuxApps.apps
    val owlApps = runtime.widgets.apps()
    val androidApps = runtime.androidApps.apps
    val recentRank =
        remember(runtime.usage.recent) {
            runtime.usage.recent.withIndex().associate { (idx, key) -> key to idx }
        }

    val items =
        remember(query, linuxOnly, linuxApps, desktopItem, owlApps, androidApps, recentRank) {
            buildHybridItems(
                query = query,
                linuxOnly = linuxOnly,
                linuxApps = linuxApps.map(HybridItem::Linux),
                desktopItem = desktopItem,
                otherApps = owlApps.map(HybridItem::Owl) + androidApps.map(HybridItem::Android),
                recentRank = recentRank,
            )
        }

    onItemCountChange(items.size)
    LaunchedEffect(items.size) {
        onSelectedIndexChange(
            if (items.isEmpty()) 0 else selectedIndex.coerceIn(0, items.size - 1),
        )
    }

    LaunchedEffect(selectedIndex, items.size) {
        if (items.isNotEmpty() && selectedIndex in items.indices) {
            listState.scrollToItem(selectedIndex)
        }
    }

    fun launchItem(item: HybridItem) {
        runtime.usage.record(item.key)
        when (item) {
            is HybridItem.Linux -> runtime.launch(item.app, targetDisplayId)
            is HybridItem.Desktop -> runtime.desktop.start(targetDisplayId)
            is HybridItem.Owl -> runtime.openOwlApp(item.spec.file.name, targetDisplayId)
            is HybridItem.Android -> runtime.androidApps.open(item.app, targetDisplayId)
        }
        onDismiss()
    }

    fun launchCurrent() {
        val picked = items.getOrNull(selectedIndex)
        if (picked != null) {
            launchItem(picked)
            return
        }
        val raw = query.trim()
        if (raw.isNotEmpty()) {
            runtime.launchApp(raw, targetDisplayId)
            onDismiss()
        }
    }

    onRegisterLaunchCurrent(::launchCurrent)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 640.dp)
                .heightIn(max = 560.dp)
                .fillMaxSize()
                .background(Palette.background)
                .border(1.dp, Palette.accent)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {}
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BracketAction(
                    stringResource(R.string.activity_linux),
                    if (linuxOnly) Palette.accent else Palette.muted,
                ) {
                    linuxOnly = true
                    onSelectedIndexChange(0)
                }
                BracketAction(
                    stringResource(R.string.linux_desktop_open_apps),
                    if (!linuxOnly) Palette.accent else Palette.muted,
                ) {
                    linuxOnly = false
                    onSelectedIndexChange(0)
                }
                Spacer(Modifier.weight(1f))
                BracketAction(
                    stringResource(R.string.linux_desktop_open_sway),
                    if (runtime.desktop.running) Palette.green else Palette.accent,
                ) {
                    runtime.desktop.start(targetDisplayId)
                    onDismiss()
                }
                BracketAction(
                    stringResource(R.string.activity_terminal),
                    Palette.foreground,
                ) {
                    runtime.terminal(null, context.getString(R.string.activity_terminal), displayId = targetDisplayId)
                    onDismiss()
                }
                BracketAction(
                    stringResource(R.string.link_close),
                    Palette.muted,
                ) {
                    onDismiss()
                }
            }

            val fieldStyle = Mono.copy(color = Palette.foreground, fontSize = TextSize.Item)
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Palette.surface)
                    .border(1.dp, Palette.border)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                BasicTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        onSelectedIndexChange(0)
                    },
                    singleLine = true,
                    textStyle = fieldStyle,
                    cursorBrush = SolidColor(Palette.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { launchCurrent() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    decorationBox = { inner ->
                        Box {
                            if (query.isEmpty()) {
                                BasicText(
                                    stringResource(R.string.prompt_hint_apps),
                                    style = fieldStyle.copy(color = Palette.muted),
                                )
                            }
                            inner()
                        }
                    },
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (items.isEmpty() && query.isNotBlank()) {
                    val raw = query.trim()
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(Palette.surface)
                                .border(1.dp, Palette.accent)
                                .clickable {
                                    runtime.launchApp(raw, targetDisplayId)
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                "> $raw",
                                style = Mono.copy(color = Palette.accent, fontSize = TextSize.Item),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    itemsIndexed(items, key = { _, it -> it.key }) { index, item ->
                        val selected = index == selectedIndex
                        val icon = spotlightIcon(item, runtime)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(if (selected) Palette.surface else Color.Transparent)
                                .clickable { launchItem(item) }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .height(20.dp)
                                    .background(if (selected) Palette.accent else Color.Transparent),
                            )
                            if (icon != null) {
                                Image(
                                    bitmap = icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                )
                            } else {
                                Spacer(Modifier.size(24.dp))
                            }
                            BasicText(
                                item.label,
                                style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Item),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            BasicText(
                                item.detail,
                                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 200.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

object SpotlightOverlay {
    @Volatile
    var isShowing = false
        private set

    private var windowManager: WindowManager? = null
    private var rootView: View? = null
    private var owner: OverlayOwner? = null
    private var selectedIndex by mutableIntStateOf(0)
    private var itemCount = 0
    private var launchCurrentAction: () -> Unit = {}

    fun show(
        context: Context,
        runtime: Runtime,
        targetDisplayId: Int,
    ): Boolean {
        if (isShowing) {
            dismiss()
            return true
        }
        if (!Settings.canDrawOverlays(context)) return false
        val dm = context.getSystemService(DisplayManager::class.java)
        val display = dm?.getDisplay(targetDisplayId)
        val baseCtx = if (display != null) context.createDisplayContext(display) else context
        val winCtx =
            if (Build.VERSION.SDK_INT >= 30) {
                baseCtx.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            } else {
                baseCtx
            }
        val wm = winCtx.getSystemService(WindowManager::class.java) ?: return false
        selectedIndex = 0
        itemCount = 0
        launchCurrentAction = {}
        val newOwner = OverlayOwner()
        val uiCtx = ContextThemeWrapper(winCtx, R.style.Theme_Omalauncher_Dialog).also(AppLanguage::applyTo)
        val container =
            object : FrameLayout(uiCtx) {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    if (
                        handleSpotlightKeyEvent(
                            event = event,
                            itemCount = itemCount,
                            selectedIndex = selectedIndex,
                            onSelect = { selectedIndex = it },
                            onLaunch = { launchCurrentAction() },
                            onDismiss = ::dismiss,
                        )
                    ) {
                        return true
                    }
                    return super.dispatchKeyEvent(event)
                }
            }.apply {
                isFocusable = true
                isFocusableInTouchMode = true
                setViewTreeLifecycleOwner(newOwner)
                setViewTreeSavedStateRegistryOwner(newOwner)
            }
        val composeView =
            ComposeView(uiCtx).apply {
                setViewTreeLifecycleOwner(newOwner)
                setViewTreeSavedStateRegistryOwner(newOwner)
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent {
                    LeftToRight {
                        SpotlightPanel(
                            runtime = runtime,
                            targetDisplayId = targetDisplayId,
                            selectedIndex = selectedIndex,
                            onSelectedIndexChange = { selectedIndex = it },
                            onItemCountChange = { itemCount = it },
                            onRegisterLaunchCurrent = { launchCurrentAction = it },
                            onDismiss = ::dismiss,
                        )
                    }
                }
            }
        container.addView(composeView, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        val lp =
            WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            }
        val added = runCatching { wm.addView(container, lp) }.isSuccess
        if (!added) {
            runCatching { newOwner.destroy() }
            return false
        }
        windowManager = wm
        rootView = container
        owner = newOwner
        isShowing = true
        container.requestFocus()
        return true
    }

    fun dismiss() {
        val view = rootView
        val wm = windowManager
        val curOwner = owner
        rootView = null
        windowManager = null
        owner = null
        isShowing = false
        if (view != null && wm != null) runCatching { wm.removeViewImmediate(view) }
        runCatching { curOwner?.destroy() }
    }

    private class OverlayOwner :
        LifecycleOwner,
        SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry get() = saved.savedStateRegistry

        init {
            saved.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }
}

class HybridLauncherActivity : ComponentActivity() {
    private val runtime get() = (application as App).runtime
    private var selectedIndex by mutableIntStateOf(0)
    private var itemCount = 0
    private var launchCurrentAction: () -> Unit = {}

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        AppLanguage.applyTo(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (application !is App) {
            finish()
            return
        }
        val targetDisplayId = resolveTargetDisplayId(intent)
        if (Settings.canDrawOverlays(this) && SpotlightOverlay.show(applicationContext, runtime, targetDisplayId)) {
            finish()
            return
        }
        applySystemBars(this, Palette.isLight)
        setContent {
            SystemBarsEffect(this)
            LeftToRight {
                SpotlightPanel(
                    runtime = runtime,
                    targetDisplayId = targetDisplayId,
                    selectedIndex = selectedIndex,
                    onSelectedIndexChange = { selectedIndex = it },
                    onItemCountChange = { itemCount = it },
                    onRegisterLaunchCurrent = { launchCurrentAction = it },
                    onDismiss = ::finish,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        finish()
    }

    override fun onResume() {
        super.onResume()
        isForeground = true
    }

    override fun onPause() {
        isForeground = false
        super.onPause()
    }

    private fun currentDisplayId(): Int =
        (if (Build.VERSION.SDK_INT >= 30) display else window.decorView.display)?.displayId ?: Display.DEFAULT_DISPLAY

    private fun resolveTargetDisplayId(launchIntent: Intent?): Int {
        val extra = launchIntent?.getIntExtra(EXTRA_DISPLAY_ID, Display.DEFAULT_DISPLAY) ?: Display.DEFAULT_DISPLAY
        if (extra != Display.DEFAULT_DISPLAY) return extra
        val current = currentDisplayId()
        if (current != Display.DEFAULT_DISPLAY) return current
        return runtime.desktop.preferredExternalDisplayId()
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (
            handleSpotlightKeyEvent(
                event = event,
                itemCount = itemCount,
                selectedIndex = selectedIndex,
                onSelect = { selectedIndex = it },
                onLaunch = { launchCurrentAction() },
                onDismiss = ::finish,
            )
        ) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        const val ACTION = "dev.omalauncher.action.HYBRID_LAUNCHER"
        const val EXTRA_DISPLAY_ID = "display_id"

        @Volatile
        var isForeground = false
            private set
    }
}
