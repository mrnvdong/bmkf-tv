package com.bmkf.tv.data.livetv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import com.bmkf.tv.data.model.LiveStreamMirror
import com.bmkf.tv.data.network.HttpClient
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.coroutines.resumeWithException

enum class ResolvedStreamType {
    HLS,
    DASH,
    PROGRESSIVE
}

data class ResolvedLiveStream(
    val mirror: LiveStreamMirror,
    val finalUrl: String,
    val streamType: ResolvedStreamType,
    val userAgent: String,
    val referrer: String
)

sealed interface StreamResolveOutcome {
    data class Playable(val stream: ResolvedLiveStream) : StreamResolveOutcome
    data class Unplayable(val reason: String) : StreamResolveOutcome
}

sealed interface MirrorRaceResult {
    data class Found(val mirrorIndex: Int, val stream: ResolvedLiveStream) : MirrorRaceResult
    data class AllFailed(val lastReason: String) : MirrorRaceResult
}

/**
 * Fast pre-tune stream sniffer & validator.
 * Solves 3 root causes of "không support / nguồn lỗi" on Android TV:
 * 1. Extensionless redirect URLs (`HaNoiIPTV.short.gy`, `vieon.php`, `vmttv.dpdns.org`, `playlist`)
 *    are resolved to their real CDN URL and classified by actual manifest magic (`#EXTM3U` / `<MPD`)
 *    so ExoPlayer NEVER routes HLS/DASH to ProgressiveMediaSource (`UnrecognizedInputFormatException`).
 * 2. Unsupported DRM streams (SigmaDRM `license.sigmadrm.com`, FairPlay, Widevine-only without ClearKey)
 *    and dead HTTP 404/500/HTML pages are rejected in < 400ms so failover jumps immediately to the next mirror.
 * 3. Uses truly cancellable OkHttp Calls + bounded parallel mirror racing so rapid channel zapping
 *    aborts old sockets immediately and dead channels never stall 20-40 seconds.
 */
@OptIn(ExperimentalCoroutinesApi::class)
object LiveStreamResolver {

    private const val PRIMARY_TIMEOUT_MS = 4_200L
    private const val BACKUP_TIMEOUT_MS = 3_800L
    private const val BACKUP_RACE_CAP_MS = 6_500L
    private const val MAX_PARALLEL_PROBES = 3

    private val probeClient by lazy {
        HttpClient.liveTvOkHttp.newBuilder()
            .connectTimeout(3500, TimeUnit.MILLISECONDS)
            .readTimeout(4500, TimeUnit.MILLISECONDS)
            .build()
    }

    /**
     * Resolves the first playable mirror starting at [startIndex]:
     * - Probes [startIndex] alone first (fast path ~150-300ms for healthy preferred mirror).
     * - If primary fails, races remaining mirrors concurrently (up to [MAX_PARALLEL_PROBES] at once)
     *   and cancels all losing OkHttp calls as soon as any mirror succeeds.
     */
    suspend fun resolveMirrors(
        mirrors: List<LiveStreamMirror>,
        startIndex: Int = 0,
        onMirrorFailed: (index: Int, mirror: LiveStreamMirror, reason: String) -> Unit = { _, _, _ -> },
        resolver: suspend (LiveStreamMirror) -> StreamResolveOutcome = { resolve(it) }
    ): MirrorRaceResult {
        if (mirrors.isEmpty() || startIndex !in mirrors.indices) {
            return MirrorRaceResult.AllFailed("Không có nguồn phát")
        }

        // 1. Fast path: probe preferred primary mirror alone
        val firstMirror = mirrors[startIndex]
        val firstOutcome = withTimeoutOrNull(PRIMARY_TIMEOUT_MS) {
            resolver(firstMirror)
        } ?: StreamResolveOutcome.Unplayable("Hết thời gian kết nối")

        when (firstOutcome) {
            is StreamResolveOutcome.Playable -> {
                return MirrorRaceResult.Found(startIndex, firstOutcome.stream)
            }
            is StreamResolveOutcome.Unplayable -> {
                onMirrorFailed(startIndex, firstMirror, firstOutcome.reason)
                if (startIndex + 1 >= mirrors.size) {
                    return MirrorRaceResult.AllFailed(firstOutcome.reason)
                }
            }
        }

        // 2. Bounded parallel race for backup mirrors with strict overall cap.
        // Hold winner outside withTimeoutOrNull so a slow losing mirror during teardown NEVER discards a found winner!
        val backupIndices = ((startIndex + 1) until mirrors.size).toList()
        var lastReason = (firstOutcome as StreamResolveOutcome.Unplayable).reason
        var foundWinner: MirrorRaceResult.Found? = null

        withTimeoutOrNull(BACKUP_RACE_CAP_MS) {
            coroutineScope {
                val semaphore = Semaphore(MAX_PARALLEL_PROBES)
                val results = Channel<Pair<Int, StreamResolveOutcome>>(Channel.UNLIMITED)
                val jobs = backupIndices.map { idx ->
                    launch(Dispatchers.IO) {
                        val outcome = semaphore.withPermit {
                            withTimeoutOrNull(BACKUP_TIMEOUT_MS) {
                                resolver(mirrors[idx])
                            } ?: StreamResolveOutcome.Unplayable("Hết thời gian kết nối")
                        }
                        results.trySend(idx to outcome)
                    }
                }

                try {
                    repeat(backupIndices.size) {
                        val (idx, outcome) = results.receive()
                        when (outcome) {
                            is StreamResolveOutcome.Playable -> {
                                foundWinner = MirrorRaceResult.Found(idx, outcome.stream)
                                jobs.forEach { it.cancel() }
                                return@coroutineScope
                            }
                            is StreamResolveOutcome.Unplayable -> {
                                lastReason = outcome.reason
                                onMirrorFailed(idx, mirrors[idx], outcome.reason)
                            }
                        }
                    }
                } finally {
                    jobs.forEach { it.cancel() }
                    results.close()
                }
            }
        }

        return foundWinner ?: MirrorRaceResult.AllFailed(lastReason)
    }

