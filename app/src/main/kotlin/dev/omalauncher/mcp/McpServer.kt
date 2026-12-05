package dev.omalauncher.mcp

import android.util.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

class McpTool(
    val name: String,
    val description: String,
    val inputSchema: JSONObject,
    val readOnly: Boolean = false,
    val run: (JSONObject) -> Any,
)

class ToolError(
    message: String,
) : Exception(message)

class McpServer(
    private val tools: List<McpTool>,
    private val version: String,
    private val instructions: String,
) {
    private val byName = tools.associateBy { it.name }

    fun serve(
        input: InputStream,
        output: OutputStream,
        maxLine: Int = MAX_LINE,
    ) {
        val reader = BufferedInputStream(input)
        val line = ByteArrayOutputStream()
        var tooLong = false
        while (true) {
            val b = reader.read()
            if (b != -1 && b != '\n'.code) {
                if (line.size() < maxLine) line.write(b) else tooLong = true
                continue
            }
            val text = line.toString(Charsets.UTF_8.name()).trim()
            line.reset()
            val answer = if (tooLong) error(null, PARSE_ERROR, "message over ${maxLine shr 20} MB") else text.takeIf { it.isNotEmpty() }?.let(::handle)
            tooLong = false
            if (answer != null) {
                output.write((answer + "\n").toByteArray())
                output.flush()
            }
            if (b == -1) return
        }
    }

    fun handle(line: String): String? {
        val message =
            try {
                JSONObject(line)
            } catch (e: JSONException) {
                val batch = line.trimStart().startsWith("[")
                return error(null, if (batch) INVALID_REQUEST else PARSE_ERROR, if (batch) "batches aren't supported" else "not JSON: ${e.message}")
            }
        val id = message.opt("id")?.takeIf { it != JSONObject.NULL }
        val method = message.opt("method") as? String
        if (method == null) return if (id != null && !message.has("result") && !message.has("error")) error(id, INVALID_REQUEST, "no method") else null
        if (id == null) return null
        if (id !is String && id !is Number) return error(null, INVALID_REQUEST, "id must be a string or a number")
        val params = message.opt("params") as? JSONObject ?: JSONObject()
        return when (method) {
            "initialize" -> result(id, initialize(params))
            "ping" -> result(id, JSONObject())
            "tools/list" -> result(id, JSONObject().put("tools", JSONArray(tools.map(::describe))))
            "tools/call" -> {
                val name = params.opt("name") as? String ?: return error(id, INVALID_PARAMS, "tools/call needs the tool's name")
                val tool = byName[name] ?: return error(id, INVALID_PARAMS, "no tool named $name; see tools/list")
                result(id, call(tool, params.opt("arguments") as? JSONObject ?: JSONObject()))
            }
            else -> error(id, METHOD_NOT_FOUND, "no method $method")
        }
    }

    private fun initialize(params: JSONObject): JSONObject {
        val asked = params.opt("protocolVersion") as? String
        return JSONObject()
            .put("protocolVersion", if (asked in VERSIONS) asked else VERSIONS.first())
            .put("capabilities", JSONObject().put("tools", JSONObject().put("listChanged", false)))
            .put("serverInfo", JSONObject().put("name", NAME).put("version", version))
            .put("instructions", instructions)
    }

    private fun describe(tool: McpTool): JSONObject =
        JSONObject()
            .put("name", tool.name)
            .put("description", tool.description)
            .put("inputSchema", tool.inputSchema)
            .put("annotations", JSONObject().put("readOnlyHint", tool.readOnly))

    private fun call(
        tool: McpTool,
        args: JSONObject,
    ): JSONObject {
        validate(tool.inputSchema, args)?.let { return toolResult(it, isError = true) }
        return try {
            val out = tool.run(args)
            val text =
                when (out) {
                    is JSONObject -> out.toString(2)
                    is JSONArray -> out.toString(2)
                    else -> out.toString()
                }
            toolResult(text, isError = false)
        } catch (e: ToolError) {
            toolResult(e.message ?: "tool error", isError = true)
        } catch (e: Exception) {
            Log.w(TAG, "tool ${tool.name} failed", e)
            toolResult(e.message ?: e.toString(), isError = true)
        }
    }

    private fun validate(
        schema: JSONObject,
        args: JSONObject,
    ): String? {
        val required = schema.optJSONArray("required")
        if (required != null) {
            for (i in 0 until required.length()) {
                val k = required.getString(i)
                if (!args.has(k) || args.isNull(k)) return "missing required argument '$k'"
            }
        }
        val props = schema.optJSONObject("properties") ?: return null
        val keys = args.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val expected = props.optJSONObject(k)?.optString("type").orEmpty()
            val v = args.opt(k)
            if (v == null || v == JSONObject.NULL) continue
            val ok =
                when (expected) {
                    "string" -> v is String
                    "boolean" -> v is Boolean
                    "integer" -> v is Int || v is Long
                    "number" -> v is Number
                    "object" -> v is JSONObject
                    "array" -> v is JSONArray
                    else -> true
                }
            if (!ok) return "argument '$k' must be $expected"
        }
        return null
    }

    private fun toolResult(
        text: String,
        isError: Boolean,
    ): JSONObject =
        JSONObject()
            .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))
            .put("isError", isError)

    private fun result(
        id: Any,
        value: JSONObject,
    ): String = JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", value).toString()

    private fun error(
        id: Any?,
        code: Int,
        message: String,
    ): String =
        JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id ?: JSONObject.NULL)
            .put("error", JSONObject().put("code", code).put("message", message))
            .toString()

    companion object {
        const val NAME = "omalauncher"
        private const val TAG = "mcp"
        private const val MAX_LINE = 4 shl 20
        private const val PARSE_ERROR = -32700
        private const val INVALID_REQUEST = -32600
        private const val METHOD_NOT_FOUND = -32601
        private const val INVALID_PARAMS = -32602
        val VERSIONS = listOf("2025-06-18", "2025-03-26", "2024-11-05")
    }
}
