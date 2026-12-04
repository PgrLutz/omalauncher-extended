package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KernelSuTest {
    @Test
    fun suBinaryIsAbsoluteAndMountMasterIsOptIn() {
        assertTrue(KernelSu.suBinary().startsWith("/"))
        val plain = KernelSu.suCommand("id -u")
        assertFalse(plain.contains("--mount-master"))
        assertEquals(listOf(KernelSu.suBinary(), "-c", "id -u"), plain)
        val master = KernelSu.suCommand("sh enter_chroot.sh", mountMaster = true)
        assertEquals(listOf(KernelSu.suBinary(), "--mount-master", "-c", "sh enter_chroot.sh"), master)
    }

    @Test
    fun parsesThermalZones() {
        val sample =
            """
            BIG=44100
            MID=41200
            G3D=39500
            battery=34800
            virtual-skin=35100
            invalid=abc
            """.trimIndent()
        val temps = KernelSu.parseThermalOutput(sample)
        assertEquals(44.1, temps["cpu"]!!, 0.01)
        assertEquals(39.5, temps["gpu"]!!, 0.01)
        assertEquals(35.1, temps["skin"]!!, 0.01)
        assertEquals(34.8, temps["battery"]!!, 0.01)
    }

    @Test
    fun parsesWifiStatus() {
        val sample =
            """
            Wifi is enabled
            Wifi is connected to "Home5G"
            SSID: "Home5G", BSSID: aa:bb:cc:dd:ee:ff, RSSI: -54, Link speed: 866Mbps, Frequency: 5180MHz
            """.trimIndent()
        val wifi = KernelSu.parseWifiOutput(sample)
        assertNotNull(wifi)
        assertEquals(-54, wifi?.rssi)
        assertEquals(866, wifi?.linkSpeedMbps)
        assertEquals(5180, wifi?.frequencyMhz)
        assertEquals("Home5G", wifi?.ssid)
    }

    @Test
    fun parsesTelephonySignal() {
        val lteSample = "mSignalStrength=SignalStrength:{mLte=CellSignalStrengthLte: rssi=-65 rsrp=-93 rsrq=-9 rssnr=14}"
        val lte = KernelSu.parseTelephonyOutput(lteSample)
        assertEquals(-93, lte?.dbm)
        assertEquals(-9, lte?.rsrq)
        assertEquals(14, lte?.sinr)
        assertEquals("LTE", lte?.type)

        val nrSample = "mSignalStrength=SignalStrength:{mNr=CellSignalStrengthNr:{ ssRsrp = -87 ssRsrq = -11 ssSinr = 18 }}"
        val nr = KernelSu.parseTelephonyOutput(nrSample)
        assertEquals(-87, nr?.dbm)
        assertEquals(-11, nr?.rsrq)
        assertEquals(18, nr?.sinr)
        assertEquals("5G", nr?.type)
    }
}
