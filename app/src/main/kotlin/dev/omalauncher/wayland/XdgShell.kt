package dev.omalauncher.wayland

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class Geometry(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
)

class XdgWmBase(
    client: Client,
    id: Int,
    version: Int,
) : Resource(client, id, version) {
    override val iface = "xdg_wm_base"

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        when (opcode) {
            0 -> destroy()
            1 -> client.register(XdgPositioner(client, args.newId(), version))
            2 -> {
                val newId = args.newId()
                val surface = client.get<Surface>(args.obj()) ?: return
                client.register(XdgSurface(client, newId, version, surface))
            }
            3 -> Unit // pong
        }
    }
}

class XdgPositioner(
    client: Client,
    id: Int,
    version: Int,
) : Resource(client, id, version) {
    override val iface = "xdg_positioner"

    var width = 1
    var height = 1
    var anchorRect = Geometry(0, 0, 1, 1)
    var anchor = 0
    var gravity = 0
    var offsetX = 0
    var offsetY = 0
    var constraintAdjustment = 0

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        when (opcode) {
            0 -> destroy()
            1 -> {
                width = args.int()
                height = args.int()
            }
            2 -> anchorRect = Geometry(args.int(), args.int(), args.int(), args.int())
            3 -> anchor = args.uint()
            4 -> gravity = args.uint()
            5 -> constraintAdjustment = args.uint() // constraint adjustment
            6 -> {
                offsetX = args.int()
                offsetY = args.int()
            }
        }
    }

    fun position(): Geometry = computePopupGeometry(anchorRect, anchor, gravity, width, height, offsetX, offsetY)

    fun constrainedPosition(
        boundsWidth: Int,
        boundsHeight: Int,
        parentX: Int = 0,
        parentY: Int = 0,
    ): Geometry =
        constrainPopupGeometry(
            anchorRect = anchorRect,
            anchor = anchor,
            gravity = gravity,
            width = width,
            height = height,
            offsetX = offsetX,
            offsetY = offsetY,
            constraintAdjustment = constraintAdjustment,
            boundsWidth = boundsWidth,
            boundsHeight = boundsHeight,
            parentX = parentX,
            parentY = parentY,
        )

    companion object {
        const val SLIDE_X = 1
        const val SLIDE_Y = 2
        const val FLIP_X = 4
        const val FLIP_Y = 8
        const val RESIZE_X = 16
        const val RESIZE_Y = 32
    }
}

private fun flipPopupEdgeX(edge: Int) =
    when (edge) {
        3 -> 4
        4 -> 3
        5 -> 7
        7 -> 5
        6 -> 8
        8 -> 6
        else -> edge
    }

private fun flipPopupEdgeY(edge: Int) =
    when (edge) {
        1 -> 2
        2 -> 1
        5 -> 6
        6 -> 5
        7 -> 8
        8 -> 7
        else -> edge
    }

private fun computePopupGeometry(
    anchorRect: Geometry,
    anchor: Int,
    gravity: Int,
    width: Int,
    height: Int,
    offsetX: Int,
    offsetY: Int,
): Geometry {
    val ax =
        when (anchor) {
            3, 5, 6 -> anchorRect.x
            4, 7, 8 -> anchorRect.x + anchorRect.width
            else -> anchorRect.x + anchorRect.width / 2
        }
    val ay =
        when (anchor) {
            1, 5, 7 -> anchorRect.y
            2, 6, 8 -> anchorRect.y + anchorRect.height
            else -> anchorRect.y + anchorRect.height / 2
        }
    val x =
        when (gravity) {
            3, 5, 6 -> ax - width
            4, 7, 8 -> ax
            else -> ax - width / 2
        }
    val y =
        when (gravity) {
            1, 5, 7 -> ay - height
            2, 6, 8 -> ay
            else -> ay - height / 2
        }
    return Geometry(x + offsetX, y + offsetY, width, height)
}

