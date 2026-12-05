package dev.omalauncher.linux

import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.DesktopActivity
import dev.omalauncher.R
import dev.omalauncher.theme.Style
import dev.omalauncher.theme.StyleStore
import dev.omalauncher.ui.WindowManager
import dev.omalauncher.upgrade.Managed
import dev.omalauncher.upgrade.Policy
import dev.omalauncher.wayland.XdgToplevel
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.concurrent.thread

data class ExternalDisplay(
    val id: Int,
    val name: String,
    val width: Int,
    val height: Int,
    val refreshRate: Float,
)

class DesktopManager(
    private val context: Context,
    private val proot: Proot,
    private val pacman: Pacman,
    private val style: StyleStore,
    private val wm: WindowManager,
    private val isLinuxRunning: () -> Boolean,
    private val ensureThemeRendered: () -> Unit,
    private val scope: CoroutineScope,
) {
    private val main = Handler(Looper.getMainLooper())
    private val displayManager = context.getSystemService(DisplayManager::class.java)
    private var watching = false
    private var expectedSize = 1920 to 1080
    private var generation = 0

    var externalDisplays by mutableStateOf<List<ExternalDisplay>>(emptyList())
        private set

    var installed by mutableStateOf(false)
        private set

    var installState by mutableStateOf<JobState>(JobState.Idle)
        private set

    var running by mutableStateOf(false)
        private set

    var starting by mutableStateOf(false)
        private set

    var window by mutableStateOf<XdgToplevel?>(null)
        private set

    var activeDisplayId by mutableIntStateOf(Display.DEFAULT_DISPLAY)
        private set

    var activeScale by mutableIntStateOf(1)
        private set

    var lastError by mutableStateOf<String?>(null)
        private set

    var onCloseActivity: (() -> Unit)? = null

    private val listener =
        object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                val previous = externalDisplays.map { it.id }.toSet()
                refreshDisplays()
                val added = externalDisplays.firstOrNull { it.id == displayId && it.id !in previous } ?: return
                Log.i(TAG, "external display connected: ${added.name} (${added.width}x${added.height})")
                if (isLinuxRunning() && installed && style.style[Style.DESKTOP_AUTO_START] && !running) {
                    start(added.id)
                }
            }

            override fun onDisplayRemoved(displayId: Int) {
                refreshDisplays()
                if (running && activeDisplayId == displayId && displayId != Display.DEFAULT_DISPLAY) {
                    Log.i(TAG, "external display disconnected ($displayId), stopping desktop")
                    stop()
                }
            }

            override fun onDisplayChanged(displayId: Int) {
                refreshDisplays()
            }
        }

    fun startWatching() {
        if (watching) return
        watching = true
        refreshDisplays()
        recheckInstalled()
        displayManager.registerDisplayListener(listener, main)
    }

    fun refreshDisplays() {
        val displays =
            runCatching {
                displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
                    .filter { it.displayId != Display.DEFAULT_DISPLAY && it.state != Display.STATE_OFF }
                    .map { d ->
                        val mode = d.mode
                        ExternalDisplay(
                            id = d.displayId,
                            name = d.name.orEmpty().ifBlank { "HDMI" },
                            width = mode.physicalWidth,
                            height = mode.physicalHeight,
                            refreshRate = mode.refreshRate,
                        )
                    }
            }.getOrDefault(emptyList())
        externalDisplays = displays
    }

    fun recheckInstalled(): Boolean {
        val ok = File(proot.rootfs, "usr/bin/sway").isFile
        installed = ok
        return ok
    }

    fun scaleFor(
        widthPx: Int,
        heightPx: Int,
    ): Int = computeScale(style.style[Style.DESKTOP_SCALE], widthPx, heightPx)

    fun start(displayId: Int? = null): Boolean {
        if (!isLinuxRunning()) {
            lastError = context.getString(R.string.linux_desktop_needs_linux)
            return false
        }
        if (!recheckInstalled()) {
            lastError = context.getString(R.string.linux_desktop_not_installed)
            return false
        }
        refreshDisplays()
        val chosen =
            when {
                displayId != null && displayId != Display.DEFAULT_DISPLAY ->
                    externalDisplays.firstOrNull { it.id == displayId }
                displayId == null -> externalDisplays.firstOrNull()
                else -> null
            }
        val targetId = chosen?.id ?: Display.DEFAULT_DISPLAY
        val targetW = chosen?.width ?: context.resources.displayMetrics.widthPixels.coerceAtLeast(1280)
        val targetH = chosen?.height ?: context.resources.displayMetrics.heightPixels.coerceAtLeast(720)
        val scale = scaleFor(targetW, targetH)
        if (running && window != null) {
            activeDisplayId = targetId
            activeScale = scale
            launchActivity(targetId)
            return true
        }
        val myGen = ++generation
        activeDisplayId = targetId
        activeScale = scale
        expectedSize = targetW to targetH
        starting = true
        running = true
        lastError = null
        launchActivity(targetId)
        thread(name = "omarchy-desktop", isDaemon = true) {
            runCatching { ensureThemeRendered() }
            val tail = ArrayDeque<String>()
            val code =
                runCatching {
                    proot.run("exec /usr/local/bin/omarchy-desktop", keepChildren = true) { line ->
                        if (tail.size >= 8) tail.removeFirst()
                        tail.addLast(line)
                    }
                }.getOrElse { e ->
                    Log.w(TAG, "omarchy-desktop failed", e)
                    tail.addLast(e.message ?: e.javaClass.simpleName)
                    -1
                }
            main.post {
                if (myGen != generation) return@post
                if (code != 0 && window == null) {
                    lastError = tail.lastOrNull()?.take(160) ?: "sway exited ($code)"
                }
                window = null
                starting = false
                running = false
                onCloseActivity?.invoke()
            }
        }
        return true
    }

    fun stop() {
        generation++
        val w = window
        window = null
        starting = false
        running = false
        if (w != null) wm.close(w)
        onCloseActivity?.invoke()
        if (isLinuxRunning()) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    proot.run("for s in /run/user/0/sway-ipc.*.sock; do [ -S \"\$s\" ] && swaymsg -s \"\$s\" exit 2>/dev/null; done; pkill -x sway 2>/dev/null; pkill -x awww-daemon 2>/dev/null; true")
                }
            }
        }
    }

    fun installPackages() {
        if (installState is JobState.Working || !isLinuxRunning()) return
        scope.launch {
            val (ok, _) =
                proot.trackedJob(
                    R.string.linux_job_installing,
                    pacmanInstall(PACKAGES),
                    pacman.lock,
                ) { installState = it }
            withContext(Dispatchers.IO) { recheckInstalled() }
            if (ok) {
                lastError = null
                installState = JobState.Idle
            }
        }
    }

    @MainThread
    fun claim(toplevel: XdgToplevel): Boolean {
        if (!starting && !running) return false
        if (window != null) return false
        if (toplevel.appId != "wlroots" && !toplevel.title.startsWith("wlroots")) return false
        window = toplevel
        starting = false
        val (w, h) = expectedSize
        wm.applyAppLayout(toplevel, w, h, activeScale)
        wm.focus(toplevel)
        return true
    }

    @MainThread
    fun release(toplevel: XdgToplevel) {
        if (window !== toplevel) return
        window = null
        starting = false
        running = false
        onCloseActivity?.invoke()
    }

    fun applySurfaceSize(
        widthPx: Int,
        heightPx: Int,
        displayId: Int,
    ) {
        if (widthPx <= 0 || heightPx <= 0) return
        if (displayId != Display.DEFAULT_DISPLAY || activeDisplayId == Display.DEFAULT_DISPLAY) {
            activeDisplayId = displayId
        }
        val scale = scaleFor(widthPx, heightPx)
        activeScale = scale
        expectedSize = widthPx to heightPx
        window?.let { wm.applyAppLayout(it, widthPx, heightPx, scale) }
    }

    fun launchActivity(targetDisplayId: Int) {
        val intent =
            Intent(context, DesktopActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        if (targetDisplayId != Display.DEFAULT_DISPLAY) {
            val am = context.getSystemService(ActivityManager::class.java)
            val allowed = runCatching { am.isActivityStartAllowedOnDisplay(context, targetDisplayId, intent) }.getOrDefault(false)
            if (allowed) {
                val options = ActivityOptions.makeBasic().setLaunchDisplayId(targetDisplayId)
                val ok = runCatching { context.startActivity(intent, options.toBundle()) }.isSuccess
                if (ok) return
            }
        }
        runCatching { context.startActivity(intent) }
    }

    fun statusJson(): Value {
        refreshDisplays()
        recheckInstalled()
        return Obj(
            mapOf(
                "installed" to bool(installed),
                "running" to bool(running),
                "starting" to bool(starting),
                "activeDisplayId" to Num(activeDisplayId.toDouble()),
                "scale" to Num(activeScale.toDouble()),
                "autoStart" to bool(style.style[Style.DESKTOP_AUTO_START]),
                "displays" to
                    Lst(
                        externalDisplays.map { d ->
                            Obj(
                                mapOf(
                                    "id" to Num(d.id.toDouble()),
                                    "name" to Str(d.name),
                                    "width" to Num(d.width.toDouble()),
                                    "height" to Num(d.height.toDouble()),
                                    "refreshRate" to Num(d.refreshRate.toDouble()),
                                ),
                            )
                        },
                    ),
            ),
        )
    }

    fun managed(): List<Managed> =
        listOf(
            Managed.text(File(proot.rootfs, "usr/local/bin/omarchy-desktop"), Policy.Owned, executable = true) { LAUNCHER_SCRIPT },
            Managed.text(File(proot.home, ".config/omarchy-desktop/sway.conf"), Policy.Seeded) { SWAY_CONF },
            Managed.text(File(proot.home, ".config/omarchy-desktop/waybar.jsonc"), Policy.Seeded) { WAYBAR_CONFIG },
        )

    companion object {
        private const val TAG = "desktop"

        val PACKAGES =
            listOf(
                "sway",
                "waybar",
                "fuzzel",
                "mako",
                "awww",
                "wl-clipboard",
                "xorg-xwayland",
                "ttf-jetbrains-mono-nerd",
            )

        fun computeScale(
            configured: Int,
            widthPx: Int,
            heightPx: Int,
        ): Int {
            if (configured in 1..3) return configured
            return if (maxOf(widthPx, heightPx) >= 2880) 2 else 1
        }

        private val LAUNCHER_SCRIPT =
            """
            #!/bin/sh
            set -u
            export XDG_RUNTIME_DIR="${'$'}{XDG_RUNTIME_DIR:-/run/user/0}"
            export WAYLAND_DISPLAY="${'$'}{OMALAUNCHER_WAYLAND:-wayland-0}"
            export WLR_BACKENDS=wayland
            export WLR_RENDERER=pixman
            export WLR_NO_HARDWARE_CURSORS=1
            export XDG_CURRENT_DESKTOP=sway
            export XDG_SESSION_TYPE=wayland
            export GDK_BACKEND=wayland
            export QT_QPA_PLATFORM=wayland
            export MOZ_ENABLE_WAYLAND=1
            export SDL_VIDEODRIVER=wayland
            if ! command -v sway >/dev/null 2>&1; then
              echo "sway is not installed; install it in Settings > Linux > Omarchy Desktop" >&2
              exit 1
            fi
            exec sway -c "${'$'}HOME/.config/omarchy-desktop/sway.conf" "${'$'}@"
            """.trimIndent() + "\n"

        private val SWAY_CONF =
            """
            set ${'$'}mod Mod4
            set ${'$'}alt Mod1
            set ${'$'}term foot
            set ${'$'}menu fuzzel --config /root/.local/state/omarchy/current/theme/fuzzel.ini
            set ${'$'}browser sh -c 'if command -v chromium >/dev/null 2>&1; then exec chromium --no-sandbox --ozone-platform=wayland; elif command -v firefox >/dev/null 2>&1; then exec firefox; else exec xdg-open https://; fi'

            font pango:JetBrainsMono Nerd Font 10
            xwayland enable

            gaps inner 6
            gaps outer 6
            default_border pixel 2
            default_floating_border pixel 2
            smart_borders on
            floating_modifier ${'$'}mod normal

            include /root/.local/state/omarchy/current/theme/sway.colors

            exec_always sh -c 'bg=/root/.local/state/omarchy/current/background; if [ -f "${'$'}bg" ] && command -v awww-daemon >/dev/null 2>&1; then mkdir -p /root/.cache/awww; pgrep -x awww-daemon >/dev/null || awww-daemon >/dev/null 2>&1 & sleep 0.3; awww img "${'$'}bg" --transition-type fade --transition-duration 0.4 >/dev/null 2>&1; fi'
            exec_always sh -c 'pkill -x waybar 2>/dev/null; sleep 0.1; waybar -c /root/.config/omarchy-desktop/waybar.jsonc -s /root/.local/state/omarchy/current/theme/waybar.css &'
            exec_always sh -c 'pkill -x mako 2>/dev/null; mako -c /root/.local/state/omarchy/current/theme/mako.ini &'

            bindsym ${'$'}mod+Return exec ${'$'}term
            bindsym ${'$'}alt+Return exec ${'$'}term
            bindsym ${'$'}mod+space exec ${'$'}menu
            bindsym ${'$'}alt+space exec ${'$'}menu
            bindsym ${'$'}mod+d exec ${'$'}menu
            bindsym ${'$'}mod+w kill
            bindsym ${'$'}mod+q kill
            bindsym ${'$'}mod+b exec ${'$'}browser
            bindsym ${'$'}mod+t exec ${'$'}term -e btop
            bindsym ${'$'}mod+f fullscreen toggle
            bindsym ${'$'}mod+v floating toggle
            bindsym ${'$'}mod+s layout toggle split
            bindsym ${'$'}mod+Shift+r reload
            bindsym ${'$'}mod+Shift+e exit

            bindsym ${'$'}mod+h focus left
            bindsym ${'$'}mod+j focus down
            bindsym ${'$'}mod+k focus up
            bindsym ${'$'}mod+l focus right
            bindsym ${'$'}mod+Left focus left
            bindsym ${'$'}mod+Down focus down
            bindsym ${'$'}mod+Up focus up
            bindsym ${'$'}mod+Right focus right

            bindsym ${'$'}mod+Shift+h move left
            bindsym ${'$'}mod+Shift+j move down
            bindsym ${'$'}mod+Shift+k move up
            bindsym ${'$'}mod+Shift+l move right
            bindsym ${'$'}mod+Shift+Left move left
            bindsym ${'$'}mod+Shift+Down move down
            bindsym ${'$'}mod+Shift+Up move up
            bindsym ${'$'}mod+Shift+Right move right

            bindsym ${'$'}mod+1 workspace number 1
            bindsym ${'$'}mod+2 workspace number 2
            bindsym ${'$'}mod+3 workspace number 3
            bindsym ${'$'}mod+4 workspace number 4
            bindsym ${'$'}mod+5 workspace number 5
            bindsym ${'$'}mod+6 workspace number 6
            bindsym ${'$'}mod+7 workspace number 7
            bindsym ${'$'}mod+8 workspace number 8
            bindsym ${'$'}mod+9 workspace number 9

            bindsym ${'$'}mod+Shift+1 move container to workspace number 1
            bindsym ${'$'}mod+Shift+2 move container to workspace number 2
            bindsym ${'$'}mod+Shift+3 move container to workspace number 3
            bindsym ${'$'}mod+Shift+4 move container to workspace number 4
            bindsym ${'$'}mod+Shift+5 move container to workspace number 5
            bindsym ${'$'}mod+Shift+6 move container to workspace number 6
            bindsym ${'$'}mod+Shift+7 move container to workspace number 7
            bindsym ${'$'}mod+Shift+8 move container to workspace number 8
            bindsym ${'$'}mod+Shift+9 move container to workspace number 9

            mode "resize" {
                bindsym h resize shrink width 24px
                bindsym j resize grow height 24px
                bindsym k resize shrink height 24px
                bindsym l resize grow width 24px
                bindsym Left resize shrink width 24px
                bindsym Down resize grow height 24px
                bindsym Up resize shrink height 24px
                bindsym Right resize grow width 24px
                bindsym Return mode "default"
                bindsym Escape mode "default"
            }
            bindsym ${'$'}mod+r mode "resize"
            """.trimIndent() + "\n"

        private val WAYBAR_CONFIG =
            """
            {
              "layer": "top",
              "position": "top",
              "height": 28,
              "spacing": 8,
              "modules-left": ["custom/omarchy", "sway/workspaces", "sway/mode"],
              "modules-center": ["clock"],
              "modules-right": ["cpu", "memory", "battery", "custom/exit"],
              "custom/omarchy": {
                "format": "󰣇",
                "tooltip": false,
                "on-click": "fuzzel --config /root/.local/state/omarchy/current/theme/fuzzel.ini"
              },
              "sway/workspaces": {
                "disable-scroll": false,
                "all-outputs": true,
                "format": "{name}"
              },
              "sway/mode": {
                "format": "[{}]"
              },
              "clock": {
                "format": "{:%a %b %d  %H:%M}",
                "tooltip": false
              },
              "cpu": {
                "interval": 3,
                "format": "CPU {usage}%",
                "on-click": "foot -e btop"
              },
              "memory": {
                "interval": 5,
                "format": "MEM {percentage}%"
              },
              "battery": {
                "bat": "battery",
                "interval": 15,
                "format": "{capacity}% {icon}",
                "format-charging": "{capacity}% 󰂄",
                "format-icons": ["󰁺", "󰁼", "󰁾", "󰂀", "󰁹"]
              },
              "custom/exit": {
                "format": "⏻",
                "tooltip": false,
                "on-click": "swaymsg exit"
              }
            }
            """.trimIndent() + "\n"
    }
}
