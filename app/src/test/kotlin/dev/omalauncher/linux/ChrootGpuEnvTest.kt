package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

class ChrootGpuEnvTest {
    @get:Rule val tmp = TemporaryFolder()

    private val chrootScript = File("src/main/assets/enter_chroot.sh")

    private fun aarch64SoBytes(): ByteArray =
        byteArrayOf(
            0x7f, 0x45, 0x4c, 0x46, 0x02, 0x01, 0x01, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x03, 0x00, 0xb7.toByte(), 0x00, 0x01, 0x00, 0x00, 0x00,
        )

    private fun x8664SoBytes(): ByteArray =
        byteArrayOf(
            0x7f, 0x45, 0x4c, 0x46, 0x02, 0x01, 0x01, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x03, 0x00, 0x3e, 0x00, 0x01, 0x00, 0x00, 0x00,
        )

    private fun setupFixture(
        name: String,
        mali: Boolean = false,
        maliCsf: Boolean = false,
        kgsl: Boolean = false,
        panvkIcd: Boolean = false,
        turnipIcd: Boolean = false,
        zinkMesa: Boolean = false,
    ): Triple<File, File, File> {
        val caseDir = tmp.newFolder(name)
        val rootfs = File(caseDir, "rootfs").apply { mkdirs() }
        val dev = File(caseDir, "dev").apply { mkdirs() }
        val sys = File(caseDir, "sys").apply { mkdirs() }

        if (mali) {
            File(dev, "mali0").writeText("")
            if (maliCsf) {
                val maliSys = File(sys, "class/misc/mali0/device").apply { mkdirs() }
                File(maliSys, "csg_scheduling_period").writeText("0\n")
                File(maliSys, "gpuinfo").writeText("Mali-G715 7 cores r1p2 0x0B080A02\n")
            }
        }
        if (kgsl) File(dev, "kgsl-3d0").writeText("")
        if (panvkIcd) {
            File(rootfs, "usr/local/share/vulkan/icd.d").mkdirs()
            File(rootfs, "usr/local/share/vulkan/icd.d/panfrost_icd.aarch64.json")
                .writeText("""{"file_format_version":"1.0.1","ICD":{"library_path":"/usr/local/lib64/libvulkan_panfrost.so"}}""")
        }
        if (turnipIcd) {
            File(rootfs, "usr/local/share/vulkan/icd.d").mkdirs()
            File(rootfs, "usr/local/share/vulkan/icd.d/freedreno_icd.aarch64.json")
                .writeText("""{"file_format_version":"1.0.1","ICD":{"library_path":"/usr/local/lib64/libvulkan_freedreno.so"}}""")
        }
        if (zinkMesa) {
            File(rootfs, "usr/local/omalauncher-mesa/lib").mkdirs()
            File(rootfs, "usr/local/omalauncher-mesa/lib/libEGL_mesa.so").writeBytes(aarch64SoBytes())
            File(rootfs, "usr/local/share/glvnd/egl_vendor.d").mkdirs()
            File(rootfs, "usr/local/share/glvnd/egl_vendor.d/50_mesa.json").writeText("{}")
        }
        return Triple(rootfs, dev, sys)
    }

    private fun probe(
        rootfs: File,
        dev: File,
        sys: File,
        extraEnv: Map<String, String> = emptyMap(),
    ): List<String> {
        val pb = ProcessBuilder("/bin/sh", chrootScript.canonicalPath, rootfs.absolutePath)
        pb.environment().apply {
            put("OMALAUNCHER_PROBE_GPU_ENV", "1")
            put("OMALAUNCHER_HOST_DEV_DIR", dev.absolutePath)
            put("OMALAUNCHER_HOST_SYS_DIR", sys.absolutePath)
            putAll(extraEnv)
        }
        val proc = pb.redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().readText()
        assertEquals(true, proc.waitFor(10, TimeUnit.SECONDS))
        assertEquals("Probe failed:\n$out", 0, proc.exitValue())
        return out.lines().filter { it.isNotBlank() }
    }

    @Test fun maliCsfExportsPanvkAndCsfKnobs() {
        val (rootfs, dev, sys) = setupFixture("mali-csf", mali = true, maliCsf = true, panvkIcd = true, zinkMesa = true)
        val env = probe(rootfs, dev, sys)
        assertTrue(env.contains("VK_DRIVER_FILES=/usr/local/share/vulkan/icd.d/panfrost_icd.aarch64.json"))
        assertTrue(env.contains("MESA_VK_WSI_DEBUG=sw"))
        assertTrue(env.contains("PANVK_KBASE_TILER_IR=0"))
        assertTrue(env.contains("PANVK_KBASE_HEAP_CHUNKS=10,400"))
        assertTrue(env.contains("GALLIUM_DRIVER=zink"))
    }

