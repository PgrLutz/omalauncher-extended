package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotPlanTest {
    @Test fun metaRoundTripsAndIdsDeduplicate() {
        val meta = SnapshotMeta("20261205-120000", 1796458000000L, SnapshotReason.Update, true, "rootfs.tar.zst", 123456L, true)
        assertEquals(meta, SnapshotMeta.fromJson(meta.toJson()))
        val id1 = SnapshotMeta.idAt(1796458000000L, emptyList())
        val id2 = SnapshotMeta.idAt(1796458000000L, listOf(id1))
        assertEquals("$id1-2", id2)
    }

    @Test fun excludesAndPruningWork() {
        assertFalse("root/*" in SnapshotPlan.excludes(includeHome = true))
        assertTrue("root/*" in SnapshotPlan.excludes(includeHome = false))
        val snaps =
            listOf(
                SnapshotMeta("a", 1L, SnapshotReason.Update, false, "a.tar.gz", 1L),
                SnapshotMeta("b", 2L, SnapshotReason.Manual, false, "b.tar.gz", 1L),
                SnapshotMeta("c", 3L, SnapshotReason.Update, false, "c.tar.gz", 1L),
                SnapshotMeta("d", 4L, SnapshotReason.Update, false, "d.tar.gz", 1L),
            )
        assertEquals(listOf("a"), SnapshotPlan.pruneAuto(snaps, keep = 2).map { it.id })
    }
}
