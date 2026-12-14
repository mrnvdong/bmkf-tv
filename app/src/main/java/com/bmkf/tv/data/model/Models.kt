package com.bmkf.tv.data.model

import androidx.compose.runtime.Immutable
import com.bmkf.tv.BuildConfig
import kotlinx.serialization.Serializable

@Immutable
@Serializable
enum class SourceId(
    val displayName: String,
    val shortLabel: String,
    val accentHex: Long,
    val description: String
) {
    KKPHIM(
        displayName = "KKPhim",
        shortLabel = "KK",
        accentHex = 0xFFE50914,
        description = "API công khai phimapi.com — HLS trực tiếp tốc độ cao"
    ),
    VSMOV(
        displayName = "VSMOV",
        shortLabel = "VS",
        accentHex = 0xFF3B82F6,
        description = "API công khai vsmov.com — Kho phim HD & phụ đề rời VTT"
    ),
    COBEPHIM(
        displayName = "CoBePhim",
        shortLabel = "CB",
        accentHex = 0xFFF5C518,
        description = "Nguồn cobephim.rest — Đa server, Song ngữ, Thuyết minh"
    ),
    K20(
        displayName = "NguonC",
        shortLabel = "NC",
        accentHex = 0xFF10B981,
        description = "API phim.nguonc.com — 33.800+ phim Bộ/Lẻ HD & Tự ghép HLS KK/VS"
    ),
    SHOWBOX(
        displayName = "ShowBox",
        shortLabel = "SB",
        accentHex = 0xFFA855F7,
        description = "Stremio ShowBox 4K/1080P (FebBox) + Cinemeta & Phụ đề Việt"
    ),
    KHOPHIM(
        displayName = "KhoPhim",
        shortLabel = "KP",
        accentHex = 0xFF84CC16,
        description = "Nguồn khophim.top — Phim Bộ/Lẻ FHD & Publisher API"
    ),
    SPORT_TV(
        displayName = "Sport TV",
        shortLabel = "SPORT",
        accentHex = 0xFFFF6B00,
        description = "Nuvio Sports — Bóng đá, MMA trực tiếp, TV thể thao 24/7 & Xem lại"
    )
}

@Immutable
@Serializable
enum class MediaType {
    MOVIE,
    SERIES,
    TV
}

@Immutable
@Serializable
data class MovieItem(
    val source: SourceId,
    val id: String,
    val title: String,
    val originTitle: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val year: String = "",
    val quality: String = "",
    val lang: String = "",
    val episodeCurrent: String = "",
    val rating: String = "",
    val mediaType: MediaType = MediaType.MOVIE,
    val description: String = ""
) {
    val uniqueKey: String get() = "${source.name}:$id"
}

@Immutable
@Serializable
data class GenreItem(
    val slug: String,
    val name: String
)

@Immutable
data class CatalogTab(
    val id: String,
    val title: String,
    val mediaType: MediaType = MediaType.MOVIE,
    val genres: List<GenreItem> = emptyList()
)

@Immutable
data class HomeSection(
    val id: String,
    val title: String,
    val source: SourceId,
    val catalogId: String? = null,
    val movies: List<MovieItem>
)

@Immutable
data class PagedMovies(
    val items: List<MovieItem>,
    val page: Int,
    val hasMore: Boolean
)

