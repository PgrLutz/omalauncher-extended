package dev.omalauncher.widgets.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class StepLogTest {
    @Test fun tracksStepsAcrossDaysAndReboots() {
        val first = StepLog.record(null, 500, "2026-12-01", boot = 1, bootedToday = true)
        assertEquals(500L, first.on("2026-12-01"))
        val walked = StepLog.record(first, 850, "2026-12-01", boot = 1, bootedToday = true)
        assertEquals(850L, walked.on("2026-12-01"))
        val rebooted = StepLog.record(walked, 120, "2026-12-01", boot = 2, bootedToday = true)
        assertEquals(970L, rebooted.on("2026-12-01"))
        val nextDay = StepLog.record(rebooted, 420, "2026-12-02", boot = 2, bootedToday = false)
        assertEquals(300L, nextDay.on("2026-12-02"))
        assertEquals(970L, nextDay.on("2026-12-01"))
        val parsed = StepLog.fromJson(nextDay.toJson())
        assertEquals(nextDay, parsed)
        val last = parsed.last(LocalDate.parse("2026-12-02"), 3)
        assertEquals("2026-11-30", last[0].first)
        assertNull(last[0].second)
        assertEquals(970L, last[1].second)
        assertEquals(300L, last[2].second)
    }
}