internal fun constrainPopupGeometry(
    anchorRect: Geometry,
    anchor: Int,
    gravity: Int,
    width: Int,
    height: Int,
    offsetX: Int,
    offsetY: Int,
    constraintAdjustment: Int,
    boundsWidth: Int,
    boundsHeight: Int,
    parentX: Int = 0,
    parentY: Int = 0,
): Geometry {
    val base = computePopupGeometry(anchorRect, anchor, gravity, width, height, offsetX, offsetY)
    if (boundsWidth <= 0 || boundsHeight <= 0 || constraintAdjustment == 0) return base
    var x = base.x + parentX
    var y = base.y + parentY
    var w = base.width.coerceAtLeast(1)
    var h = base.height.coerceAtLeast(1)
    if ((constraintAdjustment and XdgPositioner.FLIP_X) != 0 && (x < 0 || x + w > boundsWidth)) {
        val fx =
            computePopupGeometry(
                anchorRect,
                flipPopupEdgeX(anchor),
                flipPopupEdgeX(gravity),
                width,
                height,
                -offsetX,
                offsetY,
            ).x + parentX
        if (fx >= 0 && fx + w <= boundsWidth) x = fx
    }
    if ((constraintAdjustment and XdgPositioner.FLIP_Y) != 0 && (y < 0 || y + h > boundsHeight)) {
        val fy =
            computePopupGeometry(
                anchorRect,
                flipPopupEdgeY(anchor),
                flipPopupEdgeY(gravity),
                width,
                height,
                offsetX,
                -offsetY,
            ).y + parentY
        if (fy >= 0 && fy + h <= boundsHeight) y = fy
    }
    if ((constraintAdjustment and XdgPositioner.SLIDE_X) != 0 && (x < 0 || x + w > boundsWidth)) {
        x = x.coerceIn(0, (boundsWidth - w).coerceAtLeast(0))
    }
    if ((constraintAdjustment and XdgPositioner.SLIDE_Y) != 0 && (y < 0 || y + h > boundsHeight)) {
        y = y.coerceIn(0, (boundsHeight - h).coerceAtLeast(0))
    }
    if ((constraintAdjustment and XdgPositioner.RESIZE_X) != 0) {
        if (x < 0) {
            w = (w + x).coerceAtLeast(1)
            x = 0
        }
        if (x + w > boundsWidth) w = (boundsWidth - x).coerceAtLeast(1)
    }
    if ((constraintAdjustment and XdgPositioner.RESIZE_Y) != 0) {
        if (y < 0) {
            h = (h + y).coerceAtLeast(1)
            y = 0
        }
        if (y + h > boundsHeight) h = (boundsHeight - y).coerceAtLeast(1)
    }
    return Geometry(x - parentX, y - parentY, w, h)
}

internal fun constrainPopupForParent(
    parent: XdgSurface?,
    positioner: XdgPositioner,
): Geometry {
    var cur = parent ?: return positioner.position()
    var px = 0
    var py = 0
    var hops = 0
    while (hops++ < MAX_NESTING) {
        val toplevel = cur.toplevel
        if (toplevel != null) {
            val (tw, th) = toplevel.effectiveSize()
            return positioner.constrainedPosition(tw, th, px, py)
        }
        val popup = cur.popup ?: return positioner.position()
        px += popup.position.x
        py += popup.position.y
        cur = popup.parent ?: return positioner.position()
    }
    return positioner.position()
}

class XdgSurface(
    client: Client,
    id: Int,
    version: Int,
    val surface: Surface,
) : Resource(client, id, version),
    SurfaceRole {
    override val iface = "xdg_surface"

    var toplevel: XdgToplevel? = null
    var popup: XdgPopup? = null

    var geometry: Geometry? = null
        private set
    private var pendingGeometry: Geometry? = null

    var initialCommitDone = false
    var mapped = false

    init {
        surface.role = this
    }

    val effectiveGeometry: Geometry
        get() = geometry ?: Geometry(0, 0, surface.width, surface.height)

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        when (opcode) {
            0 -> destroy()
            1 -> toplevel = client.register(XdgToplevel(client, args.newId(), version, this))
            2 -> {
                val newId = args.newId()
                val parent = client.get<XdgSurface>(args.obj())
                val positioner = client.get<XdgPositioner>(args.obj()) ?: return
                popup = client.register(XdgPopup(client, newId, version, this, parent, constrainPopupForParent(parent, positioner)))
            }
            3 -> pendingGeometry = Geometry(args.int(), args.int(), args.int(), args.int())
            4 -> Unit // ack_configure
        }
    }

    fun sendConfigure() = send(event(0).uint(client.server.nextSerial()))

    override fun onCommit() {
        pendingGeometry?.let { geometry = it }
        if (!initialCommitDone) {
            initialCommitDone = true
            toplevel?.let { client.server.windowManager.toplevelCreated(it) }
            popup?.configure()
            return
        }
        val hasContent = surface.hasContent
        if (hasContent && !mapped) {
            mapped = true
            popup?.let { client.server.popups += it }
        } else if (!hasContent && mapped) {
            mapped = false
            initialCommitDone = false
            // xdg-shell: a client unmapped by a null buffer waits for a configure before mapping again.
            toplevel?.forgetConfigure()
            toplevel?.let { client.server.windowManager.toplevelDestroyed(it) }
            popup?.let { client.server.popups -= it }
        }
    }

    override fun onDestroy() {
        if (surface.role === this) surface.role = null
    }
}

