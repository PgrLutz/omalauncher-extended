package dev.omalauncher.apps

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.omalauncher.storage.LauncherData
import kotlin.math.pow

class AppUsage(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("app_usage", Context.MODE_PRIVATE)
    private val launcherPrefs = LauncherData.prefs(context)

    private val scores = mutableStateMapOf<String, Pair<Double, Long>>()

    var pinned by mutableStateOf(loadList(PINNED_KEY))
        private set

    var hidden by mutableStateOf(loadList(HIDDEN_KEY))
        private set

    init {
        for ((key, value) in prefs.all) {
            val (score, at) = (value as? String)?.split(',') ?: continue
            scores[key] = (score.toDoubleOrNull() ?: continue) to (at.toLongOrNull() ?: continue)
        }
    }

    var recent by mutableStateOf(order())
        private set

    private fun loadList(key: String): List<String> =
        launcherPrefs.getString(key, null)
            ?.split('\n')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            .orEmpty()

    private fun savePinned(list: List<String>) {
        pinned = list
        launcherPrefs.edit().putString(PINNED_KEY, list.joinToString("\n")).apply()
        settle()
    }

    private fun saveHidden(list: List<String>) {
        hidden = list
        launcherPrefs.edit().putString(HIDDEN_KEY, list.joinToString("\n")).apply()
        settle()
    }

    fun reloadPinned() {
        pinned = loadList(PINNED_KEY)
        hidden = loadList(HIDDEN_KEY)
        settle()
    }

    fun isPinned(key: String): Boolean = key in pinned

    fun isHidden(key: String): Boolean = key in hidden

    fun pinRecent(key: String) {
        if (key in hidden) saveHidden(hidden - key)
        if (key in pinned) return
        savePinned(pinned + key)
    }

    fun unpinRecent(key: String) {
        if (key !in pinned) return
        savePinned(pinned - key)
    }

    fun hideRecent(key: String) {
        if (key in pinned) savePinned(pinned - key)
        if (key in hidden) return
        saveHidden(hidden + key)
    }

    fun unhideRecent(key: String) {
        if (key !in hidden) return
        saveHidden(hidden - key)
    }

    fun clearHiddenRecent() {
        if (hidden.isEmpty()) return
        saveHidden(emptyList())
    }

    private fun order(): List<String> {
        val blocked = hidden.toHashSet()
        val dynamic = scores.entries.sortedByDescending { it.value.second }.map { it.key }.filterNot { it in blocked }
        val keptPinned = pinned.filterNot { it in blocked }
        return if (keptPinned.isEmpty()) dynamic else (keptPinned + dynamic).distinct()
    }

    var settled by mutableIntStateOf(0)
        private set

    fun settle() {
        recent = order()
        settled++
    }

    fun record(key: String) {
        val now = System.currentTimeMillis()
        val score = score(key, now) + 1
        scores[key] = score to now
        prefs.edit { putString(key, "$score,$now") }
    }

    fun score(
        key: String,
        now: Long = System.currentTimeMillis(),
    ): Double {
        val (score, at) = scores[key] ?: return 0.0
        return score * 0.5.pow((now - at).coerceAtLeast(0) / HALF_LIFE)
    }

    fun last(key: String): Long? = scores[key]?.second

    private companion object {
        const val HALF_LIFE = 14 * 24 * 60 * 60 * 1000.0
        const val PINNED_KEY = "recent_pinned"
        const val HIDDEN_KEY = "recent_hidden"
    }
}
