package dev.omalauncher.ui.home

import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import dev.omalauncher.R
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.omalauncher.widgets.Folder
import dev.omalauncher.widgets.HomeItem
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt
import dev.omalauncher.ui.LauncherStyle
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.frame
import dev.omalauncher.ui.holdsKeys

@Composable
fun FolderTile(
    folder: Folder,
    icons: List<ImageBitmap?>,
    labels: List<String>,
    focused: Boolean,
    modifier: Modifier,
    onTap: () -> Unit,
    dot: Boolean = false,
) {
    val spoken = folder.name?.let { stringResource(R.string.home_folder_named, it) } ?: stringResource(R.string.home_folder)
    BoxWithConstraints(
        modifier
            .tileFrame(focused)
            .clearAndSetSemantics { contentDescription = spoken }
            .pointerInput(folder.key) { detectTapGestures(onTap = { onTap() }) }
            .padding(4.dp),
    ) {
        val showLabel = showsLabel()
        val badge = tileIconSize(showLabel, full = true)
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            val mini = badge * 0.47f
            Column(Modifier.notificationDot(dot), verticalArrangement = Arrangement.spacedBy(badge * 0.06f)) {
                for (row in 0 until 2) {
                    Row(horizontalArrangement = Arrangement.spacedBy(badge * 0.06f)) {
                        for (col in 0 until 2) {
                            val i = row * 2 + col
                            Box(Modifier.size(mini), contentAlignment = Alignment.Center) {
                                labels.getOrNull(i)?.let { AppGlyph(it, icons.getOrNull(i), mini) }
                            }
                        }
                    }
                }
            }
            if (showLabel) TileLabel(folder.name.orEmpty())
        }
    }
}

@Composable
private fun AppGlyph(
    label: String,
    icon: ImageBitmap?,
    size: Dp,
) {
    if (icon != null) {
        Image(icon, label, Modifier.size(size), colorFilter = if (LauncherStyle.monochromeIcons) ColorFilter.tint(Palette.accent) else null)
    } else {
        BasicText(initials(label), style = Mono.copy(color = Palette.accent, fontSize = (size.value * 0.45f).sp))
    }
}

internal class FolderGeometry(
    width: Int,
    height: Int,
    cellW: Float,
    cellH: Float,
    gap: Int,
    count: Int,
    density: Density,
    safe: GridPad = GridPad(0, 0, 0, 0),
) {
    val cols = ceil(sqrt(count.toFloat())).toInt().coerceIn(2, 4)
    private val rows = ((count + cols - 1) / cols).coerceAtLeast(1)
    private val pad = with(density) { 16.dp.roundToPx() }
    private val margin = with(density) { 12.dp.roundToPx() }
    private val head = with(density) { 40.dp.roundToPx() }
    val safeTop = safe.top
    val safeBottom = height - safe.bottom
    private val areaLeft = safe.left + margin
    private val areaTop = safe.top + margin
    private val areaRight = (width - safe.right - margin).coerceAtLeast(areaLeft + 1)
    private val areaBottom = (height - safe.bottom - margin).coerceAtLeast(areaTop + 1)
    private val availW = (areaRight - areaLeft).coerceAtLeast(1)
    private val availH = (areaBottom - areaTop).coerceAtLeast(1)
    private val scale =
        minOf(
            1f,
            (availW - 2 * pad).coerceAtLeast(1) / (cols * cellW),
        )
    private val w = cellW * scale
    private val h = cellH * scale
    private val gap = gap

    val contentHeight: Int = (rows * h).roundToInt()

    val panel: IntRect =
        run {
            val pw = (cols * w).roundToInt() + 2 * pad
            val ph = minOf(contentHeight + 2 * pad + head, availH).coerceAtLeast(minOf(head + 2 * pad, availH))
            val left = areaLeft + (availW - pw) / 2
            val top = areaTop + (availH - ph) / 2
            IntRect(left, top, left + pw, top + ph)
        }

    val header: IntRect get() = IntRect(panel.left, panel.top, panel.right, panel.top + pad + head)

    val body: IntRect get() = IntRect(panel.left + pad, panel.top + pad + head, panel.right - pad, (panel.bottom - pad).coerceAtLeast(panel.top + pad + head))

    val scrollable: Boolean get() = contentHeight > body.height

    fun appInBody(i: Int): IntRect {
        val left = (i % cols) * w
        val top = (i / cols) * h
        return IntRect((left + gap / 2f).roundToInt(), (top + gap / 2f).roundToInt(), (left + w - gap / 2f).roundToInt(), (top + h - gap / 2f).roundToInt())
    }

    fun app(
        i: Int,
        scroll: Int = 0,
    ): IntRect {
        val r = appInBody(i)
        return IntRect(body.left + r.left, body.top + r.top - scroll, body.left + r.right, body.top + r.bottom - scroll)
    }
}

