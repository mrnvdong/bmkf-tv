package com.bmkf.tv.data.source

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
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
import java.io.File
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/**
 * Multi-layer Family-Safe Content Filter (ON by default via `AppSettings.hideAdultContent = true`).
 *
 * Blocks 18+, pornographic, JAV, Vivamax, Grade-III ("phim cấp 3"), and explicit erotic movies/channels across:
 * 1. Raw provider JSON metadata (`category`, `categories`, `genres`, `tags`, `adult`, `behaviorHints.adult`, `NC-17`/`XXX`)
 * 2. Instant offline seed (`assets/adult_slugs_seed.txt`, ~1,000 verified `phim-18` slugs & multi-word original titles)
 *    loaded synchronously at `t = 0ms` + persistent learned disk cache + periodic KKPhim/NguonC sync
 * 3. Cross-provider year-stripped base-slug & normalized multi-word title matching (catches disguised titles on VSMOV, CoBePhim, KhoPhim, ShowBox)
 * 4. Accented + unaccented Vietnamese, English, JAV DVD code, and synopsis matching (zero false positives on normal words like "Sixth", "Sussex", "Bản Tình Ca", "Hoan Lạc Tụng", "Conan Tập 18")
 * 5. Detail-screen & partner-source genre cross-verification with self-learning persistence
 */
object AdultContentFilter {

    private const val SEED_ASSET_NAME = "adult_slugs_seed.txt"
    private const val LEARNED_CACHE_FILE = "adult_slugs_learned_v2.txt"

    private val seededAdultSlugs = ConcurrentHashMap.newKeySet<String>()
    private val learnedAdultSlugs = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var learnedStorageFile: File? = null

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_SLUG_CHARS_REGEX = Regex("[^a-z0-9]+")
    private val TRAILING_YEAR_OR_QUALITY_REGEX = Regex(
        """(?:-(?:19|20)\d{2}|-hd|-fhd|-full|-vietsub|-thuyet-minh|-long-tieng)+$"""
    )

    init {
        // Auto-load bundled seed when running in JVM unit tests without an Android Context
        val jvmCandidates = listOf(
            File("src/main/assets/$SEED_ASSET_NAME"),
            File("app/src/main/assets/$SEED_ASSET_NAME")
        )
        jvmCandidates.firstOrNull(File::isFile)?.let { file ->
            runCatching {
                file.useLines { lines -> loadSeedLines(lines) }
            }
        }
    }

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
        "ecchi-18",
        "vivamax"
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

    // Major JAV studio DVD code prefixes (e.g., SSIS-891, IPZZ-120, JNKE-043, FC2-PPV-3192831, START-045)
    private val JAV_CODE_REGEX = Regex(
        """\b(?:SSIS|SSNI|SNIS|SONE|IPX|IPZZ|IDEA|MIDE|MIDV|MIDA|MIRD|ABP|ABW|ABF|STARS|START|PRED|JUL|JUQ|JUR|ADN|ATID|RBD|SHKD|FSDSS|DLDSS|CAWD|MEYD|MIAA|MIAB|PPPD|EBOD|WANZ|ROE|VENX|VEC|GVH|HMN|MIMK|DASD|DASS|HUNTA|ROYD|WAAA|SQTE|SAME|NIMA|LULU|JUFE|CEMD|NGOD|JNKE|NPJS|MUDR|SDDE|SDMU|SDNM|DVMM|ALDN|ONSG|HEYZO|CARIB|1PON|FC2[-\s]?PPV)[-\s]\d{3,7}\b""",
        RegexOption.IGNORE_CASE
    )

    // Accented Vietnamese explicit adult phrases (disambiguates "bạn tình" vs "bản tình", "dâm" vs "dặm/đầm")
    private val VI_ACCENTED_ADULT_REGEX = Regex(
        """(?iu)\b(?:phim\s*18\+?|phim\s*19\+?|phim\s+sex|phim\s+heo|phim\s+cấp\s*3|phim\s+người\s+lớn|khiêu\s+dâm|sắc\s+dục|nhục\s+dục|kích\s+dục|tình\s+dục|dục\s+vọng|dâm\s+đãng|dâm\s+nữ|dâm\s+phụ|dâm\s+loạn|dâm\s+ô|dâm\s+tặc|dâm\s+dục|dâm\s+ác|cưỡng\s+dâm|hiếp\s+dâm|cưỡng\s+hiếp|mại\s+dâm|bán\s+dâm|mua\s+dâm|loạn\s+luân|thác\s+loạn|truy\s+hoan|gợi\s+dục|gợi\s+tình|làm\s+tình|ân\s+ái|tình\s+một\s+đêm|bạn\s+tình|gái\s+gọi|gái\s+bao|gái\s+điếm|lầu\s+xanh|kỹ\s+viện|thanh\s+lâu|khỏa\s+thân|thoát\s+y|phòng\s+thể|chuyện\s+chăn\s+gối|cảnh\s+nóng|hợp\s+đồng\s+bao\s+nuôi|búp\s+bê\s+tình\s+dục|đồ\s+chơi\s+tình\s+dục|không\s+che\s+18|full\s+không\s+che|bản\s+không\s+che)\b"""
    )

