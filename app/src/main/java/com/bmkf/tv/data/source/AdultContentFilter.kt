package com.bmkf.tv.data.source

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.bmkf.tv.data.model.GenreItem
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.MovieDetail
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.network.HttpClient
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/**
 * Multi-layer Family-Safe Content Filter (ON by default via `AppSettings.hideAdultContent = true`).
 *
 * Blocks 18+, pornographic, JAV, Grade-III ("phim cấp 3"), and explicit erotic movies/channels across:
 * 1. Raw provider JSON metadata (`category`, `categories`, `genres`, `tags`, `adult`, `behaviorHints.adult`, `NC-17`/`XXX`)
 * 2. Live cross-source `phim-18` slug blocklist synced from KKPhim & NguonC (catches disguised titles whose list JSON omits genres)
 * 3. Strict word-boundary title, slug, JAV studio DVD code, and synopsis matching (zero false positives on normal words like "Sixth", "Sussex", "Avatar", "1917", "2018")
 * 4. Detail-screen genre verification & self-learning slug blocklist
 */
object AdultContentFilter {

    private val knownAdultSlugs = ConcurrentHashMap.newKeySet<String>()

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")

    private val EXACT_ADULT_GENRE_SLUGS = setOf(
        "phim-18",
        "phim-18+",
        "phim18",
        "phim18+",
        "18+",
        "18-plus",
        "18plus",
        "19+",
        "19-plus",
        "nguoi-lon",
        "phim-nguoi-lon",
        "cap-3",
        "phim-cap-3",
        "adult",
        "adults",
        "erotic",
        "erotica",
        "hentai",
        "jav",
        "jav-hd",
        "av",
        "porn",
        "porno",
        "sex",
        "phim-sex",
        "xxx",
        "nsfw",
        "khieu-dam",
        "sac-duc",
        "ecchi-18"
    )

    private val EXPLICIT_CERTIFICATIONS = setOf(
        "nc-17",
        "nc17",
        "xxx",
        "x-rated",
        "r18",
        "r-18",
        "r18+",
        "18+",
        "19+",
        "adults only",
        "ao"
    )

    // Explicit age markers like [18+], (18+), 18+, 19+, R18, NC-17, XXX
    private val AGE_TAG_REGEX = Regex(
        """(?:^|[\[\(\s\-_/|•·:])(?:18\+|19\+|r-?18\+?|nc-?17|xxx)(?:$|[\]\)\s\-_/|•·.,!?:])""",
        RegexOption.IGNORE_CASE
    )

    // Major JAV studio DVD code prefixes (e.g., SSIS-891, IPZZ-120, FC2-PPV-3192831, START-045)
    private val JAV_CODE_REGEX = Regex(
        """\b(?:SSIS|SSNI|SONE|IPX|IPZZ|IDEA|MIDE|MIDV|MIDA|ABP|ABW|ABF|STARS|START|PRED|JUL|JUQ|JUR|ADN|ATID|RBD|SHKD|FSDSS|DLDSS|CAWD|MEYD|MIAA|MIAB|PPPD|EBOD|WANZ|ROE|VENX|VEC|GVH|HMN|MIMK|DASD|HUNTA|ROYD|WAAA|SQTE|SAME|NIMA|LULU|JUFE|CEMD|NGOD|FC2[-\s]?PPV)[-\s]\d{3,7}\b""",
        RegexOption.IGNORE_CASE
    )

    // Vietnamese accented & unaccented explicit adult phrases (strictly word-bounded)
    private val VI_UNACCENTED_ADULT_PHRASE_REGEX = Regex(
        """\b(?:phim\s*18\+?|phim\s+sex|phim\s+heo|phim\s+cap\s*3|phim\s+nguoi\s+lon|khieu\s+dam|sac\s+duc|nhuc\s+duc|kich\s+duc|dam\s+dang|dam\s+nu|dam\s+phu|cuong\s+dam|loan\s+luan|thac\s+loan|goi\s+duc|lam\s+tinh|khoai\s+lac\s+xac\s+thit|duc\s+vong\s+the\s+xac|khong\s+che\s+18|full\s+khong\s+che)\b""",
        RegexOption.IGNORE_CASE
    )

    // Slug-level hyphenated markers
    private val SLUG_ADULT_REGEX = Regex(
        """(?:^|-)(?:phim-18|18-plus|phim-sex|phim-cap-3|phim-nguoi-lon|khieu-dam|sac-duc|nhuc-duc|kich-duc|dam-dang|dam-nu|dam-phu|cuong-dam|loan-luan|jav-hd|hentai|uncensored|khong-che)(?:$|\b|-)""",
        RegexOption.IGNORE_CASE
    )