@Immutable
@Serializable
data class EpisodeItem(
    val id: String,
    val name: String,
    val slug: String = "",
    val season: Int = 1,
    val episodeNumber: Int = 1,
    val serverName: String = "Mặc định",
    val streamUrl: String = "",
    val embedUrl: String = "",
    val k20VideoId: String = "",
    val coBeEpisodeId: Long = 0L
) {
    /**
     * Finds the best matching episode index when the user switches servers (e.g. Vietsub -> Thuyết Minh or ShowBox 4K).
     */
    fun findMatchingIndexIn(targetEpisodes: List<EpisodeItem>): Int {
        if (targetEpisodes.isEmpty()) return -1
        targetEpisodes.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { return it }
        if (targetEpisodes.size == 1 && isFullMovieEpisodeLabel(name) && isFullMovieEpisodeLabel(targetEpisodes[0].name)) {
            return 0
        }
        if (slug.isNotBlank() && slug != "showbox_4k" && slug != "showbox_1080p") {
            targetEpisodes.indexOfFirst { it.slug.equals(slug, ignoreCase = true) }.takeIf { it >= 0 }?.let { return it }
        }
        if (episodeNumber > 0) {
            targetEpisodes.indexOfFirst { it.season == season && it.episodeNumber == episodeNumber }
                .takeIf { it >= 0 }?.let { return it }
        }
        val cleanNum = extractCleanEpisodeNumber(name)
        if (cleanNum != null) {
            targetEpisodes.indexOfFirst {
                it.episodeNumber == cleanNum || extractCleanEpisodeNumber(it.name) == cleanNum
            }.takeIf { it >= 0 }?.let { return it }
        }
        return -1
    }
}

@Immutable
@Serializable
data class EpisodeServer(
    val serverName: String,
    val season: Int = 1,
    val episodes: List<EpisodeItem>
)

@Immutable
@Serializable
data class MovieDetail(
    val item: MovieItem,
    val description: String = "",
    val runtime: String = "",
    val status: String = "",
    val episodeTotal: String = "",
    val genres: List<String> = emptyList(),
    val countries: List<String> = emptyList(),
    val directors: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val servers: List<EpisodeServer> = emptyList(),
    val imdbId: String = "",
    val tmdbId: String = ""
)

@Immutable
@Serializable
data class SubtitleTrack(
    val url: String,
    val language: String = "vi",
    val label: String = "Tiếng Việt",
    val mimeType: String = ""
)

@Immutable
@Serializable
data class StreamSource(
    val name: String,
    val url: String,
    val isHls: Boolean = true,
    val isWebViewFallback: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<SubtitleTrack> = emptyList(),
    val qualityLabel: String = ""
)

@Immutable
@Serializable
data class WatchHistoryEntry(
    val movie: MovieItem,
    val episodeId: String,
    val episodeName: String,
    val serverName: String,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    /**
     * Resolves the matching episode index in [episodes], preserving progress even across different servers.
     */
    fun findMatchingEpisodeIndex(episodes: List<EpisodeItem>): Int {
        if (episodes.isEmpty()) return -1
        episodes.indexOfFirst { it.id == episodeId }.takeIf { it >= 0 }?.let { return it }
        val cleanSaved = episodeName.trim()
        if (cleanSaved.isNotBlank()) {
            episodes.indexOfFirst { it.name.trim().equals(cleanSaved, ignoreCase = true) }
                .takeIf { it >= 0 }?.let { return it }
        }
        if (episodes.size == 1 && isFullMovieEpisodeLabel(cleanSaved) && isFullMovieEpisodeLabel(episodes[0].name)) {
            return 0
        }
        val targetNum = extractCleanEpisodeNumber(cleanSaved)
        if (targetNum != null && targetNum > 0) {
            episodes.indexOfFirst {
                it.episodeNumber == targetNum || extractCleanEpisodeNumber(it.name) == targetNum
            }.takeIf { it >= 0 }?.let { return it }
        }
        return -1
    }
}

private val MODEL_QUALITY_REGEX = Regex("""\b(?:2160p|1080p|720p|480p|360p|4k|2k|8k)\b""", RegexOption.IGNORE_CASE)
private val MODEL_DIGIT_REGEX = Regex("""\d+""")

internal fun extractCleanEpisodeNumber(label: String): Int? {
    val stripped = MODEL_QUALITY_REGEX.replace(label, " ")
    return MODEL_DIGIT_REGEX.find(stripped)?.value?.toIntOrNull()
}

internal fun isFullMovieEpisodeLabel(label: String): Boolean {
    val lower = label.trim().lowercase()
    return lower.isBlank() ||
        lower.contains("full") ||
        lower == "hd" ||
        lower == "fhd" ||
        lower == "vietsub" ||
        lower == "thuyết minh"
}

