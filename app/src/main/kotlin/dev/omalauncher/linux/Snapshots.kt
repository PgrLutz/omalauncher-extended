package dev.omalauncher.linux

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.R
import dev.omalauncher.storage.LauncherData
import dev.omalauncher.theme.Style
import dev.omalauncher.theme.StyleStore
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

private const val TAG = "snapshots"
private const val MIN_FREE_FOR_TAKE = 1_500_000_000L
private const val MIN_FREE_FOR_RESTORE = 500_000_000L
const val SNAPSHOT_LOW_SPACE = 3_000_000_000L

class Snapshots(
    private val context: Context,
    private val proot: Proot,
    private val style: StyleStore,
) {
    val dir = File(proot.filesDir, "snapshots")
    private val mutex = Mutex()
    private val scope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> Log.e(TAG, "snapshot job failed", e) })

    var list by mutableStateOf<List<SnapshotMeta>>(emptyList())
        private set

    var stored by mutableStateOf<Long?>(null)
        private set

    var job by mutableStateOf<JobState>(JobState.Idle)
        private set

    var skipped by mutableStateOf<String?>(null)
        private set

    val busy get() = job is JobState.Working

    suspend fun load() = withContext(Dispatchers.IO) { mutex.withLock { if (stored == null) refresh() } }

    fun forget() {
        runCatching {
            if (KernelSu.available()) {
                KernelSu.exec("rm -rf ${shellQuote(dir.absolutePath)}", timeoutSeconds = 30)
            } else {
                LauncherData.deleteTree(dir)
            }
        }
        list = emptyList()
        stored = 0L
        skipped = null
        job = JobState.Idle
    }

    fun takeNow() {
        if (busy) return
        scope.launch {
            mutex.withLock {
                take(SnapshotReason.Manual) { job = it }
            }
        }
    }

    fun delete(id: String) {
        if (busy) return
        scope.launch {
            mutex.withLock {
                withContext(Dispatchers.IO) {
                    val target = File(dir, id)
                    if (KernelSu.available()) {
                        KernelSu.exec("rm -rf ${shellQuote(target.absolutePath)}", timeoutSeconds = 20)
                    } else {
                        LauncherData.deleteTree(target)
                    }
                    refresh()
                }
            }
        }
    }

    suspend fun beforeUpdate(publish: (JobState) -> Unit) {
        if (!style.style[Style.SNAPSHOT_BEFORE_UPDATE]) return
        mutex.withLock {
            take(SnapshotReason.Update, publish)
        }
    }

    suspend fun restoreNow(
        id: String,
        restoreHome: Boolean,
    ): Boolean =
        mutex.withLock {
            val meta = list.firstOrNull { it.id == id } ?: return@withLock false
            val archive = File(File(dir, id), meta.archive)
            if (!archive.isFile) {
                job = JobState.Failed(listOf("snapshot archive missing"))
                return@withLock false
            }
            if (proot.filesDir.usableSpace < MIN_FREE_FOR_RESTORE) {
                job = JobState.Failed(listOf(context.getString(R.string.snapshots_no_space)))
                return@withLock false
            }
            job = JobState.Working(R.string.snapshots_job_restoring, emptyList())
            val ok =
                withContext(Dispatchers.IO) {
                    if (KernelSu.available()) restoreWithRoot(archive, restoreHome && meta.home) else restoreWithProot(archive, restoreHome && meta.home)
                }
            job =
                if (ok) {
                    JobState.Idle
                } else {
                    JobState.Failed(listOf(context.getString(R.string.snapshots_restore_failed)))
                }
            ok
        }

    private suspend fun take(
        reason: SnapshotReason,
        publish: (JobState) -> Unit,
    ): Boolean {
        if (proot.filesDir.usableSpace < MIN_FREE_FOR_TAKE) {
            val msg = context.getString(R.string.snapshots_no_space)
            if (reason == SnapshotReason.Update) {
                skipped = msg
            } else {
                publish(JobState.Failed(listOf(msg)))
            }
            return false
        }
        skipped = null
        publish(JobState.Working(R.string.snapshots_job_taking, emptyList()))
        val includeHome = style.style[Style.SNAPSHOT_HOME]
        val keep = style.style[Style.SNAPSHOT_KEEP]
        val ok =
            withContext(Dispatchers.IO) {
                dir.mkdirs()
                val existing = dir.listFiles()?.map { it.name }.orEmpty()
                val now = System.currentTimeMillis()
                val id = SnapshotMeta.idAt(now, existing)
                val snapDir = File(dir, id).apply { mkdirs() }
                val root = KernelSu.available()
                val useZstd = root && File(proot.rootfs, "usr/bin/zstd").exists()
                val archiveName = if (useZstd) "rootfs.tar.zst" else "rootfs.tar.gz"
                val archive = File(snapDir, archiveName)
                val created =
                    if (root) {
                        createWithRoot(archive, useZstd, includeHome)
                    } else {
                        createWithProot(archive, includeHome)
                    }
                if (!created || !archive.isFile || archive.length() == 0L) {
                    if (root) {
                        KernelSu.exec("rm -rf ${shellQuote(snapDir.absolutePath)}", timeoutSeconds = 20)
                    } else {
                        LauncherData.deleteTree(snapDir)
                    }
                    return@withContext false
                }
                val meta =
                    SnapshotMeta(
                        id = id,
                        createdAt = now,
                        reason = reason,
                        home = includeHome,
                        archive = archiveName,
                        bytes = archive.length(),
                        rootNative = root,
                    )
                File(snapDir, META_FILE).writeText(meta.toJson().toString(2))
                refresh()
                if (reason == SnapshotReason.Update) {
                    for (old in SnapshotPlan.pruneAuto(list, keep)) {
                        val target = File(dir, old.id)
                        if (root) {
                            KernelSu.exec("rm -rf ${shellQuote(target.absolutePath)}", timeoutSeconds = 20)
                        } else {
                            LauncherData.deleteTree(target)
                        }
                    }
                    refresh()
                }
                true
            }
        publish(
            if (ok) {
                JobState.Idle
            } else {
                JobState.Failed(listOf(context.getString(R.string.snapshots_take_failed)))
            },
        )
        return ok
    }

    private fun createWithRoot(
        archive: File,
        useZstd: Boolean,
        includeHome: Boolean,
    ): Boolean {
        val rootfs = shellQuote(proot.rootfs.absolutePath)
        val dst = shellQuote(archive.absolutePath)
        val excludes = SnapshotPlan.excludes(includeHome).joinToString(" ") { "--exclude=${shellQuote(it)}" }
        val compress =
            if (useZstd) {
                "\"\$tar_bin\" --numeric-owner --one-file-system $excludes -C $rootfs -cf - . | ${shellQuote(File(proot.rootfs, "usr/bin/zstd").absolutePath)} -T0 -3 -q -o $dst"
            } else {
                "\"\$tar_bin\" --numeric-owner --one-file-system $excludes -C $rootfs -czf $dst ."
            }
        val script =
            "tar_bin=${shellQuote(File(proot.rootfs, "usr/bin/tar").absolutePath)}; " +
                "[ -x \"\$tar_bin\" ] || tar_bin=/system/bin/tar; " +
                "mkdir -p ${shellQuote(archive.parentFile!!.absolutePath)} && " +
                "$compress && chmod 644 $dst"
        val res = KernelSu.exec(script, timeoutSeconds = 300)
        if (!res.ok) Log.w(TAG, "root snapshot failed (${res.exitCode}): ${res.output.takeLast(300)}")
        return res.ok
    }

    private fun createWithProot(
        archive: File,
        includeHome: Boolean,
    ): Boolean {
        val tmp = "/tmp/omalauncher-snap-${System.nanoTime()}.tar.gz"
        val excludes = SnapshotPlan.excludes(includeHome).joinToString(" ") { "--exclude=${shellQuote("./$it")}" }
        val code = runCatching { proot.run("tar --one-file-system $excludes -C / -czf ${shellQuote(tmp)} .") {} }.getOrElse { -1 }
        val hostTmp = proot.hostFile(tmp)
        if (code != 0 || !hostTmp.isFile) {
            hostTmp.delete()
            return false
        }
        return hostTmp.renameTo(archive) || runCatching {
            hostTmp.copyTo(archive, overwrite = true)
            hostTmp.delete()
            true
        }.getOrDefault(false)
    }

    private fun restoreWithRoot(
        archive: File,
        restoreHome: Boolean,
    ): Boolean {
        val rootfs = shellQuote(proot.rootfs.absolutePath)
        val staging = shellQuote(File(proot.filesDir, "arch.restore").absolutePath)
        val backup = shellQuote(File(proot.filesDir, "arch.old").absolutePath)
        val src = shellQuote(archive.absolutePath)
        val isZstd = archive.name.endsWith(".zst")
        val keepHome =
            if (restoreHome) {
                ""
            } else {
                "for d in root home; do if [ -d $rootfs/\"\$d\" ]; then rm -rf $staging/\"\$d\" && cp -a $rootfs/\"\$d\" $staging/\"\$d\"; fi; done && "
            }
        val extract =
            if (isZstd) {
                "${shellQuote(File(proot.rootfs, "usr/bin/zstd").absolutePath)} -d -q -c $src | \"\$tar_bin\" --numeric-owner -C $staging -xf -"
            } else {
                "\"\$tar_bin\" --numeric-owner -C $staging -xzf $src"
            }
        val filesDir = shellQuote(proot.filesDir.absolutePath)
        val script =
            "tar_bin=${shellQuote(File(proot.rootfs, "usr/bin/tar").absolutePath)}; " +
                "[ -x \"\$tar_bin\" ] || tar_bin=/system/bin/tar; " +
                "rm -rf $staging $backup && mkdir -p $staging && " +
                "$extract && " +
                keepHome +
                "mkdir -p $staging/proc $staging/sys $staging/dev $staging/tmp $staging/run/user/0 $staging/sdcard && " +
                "app_ctx=\$(stat -c %C $filesDir 2>/dev/null || true); " +
                "case \"\$app_ctx\" in u:object_r:app_data_file:s0:c*) chcon -Rh \"\$app_ctx\" $staging 2>/dev/null || true ;; esac; " +
                "rm -f $staging/var/lib/omalauncher-mcs && " +
                "mv $rootfs $backup && mv $staging $rootfs && rm -rf $backup"
        val res = KernelSu.exec(script, timeoutSeconds = 300)
        if (!res.ok) {
            Log.w(TAG, "root restore failed (${res.exitCode}): ${res.output.takeLast(300)}")
            KernelSu.exec("if [ ! -d $rootfs ] && [ -d $backup ]; then mv $backup $rootfs; fi; rm -rf $staging", timeoutSeconds = 30)
        }
        return res.ok
    }

    private fun restoreWithProot(
        archive: File,
        restoreHome: Boolean,
    ): Boolean {
        val staging = File(proot.filesDir, "arch.restore")
        val backup = File(proot.filesDir, "arch.old")
        LauncherData.deleteTree(staging)
        LauncherData.deleteTree(backup)
        staging.mkdirs()
        val res = runCatching { ProcessBuilder("tar", "-xzf", archive.absolutePath, "-C", staging.absolutePath).start().waitFor() }.getOrElse { -1 }
        if (res != 0) {
            LauncherData.deleteTree(staging)
            return false
        }
        if (!restoreHome) {
            for (d in listOf("root", "home")) {
                val cur = File(proot.rootfs, d)
                val dst = File(staging, d)
                if (cur.isDirectory) {
                    LauncherData.deleteTree(dst)
                    cur.renameTo(dst)
                }
            }
        }
        for (sub in listOf("proc", "sys", "dev", "tmp", "run/user/0", "sdcard")) File(staging, sub).mkdirs()
        if (!proot.rootfs.renameTo(backup)) {
            LauncherData.deleteTree(staging)
            return false
        }
        if (!staging.renameTo(proot.rootfs)) {
            backup.renameTo(proot.rootfs)
            return false
        }
        LauncherData.deleteTree(backup)
        return true
    }

    private fun refresh() {
        if (!dir.isDirectory) {
            list = emptyList()
            stored = 0L
            return
        }
        val items =
            dir.listFiles()
                ?.filter { it.isDirectory }
                ?.mapNotNull { sub ->
                    val metaFile = File(sub, META_FILE)
                    if (!metaFile.isFile) return@mapNotNull null
                    runCatching { SnapshotMeta.fromJson(JSONObject(metaFile.readText())) }.getOrNull()
                }?.sortedByDescending { it.createdAt }
                .orEmpty()
        list = items
        stored = items.sumOf { it.bytes }
    }

    companion object {
        private const val META_FILE = "meta.json"
    }
}
