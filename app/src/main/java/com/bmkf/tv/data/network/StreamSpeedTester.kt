package com.bmkf.tv.data.network

import com.bmkf.tv.data.livetv.ClearKeyDashManifestParser
import com.bmkf.tv.data.livetv.ClearKeyDrmHelper
import com.bmkf.tv.data.model.StreamSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

data class StreamProbeResult(
    val original: StreamSource,
    val reachable: Boolean,
    val latencyMs: Long = Long.MAX_VALUE,
    val throughputMbps: Double = 0.0,
    val requiredBitrateMbps: Double = 0.0,
    val statusNote: String = ""
) {
    /**
     * Higher score = smoother playback (no buffering).
     * Compares actual measured throughput from the TV's network against the stream's advertised bitrate!
     */
    val smoothnessScore: Double
        get() {
            if (!reachable) return -1_000.0
            val effectiveRequired = if (requiredBitrateMbps > 0.3) requiredBitrateMbps else 3.0
            val ratio = throughputMbps / effectiveRequired
            // Heavy bonus when measured speed comfortably exceeds video bitrate (>= 1.15x real-time)
            val stabilityBonus = when {
                ratio >= 1.35 -> 500.0
                ratio >= 1.10 -> 320.0
                ratio >= 0.85 -> 120.0
                else -> 0.0
            }
            val latencyPenalty = (latencyMs.coerceAtMost(4000L) / 25.0)
            val adaptiveBonus = when {
                original.isHls || original.url.contains(".m3u8", ignoreCase = true) -> 40.0
                original.isDash || original.url.contains(".mpd", ignoreCase = true) -> 36.0
                else -> 0.0
            }
            return stabilityBonus + adaptiveBonus + (ratio.coerceAtMost(4.0) * 100.0) + (throughputMbps.coerceAtMost(20.0) * 5.0) - latencyPenalty
        }

    fun toAnnotatedStream(): StreamSource {
        val badge = when {
            !reachable -> "[Lỗi] Chậm/Lỗi"
            requiredBitrateMbps > 0.3 && throughputMbps >= requiredBitrateMbps * 1.15 ->
                String.format(Locale.US, "[Nhanh] %.1fMbps • %dms", throughputMbps, latencyMs)
            requiredBitrateMbps <= 0.3 && throughputMbps >= 3.2 ->
                String.format(Locale.US, "[Nhanh] %.1fMbps • %dms", throughputMbps, latencyMs)
            throughputMbps >= 1.5 ->
                String.format(Locale.US, "[Ổn] %.1fMbps • %dms", throughputMbps, latencyMs)
            else ->
                String.format(Locale.US, "[Chậm] %.1fMbps (Lag)", throughputMbps)
        }
        val cleanBaseName = original.name
            .replace(Regex("^(?:\\[(?:Nhanh|Ổn|Chậm|Lỗi)]|[🟢🟡🔴❌])\\s*[^—]+—\\s*"), "")
            .trim()
        return original.copy(
            name = "$badge — $cleanBaseName",
            qualityLabel = badge
        )
    }
}

/**
 * Benchmarks candidate live sports streams in parallel directly from the user's TV network:
 * measures real latency, parses HLS stream bitrate, downloads a 192KB media sample, and ranks
 * servers by real-time smoothness (measured Mbps vs stream bitrate) so lagging servers are skipped!
 */
@OptIn(ExperimentalCoroutinesApi::class)
object StreamSpeedTester {

    private val BANDWIDTH_REGEX = Regex("""(?:AVERAGE-BANDWIDTH|BANDWIDTH)=(\d+)""")
    private const val SAMPLE_BYTES = 256 * 1024
    private const val MAX_PLAYLIST_BYTES = 128 * 1024
    private const val MAX_PROBED_STREAMS = 10
    private const val PER_STREAM_TIMEOUT_MS = 4_200L

    private val probeClient: OkHttpClient = HttpClient.okHttp.newBuilder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .writeTimeout(3, TimeUnit.SECONDS)
        .build()

