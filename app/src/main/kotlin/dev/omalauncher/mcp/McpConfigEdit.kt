package dev.omalauncher.mcp

object McpConfigEdit {
    sealed interface Result {
        data class Write(
            val text: String,
        ) : Result

        data object Present : Result

        data class Unreadable(
            val why: String,
        ) : Result
    }

    fun json(
        text: String?,
        section: String,
        name: String,
        entry: String,
    ): Result {
        if (text.isNullOrBlank()) return Result.Write("{\n  ${quote(section)}: {\n    ${quote(name)}: $entry\n  }\n}\n")
        val root =
            try {
                JsonScan(text).document()
            } catch (e: IllegalArgumentException) {
                return Result.Unreadable(e.message.orEmpty())
            }
        val servers = root.members.firstOrNull { it.key == section } ?: return Result.Write(insert(text, root, section, "{\n    ${quote(name)}: $entry\n  }", 1))
        val obj = servers.obj ?: return Result.Unreadable("$section isn't an object")
        if (obj.members.any { it.key == name }) return Result.Present
        return Result.Write(insert(text, obj, name, entry, 2))
    }

    fun toml(
        text: String?,
        name: String,
        entry: String,
    ): Result {
        val table = "$TOML_SECTION.$name"
        var header = ""
        var multiline: String? = null
        for (raw in text.orEmpty().lines()) {
            val line = raw.trim()
            multiline?.let { q ->
                if (line.split(q).size % 2 == 0) multiline = null
                continue
            }
            for (q in listOf("\"\"\"", "'''")) if (line.split(q).size % 2 == 0) multiline = q
            if (line.startsWith("[")) {
                header = bareKey(line.removePrefix("[[").removePrefix("[").substringBefore("]"))
                if (header == table || header.startsWith("$table.")) return Result.Present
                continue
            }
            val key = line.substringBefore('=').takeIf { '=' in line && !line.startsWith("#") }?.let(::bareKey) ?: continue
            val full = if (header.isEmpty()) key else "$header.$key"
            if (full == table || full.startsWith("$table.")) return Result.Present
            if (full == TOML_SECTION) return Result.Unreadable("$TOML_SECTION is an inline table")
        }
        val base = text.orEmpty().let { if (it.isEmpty() || it.endsWith("\n")) it else "$it\n" }
        return Result.Write(base + (if (base.isBlank()) "" else "\n") + "[$table]\n$entry\n")
    }

    private const val TOML_SECTION = "mcp_servers"

    private fun bareKey(key: String) = key.split('.').joinToString(".") { it.trim().trim('"', '\'') }

    private fun insert(
        text: String,
        obj: JsonScan.Obj,
        key: String,
        value: String,
        depth: Int,
    ): String {
        val indent = "  ".repeat(depth)
        val member = "\n$indent${quote(key)}: $value"
        val after = if (obj.members.isEmpty()) "\n" + "  ".repeat(depth - 1) else ","
        return text.substring(0, obj.open + 1) + member + after + text.substring(obj.open + 1)
    }

    fun quote(s: String) =
        buildString {
            append('"')
            for (c in s) {
                when (c) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
                }
            }
            append('"')
        }

    private class JsonScan(
        private val s: String,
    ) {
        class Member(
            val key: String,
            val obj: Obj?,
        )

        class Obj(
            val open: Int,
            val members: List<Member>,
        )

        private var i = 0

        private fun fail(message: String): Nothing = throw IllegalArgumentException("$message at character $i")

        fun document(): Obj {
            gaps()
            if (s.getOrNull(i) != '{') fail("not a JSON object")
            val root = obj(0)
            gaps()
            if (i < s.length) fail("trailing text")
            return root
        }

        private fun gaps() {
            while (i < s.length) {
                when {
                    s[i].isWhitespace() -> i++
                    s.startsWith("//", i) -> while (i < s.length && s[i] != '\n') i++
                    s.startsWith("/*", i) -> i = s.indexOf("*/", i + 2).takeIf { it >= 0 }?.plus(2) ?: fail("unterminated comment")
                    else -> return
                }
            }
        }

        private fun obj(depth: Int): Obj {
            if (depth > MAX_DEPTH) fail("nested too deeply")
            val open = i++
            val members = ArrayList<Member>()
            while (true) {
                gaps()
                when (s.getOrNull(i)) {
                    '}' -> {
                        i++
                        return Obj(open, members)
                    }
                    '"' -> {
                        val key = string()
                        gaps()
                        if (s.getOrNull(i++) != ':') fail("expected ':'")
                        gaps()
                        members += Member(key, if (s.getOrNull(i) == '{') obj(depth + 1) else value(depth + 1).let { null })
                        gaps()
                        when (s.getOrNull(i)) {
                            ',' -> i++
                            '}' -> Unit
                            else -> fail("expected ',' or '}'")
                        }
                    }
                    else -> fail("expected a key")
                }
            }
        }

        private fun value(depth: Int) {
            if (depth > MAX_DEPTH) fail("nested too deeply")
            when (val c = s.getOrNull(i) ?: fail("unexpected end")) {
                '{' -> obj(depth)
                '"' -> string()
                '[' -> {
                    i++
                    while (true) {
                        gaps()
                        if (s.getOrNull(i) == ']') {
                            i++
                            return
                        }
                        value(depth + 1)
                        gaps()
                        when (s.getOrNull(i)) {
                            ',' -> i++
                            ']' -> Unit
                            else -> fail("expected ',' or ']'")
                        }
                    }
                }
                else -> {
                    if (c != '-' && !c.isLetterOrDigit()) fail("unexpected '$c'")
                    val start = i
                    while (i < s.length && (s[i].isLetterOrDigit() || s[i] in "+-.")) i++
                    val word = s.substring(start, i)
                    if (word !in listOf("true", "false", "null") && word.toDoubleOrNull() == null) fail("unexpected '$word'")
                }
            }
        }

        private fun string(): String {
            i++
            val out = StringBuilder()
            while (true) {
                when (val c = s.getOrNull(i++) ?: fail("unterminated string")) {
                    '"' -> return out.toString()
                    '\\' -> {
                        when (val e = s.getOrNull(i++) ?: fail("unterminated string")) {
                            'u' -> {
                                out.append(s.substring(i, (i + 4).coerceAtMost(s.length)).toIntOrNull(16)?.toChar() ?: fail("bad escape"))
                                i += 4
                            }
                            'n' -> appendChar(out, '\n')
                            't' -> appendChar(out, '\t')
                            'r' -> appendChar(out, '\r')
                            'b' -> appendChar(out, '\b')
                            'f' -> appendChar(out, '\u000c')
                            else -> out.append(e)
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun appendChar(
            sb: StringBuilder,
            c: Char,
        ) {
            sb.append(c)
        }

        private companion object {
            const val MAX_DEPTH = 256
        }
    }
}
