package com.anistation.tv.crash

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

data class CrashLogServerState(
    val isRunning: Boolean = false,
    val url: String = "",
    val error: String? = null,
)

/**
 * Minimal self-contained LAN HTTP server for downloading a crash log from the TV to a phone via QR.
 * Intentionally has zero dependencies on [com.anistation.tv.AniStationApp], Room, or repositories
 * so it runs safely inside the isolated `:crash` process.
 */
class CrashLogServer(
    private val reportText: String,
    private val summary: String,
    private val fileName: String = "anistation-crash.txt",
    private val bindHostOverride: String? = null,
    private val portOverride: Int = 0,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val _state = MutableStateFlow(CrashLogServerState())
    val state: StateFlow<CrashLogServerState> = _state.asStateFlow()

    val localPort: Int
        get() = serverSocket?.localPort ?: -1

    fun start() {
        if (acceptJob?.isActive == true) return
        acceptJob = scope.launch {
            try {
                val host = bindHostOverride ?: findLocalIpv4Address()
                if (host.isNullOrBlank()) {
                    _state.value = CrashLogServerState(
                        isRunning = false,
                        error = "Не найден локальный Wi-Fi адрес ТВ. Проверьте подключение к сети.",
                    )
                    return@launch
                }

                val socket = ServerSocket(portOverride)
                serverSocket = socket
                val url = "http://$host:${socket.localPort}/"
                _state.value = CrashLogServerState(
                    isRunning = true,
                    url = url,
                    error = null,
                )

                while (isActive && !socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    launch { handleClient(client) }
                }
            } catch (e: Exception) {
                if (serverSocket?.isClosed != true) {
                    _state.value = CrashLogServerState(
                        isRunning = false,
                        error = "Не удалось запустить сервер: ${e.message ?: "ошибка сети"}",
                    )
                }
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = CrashLogServerState(isRunning = false)
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 5_000
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine()?.trim().orEmpty()
            if (requestLine.isEmpty()) return

            // Drain headers
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
            }

            val parts = requestLine.split(' ')
            val method = parts.getOrNull(0).orEmpty().uppercase()
            val rawPath = parts.getOrNull(1).orEmpty().substringBefore('?')

            val out = client.getOutputStream()
            when {
                method == "GET" && (rawPath == "/" || rawPath == "/index.html") -> {
                    writeResponse(
                        out = out,
                        status = "200 OK",
                        contentType = "text/html; charset=utf-8",
                        body = renderHtmlPage(),
                    )
                }

                method == "GET" && rawPath == "/crash.txt" -> {
                    val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    writeResponse(
                        out = out,
                        status = "200 OK",
                        contentType = "text/plain; charset=utf-8",
                        extraHeaders = listOf("Content-Disposition: attachment; filename=\"$safeName\""),
                        body = reportText,
                    )
                }

                else -> {
                    writeResponse(
                        out = out,
                        status = "404 Not Found",
                        contentType = "text/plain; charset=utf-8",
                        body = "Not found",
                    )
                }
            }
        }
    }

    private fun writeResponse(
        out: java.io.OutputStream,
        status: String,
        contentType: String,
        extraHeaders: List<String> = emptyList(),
        body: String,
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 ").append(status).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            extraHeaders.forEach { append(it).append("\r\n") }
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun renderHtmlPage(): String {
        val escapedSummary = escapeHtml(summary)
        val escapedReport = escapeHtml(reportText)
        return """
            <!DOCTYPE html>
            <html lang="ru">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>AniStation TV — Отчёт о сбое</title>
              <style>
                body { margin:0; font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif; background:#090B12; color:#F8FAFC; padding:20px; }
                .card { max-width:720px; margin:0 auto; background:#121624; border:1px solid #252E47; border-radius:18px; padding:22px; }
                h1 { margin:0 0 8px; font-size:21px; color:#FF4D6D; }
                p { margin:0 0 14px; color:#94A3B8; font-size:14px; line-height:1.5; }
                .summary { background:#181E30; border:1px solid #2E3752; border-radius:12px; padding:12px 14px; font-family:ui-monospace,monospace; font-size:13px; color:#FCA5A5; word-break:break-word; margin-bottom:16px; }
                .actions { display:flex; gap:10px; flex-wrap:wrap; margin-bottom:16px; }
                .btn { display:inline-block; text-decoration:none; padding:12px 18px; border-radius:12px; border:none; background:#FF4D6D; color:#fff; font-size:15px; font-weight:700; cursor:pointer; }
                .btn-sec { padding:12px 18px; border-radius:12px; border:1px solid #2E3752; background:#181E30; color:#F8FAFC; font-size:15px; font-weight:600; cursor:pointer; }
                pre { background:#0B0E17; border:1px solid #1E253B; border-radius:12px; padding:14px; font-size:12px; line-height:1.45; color:#CBD5E1; overflow:auto; max-height:55vh; white-space:pre-wrap; word-break:break-word; }
              </style>
            </head>
            <body>
              <div class="card">
                <h1>AniStation TV — Отчёт о сбое</h1>
                <p>Скачайте файл или скопируйте текст, чтобы приложить его к описанию проблемы.</p>
                <div class="summary">$escapedSummary</div>
                <div class="actions">
                  <a class="btn" href="/crash.txt" download>Скачать лог (.txt)</a>
                  <button class="btn-sec" id="copyBtn" onclick="copyLog()">Скопировать текст</button>
                </div>
                <pre id="logContent">$escapedReport</pre>
              </div>
              <script>
                function copyLog() {
                  var text = document.getElementById('logContent').innerText;
                  if (navigator.clipboard && navigator.clipboard.writeText) {
                    navigator.clipboard.writeText(text).then(function() {
                      document.getElementById('copyBtn').innerText = 'Скопировано ✓';
                    });
                  }
                }
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    companion object {
        internal fun escapeHtml(raw: String): String = raw
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")

        private fun findLocalIpv4Address(): String? {
            val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull() ?: return null
            val candidates = mutableListOf<String>()
            while (interfaces.hasMoreElements()) {
                val ni = interfaces.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                val addrs = ni.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return ip
                        }
                        candidates.add(ip)
                    }
                }
            }
            return candidates.firstOrNull()
        }
    }
}