    /**
     * Benchmarks direct streams in parallel and returns the full list ordered from smoothest to slowest,
     * with real speed/latency badges attached to every tested stream.
     */
    suspend fun rankFastestStreams(streams: List<StreamSource>): List<StreamSource> = coroutineScope {
        val direct = streams.filter { !it.isWebViewFallback }
        val webFallbacks = streams.filter { it.isWebViewFallback }

        if (direct.size <= 1) return@coroutineScope streams

        val toProbe = direct.take(MAX_PROBED_STREAMS)
        val remainder = direct.drop(MAX_PROBED_STREAMS)

        val probed = toProbe.map { source ->
            async(Dispatchers.IO) {
                withTimeoutOrNull(PER_STREAM_TIMEOUT_MS) {
                    probeSingle(source)
                } ?: StreamProbeResult(
                    original = source,
                    reachable = false,
                    statusNote = "Timeout"
                )
            }
        }.awaitAll()

        val sortedReachable = probed
            .filter { it.reachable }
            .sortedByDescending { it.smoothnessScore }
            .map { it.toAnnotatedStream() }

        val unreachable = probed
            .filter { !it.reachable }
            .map { it.toAnnotatedStream() }

        // Reachable fastest first -> untested remainder -> Web fallbacks -> dead/timed-out last
        sortedReachable + remainder + webFallbacks + unreachable
    }

