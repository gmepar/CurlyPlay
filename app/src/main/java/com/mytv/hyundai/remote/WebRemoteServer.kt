package com.mytv.hyundai.remote

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class WebRemoteServer(
    private val controller: Controller,
    private val port: Int = DEFAULT_PORT
) {

    interface Controller {
        fun buildStateJson(): JSONObject
        fun buildNowPlayingJson(): JSONObject
        fun getAppIconPngBytes(): ByteArray?
        fun onRemoteCommand(action: String)
        fun onPlayChannelByUrl(url: String): Boolean
        fun onCastStreamUrl(url: String, title: String?): Boolean
        fun onAddCustomChannel(name: String, category: String, url: String, referer: String?): Boolean
        fun onAddCustomM3u(url: String): Boolean
        fun onToggleFavoriteByUrl(url: String): Boolean
        fun onUpdateChannelOrder(
            pinnedUrls: List<String>?,
            customOrder: List<String>?,
            favoritesOrder: List<String>?
        ): Boolean
        fun onSetVisibility(type: String, target: String, hidden: Boolean): Boolean
        fun onExportBackupJson(): JSONObject
        fun onImportBackupJson(backup: JSONObject): Boolean
        fun onVoiceQuery(query: String, lang: String): JSONObject
        fun getLastCrashReport(): String?
    }

    val sessionToken: String
    val sessionPin: String

    init {
        val rng = SecureRandom()
        val tokenBytes = ByteArray(16)
        rng.nextBytes(tokenBytes)
        val sb = StringBuilder(32)
        for (b in tokenBytes) {
            sb.append(String.format(Locale.US, "%02x", b))
        }
        sessionToken = sb.toString()
        sessionPin = String.format(Locale.US, "%04d", rng.nextInt(10_000))
    }

    private data class RateWindow(var windowStartMs: Long, var count: Int)
    private data class PinFailWindow(var windowStartMs: Long, var failedAttempts: Int, var lockedUntilMs: Long)

    private val rateLimits = ConcurrentHashMap<String, RateWindow>()
    private val pinFailures = ConcurrentHashMap<String, PinFailWindow>()
    private val running = AtomicBoolean(false)

    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var cachedIconPng: ByteArray? = null
    private var acceptThread: Thread? = null
    private var workerPool: ExecutorService? = null

    fun isRunning(): Boolean = running.get()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        workerPool = Executors.newFixedThreadPool(3)
        acceptThread = Thread({
            try {
                val socket = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
                serverSocket = socket
                while (running.get() && !socket.isClosed) {
                    try {
                        val client = socket.accept()
                        workerPool?.execute { handleClient(client) }
                    } catch (_: Exception) {
                        if (!running.get()) break
                    }
                }
            } catch (_: Exception) {
                running.set(false)
            }
        }, "CurlyPlay-WebRemote").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try {
            serverSocket?.close()
        } catch (_: Exception) {
            // Ignore close errors
        }
        serverSocket = null
        workerPool?.shutdownNow()
        workerPool = null
        acceptThread = null
        rateLimits.clear()
        pinFailures.clear()
    }

    private fun checkRateLimitRetryAfterSeconds(remoteIp: String): Int {
        val now = System.currentTimeMillis()
        val entry = rateLimits.getOrPut(remoteIp) { RateWindow(now, 0) }
        synchronized(entry) {
            if (now - entry.windowStartMs > RATE_WINDOW_MS) {
                entry.windowStartMs = now
                entry.count = 1
                return 0
            }
            entry.count++
            if (entry.count <= RATE_MAX_REQUESTS) return 0
            val remainingMs = (entry.windowStartMs + RATE_WINDOW_MS) - now
            return ((remainingMs + 999L) / 1000L).toInt().coerceAtLeast(1)
        }
    }

    private fun getPinThrottleRemainingSeconds(remoteIp: String): Int {
        val entry = pinFailures[remoteIp] ?: return 0
        val now = System.currentTimeMillis()
        synchronized(entry) {
            if (entry.lockedUntilMs > now) {
                return ((entry.lockedUntilMs - now + 999L) / 1000L).toInt().coerceAtLeast(1)
            }
            if (entry.lockedUntilMs > 0L) {
                entry.lockedUntilMs = 0L
                entry.failedAttempts = 0
                entry.windowStartMs = now
            }
            return 0
        }
    }

    private fun recordPinFailure(remoteIp: String): Int {
        val now = System.currentTimeMillis()
        val entry = pinFailures.getOrPut(remoteIp) { PinFailWindow(now, 0, 0L) }
        synchronized(entry) {
            if (entry.lockedUntilMs > now) {
                return ((entry.lockedUntilMs - now + 999L) / 1000L).toInt().coerceAtLeast(1)
            }
            if (now - entry.windowStartMs > PIN_FAIL_WINDOW_MS) {
                entry.windowStartMs = now
                entry.failedAttempts = 0
                entry.lockedUntilMs = 0L
            }
            entry.failedAttempts++
            if (entry.failedAttempts >= PIN_MAX_FAILED_ATTEMPTS) {
                entry.lockedUntilMs = now + PIN_COOLDOWN_MS
                return (PIN_COOLDOWN_MS / 1000L).toInt().coerceAtLeast(1)
            }
            return 0
        }
    }

    private fun resetPinFailures(remoteIp: String) {
        pinFailures.remove(remoteIp)
    }

    private fun isValidSessionToken(providedToken: String?): Boolean {
        val clean = providedToken?.trim() ?: return false
        if (clean.isEmpty()) return false
        return MessageDigest.isEqual(
            clean.toByteArray(Charsets.UTF_8),
            sessionToken.toByteArray(Charsets.UTF_8)
        )
    }

    private fun isValidPin(providedPin: String?): Boolean {
        val clean = providedPin?.trim() ?: return false
        if (clean.isEmpty()) return false
        return MessageDigest.isEqual(
            clean.toByteArray(Charsets.UTF_8),
            sessionPin.toByteArray(Charsets.UTF_8)
        )
    }

    private fun maxBodyBytesForPath(rawPath: String): Int = when (rawPath) {
        "/api/restore" -> MAX_RESTORE_BODY_BYTES
        "/api/order" -> MAX_ORDER_BODY_BYTES
        else -> MAX_BODY_BYTES
    }

    private fun writeRateLimitResponse(output: BufferedOutputStream, retryAfterSeconds: Int) {
        val secs = retryAfterSeconds.coerceAtLeast(1)
        val payload = JSONObject()
            .put("ok", false)
            .put("error", "rate_limit")
            .put("retryAfterSeconds", secs)
            .put("message", "ძალიან ბევრი მცდელობა — სცადეთ $secs წამში")
            .toString()
        writeResponse(
            output = output,
            status = 429,
            contentType = "application/json; charset=utf-8",
            body = payload.toByteArray(Charsets.UTF_8),
            extraHeaders = "Retry-After: $secs\r\n"
        )
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 5_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())
            val clientIp = socket.inetAddress?.hostAddress ?: "unknown"

            val generalRetrySecs = checkRateLimitRetryAfterSeconds(clientIp)
            if (generalRetrySecs > 0) {
                writeRateLimitResponse(output, generalRetrySecs)
                output.flush()
                return
            }

            val requestLine = readLine(input) ?: return
            val parts = requestLine.trim().split(Regex("\\s+"))
            if (parts.size < 2) return
            val method = parts[0].uppercase(Locale.ROOT)
            val fullTarget = parts[1]
            val rawPath = fullTarget.substringBefore("?")
            val queryString = fullTarget.substringAfter("?", "")
            val maxAllowedBytes = maxBodyBytesForPath(rawPath)

            var contentLength = 0
            var contentTypeHeader = ""
            var authTokenHeader: String? = null
            var headerCount = 0
            while (true) {
                val headerLine = readLine(input) ?: break
                if (headerLine.isEmpty()) break
                headerCount++
                if (headerCount > MAX_HEADER_COUNT) {
                    writeResponse(output, 400, "application/json; charset=utf-8", """{"ok":false,"error":"too_many_headers"}""".toByteArray(Charsets.UTF_8))
                    output.flush()
                    return
                }
                val colon = headerLine.indexOf(':')
                if (colon > 0) {
                    val key = headerLine.substring(0, colon).trim().lowercase(Locale.ROOT)
                    val value = headerLine.substring(colon + 1).trim()
                    when (key) {
                        "content-length" -> {
                            val parsedLen = value.toIntOrNull() ?: -1
                            if (parsedLen < 0 || parsedLen > maxAllowedBytes) {
                                writeResponse(output, 413, "application/json; charset=utf-8", """{"ok":false,"error":"payload_too_large"}""".toByteArray(Charsets.UTF_8))
                                output.flush()
                                return
                            }
                            contentLength = parsedLen
                        }
                        "content-type" -> contentTypeHeader = value
                        "x-auth-token" -> authTokenHeader = value
                        "authorization" -> {
                            if (value.startsWith("Bearer ", ignoreCase = true)) {
                                authTokenHeader = value.substring(7).trim()
                            }
                        }
                    }
                }
            }

            val queryToken = extractQueryParam(queryString, "token")
            val candidateAuth = authTokenHeader ?: queryToken

            val bodyString = if (contentLength > 0) {
                val buf = ByteArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val n = input.read(buf, readTotal, contentLength - readTotal)
                    if (n <= 0) break
                    readTotal += n
                }
                String(buf, 0, readTotal, Charsets.UTF_8)
            } else {
                ""
            }

            if (method == "OPTIONS") {
                writeResponse(output, 204, "text/plain", ByteArray(0))
                output.flush()
                return
            }

            if (method == "GET" && (rawPath == "/" || rawPath == "/index.html")) {
                writeResponse(output, 200, "text/html; charset=utf-8", WEB_UI_HTML.toByteArray(Charsets.UTF_8))
                output.flush()
                return
            }

            // Public static PWA assets only (required by iOS Safari / Android Chrome Home Screen install)
            if (method == "GET" && rawPath == "/manifest.json") {
                writeResponse(
                    output = output,
                    status = 200,
                    contentType = "application/manifest+json; charset=utf-8",
                    body = PWA_MANIFEST_JSON.toByteArray(Charsets.UTF_8),
                    cacheControl = "public, max-age=86400"
                )
                output.flush()
                return
            }

            if (method == "GET" && rawPath == "/icon.png") {
                val png = cachedIconPng ?: controller.getAppIconPngBytes()?.also { cachedIconPng = it }
                if (png != null && png.isNotEmpty()) {
                    writeResponse(
                        output = output,
                        status = 200,
                        contentType = "image/png",
                        body = png,
                        cacheControl = "public, max-age=86400"
                    )
                } else {
                    writeResponse(output, 404, "text/plain; charset=utf-8", "Not Found".toByteArray(Charsets.UTF_8))
                }
                output.flush()
                return
            }

            // Dedicated PIN -> Session Token exchange endpoint (unauthenticated entry)
            if (method == "POST" && rawPath == "/api/auth") {
                val lockedSecs = getPinThrottleRemainingSeconds(clientIp)
                if (lockedSecs > 0) {
                    writeRateLimitResponse(output, lockedSecs)
                    output.flush()
                    return
                }
                val submittedPin = extractPinFromRequest(bodyString, contentTypeHeader, queryString, authTokenHeader)
                if (isValidPin(submittedPin)) {
                    resetPinFailures(clientIp)
                    val okResp = JSONObject()
                        .put("ok", true)
                        .put("token", sessionToken)
                        .toString()
                    writeResponse(output, 200, "application/json; charset=utf-8", okResp.toByteArray(Charsets.UTF_8))
                } else {
                    val newLockSecs = recordPinFailure(clientIp)
                    if (newLockSecs > 0) {
                        writeRateLimitResponse(output, newLockSecs)
                    } else {
                        val errResp = JSONObject()
                            .put("ok", false)
                            .put("error", "invalid_pin")
                            .put("message", "არასწორი PIN კოდი")
                            .toString()
                        writeResponse(output, 401, "application/json; charset=utf-8", errResp.toByteArray(Charsets.UTF_8))
                    }
                }
                output.flush()
                return
            }

            // All other /api/* endpoints strictly require valid session token (or unlocked PIN)
            if (rawPath.startsWith("/api/")) {
                val authorizedByToken = isValidSessionToken(candidateAuth)
                val authorizedByPin = !authorizedByToken &&
                    getPinThrottleRemainingSeconds(clientIp) == 0 &&
                    isValidPin(candidateAuth)
                if (authorizedByToken || authorizedByPin) {
                    resetPinFailures(clientIp)
                } else {
                    val errResp = JSONObject()
                        .put("ok", false)
                        .put("error", "unauthorized")
                        .put("message", "სესია ამოიწურა — შეიყვანეთ PIN კოდი")
                        .toString()
                    writeResponse(output, 401, "application/json; charset=utf-8", errResp.toByteArray(Charsets.UTF_8))
                    output.flush()
                    return
                }
            }

            try {
                when {
                    method == "GET" && rawPath == "/api/state" -> {
                        val json = controller.buildStateJson().toString()
                        writeResponse(output, 200, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
                    }
                    method == "GET" && rawPath == "/api/now-playing" -> {
                        val json = controller.buildNowPlayingJson().toString()
                        writeResponse(output, 200, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
                    }
                    method == "GET" && rawPath == "/api/last-crash" -> {
                        val report = controller.getLastCrashReport() ?: "No crash recorded.\n"
                        writeResponse(output, 200, "text/plain; charset=utf-8", report.toByteArray(Charsets.UTF_8))
                    }
                    method == "GET" && rawPath == "/api/backup" -> {
                        val dateStamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                        val filename = "curlyplay-backup-$dateStamp.json"
                        val json = controller.onExportBackupJson().toString(2)
                        writeResponse(
                            output = output,
                            status = 200,
                            contentType = "application/json; charset=utf-8",
                            body = json.toByteArray(Charsets.UTF_8),
                            extraHeaders = "Content-Disposition: attachment; filename=\"$filename\"\r\n"
                        )
                    }
                    method == "POST" && rawPath == "/api/restore" -> {
                        val req = parseJsonObjectStrict(bodyString)
                        val ok = req != null && controller.onImportBackupJson(req)
                        val resp = JSONObject()
                            .put("ok", ok)
                            .put(
                                "message",
                                if (ok) "სარეზერვო ასლი წარმატებით აღდგა"
                                else "ფაილის ფორმატი არასწორია ან დაზიანებულია"
                            )
                            .toString()
                        writeResponse(output, if (ok) 200 else 400, "application/json; charset=utf-8", resp.toByteArray(Charsets.UTF_8))
                    }
                    method == "POST" && rawPath == "/api/cmd" -> {
                        val req = parseJsonObject(bodyString)
                        val action = req.optString("action", "").trim()
                        if (action in ALLOWED_COMMANDS) {
                            controller.onRemoteCommand(action)
                            writeJsonOk(output, true)
                        } else {
                            writeJsonOk(output, false)
                        }
                    }
                    method == "POST" && rawPath == "/api/play" -> {
                        val req = parseJsonObject(bodyString)
                        val url = req.optString("url", "").trim()
                        val ok = isSafeExternalStreamUrl(url) && controller.onPlayChannelByUrl(url)
                        writeJsonOk(output, ok)
                    }
                    method == "POST" && rawPath == "/api/cast" -> {
                        val req = parseJsonObject(bodyString)
                        val url = req.optString("url", "").trim()
                        val title = sanitizeText(req.optString("title", ""), 80).ifEmpty { null }
                        val ok = isSafeExternalStreamUrl(url) && controller.onCastStreamUrl(url, title)
                        writeJsonOk(output, ok)
                    }
                    method == "POST" && rawPath == "/api/favorite" -> {
                        val req = parseJsonObject(bodyString)
                        val url = req.optString("url", "").trim()
                        val ok = isSafeExternalStreamUrl(url) && controller.onToggleFavoriteByUrl(url)
                        writeJsonOk(output, ok)
                    }
                    method == "POST" && rawPath == "/api/order" -> {
                        val req = parseJsonObject(bodyString)
                        val pinned = parseSafeUrlList(req.optJSONArray("pinnedUrls"))
                        val customOrder = parseSafeUrlList(req.optJSONArray("customOrder"))
                        val favOrder = parseSafeUrlList(req.optJSONArray("favoritesOrder"))
                        val ok = (pinned != null || customOrder != null || favOrder != null) &&
                            controller.onUpdateChannelOrder(pinned, customOrder, favOrder)
                        writeJsonOk(output, ok)
                    }
                    method == "POST" && rawPath == "/api/visibility" -> {
                        val req = parseJsonObject(bodyString)
                        val type = req.optString("type", "").trim()
                        val hidden = req.optBoolean("hidden", false)
                        val ok = when (type) {
                            "channel" -> {
                                val url = req.optString("target", "").trim()
                                isSafeExternalStreamUrl(url) && controller.onSetVisibility("channel", url, hidden)
                            }
                            "category" -> {
                                val cat = sanitizeText(req.optString("target", ""), 60)
                                cat.isNotEmpty() && controller.onSetVisibility("category", cat, hidden)
                            }
                            else -> false
                        }
                        writeJsonOk(output, ok)
                    }
                    method == "POST" && rawPath == "/api/channel/add" -> {
                        val req = parseJsonObject(bodyString)
                        val name = sanitizeText(req.optString("name", ""), 80)
                        val category = sanitizeText(req.optString("category", ""), 40).ifEmpty { "ქართული" }
                        val url = req.optString("url", "").trim()
                        val refererRaw = req.optString("referer", "").trim()
                        val referer = if (refererRaw.isNotEmpty() && isSafeExternalStreamUrl(refererRaw)) refererRaw else null
                        val ok = name.isNotEmpty() && isSafeExternalStreamUrl(url) &&
                            controller.onAddCustomChannel(name, category, url, referer)
                        writeJsonOk(output, ok)
                    }
                    method == "POST" && rawPath == "/api/voice" -> {
                        val req = parseJsonObject(bodyString)
                        val query = sanitizeText(req.optString("query", ""), 120)
                        val rawLang = req.optString("lang", "ka-GE").trim()
                        val lang = when (rawLang) {
                            "ka-GE", "ru-RU", "en-US" -> rawLang
                            else -> "ka-GE"
                        }
                        if (query.isEmpty()) {
                            val emptyResp = JSONObject()
                                .put("ok", false)
                                .put("type", "empty")
                                .put("message", "მოთხოვნა ცარიელია")
                                .toString()
                            writeResponse(output, 400, "application/json; charset=utf-8", emptyResp.toByteArray(Charsets.UTF_8))
                        } else {
                            val result = controller.onVoiceQuery(query, lang).toString()
                            writeResponse(output, 200, "application/json; charset=utf-8", result.toByteArray(Charsets.UTF_8))
                        }
                    }
                    method == "POST" && rawPath == "/api/m3u/add" -> {
                        val req = parseJsonObject(bodyString)
                        val url = req.optString("url", "").trim()
                        val ok = isSafeExternalStreamUrl(url) && controller.onAddCustomM3u(url)
                        writeJsonOk(output, ok)
                    }
                    else -> {
                        writeResponse(output, 404, "text/plain; charset=utf-8", "Not Found".toByteArray(Charsets.UTF_8))
                    }
                }
            } catch (_: Exception) {
                val errResp = JSONObject()
                    .put("ok", false)
                    .put("error", "server_error")
                    .put("message", "სერვერის შეცდომა")
                    .toString()
                writeResponse(output, 500, "application/json; charset=utf-8", errResp.toByteArray(Charsets.UTF_8))
            }
            output.flush()
        } catch (_: Exception) {
            // Ignore dropped client sockets
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
                // Ignore
            }
        }
    }

    private fun parseSafeUrlList(arr: JSONArray?): List<String>? {
        if (arr == null) return null
        val out = ArrayList<String>(arr.length().coerceAtMost(500))
        for (i in 0 until arr.length().coerceAtMost(500)) {
            val u = arr.optString(i, "").trim()
            if (isSafeExternalStreamUrl(u) && !out.contains(u)) {
                out.add(u)
            }
        }
        return out
    }

    private fun decodeUrlComponent(raw: String): String {
        return try {
            URLDecoder.decode(raw, "UTF-8")
        } catch (_: Exception) {
            raw
        }
    }

    private fun extractQueryParam(query: String, name: String): String? {
        if (query.isBlank()) return null
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0 && pair.substring(0, eq) == name) {
                return decodeUrlComponent(pair.substring(eq + 1)).trim().ifEmpty { null }
            }
        }
        return null
    }

    private fun extractPinFromRequest(
        body: String,
        contentType: String,
        queryString: String,
        authHeader: String?
    ): String? {
        val trimmedBody = body.trim()
        if (trimmedBody.isNotEmpty()) {
            val lowerType = contentType.lowercase(Locale.ROOT)
            if (trimmedBody.startsWith("{") || lowerType.contains("json")) {
                val obj = parseJsonObjectStrict(trimmedBody)
                if (obj != null && obj.has("pin")) {
                    val jsonPin = obj.optString("pin", "").trim()
                    if (jsonPin.isNotEmpty()) return jsonPin
                }
            }
            if (lowerType.contains("application/x-www-form-urlencoded") || trimmedBody.contains("=")) {
                val formPin = extractQueryParam(trimmedBody, "pin")
                if (!formPin.isNullOrEmpty()) return formPin
            }
        }
        return extractQueryParam(queryString, "pin")
            ?: authHeader?.trim()?.ifEmpty { null }
    }

    private fun parseJsonObject(raw: String): JSONObject {
        return try {
            if (raw.isBlank()) JSONObject() else JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun parseJsonObjectStrict(raw: String): JSONObject? {
        return try {
            if (raw.isBlank()) null else JSONObject(raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun writeJsonOk(output: BufferedOutputStream, ok: Boolean) {
        val resp = JSONObject().put("ok", ok).toString()
        writeResponse(output, if (ok) 200 else 400, "application/json; charset=utf-8", resp.toByteArray(Charsets.UTF_8))
    }

    private fun writeResponse(
        output: BufferedOutputStream,
        status: Int,
        contentType: String,
        body: ByteArray,
        extraHeaders: String = "",
        cacheControl: String = "no-store"
    ) {
        val reason = when (status) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            413 -> "Payload Too Large"
            429 -> "Too Many Requests"
            500 -> "Internal Server Error"
            else -> "Not Found"
        }
        val headers = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Cache-Control: ").append(cacheControl).append("\r\n")
            if (extraHeaders.isNotEmpty()) append(extraHeaders)
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) {
            output.write(body)
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        var stored = 0
        var drained = 0
        var sawAny = false
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (!sawAny) null else out.toString("UTF-8")
            }
            sawAny = true
            if (b == '\n'.code) break
            if (b != '\r'.code) {
                if (stored < MAX_HEADER_LINE_BYTES) {
                    out.write(b)
                    stored++
                }
                drained++
                if (drained > MAX_HEADER_DRAIN_BYTES) {
                    throw IOException("HTTP header line too long")
                }
            }
        }
        return out.toString("UTF-8")
    }

    companion object {
        const val DEFAULT_PORT = 8787
        private const val MAX_BODY_BYTES = 8 * 1024
        private const val MAX_ORDER_BODY_BYTES = 64 * 1024
        private const val MAX_RESTORE_BODY_BYTES = 128 * 1024
        private const val MAX_HEADER_LINE_BYTES = 8 * 1024
        private const val MAX_HEADER_DRAIN_BYTES = 64 * 1024
        private const val MAX_HEADER_COUNT = 100
        private const val RATE_WINDOW_MS = 10_000L
        private const val RATE_MAX_REQUESTS = 60
        private const val PIN_FAIL_WINDOW_MS = 60_000L
        private const val PIN_MAX_FAILED_ATTEMPTS = 5
        private const val PIN_COOLDOWN_MS = 30_000L

        private val ALLOWED_COMMANDS = setOf(
            "ch_up", "ch_down", "play_pause", "live", "recall",
            "audio_only", "vol_up", "vol_down", "mute",
            "aspect", "night", "warm_filter", "night_audio", "low_internet",
            "quick_bar", "epg_grid", "on_now"
        )

        fun sanitizeText(raw: String, maxLen: Int): String {
            val cleaned = buildString(raw.length) {
                for (ch in raw.trim()) {
                    if (ch >= ' ' && ch != '<' && ch != '>' && ch != '"' && ch != '\'') {
                        append(ch)
                    }
                }
            }
            return if (cleaned.length > maxLen) cleaned.substring(0, maxLen) else cleaned
        }

        fun isSafeExternalStreamUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty() || trimmed.length > 2048) return false
            val lower = trimmed.lowercase(Locale.ROOT)
            if (lower.startsWith("file:") || lower.startsWith("content:") ||
                lower.startsWith("javascript:") || lower.startsWith("data:")
            ) {
                return false
            }
            return try {
                val uri = URI(trimmed)
                val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
                if (scheme != "http" && scheme != "https") return false
                val host = uri.host?.lowercase(Locale.ROOT)?.trim('[', ']') ?: return false
                if (host.isEmpty()) return false
                if (host == "localhost" || host.endsWith(".localhost") || host == "::1" || host == "0.0.0.0") {
                    return false
                }
                if (host.startsWith("127.") || host.startsWith("169.254.")) {
                    return false
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        fun getLocalIpAddress(): String? {
            var fallback: String? = null
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                while (interfaces.hasMoreElements()) {
                    val iface = interfaces.nextElement()
                    if (!iface.isUp || iface.isLoopback) continue
                    val name = iface.name.lowercase(Locale.ROOT)
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val ip = addr.hostAddress ?: continue
                            if (name.startsWith("wlan") || name.startsWith("eth")) {
                                return ip
                            }
                            if (fallback == null) fallback = ip
                        }
                    }
                }
            } catch (_: Exception) {
                return null
            }
            return fallback
        }

        private val PWA_MANIFEST_JSON = """
{
  "name": "CurlyPlay Remote",
  "short_name": "CurlyPlay",
  "display": "standalone",
  "start_url": "/",
  "theme_color": "#111115",
  "background_color": "#111115",
  "icons": [
    {
      "src": "/icon.png",
      "sizes": "192x192",
      "type": "image/png",
      "purpose": "any maskable"
    }
  ]
}
        """.trimIndent()

        private val WEB_UI_HTML = """
<!DOCTYPE html>
<html lang="ka">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,viewport-fit=cover">
<meta name="theme-color" content="#111115">
<meta name="apple-mobile-web-app-capable" content="yes">
<meta name="mobile-web-app-capable" content="yes">
<meta name="apple-mobile-web-app-status-bar-style" content="black-translucent">
<meta name="apple-mobile-web-app-title" content="CurlyPlay">
<link rel="manifest" href="/manifest.json">
<link rel="apple-touch-icon" href="/icon.png">
<link rel="icon" type="image/png" href="/icon.png">
<title>CurlyPlay პულტი</title>
<style>
:root{--bg:#111115;--card:rgba(20,20,27,.92);--card2:rgba(30,30,40,.9);--border:rgba(255,255,255,.12);--border-strong:rgba(255,255,255,.26);--accent:#fff;--text:#fff;--sub:#a6a6b0;--muted:#6e6e78;--red:#ff5252;--red-bg:rgba(255,82,82,.16)}
*{box-sizing:border-box;margin:0;padding:0;-webkit-tap-highlight-color:transparent;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif}
body{background:radial-gradient(circle at top,#191924 0%,#111115 58%);color:var(--text);min-height:100vh;padding:calc(16px + env(safe-area-inset-top)) 14px calc(96px + env(safe-area-inset-bottom));max-width:560px;margin:0 auto}
.hdr{display:flex;align-items:center;justify-content:space-between;padding:4px 2px 14px}
.brand-wrap{display:flex;align-items:center;gap:10px}
.logo-mark{width:30px;height:30px;border-radius:9px;background:#1e1e26;border:1px solid var(--border-strong);display:flex;align-items:center;justify-content:center}
.brand{font-size:19px;font-weight:700;letter-spacing:.2px}
.badge{font-size:11px;font-weight:600;color:var(--sub);background:rgba(255,255,255,.08);border:1px solid var(--border);padding:4px 10px;border-radius:999px}
.card{background:var(--card);border:1px solid var(--border);border-radius:20px;padding:16px;margin-bottom:12px}
.now-top{display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:8px}
.now-lbl{font-size:10px;font-weight:700;color:var(--muted);text-transform:uppercase;letter-spacing:.6px}
.live-pill{display:inline-flex;align-items:center;gap:6px;background:var(--red-bg);border:1px solid rgba(255,82,82,.35);color:var(--red);font-size:10px;font-weight:700;padding:3px 9px;border-radius:999px;letter-spacing:.5px}
.live-dot{width:6px;height:6px;border-radius:50%;background:var(--red)}
.now-title-row{display:flex;align-items:center;gap:8px}
.now-num{font-size:11px;font-weight:700;color:var(--sub);background:rgba(255,255,255,.08);border:1px solid var(--border);padding:2px 8px;border-radius:999px;flex-shrink:0}
.now-name{font-size:20px;font-weight:700;line-height:1.25;word-break:break-word}
.now-cat{font-size:12px;color:var(--sub);margin-top:3px}
.now-epg{margin-top:10px;padding-top:10px;border-top:1px solid var(--border);display:none}
.now-epg-row{display:flex;align-items:center;justify-content:space-between;gap:8px}
.now-epg-title{font-size:13px;font-weight:600;color:var(--text);overflow:hidden;text-overflow:ellipsis;white-space:nowrap;flex:1}
.now-epg-time{font-size:11px;color:var(--sub);font-family:monospace;flex-shrink:0}
.epg-track{height:3px;width:100%;background:rgba(255,255,255,.12);border-radius:999px;overflow:hidden;margin-top:7px}
.epg-fill{height:100%;width:0%;background:#fff;border-radius:999px;transition:width .3s ease}
.now-pills{display:flex;flex-wrap:wrap;gap:6px;margin-top:9px}
.micro-pill{font-size:10px;font-weight:700;color:var(--sub);background:rgba(255,255,255,.08);border:1px solid var(--border);padding:3px 8px;border-radius:999px}
.micro-pill.warn{color:#fbbf24;border-color:rgba(251,191,36,.35);background:rgba(251,191,36,.12)}
.grid{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;margin-bottom:12px}
.btn{background:var(--card2);color:var(--text);border:1px solid var(--border);border-radius:15px;padding:15px 10px;font-size:13px;font-weight:600;cursor:pointer;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:6px;transition:transform .12s cubic-bezier(.2,.8,.2,1),background .12s,border-color .12s;touch-action:manipulation}
.btn:active{transform:scale(.95);background:rgba(255,255,255,.16);border-color:var(--accent)}
.btn-primary{background:#fff;color:#111115;border-color:#fff}
.btn-primary:active{background:#e4e4ec}
.btn-live{color:var(--red);border-color:rgba(255,82,82,.32);background:var(--red-bg)}
.btn-row{display:grid;grid-template-columns:repeat(2,1fr);gap:8px}
.chip{background:rgba(255,255,255,.07);border:1px solid var(--border);color:var(--text);border-radius:14px;padding:11px 8px;font-size:12px;font-weight:600;text-align:center;cursor:pointer;transition:transform .12s,background .12s}
.chip:active{transform:scale(.96);background:rgba(255,255,255,.18);border-color:#fff}
.section-lbl{font-size:11px;font-weight:700;color:var(--muted);text-transform:uppercase;letter-spacing:.7px;margin:2px 2px 10px}
input[type="text"],input[type="tel"],input:not([type]){width:100%;background:#111118;color:var(--text);border:1px solid var(--border);border-radius:14px;padding:12px 14px;font-size:14px;margin-bottom:10px;outline:none;transition:border-color .15s}
input:focus{border-color:#fff}
input::placeholder{color:var(--muted)}
.bar-row{display:flex;align-items:center;gap:8px;margin-bottom:10px}
.bar-row input{margin-bottom:0;flex:1}
.mode-btn{white-space:nowrap;padding:11px 13px;border-radius:14px;font-size:12px;font-weight:700;background:rgba(255,255,255,.08);border:1px solid var(--border);color:var(--text);cursor:pointer}
.mode-btn.on{background:#fff;color:#111115;border-color:#fff}
.tabs{display:flex;gap:7px;overflow-x:auto;padding-bottom:10px;margin-bottom:6px;scrollbar-width:none}
.tabs::-webkit-scrollbar{display:none}
.tab{white-space:nowrap;padding:8px 13px;border-radius:999px;font-size:12px;font-weight:600;background:rgba(255,255,255,.07);border:1px solid var(--border);color:var(--sub);cursor:pointer;display:inline-flex;align-items:center;gap:6px}
.tab.active{background:#fff;color:#111115;border-color:#fff}
.tab.hidden-cat{opacity:.45;text-decoration:line-through}
.tab-cnt{font-size:10px;opacity:.72}
.list{display:flex;flex-direction:column;gap:8px}
.ch{display:flex;align-items:center;justify-content:space-between;background:var(--card);border:1px solid var(--border);border-radius:16px;padding:11px 13px;text-align:left;color:var(--text);cursor:pointer;transition:transform .12s,border-color .12s,background .12s;gap:8px}
.ch:active{transform:scale(.99)}
.ch.playing{border-color:#fff;background:rgba(255,255,255,.12)}
.ch.is-hidden{opacity:.46}
.ch.drag-over{border-color:#4da3ff;background:rgba(77,163,255,.15)}
.ch-main{flex:1;min-width:0}
.ch-name{font-size:14px;font-weight:600;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.ch-cat{font-size:11px;color:var(--sub);margin-top:2px}
.ch-dot{width:8px;height:8px;border-radius:50%;background:#fff;flex-shrink:0}
.ch-num{font-size:11px;font-weight:700;color:var(--sub);background:rgba(255,255,255,.08);padding:3px 7px;border-radius:999px;flex-shrink:0}
.act-grp{display:flex;align-items:center;gap:4px;flex-shrink:0}
.mini{background:rgba(255,255,255,.08);border:1px solid var(--border);color:var(--text);border-radius:9px;padding:6px 8px;font-size:11px;font-weight:700;cursor:pointer;min-width:30px;text-align:center}
.mini.on{background:#fff;color:#111115;border-color:#fff}
.mini:active{transform:scale(.94)}
.full-btn{width:100%;padding:13px 16px;border-radius:14px;font-size:14px;font-weight:700;cursor:pointer;border:1px solid var(--border);background:var(--card2);color:#fff;transition:transform .12s}
.full-btn.primary{background:#fff;color:#111115;border-color:#fff}
.full-btn:active{transform:scale(.97)}
.btn-pair{display:grid;grid-template-columns:1fr 1fr;gap:8px;margin-top:8px}
details{background:var(--card);border:1px solid var(--border);border-radius:20px;padding:14px 16px;margin-bottom:12px}
summary{font-size:14px;font-weight:600;cursor:pointer;color:var(--text);list-style:none;display:flex;align-items:center;justify-content:space-between}
.form{margin-top:12px}
.page{display:none}
.page.active{display:block}
.bnav{position:fixed;bottom:calc(14px + env(safe-area-inset-bottom));left:50%;transform:translateX(-50%);width:calc(100% - 28px);max-width:532px;background:rgba(18,18,24,.95);border:1px solid var(--border-strong);border-radius:999px;padding:6px;display:grid;grid-template-columns:repeat(3,1fr);gap:6px;box-shadow:0 12px 32px rgba(0,0,0,.55);z-index:20}
.nav-btn{border:none;background:transparent;color:var(--sub);border-radius:999px;padding:10px 8px;font-size:12px;font-weight:600;cursor:pointer;display:flex;align-items:center;justify-content:center;gap:6px;transition:background .15s,color .15s,transform .12s}
.nav-btn.active{background:#fff;color:#111115}
.nav-btn:active{transform:scale(.96)}
.pin-box{background:var(--card);border:1px solid var(--border-strong);border-radius:22px;padding:24px 20px;text-align:center;margin-top:48px;display:none}
.voice-top{display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:10px}
.lang-grp{display:flex;gap:5px}
.lang-pill{background:rgba(255,255,255,.07);border:1px solid var(--border);color:var(--sub);border-radius:999px;padding:4px 9px;font-size:11px;font-weight:700;cursor:pointer}
.lang-pill.active{background:#fff;color:#111115;border-color:#fff}
.mic-row{display:flex;align-items:center;gap:8px}
.mic-btn{display:inline-flex;align-items:center;justify-content:center;gap:7px;background:#fff;color:#111115;border:1px solid #fff;border-radius:14px;padding:11px 14px;font-size:13px;font-weight:700;cursor:pointer;white-space:nowrap;flex-shrink:0;transition:transform .12s,background .15s}
.mic-btn.listening{background:var(--red);color:#fff;border-color:var(--red)}
.mic-btn:active{transform:scale(.96)}
.mic-row input{margin-bottom:0;flex:1;padding:11px 12px;font-size:13px}
.voice-status{font-size:12px;color:var(--sub);margin-top:8px;line-height:1.4;min-height:16px}
.voice-res{display:flex;flex-direction:column;gap:6px;margin-top:8px}
.voice-item{display:flex;align-items:center;justify-content:space-between;gap:8px;background:rgba(255,255,255,.06);border:1px solid var(--border);border-radius:13px;padding:9px 12px;cursor:pointer}
.voice-item:active{background:rgba(255,255,255,.15);border-color:#fff}
.voice-tag{font-size:10px;font-weight:700;padding:3px 7px;border-radius:999px;background:rgba(255,255,255,.1);color:var(--sub);flex-shrink:0}
.voice-tag.live{background:var(--red-bg);color:var(--red);border:1px solid rgba(255,82,82,.35)}
.toast{position:fixed;top:16px;left:50%;transform:translateX(-50%);background:#1c1c25;border:1px solid var(--border-strong);color:#fff;padding:10px 18px;border-radius:999px;font-size:13px;font-weight:600;display:none;z-index:40;box-shadow:0 8px 24px rgba(0,0,0,.5)}
svg{width:17px;height:17px;stroke:currentColor;fill:none;stroke-width:2;stroke-linecap:round;stroke-linejoin:round;flex-shrink:0}
</style>
</head>
<body>
<div class="hdr">
  <div class="brand-wrap">
    <div class="logo-mark"><svg viewBox="0 0 24 24"><polygon points="8,5 19,12 8,19" stroke="#fff" stroke-dasharray="6 3"/></svg></div>
    <div class="brand">CurlyPlay</div>
  </div>
  <div class="badge" id="hdrStatus">Wi-Fi პულტი</div>
</div>

<div class="pin-box" id="pinBox">
  <div style="font-size:18px;font-weight:700;margin-bottom:8px">შეიყვანეთ 4-ნიშნა PIN</div>
  <div style="font-size:13px;color:var(--sub);margin-bottom:16px">PIN კოდი ნაჩვენებია TV-ის Wi-Fi პულტის ფანჯარაში</div>
  <input id="pinInput" type="tel" inputmode="numeric" pattern="[0-9]*" autocomplete="one-time-code" maxlength="4" placeholder="0000" onkeydown="if(event.key==='Enter')submitPin()" oninput="clearPinError()" style="text-align:center;font-size:24px;letter-spacing:8px">
  <div id="pinError" style="font-size:13px;color:var(--red);margin:-2px 0 12px;min-height:18px;font-weight:600"></div>
  <button class="full-btn primary" id="btnPinSubmit" onclick="submitPin()">შესვლა</button>
</div>

<div id="appBox" style="display:none">
  <!-- TAB 1: REMOTE -->
  <div id="pageRemote" class="page active">
    <div class="card">
      <div class="now-top">
        <div style="display:flex;align-items:center;gap:8px">
          <span class="live-pill" id="liveBadge"><span class="live-dot"></span><span id="liveBadgeTxt">LIVE</span></span>
          <span class="now-lbl">ახლა გადის ტელევიზორზე</span>
        </div>
        <span style="font-size:12px;color:var(--sub)" id="nowState">უყურებთ</span>
      </div>
      <div class="now-title-row">
        <span class="now-num" id="nowNum" style="display:none"></span>
        <div class="now-name" id="nowName">—</div>
      </div>
      <div class="now-cat" id="nowCat"></div>
      <div class="now-epg" id="nowEpgBox">
        <div class="now-epg-row">
          <div class="now-epg-title" id="nowEpgTitle"></div>
          <div class="now-epg-time" id="nowEpgTime"></div>
        </div>
        <div class="epg-track"><div class="epg-fill" id="nowEpgBar"></div></div>
      </div>
      <div class="now-pills" id="nowPills" style="display:none"></div>
    </div>

    <div class="card">
      <div class="voice-top">
        <div class="section-lbl" style="margin:0">ხმოვანი ძებნა და მართვა</div>
        <div class="lang-grp">
          <button class="lang-pill active" id="langKa" onclick="setVoiceLang('ka-GE')">ქარ</button>
          <button class="lang-pill" id="langRu" onclick="setVoiceLang('ru-RU')">РУС</button>
          <button class="lang-pill" id="langEn" onclick="setVoiceLang('en-US')">ENG</button>
        </div>
      </div>
      <div class="mic-row">
        <button class="mic-btn" id="btnVoiceMic" onclick="startVoiceSearch()">
          <svg viewBox="0 0 24 24"><rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0"/><line x1="12" y1="18" x2="12" y2="21"/><line x1="8" y1="21" x2="16" y2="21"/></svg>
          <span id="micBtnLabel">ხმა</span>
        </button>
        <input id="voiceInput" placeholder="არხი, გადაცემა ან ბრძანება..." onkeydown="if(event.key==='Enter')sendTextVoice()">
        <button class="mode-btn" onclick="sendTextVoice()">OK</button>
      </div>
      <div class="voice-status" id="voiceStatus">მაგ: „იმედი“, „წინა არხი“, „გააჩერე“, „ღამის ფილტრი“, „720p“</div>
      <div class="voice-res" id="voiceResults"></div>
    </div>

    <div class="grid">
      <button class="btn" onclick="cmd('ch_down')">CH-</button>
      <button class="btn btn-primary" onclick="cmd('play_pause')">Play / Pause</button>
      <button class="btn" onclick="cmd('ch_up')">CH+</button>
      <button class="btn" onclick="cmd('recall')">წინა არხი (Recall)</button>
      <button class="btn btn-live" onclick="cmd('live')">LIVE</button>
      <button class="btn" onclick="cmd('audio_only')">მხოლოდ ხმა</button>
      <button class="btn" onclick="cmd('vol_down')">Vol-</button>
      <button class="btn" onclick="cmd('mute')">Mute</button>
      <button class="btn" onclick="cmd('vol_up')">Vol+</button>
    </div>

    <div class="card">
      <div class="section-lbl">სწრაფი კონტროლი</div>
      <div class="btn-row">
        <button class="chip" onclick="cmd('on_now')">ახლა გადის</button>
        <button class="chip" onclick="cmd('epg_grid')">პროგრამა (EPG)</button>
        <button class="chip" onclick="cmd('recall')">წინა არხი (Recall)</button>
        <button class="chip" onclick="cmd('quick_bar')">სწრაფი პანელი</button>
        <button class="chip" onclick="cmd('night_audio')">ღამის ხმა</button>
        <button class="chip" onclick="cmd('warm_filter')">თბილი ფილტრი</button>
        <button class="chip" onclick="cmd('low_internet')">720p</button>
        <button class="chip" onclick="cmd('night')">ღამის რეჟიმი</button>
        <button class="chip" onclick="cmd('aspect')">მასშტაბი</button>
      </div>
    </div>
  </div>

  <!-- TAB 2: CHANNELS + DRAG/DROP ORDER & VISIBILITY -->
  <div id="pageChannels" class="page">
    <div class="bar-row">
      <input id="search" placeholder="არხის ძებნა..." oninput="renderChannels()">
      <button class="mode-btn" id="btnManageMode" onclick="toggleManageMode()">რიგითობა</button>
    </div>
    <div class="card" id="catVisCard" style="display:none;padding:12px 14px">
      <div class="section-lbl" style="margin-bottom:8px">კატეგორიების ჩვენება / დამალვა</div>
      <div class="tabs" id="catVisTabs" style="padding-bottom:2px;margin-bottom:0"></div>
    </div>
    <div class="tabs" id="catTabs"></div>
    <div class="list" id="chList"></div>
  </div>

  <!-- TAB 3: CAST / BACKUP / ADD -->
  <div id="pageCast" class="page">
    <div class="card">
      <div class="section-lbl">პირდაპირი გაშვება (Cast URL)</div>
      <div style="font-size:12px;color:var(--sub);margin-bottom:12px;line-height:1.45">ჩასვით http/https (.m3u8, .mp4 ან ლაივ სტრიმი) და გაუშვით TV-ზე სიის შეცვლის გარეშე.</div>
      <input id="castUrl" placeholder="https://example.com/stream.m3u8">
      <input id="castTitle" placeholder="სათაური (არასავალდებულო)">
      <button class="full-btn primary" onclick="castUrl()">გაშვება TV-ზე</button>
    </div>

    <div class="card">
      <div class="section-lbl">სარეზერვო ასლი v2 (Backup / Restore)</div>
      <div style="font-size:12px;color:var(--sub);margin-bottom:10px;line-height:1.45">შეინახეთ ან აღადგინეთ ფავორიტები, არხების რიგითობა, A/V სინქრონიზაცია, ფერადი ღილაკები, სუბტიტრები, თბილი ფილტრი, ღამის ხმა, 720p რეჟიმი, M3U და VOD გაგრძელების პროგრესი (.json).</div>
      <button class="full-btn" onclick="downloadBackup()">ასლის ჩამოტვირთვა (.json)</button>
      <div style="margin-top:12px;padding-top:12px;border-top:1px solid var(--border)">
        <input id="restoreFile" type="file" accept=".json,application/json" style="width:100%;font-size:12px;color:var(--sub);margin-bottom:8px">
        <button class="full-btn primary" onclick="uploadRestore()">ასლის აღდგენა TV-ზე</button>
      </div>
    </div>

    <details>
      <summary><span>+ ახალი არხის შენახვა სიაში</span><span style="color:var(--sub)">+</span></summary>
      <div class="form">
        <input id="cName" placeholder="არხის სახელი">
        <input id="cCat" placeholder="კატეგორია (მაგ: ქართული)">
        <input id="cUrl" placeholder="სტრიმის URL (http/https)">
        <input id="cRef" placeholder="Referer (არასავალდებულო)">
        <button class="full-btn" onclick="addChannel()">შენახვა</button>
      </div>
    </details>

    <details>
      <summary><span>+ M3U პლეილისტის დამატება</span><span style="color:var(--sub)">+</span></summary>
      <div class="form">
        <input id="m3uUrl" placeholder="https://example.com/playlist.m3u">
        <button class="full-btn" onclick="addM3u()">M3U დამატება</button>
      </div>
    </details>
  </div>

  <!-- BOTTOM NAVIGATION -->
  <nav class="bnav">
    <button class="nav-btn active" id="navRemote" onclick="switchTab('remote')">პულტი</button>
    <button class="nav-btn" id="navChannels" onclick="switchTab('channels')">არხები</button>
    <button class="nav-btn" id="navCast" onclick="switchTab('cast')">Cast / ასლი</button>
  </nav>
</div>

<div class="toast" id="toast"></div>
<script>
const params=new URLSearchParams(location.search);
let authToken=params.get('token')||sessionStorage.getItem('cp_token')||'';
if(params.get('token')){sessionStorage.setItem('cp_token',authToken);history.replaceState({},'',location.pathname);}
let state={channels:[],allChannels:[],categories:[],allCategories:[],favorites:[],pinnedUrls:[],hiddenChannels:[],hiddenCategories:[],currentUrl:''};
let selectedCat='ALL';
let manageMode=false;
let dragSrcUrl=null;
let toastTimer=null;
let voiceLang='ka-GE';
let activeRecognition=null;
function setVoiceLang(lang){
  voiceLang=lang;
  document.getElementById('langKa').classList.toggle('active',lang==='ka-GE');
  document.getElementById('langRu').classList.toggle('active',lang==='ru-RU');
  document.getElementById('langEn').classList.toggle('active',lang==='en-US');
}
function setMicListening(on){
  const b=document.getElementById('btnVoiceMic');
  const l=document.getElementById('micBtnLabel');
  if(b)b.classList.toggle('listening',on);
  if(l)l.textContent=on?'ვუსმენ...':'ხმა';
}
function renderVoiceResults(items){
  const box=document.getElementById('voiceResults');
  if(!box)return;
  box.textContent='';
  if(!items||!items.length)return;
  items.forEach(item=>{
    const row=document.createElement('div');
    row.className='voice-item';
    const wrap=document.createElement('div');
    wrap.className='ch-main';
    const t=document.createElement('div');
    t.className='ch-name';
    t.textContent=item.title||item.channelName||'';
    const sub=document.createElement('div');
    sub.className='ch-cat';
    sub.textContent=item.channelName||'';
    wrap.appendChild(t);
    wrap.appendChild(sub);
    const tag=document.createElement('span');
    tag.className='voice-tag'+(item.isLive?' live':'');
    tag.textContent=item.isLive?'LIVE':(item.time||'');
    row.appendChild(wrap);
    row.appendChild(tag);
    row.onclick=()=>{if(item.url)playUrl(item.url);};
    box.appendChild(row);
  });
}
async function submitVoiceQuery(query){
  const clean=(query||'').trim();
  if(!clean)return;
  const st=document.getElementById('voiceStatus');
  if(st)st.textContent='„'+clean+'“ — მუშავდება...';
  try{
    const r=await api('/api/voice',{query:clean,lang:voiceLang});
    if(st)st.textContent=r.message||(r.ok?'შესრულდა':'ვერ მოიძებნა');
    renderVoiceResults(r.results||[]);
    if(r.ok&&r.type!=='not_found'){
      showToast(r.message||'შესრულდა');
      setTimeout(loadState,350);
    }
  }catch(e){
    if(st)st.textContent='კავშირის შეცდომა';
  }
}
function sendTextVoice(){
  const inp=document.getElementById('voiceInput');
  if(!inp)return;
  const q=inp.value.trim();
  if(!q)return;
  submitVoiceQuery(q);
}
function startVoiceSearch(){
  const SR=window.SpeechRecognition||window.webkitSpeechRecognition;
  const st=document.getElementById('voiceStatus');
  if(!SR){
    if(st)st.textContent='თქვენს ბრაუზერს ხმოვანი ამოცნობა არ აქვს — გამოიყენეთ ტექსტური ველი გვერდით (Chrome/Android რეკომენდებულია)';
    showToast('ბრაუზერს ხმოვანი ძებნა არ აქვს');
    return;
  }
  if(activeRecognition){
    try{activeRecognition.stop();}catch(e){}
    activeRecognition=null;
    setMicListening(false);
    return;
  }
  try{
    const rec=new SR();
    activeRecognition=rec;
    rec.lang=voiceLang;
    rec.interimResults=false;
    rec.maxAlternatives=1;
    setMicListening(true);
    if(st)st.textContent='ისაუბრეთ... ('+voiceLang+')';
    rec.onresult=(ev)=>{
      const text=ev.results&&ev.results[0]&&ev.results[0][0]?ev.results[0][0].transcript:'';
      if(text){
        const inp=document.getElementById('voiceInput');
        if(inp)inp.value=text;
        submitVoiceQuery(text);
      }
    };
    rec.onerror=(ev)=>{
      if(st)st.textContent='ხმოვანი ამოცნობა ვერ მოხერხდა ('+(ev.error||'error')+') — შეგიძლიათ აკრიფოთ გვერდით';
    };
    rec.onend=()=>{
      activeRecognition=null;
      setMicListening(false);
    };
    rec.start();
  }catch(e){
    activeRecognition=null;
    setMicListening(false);
    if(st)st.textContent='მიკროფონზე წვდომა დაბლოკილია (HTTPS ან ბრაუზერის ნებართვა) — გამოიყენეთ ტექსტური ველი';
  }
}
function showToast(m){const t=document.getElementById('toast');t.textContent=m;t.style.display='block';clearTimeout(toastTimer);toastTimer=setTimeout(()=>t.style.display='none',2600);}
function setPinError(m){const e=document.getElementById('pinError');if(e)e.textContent=m||'';}
function clearPinError(){setPinError('');}
function showPin(errMsg){
  document.getElementById('pinBox').style.display='block';
  document.getElementById('appBox').style.display='none';
  if(typeof errMsg==='string')setPinError(errMsg);
  const inp=document.getElementById('pinInput');
  if(inp)setTimeout(()=>{try{inp.focus();}catch(e){}},60);
}
function showApp(){clearPinError();document.getElementById('pinBox').style.display='none';document.getElementById('appBox').style.display='block';}
function switchTab(t){
  ['remote','channels','cast'].forEach(k=>{
    const cap=k.charAt(0).toUpperCase()+k.slice(1);
    document.getElementById('page'+cap).classList.toggle('active',k===t);
    document.getElementById('nav'+cap).classList.toggle('active',k===t);
  });
}
function toggleManageMode(){
  manageMode=!manageMode;
  document.getElementById('btnManageMode').classList.toggle('on',manageMode);
  document.getElementById('catVisCard').style.display=manageMode?'block':'none';
  renderCatVis();renderChannels();
}
async function api(path,body){
  const headers={'X-Auth-Token':authToken};
  if(body)headers['Content-Type']='application/json';
  const r=await fetch(path,{method:body?'POST':'GET',headers,body:body?JSON.stringify(body):undefined});
  if(r.status===401){
    authToken='';
    sessionStorage.removeItem('cp_token');
    showPin('სესია ამოიწურა — შეიყვანეთ PIN კოდი');
    throw new Error('auth');
  }
  if(r.status===429){
    let data={};
    try{data=await r.json();}catch(e){}
    const secs=data.retryAfterSeconds||10;
    showToast('ძალიან ბევრი მცდელობა — სცადეთ '+secs+' წამში');
    throw new Error('rate_limit');
  }
  if(!r.ok){
    throw new Error('http_'+r.status);
  }
  return r.json();
}
async function submitPin(){
  const inp=document.getElementById('pinInput');
  const btn=document.getElementById('btnPinSubmit');
  const pin=(inp?inp.value:'').replace(/\D/g,'').trim();
  if(pin.length<4){
    setPinError('შეიყვანეთ 4-ნიშნა PIN კოდი');
    if(inp)inp.focus();
    return;
  }
  clearPinError();
  if(btn)btn.disabled=true;
  try{
    const r=await fetch('/api/auth',{
      method:'POST',
      headers:{'Content-Type':'application/json'},
      body:JSON.stringify({pin:pin})
    });
    let data={};
    try{data=await r.json();}catch(e){}
    if(r.status===401){
      const msg=data.message||'არასწორი PIN კოდი';
      setPinError(msg);
      showToast(msg);
      if(inp){inp.focus();inp.select();}
      return;
    }
    if(r.status===429){
      const secs=data.retryAfterSeconds||30;
      const msg=data.message||('ძალიან ბევრი მცდელობა — სცადეთ '+secs+' წამში');
      setPinError(msg);
      showToast(msg);
      return;
    }
    if(!r.ok||!data.ok||!data.token){
      const msg=data.message||'ავტორიზაციის შეცდომა ('+r.status+')';
      setPinError(msg);
      showToast(msg);
      return;
    }
    authToken=data.token;
    sessionStorage.setItem('cp_token',authToken);
    if(inp)inp.value='';
    try{
      await loadState();
    }catch(stateErr){
      if(stateErr&&stateErr.message==='auth')return;
      const msg='ტელევიზორიდან მონაცემების წაკითხვა ვერ მოხერხდა';
      setPinError(msg);
      showToast(msg);
    }
  }catch(e){
    const msg='ტელევიზორთან კავშირი ვერ დამყარდა — შეამოწმეთ Wi-Fi';
    setPinError(msg);
    showToast(msg);
  }finally{
    if(btn)btn.disabled=false;
  }
}
async function cmd(action){try{await api('/api/cmd',{action});setTimeout(loadState,300);}catch(e){}}
async function playUrl(url){try{await api('/api/play',{url});showToast('არხი გადაირთო');setTimeout(loadState,300);}catch(e){}}
async function castUrl(){
  const url=document.getElementById('castUrl').value.trim();
  const title=document.getElementById('castTitle').value.trim();
  if(!url){showToast('ჩასვით სტრიმის URL');return;}
  try{
    const r=await api('/api/cast',{url,title});
    if(r.ok){document.getElementById('castUrl').value='';document.getElementById('castTitle').value='';showToast('გაეშვა TV-ზე');switchTab('remote');setTimeout(loadState,350);}
    else showToast('არასწორი ან დაბლოკილი URL');
  }catch(e){}
}
async function downloadBackup(){
  try{
    const r=await fetch('/api/backup',{headers:{'X-Auth-Token':authToken}});
    if(r.status===401){authToken='';sessionStorage.removeItem('cp_token');showPin('სესია ამოიწურა — შეიყვანეთ PIN კოდი');return;}
    if(r.status===429){let d={};try{d=await r.json();}catch(e){}showToast('ძალიან ბევრი მცდელობა — სცადეთ '+(d.retryAfterSeconds||10)+' წამში');return;}
    if(!r.ok){showToast('ჩამოტვირთვა ვერ მოხერხდა');return;}
    const text=await r.text();
    const d=new Date();
    const pad=n=>String(n).padStart(2,'0');
    const fname='curlyplay-backup-'+d.getFullYear()+pad(d.getMonth()+1)+pad(d.getDate())+'.json';
    const blob=new Blob([text],{type:'application/json'});
    const a=document.createElement('a');
    a.href=URL.createObjectURL(blob);a.download=fname;document.body.appendChild(a);a.click();a.remove();
    showToast('სარეზერვო ასლი ჩამოიტვირთა');
  }catch(e){showToast('ჩამოტვირთვა ვერ მოხერხდა');}
}
async function uploadRestore(){
  const inp=document.getElementById('restoreFile');
  if(!inp.files||!inp.files[0]){showToast('აირჩიეთ .json ფაილი');return;}
  const f=inp.files[0];
  if(f.size>131072){showToast('ფაილი 128 KB-ზე დიდია');return;}
  try{
    const txt=await f.text();
    const parsed=JSON.parse(txt);
    const r=await api('/api/restore',parsed);
    showToast(r.message||(r.ok?'აღდგენილია':'შეცდომა'));
    if(r.ok){inp.value='';setTimeout(loadState,600);}
  }catch(e){showToast('არასწორი JSON ფაილი');}
}
async function toggleFav(url){
  try{await api('/api/favorite',{url});await loadState();}catch(e){}
}
async function togglePin(url){
  const pinned=[...(state.pinnedUrls||[])];
  const idx=pinned.indexOf(url);
  if(idx>=0)pinned.splice(idx,1);else pinned.unshift(url);
  try{await api('/api/order',{pinnedUrls:pinned});showToast(idx>=0?'მიმაგრება მოიხსნა':'მიმაგრებულია ზევით');await loadState();}catch(e){}
}
async function toggleHideCh(url,currentlyHidden){
  try{await api('/api/visibility',{type:'channel',target:url,hidden:!currentlyHidden});showToast(currentlyHidden?'არხი აღდგა':'არხი დაიმალა');await loadState();}catch(e){}
}
async function toggleHideCat(cat,currentlyHidden){
  try{await api('/api/visibility',{type:'category',target:cat,hidden:!currentlyHidden});showToast(currentlyHidden?'კატეგორია ჩანს':'კატეგორია დაიმალა');await loadState();}catch(e){}
}
async function moveChannelInList(url,delta){
  const isFavTab=(selectedCat==='FAV');
  const srcList=isFavTab?state.channels.filter(c=>(state.favorites||[]).includes(c.url)):state.channels;
  const urls=srcList.map(c=>c.url);
  const idx=urls.indexOf(url);
  if(idx<0)return;
  const nextIdx=idx+delta;
  if(nextIdx<0||nextIdx>=urls.length)return;
  const tmp=urls[idx];urls[idx]=urls[nextIdx];urls[nextIdx]=tmp;
  const pinnedSet=new Set(state.pinnedUrls||[]);
  const newPinned=urls.filter(u=>pinnedSet.has(u));
  const payload=isFavTab?{favoritesOrder:urls,pinnedUrls:newPinned}:{customOrder:urls,pinnedUrls:newPinned};
  try{await api('/api/order',payload);await loadState();}catch(e){}
}
async function reorderByDrop(srcUrl,targetUrl){
  if(!srcUrl||!targetUrl||srcUrl===targetUrl)return;
  const isFavTab=(selectedCat==='FAV');
  const srcList=isFavTab?state.channels.filter(c=>(state.favorites||[]).includes(c.url)):state.channels;
  const urls=srcList.map(c=>c.url);
  const from=urls.indexOf(srcUrl),to=urls.indexOf(targetUrl);
  if(from<0||to<0)return;
  urls.splice(from,1);urls.splice(to,0,srcUrl);
  const pinnedSet=new Set(state.pinnedUrls||[]);
  const newPinned=urls.filter(u=>pinnedSet.has(u));
  const payload=isFavTab?{favoritesOrder:urls,pinnedUrls:newPinned}:{customOrder:urls,pinnedUrls:newPinned};
  try{await api('/api/order',payload);showToast('რიგითობა განახლდა');await loadState();}catch(e){}
}
async function addChannel(){
  const name=document.getElementById('cName').value.trim();
  const category=document.getElementById('cCat').value.trim()||'ქართული';
  const url=document.getElementById('cUrl').value.trim();
  const referer=document.getElementById('cRef').value.trim();
  if(!name||!url){showToast('შეავსეთ სახელი და URL');return;}
  try{
    const r=await api('/api/channel/add',{name,category,url,referer});
    if(r.ok){document.getElementById('cName').value='';document.getElementById('cUrl').value='';document.getElementById('cRef').value='';showToast('არხი შეინახა');loadState();}
    else showToast('არასწორი URL ან მონაცემები');
  }catch(e){}
}
async function addM3u(){
  const url=document.getElementById('m3uUrl').value.trim();
  if(!url){showToast('შეიყვანეთ M3U URL');return;}
  try{
    const r=await api('/api/m3u/add',{url});
    if(r.ok){document.getElementById('m3uUrl').value='';showToast('M3U დაემატა — იტვირთება');setTimeout(loadState,1500);}
    else showToast('არასწორი URL');
  }catch(e){}
}
function renderCatVis(){
  const el=document.getElementById('catVisTabs');
  el.textContent='';
  const hiddenSet=new Set(state.hiddenCategories||[]);
  (state.allCategories||state.categories||[]).forEach(cat=>{
    const isH=hiddenSet.has(cat);
    const b=document.createElement('button');
    b.className='tab'+(isH?' hidden-cat':' active');
    b.textContent=cat;
    b.onclick=()=>toggleHideCat(cat,isH);
    el.appendChild(b);
  });
}
function renderTabs(){
  const el=document.getElementById('catTabs');
  const favSet=new Set(state.favorites||[]);
  const counts={ALL:state.channels.length,FAV:state.channels.filter(c=>favSet.has(c.url)).length};
  state.channels.forEach(c=>{counts[c.category]=(counts[c.category]||0)+1;});
  const cats=['ALL','FAV',...state.categories];
  el.textContent='';
  cats.forEach(c=>{
    const b=document.createElement('button');
    b.className='tab'+(selectedCat===c?' active':'');
    const lbl=document.createElement('span');lbl.textContent=c==='ALL'?'ყველა':(c==='FAV'?'ფავორიტები':c);
    const cnt=document.createElement('span');cnt.className='tab-cnt';cnt.textContent=String(counts[c]||0);
    b.appendChild(lbl);b.appendChild(cnt);
    b.onclick=()=>{selectedCat=c;renderTabs();renderChannels();};
    el.appendChild(b);
  });
}
function renderChannels(){
  const q=document.getElementById('search').value.trim().toLowerCase();
  const el=document.getElementById('chList');
  el.textContent='';
  const favSet=new Set(state.favorites||[]);
  const pinSet=new Set(state.pinnedUrls||[]);
  const hiddenSet=new Set(state.hiddenChannels||[]);
  const source=manageMode?(state.allChannels||state.channels):state.channels;
  const list=source.filter(c=>{
    if(selectedCat==='FAV'&&!favSet.has(c.url))return false;
    else if(selectedCat!=='ALL'&&selectedCat!=='FAV'&&c.category!==selectedCat)return false;
    if(q&&!c.name.toLowerCase().includes(q)&&!c.category.toLowerCase().includes(q))return false;
    return true;
  });
  list.forEach((c,idx)=>{
    const row=document.createElement('div');
    const playing=c.url===state.currentUrl;
    const isH=hiddenSet.has(c.url);
    row.className='ch'+(playing?' playing':'')+(isH?' is-hidden':'');
    if(manageMode&&!isH){
      row.draggable=true;
      row.ondragstart=()=>{dragSrcUrl=c.url;};
      row.ondragover=(e)=>{e.preventDefault();row.classList.add('drag-over');};
      row.ondragleave=()=>{row.classList.remove('drag-over');};
      row.ondrop=(e)=>{e.preventDefault();row.classList.remove('drag-over');reorderByDrop(dragSrcUrl,c.url);};
    }
    const num=document.createElement('span');num.className='ch-num';num.textContent=String(idx+1);
    const wrap=document.createElement('div');wrap.className='ch-main';
    const nm=document.createElement('div');nm.className='ch-name';nm.textContent=c.name;
    const ct=document.createElement('div');ct.className='ch-cat';ct.textContent=c.category+(pinSet.has(c.url)?' · Pin':'');
    wrap.appendChild(nm);wrap.appendChild(ct);
    row.appendChild(num);row.appendChild(wrap);
    if(manageMode){
      const ag=document.createElement('div');ag.className='act-grp';
      if(!isH&&(selectedCat==='ALL'||selectedCat==='FAV')){
        const up=document.createElement('button');up.className='mini';up.textContent='↑';up.onclick=(e)=>{e.stopPropagation();moveChannelInList(c.url,-1);};
        const dn=document.createElement('button');dn.className='mini';dn.textContent='↓';dn.onclick=(e)=>{e.stopPropagation();moveChannelInList(c.url,1);};
        ag.appendChild(up);ag.appendChild(dn);
      }
      const pinB=document.createElement('button');pinB.className='mini'+(pinSet.has(c.url)?' on':'');pinB.textContent='Pin';pinB.onclick=(e)=>{e.stopPropagation();togglePin(c.url);};
      const favB=document.createElement('button');favB.className='mini'+(favSet.has(c.url)?' on':'');favB.textContent='Fav';favB.onclick=(e)=>{e.stopPropagation();toggleFav(c.url);};
      const hidB=document.createElement('button');hidB.className='mini'+(isH?' on':'');hidB.textContent=isH?'Show':'Hide';hidB.onclick=(e)=>{e.stopPropagation();toggleHideCh(c.url,isH);};
      ag.appendChild(pinB);ag.appendChild(favB);ag.appendChild(hidB);
      row.appendChild(ag);
    }else{
      if(playing){const dot=document.createElement('span');dot.className='ch-dot';row.appendChild(dot);}
      row.onclick=()=>playUrl(c.url);
    }
    el.appendChild(row);
  });
}
function applyNowPlaying(np){
  if(!np)return;
  if(np.channelName)document.getElementById('nowName').textContent=np.channelName;
  if(typeof np.category==='string')document.getElementById('nowCat').textContent=np.category;
  const numEl=document.getElementById('nowNum');
  if(numEl){
    if(np.channelNumber&&np.channelNumber>0){numEl.textContent='#'+np.channelNumber;numEl.style.display='inline-block';}
    else{numEl.style.display='none';}
  }
  const stMap={playing:'უყურებთ',paused:'პაუზა',buffering:'იტვირთება...'};
  document.getElementById('nowState').textContent=stMap[np.playbackState]||'პაუზა';
  document.getElementById('liveBadgeTxt').textContent=np.isCast?'CAST':'LIVE';

  const epgBox=document.getElementById('nowEpgBox');
  if(epgBox){
    if(np.epgTitle){
      document.getElementById('nowEpgTitle').textContent=np.epgTitle;
      document.getElementById('nowEpgTime').textContent=(np.epgStart&&np.epgEnd)?(np.epgStart+'–'+np.epgEnd):'';
      const pct=Math.max(0,Math.min(100,Number(np.epgProgress)||0));
      document.getElementById('nowEpgBar').style.width=pct+'%';
      epgBox.style.display='block';
    }else{
      epgBox.style.display='none';
    }
  }

  const pillsBox=document.getElementById('nowPills');
  if(pillsBox){
    pillsBox.textContent='';
    const pills=[];
    if(np.muted)pills.push({text:'ხმა გათიშულია',warn:true});
    if(np.audioBoostDb&&np.audioBoostDb>0)pills.push({text:'+'+np.audioBoostDb+' dB',warn:false});
    if(np.source==='backup')pills.push({text:'სათადარიგო წყარო',warn:true});
    if(np.audioOnly)pills.push({text:'მხოლოდ ხმა',warn:false});
    if(pills.length){
      pills.forEach(p=>{
        const sp=document.createElement('span');
        sp.className='micro-pill'+(p.warn?' warn':'');
        sp.textContent=p.text;
        pillsBox.appendChild(sp);
      });
      pillsBox.style.display='flex';
    }else{
      pillsBox.style.display='none';
    }
  }
}
async function pollNowPlaying(){
  if(!authToken||document.visibilityState!=='visible')return;
  if(document.getElementById('appBox').style.display!=='block')return;
  try{
    const np=await api('/api/now-playing');
    applyNowPlaying(np);
    if(np.channelUrl&&np.channelUrl!==state.currentUrl){
      state.currentUrl=np.channelUrl;
      if(!manageMode)renderChannels();
    }
  }catch(e){}
}
async function loadState(){
  const s=await api('/api/state');
  state=s;
  showApp();
  document.getElementById('nowName').textContent=s.currentName||'—';
  document.getElementById('nowCat').textContent=s.currentCategory||'';
  document.getElementById('nowState').textContent=s.isPlaying?'უყურებთ':'პაუზა';
  document.getElementById('liveBadgeTxt').textContent=s.isCast?'CAST':'LIVE';
  document.getElementById('hdrStatus').textContent=(s.channels?s.channels.length:0)+' არხი';
  renderTabs();if(manageMode)renderCatVis();renderChannels();
  pollNowPlaying();
}
if(authToken){
  loadState().catch(e=>{
    if(e&&e.message==='auth')return;
    showPin('ტელევიზორთან კავშირი ვერ დამყარდა — შეიყვანეთ PIN კოდი');
  });
}else{
  showPin('');
}
document.addEventListener('visibilitychange',()=>{
  if(document.visibilityState==='visible'&&authToken&&document.getElementById('appBox').style.display==='block'){
    pollNowPlaying();
  }
});
setInterval(()=>{pollNowPlaying();},4000);
</script>
</body>
</html>
        """.trimIndent()
    }
}
