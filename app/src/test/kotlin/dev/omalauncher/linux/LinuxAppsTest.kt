package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class LinuxAppsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun tryExecResolvesAbsoluteGuestSymlink() {
        val rootfs = tmp.newFolder("arch")
        val guestFs = GuestFs({ guest -> File(rootfs, guest.removePrefix("/")) }) { real ->
            real.startsWith(rootfs.canonicalFile)
        }
        val optDir = File(rootfs, "opt/brave.com/brave-origin-nightly").apply { mkdirs() }
        val realBin = File(optDir, "brave-origin-nightly").apply { writeText("#!/bin/sh\n") }
        val link = File(optDir, "brave-origin").toPath()
        Files.createSymbolicLink(link, File("/opt/brave.com/brave-origin-nightly/brave-origin-nightly").toPath())

        val desktop = File(rootfs, "usr/local/share/applications/brave-origin-nightly.desktop").apply {
            parentFile!!.mkdirs()
            writeText(
                """
                [Desktop Entry]
                Type=Application
                Name=Brave Origin (nightly)
                TryExec=/opt/brave.com/brave-origin-nightly/brave-origin
                Exec=/usr/local/bin/oma-chromium brave-origin-nightly %U
                Icon=brave-origin-nightly
                """.trimIndent(),
            )
        }

        val parsed = parseDesktopEntry(desktop, "brave-origin-nightly", guestFs)
        assertNotNull(parsed)
        assertEquals("Brave Origin (nightly)", parsed!!.name)
        assertEquals("/usr/local/bin/oma-chromium brave-origin-nightly", parsed.exec)
        assertTrueFileExists(realBin)
    }

    @Test fun brokenOrMissingTryExecSkipsDesktopEntry() {
        val rootfs = tmp.newFolder("arch-missing")
        val guestFs = GuestFs({ guest -> File(rootfs, guest.removePrefix("/")) }) { real ->
            real.startsWith(rootfs.canonicalFile)
        }
        val desktop = File(rootfs, "usr/share/applications/missing.desktop").apply {
            parentFile!!.mkdirs()
            writeText(
                """
                [Desktop Entry]
                Type=Application
                Name=Missing App
                TryExec=/opt/missing/app-bin
                Exec=/opt/missing/app-bin
                """.trimIndent(),
            )
        }
        assertNull(parseDesktopEntry(desktop, "missing", guestFs))
    }

    private fun assertTrueFileExists(file: File) {
        assertEquals(true, file.isFile)
    }
}
