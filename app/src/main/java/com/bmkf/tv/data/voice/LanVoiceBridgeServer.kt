package com.bmkf.tv.data.voice

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ultra-lightweight (< 1 MB RAM, zero external deps) LAN HTTP voice & remote keyboard bridge.
 * Acts as zero-internet local fallback alongside the HTTPS Cloud TV Remote (`box.nguyendong.cv/tv-remote`).
 */
class LanVoiceBridgeServer(
    private val port: Int = DEFAULT_PORT,
    private val onCommandReceived: (String) -> Unit,
    private val onKeyReceived: (String) -> Unit = {}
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
            client.soTimeout = 4_000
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

            val bodyText = if (method.equals("POST", true) && contentLength in 1..4096) {
                readExactUtf8(input, contentLength).trim()
            } else ""

            when {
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
            <title>BMK TV Voice Remote</title>
            <style>
              *{box-sizing:border-box;font-family:-apple-system,BlinkMacSystemFont,sans-serif}
              body{margin:0;min-height:100vh;background:#080a0f;color:#f5f7fa;display:flex;flex-direction:column;align-items:center;padding:24px 18px}
              h1{font-size:20px;margin:4px 0 6px;font-weight:700;letter-spacing:-.2px}
              p{margin:0 0 22px;color:#94a3b8;font-size:13px;text-align:center}
              #micBtn{width:132px;height:132px;border-radius:50%;border:2px solid rgba(255,255,255,.22);background:#1d4ed8;color:#fff;font-size:16px;font-weight:700;box-shadow:0 8px 24px rgba(0,0,0,.45);cursor:pointer;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:6px;transition:transform .15s}
              #micBtn.listening{background:#dc2626;transform:scale(1.06);box-shadow:0 0 0 10px rgba(255,255,255,.16)}
              #status{margin:16px 0;min-height:22px;font-size:14px;color:#38bdf8;text-align:center}
              form{width:100%;max-width:420px;display:flex;gap:8px;margin-bottom:20px}
              input{flex:1;padding:13px 15px;border-radius:14px;border:1px solid rgba(255,255,255,.15);background:rgba(255,255,255,.08);color:#fff;font-size:15px;outline:none}
              button.send{padding:0 18px;border-radius:14px;border:0;background:#fff;color:#080a0f;font-weight:700;font-size:14px}
              .grid{width:100%;max-width:420px;display:grid;grid-template-columns:repeat(3,1fr);gap:10px}
              .chip{padding:12px 8px;border-radius:14px;border:1px solid rgba(255,255,255,.12);background:rgba(255,255,255,.07);color:#f8fafc;font-size:13px;font-weight:600;cursor:pointer}
              .chip:active{background:#fff;color:#080a0f}
            </style>
            </head>
            <body>
              <h1>BMK TV Voice Remote</h1>
              <p>Nói tiếng Việt hoặc gõ lệnh trực tiếp tới TV qua Wi-Fi nội bộ</p>
              <button id="micBtn" type="button" aria-label="Nói tiếng Việt"><svg width="32" height="32" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 2a3 3 0 0 0-3 3v7a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3Z"/><path d="M19 10v2a7 7 0 0 1-14 0v-2"/><line x1="12" y1="19" x2="12" y2="22"/></svg><span>Nhấn để nói</span></button>
              <div id="status">Sẵn sàng nhận lệnh (Wi-Fi nội bộ)</div>
              <form id="f"><input id="q" placeholder="VD: Mở VTV3, Tìm phim Hành động..." autocomplete="off"><button class="send" type="submit">Gửi</button></form>
              <div class="grid" style="margin-bottom:14px">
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
              <div class="grid">
                <button class="chip" onclick="send('Mở VTV1')">VTV1 HD</button>
                <button class="chip" onclick="send('Mở VTV3')">VTV3 HD</button>
                <button class="chip" onclick="send('Mở HTV7')">HTV7 HD</button>
                <button class="chip" onclick="send('Mở kho phim')">Kho Phim</button>
                <button class="chip" onclick="send('Xem bóng đá')">Sport TV</button>
                <button class="chip" onclick="send('Mở YouTube')">YouTube</button>
              </div>
            <script>
              const st=document.getElementById('status'),btn=document.getElementById('micBtn'),inp=document.getElementById('q');
              async function send(text){
                if(!text||!text.trim())return;
                st.textContent='Đang gửi: "'+text+'"...';
                try{
                  await fetch('/cmd',{method:'POST',body:text.trim()});
                  st.textContent='Đã gửi lệnh: '+text;
                  inp.value='';
                }catch(e){st.textContent='Lỗi kết nối TV';}
              }
              async function sendKey(k){
                try{await fetch('/key?k='+encodeURIComponent(k),{method:'POST'});st.textContent='Phím: '+k;}
                catch(e){st.textContent='Lỗi kết nối TV';}
              }
              document.getElementById('f').onsubmit=e=>{e.preventDefault();send(inp.value);};
              const SR=window.SpeechRecognition||window.webkitSpeechRecognition;
              let rec=null;
              btn.onclick=()=>{
                if(!SR){st.textContent='Trình duyệt không hỗ trợ Mic web — hãy gõ phím ở ô dưới!';return;}
                if(rec){rec.stop();rec=null;btn.classList.remove('listening');return;}
                rec=new SR();rec.lang='vi-VN';rec.interimResults=true;
                btn.classList.add('listening');st.textContent='Đang nghe tiếng Việt...';
                rec.onresult=e=>{
                  const t=Array.from(e.results).map(r=>r[0].transcript).join('');
                  st.textContent='"'+t+'"';
                  if(e.results[e.results.length-1].isFinal){send(t);}
                };
                rec.onerror=()=>{st.textContent='Không nghe rõ — bấm lại để nói';btn.classList.remove('listening');rec=null;};
                rec.onend=()=>{btn.classList.remove('listening');rec=null;};
                rec.start();
              };
            </script>
            </body>
            </html>
        """.trimIndent()
    }
}