    // English / international explicit adult vocabulary (strict word boundaries so Sussex/Sixth/Avatar/Java never match)
    private val EN_ADULT_WORD_REGEX = Regex(
        """\b(?:porn|porno|pornography|pornographic|hentai|erotica|erotic\s+(?:film|movie|thriller|massage|tale|desire|affair)|jav|javhd|nsfw|uncensored\s+jav|hardcore\s+sex|softcore\s+sex|sex\s+tape|sex\s+film|sex\s+movie|adult\s+movie|adult\s+film|adult\s+video|av\s+idol|nude\s+models?)\b""",
        RegexOption.IGNORE_CASE
    )

    // Direct explicit search queries blocked immediately when Family Mode is ON
    private val EXPLICIT_SEARCH_QUERY_REGEX = Regex(
        """^(?:18\+|19\+|sex|phim\s*sex|phim\s*18\+?|phim\s*heo|phim\s*cap\s*3|phim\s*nguoi\s*lon|jav|javhd|hentai|porn|porno|xxx|xnxx|xvideos|pornhub|vlxx|khieu\s*dam|sac\s*duc)$""",
        RegexOption.IGNORE_CASE
    )

    fun markSlugAsAdult(rawIdOrSlug: String) {
        val clean = normalizeSlugKey(rawIdOrSlug)
        if (clean.length >= 3) {
            knownAdultSlugs.add(clean)
        }
    }

    fun clearLearnedSlugsForTest() {
        knownAdultSlugs.clear()
    }

    fun isKnownAdultSlug(rawIdOrSlug: String): Boolean {
        val clean = normalizeSlugKey(rawIdOrSlug)
        return clean.isNotEmpty() && clean in knownAdultSlugs
    }

    /**
     * Asynchronously pre-loads recent `phim-18` slugs from KKPhim & NguonC so disguised titles
     * on providers whose list endpoints omit `category` (e.g. NguonC / VSMOV newest) are caught immediately.
     */
    suspend fun syncRemoteAdultSlugs(
        kkPhimBaseUrl: String,
        nguonCBaseUrl: String
    ) = coroutineScope {
        val kkBase = kkPhimBaseUrl.trim().trimEnd('/')
        val ncBase = nguonCBaseUrl.trim().trimEnd('/')

        val tasks = buildList {
            if (kkBase.startsWith("http")) {
                for (page in 1..2) {
                    add(async {
                        withTimeoutOrNull(4_500L) {
                            runCatching {
                                val raw = HttpClient.getString("$kkBase/v1/api/the-loai/phim-18?page=$page&limit=64")
                                extractSlugsFromListJson(raw)
                            }.getOrDefault(emptyList())
                        }.orEmpty()
                    })
                }
            }
            if (ncBase.contains("nguonc", ignoreCase = true)) {
                val apiRoot = if (ncBase.endsWith("/api")) ncBase else "$ncBase/api"
                for (page in 1..3) {
                    add(async {
                        withTimeoutOrNull(4_500L) {
                            runCatching {
                                val raw = HttpClient.getString("$apiRoot/films/the-loai/phim-18?page=$page")
                                extractSlugsFromListJson(raw)
                            }.getOrDefault(emptyList())
                        }.orEmpty()
                    })
                }
            }
        }

        tasks.awaitAll().flatten().forEach(::markSlugAsAdult)
    }

    internal fun extractSlugsFromListJson(raw: String): List<String> {
        val root = runCatching { HttpClient.json.parseToJsonElement(raw) }.getOrNull() as? JsonObject
            ?: return emptyList()
        val items = (root["items"] as? JsonArray)
            ?: (root["data"]?.let { it as? JsonObject }?.get("items") as? JsonArray)
            ?: return emptyList()
        return items.mapNotNull { elem ->
            (elem as? JsonObject)?.get("slug")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        }
    }