class XdgToplevel(
    client: Client,
    id: Int,
    version: Int,
    val xdg: XdgSurface,
) : Resource(client, id, version) {
    override val iface = "xdg_toplevel"

    var title by mutableStateOf("")
        private set
    var appId by mutableStateOf("")
        private set

    private var configuredWidth = -1
    private var configuredHeight = -1
    private var configuredActive = false

    @Volatile
    var renderer: WindowRenderer? = null

    @Volatile
    var displayScale = 0

    @Volatile
    var displayId = 0

    val surface get() = xdg.surface

    fun effectiveSize(): Pair<Int, Int> {
        val g = xdg.effectiveGeometry
        if (g.width > 0 && g.height > 0) return g.width to g.height
        return configuredWidth.coerceAtLeast(0) to configuredHeight.coerceAtLeast(0)
    }

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        when (opcode) {
            0 -> destroy()
            2 -> title = args.string().orEmpty()
            3 -> appId = args.string().orEmpty()
            else -> Unit // move/resize/maximize/etc.: every window fills its Android task
        }
    }

    fun configure(
        width: Int,
        height: Int,
        active: Boolean,
        force: Boolean = false,
    ) {
        if (!force && width == configuredWidth && height == configuredHeight && active == configuredActive) return
        configuredWidth = width
        configuredHeight = height
        configuredActive = active
        val states =
            buildList {
                if (active) add(4) // activated
                if (version >= 2) addAll(listOf(5, 6, 7, 8)) // tiled on all edges
                else add(1) // maximized: best "don't draw shadows" hint for v1 clients
            }
        send(event(0).int(width).int(height).ints(states.toIntArray()))
        xdg.sendConfigure()
    }

    fun forgetConfigure() {
        configuredWidth = -1
    }

    fun close() = send(event(1))

    override fun onDestroy() {
        client.server.windowManager.toplevelDestroyed(this)
        if (xdg.toplevel === this) xdg.toplevel = null
    }
}

class XdgPopup(
    client: Client,
    id: Int,
    version: Int,
    val xdg: XdgSurface,
    val parent: XdgSurface?,
    initial: Geometry,
) : Resource(client, id, version) {
    override val iface = "xdg_popup"

    var position = initial
        private set

    val surface get() = xdg.surface

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        when (opcode) {
            0 -> destroy()
            1 -> Unit // grab
            2 -> {
                val positioner = client.get<XdgPositioner>(args.obj()) ?: return
                val token = args.uint()
                position = constrainPopupForParent(parent, positioner)
                send(event(2).uint(token))
                configure()
            }
        }
    }

    fun configure() {
        val p = position
        send(event(0).int(p.x).int(p.y).int(p.width).int(p.height))
        xdg.sendConfigure()
    }

    fun dismiss() = send(event(1))

    override fun onDestroy() {
        val window = parent?.let { client.server.toplevelOf(it.surface) }
        client.server.popups -= this
        if (xdg.popup === this) xdg.popup = null
        window?.renderer?.requestFrame()
    }
}

class DecorationManager(
    client: Client,
    id: Int,
    version: Int,
) : Resource(client, id, version) {
    override val iface = "zxdg_decoration_manager_v1"

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        when (opcode) {
            0 -> destroy()
            1 -> {
                val deco = client.register(ToplevelDecoration(client, args.newId()))
                deco.sendMode()
            }
        }
    }
}

class ToplevelDecoration(
    client: Client,
    id: Int,
) : Resource(client, id, 1) {
    override val iface = "zxdg_toplevel_decoration_v1"

    fun sendMode() = send(event(0).uint(2))

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        when (opcode) {
            0 -> destroy()
            1, 2 -> sendMode()
        }
    }
}

/** KDE's server decoration protocol, the only one GTK3 (so wxWidgets too) asks for. */
class ServerDecorationManager(
    client: Client,
    id: Int,
    version: Int,
) : Resource(client, id, version) {
    override val iface = "org_kde_kwin_server_decoration_manager"

    init {
        send(event(0).uint(SERVER_MODE)) // default_mode
    }

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        if (opcode == 0) client.register(ServerDecoration(client, args.newId())).sendMode() // create; the surface doesn't matter
    }

    companion object {
        const val SERVER_MODE = 2
    }
}

class ServerDecoration(
    client: Client,
    id: Int,
) : Resource(client, id, 1) {
    override val iface = "org_kde_kwin_server_decoration"

    fun sendMode(mode: Int = ServerDecorationManager.SERVER_MODE) = send(event(0).uint(mode))

    override fun request(
        opcode: Int,
        args: Args,
    ) {
        when (opcode) {
            0 -> destroy() // release
            // request_mode: granted, as wlroots does. A header-bar window asks for client-side and, answered
            // server-side, asks again at once, forever.
            1 -> sendMode(args.uint())
        }
    }
}