    suspend fun resolve(mirror: LiveStreamMirror): StreamResolveOutcome = withContext(Dispatchers.IO) {
        val ua = mirror.userAgent.ifBlank { HttpClient.DEFAULT_USER_AGENT }
        val ref = mirror.referrer.trim()
        val url = mirror.url.trim()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            return@withContext StreamResolveOutcome.Unplayable("URL không hợp lệ")
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", ua)
            .header("Accept", "*/*")
        if (ref.isNotBlank()) {
            reqBuilder.header("Referer", ref)
        }

        val response = try {
            executeCancellable(reqBuilder.build())
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            return@withContext StreamResolveOutcome.Unplayable("Lỗi mạng: ${err.javaClass.simpleName}")
        }

        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) runCatching { response.close() }
        }
        try {
            response.use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext StreamResolveOutcome.Unplayable("HTTP ${resp.code}")
                }
                val finalUrl = resp.request.url.toString()
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                val bodyStream = resp.body?.byteStream()
                    ?: return@withContext StreamResolveOutcome.Unplayable("Luồng rỗng")

                val rawHead = try {
                    readUpTo(bodyStream, maxBytes = 32_768)
                } catch (ioe: IOException) {
                    if (!currentCoroutineContext().isActive) throw CancellationException("Probe cancelled", ioe)
                    return@withContext StreamResolveOutcome.Unplayable("Lỗi đọc luồng")
                }
                if (rawHead.isEmpty()) {
                    return@withContext StreamResolveOutcome.Unplayable("Dữ liệu rỗng")
                }

                val bytes = maybeGunzip(rawHead)
                val text = bytes.decodeToString()

                return@withContext when {
                    text.contains("#EXTM3U") -> {
                        // Reject unsupported paid DRM right in master playlist
                        val drmReject = detectUnsupportedHlsDrm(text)
                        if (drmReject != null) {
                            return@withContext StreamResolveOutcome.Unplayable(drmReject)
                        }
                        // If master playlist, peek first variant to catch SigmaDRM/403 sub-playlists cleanly
                        if (text.contains("#EXT-X-STREAM-INF")) {
                            val variantPath = firstMediaLine(text)
                            if (!variantPath.isNullOrBlank()) {
                                val variantUrl = resolveRelativeUrl(finalUrl, variantPath)
                                val subCheck = checkHlsVariant(variantUrl, ua, ref)
                                if (subCheck != null) {
                                    return@withContext StreamResolveOutcome.Unplayable(subCheck)
                                }
                            }
                        }
                        StreamResolveOutcome.Playable(
                            ResolvedLiveStream(
                                mirror = mirror,
                                finalUrl = finalUrl,
                                streamType = ResolvedStreamType.HLS,
                                userAgent = ua,
                                referrer = ref
                            )
                        )
                    }

                    text.contains("<MPD", ignoreCase = true) -> {
                        val hasClearKey = mirror.clearKey?.isValid == true
                        val dashReject = detectUnsupportedDashDrm(text, hasClearKey = hasClearKey)
                        if (dashReject != null) {
                            return@withContext StreamResolveOutcome.Unplayable(dashReject)
                        }
                        // Verify ClearKey KID actually matches the live MPD's cenc:default_KID so rotated
                        // keys fail fast and hop cleanly to the next mirror instead of throwing CryptoException!
                        val clearKey = mirror.clearKey
                        if (clearKey != null && clearKey.isValid) {
                            val mpdKids = ClearKeyDashManifestParser.extractDefaultKids(text)
                            if (mpdKids.isNotEmpty() && !ClearKeyDrmHelper.matchesAnyKid(clearKey, mpdKids)) {
                                return@withContext StreamResolveOutcome.Unplayable("Khóa ClearKey trong playlist đã đổi (KID không khớp)")
                            }
                        }
                        StreamResolveOutcome.Playable(
                            ResolvedLiveStream(
                                mirror = mirror,
                                finalUrl = finalUrl,
                                streamType = ResolvedStreamType.DASH,
                                userAgent = ua,
                                referrer = ref
                            )
                        )
                    }

                    isProgressiveMedia(ct, bytes) -> {
                        StreamResolveOutcome.Playable(
                            ResolvedLiveStream(
                                mirror = mirror,
                                finalUrl = finalUrl,
                                streamType = ResolvedStreamType.PROGRESSIVE,
                                userAgent = ua,
                                referrer = ref
                            )
                        )
                    }

                    text.contains("<html", ignoreCase = true) || text.contains("<!doctype", ignoreCase = true) -> {
                        StreamResolveOutcome.Unplayable("Máy chủ trả trang HTML lỗi")
                    }

                    else -> {
                        StreamResolveOutcome.Unplayable("Định dạng không hỗ trợ ($ct)")
                    }
                }
            }
        } finally {
            cancelHandle?.dispose()
        }
    }

    private suspend fun executeCancellable(req: Request): Response =
        suspendCancellableCoroutine { cont ->
            val call = probeClient.newCall(req)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) {
                        cont.resume(response) { _, _, _ ->
                            runCatching { response.close() }
                        }
                    } else {
                        runCatching { response.close() }
                    }
                }
            })
        }

    private suspend fun checkHlsVariant(variantUrl: String, ua: String, ref: String): String? {
        val reqBuilder = Request.Builder()
            .url(variantUrl)
            .get()
            .header("User-Agent", ua)
            .header("Accept", "*/*")
        if (ref.isNotBlank()) reqBuilder.header("Referer", ref)

        return try {
            val resp = executeCancellable(reqBuilder.build())
            val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause != null) runCatching { resp.close() }
            }
            try {
                resp.use { r ->
                    if (!r.isSuccessful) return "Variant HTTP ${r.code}"
                    val raw = r.body?.byteStream()?.let { readUpTo(it, 8192) } ?: return "Variant rỗng"
                    val txt = maybeGunzip(raw).decodeToString()
                    if (!txt.contains("#EXTM3U")) return "Variant không phải M3U8"
                    detectUnsupportedHlsDrm(txt)
                }
            } finally {
                cancelHandle?.dispose()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    internal fun detectUnsupportedHlsDrm(m3u8Text: String): String? {
        val lower = m3u8Text.lowercase()
        if (lower.contains("license.sigmadrm.com")) return "SigmaDRM khóa token"
        if (lower.contains("com.apple.streamingkeydelivery")) return "FairPlay DRM không hỗ trợ"
        if (lower.contains("method=sample-aes") && !lower.contains("method=aes-128")) {
            return "SAMPLE-AES DRM không hỗ trợ"
        }
        if (lower.contains("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed") ||
            lower.contains("9a04f079-9840-4286-ab92-e65be0885f95")
        ) {
            return "Widevine/PlayReady HLS không hỗ trợ"
        }
        return null
    }

    internal fun detectUnsupportedDashDrm(mpdText: String, hasClearKey: Boolean): String? {
        if (hasClearKey) return null
        val lower = mpdText.lowercase()
        val hasContentProtection = lower.contains("contentprotection")
        if (!hasContentProtection) return null
        // Clear DASH has no ContentProtection; encrypted DASH without ClearKey key pair cannot play on Android 9
        return "DASH có DRM nhưng thiếu khóa ClearKey"
    }

    internal fun classifyHeadForTest(contentType: String, payload: String): ResolvedStreamType? {
        return when {
            payload.contains("#EXTM3U") -> ResolvedStreamType.HLS
            payload.contains("<MPD", ignoreCase = true) -> ResolvedStreamType.DASH
            isProgressiveMedia(contentType.lowercase(), payload.toByteArray()) -> ResolvedStreamType.PROGRESSIVE
            else -> null
        }
    }

    private fun isProgressiveMedia(ct: String, bytes: ByteArray): Boolean {
        if (ct.contains("audio/") || ct.contains("video/mp2t") || ct.contains("video/mp4") ||
            ct.contains("video/x-flv") || ct.contains("application/octet-stream")
        ) {
            if (bytes.isNotEmpty() && bytes[0] == '<'.code.toByte()) return false
            return true
        }
        // Raw MPEG-TS sync byte 0x47 repeated at 188-byte packet stride
        if (bytes.size >= 377 && bytes[0] == 0x47.toByte() && bytes[188] == 0x47.toByte()) {
            return true
        }
        return false
    }

    private fun firstMediaLine(m3u8: String): String? {
        return m3u8.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
    }

    private fun resolveRelativeUrl(baseUrl: String, relative: String): String {
        if (relative.startsWith("http://", true) || relative.startsWith("https://", true)) return relative
        return runCatching { URI(baseUrl).resolve(relative).toString() }.getOrDefault(relative)
    }

    private fun readUpTo(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(out, total, maxBytes - total)
            if (read <= 0) break
            total += read
        }
        return if (total == maxBytes) out else out.copyOf(total)
    }

    private fun maybeGunzip(bytes: ByteArray): ByteArray {
        if (bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()) {
            return runCatching {
                GZIPInputStream(ByteArrayInputStream(bytes)).use { gz ->
                    readUpTo(gz, 32_768)
                }
            }.getOrDefault(bytes)
        }
        return bytes
    }
}
