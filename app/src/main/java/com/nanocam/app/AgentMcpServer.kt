package com.nanocam.app

import android.app.Application
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Local loopback HTTP bridge exposing NanoCam to AI agents.
 *
 *   GET  /health          — unauthenticated liveness probe
 *   POST /mcp             — MCP (JSON-RPC 2.0, Streamable HTTP-style JSON responses)
 *   GET  /v1/tools        — tool descriptors (name/title/description/inputSchema)
 *   POST /v1/invoke       — simple {tool, arguments} endpoint for non-MCP agents
 *
 * Binds 127.0.0.1 only and requires the per-install bearer token (Authorization:
 * Bearer <token>, X-NanoCam-Token: <token>, or ?token=).
 */
class AgentMcpServer(
    private val app: Application,
    private val viewModel: NanoCamViewModel,
) {
    private var serverSocket: ServerSocket? = null
    private var worker: Thread? = null
    private var executor: ExecutorService? = null
    private val registry = AgentToolRegistry(app, viewModel)

    @Volatile private var running = false

    var port: Int = 0
        private set

    fun start() {
        if (running) return
        val loopback = InetAddress.getByName("127.0.0.1")
        var bound: ServerSocket? = null
        var lastError: Throwable? = null
        for (candidate in AgentBridgeConfig.DEFAULT_PORT until AgentBridgeConfig.DEFAULT_PORT + AgentBridgeConfig.PORT_ATTEMPTS) {
            try {
                val socket = ServerSocket()
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(loopback, candidate), 16)
                bound = socket
                port = candidate
                break
            } catch (t: Throwable) {
                lastError = t
            }
        }
        if (bound == null) {
            throw IllegalStateException(
                "本地端口 ${AgentBridgeConfig.DEFAULT_PORT}–${AgentBridgeConfig.DEFAULT_PORT + AgentBridgeConfig.PORT_ATTEMPTS - 1} 均被占用",
                lastError,
            )
        }
        serverSocket = bound
        running = true
        executor = Executors.newCachedThreadPool { r ->
            Thread(r, "nanocam-agent-http").apply { isDaemon = true }
        }
        worker = Thread({ acceptLoop(bound) }, "nanocam-agent-bridge").apply {
            isDaemon = true
            start()
        }
        Log.i(TAG, "Agent bridge listening on http://127.0.0.1:$port/mcp (${AgentToolRegistry.toolCount()} tools)")
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { executor?.shutdownNow() }
        executor = null
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running && !socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (e: SocketException) {
                break
            } catch (t: Throwable) {
                if (running) Log.w(TAG, "Agent bridge accept failed: ${t.message}")
                continue
            }
            runCatching { executor?.execute { handleClient(client) } }
                .onFailure { runCatching { client.close() } }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            runCatching {
                client.soTimeout = 30_000
                val input = BufferedInputStream(client.getInputStream())
                val output = client.getOutputStream()
                val requestLine = readLine(input) ?: return@use
                val parts = requestLine.split(" ").filter { it.isNotEmpty() }
                if (parts.size < 2) {
                    respondJson(output, 400, JSONObject().put("error", "bad request"))
                    return@use
                }
                val method = parts[0].uppercase()
                val target = parts[1]
                val path = target.substringBefore('?')
                val query = parseQuery(target.substringAfter('?', ""))
                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                    }
                    if (headers.size > 100) break
                }
                val length = headers["content-length"]?.toIntOrNull() ?: 0
                if (length > MAX_BODY_BYTES) {
                    respondJson(output, 413, JSONObject().put("error", "request body too large (max 16 MB)"))
                    return@use
                }
                val body = if (length > 0) readExactly(input, length) else ByteArray(0)

                if (method == "GET" && path == "/health") {
                    respondJson(
                        output,
                        200,
                        JSONObject()
                            .put("ok", true)
                            .put("service", "nanocam-agent-bridge")
                            .put("app", "NanoCam")
                            .put("version", APP_VERSION),
                    )
                    return@use
                }

                if (!isAuthorized(headers, query)) {
                    respondJson(
                        output,
                        401,
                        JSONObject().put("error", "unauthorized").put("hint", "Send Authorization: Bearer <token> from NanoCam Settings → Agent 接入"),
                        extraHeaders = mapOf("WWW-Authenticate" to "Bearer realm=\"NanoCam\""),
                    )
                    return@use
                }

                when {
                    method == "GET" && (path == "/v1/tools" || path == "/mcp/tools") -> {
                        respondJson(output, 200, JSONObject().put("tools", toolsJson()))
                    }
                    method == "POST" && path == "/v1/invoke" -> {
                        val response = handleInvoke(String(body, Charsets.UTF_8))
                        respondJson(output, 200, response)
                    }
                    method == "POST" && (path == "/mcp" || path == "/v1/mcp") -> {
                        val raw = String(body, Charsets.UTF_8).trim()
                        if (raw.isEmpty()) {
                            respondJson(output, 400, JSONObject().put("error", "empty body"))
                            return@use
                        }
                        val parsed = runCatching { parseJsonValue(raw) }.getOrNull()
                        if (parsed == null) {
                            respondJson(output, 200, rpcError(null, -32700, "Parse error"))
                            return@use
                        }
                        when (parsed) {
                            is JSONArray -> {
                                val responses = JSONArray()
                                for (index in 0 until parsed.length()) {
                                    val item = parsed.opt(index)
                                    if (item is JSONObject) {
                                        runBlocking { handleRpc(item) }?.let { responses.put(it) }
                                    }
                                }
                                if (responses.length() == 0) respondEmpty(output, 202) else respondJson(output, 200, responses)
                            }
                            is JSONObject -> {
                                val response = runBlocking { handleRpc(parsed) }
                                if (response == null) respondEmpty(output, 202) else respondJson(output, 200, response)
                            }
                            else -> respondJson(output, 200, rpcError(null, -32600, "Invalid Request"))
                        }
                    }
                    method == "OPTIONS" -> {
                        respondEmpty(output, 204)
                    }
                    else -> respondJson(output, 404, JSONObject().put("error", "not found"))
                }
            }.onFailure { t ->
                if (running) Log.w(TAG, "Agent bridge request failed: ${t.message}")
                runCatching { respondJson(client.getOutputStream(), 500, JSONObject().put("error", "internal error")) }
            }
        }
    }

    private fun handleInvoke(rawBody: String): JSONObject {
        return try {
            val obj = JSONObject(rawBody)
            val toolName = obj.optString("tool").ifBlank { obj.optString("name") }
            if (toolName.isBlank()) throw AgentToolException("缺少 tool 字段")
            val args = obj.optJSONObject("arguments") ?: obj.optJSONObject("args") ?: JSONObject()
            val result = runBlocking { registry.call(toolName, args) }
            JSONObject().put("ok", true).put("result", result)
        } catch (ce: CancellationException) {
            JSONObject().put("ok", false).put("error", "cancelled")
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: t.javaClass.simpleName)
        }
    }

    private suspend fun handleRpc(request: JSONObject): JSONObject? {
        val id = request.opt("id")?.takeUnless { it == JSONObject.NULL }
        val method = request.optString("method")
        val isNotification = !request.has("id") || method.startsWith("notifications/")
        if (isNotification) return null

        fun success(result: Any): JSONObject = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id ?: JSONObject.NULL)
            .put("result", result)

        fun failure(code: Int, message: String): JSONObject = rpcError(id, code, message)

        return try {
            when (method) {
                "initialize" -> {
                    val requested = request.optJSONObject("params")?.optString("protocolVersion").orEmpty()
                    val protocol = if (requested in SUPPORTED_PROTOCOL_VERSIONS) requested else "2025-03-26"
                    success(
                        JSONObject()
                            .put("protocolVersion", protocol)
                            .put("capabilities", JSONObject().put("tools", JSONObject().put("listChanged", false)))
                            .put(
                                "serverInfo",
                                JSONObject()
                                    .put("name", "nanocam")
                                    .put("title", "NanoCam Camera Agent")
                                    .put("version", APP_VERSION),
                            )
                            .put("instructions", MCP_INSTRUCTIONS),
                    )
                }
                "ping" -> success(JSONObject())
                "tools/list" -> success(JSONObject().put("tools", toolsJson()))
                "resources/list" -> success(JSONObject().put("resources", JSONArray()))
                "prompts/list" -> success(JSONObject().put("prompts", JSONArray()))
                "tools/call" -> {
                    val params = request.optJSONObject("params")
                    val toolName = params?.optString("name").orEmpty()
                    if (toolName.isBlank()) {
                        failure(-32602, "tools/call requires params.name")
                    } else {
                        val args = params?.optJSONObject("arguments") ?: JSONObject()
                        try {
                            val result = registry.call(toolName, args)
                            success(
                                JSONObject()
                                    .put(
                                        "content",
                                        JSONArray().put(
                                            JSONObject().put("type", "text").put("text", result.toString(2)),
                                        ),
                                    )
                                    .put("structuredContent", result)
                                    .put("isError", false),
                            )
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            val message = t.message ?: t.javaClass.simpleName
                            success(
                                JSONObject()
                                    .put(
                                        "content",
                                        JSONArray().put(
                                            JSONObject().put("type", "text").put("text", "错误：$message"),
                                        ),
                                    )
                                    .put("structuredContent", JSONObject().put("error", message))
                                    .put("isError", true),
                            )
                        }
                    }
                }
                else -> failure(-32601, "Method not found: $method")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "MCP method $method failed: ${t.message}")
            failure(-32603, t.message ?: "Internal error")
        }
    }

    private fun rpcError(id: Any?, code: Int, message: String): JSONObject = JSONObject()
        .put("jsonrpc", "2.0")
        .put("id", id ?: JSONObject.NULL)
        .put(
            "error",
            JSONObject().put("code", code).put("message", message),
        )

    private fun toolsJson(): JSONArray {
        val array = JSONArray()
        registry.tools.forEach { tool ->
            array.put(
                JSONObject()
                    .put("name", tool.name)
                    .put("title", tool.title)
                    .put("description", tool.description)
                    .put("inputSchema", tool.inputSchema),
            )
        }
        return array
    }

    private fun isAuthorized(headers: Map<String, String>, query: Map<String, String>): Boolean {
        val expected = viewModel.agentToken()
        if (expected.isBlank()) return false
        val bearer = headers["authorization"]?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()
        val headerToken = headers["x-nanocam-token"]?.trim()
        val queryToken = query["token"]?.trim()
        return constantTimeEquals(bearer, expected) || constantTimeEquals(headerToken, expected) || constantTimeEquals(queryToken, expected)
    }

    private fun constantTimeEquals(a: String?, b: String): Boolean {
        if (a == null) return false
        val x = a.toByteArray(Charsets.UTF_8)
        val y = b.toByteArray(Charsets.UTF_8)
        if (x.size != y.size) return false
        var diff = 0
        for (i in x.indices) diff = diff or (x[i].toInt() xor y[i].toInt())
        return diff == 0
    }

    private fun parseJsonValue(raw: String): Any? {
        return if (raw.startsWith("[")) JSONArray(raw) else JSONObject(raw)
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val result = mutableMapOf<String, String>()
        query.split('&').forEach { pair ->
            if (pair.isEmpty()) return@forEach
            val key = URLDecoder.decode(pair.substringBefore('='), "UTF-8")
            val value = URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
            result[key] = value
        }
        return result
    }

    private fun readLine(input: InputStream, limit: Int = 64 * 1024): String? {
        val out = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b < 0) {
                return if (out.size() == 0) null else out.toString("UTF-8")
            }
            if (b == '\n'.code) {
                val bytes = out.toByteArray()
                val len = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.UTF_8)
            }
            if (out.size() >= limit) return out.toString("UTF-8")
            out.write(b)
            prev = b
        }
    }

    private fun readExactly(input: InputStream, length: Int): ByteArray {
        val bytes = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(bytes, offset, length - offset)
            if (read < 0) break
            offset += read
        }
        return if (offset == length) bytes else bytes.copyOf(offset)
    }

    private fun respondJson(
        output: OutputStream,
        status: Int,
        body: Any,
        extraHeaders: Map<String, String> = emptyMap(),
    ) {
        val text = (body as? String) ?: body.toString()
        val bytes = text.toByteArray(Charsets.UTF_8)
        val reason = when (status) {
            200 -> "OK"
            202 -> "Accepted"
            204 -> "No Content"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            413 -> "Payload Too Large"
            else -> "Internal Server Error"
        }
        val head = StringBuilder()
            .append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            .append("Content-Type: application/json; charset=utf-8\r\n")
            .append("Content-Length: ").append(bytes.size).append("\r\n")
            .append("Cache-Control: no-store\r\n")
            .append("Connection: close\r\n")
        extraHeaders.forEach { (k, v) -> head.append(k).append(": ").append(v).append("\r\n") }
        head.append("\r\n")
        output.write(head.toString().toByteArray(Charsets.US_ASCII))
        if (status != 204) output.write(bytes)
        output.flush()
    }

    private fun respondEmpty(output: OutputStream, status: Int) {
        val reason = if (status == 202) "Accepted" else "No Content"
        val head = "HTTP/1.1 $status $reason\r\nContent-Length: 0\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        output.write(head.toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    companion object {
        private const val TAG = "NanoCamAgent"
        const val APP_VERSION = "1.1.0"
        private const val MAX_BODY_BYTES = 16_000_000

        private val SUPPORTED_PROTOCOL_VERSIONS = setOf(
            "2024-11-05",
            "2025-03-26",
            "2025-06-18",
            "2025-11-25",
        )

        private val MCP_INSTRUCTIONS =
            "NanoCam is an Android camera app with Nano Banana 3 AI photo editing, Darkroom film/LUT grading and a Photo Coach. " +
                "Typical workflow: app.open({screen:'camera'}) → camera.status → optional camera.configure / camera.set_pro → camera.capture → " +
                "ai.edit (Nano Banana 3, costs money via OpenRouter) or looks.apply (free, on-device film/LUT) → works.export to Pictures/NanoCam. " +
                "For free colour grading of an existing work call looks.apply with workId. Camera tools require the Camera screen to be open. " +
                "Ask the user before spending credits on ai.edit unless they already requested an edit. Never fabricate results; report tool errors as-is."
    }
}
