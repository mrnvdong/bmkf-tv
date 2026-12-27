package com.bmkf.tv.data.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import com.bmkf.tv.BuildConfig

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
        description = "API phim.nguonc.com — 33.800+ phim Bộ/Lẻ HD & Tự ghép HLS"
    ),
    SHOWBOX(
        displayName = "ShowBox",
        shortLabel = "SB",
        accentHex = 0xFFA855F7,
        description = "Đa nguồn Quốc tế 4K/1080p (NoTorrent · MovieBox · 4KHDHub · ShowBox) + Phụ đề Việt"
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
        description = "Gộp 6 Đài BLV & SportXZ Quốc tế HD + 40+ Kênh Thể thao 24/7 & Highlights"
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
    val description: String = "",
    val isAdult: Boolean = false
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
    fun findMatchingIndexIn(targetEpisodes: List<EpisodeItem>): Int {
        if (targetEpisodes.isEmpty()) return -1
        targetEpisodes.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { return it }
        if (targetEpisodes.size == 1 &&
            (isFullMovieEpisodeLabel(name) || episodeNumber <= 1) &&
            (isFullMovieEpisodeLabel(targetEpisodes[0].name) || targetEpisodes[0].episodeNumber <= 1)
        ) {
            return 0
        }
        if (slug.isNotBlank() && !slug.startsWith("showbox_")) {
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
    val isDash: Boolean = false,
    val isWebViewFallback: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    val clearKey: ClearKeySpec? = null,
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
        lower.contains("multi-server") ||
        lower.contains("quốc tế") ||
        lower.contains("chính thức") ||
        lower.contains("bản đẹp") ||
        lower == "1" ||
        lower == "01" ||
        lower == "hd" ||
        lower == "fhd" ||
        lower == "4k" ||
        lower == "1080p" ||
        lower == "720p" ||
        lower == "vietsub" ||
        lower == "thuyết minh" ||
        lower == "lồng tiếng"
}

@Immutable
@Serializable
enum class VideoUpscaleMode(
    val label: String,
    val shortBadge: String,
    val pillLabel: String,
    val subtitle: String
) {
    OFF("Gốc (Tắt)", "", "AI: Tắt", "Giữ nguyên độ phân giải gốc từ máy chủ (0% tải GPU)"),
    FHD_1080P("Nâng 1080p FHD", "AI 1080p", "AI 1080p", "Khử mờ & tái tạo chi tiết sắc nét 480p/720p → 1080p"),
    QHD_2K("Siêu nét 2K (CAS)", "AI 2K", "AI 2K", "Nâng chi tiết 720p/1080p → 2K bằng thuật toán FidelityFX CAS"),
    SPORT_2K("2K + Thể thao", "2K SPORT", "2K Thể thao", "Rõ nét mặt cỏ, số áo & bảng tỉ số 60fps — chống viền sáng"),
    CINEMA_2K("2K + Rạp chiếu", "2K HDR+", "2K Rạp", "Siêu nét 2K kết hợp tăng tương phản sâu & màu điện ảnh");

    fun next(): VideoUpscaleMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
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

@Immutable
@Serializable
enum class DialogueBoostMode(
    val label: String,
    val shortBadge: String,
    val pillLabel: String,
    val targetGainMb: Int
) {
    OFF("Chuẩn gốc (0 dB)", "", "Thoại: Gốc", 0),
    CLEAR_VOICE("Rõ lời thoại (+6 dB)", "VOICE+", "Rõ thoại +6dB", 600),
    NIGHT_CINEMA("Đêm khuya (+10 dB)", "ĐÊM +10dB", "Đêm +10dB", 1000);

    fun next(): DialogueBoostMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

@Immutable
@Serializable
enum class AiDubbingMode(
    val label: String,
    val shortBadge: String,
    val relayVoice: String
) {
    OFF("Tắt thuyết minh", "", ""),
    MALE("Nam trầm (Thuyết minh)", "TM NAM", "male"),
    FEMALE("Nữ truyền cảm", "TM NỮ", "female"),
    DUAL_AUTO("2 giọng tự phân vai Nam·Nữ", "TM 2 GIỌNG", "auto");

    fun next(): AiDubbingMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

@Immutable
@Serializable
enum class AiDubbingDuckLevel(
    val label: String,
    val duckVolume: Float
) {
    LOW("Rất nhỏ (15%)", 0.15f),
    CINEMA("Chuẩn rạp (25%)", 0.25f),
    BALANCED("Vừa nghe (40%)", 0.40f);

    fun next(): AiDubbingDuckLevel {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

const val DEFAULT_DUB_RELAY_URL = "http://192.168.1.33:8791"

@Immutable
@Serializable
enum class HomeGoldPreference(val label: String) {
    SJC("Vàng miếng SJC"),
    RING_9999("Vàng nhẫn 9999");

    fun next(): HomeGoldPreference {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

@Immutable
@Serializable
enum class HomeFuelPreference(val label: String) {
    RON95("Xăng RON 95"),
    E5_RON92("Xăng E5 RON 92"),
    DIESEL("Dầu Diesel");

    fun next(): HomeFuelPreference {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

@Immutable
@Serializable
data class SportReminderEntry(
    val matchKey: String,
    val matchId: String,
    val title: String,
    val league: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val kickoffText: String = "",
    val kickoffEpochMs: Long = 0L,
    val notified: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
@Serializable
data class RemoteCastCommand(
    val type: String, // "movie" | "channel" | "sport" | "url"
    val source: String = "",
    val id: String = "",
    val title: String = "",
    val url: String = "",
    val posterUrl: String = ""
)

const val DEFAULT_VMTTV_URL =
    "https://raw.githubusercontent.com/vuminhthanh12/vuminhthanh12/refs/heads/main/vmttv"

const val DEFAULT_EPG_URL = "https://lichphatsong.io.vn/epg.xml"

val DEFAULT_SHOWBOX_MANIFEST_URL: String = BuildConfig.DEFAULT_SHOWBOX_MANIFEST_URL

const val DEFAULT_SPORT_TV_URL =
    "https://nuviosports.xyz/eyJ0aW1lem9uZSI6IkFzaWEvU2FpZ29uIiwic3BvcnRzIjoiZm9vdGJhbGwsbW1hIn0/collections.json"

val DEFAULT_HIGHFLY_SPORT_URL: String = BuildConfig.DEFAULT_HIGHFLY_SPORT_URL

const val DEFAULT_XOILAC_URL = "https://xoilaczdd.tv"
const val DEFAULT_GAVANG_URL = "https://gavango.com/"
const val DEFAULT_XOICHE_URL = "https://xoiche.live/"
const val DEFAULT_COLATV_URL = "https://colatvwsk.cc/"
const val DEFAULT_COLATV_API_URL = "https://api.cltvlv.com"
const val DEFAULT_SUTBONG_URL = "https://sutbongtv.tv"
const val DEFAULT_SUTBONG_API_URL = "https://biz.vnres.co/api/live/livingRoom"
const val DEFAULT_SPORTXZ_URL = "https://sportxz.fun"
const val DEFAULT_COBE_WEB_URL = "https://cobephim.rest"
const val DEFAULT_NGUONC_API_URL = "https://phim.nguonc.com/api"
const val DEFAULT_KHOPHIM_API_BASE = "https://kp.streamhub.solutions/publisher"
const val DEFAULT_KHOPHIM_WEB_BASE = "https://khophim.top"
val DEFAULT_KHOPHIM_API_KEY: String = BuildConfig.DEFAULT_KHOPHIM_API_KEY

@Immutable
@Serializable
data class AppSettings(
    val schemaVersion: Int = 13,
    val enabledSources: Set<SourceId> = setOf(
        SourceId.KKPHIM,
        SourceId.VSMOV,
        SourceId.COBEPHIM,
        SourceId.K20,
        SourceId.SHOWBOX,
        SourceId.KHOPHIM,
        SourceId.SPORT_TV
    ),
    val vmttvUrl: String = DEFAULT_VMTTV_URL,
    val epgUrl: String = DEFAULT_EPG_URL,
    val showAllVmttvChannels: Boolean = false,
    val autoStartLiveTv: Boolean = false,
    val lanVoiceBridgeEnabled: Boolean = true,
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
    val colaTvApiUrl: String = DEFAULT_COLATV_API_URL,
    val sutBongUrl: String = DEFAULT_SUTBONG_URL,
    val sutBongApiUrl: String = DEFAULT_SUTBONG_API_URL,
    val sportXzUrl: String = DEFAULT_SPORTXZ_URL,
    val autoSyncSourceDomains: Boolean = true,
    val lastSourceSyncEpochMs: Long = 0L,
    val lastAutoSyncedUrls: Map<String, String> = emptyMap(),
    val autoPlayNext: Boolean = true,
    val subtitleEnabled: Boolean = true,
    val subtitleTextScale: Float = 1.0f,
    val defaultScaleMode: VideoScaleMode = VideoScaleMode.AUTO,
    val defaultUpscaleMode: VideoUpscaleMode = VideoUpscaleMode.FHD_1080P,
    val safeColorMode: Boolean = true,
    val autoSwitchOnLag: Boolean = true,
    val hideAdultContent: Boolean = true,
    val parentalPinHash: String = "",
    val autoUpdateApp: Boolean = true,
    val skippedUpdateVersionCode: Int = 0,
    val aiAutoTranslateSubtitles: Boolean = true,
    val defaultDialogueBoostMode: DialogueBoostMode = DialogueBoostMode.OFF,
    val defaultAiDubbingMode: AiDubbingMode = AiDubbingMode.OFF,
    val aiDubbingDuckLevel: AiDubbingDuckLevel = AiDubbingDuckLevel.CINEMA,
    val dubRelayUrl: String = DEFAULT_DUB_RELAY_URL,
    val watchSyncCode: String = "",
    val lastWatchSyncEpochMs: Long = 0L,
    val showFamilyGlanceBar: Boolean = true,
    val preferredGoldHomeType: HomeGoldPreference = HomeGoldPreference.SJC,
    val preferredFuelHomeType: HomeFuelPreference = HomeFuelPreference.RON95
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
