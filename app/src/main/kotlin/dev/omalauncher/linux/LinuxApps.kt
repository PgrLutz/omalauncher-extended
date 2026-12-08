package dev.omalauncher.linux

import java.io.File
import java.nio.file.Files

data class LinuxApp(
    val name: String,
    val exec: String,
    val terminal: Boolean,
    /** Desktop file id (foot.desktop -> "foot"); GUI apps usually use it as their Wayland app_id. */
    val id: String,
    val wmClass: String?,
    val icon: String? = null,
)

fun LinuxApp.matches(appId: String): Boolean {
    val id = appId.lowercase()
    return this.id.lowercase() == id || wmClass?.lowercase() == id || this.id.substringAfterLast('.').lowercase() == id
}

private val FIELD_CODE = Regex("%[fFuUdDnNickvm]")

/** A user entry replaces the system one with the same file name (XDG), so a NoDisplay=true file in ~/.local/share/applications hides a package's entry. */
fun loadLinuxApps(proot: Proot): List<LinuxApp> {
    val dirs =
        listOf(
            "/root/.local/share/applications" to proot.applications,
            "/usr/local/share/applications" to File(proot.rootfs, "usr/local/share/applications"),
            "/usr/share/applications" to File(proot.rootfs, "usr/share/applications"),
        )
    return dirs
        .flatMap { (guestDir, dir) ->
            dir.listFiles { f -> f.extension == "desktop" }.orEmpty().map { entry ->
                val resolved =
                    if (Files.isSymbolicLink(entry.toPath())) {
                        runCatching { proot.guestFs.host("$guestDir/${entry.name}") }.getOrNull()
                    } else {
                        entry
                    }
                Triple(entry.name, entry.nameWithoutExtension, resolved)
            }
        }
        .distinctBy { it.first }
        // An entry may be a link to an absolute guest path (AUR packages link from /opt), which the host can't open.
        .mapNotNull { (_, id, file) -> file?.takeIf { it.isFile }?.let { runCatching { parseDesktopEntry(it, id, proot.guestFs) }.getOrNull() } }
        .distinctBy { it.name }
        .sortedBy { it.name.lowercase() }
}

internal fun parseDesktopEntry(
    file: File,
    desktopId: String,
    guestFs: GuestFs,
): LinuxApp? {
    var inEntry = false
    val fields = mutableMapOf<String, String>()
    file.forEachLine { raw ->
        val line = raw.trim()
        if (line.startsWith("[")) {
            inEntry = line == "[Desktop Entry]"
        } else if (inEntry && '=' in line) {
            val key = line.substringBefore('=')
            fields.putIfAbsent(key, line.substringAfter('='))
        }
    }
    if (fields["Type"] != "Application") return null
    if (fields["NoDisplay"] == "true" || fields["Hidden"] == "true") return null
    val tryExec = fields["TryExec"]?.trim()?.takeIf { it.isNotEmpty() }
    if (tryExec != null && !tryExecAvailable(guestFs, tryExec)) return null
    val name = fields["Name"] ?: return null
    val exec = fields["Exec"]?.replace(FIELD_CODE, "")?.trim() ?: return null
    return LinuxApp(name, exec, fields["Terminal"] == "true", desktopId, fields["StartupWMClass"], fields["Icon"])
}

private fun tryExecAvailable(
    guestFs: GuestFs,
    tryExec: String,
): Boolean {
    val paths = if (tryExec.startsWith("/")) listOf(tryExec) else listOf("/usr/local/bin/$tryExec", "/usr/bin/$tryExec", "/bin/$tryExec")
    return paths.any { path -> runCatching { guestFs.host(path).isFile }.getOrDefault(false) }
}

private val ICON_SIZES = listOf("256x256", "192x192", "128x128", "96x96", "72x72", "64x64", "48x48")

fun resolveLinuxIcon(
    rootfs: File,
    icon: String,
): File? {
    if (icon.startsWith("/")) return File(rootfs, icon.removePrefix("/")).takeIf { it.isFile && it.extension in ICON_TYPES }
    val candidates =
        ICON_SIZES.map { "usr/local/share/icons/hicolor/$it/apps/$icon.png" } +
            ICON_SIZES.map { "usr/share/icons/hicolor/$it/apps/$icon.png" } +
            "usr/share/pixmaps/$icon.png" +
            "root/.local/share/icons/hicolor/256x256/apps/$icon.png" +
            "usr/local/share/icons/hicolor/scalable/apps/$icon.svg" +
            "usr/share/icons/hicolor/scalable/apps/$icon.svg" +
            "usr/share/pixmaps/$icon.svg" +
            "root/.local/share/icons/hicolor/scalable/apps/$icon.svg"
    return candidates.map { File(rootfs, it) }.firstOrNull { it.isFile }
}

private val ICON_TYPES = setOf("png", "svg")
