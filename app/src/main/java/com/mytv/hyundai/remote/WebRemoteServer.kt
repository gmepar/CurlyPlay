package com.mytv.hyundai.remote

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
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
        fun onRemoteCommand(action: String)
        fun onPlayChannelByUrl(url: String): Boolean
        fun onAddCustomChannel(name: String, category: String, url: String, referer: String?): Boolean
        fun onAddCustomM3u(url: String): Boolean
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

    private val rateLimits = ConcurrentHashMap<String, RateWindow>()
    private val running = AtomicBoolean(false)

    @Volatile
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var workerPool: ExecutorService? = null

    fun isRunning(): Boolean = running.get()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        workerPool = Executors.newFixedThreadPool(3)
        acceptThread = Thread({
            try {
                val socket = ServerSocket(port).apply {
                    reuseAddress = true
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
    }

    private fun checkRateLimit(remoteIp: String): Boolean {
        val now = System.currentTimeMillis()
        val entry = rateLimits.getOrPut(remoteIp) { RateWindow(now, 0) }
        synchronized(entry) {
            if (now - entry.windowStartMs > RATE_WINDOW_MS) {
                entry.windowStartMs = now
                entry.count = 1
                return true
            }
            entry.count++
            return entry.count <= RATE_MAX_REQUESTS
        }
    }

    private fun isAuthorized(providedToken: String?): Boolean {
        if (providedToken.isNullOrBlank()) return false
        val trimmed = providedToken.trim().toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(trimmed, sessionToken.toByteArray(Charsets.UTF_8)) ||
            MessageDigest.isEqual(trimmed, sessionPin.toByteArray(Charsets.UTF_8))
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 5_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())
            val clientIp = socket.inetAddress?.hostAddress ?: "unknown"

            if (!checkRateLimit(clientIp)) {
                writeResponse(output, 429, "application/json; charset=utf-8", """{"ok":false,"error":"rate_limit"}""".toByteArray(Charsets.UTF_8))
                output.flush()
                return
            }

            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase(Locale.ROOT)
            val fullTarget = parts[1]
            val rawPath = fullTarget.substringBefore("?")
            val queryString = fullTarget.substringAfter("?", "")

            var contentLength = 0
            var authTokenHeader: String? = null
            while (true) {
                val headerLine = readLine(input) ?: break
                if (headerLine.isEmpty()) break
                val colon = headerLine.indexOf(':')
                if (colon > 0) {
                    val key = headerLine.substring(0, colon).trim().lowercase(Locale.ROOT)
                    val value = headerLine.substring(colon + 1).trim()
                    when (key) {
                        "content-length" -> {
                            val parsedLen = value.toIntOrNull() ?: -1
                            if (parsedLen < 0 || parsedLen > MAX_BODY_BYTES) {
                                writeResponse(output, 413, "application/json; charset=utf-8", """{"ok":false,"error":"payload_too_large"}""".toByteArray(Charsets.UTF_8))
                                output.flush()
                                return
                            }
                            contentLength = parsedLen
                        }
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

            // All /api/* endpoints strictly require valid session token or 4-digit PIN
            if (rawPath.startsWith("/api/")) {
                if (!isAuthorized(candidateAuth)) {
                    writeResponse(output, 401, "application/json; charset=utf-8", """{"ok":false,"error":"unauthorized"}""".toByteArray(Charsets.UTF_8))
                    output.flush()
                    return
                }
            }

            when {
                method == "GET" && rawPath == "/api/state" -> {
                    val json = controller.buildStateJson().toString()
                    writeResponse(output, 200, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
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

    private fun extractQueryParam(query: String, name: String): String? {
        if (query.isBlank()) return null
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0 && pair.substring(0, eq) == name) {
                return pair.substring(eq + 1).trim().ifEmpty { null }
            }
        }
        return null
    }

    private fun parseJsonObject(raw: String): JSONObject {
        return try {
            if (raw.isBlank()) JSONObject() else JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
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
        body: ByteArray
    ) {
        val reason = when (status) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            413 -> "Payload Too Large"
            429 -> "Too Many Requests"
            else -> "Not Found"
        }
        val headers = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) {
            output.write(body)
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        var count = 0
        while (count < 2048) {
            val b = input.read()
            if (b == -1) {
                return if (out.size() == 0) null else out.toString("UTF-8")
            }
            if (b == '\n'.code) break
            if (b != '\r'.code) {
                out.write(b)
                count++
            }
        }
        return out.toString("UTF-8")
    }

    companion object {
        const val DEFAULT_PORT = 8787
        private const val MAX_BODY_BYTES = 8 * 1024
        private const val RATE_WINDOW_MS = 10_000L
        private const val RATE_MAX_REQUESTS = 40

        private val ALLOWED_COMMANDS = setOf(
            "ch_up", "ch_down", "play_pause", "live", "recall",
            "audio_only", "vol_up", "vol_down", "mute"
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

        private val WEB_UI_HTML = """
<!DOCTYPE html>
<html lang="ka">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<title>CurlyPlay პულტი</title>
<style>
:root{--bg:#121212;--card:#1e1e1e;--border:#383838;--accent:#ffffff;--text:#fff;--muted:#a0a0a0;--red:#ff5252}
*{box-sizing:border-box;margin:0;padding:0;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif}
body{background:var(--bg);color:var(--text);padding:14px;max-width:560px;margin:0 auto}
.hdr{display:flex;align-items:center;justify-content:space-between;margin-bottom:12px}
.brand{font-size:20px;font-weight:700;letter-spacing:.3px}
.now{background:var(--card);border:1px solid var(--border);border-radius:12px;padding:12px 14px;margin-bottom:12px}
.now-lbl{font-size:11px;color:var(--muted);text-transform:uppercase}
.now-name{font-size:17px;font-weight:700;margin-top:2px}
.now-cat{font-size:12px;color:var(--muted);margin-top:2px}
.grid{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin-bottom:14px}
button{background:var(--card);color:var(--text);border:1px solid var(--border);border-radius:10px;padding:12px 8px;font-size:14px;font-weight:600;cursor:pointer;touch-action:manipulation}
button:active{background:#2d2d2d;border-color:var(--accent)}
.btn-live{color:var(--red)}
.btn-accent{border-color:var(--accent);color:var(--accent)}
.tabs{display:flex;gap:6px;overflow-x:auto;padding-bottom:8px;margin-bottom:8px}
.tab{white-space:nowrap;padding:7px 12px;border-radius:18px;font-size:13px;background:var(--card);border:1px solid var(--border);color:var(--muted)}
.tab.active{background:var(--accent);color:#121212;border-color:var(--accent)}
input{width:100%;background:var(--card);color:var(--text);border:1px solid var(--border);border-radius:10px;padding:11px 12px;font-size:14px;margin-bottom:8px;outline:none}
input:focus{border-color:var(--accent)}
.list{display:flex;flex-direction:column;gap:6px;max-height:42vh;overflow-y:auto;margin-bottom:14px}
.ch{display:flex;align-items:center;justify-content:space-between;background:var(--card);border:1px solid var(--border);border-radius:10px;padding:10px 12px;text-align:left}
.ch.playing{border-color:var(--accent);background:#282828}
.ch-name{font-size:14px;font-weight:600}
.ch-cat{font-size:11px;color:var(--muted)}
details{background:var(--card);border:1px solid var(--border);border-radius:12px;padding:10px 12px;margin-bottom:10px}
summary{font-size:14px;font-weight:600;cursor:pointer;color:var(--accent)}
.form{margin-top:10px}
.pin-box{background:var(--card);border:1px solid var(--border);border-radius:14px;padding:20px;text-align:center;margin-top:40px;display:none}
.toast{position:fixed;bottom:16px;left:50%;transform:translateX(-50%);background:#262626;border:1px solid var(--accent);color:#fff;padding:9px 16px;border-radius:20px;font-size:13px;display:none}
</style>
</head>
<body>
<div class="hdr"><div class="brand">CurlyPlay</div><div style="font-size:12px;color:var(--muted)">Wi-Fi პულტი</div></div>

<div class="pin-box" id="pinBox">
  <div style="font-size:16px;font-weight:700;margin-bottom:8px">შეიყვანეთ 4-ნიშნა PIN</div>
  <div style="font-size:12px;color:var(--muted);margin-bottom:14px">PIN ნაჩვენებია TV-ის პარამეტრებში (Wi-Fi პულტი)</div>
  <input id="pinInput" type="tel" maxlength="4" placeholder="0000" style="text-align:center;font-size:22px;letter-spacing:6px">
  <button class="btn-accent" style="width:100%" onclick="submitPin()">შესვლა</button>
</div>

<div id="appBox" style="display:none">
<div class="now">
  <div class="now-lbl">ახლა უყურებთ</div>
  <div class="now-name" id="nowName">—</div>
  <div class="now-cat" id="nowCat"></div>
</div>
<div class="grid">
  <button onclick="cmd('ch_down')">CH-</button>
  <button onclick="cmd('play_pause')" class="btn-accent">Play / Pause</button>
  <button onclick="cmd('ch_up')">CH+</button>
  <button onclick="cmd('recall')">Recall</button>
  <button onclick="cmd('live')" class="btn-live">LIVE</button>
  <button onclick="cmd('audio_only')">მხოლოდ ხმა</button>
  <button onclick="cmd('vol_down')">Vol-</button>
  <button onclick="cmd('mute')">Mute</button>
  <button onclick="cmd('vol_up')">Vol+</button>
</div>
<input id="search" placeholder="არხის ძებნა..." oninput="renderChannels()">
<div class="tabs" id="catTabs"></div>
<div class="list" id="chList"></div>

<details>
  <summary>+ ახალი არხის დამატება</summary>
  <div class="form">
    <input id="cName" placeholder="არხის სახელი">
    <input id="cCat" placeholder="კატეგორია (მაგ: ქართული)">
    <input id="cUrl" placeholder="სტრიმის URL (http/https)">
    <input id="cRef" placeholder="Referer (არასავალდებულო)">
    <button class="btn-accent" style="width:100%" onclick="addChannel()">დამატება</button>
  </div>
</details>

<details>
  <summary>+ M3U პლეილისტის დამატება</summary>
  <div class="form">
    <input id="m3uUrl" placeholder="https://example.com/playlist.m3u">
    <button class="btn-accent" style="width:100%" onclick="addM3u()">M3U დამატება</button>
  </div>
</details>
</div>

<div class="toast" id="toast"></div>
<script>
const params=new URLSearchParams(location.search);
let authToken=params.get('token')||sessionStorage.getItem('cp_token')||'';
if(params.get('token')){sessionStorage.setItem('cp_token',authToken);history.replaceState({},'',location.pathname);}
let state={channels:[],categories:[],currentUrl:''};
let selectedCat='ALL';
function showToast(m){const t=document.getElementById('toast');t.textContent=m;t.style.display='block';setTimeout(()=>t.style.display='none',2200);}
function showPin(){document.getElementById('pinBox').style.display='block';document.getElementById('appBox').style.display='none';}
function showApp(){document.getElementById('pinBox').style.display='none';document.getElementById('appBox').style.display='block';}
async function api(path,body){
  const headers={'X-Auth-Token':authToken};
  if(body)headers['Content-Type']='application/json';
  const r=await fetch(path,{method:body?'POST':'GET',headers,body:body?JSON.stringify(body):undefined});
  if(r.status===401){showPin();throw new Error('auth');}
  return r.json();
}
async function submitPin(){
  const pin=document.getElementById('pinInput').value.trim();
  if(!pin)return;
  authToken=pin;
  try{await loadState();sessionStorage.setItem('cp_token',authToken);showApp();}
  catch(e){showToast('არასწორი PIN');}
}
async function cmd(action){try{await api('/api/cmd',{action});setTimeout(loadState,300);}catch(e){}}
async function playUrl(url){try{await api('/api/play',{url});showToast('არხი გადაირთო');setTimeout(loadState,300);}catch(e){}}
async function addChannel(){
  const name=document.getElementById('cName').value.trim();
  const category=document.getElementById('cCat').value.trim()||'ქართული';
  const url=document.getElementById('cUrl').value.trim();
  const referer=document.getElementById('cRef').value.trim();
  if(!name||!url){showToast('შეავსეთ სახელი და URL');return;}
  try{
    const r=await api('/api/channel/add',{name,category,url,referer});
    if(r.ok){document.getElementById('cName').value='';document.getElementById('cUrl').value='';document.getElementById('cRef').value='';showToast('არხი დაემატა');loadState();}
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
function renderTabs(){
  const el=document.getElementById('catTabs');
  const cats=['ALL',...state.categories];
  el.innerHTML='';
  cats.forEach(c=>{
    const b=document.createElement('button');
    b.className='tab'+(selectedCat===c?' active':'');
    b.textContent=c==='ALL'?'ყველა':c;
    b.onclick=()=>{selectedCat=c;renderTabs();renderChannels();};
    el.appendChild(b);
  });
}
function renderChannels(){
  const q=document.getElementById('search').value.trim().toLowerCase();
  const el=document.getElementById('chList');
  el.innerHTML='';
  const list=state.channels.filter(c=>{
    if(selectedCat!=='ALL'&&c.category!==selectedCat)return false;
    if(q&&!c.name.toLowerCase().includes(q)&&!c.category.toLowerCase().includes(q))return false;
    return true;
  });
  list.forEach(c=>{
    const d=document.createElement('button');
    d.className='ch'+(c.url===state.currentUrl?' playing':'');
    const wrap=document.createElement('div');
    const nm=document.createElement('div');nm.className='ch-name';nm.textContent=c.name;
    const ct=document.createElement('div');ct.className='ch-cat';ct.textContent=c.category;
    wrap.appendChild(nm);wrap.appendChild(ct);d.appendChild(wrap);
    d.onclick=()=>playUrl(c.url);
    el.appendChild(d);
  });
}
async function loadState(){
  const s=await api('/api/state');
  state=s;
  showApp();
  document.getElementById('nowName').textContent=s.currentName||'—';
  document.getElementById('nowCat').textContent=s.currentCategory||'';
  renderTabs();renderChannels();
}
if(authToken){loadState().catch(()=>showPin());}else{showPin();}
setInterval(()=>{if(authToken&&document.getElementById('appBox').style.display==='block')loadState().catch(()=>{});},3500);
</script>
</body>
</html>
        """.trimIndent()
    }
}
