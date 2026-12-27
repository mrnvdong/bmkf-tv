package com.bmkf.tv.data.network

import com.bmkf.tv.data.model.AppSettings
import com.bmkf.tv.data.model.DEFAULT_COBE_WEB_URL
import com.bmkf.tv.data.model.DEFAULT_COLATV_API_URL
import com.bmkf.tv.data.model.DEFAULT_COLATV_URL
import com.bmkf.tv.data.model.DEFAULT_GAVANG_URL
import com.bmkf.tv.data.model.DEFAULT_KHOPHIM_API_BASE
import com.bmkf.tv.data.model.DEFAULT_KHOPHIM_WEB_BASE
import com.bmkf.tv.data.model.DEFAULT_NGUONC_API_URL
import com.bmkf.tv.data.model.DEFAULT_SPORTXZ_URL
import com.bmkf.tv.data.model.DEFAULT_SUTBONG_API_URL
import com.bmkf.tv.data.model.DEFAULT_SUTBONG_URL
import com.bmkf.tv.data.model.DEFAULT_VMTTV_URL
import com.bmkf.tv.data.model.DEFAULT_XOICHE_URL
import com.bmkf.tv.data.model.DEFAULT_XOILAC_URL
import com.bmkf.tv.data.storage.LocalStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fetches the live, verified movie & football source domain registry hosted by Cloudflare Worker/KV
 * (`https://car.nguyendong.cv/api/sources`) and updates [LocalStorage] settings cleanly without
 * overwriting custom user URLs (such as custom Stremio manifests).
 */
object SourceDirectorySync {

    const val PRIMARY_REGISTRY_URL = "https://car.nguyendong.cv/api/sources"
    private const val FALLBACK_REGISTRY_URL = "https://carhub-vf5.pages.dev/api/sources"

    private val syncInFlight = AtomicBoolean(false)

    data class SyncApplyResult(
        val updatedSettings: AppSettings,
        val changedFields: List<String>,
        val healthyCount: Int,
        val totalCount: Int
    )

    suspend fun syncNow(storage: LocalStorage, ignoreToggle: Boolean = false): SyncApplyResult? {
        val current = storage.settings.value
        if (!ignoreToggle && !current.autoSyncSourceDomains) return null
        if (!syncInFlight.compareAndSet(false, true)) return null

        return try {
            val rawJson = fetchRegistryJson() ?: return null
            val result = applyRegistryJson(current, rawJson) ?: return null
            storage.updateSettings { latest ->
                applyRegistryJson(latest, rawJson)?.updatedSettings ?: latest
            }
            result
        } finally {
            syncInFlight.set(false)
        }
    }

    private suspend fun fetchRegistryJson(): String? = withContext(Dispatchers.IO) {
        val client = HttpClient.okHttp.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()

        for (url in listOf(PRIMARY_REGISTRY_URL, FALLBACK_REGISTRY_URL)) {
            val body = runCatching {
                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
            }.getOrNull()
            if (!body.isNullOrBlank() && body.contains("\"sources\"")) {
                return@withContext body
            }
        }
        null
    }