    /**
     * Inspects raw provider JSON item (KKPhim, VSMOV, CoBePhim, NguonC, KhoPhim, ShowBox/Cinemeta)
     * before category/adult fields get discarded during `MovieItem` construction.
     */
    fun detectFromJson(obj: JsonObject): Boolean {
        // 1. Explicit boolean flags
        for (flagKey in listOf("adult", "is_adult", "isAdult", "is_18", "nsfw")) {
            if ((obj[flagKey] as? JsonPrimitive)?.booleanOrNull == true) return true
        }
        val hints = obj["behaviorHints"] as? JsonObject
        if ((hints?.get("adult") as? JsonPrimitive)?.booleanOrNull == true) return true

        // 2. Explicit age rating / certification fields
        for (rateKey in listOf("age_rating", "content_rating", "certification", "rated", "ageRating")) {
            val rateVal = (obj[rateKey] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase().orEmpty()
            if (rateVal.isNotEmpty() && (rateVal in EXPLICIT_CERTIFICATIONS || AGE_TAG_REGEX.containsMatchIn(rateVal))) {
                return true
            }
        }

        // 3. Type field (e.g., type = "phim18" / "adult" / "jav")
        val rawType = (obj["type"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (rawType.isNotEmpty() && isAdultGenreToken(rawType)) return true

        // 4. Category / Genre / Tag arrays or objects
        for (catKey in listOf("category", "categories", "genres", "genre", "tags")) {
            val catElem = obj[catKey] ?: continue
            if (containsAdultCategoryElement(catElem)) return true
        }

        // 5. Alternative names array (KKPhim v1)
        (obj["alternative_names"] as? JsonArray)?.forEach { elem ->
            val alt = (elem as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (alt.isNotBlank() && isAdultText(alt)) return true
        }

        val slug = (obj["slug"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (slug.isNotBlank() && isKnownAdultSlug(slug)) return true

        return false
    }

    private fun containsAdultCategoryElement(elem: JsonElement): Boolean {
        return when (elem) {
            is JsonPrimitive -> {
                val txt = elem.contentOrNull.orEmpty()
                txt.isNotBlank() && isAdultGenreToken(txt)
            }
            is JsonArray -> elem.any(::containsAdultCategoryElement)
            is JsonObject -> {
                val slug = (elem["slug"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val name = (elem["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                if (slug.isNotBlank() && isAdultGenreToken(slug)) return true
                if (name.isNotBlank() && isAdultGenreToken(name)) return true
                // NguonC detail stores nested {"1": {"group": {...}, "list": [{"name": "Phim 18+"}]}}
                elem.values.any { child ->
                    (child is JsonArray || child is JsonObject) && containsAdultCategoryElement(child)
                }
            }
        }
    }

    fun isAdultGenre(genre: GenreItem): Boolean {
        return isAdultGenreToken(genre.slug) || isAdultGenreToken(genre.name)
    }

    fun isAdultGenreToken(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase()
        if (lower in EXACT_ADULT_GENRE_SLUGS) return true
        val normSlug = stripAccents(lower).replace(Regex("[^a-z0-9+]+"), "-").trim('-')
        if (normSlug in EXACT_ADULT_GENRE_SLUGS) return true
        if (AGE_TAG_REGEX.containsMatchIn(lower)) return true
        val unaccentedWords = stripAccents(lower)
        return VI_UNACCENTED_ADULT_PHRASE_REGEX.containsMatchIn(unaccentedWords) ||
            Regex("""\b(?:erotic|erotica|hentai|porn|porno|adult\s*18|jav|sex)\b""").containsMatchIn(unaccentedWords)
    }

    fun isExplicitAdultSearchQuery(query: String): Boolean {
        val unaccented = stripAccents(query.trim().lowercase()).replace(Regex("\\s+"), " ")
        if (unaccented.isEmpty()) return false
        return EXPLICIT_SEARCH_QUERY_REGEX.matches(unaccented) ||
            JAV_CODE_REGEX.matches(unaccented)
    }

    fun isAdultMovie(item: MovieItem): Boolean {
        if (item.source == SourceId.SPORT_TV) return false
        if (item.isAdult) {
            markSlugAsAdult(item.id)
            return true
        }
        if (isKnownAdultSlug(item.id)) return true

        val slugClean = normalizeSlugKey(item.id)
        if (SLUG_ADULT_REGEX.containsMatchIn(slugClean) || JAV_CODE_REGEX.containsMatchIn(slugClean)) {
            markSlugAsAdult(item.id)
            return true
        }

        if (isAdultText(item.title) ||
            isAdultText(item.originTitle) ||
            isAdultText(item.quality) ||
            isAdultText(item.lang) ||
            isAdultText(item.episodeCurrent) ||
            isAdultText(item.description)
        ) {
            markSlugAsAdult(item.id)
            return true
        }

        return false
    }

    fun isAdultDetail(detail: MovieDetail): Boolean {
        if (isAdultMovie(detail.item)) return true
        if (detail.genres.any(::isAdultGenreToken)) {
            markSlugAsAdult(detail.item.id)
            return true
        }
        if (isAdultText(detail.description) || isAdultText(detail.status)) {
            markSlugAsAdult(detail.item.id)
            return true
        }
        return false
    }

    fun isAdultLiveChannel(channel: LiveChannel): Boolean {
        return isAdultGenreToken(channel.groupTitle) ||
            isAdultGenreToken(channel.curatedGroup) ||
            isAdultText(channel.name)
    }

    fun isAdultText(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return false
        if (AGE_TAG_REGEX.containsMatchIn(text)) return true
        if (JAV_CODE_REGEX.containsMatchIn(text)) return true
        if (EN_ADULT_WORD_REGEX.containsMatchIn(text)) return true
        val unaccented = stripAccents(text.lowercase())
        return VI_UNACCENTED_ADULT_PHRASE_REGEX.containsMatchIn(unaccented)
    }

    private fun normalizeSlugKey(rawId: String): String {
        return rawId.trim()
            .lowercase()
            .substringAfterLast(':')
            .substringAfterLast('/')
            .trim()
    }

    private fun stripAccents(input: String): String {
        return Normalizer.normalize(input, Normalizer.Form.NFD)
            .replace(DIACRITICS_REGEX, "")
            .replace('đ', 'd')
            .replace('Đ', 'D')
    }
}
