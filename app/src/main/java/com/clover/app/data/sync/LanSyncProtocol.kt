package com.clover.app.data.sync

import com.clover.app.domain.ActivityNotification
import com.clover.app.domain.CalendarEvent
import com.clover.app.domain.DateIdea
import com.clover.app.domain.ListItem
import com.clover.app.domain.Milestone
import com.clover.app.domain.PartnerRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

@Serializable
data class LanSyncPayload(
    val coupleCode: String,
    val senderRole: PartnerRole,
    val senderName: String = "",
    val senderDeviceId: String = "",
    val senderPort: Int = 0,
    val milestones: List<Milestone> = emptyList(),
    val calendarEvents: List<CalendarEvent> = emptyList(),
    val listItems: List<ListItem> = emptyList(),
    val dateIdeas: List<DateIdea> = emptyList(),
    val notifications: List<ActivityNotification> = emptyList()
)

class LanSyncServer(
    private val onPeerAddressDiscovered: ((String, Int) -> Unit)? = null,
    private val onSyncRequest: suspend (LanSyncPayload) -> Result<LanSyncPayload>
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    val port: Int
        get() = serverSocket?.localPort ?: 0

    val isRunning: Boolean
        get() = serverSocket?.isClosed == false

    fun start(scope: CoroutineScope, bindHost: String? = null, preferredPort: Int = DEFAULT_PORT): Int {
        if (isRunning) return port
        val bindAddr = bindHost?.let { InetAddress.getByName(it) }
        val socket = openServerSocket(bindAddr, preferredPort)
        serverSocket = socket
        val serverJob = SupervisorJob(scope.coroutineContext[Job])
        acceptJob = serverJob
        val serverScope = CoroutineScope(scope.coroutineContext + serverJob + Dispatchers.IO)
        serverScope.launch {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch {
                    runCatching { handleClient(client) }
                }
            }
        }
        return socket.localPort
    }

    private fun openServerSocket(bindAddr: InetAddress?, preferredPort: Int): ServerSocket {
        if (preferredPort > 0) {
            val preferred = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(java.net.InetSocketAddress(bindAddr, preferredPort), 16)
                }
            }.getOrNull()
            if (preferred != null) return preferred
        }
        return ServerSocket().apply {
            reuseAddress = true
            bind(java.net.InetSocketAddress(bindAddr, 0), 16)
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 10_000
            val input = BufferedInputStream(client.getInputStream())
            val output = client.getOutputStream()

            val headerBytes = readUntilHeaderEnd(input) ?: return
            val headerText = headerBytes.toString(StandardCharsets.UTF_8)
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull().orEmpty()
            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0)?.uppercase().orEmpty()
            val path = parts.getOrNull(1).orEmpty()

            if (method == "GET" && path == "/health") {
                writeResponse(output, 200, "OK", """{"status":"ok"}""")
                return
            }

            if (method != "POST" || path != "/sync") {
                writeResponse(output, 404, "Not Found", """{"error":"Not Found"}""")
                return
            }

            val expectsContinue = lines.drop(1).any {
                it.startsWith("Expect:", ignoreCase = true) && it.contains("100-continue", ignoreCase = true)
            }
            if (expectsContinue) {
                output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(StandardCharsets.UTF_8))
                output.flush()
            }

            val contentLength = lines.drop(1)
                .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                ?.substringAfter(':')
                ?.trim()
                ?.toIntOrNull()
                ?: 0

            if (contentLength <= 0 || contentLength > MAX_BODY_BYTES) {
                writeResponse(output, 400, "Bad Request", """{"error":"Invalid payload size"}""")
                return
            }

            val bodyBytes = readExactBytes(input, contentLength) ?: run {
                writeResponse(output, 400, "Bad Request", """{"error":"Incomplete body"}""")
                return
            }

            val incoming = runCatching {
                json.decodeFromString<LanSyncPayload>(bodyBytes.toString(StandardCharsets.UTF_8))
            }.getOrElse {
                writeResponse(output, 400, "Bad Request", """{"error":"Invalid JSON"}""")
                return
            }

            val mergeResult = onSyncRequest(incoming)
            mergeResult.onSuccess { merged ->
                val remoteIp = client.inetAddress?.hostAddress
                if (!remoteIp.isNullOrBlank() && remoteIp != "127.0.0.1" && remoteIp != "::1" && incoming.senderPort in 1..65535) {
                    runCatching { onPeerAddressDiscovered?.invoke(remoteIp, incoming.senderPort) }
                }
                val respJson = json.encodeToString(merged)
                writeResponse(output, 200, "OK", respJson)
            }.onFailure { err ->
                if (err is SecurityException) {
                    writeResponse(output, 403, "Forbidden", """{"error":"Couple code mismatch"}""")
                } else {
                    writeResponse(output, 500, "Internal Server Error", """{"error":"Sync failed"}""")
                }
            }
        }
    }

    private fun readUntilHeaderEnd(input: BufferedInputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        var matched = 0
        while (out.size() < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) return null
            out.write(b)
            matched = when {
                matched == 0 && b == '\r'.code -> 1
                matched == 1 && b == '\n'.code -> 2
                matched == 2 && b == '\r'.code -> 3
                matched == 3 && b == '\n'.code -> 4
                b == '\r'.code -> 1
                else -> 0
            }
            if (matched == 4) return out.toByteArray()
        }
        return null
    }

    private fun readExactBytes(input: BufferedInputStream, length: Int): ByteArray? {
        val buf = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buf, offset, length - offset)
            if (read == -1) return null
            offset += read
        }
        return buf
    }

    private fun writeResponse(output: java.io.OutputStream, status: Int, reason: String, body: String) {
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.UTF_8)
        output.write(headers)
        output.write(bodyBytes)
        output.flush()
    }

    companion object {
        const val DEFAULT_PORT = 47832
        private const val MAX_HEADER_BYTES = 16 * 1024
        private const val MAX_BODY_BYTES = 5 * 1024 * 1024
    }
}

class LanSyncClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun syncWithPeer(
        host: String,
        port: Int,
        localPayload: LanSyncPayload
    ): Result<LanSyncPayload> = withContext(Dispatchers.IO) {
        runCatching {
            val body = json.encodeToString(localPayload).toRequestBody(jsonMedia)
            val request = Request.Builder()
                .url("http://$host:$port/sync")
                .post(body)
                .build()
            client.newCall(request).execute().use { resp ->
                if (resp.code == 403) {
                    throw SecurityException("Couple invite code does not match the other phone.")
                }
                if (!resp.isSuccessful) {
                    error("Partner phone returned HTTP ${resp.code}")
                }
                val respBody = resp.body?.string().orEmpty()
                json.decodeFromString<LanSyncPayload>(respBody)
            }
        }
    }
}
