package dev.omalauncher.linux

import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value

object AgentHooks {
    const val HELPER = "/usr/local/bin/omalauncher-agent-status"

    val CLAUDE_EVENTS = listOf("SessionStart", "UserPromptSubmit", "PreToolUse", "PostToolUse", "PermissionRequest", "Notification", "Stop", "SessionEnd")

    val CODEX_EVENTS = listOf("SessionStart", "UserPromptSubmit", "PreToolUse", "PostToolUse", "PermissionRequest", "Stop", "SessionEnd")

    const val AGY_HOOK_NAME = "omalauncher-status"

    private const val QUICK_TIMEOUT = 10
    private const val PERMISSION_TIMEOUT = 330

    fun command(agent: String) = "$HELPER $agent"

    fun merge(
        text: String?,
        agent: String,
        events: List<String>,
    ): String? {
        if (text.isNullOrBlank() && events.isEmpty()) return null
        val root = if (text.isNullOrBlank()) Obj(emptyMap()) else runCatching { Json.parse(text) }.getOrNull() as? Obj ?: return null
        val hooks = root.fields["hooks"]
        if (hooks != null && hooks !is Obj) return null
        val merged = LinkedHashMap<String, Value>()
        for ((event, groups) in (hooks as? Obj)?.fields.orEmpty()) {
            if (groups !is Lst) {
                merged[event] = groups
                continue
            }
            val kept = groups.items.mapNotNull(::withoutOurs)
            if (kept.isNotEmpty() || groups.items.isEmpty()) merged[event] = Lst(kept)
        }
        for (event in events) {
            val existing = merged[event]
            if (existing != null && existing !is Lst) continue
            val timeout = if (event == "PermissionRequest") PERMISSION_TIMEOUT else QUICK_TIMEOUT
            val ours =
                Obj(
                    mapOf(
                        "hooks" to
                            Lst(
                                listOf(
                                    Obj(
                                        mapOf(
                                            "type" to Str("command"),
                                            "command" to Str(command(agent)),
                                            "timeout" to Num(timeout.toDouble()),
                                        ),
                                    ),
                                ),
                            ),
                    ),
                )
            merged[event] = Lst(((existing as? Lst)?.items ?: emptyList()) + ours)
        }
        val fields = LinkedHashMap(root.fields)
        if (merged.isEmpty()) fields.remove("hooks") else fields["hooks"] = Obj(merged)
        val next = Obj(fields)
        if (next == root && !text.isNullOrBlank()) return null
        return pretty(next) + "\n"
    }

    fun mergeAntigravity(
        text: String?,
        install: Boolean,
    ): String? {
        if (text.isNullOrBlank() && !install) return null
        val root = if (text.isNullOrBlank()) Obj(emptyMap()) else runCatching { Json.parse(text) }.getOrNull() as? Obj ?: return null
        val fields = LinkedHashMap(root.fields)
        if (!install) {
            if (fields.remove(AGY_HOOK_NAME) == null) return null
            return pretty(Obj(fields)) + "\n"
        }
        val handler =
            Obj(
                mapOf(
                    "type" to Str("command"),
                    "command" to Str(command("agy")),
                    "timeout" to Num(QUICK_TIMEOUT.toDouble()),
                ),
            )
        val flat = Lst(listOf(handler))
        val grouped = Lst(listOf(Obj(mapOf("matcher" to Str("*"), "hooks" to flat))))
        fields[AGY_HOOK_NAME] =
            Obj(
                mapOf(
                    "SessionStart" to flat,
                    "PreInvocation" to flat,
                    "PreToolUse" to grouped,
                    "PostToolUse" to grouped,
                    "Stop" to flat,
                ),
            )
        val next = Obj(fields)
        if (next == root && !text.isNullOrBlank()) return null
        return pretty(next) + "\n"
    }

    private fun withoutOurs(group: Value): Value? {
        val fields = (group as? Obj)?.fields ?: return group
        val handlers = fields["hooks"] as? Lst ?: return group
        val kept = handlers.items.filter { !isOurs(it) }
        if (kept.size == handlers.items.size) return group
        if (kept.isEmpty()) return null
        return Obj(LinkedHashMap(fields).apply { put("hooks", Lst(kept)) })
    }

    private fun isOurs(handler: Value): Boolean {
        val command = ((handler as? Obj)?.fields?.get("command") as? Str)?.v ?: return false
        return command == HELPER || command.startsWith("$HELPER ")
    }

    fun pretty(
        v: Value,
        indent: String = "",
    ): String =
        when (v) {
            is Obj ->
                if (v.fields.isEmpty()) {
                    "{}"
                } else {
                    val inner = "$indent  "
                    v.fields.entries.joinToString(",\n", "{\n", "\n$indent}") { (k, x) -> inner + Json.write(Str(k)) + ": " + pretty(x, inner) }
                }
            is Lst ->
                if (v.items.isEmpty()) {
                    "[]"
                } else {
                    val inner = "$indent  "
                    v.items.joinToString(",\n", "[\n", "\n$indent]") { inner + pretty(it, inner) }
                }
            else -> Json.write(v) ?: "null"
        }
}
