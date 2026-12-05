package dev.omalauncher.tiles

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.content.res.Resources
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.StringRes
import dev.omalauncher.App
import dev.omalauncher.MainActivity
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.SettingsActivity
import dev.omalauncher.linux.LinuxState
import dev.omalauncher.ui.settings.SettingsPage

abstract class BaseQuickTile : TileService() {
    protected val runtime: Runtime? get() = (application as? App)?.runtime

    override fun getResources(): Resources = application?.resources ?: super.getResources()

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    protected fun refresh() {
        val tile = qsTile ?: return
        val rt = runtime ?: return
        draw(tile, rt)
        tile.updateTile()
    }

    protected abstract fun draw(
        tile: Tile,
        runtime: Runtime,
    )

    protected fun Tile.applyState(
        @StringRes labelRes: Int,
        subtitleText: String?,
        tileState: Int,
    ) {
        label = getString(labelRes)
        if (Build.VERSION.SDK_INT >= 29) subtitle = subtitleText
        state = tileState
        if (Build.VERSION.SDK_INT >= 30) stateDescription = subtitleText
    }

    protected fun unlocked(action: () -> Unit) = if (isLocked) unlockAndRun(action) else action()

    /** Android 14+ requires a PendingIntent to start an activity and collapse the shade. */
    @SuppressLint("StartActivityAndCollapseDeprecated")
    protected fun openActivity(intent: Intent) =
        unlocked {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(
                    PendingIntent.getActivity(
                        this,
                        javaClass.name.hashCode(),
                        intent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
}

class LinuxTileService : BaseQuickTile() {
    override fun draw(
        tile: Tile,
        runtime: Runtime,
    ) {
        val state = runtime.bootstrap.state.value
        when {
            runtime.linuxRestarting ->
                tile.applyState(R.string.qs_linux_label, getString(R.string.qs_linux_restarting), Tile.STATE_ACTIVE)
            state == LinuxState.Installed && runtime.linuxStopped ->
                tile.applyState(R.string.qs_linux_label, getString(R.string.qs_linux_stopped), Tile.STATE_INACTIVE)
            state == LinuxState.Installed && runtime.linuxRunning ->
                tile.applyState(R.string.qs_linux_label, getString(R.string.qs_linux_running), Tile.STATE_ACTIVE)
            state == LinuxState.Installed ->
                tile.applyState(R.string.qs_linux_label, getString(R.string.qs_linux_starting), Tile.STATE_ACTIVE)
            else ->
                tile.applyState(R.string.qs_linux_label, getString(R.string.qs_linux_setup), Tile.STATE_INACTIVE)
        }
    }

    override fun onClick() {
        val rt = runtime ?: return
        unlocked {
            val installed = rt.bootstrap.state.value == LinuxState.Installed
            when {
                !installed -> openActivity(SettingsActivity.intent(this, SettingsPage.Linux, null))
                rt.linuxStopped -> {
                    rt.startLinux()
                    refresh()
                }
                rt.linuxRunning -> {
                    rt.stopLinux()
                    refresh()
                }
            }
        }
    }
}

class TerminalTileService : BaseQuickTile() {
    override fun draw(
        tile: Tile,
        runtime: Runtime,
    ) {
        val ready = runtime.bootstrap.state.value == LinuxState.Installed && runtime.linuxRunning && !runtime.linuxStopped
        tile.applyState(
            R.string.qs_terminal_label,
            if (ready) getString(R.string.qs_terminal_ready) else getString(R.string.qs_linux_stopped),
            if (ready) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE,
        )
    }

    override fun onClick() {
        val rt = runtime ?: return
        if (rt.bootstrap.state.value == LinuxState.Installed && rt.linuxRunning && !rt.linuxStopped) {
            openActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_TERMINAL, true))
        } else {
            openActivity(SettingsActivity.intent(this, SettingsPage.Linux, null))
        }
    }
}

class SearchTileService : BaseQuickTile() {
    override fun draw(
        tile: Tile,
        runtime: Runtime,
    ) {
        tile.applyState(R.string.qs_search_label, getString(R.string.qs_search_subtitle), Tile.STATE_INACTIVE)
    }

    override fun onClick() {
        openActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_SEARCH, true))
    }
}