@Composable
internal fun FolderPanel(
    folder: Folder,
    geometry: FolderGeometry,
    render: @Composable (HomeItem, Modifier, Boolean) -> Unit,
    scrollState: ScrollState,
    carried: String? = null,
    selected: String? = null,
    actions: @Composable (HomeItem) -> Unit = {},
    onBar: (IntRect?) -> Unit = {},
    naming: Boolean = false,
    onName: (String) -> Unit = {},
    onNamed: () -> Unit = {},
) {
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize().zIndex(4f).background(Palette.overlay.copy(alpha = 0.6f)).holdsKeys()) {
        val p = geometry.panel
        Box(
            Modifier
                .offset { IntOffset(p.left, p.top) }
                .size(with(density) { p.width.toDp() }, with(density) { p.height.toDp() })
                .frame(2.dp, Palette.accent, Palette.background, radius = 20.dp),
        )
        val hd = geometry.header
        Box(
            Modifier
                .offset { IntOffset(hd.left, hd.top) }
                .size(with(density) { hd.width.toDp() }, with(density) { hd.height.toDp() })
                .padding(start = 16.dp, end = 16.dp, top = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            val style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Item, textAlign = TextAlign.Center)
            if (naming) {
                var text by remember(folder.key) { mutableStateOf(folder.name.orEmpty().let { TextFieldValue(it, TextRange(it.length)) }) }
                val focus = remember { FocusRequester() }
                var focused by remember { mutableStateOf(false) }
                val focusManager = LocalFocusManager.current
                LaunchedEffect(Unit) { focus.requestFocus() }
                DisposableEffect(Unit) { onDispose(onNamed) }
                BasicTextField(
                    value = text,
                    onValueChange = {
                        if (it.text != text.text) onName(it.text)
                        text = it
                    },
                    singleLine = true,
                    textStyle = style,
                    cursorBrush = SolidColor(Palette.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusRequester(focus)
                            .onFocusChanged {
                                if (focused && !it.isFocused) onNamed()
                                focused = it.isFocused
                            },
                )
            } else {
                BasicText(
                    folder.name ?: stringResource(R.string.home_folder_tap_to_name),
                    style = if (folder.name == null) style.copy(color = Palette.muted) else style,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val b = geometry.body
        Box(
            Modifier
                .offset { IntOffset(b.left, b.top) }
                .size(with(density) { b.width.toDp() }, with(density) { b.height.toDp() })
                .clipToBounds()
                .verticalScroll(scrollState, enabled = geometry.scrollable),
        ) {
            Box(Modifier.fillMaxWidth().height(with(density) { geometry.contentHeight.toDp() })) {
                folder.apps.forEachIndexed { i, app ->
                    if (app.key == carried) return@forEachIndexed
                    val r = geometry.appInBody(i)
                    key(app.key) {
                        val at = animateIntOffsetAsState(IntOffset(r.left, r.top))
                        render(
                            app,
                            Modifier
                                .offset { at.value }
                                .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() }),
                            app.key == selected,
                        )
                    }
                }
            }
        }
        if (geometry.scrollable && b.height > 0) {
            val maxScroll = (geometry.contentHeight - b.height).coerceAtLeast(1)
            val thumbH = (b.height * (b.height.toFloat() / geometry.contentHeight)).roundToInt().coerceAtLeast(with(density) { 24.dp.roundToPx() }).coerceAtMost(b.height)
            Box(
                Modifier
                    .offset {
                        val f = (scrollState.value.toFloat() / maxScroll).coerceIn(0f, 1f)
                        IntOffset(p.right - 7.dp.roundToPx(), b.top + ((b.height - thumbH) * f).roundToInt())
                    }
                    .size(3.dp, with(density) { thumbH.toDp() })
                    .background(Palette.accent.copy(alpha = 0.45f), RoundedCornerShape(2.dp)),
            )
        }
        val sel = folder.apps.indexOfFirst { it.key == selected }
        if (sel >= 0) {
            val r = geometry.app(sel, scrollState.value)
            val barGap = with(density) { 8.dp.roundToPx() }
            fun at(size: IntSize): IntOffset {
                val x = r.left.coerceAtMost(p.right - size.width).coerceAtLeast(p.left.coerceAtLeast(0))
                val y =
                    when {
                        p.top - size.height - barGap >= geometry.safeTop -> p.top - size.height - barGap
                        p.bottom + barGap + size.height <= geometry.safeBottom -> p.bottom + barGap
                        r.top - size.height - barGap >= p.top -> r.top - size.height - barGap
                        else -> (r.bottom + barGap).coerceAtMost(p.bottom - size.height).coerceAtLeast(p.top)
                    }
                return IntOffset(x, y)
            }
            DisposableEffect(Unit) { onDispose { onBar(null) } }
            Box(
                Modifier
                    .zIndex(1f)
                    .layout { measurable, constraints ->
                        val bar = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        layout(bar.width, bar.height) { bar.place(at(IntSize(bar.width, bar.height))) }
                    }
                    .onSizeChanged { onBar(IntRect(at(it), it)) },
            ) { actions(folder.apps[sel]) }
        }
    }
}
