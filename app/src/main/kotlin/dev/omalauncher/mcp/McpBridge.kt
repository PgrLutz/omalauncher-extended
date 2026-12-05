package dev.omalauncher.mcp

import android.content.Context
import android.util.Log
import dev.omalauncher.BuildConfig
import dev.omalauncher.Runtime
import dev.omalauncher.linux.Proot
import dev.omalauncher.upgrade.Managed
import dev.omalauncher.upgrade.Policy
import dev.omalauncher.upgrade.writeAtomically
import dev.omalauncher.widgets.HomeStore
import dev.omalauncher.widgets.WidgetEngine
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.concurrent.thread

class McpBridge(
    private val context: Context,
    private val proot: Proot,
    private val runtime: Runtime,
) {
    private val server by lazy { McpServer(LauncherTools(context, runtime).all(), BuildConfig.VERSION_NAME, INSTRUCTIONS) }

    fun managed(): List<Managed> {
        val guestFifo = "${Proot.GUEST_RUNTIME_DIR}/open.fifo"
        val shimFile = File(proot.rootfs, "usr/local/bin/$COMMAND")
        val list = ArrayList<Managed>()
        list += Managed.text(shimFile, Policy.Owned, executable = true) { shim(guestFifo) }
        return list
    }

    fun registerAgents() {
        val home = proot.home
        if (!home.isDirectory) return
        for (reg in REGISTRATIONS) {
            val file = reg.file(home)
            val rootExists = reg.rootDir?.let { File(home, it).exists() } ?: file.parentFile!!.exists()
            if (!rootExists && reg.bin != "claude") continue
            runCatching {
                val before = if (file.isFile) file.readText() else null
                when (val res = reg.edit(before)) {
                    is McpConfigEdit.Result.Write -> {
                        file.parentFile?.mkdirs()
                        writeAtomically(file, res.text.toByteArray())
                    }
                    McpConfigEdit.Result.Present -> Unit
                    is McpConfigEdit.Result.Unreadable -> Log.w(TAG, "skipped ${file.name}: ${res.why}")
                }
            }.onFailure { Log.w(TAG, "cannot register MCP for ${reg.bin}", it) }
        }
    }

    fun accept(guestDir: String) {
        val dir = proot.guestFile(guestDir)?.takeIf { it.isDirectory && it.name.startsWith(DIR_PREFIX) } ?: return
        val inFifo = File(dir, "in")
        val outFifo = File(dir, "out")
        thread(name = "mcp-session", isDaemon = true) {
            try {
                FileInputStream(inFifo).use { input ->
                    FileOutputStream(outFifo).use { output ->
                        runCatching { dir.deleteRecursively() }
                        server.serve(input, output)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "mcp session ended: ${e.message}")
            } finally {
                runCatching { dir.deleteRecursively() }
            }
        }
    }

    private class Registration(
        val bin: String,
        val file: (File) -> File,
        val rootDir: String? = null,
        val edit: (String?) -> McpConfigEdit.Result,
    )

    companion object {
        private const val TAG = "mcp"
        const val COMMAND = "omalauncher-mcp"
        const val PREFIX = "$COMMAND:"
        private const val DIR_PREFIX = "mcp."

        internal fun shim(
            guestFifo: String,
            runtimeDir: String = Proot.GUEST_RUNTIME_DIR,
        ): String =
            """
            #!/bin/bash
            set -u
            if [ -t 0 ] || [ "${'$'}{1:-}" = -h ] || [ "${'$'}{1:-}" = --help ]; then
              echo "usage: $COMMAND (Model Context Protocol server on stdin and stdout)" >&2
              exit 2
            fi
            dir=${'$'}(mktemp -d $runtimeDir/${DIR_PREFIX}XXXXXX) || exit 1
            chmod 777 "${'$'}dir" 2>/dev/null || true
            trap 'rm -rf "${'$'}dir"' EXIT
            trap 'exit 143' INT TERM HUP
            mkfifo -m 666 "${'$'}dir/in" "${'$'}dir/out" || exit 1
            chmod 666 "${'$'}dir/in" "${'$'}dir/out" 2>/dev/null || true
            if [ ! -p $guestFifo ] || ! timeout 2 sh -c 'printf "%s\n" "${'$'}1" > $guestFifo' sh "$PREFIX${'$'}dir"; then
              echo "$COMMAND: launcher not answering" >&2
              exit 1
            fi
            cat <&0 >"${'$'}dir/in" &
            exec cat "${'$'}dir/out"
            """.trimIndent() + "\n"

        private val NAME = McpServer.NAME

        private fun json(
            bin: String,
            path: String,
            section: String,
            entry: String,
            rootDir: String? = null,
        ) = Registration(bin, { File(it, path) }, rootDir) { McpConfigEdit.json(it, section, NAME, entry) }

        private val REGISTRATIONS =
            listOf(
                json("claude", ".claude.json", "mcpServers", """{"type": "stdio", "command": "$COMMAND", "args": []}"""),
                json("agy", ".gemini/config/mcp_config.json", "mcpServers", """{"command": "$COMMAND", "args": []}""", rootDir = ".gemini"),
                Registration("codex", { File(it, ".codex/config.toml") }) { McpConfigEdit.toml(it, NAME, "command = \"$COMMAND\"") },
                Registration(
                    "opencode",
                    { home -> File(home, ".config/opencode/opencode.json").let { f -> if (!f.exists() && File(home, ".config/opencode/opencode.jsonc").exists()) File(home, ".config/opencode/opencode.jsonc") else f } },
                ) { McpConfigEdit.json(it, "mcp", NAME, """{"type": "local", "command": ["$COMMAND"], "enabled": true}""") },
                json("copilot", ".copilot/mcp-config.json", "mcpServers", """{"type": "local", "command": "$COMMAND", "args": [], "tools": ["*"]}"""),
                json("crush", ".config/crush/crush.json", "mcp", """{"type": "stdio", "command": "$COMMAND"}"""),
                json("cursor-agent", ".cursor/mcp.json", "mcpServers", """{"command": "$COMMAND", "args": []}"""),
            )

        private val INSTRUCTIONS =
            "Tools for Omalauncher: home pages and tiles, OWL widgets and apps, Omarchy themes, style.toml, and phone apps. " +
                "Writes are validated before saving (~/${WidgetEngine.GUEST_DIR}, ~/${HomeStore.GUEST_DIR}/${HomeStore.FILE}, style/style.toml)."
    }
}
