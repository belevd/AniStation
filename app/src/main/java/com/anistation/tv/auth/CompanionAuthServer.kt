package com.anistation.tv.auth

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.content.FileProvider
import com.anistation.tv.data.BackupImportMode
import com.anistation.tv.data.BackupImportSummary
import com.anistation.tv.data.BackupManager
import com.anistation.tv.data.BackupPreview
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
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
    val lastSearchQuery: String = "",
    val lastSearchCount: Int? = null,
)

/**
 * Pure-Kotlin local LAN HTTP server for TV QR-code companion login, phone search input & Wi-Fi APK updates.
 * The user scans the QR code on their phone (connected to the same Wi-Fi),
 * enters their YummyAnime login/password or Bearer token on the phone screen,
 * sends search queries directly to the TV search screen,
 * or uploads a new AniStation APK directly to the TV.
 */
class CompanionAuthServer(
    private val onCredentialsLogin: suspend (login: String, password: String, appToken: String?) -> Result<YummyAccount> = { _, _, _ ->
        Result.failure(IllegalStateException("Вход недоступен в этом режиме"))
    },
    private val onTokenLogin: suspend (bearerToken: String, appToken: String?) -> Result<YummyAccount> = { _, _ ->
        Result.failure(IllegalStateException("Вход недоступен в этом режиме"))
    },
    private val onAuthSuccess: (YummyAccount) -> Unit = {},
    private val apkCacheDir: File? = null,
    private val onApkUploaded: ((File) -> Unit)? = null,
    private val onSearchQueryReceived: (suspend (query: String) -> Result<Int>)? = null,
    private val onBackupExport: (suspend () -> Result<String>)? = null,
    private val onBackupPreview: (suspend (rawJson: String) -> Result<BackupPreview>)? = null,
    private val onBackupImport: (suspend (rawJson: String, mode: BackupImportMode) -> Result<BackupImportSummary>)? = null,
    private val onBackupImportSuccess: ((BackupImportSummary) -> Unit)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val _state = MutableStateFlow(CompanionServerState())
    val state: StateFlow<CompanionServerState> = _state.asStateFlow()

    fun start() {
        if (acceptJob?.isActive == true) return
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
                    // Spawn directly on supervised scope so socket timeouts/disconnects never crash or kill acceptJob,
                    // and stopping the server on /auth completion doesn't cancel an in-flight HTTP response.
                    scope.launch { runCatching { handleClient(client) } }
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
            client.soTimeout = 15_000
            val input = client.getInputStream()
            val rawHeaders = readHttpHeaders(input) ?: return
            val lines = rawHeaders.split("\r\n")
            val requestLine = lines.firstOrNull()?.takeIf { it.isNotBlank() } ?: return
            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0) ?: "GET"
            val path = parts.getOrNull(1) ?: "/"
            val cleanPath = path.substringBefore('?')
            val queryParams = parseFormUrlEncoded(path.substringAfter('?', ""))

            var contentLength = 0L
            var expectContinue = false
            var contentType = ""
            for (i in 1 until lines.size) {
                val line = lines[i]
                if (line.isEmpty()) break
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(":").trim().toLongOrNull() ?: 0L
                } else if (line.startsWith("Content-Type:", ignoreCase = true)) {
                    contentType = line.substringAfter(":").trim()
                } else if (line.startsWith("Expect:", ignoreCase = true) &&
                    line.contains("100-continue", ignoreCase = true)
                ) {
                    expectContinue = true
                }
            }

            if (expectContinue && method == "POST") {
                val out = client.getOutputStream()
                out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
                out.flush()
            }

            when {
                method == "POST" && cleanPath == "/search-query" -> {
                    handleSearchQuery(client, input, contentLength, contentType)
                }

                method == "GET" && (cleanPath == "/search" || cleanPath == "/search/") -> {
                    writeHtmlResponse(client, 200, renderSearchPage())
                }

                method == "POST" && cleanPath.startsWith("/auth") -> {
                    val toRead = contentLength.coerceIn(0L, 16_384L).toInt()
                    val bodyBytes = readExactBytes(input, toRead)
                    val form = parseFormUrlEncoded(String(bodyBytes, Charsets.UTF_8))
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
                }

                method == "POST" && cleanPath.startsWith("/upload-apk") -> {
                    handleApkUpload(client, input, contentLength)
                }

                method == "GET" && (cleanPath == "/backup/export" || cleanPath == "/backup/export/") -> {
                    handleBackupExport(client)
                }

                method == "POST" && (cleanPath == "/backup/preview" || cleanPath == "/backup/preview/") -> {
                    handleBackupPreview(client, input, contentLength)
                }

                method == "POST" && (cleanPath == "/backup/import" || cleanPath == "/backup/import/") -> {
                    handleBackupImport(client, input, contentLength, queryParams)
                }

                else -> {
                    writeHtmlResponse(client, 200, renderLoginPage())
                }
            }
        }
    }

    private suspend fun handleSearchQuery(
        client: Socket,
        input: InputStream,
        contentLength: Long,
        contentType: String,
    ) {
        val searchHandler = onSearchQueryReceived
        if (searchHandler == null) {
            writeJsonResponse(
                client,
                503,
                buildSearchJson(ok = false, query = "", count = null, message = "Поиск с телефона сейчас не активен"),
            )
            return
        }

        val toRead = contentLength.coerceIn(0L, 16_384L).toInt()
        val bodyStr = String(readExactBytes(input, toRead), Charsets.UTF_8)
        val rawQuery = if (contentType.contains("application/json", ignoreCase = true) || bodyStr.trimStart().startsWith("{")) {
            val jsonObj = runCatching {
                com.anistation.tv.data.remote.NetworkHelper.json.parseToJsonElement(bodyStr) as? JsonObject
            }.getOrNull()
            (jsonObj?.get("query") as? JsonPrimitive)?.contentOrNull.orEmpty()
        } else {
            parseFormUrlEncoded(bodyStr)["query"].orEmpty()
        }

        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) {
            writeJsonResponse(
                client,
                400,
                buildSearchJson(ok = false, query = "", count = null, message = "Введите название аниме"),
            )
            return
        }

        _state.value = _state.value.copy(
            lastSearchQuery = trimmed,
            lastSearchCount = null,
            statusMessage = "Поиск «$trimmed»...",
            error = null,
        )

        val result = searchHandler.invoke(trimmed)
        result.onSuccess { count ->
            _state.value = _state.value.copy(
                lastSearchQuery = trimmed,
                lastSearchCount = count,
                statusMessage = "Запрос «$trimmed» • Найдено: $count",
                error = null,
            )
            writeJsonResponse(
                client,
                200,
                buildSearchJson(
                    ok = true,
                    query = trimmed,
                    count = count,
                    message = "Отправлено на ТВ: «$trimmed» • Найдено: $count",
                ),
            )
        }.onFailure { err ->
            val errMsg = err.message?.takeIf { it.isNotBlank() } ?: "Ошибка поиска"
            _state.value = _state.value.copy(
                lastSearchQuery = trimmed,
                lastSearchCount = null,
                statusMessage = errMsg,
                error = errMsg,
            )
            writeJsonResponse(
                client,
                200,
                buildSearchJson(
                    ok = false,
                    query = trimmed,
                    count = null,
                    message = errMsg,
                ),
            )
        }
    }

    private fun buildSearchJson(ok: Boolean, query: String, count: Int?, message: String): String =
        buildJsonObject {
            put("ok", ok)
            put("query", query)
            if (count != null) put("count", count)
            put("message", message)
        }.toString()

    private fun buildBackupMessageJson(ok: Boolean, message: String): String =
        buildJsonObject {
            put("ok", ok)
            put("message", message)
        }.toString()

    private suspend fun handleBackupExport(client: Socket) {
        val exporter = onBackupExport
        if (exporter == null) {
            writeJsonResponse(client, 503, buildBackupMessageJson(false, "Экспорт резервной копии недоступен"))
            return
        }
        exporter.invoke().onSuccess { jsonPayload ->
            val fileName = BackupManager.buildBackupFileName()
            _state.value = _state.value.copy(
                statusMessage = "Резервная копия $fileName скачана на телефон",
                error = null,
            )
            writeJsonDownloadResponse(client, fileName, jsonPayload)
        }.onFailure { err ->
            val errMsg = err.message?.takeIf { it.isNotBlank() } ?: "Не удалось сформировать резервную копию"
            _state.value = _state.value.copy(statusMessage = errMsg, error = errMsg)
            writeJsonResponse(client, 500, buildBackupMessageJson(false, errMsg))
        }
    }

    private suspend fun handleBackupPreview(
        client: Socket,
        input: InputStream,
        contentLength: Long,
    ) {
        val previewer = onBackupPreview
        if (previewer == null) {
            writeJsonResponse(client, 503, buildBackupMessageJson(false, "Предпросмотр резервной копии недоступен"))
            return
        }
        if (contentLength <= 0L) {
            writeJsonResponse(client, 400, buildBackupMessageJson(false, "Файл резервной копии пуст"))
            return
        }
        if (contentLength > MAX_BACKUP_SIZE_BYTES) {
            writeJsonResponse(client, 413, buildBackupMessageJson(false, "Размер файла бэкапа превышает 10 МБ"))
            return
        }

        client.soTimeout = 30_000
        val rawJson = String(readExactBytes(input, contentLength.toInt()), Charsets.UTF_8)
        previewer.invoke(rawJson).onSuccess { preview ->
            val body = buildJsonObject {
                put("ok", true)
                put("message", "Резервная копия проверена и готова к импорту")
                put(
                    "preview",
                    buildJsonObject {
                        put("schemaVersion", preview.schemaVersion)
                        put("appVersion", preview.appVersion)
                        put("exportedAtMs", preview.exportedAtMs)
                        put("profilesCount", preview.profilesCount)
                        put("watchStatesCount", preview.watchStatesCount)
                        put("libraryCount", preview.libraryCount)
                        put("episodeProgressCount", preview.episodeProgressCount)
                        put("dubbingPreferencesCount", preview.dubbingPreferencesCount)
                        put("activeProfileName", preview.activeProfileName)
                    },
                )
            }.toString()
            writeJsonResponse(client, 200, body)
        }.onFailure { err ->
            val errMsg = err.message?.takeIf { it.isNotBlank() } ?: "Некорректный файл резервной копии"
            writeJsonResponse(client, 400, buildBackupMessageJson(false, errMsg))
        }
    }

    private suspend fun handleBackupImport(
        client: Socket,
        input: InputStream,
        contentLength: Long,
        queryParams: Map<String, String>,
    ) {
        val importer = onBackupImport
        if (importer == null) {
            writeJsonResponse(client, 503, buildBackupMessageJson(false, "Импорт резервной копии недоступен"))
            return
        }

        val mode = BackupImportMode.fromWire(queryParams["mode"])
        if (mode == null) {
            writeJsonResponse(client, 400, buildBackupMessageJson(false, "Неизвестный режим импорта"))
            return
        }
        if (mode == BackupImportMode.REPLACE && queryParams["confirm"]?.lowercase() != "true") {
            writeJsonResponse(
                client,
                400,
                buildBackupMessageJson(false, "Для режима «Заменить полностью» требуется явное подтверждение"),
            )
            return
        }
        if (contentLength <= 0L) {
            writeJsonResponse(client, 400, buildBackupMessageJson(false, "Файл резервной копии пуст"))
            return
        }
        if (contentLength > MAX_BACKUP_SIZE_BYTES) {
            writeJsonResponse(client, 413, buildBackupMessageJson(false, "Размер файла бэкапа превышает 10 МБ"))
            return
        }

        client.soTimeout = 30_000
        _state.value = _state.value.copy(statusMessage = "Импорт резервной копии (${mode.labelRu})...", error = null)
        val rawJson = String(readExactBytes(input, contentLength.toInt()), Charsets.UTF_8)

        importer.invoke(rawJson, mode).onSuccess { summary ->
            val statusMsg = "Импорт выполнен (${mode.labelRu}): профилей ${summary.profilesCount}, в библиотеке ${summary.libraryCount}, серий ${summary.episodeProgressCount}"
            _state.value = _state.value.copy(statusMessage = statusMsg, error = null)
            val body = buildJsonObject {
                put("ok", true)
                put("message", statusMsg)
                put(
                    "summary",
                    buildJsonObject {
                        put("mode", summary.mode)
                        put("profilesCount", summary.profilesCount)
                        put("watchStatesCount", summary.watchStatesCount)
                        put("libraryCount", summary.libraryCount)
                        put("episodeProgressCount", summary.episodeProgressCount)
                        put("dubbingPreferencesCount", summary.dubbingPreferencesCount)
                    },
                )
            }.toString()
            writeJsonResponse(client, 200, body)
            onBackupImportSuccess?.invoke(summary)
        }.onFailure { err ->
            val errMsg = err.message?.takeIf { it.isNotBlank() } ?: "Ошибка импорта резервной копии"
            _state.value = _state.value.copy(statusMessage = errMsg, error = errMsg)
            writeJsonResponse(client, 400, buildBackupMessageJson(false, errMsg))
        }
    }

    private fun handleApkUpload(client: Socket, input: InputStream, contentLength: Long) {
        val cacheDir = apkCacheDir
        if (cacheDir == null) {
            writeJsonResponse(client, 503, """{"ok":false,"message":"Загрузка APK недоступна на этом устройстве"}""")
            return
        }
        if (contentLength <= 4L) {
            writeJsonResponse(client, 400, """{"ok":false,"message":"Файл не является корректным APK"}""")
            return
        }
        if (contentLength > MAX_APK_SIZE_BYTES) {
            writeJsonResponse(client, 413, """{"ok":false,"message":"Размер APK превышает лимит 150 МБ"}""")
            return
        }

        client.soTimeout = 120_000
        _state.value = _state.value.copy(statusMessage = "Приём APK по Wi-Fi...", error = null)

        val outFile = File(cacheDir, "updates/anistation-update.apk")
        outFile.parentFile?.mkdirs()

        val magic = ByteArray(4)
        var magicRead = 0
        var totalWritten = 0L

        val writeResult = runCatching {
            FileOutputStream(outFile).use { fos ->
                val buf = ByteArray(32 * 1024)
                var remaining = contentLength
                while (remaining > 0L) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val r = input.read(buf, 0, toRead)
                    if (r == -1) break
                    if (magicRead < 4) {
                        val copyLen = minOf(4 - magicRead, r)
                        System.arraycopy(buf, 0, magic, magicRead, copyLen)
                        magicRead += copyLen
                    }
                    fos.write(buf, 0, r)
                    totalWritten += r
                    remaining -= r
                }
                fos.flush()
            }
        }

        if (writeResult.isFailure || totalWritten != contentLength) {
            outFile.delete()
            val errMsg = "Загрузка прервана до завершения"
            _state.value = _state.value.copy(statusMessage = errMsg, error = errMsg)
            writeJsonResponse(client, 400, """{"ok":false,"message":"$errMsg"}""")
            return
        }

        val isZipMagic = magicRead == 4 &&
            magic[0] == 0x50.toByte() &&
            magic[1] == 0x4B.toByte() &&
            magic[2] == 0x03.toByte() &&
            magic[3] == 0x04.toByte()

        if (!isZipMagic) {
            outFile.delete()
            val errMsg = "Файл не является корректным APK"
            _state.value = _state.value.copy(statusMessage = errMsg, error = errMsg)
            writeJsonResponse(client, 400, """{"ok":false,"message":"$errMsg"}""")
            return
        }

        _state.value = _state.value.copy(
            statusMessage = "APK загружен! Запускаем установщик на ТВ...",
            error = null,
        )
        writeJsonResponse(
            client,
            200,
            """{"ok":true,"message":"APK передан на ТВ! Подтвердите установку на экране телевизора."}""",
        )
        onApkUploaded?.invoke(outFile)
    }

    private fun readHttpHeaders(input: InputStream): String? {
        val headerBytes = ByteArrayOutputStream(512)
        var state = 0
        var total = 0
        while (total < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) return null
            headerBytes.write(b)
            total++
            state = when (state) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) 4 else if (b == '\r'.code) 1 else 0
                else -> 0
            }
            if (state == 4) break
        }
        if (state != 4) return null
        return String(headerBytes.toByteArray(), Charsets.ISO_8859_1)
    }

    private fun readExactBytes(input: InputStream, length: Int): ByteArray {
        if (length <= 0) return ByteArray(0)
        val buffer = ByteArray(length)
        var read = 0
        while (read < length) {
            val r = input.read(buffer, read, length - read)
            if (r == -1) break
            read += r
        }
        return if (read == length) buffer else buffer.copyOf(read)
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

    private fun reasonPhrase(statusCode: Int): String = when (statusCode) {
        200 -> "OK"
        400 -> "Bad Request"
        413 -> "Payload Too Large"
        500 -> "Internal Server Error"
        503 -> "Service Unavailable"
        else -> "Error"
    }

    private fun writeHtmlResponse(socket: Socket, statusCode: Int, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $statusCode ${reasonPhrase(statusCode)}\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun writeJsonResponse(socket: Socket, statusCode: Int, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $statusCode ${reasonPhrase(statusCode)}\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun writeJsonDownloadResponse(socket: Socket, fileName: String, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Disposition: attachment; filename=\"$fileName\"\r\n")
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

    private fun renderSearchPage(): String = """
        <!DOCTYPE html>
        <html lang="ru">
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0" />
          <title>AniStation TV — Поиск с телефона</title>
          <style>
            body { margin:0; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; background:#0B0D14; color:#F8FAFC; display:flex; justify-content:center; padding:24px; }
            .card { width:100%; max-width:460px; background:#141824; border:1px solid #262E45; border-radius:20px; padding:24px; box-shadow:0 20px 50px rgba(0,0,0,.5); }
            h1 { margin:0 0 6px; font-size:22px; color:#FF4D6D; }
            p { margin:0 0 18px; color:#94A3B8; font-size:14px; line-height:1.5; }
            label { display:block; font-size:13px; color:#CBD5E1; margin:8px 0 6px; font-weight:600; }
            input { width:100%; box-sizing:border-box; padding:14px; border-radius:12px; border:1px solid #2E3752; background:#0E121D; color:#fff; font-size:16px; }
            input:focus { outline:none; border-color:#FF4D6D; }
            .actions { display:flex; gap:10px; margin-top:16px; }
            .btn { flex:1; padding:14px; border-radius:14px; border:none; background:#FF4D6D; color:#fff; font-size:16px; font-weight:700; cursor:pointer; }
            .btn-sec { padding:14px 16px; border-radius:14px; border:1px solid #2E3752; background:#1B2133; color:#CBD5E1; font-size:14px; font-weight:600; cursor:pointer; }
            .btn:disabled { opacity:0.55; cursor:not-allowed; }
            .status-box { margin-top:16px; padding:12px 14px; border-radius:12px; font-size:14px; line-height:1.45; }
            .status-ok { background:rgba(34,197,94,0.14); border:1px solid #22C55E; color:#86EFAC; }
            .status-err { background:rgba(239,68,68,0.14); border:1px solid #EF4444; color:#FCA5A5; }
            .status-wait { background:rgba(56,189,248,0.14); border:1px solid #38BDF8; color:#BAE6FD; }
            .hidden { display:none; }
            .hint { margin-top:14px; padding:12px; background:#0E121D; border-radius:12px; font-size:12px; color:#94A3B8; line-height:1.5; }
          </style>
        </head>
        <body>
          <div class="card">
            <h1>AniStation TV</h1>
            <p>Введите название аниме — поиск сразу запустится на экране телевизора. Страница остаётся открытой для исправления опечаток и новых запросов.</p>
            <form id="searchForm" onsubmit="submitSearch(event)">
              <label for="queryInput">Поисковый запрос</label>
              <input type="search" id="queryInput" name="query" autofocus autocomplete="off" placeholder="Например: Фрирен или One Piece" />
              <div class="actions">
                <button type="submit" class="btn" id="sendBtn">Найти на ТВ</button>
                <button type="button" class="btn-sec" onclick="clearInput()">Очистить</button>
              </div>
            </form>
            <div id="searchStatus" class="status-box hidden"></div>
            <div class="hint">
              Можно отправлять несколько запросов подряд без повторного сканирования QR-кода.
            </div>
          </div>
          <script>
            function setStatus(kind, text) {
              var box = document.getElementById('searchStatus');
              box.className = 'status-box status-' + kind;
              box.textContent = text;
            }
            function clearInput() {
              var inp = document.getElementById('queryInput');
              inp.value = '';
              inp.focus();
            }
            function submitSearch(e) {
              e.preventDefault();
              var inp = document.getElementById('queryInput');
              var btn = document.getElementById('sendBtn');
              var q = (inp.value || '').trim();
              if (!q) {
                setStatus('err', 'Введите название аниме.');
                inp.focus();
                return;
              }
              btn.disabled = true;
              setStatus('wait', 'Отправка запроса «' + q + '» на ТВ...');
              fetch('/search-query', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json; charset=utf-8' },
                body: JSON.stringify({ query: q })
              }).then(function(res) {
                return res.json().catch(function() { return { ok: res.ok, message: 'Запрос обработан' }; });
              }).then(function(data) {
                btn.disabled = false;
                setStatus(data.ok ? 'ok' : 'err', data.message || 'Готово');
                inp.focus();
                inp.select();
              }).catch(function() {
                btn.disabled = false;
                setStatus('err', 'Нет связи с ТВ. Проверьте, что телефон в той же Wi-Fi сети.');
              });
            }
          </script>
        </body>
        </html>
    """.trimIndent()

    private fun renderLoginPage(): String = """
        <!DOCTYPE html>
        <html lang="ru">
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0" />
          <title>AniStation TV — Компаньон</title>
          <style>
            body { margin:0; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; background:#0B0D14; color:#F8FAFC; display:flex; justify-content:center; padding:24px; }
            .card { width:100%; max-width:460px; background:#141824; border:1px solid #262E45; border-radius:20px; padding:24px; box-shadow:0 20px 50px rgba(0,0,0,.5); }
            h1 { margin:0 0 6px; font-size:22px; color:#FF4D6D; }
            p { margin:0 0 18px; color:#94A3B8; font-size:14px; line-height:1.5; }
            .tabs { display:flex; flex-wrap:wrap; gap:6px; margin-bottom:18px; }
            .tab { flex:1 1 calc(25% - 6px); min-width:96px; padding:10px 8px; border-radius:12px; border:1px solid #2A334D; background:#1B2133; color:#CBD5E1; font-size:12px; font-weight:600; cursor:pointer; }
            .tab.active { background:#FF4D6D; border-color:#FF4D6D; color:#fff; }
            label { display:block; font-size:13px; color:#CBD5E1; margin:12px 0 6px; font-weight:600; }
            input { width:100%; box-sizing:border-box; padding:12px 14px; border-radius:12px; border:1px solid #2E3752; background:#0E121D; color:#fff; font-size:15px; }
            input[type="file"] { padding:10px; font-size:14px; }
            input[type="radio"], input[type="checkbox"] { width:auto; padding:0; margin:0 8px 0 0; accent-color:#FF4D6D; }
            input:focus { outline:none; border-color:#FF4D6D; }
            .btn { margin-top:20px; width:100%; padding:14px; border-radius:14px; border:none; background:#FF4D6D; color:#fff; font-size:16px; font-weight:700; cursor:pointer; }
            .btn-sec { margin-top:10px; display:block; width:100%; box-sizing:border-box; padding:13px; border-radius:14px; border:1px solid #2E3752; background:#1B2133; color:#F8FAFC; font-size:15px; font-weight:700; text-align:center; text-decoration:none; cursor:pointer; }
            .btn:disabled { opacity:0.55; cursor:not-allowed; }
            .hint { margin-top:14px; padding:12px; background:#0E121D; border-radius:12px; font-size:12px; color:#94A3B8; line-height:1.5; }
            .preview-box { margin-top:14px; padding:14px; background:#0E121D; border:1px solid #2A334D; border-radius:14px; font-size:13px; color:#CBD5E1; line-height:1.55; }
            .preview-grid { display:grid; grid-template-columns:1fr 1fr; gap:8px; margin-top:8px; }
            .preview-stat { background:#141824; border:1px solid #262E45; border-radius:10px; padding:8px 10px; }
            .preview-stat b { display:block; color:#fff; font-size:16px; }
            .mode-card { display:flex; align-items:flex-start; margin-top:10px; padding:12px; background:#0E121D; border:1px solid #2A334D; border-radius:12px; cursor:pointer; font-weight:500; }
            .mode-card small { display:block; color:#94A3B8; font-size:12px; margin-top:3px; line-height:1.4; }
            .confirm-box { margin-top:12px; padding:12px; background:rgba(245,158,11,0.12); border:1px solid #F59E0B; border-radius:12px; color:#FDE68A; font-size:13px; line-height:1.45; }
            .progress-wrap { margin-top:16px; background:#0E121D; border:1px solid #262E45; border-radius:12px; padding:12px; }
            .progress-bar-bg { width:100%; height:10px; background:#1E293B; border-radius:999px; overflow:hidden; margin-top:8px; }
            .progress-bar-fill { width:0%; height:100%; background:#FF4D6D; border-radius:999px; transition:width 0.12s linear; }
            .status-box { margin-top:14px; padding:12px 14px; border-radius:12px; font-size:14px; line-height:1.45; }
            .status-ok { background:rgba(34,197,94,0.14); border:1px solid #22C55E; color:#86EFAC; }
            .status-err { background:rgba(239,68,68,0.14); border:1px solid #EF4444; color:#FCA5A5; }
            .hidden { display:none; }
          </style>
        </head>
        <body>
          <div class="card">
            <h1>AniStation TV</h1>
            <p id="subtitle">Подключение аккаунта <b>yummyani.me</b> для синхронизации истории просмотров и ваших списков.</p>
            <div class="tabs">
              <button type="button" class="tab active" id="t1" onclick="setMode('password')">Логин и пароль</button>
              <button type="button" class="tab" id="t2" onclick="setMode('token')">Через токен</button>
              <button type="button" class="tab" id="t3" onclick="setMode('update')">Обновить APK</button>
              <button type="button" class="tab" id="t4" onclick="setMode('backup')">Бэкап</button>
            </div>
            <div id="authSection">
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
            <div id="updateBox" class="hidden">
              <label>Выберите APK-файл новой версии AniStation</label>
              <input type="file" id="apkFile" accept=".apk,application/vnd.android.package-archive" />
              <button class="btn" type="button" id="uploadBtn" onclick="uploadApk()">Отправить на ТВ</button>
              <div id="progressWrap" class="progress-wrap hidden">
                <div style="display:flex; justify-content:space-between; font-size:13px; color:#CBD5E1;">
                  <span id="progressLabel">Передача файла...</span>
                  <span id="progressPct">0%</span>
                </div>
                <div class="progress-bar-bg">
                  <div class="progress-bar-fill" id="progressFill"></div>
                </div>
              </div>
              <div id="uploadStatus" class="status-box hidden"></div>
              <div class="hint">
                Файл передаётся напрямую по локальной Wi-Fi сети (до 150 МБ). После загрузки на экране телевизора автоматически откроется системный установщик Android.
              </div>
            </div>
            <div id="backupBox" class="hidden">
              <label>Экспорт данных с этого ТВ</label>
              <a class="btn-sec" href="/backup/export" id="exportBackupBtn">Скачать резервную копию (.json)</a>
              <div class="hint">
                Сохраняет профили, историю, прогресс серий, библиотеку, озвучки и настройки. Секретные токены <b>yummyani.me</b> в файл не попадают.
              </div>
              <label style="margin-top:18px;">Импорт резервной копии на ТВ</label>
              <input type="file" id="backupFile" accept=".json,application/json" onchange="previewBackupFile()" />
              <div id="backupPreview" class="preview-box hidden">
                <div id="backupPreviewMeta" style="color:#94A3B8;font-size:12px;"></div>
                <div class="preview-grid">
                  <div class="preview-stat"><b id="pvProfiles">0</b>Профилей</div>
                  <div class="preview-stat"><b id="pvLibrary">0</b>В библиотеке</div>
                  <div class="preview-stat"><b id="pvEpisodes">0</b>Серий в прогрессе</div>
                  <div class="preview-stat"><b id="pvHistory">0</b>Тайтлов в истории</div>
                </div>
              </div>
              <label class="mode-card">
                <input type="radio" name="backupMode" value="merge" checked onchange="onBackupModeChange()" />
                <div>
                  <b>Объединить (по умолчанию)</b>
                  <small>Добавляет отсутствующие записи; при конфликте берёт более свежую; отметки просмотренных серий сохраняются.</small>
                </div>
              </label>
              <label class="mode-card">
                <input type="radio" name="backupMode" value="replace" onchange="onBackupModeChange()" />
                <div>
                  <b>Заменить полностью</b>
                  <small>Перезаписывает локальные профили, историю, прогресс, библиотеку, озвучки и настройки данными из файла.</small>
                </div>
              </label>
              <div id="replaceConfirmWrap" class="confirm-box hidden">
                <label style="margin:0;color:#FDE68A;display:flex;align-items:center;cursor:pointer;">
                  <input type="checkbox" id="replaceConfirmCheck" onchange="updateImportBtnState()" />
                  <span>Подтверждаю полную замену локальных данных на ТВ</span>
                </label>
              </div>
              <button class="btn" type="button" id="importBackupBtn" disabled onclick="importBackup()">Применить резервную копию</button>
              <div id="backupStatus" class="status-box hidden"></div>
            </div>
          </div>
          <script>
            var loadedBackupRaw = '';
            var backupPreviewValid = false;

            function setMode(m) {
              var isUpdate = (m === 'update');
              var isBackup = (m === 'backup');
              var isAuth = !isUpdate && !isBackup;
              if (isAuth) {
                document.getElementById('modeInput').value = m;
              }
              document.getElementById('authSection').classList.toggle('hidden', !isAuth);
              document.getElementById('updateBox').classList.toggle('hidden', !isUpdate);
              document.getElementById('backupBox').classList.toggle('hidden', !isBackup);
              document.getElementById('pwdBox').classList.toggle('hidden', m !== 'password');
              document.getElementById('tokBox').classList.toggle('hidden', m !== 'token');
              document.getElementById('t1').classList.toggle('active', m === 'password');
              document.getElementById('t2').classList.toggle('active', m === 'token');
              document.getElementById('t3').classList.toggle('active', isUpdate);
              document.getElementById('t4').classList.toggle('active', isBackup);
              if (isUpdate) {
                document.getElementById('subtitle').innerHTML = 'Быстрая установка новой версии <b>AniStation TV</b> по Wi-Fi без флешки и ADB.';
              } else if (isBackup) {
                document.getElementById('subtitle').innerHTML = 'Резервное копирование и перенос данных <b>AniStation TV</b> между телевизорами по Wi-Fi.';
              } else {
                document.getElementById('subtitle').innerHTML = 'Подключение аккаунта <b>yummyani.me</b> для синхронизации истории просмотров и ваших списков.';
              }
            }

            function selectedBackupMode() {
              var radios = document.getElementsByName('backupMode');
              for (var i = 0; i < radios.length; i++) {
                if (radios[i].checked) return radios[i].value;
              }
              return 'merge';
            }

            function showBackupStatus(ok, text) {
              var box = document.getElementById('backupStatus');
              box.className = 'status-box ' + (ok ? 'status-ok' : 'status-err');
              box.textContent = text;
            }

            function updateImportBtnState() {
              var mode = selectedBackupMode();
              var confirmOk = (mode !== 'replace') || document.getElementById('replaceConfirmCheck').checked;
              document.getElementById('importBackupBtn').disabled = !(backupPreviewValid && confirmOk);
            }

            function onBackupModeChange() {
              var isReplace = (selectedBackupMode() === 'replace');
              document.getElementById('replaceConfirmWrap').classList.toggle('hidden', !isReplace);
              if (!isReplace) {
                document.getElementById('replaceConfirmCheck').checked = false;
              }
              updateImportBtnState();
            }

            function previewBackupFile() {
              var input = document.getElementById('backupFile');
              var file = input.files && input.files[0];
              backupPreviewValid = false;
              loadedBackupRaw = '';
              document.getElementById('backupPreview').classList.add('hidden');
              updateImportBtnState();
              if (!file) return;
              if (file.size > 10 * 1024 * 1024) {
                showBackupStatus(false, 'Файл бэкапа превышает лимит 10 МБ.');
                return;
              }
              var reader = new FileReader();
              reader.onload = function() {
                var raw = String(reader.result || '');
                fetch('/backup/preview', {
                  method: 'POST',
                  headers: { 'Content-Type': 'application/json; charset=utf-8' },
                  body: raw
                }).then(function(res) {
                  return res.json().catch(function() { return { ok: false, message: 'Ошибка ответа сервера' }; });
                }).then(function(data) {
                  if (data.ok && data.preview) {
                    loadedBackupRaw = raw;
                    backupPreviewValid = true;
                    var pv = data.preview;
                    document.getElementById('pvProfiles').textContent = pv.profilesCount;
                    document.getElementById('pvLibrary').textContent = pv.libraryCount;
                    document.getElementById('pvEpisodes').textContent = pv.episodeProgressCount;
                    document.getElementById('pvHistory').textContent = pv.watchStatesCount;
                    var dt = pv.exportedAtMs ? new Date(pv.exportedAtMs).toLocaleString('ru-RU') : '—';
                    document.getElementById('backupPreviewMeta').textContent = 'Схема v' + pv.schemaVersion + ' • AniStation ' + pv.appVersion + ' • ' + dt;
                    document.getElementById('backupPreview').classList.remove('hidden');
                    showBackupStatus(true, data.message || 'Файл проверен и готов к импорту.');
                  } else {
                    showBackupStatus(false, data.message || 'Некорректный файл бэкапа.');
                  }
                  updateImportBtnState();
                }).catch(function() {
                  showBackupStatus(false, 'Нет связи с ТВ. Проверьте Wi-Fi.');
                  updateImportBtnState();
                });
              };
              reader.readAsText(file, 'UTF-8');
            }

            function importBackup() {
              if (!backupPreviewValid || !loadedBackupRaw) {
                showBackupStatus(false, 'Сначала выберите корректный JSON-файл.');
                return;
              }
              var mode = selectedBackupMode();
              var confirmFlag = (mode === 'replace') ? '&confirm=true' : '';
              if (mode === 'replace' && !document.getElementById('replaceConfirmCheck').checked) {
                showBackupStatus(false, 'Подтвердите полную замену локальных данных.');
                return;
              }
              var btn = document.getElementById('importBackupBtn');
              btn.disabled = true;
              fetch('/backup/import?mode=' + encodeURIComponent(mode) + confirmFlag, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json; charset=utf-8' },
                body: loadedBackupRaw
              }).then(function(res) {
                return res.json().catch(function() { return { ok: false, message: 'Ошибка ответа сервера' }; });
              }).then(function(data) {
                showBackupStatus(!!data.ok, data.message || 'Готово');
                updateImportBtnState();
              }).catch(function() {
                showBackupStatus(false, 'Нет связи с ТВ при импорте.');
                updateImportBtnState();
              });
            }

            function showUploadStatus(ok, text) {
              var box = document.getElementById('uploadStatus');
              box.className = 'status-box ' + (ok ? 'status-ok' : 'status-err');
              box.textContent = text;
            }

            function uploadApk() {
              var input = document.getElementById('apkFile');
              var file = input.files && input.files[0];
              if (!file) {
                showUploadStatus(false, 'Сначала выберите .apk файл.');
                return;
              }
              if (file.size > 150 * 1024 * 1024) {
                showUploadStatus(false, 'Файл слишком большой (максимум 150 МБ).');
                return;
              }
              var btn = document.getElementById('uploadBtn');
              var wrap = document.getElementById('progressWrap');
              var fill = document.getElementById('progressFill');
              var pct = document.getElementById('progressPct');
              var label = document.getElementById('progressLabel');
              var status = document.getElementById('uploadStatus');

              btn.disabled = true;
              status.className = 'status-box hidden';
              wrap.classList.remove('hidden');
              fill.style.width = '0%';
              pct.textContent = '0%';
              label.textContent = 'Передача ' + file.name + '...';

              var xhr = new XMLHttpRequest();
              xhr.open('POST', '/upload-apk', true);
              xhr.setRequestHeader('Content-Type', 'application/octet-stream');
              xhr.upload.onprogress = function(e) {
                if (e.lengthComputable && e.total > 0) {
                  var p = Math.min(100, Math.round((e.loaded / e.total) * 100));
                  fill.style.width = p + '%';
                  pct.textContent = p + '%';
                  if (p >= 100) {
                    label.textContent = 'Проверка APK на ТВ...';
                  }
                }
              };
              xhr.onload = function() {
                btn.disabled = false;
                var msg = 'Не удалось загрузить APK';
                var ok = false;
                try {
                  var data = JSON.parse(xhr.responseText);
                  ok = !!data.ok;
                  msg = data.message || msg;
                } catch (_) {
                  if (xhr.status >= 200 && xhr.status < 300) {
                    ok = true;
                    msg = 'APK передан на ТВ! Подтвердите установку на экране телевизора.';
                  }
                }
                if (ok) {
                  fill.style.width = '100%';
                  pct.textContent = '100%';
                  label.textContent = 'Готово!';
                }
                showUploadStatus(ok, msg);
              };
              xhr.onerror = function() {
                btn.disabled = false;
                showUploadStatus(false, 'Ошибка сети при передаче файла. Проверьте, что телефон и ТВ в одной Wi-Fi сети.');
              };
              xhr.send(file);
            }

            function applyHashMode() {
              if (window.location.hash === '#update') {
                setMode('update');
              } else if (window.location.hash === '#backup') {
                setMode('backup');
              }
            }
            applyHashMode();
            window.addEventListener('hashchange', applyHashMode);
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
        private const val MAX_HEADER_BYTES = 32_768
        private const val MAX_APK_SIZE_BYTES = 150L * 1024L * 1024L
        private const val MAX_BACKUP_SIZE_BYTES = 10L * 1024L * 1024L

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

        fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> = runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
