package dev.omalauncher.mcp

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpTest {
    @Test fun handlesInitializeListAndToolCalls() {
        val server =
            McpServer(
                tools =
                    listOf(
                        McpTool(
                            "echo",
                            "Echoes input",
                            JSONObject().put("type", "object").put("properties", JSONObject().put("msg", JSONObject().put("type", "string"))).put("required", org.json.JSONArray(listOf("msg"))),
                            readOnly = true,
                        ) { it.getString("msg") },
                    ),
                version = "1.16.0",
                instructions = "test",
            )
        val init = JSONObject(server.handle("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""")!!)
        assertEquals("2025-06-18", init.getJSONObject("result").getString("protocolVersion"))
        assertNull(server.handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))
        val call = JSONObject(server.handle("""{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"echo","arguments":{"msg":"hi"}}}""")!!)
        val res = call.getJSONObject("result")
        assertFalse(res.getBoolean("isError"))
        assertEquals("hi", res.getJSONArray("content").getJSONObject(0).getString("text"))
        val bad = JSONObject(server.handle("""{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"echo","arguments":{}}}""")!!)
        assertTrue(bad.getJSONObject("result").getBoolean("isError"))
    }

    @Test fun editsJsonJsoncAndTomlSafely() {
        val jsonc = "{\n  // comment\n  \"theme\": \"dark\",\n}\n"
        val r1 = McpConfigEdit.json(jsonc, "mcpServers", "omalauncher", """{"command":"omalauncher-mcp"}""") as McpConfigEdit.Result.Write
        assertTrue(r1.text.contains("// comment"))
        assertTrue(r1.text.contains("omalauncher-mcp"))
        assertEquals(McpConfigEdit.Result.Present, McpConfigEdit.json(r1.text, "mcpServers", "omalauncher", """{"command":"omalauncher-mcp"}"""))

        val t1 = McpConfigEdit.toml("model = \"gpt-5\"\n", "omalauncher", "command = \"omalauncher-mcp\"") as McpConfigEdit.Result.Write
        assertTrue(t1.text.contains("[mcp_servers.omalauncher]"))
        assertEquals(McpConfigEdit.Result.Present, McpConfigEdit.toml(t1.text, "omalauncher", "command = \"omalauncher-mcp\""))
    }
}
