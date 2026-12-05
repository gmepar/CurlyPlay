package com.mytv.hyundai.remote

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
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
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 5_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())

            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase(Locale.ROOT)
            val rawPath = parts[1].substringBefore("?")

            var contentLength = 0
            while (true) {
                val headerLine = readLine(input) ?: break
                if (headerLine.isEmpty()) break
                val colon = headerLine.indexOf(':')
                if (colon > 0) {
                    val key = headerLine.substring(0, colon).trim().lowercase(Locale.ROOT)
                    val value = headerLine.substring(colon + 1).trim()
                    if (key == "content-length") {
                        contentLength = value.toIntOrNull()?.coerceIn(0, MAX_BODY_BYTES) ?: 0
                    }
                }
            }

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

            when {
                method == "OPTIONS" -> {
                    writeResponse(output, 204, "text/plain", ByteArray(0))
                }
                method == "GET" && (rawPath == "/" || rawPath == "/index.html") -> {
                    writeResponse(output, 200, "text/html; charset=utf-8", WEB_UI_HTML.toByteArray(Charsets.UTF_8))
                }
                method == "GET" && rawPath == "/api/state" -> {
                    val json = controller.buildStateJson().toString()
                    writeResponse(output, 200, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
                }
                method == "POST" && rawPath == "/api/cmd" -> {
                    val req = parseJsonObject(bodyString)
                    val action = req.optString("action", "").trim()
                    if (action.isNotEmpty()) {
                        controller.onRemoteCommand(action)
                    }
                    writeJsonOk(output, true)
                }
                method == "POST" && rawPath == "/api/play" -> {
                    val req = parseJsonObject(bodyString)
                    val url = req.optString("url", "").trim()
                    val ok = url.isNotEmpty() && controller.onPlayChannelByUrl(url)
                    writeJsonOk(output, ok)
                }
                method == "POST" && rawPath == "/api/channel/add" -> {
                    val req = parseJsonObject(bodyString)
                    val name = req.optString("name", "").trim()
                    val category = req.optString("category", "").trim().ifEmpty { "ქართული" }
                    val url = req.optString("url", "").trim()
                    val referer = req.optString("referer", "").trim().ifEmpty { null }
                    val ok = controller.onAddCustomChannel(name, category, url, referer)
                    writeJsonOk(output, ok)
                }
                method == "POST" && rawPath == "/api/m3u/add" -> {
                    val req = parseJsonObject(bodyString)
                    val url = req.optString("url", "").trim()
                    val ok = controller.onAddCustomM3u(url)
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
            else -> "Not Found"
        }
        val headers = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: Content-Type\r\n")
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
        while (count < 4096) {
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
        private const val MAX_BODY_BYTES = 64 * 1024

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
:root{--bg:#0b0e14;--card:#141a24;--border:#263042;--accent:#4da6ff;--text:#fff;--muted:#9aa8b8;--red:#ff5c5c}
*{box-sizing:border-box;margin:0;padding:0;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif}
body{background:var(--bg);color:var(--text);padding:14px;max-width:560px;margin:0 auto}
.hdr{display:flex;align-items:center;justify-content:space-between;margin-bottom:12px}
.brand{font-size:20px;font-weight:700;letter-spacing:.3px}
.now{background:var(--card);border:1px solid var(--border);border-radius:12px;padding:12px 14px;margin-bottom:12px}
.now-lbl{font-size:11px;color:var(--muted);text-transform:uppercase}
.now-name{font-size:17px;font-weight:700;margin-top:2px}
.now-cat{font-size:12px;color:var(--accent);margin-top:2px}
.grid{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin-bottom:14px}
button{background:var(--card);color:var(--text);border:1px solid var(--border);border-radius:10px;padding:12px 8px;font-size:14px;font-weight:600;cursor:pointer;touch-action:manipulation}
button:active{background:#233046;border-color:var(--accent)}
.btn-live{color:var(--red)}
.btn-accent{border-color:var(--accent);color:var(--accent)}
.tabs{display:flex;gap:6px;overflow-x:auto;padding-bottom:8px;margin-bottom:8px}
.tab{white-space:nowrap;padding:7px 12px;border-radius:18px;font-size:13px;background:var(--card);border:1px solid var(--border);color:var(--muted)}
.tab.active{background:var(--accent);color:#06101e;border-color:var(--accent)}
input{width:100%;background:var(--card);color:var(--text);border:1px solid var(--border);border-radius:10px;padding:11px 12px;font-size:14px;margin-bottom:8px;outline:none}
input:focus{border-color:var(--accent)}
.list{display:flex;flex-direction:column;gap:6px;max-height:42vh;overflow-y:auto;margin-bottom:14px}
.ch{display:flex;align-items:center;justify-content:space-between;background:var(--card);border:1px solid var(--border);border-radius:10px;padding:10px 12px;text-align:left}
.ch.playing{border-color:var(--accent);background:#162438}
.ch-name{font-size:14px;font-weight:600}
.ch-cat{font-size:11px;color:var(--muted)}
details{background:var(--card);border:1px solid var(--border);border-radius:12px;padding:10px 12px;margin-bottom:10px}
summary{font-size:14px;font-weight:600;cursor:pointer;color:var(--accent)}
.form{margin-top:10px}
.toast{position:fixed;bottom:16px;left:50%;transform:translateX(-50%);background:#1c2738;border:1px solid var(--accent);color:#fff;padding:9px 16px;border-radius:20px;font-size:13px;display:none}
</style>
</head>
<body>
<div class="hdr"><div class="brand">CurlyPlay</div><div style="font-size:12px;color:var(--muted)">Wi-Fi პულტი</div></div>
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
  <button onclick="cmd('live')" class="btn-live">● LIVE</button>
  <button onclick="cmd('audio_only')">🌙 მხოლოდ ხმა</button>
  <button onclick="cmd('vol_down')">Vol-</button>
  <button onclick="cmd('mute')">Mute</button>
  <button onclick="cmd('vol_up')">Vol+</button>
</div>
<input id="search" placeholder="🔍 არხის ძებნა..." oninput="renderChannels()">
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

<div class="toast" id="toast"></div>
<script>
let state={channels:[],categories:[],currentUrl:''};
let selectedCat='ALL';
function showToast(m){const t=document.getElementById('toast');t.textContent=m;t.style.display='block';setTimeout(()=>t.style.display='none',2200);}
async function api(path,body){
  const opt=body?{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}:{};
  const r=await fetch(path,opt);
  return r.json();
}
async function cmd(action){await api('/api/cmd',{action});setTimeout(loadState,300);}
async function playUrl(url){await api('/api/play',{url});showToast('არხი გადაირთო');setTimeout(loadState,300);}
async function addChannel(){
  const name=document.getElementById('cName').value.trim();
  const category=document.getElementById('cCat').value.trim()||'ქართული';
  const url=document.getElementById('cUrl').value.trim();
  const referer=document.getElementById('cRef').value.trim();
  if(!name||!url){showToast('შეავსეთ სახელი და URL');return;}
  const r=await api('/api/channel/add',{name,category,url,referer});
  if(r.ok){document.getElementById('cName').value='';document.getElementById('cUrl').value='';document.getElementById('cRef').value='';showToast('არხი დაემატა');loadState();}
  else showToast('შეცდომა დამატებისას');
}
async function addM3u(){
  const url=document.getElementById('m3uUrl').value.trim();
  if(!url){showToast('შეიყვანეთ M3U URL');return;}
  const r=await api('/api/m3u/add',{url});
  if(r.ok){document.getElementById('m3uUrl').value='';showToast('M3U დაემატა — იტვირთება');setTimeout(loadState,1500);}
  else showToast('არასწორი URL');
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
    d.innerHTML='<div><div class="ch-name"></div><div class="ch-cat"></div></div>';
    d.querySelector('.ch-name').textContent=c.name;
    d.querySelector('.ch-cat').textContent=c.category;
    d.onclick=()=>playUrl(c.url);
    el.appendChild(d);
  });
}
async function loadState(){
  try{
    const s=await api('/api/state');
    state=s;
    document.getElementById('nowName').textContent=s.currentName||'—';
    document.getElementById('nowCat').textContent=s.currentCategory||'';
    renderTabs();renderChannels();
  }catch(e){}
}
loadState();
setInterval(loadState,3500);
</script>
</body>
</html>
        """.trimIndent()
    }
}