    @Test fun maliNonCsfOmitsCsfKnobs() {
        val (rootfs, dev, sys) = setupFixture("mali-jm", mali = true, maliCsf = false, panvkIcd = true, zinkMesa = true)
        val env = probe(rootfs, dev, sys)
        assertTrue(env.contains("VK_DRIVER_FILES=/usr/local/share/vulkan/icd.d/panfrost_icd.aarch64.json"))
        assertTrue(env.contains("MESA_VK_WSI_DEBUG=sw"))
        assertFalse(env.any { it.startsWith("PANVK_KBASE_") })
    }

    @Test fun adrenoWithoutTurnipFallsBackToSoftwareWithoutMaliVars() {
        val (rootfs, dev, sys) = setupFixture("adreno-sw", mali = false, kgsl = true, panvkIcd = true, zinkMesa = true)
        val env = probe(rootfs, dev, sys, mapOf("OMALAUNCHER_GRAPHICS_ENV" to "PANVK_KBASE_TILER_IR=0\nVK_DRIVER_FILES=/usr/local/share/vulkan/icd.d/panfrost_icd.aarch64.json"))
        assertEquals(SOFTWARE_ENV, env)
        assertFalse(env.any { it.contains("PANVK") || it.contains("panfrost") || it.contains("MESA_VK_WSI_DEBUG") })
    }

    @Test fun noGpuFallsBackCleanlyToSoftware() {
        val (rootfs, dev, sys) = setupFixture("none")
        val env = probe(rootfs, dev, sys)
        assertEquals(SOFTWARE_ENV, env)
    }

    @Test fun validOverrideUsedEvenOnNonMali() {
        val (rootfs, dev, sys) = setupFixture("override-ok", mali = false, kgsl = true, zinkMesa = true)
        val overrideDir = File(rootfs, "usr/local/share/omalauncher/vulkan-override").apply { mkdirs() }
        val lib = File(overrideDir, "libvulkan_freedreno.so").apply { writeBytes(aarch64SoBytes()) }
        File(overrideDir, "icd.json").writeText("""{"file_format_version":"1.0.0","ICD":{"library_path":"${lib.name}","api_version":"1.4.359"}}""")
        val env = probe(rootfs, dev, sys)
        assertTrue(env.contains("VK_DRIVER_FILES=/usr/local/share/omalauncher/vulkan-override/icd.json"))
        assertTrue(env.contains("VK_ICD_FILENAMES=/usr/local/share/omalauncher/vulkan-override/icd.json"))
        assertFalse(env.any { it.startsWith("PANVK_KBASE_") })

        val disabled = probe(rootfs, dev, sys, mapOf("OMA_VK_OVERRIDE" to "0"))
        assertEquals(SOFTWARE_ENV, disabled)
    }

    @Test fun invalidOverridesFallBackCleanly() {
        val (rootfs, dev, sys) = setupFixture("override-bad", mali = true, maliCsf = true, panvkIcd = true)
        val overrideDir = File(rootfs, "usr/local/share/omalauncher/vulkan-override").apply { mkdirs() }
        val icd = File(overrideDir, "icd.json")

        icd.writeText("{corrupted json")
        assertTrue(probe(rootfs, dev, sys).contains("VK_DRIVER_FILES=/usr/local/share/vulkan/icd.d/panfrost_icd.aarch64.json"))

        icd.writeText("""{"file_format_version":"1.0.0","ICD":{"library_path":"/usr/local/lib64/missing.so"}}""")
        assertTrue(probe(rootfs, dev, sys).contains("VK_DRIVER_FILES=/usr/local/share/vulkan/icd.d/panfrost_icd.aarch64.json"))

        File(overrideDir, "bad_x86.so").writeBytes(x8664SoBytes())
        icd.writeText("""{"file_format_version":"1.0.0","ICD":{"library_path":"bad_x86.so"}}""")
        assertTrue(probe(rootfs, dev, sys).contains("VK_DRIVER_FILES=/usr/local/share/vulkan/icd.d/panfrost_icd.aarch64.json"))

        File(rootfs, "tmp").mkdirs()
        File(rootfs, "tmp/outside.so").writeBytes(aarch64SoBytes())
        icd.writeText("""{"file_format_version":"1.0.0","ICD":{"library_path":"../../../../tmp/outside.so"}}""")
        assertTrue(probe(rootfs, dev, sys).contains("VK_DRIVER_FILES=/usr/local/share/vulkan/icd.d/panfrost_icd.aarch64.json"))
    }
}
