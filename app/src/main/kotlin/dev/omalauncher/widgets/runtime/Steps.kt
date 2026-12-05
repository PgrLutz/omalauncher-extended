package dev.omalauncher.widgets.runtime

import android.Manifest
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.omalauncher.system.hasPermission
import dev.omalauncher.upgrade.Versioned
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

private const val BATCH_US = 10_000_000
private const val SAVE_MS = 60_000L
private const val VERSION = 1
private const val DAYS_SHOWN = 7

/** Android's TYPE_STEP_COUNTER counts steps since boot; StepLog tracks daily totals in files/steps.json. */
class Steps(
    private val context: Context,
) {
    private val sensors by lazy { context.getSystemService(SensorManager::class.java) }
    private val counter: Sensor? by lazy { sensors?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) }
    private val file = File(context.filesDir, "steps.json")

    @OptIn(ExperimentalCoroutinesApi::class)
    private val worker = Dispatchers.IO.limitedParallelism(1)

    private var log: StepLog? = null
    private var loaded = false
    private var savedAt = 0L

    var ask: ((granted: (Boolean) -> Unit) -> Unit)? = null

    private var granted by mutableStateOf(check())

    private fun check(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || context.hasPermission(Manifest.permission.ACTIVITY_RECOGNITION)

    fun recheck() {
        granted = check()
    }

    fun request() {
        recheck()
        if (granted) return
        ask?.invoke { recheck() }
    }

    private fun log(): StepLog? {
        if (!loaded) {
            loaded = true
            log = Versioned.readFile(file, VERSION)?.let { runCatching { StepLog.fromJson(it) }.getOrNull() }
        }
        return log
    }

    fun value(): Value {
        val allowed = granted
        val available = counter != null && allowed
        val today = LocalDate.now()
        val log = if (available) synchronized(this) { log() } else null
        val days = log?.last(today, DAYS_SHOWN) ?: (DAYS_SHOWN - 1 downTo 0).map { today.minusDays(it.toLong()).toString() to null }
        return Obj(
            mapOf(
                "granted" to bool(allowed),
                "available" to bool(available),
                "sensor" to bool(counter != null),
                "today" to if (available) Num((log?.on(today.toString()) ?: 0L).toDouble()) else Null,
                "days" to Lst(days.map { (d, n) -> Obj(mapOf("date" to Str(d), "steps" to (n?.let { Num(it.toDouble()) } ?: Null))) }),
            ),
        )
    }

    private fun record(steps: Long) =
        synchronized(this) {
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            val day = LocalDate.now(zone)
            val bootedAt = LocalDateTime.ofInstant(Instant.ofEpochMilli(now - SystemClock.elapsedRealtime()), zone).toLocalDate()
            val boot = runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1) }.getOrDefault(-1)
            val before = log()
            val after = StepLog.record(before, steps, day.toString(), boot, bootedAt == day)
            log = after
            if (now - savedAt >= SAVE_MS || before?.day != after.day) {
                savedAt = now
                runCatching { Versioned.writeFile(file, VERSION, after.toJson()) }
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun updates(): Flow<Value> =
        snapshotFlow { counter != null && granted }
            .distinctUntilChanged()
            .flatMapLatest { ok -> if (!ok) flowOf(value()) else readings().map { value() } }
            .distinctUntilChanged()

    private fun readings(): Flow<Unit> =
        callbackFlow {
            val mgr = sensors ?: return@callbackFlow
            val sensor = counter ?: return@callbackFlow
            val listener =
                object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        val v = event.values.firstOrNull()?.toLong() ?: return
                        if (v >= 0) {
                            launch(worker) {
                                record(v)
                                trySend(Unit)
                            }
                        }
                    }

                    override fun onAccuracyChanged(
                        sensor: Sensor?,
                        accuracy: Int,
                    ) {}
                }
            mgr.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL, BATCH_US)
            trySend(Unit)
            val midnight =
                launch {
                    while (true) {
                        val now = LocalDateTime.now()
                        delay(Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay()).toMillis() + 1000)
                        trySend(Unit)
                    }
                }
            awaitClose {
                midnight.cancel()
                mgr.unregisterListener(listener)
                synchronized(this@Steps) { log?.let { runCatching { Versioned.writeFile(file, VERSION, it.toJson()) } } }
            }
        }.flowOn(worker)
}