    // Unaccented Vietnamese explicit adult phrases (strictly word-bounded, homonym-safe)
    private val VI_UNACCENTED_ADULT_PHRASE_REGEX = Regex(
        """\b(?:phim\s*18\+?|phim\s*19\+?|phim\s+sex|phim\s+heo|phim\s+cap\s*3|phim\s+nguoi\s+lon|khieu\s+dam|sac\s+duc|nhuc\s+duc|kich\s+duc|duc\s+vong|dam\s+dang|dam\s+nu|dam\s+phu|dam\s+loan|cuong\s+dam|hiep\s+dam|cuong\s+hiep|mai\s+dam|ban\s+dam|mua\s+dam|loan\s+luan|thac\s+loan|truy\s+hoan|goi\s+duc|lam\s+tinh|khoai\s+lac\s+xac\s+thit|duc\s+vong\s+the\s+xac|duc\s+vong\s+xac\s+thit|gai\s+goi|gai\s+bao|gai\s+diem|lau\s+xanh|ky\s+vien|khoa\s+than|vu\s+nu\s+thoat\s+y|phong\s+the|chuyen\s+chan\s+goi|hop\s+dong\s+bao\s+nuoi|bup\s+be\s+tinh\s+duc|do\s+choi\s+tinh\s+duc|kim\s+binh\s+mai|phan\s+kim\s+lien|nhuc\s+bo\s+doan|ngoc\s+nu\s+tam\s+kinh|50\s+sac\s+thai|nam\s+muoi\s+sac\s+thai|365\s+ngay\s+yeu|nang\s+lolita|khong\s+che\s+18|full\s+khong\s+che|ban\s+khong\s+che)\b""",
        RegexOption.IGNORE_CASE
    )

    // Slug-level hyphenated markers
    private val SLUG_ADULT_REGEX = Regex(
        """(?:^|-)(?:phim-18|18-plus|19-plus|phim-sex|phim-heo|phim-cap-3|phim-nguoi-lon|khieu-dam|sac-duc|nhuc-duc|kich-duc|duc-vong|dam-dang|dam-nu|dam-phu|dam-loan|cuong-dam|hiep-dam|mai-dam|loan-luan|thac-loan|truy-hoan|lau-xanh|ky-vien|gai-goi|gai-bao|khoa-than|phong-the|kim-binh-mai|phan-kim-lien|nhuc-bo-doan|ngoc-nu-tam-kinh|50-sac-thai|hop-dong-bao-nuoi|jav-hd|hentai|vivamax|erotic|uncensored|khong-che)(?:$|\b|-)""",
        RegexOption.IGNORE_CASE
    )

    // English / international explicit adult vocabulary (strict word boundaries so Sussex/Sixth/Avatar/Java never match)
    private val EN_ADULT_WORD_REGEX = Regex(
        """\b(?:porn|porno|pornography|pornographic|pornhub|xvideos|xnxx|vlxx|brazzers|vivamax|hentai|erotic|erotica|jav|javhd|nsfw|uncensored\s+jav|sex|orgy|orgies|kamasutra|kama\s+sutra|nymphomaniac|emmanuelle|caligula|fifty\s+shades|365\s+days|365\s+dni|angel\s+guts|entrails\s+of\s+a\s+virgin|a\s+serbian\s+film|sex\s+and\s+zen|brothel|prostitute|prostitution|stripper|striptease|threesome|swingers|bdsm|gravure|pinku|softcore|hardcore\s+sex|av\s+idol|nude\s+models?|a\s+night\s+in\s+nude|adult\s+movie|adult\s+film|adult\s+video|x-rated)\b""",
        RegexOption.IGNORE_CASE
    )

