package com.anistation.tv.auth

import android.graphics.Bitmap
import android.graphics.Color
import com.anistation.tv.domain.model.YummyAccount
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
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
import java.net.URLDecoder

data class CompanionServerState(
    val isRunning: Boolean = false,
    val url: String = "",
    val statusMessage: String = "",
    val error: String? = null,
)

/**
 * Pure-Kotlin local LAN HTTP server for TV QR-code companion login.
 * The user scans the QR code on their phone (connected to the same Wi-Fi),
 * enters their YummyAnime login/password or Bearer token on the phone screen,
 * and the TV logs in automatically without painful D-pad typing.
 */
class CompanionAuthServer(
    private val onCredentialsLogin: suspend (login: String, password: String, appToken: String?) -> Result<YummyAccount>,
    private val onTokenLogin: suspend (bearerToken: String, appToken: String?) -> Result<YummyAccount>,
    private val onAuthSuccess: (YummyAccount) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val _state = MutableStateFlow(CompanionServerState())
    val state: StateFlow<CompanionServerState> = _state.asStateFlow()

    fun start() {
        if (_state.value.isRunning) return
        acceptJob = scope.launch {
            try {
                val ip = findLocalIpv4Address() ?: "127.0.0.1"
                val socket = runCatching { ServerSocket(8765) }.getOrElse { ServerSocket(0) }
                serverSocket = socket
                val url = "http://$ip:${socket.localPort}"
                _state.value = CompanionServerState(
                    isRunning = true,
                    url = url,
                    statusMessage = "Отсканируйте QR-код телефоном в той же Wi-Fi сети",
                )

                while (isActive && !socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    launch { handleClient(client) }
                }
            } catch (e: Exception) {
                _state.value = CompanionServerState(
                    isRunning = false,
                    error = "Не удалось запустить локальный сервер входа: ${e.message}",
                )
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = CompanionServerState()
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 10_000
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0) ?: "GET"
            val path = parts.getOrNull(1) ?: "/"

            var contentLength = 0
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }

            if (method == "POST" && path.startsWith("/auth")) {
                val buffer = CharArray(contentLength.coerceIn(0, 16_384))
                var read = 0
                while (read < buffer.size) {
                    val r = reader.read(buffer, read, buffer.size - read)
                    if (r == -1) break
                    read += r
                }
                val form = parseFormUrlEncoded(String(buffer, 0, read))
                val mode = form["mode"] ?: "password"
                val appToken = form["app_token"]?.trim()?.takeIf { it.isNotBlank() }

                _state.value = _state.value.copy(statusMessage = "Выполняется вход в YummyAnime...")

                val result = if (mode == "token") {
                    onTokenLogin(form["bearer_token"].orEmpty(), appToken)
                } else {
                    onCredentialsLogin(form["login"].orEmpty(), form["password"].orEmpty(), appToken)
                }

                result.onSuccess { account ->
                    _state.value = _state.value.copy(
                        statusMessage = "Успешный вход: ${account.nickname}!",
                        error = null,
                    )
                    writeHtmlResponse(
                        client,
                        200,
                        renderResultPage(
                            success = true,
                            title = "Аккаунт подключён!",
                            message = "Вы вошли как ${account.nickname}. Можете закрыть эту страницу и продолжить просмотр на Яндекс ТВ Станции.",
                        ),
                    )
                    onAuthSuccess(account)
                }.onFailure { err ->
                    val errText = err.message ?: "Ошибка авторизации"
                    _state.value = _state.value.copy(statusMessage = errText, error = errText)
                    writeHtmlResponse(
                        client,
                        200,
                        renderResultPage(
                            success = false,
                            title = "Не удалось войти",
                            message = errText,
                        ),
                    )
                }
            } else {
                writeHtmlResponse(client, 200, renderLoginPage())
            }
        }
    }

    private fun parseFormUrlEncoded(body: String): Map<String, String> {
        if (body.isBlank()) return emptyMap()
        return body.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
            val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            k to v
        }.toMap()
    }

    private fun writeHtmlResponse(socket: Socket, statusCode: Int, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $statusCode OK\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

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

    private fun renderLoginPage(): String = """
        <!DOCTYPE html>
        <html lang="ru">
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0" />
          <title>AniStation — Вход в YummyAnime</title>
          <style>
            body { margin:0; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; background:#0B0D14; color:#F8FAFC; display:flex; justify-content:center; padding:24px; }
            .card { width:100%; max-width:440px; background:#141824; border:1px solid #262E45; border-radius:20px; padding:24px; box-shadow:0 20px 50px rgba(0,0,0,.5); }
            h1 { margin:0 0 6px; font-size:22px; color:#FF4D6D; }
            p { margin:0 0 18px; color:#94A3B8; font-size:14px; line-height:1.5; }
            .tabs { display:flex; gap:8px; margin-bottom:18px; }
            .tab { flex:1; padding:10px; border-radius:12px; border:1px solid #2A334D; background:#1B2133; color:#CBD5E1; font-weight:600; cursor:pointer; }
            .tab.active { background:#FF4D6D; border-color:#FF4D6D; color:#fff; }
            label { display:block; font-size:13px; color:#CBD5E1; margin:12px 0 6px; font-weight:600; }
            input { width:100%; box-sizing:border-box; padding:12px 14px; border-radius:12px; border:1px solid #2E3752; background:#0E121D; color:#fff; font-size:15px; }
            input:focus { outline:none; border-color:#FF4D6D; }
            .btn { margin-top:20px; width:100%; padding:14px; border-radius:14px; border:none; background:#FF4D6D; color:#fff; font-size:16px; font-weight:700; cursor:pointer; }
            .hint { margin-top:14px; padding:12px; background:#0E121D; border-radius:12px; font-size:12px; color:#94A3B8; line-height:1.5; }
            .hidden { display:none; }
          </style>
        </head>
        <body>
          <div class="card">
            <h1>AniStation TV</h1>
            <p>Подключение аккаунта <b>yummyani.me</b> для синхронизации истории просмотров и ваших списков.</p>
            <div class="tabs">
              <button type="button" class="tab active" id="t1" onclick="setMode('password')">Логин и пароль</button>
              <button type="button" class="tab" id="t2" onclick="setMode('token')">Через токен</button>
            </div>
            <form method="POST" action="/auth">
              <input type="hidden" name="mode" id="modeInput" value="password" />
              <div id="pwdBox">
                <label>Логин или Email от yummyani.me</label>
                <input type="text" name="login" autocomplete="username" placeholder="nickname или email" />
                <label>Пароль</label>
                <input type="password" name="password" autocomplete="current-password" placeholder="••••••••" />
              </div>
              <div id="tokBox" class="hidden">
                <label>Bearer-токен пользователя</label>
                <input type="text" name="bearer_token" placeholder="Вставьте токен авторизации" />
              </div>
              <label>Токен приложения X-Application (опционально)</label>
              <input type="text" name="app_token" placeholder="С yummyani.me/dev/applications" />
              <button class="btn" type="submit">Подключить к ТВ</button>
            </form>
            <div class="hint">
              Совет: если на сайте вход через VK/Telegram или срабатывает капча — скопируйте токен на вкладке «Через токен». X-Application можно бесплатно создать на yummyani.me/dev/applications.
            </div>
          </div>
          <script>
            function setMode(m) {
              document.getElementById('modeInput').value = m;
              document.getElementById('pwdBox').classList.toggle('hidden', m !== 'password');
              document.getElementById('tokBox').classList.toggle('hidden', m !== 'token');
              document.getElementById('t1').classList.toggle('active', m === 'password');
              document.getElementById('t2').classList.toggle('active', m === 'token');
            }
          </script>
        </body>
        </html>
    """.trimIndent()

    private fun renderResultPage(success: Boolean, title: String, message: String): String = """
        <!DOCTYPE html>
        <html lang="ru">
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0" />
          <title>$title</title>
          <style>
            body { margin:0; font-family:-apple-system,sans-serif; background:#0B0D14; color:#F8FAFC; display:flex; justify-content:center; align-items:center; min-height:100vh; padding:24px; }
            .card { max-width:420px; width:100%; background:#141824; border:1px solid ${if (success) "#22C55E" else "#EF4444"}; border-radius:20px; padding:28px; text-align:center; }
            h1 { margin:0 0 12px; color:${if (success) "#22C55E" else "#F87171"}; font-size:22px; }
            p { color:#CBD5E1; font-size:15px; line-height:1.5; }
            a { display:inline-block; margin-top:18px; padding:12px 22px; background:#FF4D6D; color:#fff; border-radius:12px; text-decoration:none; font-weight:700; }
          </style>
        </head>
        <body>
          <div class="card">
            <h1>$title</h1>
            <p>$message</p>
            ${if (!success) "<a href=\"/\">Попробовать снова</a>" else ""}
          </div>
        </body>
        </html>
    """.trimIndent()

    companion object {
        fun generateQrBitmap(content: String, sizePx: Int = 420): Bitmap? {
            if (content.isBlank()) return null
            return runCatching {
                val hints = mapOf(EncodeHintType.MARGIN to 1)
                val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
                val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                for (x in 0 until sizePx) {
                    for (y in 0 until sizePx) {
                        bmp.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
                    }
                }
                bmp
            }.getOrNull()
        }
    }
}
