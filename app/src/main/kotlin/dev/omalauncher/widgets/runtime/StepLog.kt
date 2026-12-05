package dev.omalauncher.widgets.runtime

import org.json.JSONObject
import java.time.LocalDate

data class StepLog(
    val day: String,
    val steps: Long,
    val counter: Long,
    val boot: Int,
    val days: Map<String, Long> = emptyMap(),
) {
    fun on(day: String) = if (day == this.day) steps else days[day]

    fun last(
        today: LocalDate,
        n: Int,
    ): List<Pair<String, Long?>> =
        (n - 1 downTo 0).map { back ->
            val d = today.minusDays(back.toLong()).toString()
            d to (on(d) ?: if (back == 0) 0L else null)
        }

    fun toJson(): JSONObject =
        JSONObject()
            .put("day", day)
            .put("steps", steps)
            .put("counter", counter)
            .put("boot", boot)
            .put("days", JSONObject(days))

    companion object {
        const val KEEP = 30

        fun record(
            log: StepLog?,
            counter: Long,
            day: String,
            boot: Int,
            bootedToday: Boolean,
        ): StepLog {
            if (log == null) return StepLog(day, if (bootedToday) counter else 0, counter, boot)
            val rebooted = (boot != -1 && log.boot != -1 && boot != log.boot) || counter < log.counter
            val moved = if (rebooted) counter else counter - log.counter
            if (day == log.day) return log.copy(steps = log.steps + moved, counter = counter, boot = boot)
            val days = (log.days + (log.day to log.steps)).toSortedMap().entries.toList().takeLast(KEEP).associate { it.key to it.value }
            return StepLog(day, moved, counter, boot, days)
        }

        fun fromJson(o: JSONObject): StepLog {
            val days = o.optJSONObject("days")
            return StepLog(
                day = o.getString("day"),
                steps = o.getLong("steps"),
                counter = o.getLong("counter"),
                boot = o.optInt("boot", -1),
                days = days?.keys()?.asSequence()?.mapNotNull { k -> days.optLong(k, -1).takeIf { it >= 0 }?.let { k to it } }?.toMap().orEmpty(),
            )
        }
    }
}