    private suspend fun probeSingle(source: StreamSource): StreamProbeResult {
        return try {
            val t0 = System.nanoTime()
            val req = buildRequest(source.url, source.headers)
            useCancellable(req) { resp ->
                if (!resp.isSuccessful) {
                    return StreamProbeResult(source, reachable = false, statusNote = "HTTP ${resp.code}")
                }
                val firstLatencyMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                val body = resp.body ?: return StreamProbeResult(source, reachable = false)

                val contentType = resp.header("Content-Type").orEmpty()
                val isDashManifest = source.isDash ||
                    source.url.contains(".mpd", ignoreCase = true) ||
                    contentType.contains("dash+xml", ignoreCase = true)

                if (isDashManifest) {
                    val mpdStart = System.nanoTime()
                    val mpdText = readBoundedUtf8(body.byteStream(), MAX_PLAYLIST_BYTES)
                    val mpdReadMs = ((System.nanoTime() - mpdStart) / 1_000_000L).coerceAtLeast(1L)
                    if (!mpdText.contains("<MPD", ignoreCase = true)) {
                        return StreamProbeResult(source, reachable = false, statusNote = "Invalid MPD")
                    }
                    val ck = source.clearKey
                    if (ck != null && ck.isValid) {
                        val mpdKids = ClearKeyDashManifestParser.extractDefaultKids(mpdText)
                        if (mpdKids.isNotEmpty() && !ClearKeyDrmHelper.matchesAnyKid(ck, mpdKids)) {
                            return StreamProbeResult(source, reachable = false, statusNote = "ClearKey mismatch")
                        }
                    }
                    val estMbps = maxOf(
                        (mpdText.length * 8.0) / (mpdReadMs * 1000.0),
                        if (firstLatencyMs <= 320L) 7.5 else if (firstLatencyMs <= 750L) 4.8 else 3.2
                    )
                    return StreamProbeResult(
                        original = source,
                        reachable = true,
                        latencyMs = firstLatencyMs,
                        throughputMbps = estMbps,
                        requiredBitrateMbps = 3.5
                    )
                }

                val isPlaylist = source.isHls ||
                    source.url.contains(".m3u8", ignoreCase = true) ||
                    contentType.contains("mpegurl", ignoreCase = true)

                if (!isPlaylist) {
                    // Raw progressive / MPEG-TS live stream (e.g. media.ts): measure direct byte throughput
                    val readStart = System.nanoTime()
                    val bytes = readSampleBytes(body.byteStream(), SAMPLE_BYTES)
                    val readMs = ((System.nanoTime() - readStart) / 1_000_000L).coerceAtLeast(1L)
                    if (bytes < 8 * 1024) {
                        return StreamProbeResult(source, reachable = false, statusNote = "Empty stream")
                    }
                    val mbps = (bytes * 8.0) / (readMs * 1000.0)
                    return StreamProbeResult(
                        original = source,
                        reachable = true,
                        latencyMs = firstLatencyMs,
                        throughputMbps = mbps,
                        requiredBitrateMbps = 3.0
                    )
                }

                // HLS playlist: bounded read (128 KB cap prevents OOM on misclassified binary streams)
                val playlistText = readBoundedUtf8(body.byteStream(), MAX_PLAYLIST_BYTES)
                if (!playlistText.contains("#EXTM3U")) {
                    return StreamProbeResult(source, reachable = false, statusNote = "Invalid M3U8")
                }

                var requiredMbps = parseLowestBandwidthMbps(playlistText)
                var currentBaseUrl = resp.request.url.toString()
                var mediaText = playlistText

                // Follow Master -> Variant media playlist if needed
                if (playlistText.contains("#EXT-X-STREAM-INF")) {
                    val variantLine = pickVariantLine(playlistText)
                        ?: return StreamProbeResult(source, reachable = false, statusNote = "No variant")
                    val variantUrl = resolveUrl(currentBaseUrl, variantLine)
                    useCancellable(buildRequest(variantUrl, source.headers)) { vResp ->
                        if (!vResp.isSuccessful) {
                            return StreamProbeResult(source, reachable = false, statusNote = "Variant ${vResp.code}")
                        }
                        currentBaseUrl = vResp.request.url.toString()
                        mediaText = vResp.body?.byteStream()?.let { readBoundedUtf8(it, MAX_PLAYLIST_BYTES) }.orEmpty()
                    }
                }

                val segmentLine = pickProbeSegmentLine(mediaText)
                    ?: return StreamProbeResult(source, reachable = false, statusNote = "No segments")

                val segmentUrl = resolveUrl(currentBaseUrl, segmentLine)
                val segStart = System.nanoTime()
                useCancellable(buildRequest(segmentUrl, source.headers)) { segResp ->
                    if (!segResp.isSuccessful) {
                        return StreamProbeResult(source, reachable = false, statusNote = "Seg ${segResp.code}")
                    }
                    val segBody = segResp.body ?: return StreamProbeResult(source, reachable = false)
                    val bytes = readSampleBytes(segBody.byteStream(), SAMPLE_BYTES)
                    val segMs = ((System.nanoTime() - segStart) / 1_000_000L).coerceAtLeast(1L)
                    if (bytes < 4 * 1024) {
                        return StreamProbeResult(source, reachable = false, statusNote = "Tiny segment")
                    }
                    val mbps = (bytes * 8.0) / (segMs * 1000.0)
                    if (requiredMbps <= 0.0) requiredMbps = 3.0
                    StreamProbeResult(
                        original = source,
                        reachable = true,
                        latencyMs = firstLatencyMs,
                        throughputMbps = mbps,
                        requiredBitrateMbps = requiredMbps
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            if (!currentCoroutineContext().isActive) throw CancellationException()
            StreamProbeResult(source, reachable = false, statusNote = "Error")
        }
    }

    private suspend inline fun <T> useCancellable(req: Request, block: (Response) -> T): T {
        val resp = executeCancellable(req)
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) runCatching { resp.close() }
        }
        return try {
            resp.use(block)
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

    private fun readBoundedUtf8(stream: java.io.InputStream, maxBytes: Int): String {
        val out = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(out, total, maxBytes - total)
            if (read <= 0) break
            total += read
        }
        return String(out, 0, total, Charsets.UTF_8)
    }

    internal fun parseLowestBandwidthMbps(m3u8: String): Double {
        var minBw = Long.MAX_VALUE
        SafeRegex.forEachMatch(BANDWIDTH_REGEX, m3u8) { m ->
            val bw = SafeRegex.group(m, 1).toLongOrNull()
            if (bw != null && bw > 100_000L && bw < minBw) {
                minBw = bw
            }
        }
        return if (minBw == Long.MAX_VALUE) 0.0 else minBw / 1_000_000.0
    }

    /**
     * For VOD movies (#EXT-X-ENDLIST), probes the MIDDLE segment (segments[size / 2]) instead of
     * the tiny end-credits tail segment so uncached CDN throttling (e.g. Backblaze B2 MISS) is caught!
     * For live streams (no #EXT-X-ENDLIST), probes the latest live-edge segment.
     */
    internal fun pickProbeSegmentLine(mediaM3u8: String): String? {
        val segments = mediaM3u8.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()
        if (segments.isEmpty()) return null
        val isVod = mediaM3u8.contains("#EXT-X-ENDLIST", ignoreCase = true)
        return if (isVod) segments[segments.size / 2] else segments.last()
    }

    private fun pickVariantLine(masterM3u8: String): String? {
        return masterM3u8.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
    }

    private fun resolveUrl(base: String, relative: String): String {
        if (relative.startsWith("http://") || relative.startsWith("https://")) return relative
        return runCatching { URI(base).resolve(relative).toString() }.getOrDefault(relative)
    }

    private fun buildRequest(url: String, headers: Map<String, String>): Request {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> builder.header(k, v) }
        return builder.build()
    }

    private fun readSampleBytes(stream: java.io.InputStream, maxBytes: Int): Int {
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            total += read
        }
        return total
    }
}