    internal fun applyRegistryJson(
        current: AppSettings,
        rawJson: String,
        nowMs: Long = System.currentTimeMillis()
    ): SyncApplyResult? {
        val root = runCatching { HttpClient.json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return null
        val sources = root["sources"] as? JsonObject ?: return null

        val healthyCount = root["healthyCount"]?.jsonPrimitive?.intOrNull ?: sources.size
        val totalCount = root["totalCount"]?.jsonPrimitive?.intOrNull ?: sources.size
        MovieSpeedRegistry.updateFromSourcesRootJson(root)
        val nextLastAuto = current.lastAutoSyncedUrls.toMutableMap()
        val changedFields = mutableListOf<String>()

        fun sourceField(id: String, field: String, fallbackField: String = "url"): String? {
            val obj = sources[id] as? JsonObject ?: return null
            val healthy = obj["healthy"]?.jsonPrimitive?.booleanOrNull ?: true
            if (!healthy) return null
            val v = obj[field]?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                ?: obj[fallbackField]?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            return v
        }

        fun resolveUpdatedUrl(
            key: String,
            currentVal: String,
            remoteVal: String?,
            knownLegacyValues: Set<String>
        ): String {
            if (remoteVal.isNullOrBlank()) return currentVal
            val cleanRemote = normalizeCompare(remoteVal)
            val cleanCurrent = normalizeCompare(currentVal)
            val prevAuto = nextLastAuto[key]?.let(::normalizeCompare)
            val currentHost = extractHost(currentVal)

            val isManagedDefault = currentVal.isBlank() ||
                cleanCurrent == prevAuto ||
                cleanCurrent in knownLegacyValues ||
                currentHost in knownLegacyValues

            if (!isManagedDefault) return currentVal

            nextLastAuto[key] = remoteVal
            if (cleanRemote != cleanCurrent) {
                changedFields += key
                return remoteVal
            }
            return currentVal
        }

        val kkRemote = sourceField("kkphim", "apiUrl")
        val vsRemote = sourceField("vsmov", "apiUrl")
        val cbWebRemote = sourceField("cobephim", "webUrl")
        val cbApiRemote = sourceField("cobephim", "apiUrl")
        val ncRemote = sourceField("nguonc", "apiUrl")
        val kpWebRemote = sourceField("khophim", "webUrl")
        val kpApiRemote = sourceField("khophim", "apiUrl")
        val xlRemote = sourceField("xoilac", "url")
        val gvRemote = sourceField("gavang", "url")
        val xcRemote = sourceField("xoiche", "url")
        val clRemote = sourceField("cola", "webUrl")
        val clApiRemote = sourceField("cola", "apiUrl", fallbackField = "apiUrl")
        val sbWebRemote = sourceField("sutbong", "webUrl")
        val sbApiRemote = sourceField("sutbong", "apiUrl", fallbackField = "apiUrl")
        val sxRemote = sourceField("sportxz", "url")

        val nextKk = resolveUpdatedUrl("kkPhimBaseUrl", current.kkPhimBaseUrl, kkRemote, LEGACY_KKPHIM)
        val nextVs = resolveUpdatedUrl("vsMovBaseUrl", current.vsMovBaseUrl, vsRemote, LEGACY_VSMOV)
        val nextCbWeb = resolveUpdatedUrl("coBeWebBaseUrl", current.coBeWebBaseUrl, cbWebRemote, LEGACY_COBE_WEB)
        val nextCbApi = resolveUpdatedUrl("coBeApiBaseUrl", current.coBeApiBaseUrl, cbApiRemote, LEGACY_COBE_API)

        val allowNguonCReplace = !current.k20ManifestUrl.trim().endsWith("/manifest.json", ignoreCase = true) ||
            current.k20ManifestUrl.contains("sc.k-20.xyz", ignoreCase = true)
        val nextK20 = if (allowNguonCReplace) {
            resolveUpdatedUrl("k20ManifestUrl", current.k20ManifestUrl, ncRemote, LEGACY_NGUONC)
        } else {
            current.k20ManifestUrl
        }

        val nextKpWeb = resolveUpdatedUrl("khoPhimWebBaseUrl", current.khoPhimWebBaseUrl, kpWebRemote, LEGACY_KHOPHIM_WEB)
        val nextKpApi = resolveUpdatedUrl("khoPhimApiBaseUrl", current.khoPhimApiBaseUrl, kpApiRemote, LEGACY_KHOPHIM_API)
        val nextXl = resolveUpdatedUrl("xoiLacUrl", current.xoiLacUrl, xlRemote, LEGACY_XOILAC)
        val nextGv = resolveUpdatedUrl("gaVangUrl", current.gaVangUrl, gvRemote, LEGACY_GAVANG)
        val nextXc = resolveUpdatedUrl("xoiCheUrl", current.xoiCheUrl, xcRemote, LEGACY_XOICHE)
        val nextCl = resolveUpdatedUrl("colaTvUrl", current.colaTvUrl, clRemote, LEGACY_COLA)
        val nextClApi = resolveUpdatedUrl("colaTvApiUrl", current.colaTvApiUrl, clApiRemote, LEGACY_COLA_API)
        val nextSbWeb = resolveUpdatedUrl("sutBongUrl", current.sutBongUrl, sbWebRemote, LEGACY_SUTBONG_WEB)
        val nextSbApi = resolveUpdatedUrl("sutBongApiUrl", current.sutBongApiUrl, sbApiRemote, LEGACY_SUTBONG_API)
        val nextSx = resolveUpdatedUrl("sportXzUrl", current.sportXzUrl, sxRemote, LEGACY_SPORTXZ)
        val vmttvRemote = MovieSpeedRegistry.latestResolvedVmttvUrl()
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        val nextVmttv = resolveUpdatedUrl("vmttvUrl", current.vmttvUrl, vmttvRemote, LEGACY_VMTTV)

        val updated = current.copy(
            vmttvUrl = nextVmttv,
            kkPhimBaseUrl = nextKk,
            vsMovBaseUrl = nextVs,
            coBeWebBaseUrl = nextCbWeb,
            coBeApiBaseUrl = nextCbApi,
            k20ManifestUrl = nextK20,
            khoPhimWebBaseUrl = nextKpWeb,
            khoPhimApiBaseUrl = nextKpApi,
            xoiLacUrl = nextXl,
            gaVangUrl = nextGv,
            xoiCheUrl = nextXc,
            colaTvUrl = nextCl,
            colaTvApiUrl = nextClApi,
            sutBongUrl = nextSbWeb,
            sutBongApiUrl = nextSbApi,
            sportXzUrl = nextSx,
            lastSourceSyncEpochMs = nowMs,
            lastAutoSyncedUrls = nextLastAuto
        )

        return SyncApplyResult(
            updatedSettings = updated,
            changedFields = changedFields,
            healthyCount = healthyCount,
            totalCount = totalCount
        )
    }

    private fun normalizeCompare(url: String): String = url.trim().trimEnd('/').lowercase()

    private fun extractHost(url: String): String =
        runCatching { URI(url.trim()).host?.lowercase().orEmpty() }.getOrDefault("")

    private val LEGACY_KKPHIM = setOf("https://phimapi.com", "phimapi.com")
    private val LEGACY_VSMOV = setOf("https://vsmov.com/api", "vsmov.com")
    private val LEGACY_COBE_WEB = setOf(
        normalizeCompare(DEFAULT_COBE_WEB_URL),
        "https://cobephim.club",
        "https://cobephim.wiki",
        "cobephim.rest",
        "cobephim.club",
        "cobephim.wiki"
    )
    private val LEGACY_COBE_API = setOf(
        "https://egluy2hhb21vaw5ndw9pbmhl.darkbytes.xyz/api/v1",
        "egluy2hhb21vaw5ndw9pbmhl.darkbytes.xyz"
    )
    private val LEGACY_NGUONC = setOf(
        normalizeCompare(DEFAULT_NGUONC_API_URL),
        "https://phim.nguonc.com/api",
        "phim.nguonc.com",
        "sc.k-20.xyz"
    )
    private val LEGACY_KHOPHIM_WEB = setOf(normalizeCompare(DEFAULT_KHOPHIM_WEB_BASE), "khophim.top")
    private val LEGACY_KHOPHIM_API = setOf(normalizeCompare(DEFAULT_KHOPHIM_API_BASE), "kp.streamhub.solutions")
    private val LEGACY_XOILAC = setOf(
        normalizeCompare(DEFAULT_XOILAC_URL),
        "https://xoilacz.ca",
        "https://xoilaczlz.co",
        "https://xoilaczmz.co",
        "https://xoilaczdd.tv",
        "xoilacz.ca",
        "xoilaczlz.co",
        "xoilaczmz.co",
        "xoilaczdd.tv"
    )
    private val LEGACY_GAVANG = setOf(
        normalizeCompare(DEFAULT_GAVANG_URL),
        "https://gavang69.com",
        "https://gavango.com",
        "gavang69.com",
        "gavango.com"
    )
    private val LEGACY_XOICHE = setOf(normalizeCompare(DEFAULT_XOICHE_URL), "https://xoiche.live", "xoiche.live")
    private val LEGACY_COLA = setOf(
        normalizeCompare(DEFAULT_COLATV_URL),
        "https://colatv111.live",
        "https://colatvwsi.cc",
        "https://colatvwsj.cc",
        "https://colatvwsk.cc",
        "colatv111.live",
        "colatvwsi.cc",
        "colatvwsj.cc",
        "colatvwsk.cc"
    )
    private val LEGACY_COLA_API = setOf(
        normalizeCompare(DEFAULT_COLATV_API_URL),
        "https://api.cltvlv.com",
        "api.cltvlv.com"
    )
    private val LEGACY_SUTBONG_WEB = setOf(
        normalizeCompare(DEFAULT_SUTBONG_URL),
        "https://sutbongtv.tv",
        "https://sutbong.tv",
        "sutbongtv.tv",
        "sutbong.tv"
    )
    private val LEGACY_SUTBONG_API = setOf(
        normalizeCompare(DEFAULT_SUTBONG_API_URL),
        "https://biz.vnres.co/api/live/livingRoom",
        "biz.vnres.co"
    )
    private val LEGACY_SPORTXZ = setOf(
        normalizeCompare(DEFAULT_SPORTXZ_URL),
        "https://sportxz.fun",
        "https://sportxz.bond",
        "sportxz.fun",
        "sportxz.bond"
    )
    private val LEGACY_VMTTV = setOf(
        normalizeCompare(DEFAULT_VMTTV_URL),
        "https://tinyurl.com/vmt47"
    )
}
