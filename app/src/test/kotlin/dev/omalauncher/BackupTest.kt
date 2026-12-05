package dev.omalauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.io.path.createTempDirectory

class BackupTest {
    @Test fun roundTripPreservesFilesAndExcludesLocalAndSecrets() {
        val src = createTempDirectory("backup-src").toFile()
        val dst = createTempDirectory("backup-dst").toFile()
        val staging = File(dst, ".restore")
        try {
            File(src, "widgets/10-test.owl").apply { parentFile?.mkdirs(); writeText("widget \"t\" {}") }
            File(src, "widgets/.errors/err.txt").apply { parentFile?.mkdirs(); writeText("noise") }
            File(src, "widget-state/a.json").apply { parentFile?.mkdirs(); writeText("{}") }
            File(src, "widget-state/a.secret").apply { parentFile?.mkdirs(); writeText("secret-src") }
            File(dst, "widget-state/local.secret").apply { parentFile?.mkdirs(); writeText("keep-me") }
            val prefs =
                mapOf(
                    "launcher" to mapOf("recent_pinned" to "a:foo", "gpu_wanted" to true, "setup_done" to true),
                    "themes" to mapOf("theme" to "tokyo-night", "rendered_by" to "1.16.0"),
                )
            val bytes = ByteArrayOutputStream()
            Backup.write(src, prefs, "1.16.0", bytes)
            val restoredPrefs = Backup.read(ByteArrayInputStream(bytes.toByteArray()), staging)
            Backup.restore(dst, staging)
            assertEquals("widget \"t\" {}", File(dst, "widgets/10-test.owl").readText())
            assertFalse(File(dst, "widgets/.errors/err.txt").exists())
            assertTrue(File(dst, "widget-state/a.json").exists())
            assertFalse(File(dst, "widget-state/a.secret").exists())
            assertEquals("keep-me", File(dst, "widget-state/local.secret").readText())
            assertEquals("a:foo", restoredPrefs["launcher"]?.get("recent_pinned"))
            assertFalse(restoredPrefs["launcher"]?.containsKey("gpu_wanted") == true)
            assertFalse(restoredPrefs["themes"]?.containsKey("rendered_by") == true)
        } finally {
            src.deleteRecursively()
            dst.deleteRecursively()
        }
    }
}