@Immutable
@Serializable
enum class VideoScaleMode(val label: String) {
    AUTO("Tự động"),
    FIT("Gốc"),
    ZOOM("Zoom đầy"),
    FILL("Đầy 16:9"),
    FORCE_16_9("Ép 16:9");

    fun next(): VideoScaleMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

val DEFAULT_SHOWBOX_MANIFEST_URL: String = BuildConfig.DEFAULT_SHOWBOX_MANIFEST_URL

const val DEFAULT_SPORT_TV_URL =
    "https://nuviosports.xyz/eyJ0aW1lem9uZSI6IkFzaWEvU2FpZ29uIiwic3BvcnRzIjoiZm9vdGJhbGwsbW1hIn0/collections.json"

val DEFAULT_HIGHFLY_SPORT_URL: String = BuildConfig.DEFAULT_HIGHFLY_SPORT_URL

const val DEFAULT_XOILAC_URL = "https://xoilaczlz.co"

const val DEFAULT_GAVANG_URL = "https://gavango.com/"

const val DEFAULT_XOICHE_URL = "https://xoiche.live/"

const val DEFAULT_COLATV_URL = "https://colatvwsi.cc/"

const val DEFAULT_COBE_WEB_URL = "https://cobephim.rest"

const val DEFAULT_NGUONC_API_URL = "https://phim.nguonc.com/api"

const val DEFAULT_KHOPHIM_API_BASE = "https://kp.streamhub.solutions/publisher"

const val DEFAULT_KHOPHIM_WEB_BASE = "https://khophim.top"

val DEFAULT_KHOPHIM_API_KEY: String = BuildConfig.DEFAULT_KHOPHIM_API_KEY

@Immutable
@Serializable
data class AppSettings(
    val schemaVersion: Int = 10,
    val enabledSources: Set<SourceId> = setOf(
        SourceId.KKPHIM,
        SourceId.VSMOV,
        SourceId.COBEPHIM,
        SourceId.K20,
        SourceId.SHOWBOX,
        SourceId.KHOPHIM,
        SourceId.SPORT_TV
    ),
    val kkPhimBaseUrl: String = "https://phimapi.com",
    val vsMovBaseUrl: String = "https://vsmov.com/api",
    val coBeApiBaseUrl: String = "https://egluy2hhb21vaw5ndw9pbmhl.darkbytes.xyz/api/v1",
    val coBeWebBaseUrl: String = DEFAULT_COBE_WEB_URL,
    val k20ManifestUrl: String = DEFAULT_NGUONC_API_URL,
    val showBoxManifestUrl: String = DEFAULT_SHOWBOX_MANIFEST_URL,
    val khoPhimApiBaseUrl: String = DEFAULT_KHOPHIM_API_BASE,
    val khoPhimApiKey: String = DEFAULT_KHOPHIM_API_KEY,
    val khoPhimWebBaseUrl: String = DEFAULT_KHOPHIM_WEB_BASE,
    val sportTvUrl: String = DEFAULT_SPORT_TV_URL,
    val highFlySportUrl: String = DEFAULT_HIGHFLY_SPORT_URL,
    val xoiLacUrl: String = DEFAULT_XOILAC_URL,
    val gaVangUrl: String = DEFAULT_GAVANG_URL,
    val xoiCheUrl: String = DEFAULT_XOICHE_URL,
    val colaTvUrl: String = DEFAULT_COLATV_URL,
    val autoSyncSourceDomains: Boolean = true,
    val lastSourceSyncEpochMs: Long = 0L,
    val lastAutoSyncedUrls: Map<String, String> = emptyMap(),
    val autoPlayNext: Boolean = true,
    val subtitleEnabled: Boolean = true,
    val subtitleTextScale: Float = 1.0f,
    val defaultScaleMode: VideoScaleMode = VideoScaleMode.AUTO,
    val safeColorMode: Boolean = true,
    val autoSwitchOnLag: Boolean = true
)

@Immutable
@Serializable
data class PlayerLaunchPayload(
    val movie: MovieItem,
    val servers: List<EpisodeServer>,
    val initialServerIndex: Int = 0,
    val initialEpisodeIndex: Int = 0,
    val resumePositionMs: Long = 0L,
    val imdbId: String = ""
)
