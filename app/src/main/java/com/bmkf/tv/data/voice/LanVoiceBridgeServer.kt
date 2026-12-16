package com.bmkf.tv.data.voice

import com.bmkf.tv.data.model.RemoteCastCommand
import com.bmkf.tv.data.network.HttpClient
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ultra-lightweight (< 1 MB RAM, zero external deps) LAN HTTP Co-Pilot Cast, Search, Voice & Remote Bridge.
 * Turning any phone browser scanning the TV QR code into an instant Movie/LiveTV/Sport chooser + Direct URL Caster!
 */
class LanVoiceBridgeServer(
    private val port: Int = DEFAULT_PORT,
    private val onCommandReceived: (String) -> Unit,
    private val onKeyReceived: (String) -> Unit = {},
    private val onCastReceived: (RemoteCastCommand) -> Unit = {},
    private val onStatusRequested: () -> String = { """{"ok":true}""" },
    private val onSearchRequested: suspend (String) -> String = { """{"ok":true,"movies":[],"sports":[],"channels":[]}""" }
) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }
    )
    private val running = AtomicBoolean(false)
    @Volatile
    private var activePort: Int = port
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    fun start(): String? {
        if (!running.compareAndSet(false, true)) return currentUrl()
        val ip = detectLocalIpv4()
        var bound: ServerSocket? = null
        for (candidate in port..(port + 4)) {
            val s = runCatching { ServerSocket(candidate).apply { reuseAddress = true } }.getOrNull()
            if (s != null) {
                bound = s
                activePort = candidate
                break
            }
        }
        val socket = bound
        if (socket == null) {
            running.set(false)
            return null
        }
        serverSocket = socket
        acceptJob = scope.launch {
            while (isActive && running.get()) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch { runCatching { handleClient(client) } }
            }
        }
        return ip?.let { "http://$it:$activePort" }
    }

    fun stop() {
        running.set(false)
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    fun currentUrl(): String? {
        if (!running.get()) return null
        val ip = detectLocalIpv4() ?: return null
        return "http://$ip:$activePort"
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 5_000
            val input = BufferedInputStream(client.getInputStream())
            val requestLine = readHttpLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val target = parts[1]

            var contentLength = 0
            while (true) {
                val header = readHttpLine(input) ?: break
                if (header.isEmpty()) break
                if (header.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = header.substringAfter(':').trim().toIntOrNull() ?: 0
                }
            }

            val out = client.getOutputStream()
            if (method.equals("OPTIONS", true)) {
                writeHttp(out, "204 No Content", "text/plain", "")
                return
            }

            val bodyText = if (method.equals("POST", true) && contentLength in 1..16_384) {
                readExactUtf8(input, contentLength).trim()
            } else ""

            val pathOnly = target.substringBefore('?')
            when {
                pathOnly == "/api/status" || pathOnly == "/status" -> {
                    val json = runCatching { onStatusRequested() }.getOrDefault("""{"ok":true}""")
                    writeHttp(out, "200 OK", "application/json; charset=utf-8", json)
                }

                pathOnly == "/api/search" || pathOnly == "/search" -> {
                    val query = extractQueryParam(target, setOf("q", "query")).trim()
                    if (query.isEmpty()) {
                        writeHttp(
                            out,
                            "200 OK",
                            "application/json; charset=utf-8",
                            """{"ok":true,"movies":[],"sports":[],"channels":[]}"""
                        )
                    } else {
                        val json = runBlocking {
                            withTimeoutOrNull(4_200L) {
                                runCatching { onSearchRequested(query) }.getOrNull()
                            }
                        } ?: """{"ok":false,"error":"Timeout"}"""
                        writeHttp(out, "200 OK", "application/json; charset=utf-8", json)
                    }
                }

                pathOnly == "/api/cast" || pathOnly == "/cast" -> {
                    val parsed = parseCastPayload(target, bodyText)
                    if (parsed != null) {
                        onCastReceived(parsed)
                        writeHttp(out, "200 OK", "application/json; charset=utf-8", """{"ok":true}""")
                    } else {
                        writeHttp(
                            out,
                            "400 Bad Request",
                            "application/json; charset=utf-8",
                            """{"ok":false,"error":"Invalid cast payload"}"""
                        )
                    }
                }

                target.startsWith("/cmd") -> {
                    val queryParam = extractQueryParam(target, setOf("q", "text", "cmd"))
                    val command = (queryParam.ifBlank { bodyText }).trim()
                    if (command.isNotEmpty()) {
                        onCommandReceived(command)
                        writeHttp(out, "200 OK", "application/json; charset=utf-8", """{"ok":true}""")
                    } else {
                        writeHttp(out, "400 Bad Request", "application/json; charset=utf-8", """{"ok":false}""")
                    }
                }

                target.startsWith("/key") -> {
                    val key = extractQueryParam(target, setOf("k", "key")).ifBlank { bodyText }.trim().uppercase()
                    if (key.isNotEmpty()) {
                        onKeyReceived(key)
                        writeHttp(out, "200 OK", "application/json; charset=utf-8", """{"ok":true}""")
                    } else {
                        writeHttp(out, "400 Bad Request", "application/json; charset=utf-8", """{"ok":false}""")
                    }
                }

                else -> {
                    writeHttp(out, "200 OK", "text/html; charset=utf-8", MOBILE_REMOTE_HTML)
                }
            }
        }
    }

    internal fun parseCastPayload(target: String, bodyText: String): RemoteCastCommand? {
        if (bodyText.startsWith("{")) {
            val obj = runCatching { HttpClient.json.parseToJsonElement(bodyText).jsonObject }.getOrNull()
            if (obj != null) {
                val type = obj["type"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
                val source = obj["source"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val url = obj["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val poster = obj["posterUrl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                return validateCastCommand(
                    RemoteCastCommand(type, source, id, title, url, poster)
                )
            }
        }
        val qType = extractQueryParam(target, setOf("type")).trim().lowercase()
        val qUrl = extractQueryParam(target, setOf("url")).trim()
        val qId = extractQueryParam(target, setOf("id")).trim()
        val qSource = extractQueryParam(target, setOf("source")).trim()
        val qTitle = extractQueryParam(target, setOf("title")).trim()
        return validateCastCommand(RemoteCastCommand(qType, qSource, qId, qTitle, qUrl))
    }

    private fun validateCastCommand(cmd: RemoteCastCommand): RemoteCastCommand? {
        return when (cmd.type) {
            "url" -> if (cmd.url.startsWith("http://", true) || cmd.url.startsWith("https://", true)) cmd else null
            "channel" -> if (cmd.id.isNotBlank()) cmd else null
            "movie", "sport" -> if (cmd.id.isNotBlank()) cmd else null
            else -> null
        }
    }

    internal fun readHttpLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream(128)
        var prev = -1
        while (baos.size() < 8192) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString("UTF-8")
            }
            if (b == '\n'.code) {
                val raw = baos.toByteArray()
                val end = if (prev == '\r'.code && raw.isNotEmpty()) raw.size - 1 else raw.size
                return String(raw, 0, end, Charsets.UTF_8)
            }
            baos.write(b)
            prev = b
        }
        return baos.toString("UTF-8")
    }

    internal fun readExactUtf8(input: BufferedInputStream, length: Int): String {
        val buf = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val n = input.read(buf, offset, length - offset)
            if (n <= 0) break
            offset += n
        }
        return String(buf, 0, offset, Charsets.UTF_8)
    }

    private fun extractQueryParam(target: String, keys: Set<String>): String {
        val qIdx = target.indexOf('?')
        if (qIdx < 0) return ""
        val query = target.substring(qIdx + 1)
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = pair.substring(0, eq)
                if (k in keys) {
                    return runCatching {
                        URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
                    }.getOrDefault("")
                }
            }
        }
        return ""
    }

    private fun writeHttp(
        out: java.io.OutputStream,
        status: String,
        contentType: String,
        body: String
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 ").append(status).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Content-Type\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    companion object {
        const val DEFAULT_PORT = 8788

        fun detectLocalIpv4(): String? {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                var fallback: String? = null
                while (interfaces.hasMoreElements()) {
                    val nif = interfaces.nextElement()
                    if (!nif.isUp || nif.isLoopback) continue
                    val addrs = nif.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val host = addr.hostAddress ?: continue
                            if (host.startsWith("192.168.") || host.startsWith("10.")) {
                                return host
                            }
                            if (fallback == null) fallback = host
                        }
                    }
                }
                fallback
            }.getOrNull()
        }

        private val MOBILE_REMOTE_HTML = """
            <!DOCTYPE html>
            <html lang="vi">
            <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
            <title>BMK TV Co-Pilot & Cast</title>
            <style>
              *{box-sizing:border-box;font-family:-apple-system,BlinkMacSystemFont,'SF Pro Display',sans-serif;-webkit-tap-highlight-color:transparent}
              body{margin:0;min-height:100vh;background:#080a0f;color:#f5f7fa;display:flex;flex-direction:column;align-items:center;padding:16px 14px 36px}
              .wrap{width:100%;max-width:460px}
              .top{display:flex;align-items:center;justify-content:space-between;margin-bottom:12px}
              h1{font-size:19px;margin:0;font-weight:800;letter-spacing:-.3px}
              .pill-live{font-size:11px;font-weight:700;padding:4px 10px;border-radius:99px;background:rgba(16,185,129,.16);color:#34d399;border:1px solid rgba(52,211,153,.3)}
              .tabs{display:grid;grid-template-columns:repeat(3,1fr);gap:6px;background:rgba(255,255,255,.06);padding:5px;border-radius:16px;margin-bottom:14px}
              .tab{padding:10px 6px;border-radius:12px;border:0;background:transparent;color:#94a3b8;font-size:13px;font-weight:700;cursor:pointer}
              .tab.active{background:#fff;color:#080a0f}
              #status{margin:0 0 12px;min-height:20px;font-size:13px;color:#38bdf8;font-weight:600}
              .pane{display:none}
              .pane.active{display:block}
              form.row{display:flex;gap:8px;margin-bottom:14px}
              input,textarea{width:100%;padding:12px 14px;border-radius:14px;border:1px solid rgba(255,255,255,.15);background:rgba(255,255,255,.07);color:#fff;font-size:15px;outline:none}
              button.primary{padding:12px 16px;border-radius:14px;border:0;background:#fff;color:#080a0f;font-weight:800;font-size:14px;cursor:pointer;white-space:nowrap}
              .sec-title{font-size:12px;font-weight:700;text-transform:uppercase;letter-spacing:.6px;color:#94a3b8;margin:14px 0 8px}
              .cards{display:flex;flex-direction:column;gap:8px}
              .card{display:flex;align-items:center;gap:11px;padding:10px 12px;border-radius:15px;background:rgba(255,255,255,.06);border:1px solid rgba(255,255,255,.1)}
              .thumb{width:46px;height:62px;border-radius:9px;object-fit:cover;background:#141822;flex-shrink:0}
              .thumb.tv{width:52px;height:40px;object-fit:contain;padding:4px}
              .meta{flex:1;min-width:0}
              .ctitle{font-size:14px;font-weight:700;color:#fff;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
              .csub{font-size:12px;color:#94a3b8;margin-top:2px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
              .cast-btn{padding:9px 13px;border-radius:11px;border:0;background:#2563eb;color:#fff;font-size:12.5px;font-weight:700;cursor:pointer;flex-shrink:0}
              .cast-btn:active{background:#1d4ed8;transform:scale(.97)}
              .chips{display:flex;flex-wrap:wrap;gap:7px}
              .chip{padding:10px 12px;border-radius:13px;border:1px solid rgba(255,255,255,.12);background:rgba(255,255,255,.07);color:#f8fafc;font-size:13px;font-weight:600;cursor:pointer}
              .chip:active{background:#fff;color:#080a0f}
              .dpad{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;margin-bottom:14px}
              .dpad .chip{padding:15px 8px;font-size:14px;font-weight:700}
              #micBtn{width:112px;height:112px;margin:8px auto 14px;border-radius:50%;border:2px solid rgba(255,255,255,.22);background:#1d4ed8;color:#fff;font-size:14px;font-weight:700;cursor:pointer;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:6px}
              #micBtn.listening{background:#dc2626;transform:scale(1.06)}
            </style>
            </head>
            <body>
            <div class="wrap">
              <div class="top">
                <h1 id="appTitle">BMK TV Co-Pilot</h1>
                <span class="pill-live" id="nowBadge">Đã kết nối TV</span>
              </div>
              <div class="tabs">
                <button class="tab active" onclick="switchTab('browse',this)">Chọn Phim & Kênh</button>
                <button class="tab" onclick="switchTab('url',this)">Bắn Link Video</button>
                <button class="tab" onclick="switchTab('remote',this)">Điều khiển</button>
              </div>
              <div id="status">Chọn phim, kênh TV hoặc trận bóng trên điện thoại để phát ngay lên TV</div>

              <div id="pane-browse" class="pane active">
                <form class="row" id="searchForm">
                  <input id="sq" placeholder="Tìm phim, VTV3, HBO, Ngoại Hạng Anh..." autocomplete="off">
                  <button class="primary" type="submit">Tìm</button>
                </form>
                <div id="searchResults"></div>
                <div id="quickSection">
                  <div class="sec-title">Kênh Truyền hình mở nhanh</div>
                  <div id="quickChannels" class="chips"></div>
                  <div class="sec-title" id="cwTitle" style="display:none">Tiếp tục xem trên TV</div>
                  <div id="continueCards" class="cards"></div>
                </div>
              </div>

              <div id="pane-url" class="pane">
                <div class="sec-title">Bắn trực tiếp luồng .M3U8 / .MP4 / .MPD lên TV</div>
                <input id="castUrl" placeholder="https://example.com/stream/master.m3u8" autocomplete="off" style="margin-bottom:10px">
                <input id="castTitle" placeholder="Tên hiển thị trên TV (tuỳ chọn)" autocomplete="off" style="margin-bottom:12px">
                <button class="primary" style="width:100%;padding:14px" onclick="castCustomUrl()">Phát ngay lên màn hình TV</button>
              </div>

              <div id="pane-remote" class="pane">
                <button id="micBtn" type="button"><svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 2a3 3 0 0 0-3 3v7a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3Z"/><path d="M19 10v2a7 7 0 0 1-14 0v-2"/><line x1="12" y1="19" x2="12" y2="22"/></svg><span>Nhấn nói</span></button>
                <form class="row" id="cmdForm">
                  <input id="cmdQ" placeholder="VD: Mở VTV1, Tìm phim Mai..." autocomplete="off">
                  <button class="primary" type="submit">Gửi lệnh</button>
                </form>
                <div class="dpad">
                  <button class="chip" onclick="sendKey('BACK')">Quay lại</button>
                  <button class="chip" onclick="sendKey('UP')">▲</button>
                  <button class="chip" onclick="sendKey('HOME')">Trang chủ</button>
                  <button class="chip" onclick="sendKey('LEFT')">◀</button>
                  <button class="chip" style="background:#fff;color:#080a0f" onclick="sendKey('OK')">OK</button>
                  <button class="chip" onclick="sendKey('RIGHT')">▶</button>
                  <button class="chip" onclick="sendKey('VOL_DOWN')">Vol -</button>
                  <button class="chip" onclick="sendKey('DOWN')">▼</button>
                  <button class="chip" onclick="sendKey('VOL_UP')">Vol +</button>
                </div>
                <div class="dpad">
                  <button class="chip" onclick="sendKey('CH_DOWN')">Kênh -</button>
                  <button class="chip" onclick="sendKey('PLAY_PAUSE')">Phát / Dừng</button>
                  <button class="chip" onclick="sendKey('CH_UP')">Kênh +</button>
                </div>
              </div>
            </div>
            <script>
              const st=document.getElementById('status');
              function esc(s){return String(s||'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));}
              function switchTab(id,el){
                document.querySelectorAll('.tab').forEach(b=>b.classList.remove('active'));
                document.querySelectorAll('.pane').forEach(p=>p.classList.remove('active'));
                el.classList.add('active');
                document.getElementById('pane-'+id).classList.add('active');
              }
              async function castItem(payload){
                st.textContent='Đang bắn lên TV: '+(payload.title||payload.id)+'...';
                try{
                  const r=await fetch('/api/cast',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)});
                  if(r.ok) st.textContent='Đã phát trên TV: '+(payload.title||payload.id);
                  else st.textContent='TV chưa mở được nội dung này';
                }catch(e){st.textContent='Lỗi kết nối Wi-Fi tới TV';}
              }
              function renderCardList(items,type){
                return items.map(it=>{
                  const p=JSON.stringify({type:type,source:it.source||'',id:it.id,title:it.title,posterUrl:it.poster||''}).replace(/'/g,'&#39;');
                  const cls=type==='channel'?'thumb tv':'thumb';
                  const img=it.poster?'<img class="'+cls+'" src="'+esc(it.poster)+'" loading="lazy" onerror="this.style.display=\'none\'">':'';
                  return '<div class="card">'+img+'<div class="meta"><div class="ctitle">'+esc(it.title)+'</div><div class="csub">'+esc(it.subtitle||'')+'</div></div><button class="cast-btn" onclick=\'castItem('+p+')\'>Phát lên TV</button></div>';
                }).join('');
              }
              async function loadStatus(){
                try{
                  const r=await fetch('/api/status');
                  const d=await r.json();
                  if(d.appName) document.getElementById('appTitle').textContent=d.appName+' Co-Pilot';
                  if(d.nowPlaying) document.getElementById('nowBadge').textContent=d.nowPlaying;
                  const chs=d.popularChannels||[];
                  document.getElementById('quickChannels').innerHTML=chs.map(c=>{
                    const p=JSON.stringify({type:'channel',id:c.id,title:c.title}).replace(/'/g,'&#39;');
                    return '<button class="chip" onclick=\'castItem('+p+')\'>'+esc(c.title)+'</button>';
                  }).join('');
                  const cw=d.continueWatching||[];
                  if(cw.length){
                    document.getElementById('cwTitle').style.display='block';
                    document.getElementById('continueCards').innerHTML=renderCardList(cw,'movie');
                  }
                }catch(e){}
              }
              document.getElementById('searchForm').onsubmit=async e=>{
                e.preventDefault();
                const q=document.getElementById('sq').value.trim();
                if(!q)return;
                st.textContent='Đang tìm "'+q+'" trên toàn bộ kho nguồn TV...';
                const box=document.getElementById('searchResults');
                try{
                  const r=await fetch('/api/search?q='+encodeURIComponent(q));
                  const d=await r.json();
                  let html='';
                  if(d.channels&&d.channels.length) html+='<div class="sec-title">Kênh Truyền hình ('+d.channels.length+')</div><div class="cards">'+renderCardList(d.channels,'channel')+'</div>';
                  if(d.sports&&d.sports.length) html+='<div class="sec-title">Thể thao Trực tiếp ('+d.sports.length+')</div><div class="cards">'+renderCardList(d.sports,'sport')+'</div>';
                  if(d.movies&&d.movies.length) html+='<div class="sec-title">Phim Điện ảnh & Bộ ('+d.movies.length+')</div><div class="cards">'+renderCardList(d.movies,'movie')+'</div>';
                  box.innerHTML=html||'<div class="sec-title">Không tìm thấy kết quả phù hợp</div>';
                  st.textContent='Chạm "Phát lên TV" ở mục bất kỳ để mở ngay';
                }catch(err){st.textContent='Lỗi tìm kiếm trên TV';}
              };
              function castCustomUrl(){
                const u=document.getElementById('castUrl').value.trim();
                const t=document.getElementById('castTitle').value.trim()||'Luồng từ Điện thoại';
                if(!u.startsWith('http')){st.textContent='Hãy dán link bắt đầu bằng http:// hoặc https://';return;}
                castItem({type:'url',url:u,title:t});
              }
              async function sendCmd(text){
                if(!text||!text.trim())return;
                st.textContent='Đang gửi: "'+text+'"...';
                try{await fetch('/cmd',{method:'POST',body:text.trim()});st.textContent='Đã gửi: '+text;}
                catch(e){st.textContent='Lỗi kết nối TV';}
              }
              async function sendKey(k){
                try{await fetch('/key?k='+encodeURIComponent(k),{method:'POST'});st.textContent='Phím: '+k;}
                catch(e){st.textContent='Lỗi kết nối TV';}
              }
              document.getElementById('cmdForm').onsubmit=e=>{e.preventDefault();const inp=document.getElementById('cmdQ');sendCmd(inp.value);inp.value='';};
              const SR=window.SpeechRecognition||window.webkitSpeechRecognition,mic=document.getElementById('micBtn');
              let rec=null;
              mic.onclick=()=>{
                if(!SR){st.textContent='Trình duyệt không bật Mic trên HTTP LAN — hãy dùng ô Tìm hoặc Gõ lệnh!';return;}
                if(rec){rec.stop();rec=null;mic.classList.remove('listening');return;}
                rec=new SR();rec.lang='vi-VN';rec.interimResults=true;
                mic.classList.add('listening');st.textContent='Đang nghe tiếng Việt...';
                rec.onresult=e=>{const t=Array.from(e.results).map(r=>r[0].transcript).join('');st.textContent='"'+t+'"';if(e.results[e.results.length-1].isFinal)sendCmd(t);};
                rec.onerror=()=>{mic.classList.remove('listening');rec=null;};
                rec.onend=()=>{mic.classList.remove('listening');rec=null;};
                rec.start();
              };
              loadStatus();
            </script>
            </body>
            </html>
        """.trimIndent()
    }
}
