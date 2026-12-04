package dev.omalauncher.widgets.runtime

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telephony.CellSignalStrength
import android.telephony.CellSignalStrengthCdma
import android.telephony.CellSignalStrengthGsm
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.CellSignalStrengthTdscdma
import android.telephony.CellSignalStrengthWcdma
import android.telephony.PhoneStateListener
import android.telephony.ServiceState
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import dev.omalauncher.linux.KernelSu
import dev.omalauncher.system.changeObserver
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** Android needs the phone permission for the network type (LTE, 5G) and which SIM takes calls. */
class Sim(
    private val context: Context,
) {
    private val telephony: TelephonyManager? =
        context.takeIf { it.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY) }?.getSystemService(TelephonyManager::class.java)
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var signal: Int? = null

    @Volatile private var signalDbm: Int? = null

    @Volatile private var signalRsrq: Int? = null

    @Volatile private var signalSinr: Int? = null

    @Volatile private var signalType: String? = null

    private fun extractSignal(s: SignalStrength?) {
        if (s == null) return
        signal = s.level
        val best = s.cellSignalStrengths.firstOrNull { it.dbm in -150..-30 } ?: s.cellSignalStrengths.firstOrNull()
        if (best != null) {
            signalDbm = best.dbm.takeIf { it in -150..-30 }
            signalType = cellTypeOf(best)
            when (best) {
                is CellSignalStrengthNr -> {
                    signalRsrq = best.ssRsrq.takeIf { it in -40..0 }
                    signalSinr = best.ssSinr.takeIf { it in -30..50 }
                }
                is CellSignalStrengthLte -> {
                    signalRsrq = best.rsrq.takeIf { it in -40..0 }
                    signalSinr = best.rssnr.takeIf { it in -30..50 }
                }
                else -> {
                    signalRsrq = null
                    signalSinr = null
                }
            }
        }
    }

    private fun cellTypeOf(cell: CellSignalStrength): String? =
        when (cell) {
            is CellSignalStrengthNr -> "5G"
            is CellSignalStrengthLte -> "LTE"
            is CellSignalStrengthWcdma, is CellSignalStrengthTdscdma -> "3G"
            is CellSignalStrengthGsm, is CellSignalStrengthCdma -> "2G"
            else -> null
        }

    fun value(): Value {
        val t = telephony
        val present = t != null && t.simState == TelephonyManager.SIM_STATE_READY
        val carrier = if (t != null && present) t.networkOperatorName.ifBlank { t.simOperatorName }.takeIf { it.isNotBlank() } else null
        if (t != null && present && signalDbm == null) {
            runCatching { extractSignal(t.signalStrength) }
        }
        val rootCell = if (present && (signalDbm == null || signalRsrq == null || signalType == null)) KernelSu.telephonyMetrics() else null
        val level = if (t != null && present) signal ?: runCatching { t.signalStrength?.level }.getOrNull() else null
        val dbm = if (present) signalDbm ?: rootCell?.dbm else null
        val rsrq = if (present) signalRsrq ?: rootCell?.rsrq else null
        val sinr = if (present) signalSinr ?: rootCell?.sinr else null
        val type = if (present) signalType ?: rootCell?.type else null
        val data = if (present) mobileData() else null
        return Obj(
            mapOf(
                "available" to bool(t != null),
                "present" to bool(present),
                // Another network's name while roaming.
                "carrier" to (carrier?.let(::Str) ?: Null),
                "signal" to (level?.let { Num(it.toDouble()) } ?: Null),
                "dbm" to (dbm?.let { Num(it.toDouble()) } ?: Null),
                "rsrq" to (rsrq?.let { Num(it.toDouble()) } ?: Null),
                "sinr" to (sinr?.let { Num(it.toDouble()) } ?: Null),
                "type" to (type?.let(::Str) ?: Null),
                "data" to (data?.let(::bool) ?: Null),
                "roaming" to bool(t != null && present && runCatching { t.isNetworkRoaming }.getOrDefault(false)),
            ),
        )
    }

    /** Android's mobile data switch writes it; some phones don't let an app read it. */
    private fun mobileData(): Boolean? = runCatching { Settings.Global.getInt(context.contentResolver, MOBILE_DATA) == 1 }.getOrNull()

    fun updates(): Flow<Value> {
        val t = telephony ?: return callbackFlow<Unit> { trySend(Unit); awaitClose() }.map { value() }
        return callbackFlow {
            val onSignal: (SignalStrength) -> Unit = {
                extractSignal(it)
                trySend(Unit)
            }
            val unregister: () -> Unit =
                if (Build.VERSION.SDK_INT >= 31) {
                    val callback =
                        object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener, TelephonyCallback.ServiceStateListener {
                            override fun onSignalStrengthsChanged(s: SignalStrength) = onSignal(s)

                            override fun onServiceStateChanged(s: ServiceState) {
                                trySend(Unit)
                            }
                        }
                    t.registerTelephonyCallback(context.mainExecutor, callback)
                    ({ t.unregisterTelephonyCallback(callback) })
                } else {
                    @Suppress("DEPRECATION")
                    val listener =
                        object : PhoneStateListener() {
                            @Deprecated("Deprecated in Java")
                            override fun onSignalStrengthsChanged(s: SignalStrength) = onSignal(s)

                            @Deprecated("Deprecated in Java")
                            override fun onServiceStateChanged(s: ServiceState?) {
                                trySend(Unit)
                            }
                        }
                    @Suppress("DEPRECATION")
                    t.listen(listener, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS or PhoneStateListener.LISTEN_SERVICE_STATE)
                    @Suppress("DEPRECATION")
                    ({ t.listen(listener, PhoneStateListener.LISTEN_NONE) })
                }
            val observer = changeObserver(main) { trySend(Unit) }
            context.contentResolver.registerContentObserver(Settings.Global.getUriFor(MOBILE_DATA), true, observer)
            trySend(Unit)
            awaitClose {
                unregister()
                context.contentResolver.unregisterContentObserver(observer)
            }
        }.conflate().map { value() }.flowOn(Dispatchers.IO).distinctUntilChanged()
    }

    private companion object {
        /** Settings.Global.MOBILE_DATA, which Android keeps hidden; with several SIMs, the default one's. */
        const val MOBILE_DATA = "mobile_data"
    }
}