    // Direct explicit search queries blocked immediately when Family Mode is ON
    private val EXPLICIT_SEARCH_QUERY_REGEX = Regex(
        """^(?:18\+|19\+|sex|phim\s*sex|phim\s*18\+?|phim\s*19\+?|phim\s*heo|phim\s*cap\s*3|phim\s*nguoi\s*lon|jav|javhd|hentai|vivamax|erotic|porn|porno|xxx|xnxx|xvideos|pornhub|vlxx|khieu\s*dam|sac\s*duc|loan\s*luan|gai\s*goi|kim\s*binh\s*mai|nhuc\s*bo\s*doan)$""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Synchronously preloads bundled `adult_slugs_seed.txt` + persisted learned slugs at `Application.onCreate()`
     * (`<2ms`) so Cold-Start Home & Search have 100% protection at `t = 0ms`.
     */
    fun initialize(context: Context) {
        runCatching {
            context.assets.open(SEED_ASSET_NAME).bufferedReader().useLines { lines ->
                loadSeedLines(lines)
            }
        }
        val persisted = File(context.filesDir, LEARNED_CACHE_FILE)
        learnedStorageFile = persisted
        if (persisted.isFile) {
            runCatching {
                persisted.useLines { lines ->
                    lines.forEach { line ->
                        val clean = normalizeSlugKey(line)
                        if (clean.length >= 2) learnedAdultSlugs.add(clean)
                    }
                }
            }
        }
    }

    private fun loadSeedLines(lines: Sequence<String>) {
        lines.forEach { raw ->
            val clean = normalizeSlugKey(raw)
            if (clean.length >= 2) {
                seededAdultSlugs.add(clean)
            }
        }
    }

    fun markSlugAsAdult(rawIdOrSlug: String) {
        val clean = normalizeSlugKey(rawIdOrSlug)
        if (clean.length >= 2 && clean !in seededAdultSlugs) {
            learnedAdultSlugs.add(clean)
        }
    }

    fun clearLearnedSlugsForTest() {
        learnedAdultSlugs.clear()
    }

    fun seededSlugCount(): Int = seededAdultSlugs.size

    fun isKnownAdultSlug(rawIdOrSlug: String): Boolean {
        val clean = normalizeSlugKey(rawIdOrSlug)
        if (clean.isEmpty()) return false
        if (clean in seededAdultSlugs || clean in learnedAdultSlugs) return true

        // Strip trailing release year / quality tags (e.g. `ran-va-khuyen-luoi-2008` -> `ran-va-khuyen-luoi`)
        // Only match base slugs with >= 3 words (>= 2 hyphens) so 1-2 word titles like `ban-than-2022` never collide with `ban-than`!
        val base = TRAILING_YEAR_OR_QUALITY_REGEX.replace(clean, "")
        if (base != clean && base.count { it == '-' } >= 2) {
            if (base in seededAdultSlugs || base in learnedAdultSlugs) return true
        }
        return false
    }

    fun isKnownAdultTitle(rawTitle: String): Boolean {
        val slug = titleToSlug(rawTitle)
        if (slug.length < 10 || slug.count { it == '-' } < 2) return false
        return isKnownAdultSlug(slug)
    }

    /**
     * Pre-loads and refreshes `phim-18` slugs & multi-word titles from KKPhim & NguonC,
     * persisting any newly uploaded entries to disk for instant future cold starts.
     */
    suspend fun syncRemoteAdultSlugs(
        kkPhimBaseUrl: String,
        nguonCBaseUrl: String
    ) = coroutineScope {
        val kkBase = kkPhimBaseUrl.trim().trimEnd('/')
        val ncBase = nguonCBaseUrl.trim().trimEnd('/')
        val sem = Semaphore(6)
        val beforeCount = learnedAdultSlugs.size

        val tasks = buildList {
            if (kkBase.startsWith("http")) {
                for (page in 1..4) {
                    add(async {
                        sem.withPermit {
                            withTimeoutOrNull(4_500L) {
                                runCatching {
                                    val raw = HttpClient.getString("$kkBase/v1/api/the-loai/phim-18?page=$page&limit=64")
                                    extractSlugsFromListJson(raw)
                                }.getOrDefault(emptyList())
                            }.orEmpty()
                        }
                    })
                }
            }
            if (ncBase.contains("nguonc", ignoreCase = true)) {
                val apiRoot = if (ncBase.endsWith("/api")) ncBase else "$ncBase/api"
                for (page in 1..12) {
                    add(async {
                        sem.withPermit {
                            withTimeoutOrNull(4_500L) {
                                runCatching {
                                    val raw = HttpClient.getString("$apiRoot/films/the-loai/phim-18?page=$page")
                                    extractSlugsFromListJson(raw)
                                }.getOrDefault(emptyList())
                            }.orEmpty()
                        }
                    })
                }
            }
        }

        tasks.awaitAll().flatten().forEach(::markSlugAsAdult)

        val targetFile = learnedStorageFile
        if (targetFile != null && learnedAdultSlugs.size > beforeCount) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val snapshot = learnedAdultSlugs.sorted().joinToString("\n")
                    targetFile.writeText(snapshot)
                }
            }
        }
    }

    internal fun extractSlugsFromListJson(raw: String): List<String> {
        val root = runCatching { HttpClient.json.parseToJsonElement(raw) }.getOrNull() as? JsonObject
            ?: return emptyList()
        val items = (root["items"] as? JsonArray)
            ?: (root["data"]?.let { it as? JsonObject }?.get("items") as? JsonArray)
            ?: return emptyList()
        val extracted = ArrayList<String>(items.size * 2)
        items.forEach { elem ->
            val obj = elem as? JsonObject ?: return@forEach
            obj["slug"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }?.let(extracted::add)
            val vnTitleSlug = titleToSlug(obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty())
            if (vnTitleSlug.count { it == '-' } >= 2 && vnTitleSlug.length >= 10) {
                extracted.add(vnTitleSlug)
            }
            val origRaw = obj["origin_name"]?.jsonPrimitive?.contentOrNull
                ?: obj["original_name"]?.jsonPrimitive?.contentOrNull
                ?: ""
            val origSlug = titleToSlug(origRaw)
            if (origSlug.count { it == '-' } >= 2 && origSlug.length >= 12) {
                extracted.add(origSlug)
            }
        }
        return extracted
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

        // 3. Type / country / studio hints (e.g., type = "phim18" / "adult" / "jav")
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
            if (alt.isNotBlank() && (isAdultText(alt) || isKnownAdultTitle(alt))) return true
        }

        val slug = (obj["slug"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (slug.isNotBlank() && isKnownAdultSlug(slug)) return true

        val name = (obj["name"] as? JsonPrimitive)?.contentOrNull
            ?: (obj["title"] as? JsonPrimitive)?.contentOrNull
            ?: ""
        if (name.isNotBlank() && isKnownAdultTitle(name)) return true

        val orig = (obj["origin_name"] as? JsonPrimitive)?.contentOrNull
            ?: (obj["original_name"] as? JsonPrimitive)?.contentOrNull
            ?: ""
        if (orig.isNotBlank() && isKnownAdultTitle(orig)) return true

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
        if (VI_ACCENTED_ADULT_REGEX.containsMatchIn(trimmed)) return true
        val unaccentedWords = stripAccents(lower)
        return VI_UNACCENTED_ADULT_PHRASE_REGEX.containsMatchIn(unaccentedWords) ||
            Regex("""\b(?:erotic|erotica|hentai|vivamax|porn|porno|adult\s*18|jav|sex)\b""").containsMatchIn(unaccentedWords)
    }

    fun isExplicitAdultSearchQuery(query: String): Boolean {
        val rawTrimmed = query.trim()
        if (rawTrimmed.isEmpty()) return false
        if (VI_ACCENTED_ADULT_REGEX.containsMatchIn(rawTrimmed)) return true
        val unaccented = stripAccents(rawTrimmed.lowercase()).replace(Regex("\\s+"), " ")
        return EXPLICIT_SEARCH_QUERY_REGEX.matches(unaccented) ||
            JAV_CODE_REGEX.containsMatchIn(unaccented) ||
            isAdultText(rawTrimmed)
    }

    fun isAdultMovie(item: MovieItem): Boolean {
        if (item.source == SourceId.SPORT_TV) return false
        if (item.isAdult) {
            markSlugAsAdult(item.id)
            return true
        }
        if (isKnownAdultSlug(item.id) ||
            isKnownAdultTitle(item.title) ||
            isKnownAdultTitle(item.originTitle)
        ) {
            return true
        }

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
        if (VI_ACCENTED_ADULT_REGEX.containsMatchIn(text)) return true
        val unaccented = stripAccents(text.lowercase())
        return VI_UNACCENTED_ADULT_PHRASE_REGEX.containsMatchIn(unaccented)
    }

    internal fun titleToSlug(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return stripAccents(trimmed.lowercase())
            .replace(NON_SLUG_CHARS_REGEX, "-")
            .trim('-', '_')
    }

    private fun normalizeSlugKey(rawId: String): String {
        val tail = rawId.trim()
            .lowercase()
            .substringAfterLast(':')
            .substringAfterLast('/')
            .trim()
            .trim('-', '_')
        // Ignore IMDB IDs (`tt1234567`) or purely numeric IDs as slug keys so ShowBox IDs never pollute slug table
        if (tail.startsWith("tt") && tail.drop(2).all(Char::isDigit)) return ""
        if (tail.length > 2 && tail.all(Char::isDigit)) return ""
        return tail
    }

    private fun stripAccents(input: String): String {
        return Normalizer.normalize(input, Normalizer.Form.NFD)
            .replace(DIACRITICS_REGEX, "")
            .replace('đ', 'd')
            .replace('Đ', 'D')
    }
}
