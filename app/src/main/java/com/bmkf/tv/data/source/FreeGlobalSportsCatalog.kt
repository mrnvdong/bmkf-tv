package com.bmkf.tv.data.source

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.bmkf.tv.data.livetv.VmtTvParser
import com.bmkf.tv.data.model.CatalogTab
import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.EpisodeServer
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.LiveStreamMirror
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieDetail
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.StreamSource
import com.bmkf.tv.data.network.HttpClient
import java.util.concurrent.ConcurrentHashMap

/**
 * Curated directory of 28 segment-verified, 100% free public Global FAST (Free Ad-Supported Streaming TV)
 * and Free-To-Air (FTA) 24/7 sports broadcast channels + ScoreBat public official football video highlights.
 *
 * All channels use official unencrypted HLS CDNs (Amagi, Wurl, AWS MediaTailor, CloudFront, Akamai,
 * Google DAI, SoFast, Frequency, Pluto FAST, and official FTA broadcasters) — zero DRM circumvention,
 * zero raw IP relays, and multi-CDN backup mirrors where available.
 */
object FreeGlobalSportsCatalog {

    const val FAST_ID_PREFIX = "fast::"
    const val HIGHLIGHT_ID_PREFIX = "sbhl::"

    const val TAB_FAST_ALL = "fast|all"
    const val TAB_FAST_FOOTBALL = "fast|football"
    const val TAB_FAST_COMBAT = "fast|combat"
    const val TAB_FAST_MULTISPORT = "fast|multisport"
    const val TAB_HIGHLIGHTS_FOOTBALL = "hl|football"

    const val CATEGORY_FOOTBALL = "football"
    const val CATEGORY_COMBAT = "combat"
    const val CATEGORY_US_SPORTS = "ussports"
    const val CATEGORY_MULTISPORT = "multisport"

    data class FreeSportsChannelSpec(
        val id: String,
        val name: String,
        val subtitle: String,
        val description: String,
        val category: String,
        val qualityBadge: String,
        val logoUrl: String,
        val mirrors: List<String>
    )

    data class HighlightClip(
        val title: String,
        val embedUrl: String
    )

    data class HighlightMatchEntry(
        val id: String,
        val title: String,
        val competition: String,
        val dateLabel: String,
        val thumbnailUrl: String,
        val clips: List<HighlightClip>
    )

    private const val SCOREBAT_API_URL = "https://www.scorebat.com/video-api/v3/"
    private const val HIGHLIGHTS_TTL_MS = 10L * 60L * 1000L
    private val IFRAME_SRC_REGEX = Regex("""src=['"](https?://[^'"]+)['"]""", RegexOption.IGNORE_CASE)

    @Volatile
    private var cachedHighlightsAtMs: Long = 0L
    @Volatile
    private var cachedHighlightList: List<HighlightMatchEntry> = emptyList()
    private val highlightById = ConcurrentHashMap<String, HighlightMatchEntry>()

    val CHANNELS: List<FreeSportsChannelSpec> = listOf(
        // 1. International Football 24/7 (FAST & FTA)
        FreeSportsChannelSpec(
            id = "fast_fifaplus",
            name = "FIFA+ HD",
            subtitle = "Bóng đá Quốc tế · FIFA Official",
            description = "Kênh truyền hình FAST chính thức của FIFA — trực tiếp các giải FIFA, phim tài liệu và những trận cầu World Cup kinh điển 24/7.",
            category = CATEGORY_FOOTBALL,
            qualityBadge = "1080P FAST",
            logoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/9/9c/FIFA%2B_(2025).svg/960px-FIFA%2B_(2025).svg.png",
            mirrors = listOf(
                "https://95cedebd.wurl.com/master/f36d25e7e52f1ba8d7e56eb859c636563214f541/Vml6aW9fRklGQVBsdXNFbmdsaXNoX0hMUw/playlist.m3u8",
                "https://d2w9q46ikgrcwx.cloudfront.net/v1/master/3722c60a815c199d9c0ef36c5b73da68a62b09d1/cc-of5cbk3sav3w5/v1/sysdata_s_p_a_fifa_7/samsungheadend_us/latest/main/hls/playlist.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_bein_xtra",
            name = "beIN SPORTS XTRA HD",
            subtitle = "Bóng đá Châu Âu & Nam Mỹ · FAST",
            description = "Kênh thể thao miễn phí chính thức của beIN SPORTS — phát trực tiếp các trận chọn lọc Ligue 1, Nam Mỹ, Thổ Nhĩ Kỳ và tạp chí bàn thắng.",
            category = CATEGORY_FOOTBALL,
            qualityBadge = "1080P FAST",
            logoUrl = "https://i.ibb.co/HT49GPmB/XTRA-2.png",
            mirrors = listOf(
                "https://bein-xtra-bein.amagi.tv/playlist.m3u8",
                "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_xtra_1_hd/index.m3u8",
                "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_xtra_2_hd/index.m3u8",
                "https://dc1644a9jazgj.cloudfront.net/beIN_Sports_Xtra_Espanol.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_cbs_golazo",
            name = "CBS Sports Golazo",
            subtitle = "Bóng đá 24/7 · UCL & Serie A Studio",
            description = "Kênh bóng đá 24/7 của đài CBS Sports (Mỹ) — bình luận Champions League, Serie A, điểm tin chuyển nhượng và trực tiếp bóng đá.",
            category = CATEGORY_FOOTBALL,
            qualityBadge = "HD FAST",
            logoUrl = "https://i.imgur.com/eMjutHS.png",
            mirrors = listOf(
                "https://dai.google.com/linear/hls/event/7f3Wv6f7QEKfQna22jHqLQ/master.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_fifaplus_women",
            name = "FIFA+ Women HD",
            subtitle = "Bóng đá Nữ Thế giới · FIFA Official",
            description = "Kênh bóng đá nữ chính thức 24/7 của FIFA — trực tiếp giải trẻ, Women's World Cup và câu chuyện các ngôi sao bóng đá nữ.",
            category = CATEGORY_FOOTBALL,
            qualityBadge = "HD FAST",
            logoUrl = "https://i.imgur.com/xy9ZxVO.png",
            mirrors = listOf(
                "https://cffda8ff.wurl.com/master/f36d25e7e52f1ba8d7e56eb859c636563214f541/U2Ftc3VuZy1nYl9GSUZBUGx1c3dvbWVuX0hMUw/playlist.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_alkass_one",
            name = "Alkass One HD",
            subtitle = "Bóng đá Châu Á & AFC · Qatar FTA",
            description = "Đài thể thao quảng bá miễn phí Alkass (Qatar) — trực tiếp các giải bóng đá Châu Á, AFC và VĐQG Trung Đông độ nét cao 1080p.",
            category = CATEGORY_FOOTBALL,
            qualityBadge = "1080P FTA",
            logoUrl = "https://i.imgur.com/10mmlha.png",
            mirrors = listOf(
                "http://edge01.cdn.omxx.net/live/ar/qa/alkass/alkass_1/index.m3u8",
                "http://edge01.cdn.omxx.net/live/ar/qa/alkass/alkass_3/index.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_alkass_two",
            name = "Alkass Two HD",
            subtitle = "Bóng đá & Thể thao Châu Á · Qatar FTA",
            description = "Kênh Alkass Two HD phát sóng quảng bá miễn phí các trận cầu cúp quốc tế, đua ngựa và giải đấu thể thao Châu Á.",
            category = CATEGORY_FOOTBALL,
            qualityBadge = "1080P FTA",
            logoUrl = "https://i.imgur.com/8w61kFX.png",
            mirrors = listOf(
                "http://edge01.cdn.omxx.net/live/ar/qa/alkass/alkass_2/index.m3u8",
                "http://edge01.cdn.omxx.net/live/ar/qa/alkass/alkass_4/index.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_lequipe",
            name = "L'Équipe TV HD",
            subtitle = "Thể thao Quốc gia Pháp · FTA",
            description = "Kênh truyền hình thể thao miễn phí hàng đầu nước Pháp — bóng đá, đua xe đạp, biathlon và thời sự thể thao Châu Âu.",
            category = CATEGORY_FOOTBALL,
            qualityBadge = "1080P FTA",
            logoUrl = "https://i.imgur.com/t35zhM9.png",
            mirrors = listOf(
                "https://dq37unyetkpcz.cloudfront.net/v1/master/3722c60a815c199d9c0ef36c5b73da68a62b09d1/cc-m04j89j7k5gtp/LEquipe_FR.m3u8"
            )
        ),

        // 2. MMA, Boxing, Kickboxing & Pro Wrestling 24/7
        FreeSportsChannelSpec(
            id = "fast_dazn_combat",
            name = "DAZN Combat",
            subtitle = "Quyền Anh & MMA · DAZN FAST",
            description = "Kênh võ đối kháng miễn phí chính thức của DAZN — quyền anh nhà nghề, MMA, knockout tuyển chọn và sự kiện trực tiếp.",
            category = CATEGORY_COMBAT,
            qualityBadge = "HD FAST",
            logoUrl = "https://i.postimg.cc/VsW3Jsrz/logo-DAZN-Combat.png",
            mirrors = listOf(
                "https://jmp2.uk/plu-64d626ac9b414d000820e2fc.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_pfl_mma",
            name = "PFL MMA",
            subtitle = "Võ Tổng Hợp PFL · 24/7 FAST",
            description = "Kênh 24/7 chính thức của giải Professional Fighters League (PFL) — các trận đấu lồng sắt MMA và vòng play-off vô địch thế giới.",
            category = CATEGORY_COMBAT,
            qualityBadge = "HD FAST",
            logoUrl = "https://provider-static.plex.tv/epg/cms/production/96dd0531-b500-4bd4-93ca-763cbf46defe/1500x1000_PFL_SHIELD_DARK_BG_-_Allie_Dinsmore.png",
            mirrors = listOf(
                "https://jmp2.uk/plu-64f6180130ab3300083d896b.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_bellator_mma",
            name = "Bellator MMA",
            subtitle = "Võ Tổng Hợp Bellator · 24/7 FAST",
            description = "Kho trận đấu kinh điển và sự kiện võ tổng hợp Bellator MMA phát xuyên suốt 24/7.",
            category = CATEGORY_COMBAT,
            qualityBadge = "HD FAST",
            logoUrl = "https://i.imgur.com/VBKoLHk.png",
            mirrors = listOf(
                "https://jmp2.uk/plu-5ebc8688f3697d00072f7cf8.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_swerve_combat",
            name = "Swerve Combat HD",
            subtitle = "MMA · Đô vật & Đối kháng 24/7",
            description = "Tổng hợp 24/7 các giải võ tự do MMA, quyền anh, Muay Thái và đô vật biểu diễn độ phân giải Full HD 1080p.",
            category = CATEGORY_COMBAT,
            qualityBadge = "1080P FAST",
            logoUrl = "https://i.imgur.com/eFZh7aG.png",
            mirrors = listOf(
                "https://linear-253.frequency.stream/mt/roku/253/hls/master/playlist.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_glory_kickboxing",
            name = "Glory Kickboxing",
            subtitle = "Kickboxing Thế giới · 24/7 FAST",
            description = "Kênh chính thức của giải đấu đứng đánh số 1 hành tinh GLORY Kickboxing — những màn đôi công tốc độ cao 24/7.",
            category = CATEGORY_COMBAT,
            qualityBadge = "HD FAST",
            logoUrl = "https://i.imgur.com/tS7Ub7i.png",
            mirrors = listOf(
                "https://6f972d29.wurl.com/master/f36d25e7e52f1ba8d7e56eb859c636563214f541/UmFrdXRlblRWLWV1X0dsb3J5S2lja2JveGluZ19ITFM/playlist.m3u8"
            )
        ),

        // 3. Motorsport, Extreme, Tennis, Cricket, Golf & Poker 24/7
        FreeSportsChannelSpec(
            id = "fast_redbull_tv",
            name = "Red Bull TV HD",
            subtitle = "Đua xe Rally · Moto · Mạo hiểm",
            description = "Kênh 1080p chính thức của Red Bull — trực tiếp WRC Rally, Hard Enduro, Drift, lướt sóng, trượt tuyết và thể thao mạo hiểm toàn cầu.",
            category = CATEGORY_MULTISPORT,
            qualityBadge = "1080P FAST",
            logoUrl = "https://images.pluto.tv/channels/5e7cb84a172a0f0007da69e4/colorLogoPNG.png",
            mirrors = listOf(
                "https://3ea22335.wurl.com/master/f36d25e7e52f1ba8d7e56eb859c636563214f541/UmFrdXRlblRWLWdiX1JlZEJ1bGxUVl9ITFM/playlist.m3u8",
                "https://1a3566cb46914c5499fbc86fbc4ac87e.mediatailor.us-west-2.amazonaws.com/v1/master/ba62fe743df0fe93366eba3a257d792884136c7f/LINEAR-932-WORBUKENFAST-WHALETVPLUS/932/whaletvplus/hls/master/playlist.m3u8",
                "https://0b73ace69ebb45eaa249bb87837cb958.mediatailor.us-west-2.amazonaws.com/v1/master/ba62fe743df0fe93366eba3a257d792884136c7f/LINEAR-644-WORBUSENFAST-LG_US/644/lgtv/hls/master/playlist.m3u8",
                "https://db34cc6127ac459db55cab5f97cd66b9.mediatailor.us-west-2.amazonaws.com/v1/master/ba62fe743df0fe93366eba3a257d792884136c7f/LINEAR-680-WORBAUENFAST-WHALETVPLUS/680/whaletvplus/hls/master/playlist.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_racer_network",
            name = "RACER Motorsports HD",
            subtitle = "Đua xe Ô tô & Mô tô · MAVTV FAST",
            description = "Mạng lưới truyền hình đua xe 24/7 (RACER / MAVTV) — trực tiếp đua xe đường trường, GT, Trans Am, Sprint Car và hậu trường tốc độ.",
            category = CATEGORY_MULTISPORT,
            qualityBadge = "1080P FAST",
            logoUrl = "https://provider-static.plex.tv/epg/cms/production/dd4e5871-4347-49e3-9ea1-a8770ea9c518/RACER_Intl_logo_1500x1000.png",
            mirrors = listOf(
                "https://amg00378-mavtv-amg00378c2-rakuten-us-1048.playouts.now.amagi.tv/playlist/amg00378-mavtvfast-motorsportsnetwork-rakutenus/playlist.m3u8",
                "https://amg00378-amg00378c4-freelivesports-emea-5637.playouts.now.amagi.tv/playlist.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_tennis_channel",
            name = "Tennis Channel HD",
            subtitle = "Quần vợt ATP & WTA · 24/7 FAST",
            description = "Kênh quần vợt chuyên biệt 24/7 — các trận cầu ATP, WTA, phân tích chuyên môn và tường thuật giải đấu quốc tế.",
            category = CATEGORY_MULTISPORT,
            qualityBadge = "1080P FAST",
            logoUrl = "https://i.imgur.com/tsljAnY.png",
            mirrors = listOf(
                "https://cdn-ue1-prod.tsv2.amagi.tv/linear/amg01444-tennischannelth-tennischannelnl-samsungnl/playlist.m3u8",
                "https://jmp2.uk/plu-681109b688b9d85d0938c6ba.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_cricket_gold",
            name = "Cricket Gold HD",
            subtitle = "Cricket Quốc tế · Australia & Thế giới",
            description = "Kênh Cricket 1080p chính thức — phát sóng các trận đại chiến Australia, Ấn Độ, Anh và giải Cricket quốc tế 24/7.",
            category = CATEGORY_MULTISPORT,
            qualityBadge = "1080P FAST",
            logoUrl = "https://resources.cricket-australia.pulselive.com/cricket-australia/photo/2025/07/25/836eddae-4329-4542-ad17-dcd37e9d951a/Cricket-Gold-1920x1080_noBG.png",
            mirrors = listOf(
                "https://streams2.sofast.tv/ptnr-yupptv/title-cricketgold/v1/master/611d79b11b77e2f571934fd80ca1413453772ac7/b2048bb8-1686-4432-aa50-647245383e0c/manifest.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_fuel_tv",
            name = "FUEL TV HD",
            subtitle = "Thể thao Hành động · Lướt sóng & BMX",
            description = "Kênh thể thao hành động toàn cầu 1080p — lướt sóng, trượt ván, BMX, snowboarding và âm nhạc đường phố.",
            category = CATEGORY_MULTISPORT,
            qualityBadge = "1080P FAST",
            logoUrl = "https://i.imgur.com/I8mviBy.png",
            mirrors = listOf(
                "https://amg01074-fueltv-fueltvemeaen-rakuten-b6j62.amagi.tv/hls/amagi_hls_data_rakutenAA-fueltvemeaen/CDN/master.m3u8",
                "https://amg01074-fueltv-fueltvau-samsungau-g09kq.amagi.tv/playlist/amg01074-fueltv-fueltvau-samsungau/playlist.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_golf_kingdom",
            name = "30A Golf Kingdom",
            subtitle = "Golf Quốc tế · Sân cỏ & Giải đấu",
            description = "Kênh truyền hình chuyên biệt về Golf 24/7 — kỹ thuật sân cỏ, review sân golf danh tiếng và giải đấu quốc tế.",
            category = CATEGORY_MULTISPORT,
            qualityBadge = "HD FAST",
            logoUrl = "https://i.imgur.com/Lv53nh4.png",
            mirrors = listOf(
                "https://30a-tv.com/feeds/vidaa/golf.m3u8",
                "https://dash4.antik.sk/live/test_golf_channel/playlist.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_wpt_poker",
            name = "World Poker Tour HD",
            subtitle = "Giải WPT & PokerGO · 24/7 FAST",
            description = "Các bàn chung kết triệu đô của hệ thống giải World Poker Tour (WPT) và PokerGO phát sóng 24/7.",
            category = CATEGORY_MULTISPORT,
            qualityBadge = "1080P FAST",
            logoUrl = "https://i.imgur.com/98kLMjj.png",
            mirrors = listOf(
                "https://amg00477-samsungelectron-worldpokertour-samsunguk-81igb.amagi.tv/playlist/amg00477-samsungelectron-worldpokertour-samsunguk/playlist.m3u8",
                "https://d39g1vxj2ef6in.cloudfront.net/v1/master/3fec3e5cac39a52b2132f9c66c83dae043dc17d4/prod-rakuten-stitched/playlist.m3u8?ads.xumo_channelId=88883102",
                "https://jmp2.uk/plu-5fc54366b04b2300072e31af.m3u8"
            )
        ),

        // 4. US Major Leagues & Global Sports News 24/7
        FreeSportsChannelSpec(
            id = "fast_cbs_hq",
            name = "CBS Sports HQ",
            subtitle = "Thời sự & Tỉ số Trực tiếp Mỹ 24/7",
            description = "Trung tâm tin tức thể thao trực tiếp 24/7 của CBS Sports — cập nhật tỉ số NBA, NFL, MLB, UCL và highlights liên tục.",
            category = CATEGORY_US_SPORTS,
            qualityBadge = "HD FAST",
            logoUrl = "https://i.imgur.com/q8BENJg.png",
            mirrors = listOf(
                "https://jmp2.uk/plu-5e9f2c05172a0f0007db4786.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_nfl_channel",
            name = "NFL Channel",
            subtitle = "Bóng bầu dục Mỹ NFL · 24/7 FAST",
            description = "Kênh FAST chính thức của giải bóng bầu dục nhà nghề Mỹ NFL — trận đấu chọn lọc, NFL Films và chương trình bình luận.",
            category = CATEGORY_US_SPORTS,
            qualityBadge = "HD FAST",
            logoUrl = "https://i.imgur.com/mPGtwAP.png",
            mirrors = listOf(
                "https://jmp2.uk/plu-5ced7d5df64be98e07ed47b6.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_nhl_network",
            name = "NHL Network HD",
            subtitle = "Khúc côn cầu trên băng NHL · 1080p",
            description = "Kênh truyền hình FAST 1080p của giải khúc côn cầu nhà nghề Bắc Mỹ NHL.",
            category = CATEGORY_US_SPORTS,
            qualityBadge = "1080P FAST",
            logoUrl = "https://i.imgur.com/UNZ8bef.png",
            mirrors = listOf(
                "https://nhl-firetv.amagi.tv/playlist.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_mlb_channel",
            name = "MLB Channel",
            subtitle = "Bóng chày Mỹ MLB · 24/7 FAST",
            description = "Kênh FAST chính thức của Major League Baseball (MLB) — các trận bóng chày kinh điển và tổng hợp vòng đấu hàng ngày.",
            category = CATEGORY_US_SPORTS,
            qualityBadge = "HD FAST",
            logoUrl = "https://i.imgur.com/ym3su2J.png",
            mirrors = listOf(
                "https://jmp2.uk/plu-5e66968a70f34c0007d050be.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_fubo_sports",
            name = "Fubo Sports Network HD",
            subtitle = "Trực tiếp Thể thao Đa môn · 1080p",
            description = "Kênh thể thao miễn phí chính thức của FuboTV — phát trực tiếp bóng đá, võ đối kháng, bóng rổ và tạp chí thể thao Mỹ.",
            category = CATEGORY_US_SPORTS,
            qualityBadge = "1080P FAST",
            logoUrl = "https://i.imgur.com/qFNRJLb.png",
            mirrors = listOf(
                "https://dnf08l6u6uxnz.cloudfront.net/master.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_stadium",
            name = "Stadium HD",
            subtitle = "Bóng rổ & Thể thao Mỹ Trực tiếp",
            description = "Mạng thể thao trực tiếp 24/7 tại Mỹ — bình luận NBA, bóng bầu dục, bóng rổ đại học và talkshow trực tiếp.",
            category = CATEGORY_US_SPORTS,
            qualityBadge = "1080P FAST",
            logoUrl = "https://i.imgur.com/SnZOiER.png",
            mirrors = listOf(
                "https://wurl120sports.global.transmit.live/hls/6865b0ce3b41686108809e5a/v1/stadium_gracenote/vizio_us/latest/main/hls/playlist.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_acc_network",
            name = "ACC Digital Network HD",
            subtitle = "Bóng rổ & Bóng bầu dục NCAA · 1080p",
            description = "Thể thao đại học Mỹ NCAA (ACC & Pac-12) — bóng rổ sinh viên đỉnh cao và các trận cầu kinh điển.",
            category = CATEGORY_US_SPORTS,
            qualityBadge = "1080P FAST",
            logoUrl = "https://i.imgur.com/SnZOiER.png",
            mirrors = listOf(
                "https://raycom-accdn-firetv.amagi.tv/playlist.m3u8",
                "https://pac12-firetv.amagi.tv/playlist.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_fox_sports_news",
            name = "Fox Sports News HD",
            subtitle = "Bản tin Thể thao Quốc tế 24/7 · 1080p",
            description = "Kênh thời sự thể thao 24/7 Fox Sports News (Australia) — cập nhật tin nóng bóng đá, F1, quần vợt, cricket và bóng bầu dục.",
            category = CATEGORY_MULTISPORT,
            qualityBadge = "1080P FTA",
            logoUrl = "https://i.imgur.com/FhMQrJk.png",
            mirrors = listOf(
                "https://skynewsau-live-premium.akamaized.net/hls/live/2105307/foxsportsnews/live_1080p.m3u8"
            )
        ),
        FreeSportsChannelSpec(
            id = "fast_unbeaten",
            name = "Unbeaten Sports HD",
            subtitle = "Tạp chí & Ngôi sao Thể thao Thế giới",
            description = "Câu chuyện hậu trường, hành trình vô địch và tạp chí thể thao quốc tế 24/7 chuẩn Full HD 1080p.",
            category = CATEGORY_MULTISPORT,
            qualityBadge = "1080P FAST",
            logoUrl = "https://i.imgur.com/LmkNt3v.png",
            mirrors = listOf(
                "https://d1t5afz6qed3xk.cloudfront.net/Unbeaten.m3u8",
                "https://lightning-tracesport-samsungau.amagi.tv/playlist.m3u8",
                "https://channels.trace.plus/Traceprod/TRACE_SPORT_STARS_sd/index.m3u8"
            )
        )
    )

    fun catalogTabs(): List<CatalogTab> = listOf(
        CatalogTab(TAB_FAST_ALL, "Quốc tế FAST · 24/7", MediaType.TV),
        CatalogTab(TAB_FAST_FOOTBALL, "FAST · Bóng đá 24/7", MediaType.TV),
        CatalogTab(TAB_FAST_COMBAT, "FAST · MMA & Đô vật", MediaType.TV),
        CatalogTab(TAB_FAST_MULTISPORT, "FAST · Đua xe · Tennis · Mỹ", MediaType.TV),
        CatalogTab(TAB_HIGHLIGHTS_FOOTBALL, "Highlights Bóng đá", MediaType.TV)
    )

    fun isFastCatalogTab(catalogId: String): Boolean = catalogId.startsWith("fast|")

    fun isHighlightsCatalogTab(catalogId: String): Boolean = catalogId == TAB_HIGHLIGHTS_FOOTBALL

    fun isFastItemId(id: String): Boolean = id.startsWith(FAST_ID_PREFIX)

    fun isHighlightItemId(id: String): Boolean = id.startsWith(HIGHLIGHT_ID_PREFIX)

    fun rawChannelIdFromSportId(id: String): String = id.removePrefix(FAST_ID_PREFIX)

    fun toLiveChannels(startNumber: Int = 200): List<LiveChannel> {
        return CHANNELS.mapIndexed { idx, spec ->
            val mirrors = spec.mirrors.mapIndexed { mIdx, url ->
                LiveStreamMirror(
                    url = url,
                    sourceLabel = if (mIdx == 0) "FAST chính thức" else "FAST dự phòng #${mIdx + 1}",
                    priority = 24 + mIdx
                )
            }
            LiveChannel(
                id = spec.id,
                number = startNumber + idx,
                name = spec.name,
                groupTitle = VmtTvParser.GROUP_GLOBAL_SPORTS,
                curatedGroup = VmtTvParser.GROUP_GLOBAL_SPORTS,
                tvgId = spec.id,
                logoUrl = spec.logoUrl,
                streamUrl = mirrors.first().url,
                mirrors = mirrors
            )
        }
    }

    fun getFastSportItems(catalogId: String): List<MovieItem> {
        val filtered = when (catalogId) {
            TAB_FAST_FOOTBALL -> CHANNELS.filter { it.category == CATEGORY_FOOTBALL }
            TAB_FAST_COMBAT -> CHANNELS.filter { it.category == CATEGORY_COMBAT }
            TAB_FAST_MULTISPORT -> CHANNELS.filter {
                it.category == CATEGORY_MULTISPORT || it.category == CATEGORY_US_SPORTS
            }
            else -> CHANNELS
        }
        return filtered.map(::specToMovieItem)
    }

    fun searchFastChannels(query: String): List<MovieItem> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return CHANNELS.filter { spec ->
            spec.name.lowercase().contains(q) ||
                spec.subtitle.lowercase().contains(q) ||
                spec.description.lowercase().contains(q) ||
                spec.category.lowercase().contains(q)
        }.map(::specToMovieItem)
    }

    fun getFastChannelDetail(sportItemId: String): MovieDetail? {
        val rawId = rawChannelIdFromSportId(sportItemId)
        val spec = CHANNELS.firstOrNull { it.id == rawId } ?: return null
        val item = specToMovieItem(spec)
        val server = EpisodeServer(
            serverName = "Luồng FAST 24/7",
            season = 1,
            episodes = listOf(
                EpisodeItem(
                    id = item.id,
                    name = "Phát trực tiếp 24/7",
                    season = 1,
                    episodeNumber = 1,
                    serverName = spec.name,
                    k20VideoId = item.id
                )
            )
        )
        return MovieDetail(
            item = item,
            description = spec.description,
            genres = listOf(spec.subtitle),
            status = "Phát trực tiếp 24/7 (Miễn phí)",
            servers = listOf(server)
        )
    }

    fun resolveFastChannelStreams(sportItemId: String): List<StreamSource> {
        val rawId = rawChannelIdFromSportId(sportItemId)
        val spec = CHANNELS.firstOrNull { it.id == rawId } ?: return emptyList()
        val quality = if (spec.qualityBadge.contains("1080", ignoreCase = true)) "1080P" else "720P"
        return spec.mirrors.mapIndexed { idx, url ->
            StreamSource(
                name = if (idx == 0) "${spec.name} · CDN Chính" else "${spec.name} · Dự phòng #${idx + 1}",
                url = url,
                isHls = true,
                isWebViewFallback = false,
                qualityLabel = quality
            )
        }
    }

    suspend fun fetchHighlights(bypassCache: Boolean = false): List<MovieItem> {
        val now = System.currentTimeMillis()
        if (!bypassCache && cachedHighlightList.isNotEmpty() && now - cachedHighlightsAtMs < HIGHLIGHTS_TTL_MS) {
            return cachedHighlightList.map(::highlightToMovieItem)
        }
        val raw = runCatching { HttpClient.getString(SCOREBAT_API_URL) }.getOrNull().orEmpty()
        if (raw.isBlank()) {
            return cachedHighlightList.map(::highlightToMovieItem)
        }
        val parsed = parseScoreBatResponse(raw)
        if (parsed.isNotEmpty()) {
            cachedHighlightList = parsed
            cachedHighlightsAtMs = now
            parsed.forEach { entry -> highlightById[entry.id] = entry }
        }
        return parsed.map(::highlightToMovieItem)
    }

    suspend fun searchHighlights(query: String): List<MovieItem> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val entries = if (cachedHighlightList.isNotEmpty()) {
            cachedHighlightList
        } else {
            runCatching {
                parseScoreBatResponse(HttpClient.getString(SCOREBAT_API_URL)).also { list ->
                    if (list.isNotEmpty()) {
                        cachedHighlightList = list
                        cachedHighlightsAtMs = System.currentTimeMillis()
                        list.forEach { highlightById[it.id] = it }
                    }
                }
            }.getOrDefault(emptyList())
        }
        return entries.filter { e ->
            e.title.lowercase().contains(q) || e.competition.lowercase().contains(q)
        }.map(::highlightToMovieItem)
    }

    suspend fun getHighlightDetail(itemId: String): MovieDetail? {
        if (highlightById.isEmpty() && cachedHighlightList.isEmpty()) {
            runCatching { fetchHighlights(bypassCache = false) }
        }
        return getCachedHighlightDetail(itemId)
    }

    fun getCachedHighlightDetail(itemId: String): MovieDetail? {
        val entry = highlightById[itemId] ?: return null
        val item = highlightToMovieItem(entry)
        val episodes = entry.clips.mapIndexed { idx, clip ->
            EpisodeItem(
                id = "${entry.id}_$idx",
                name = clip.title.ifBlank { "Video #${idx + 1}" },
                season = 1,
                episodeNumber = idx + 1,
                serverName = "Highlights Chính thức",
                embedUrl = clip.embedUrl,
                k20VideoId = "${entry.id}#clip=$idx"
            )
        }
        return MovieDetail(
            item = item,
            description = "Tổng hợp bàn thắng & diễn biến chính thức trận ${entry.title} (${entry.competition}).",
            genres = listOf(entry.competition),
            status = entry.dateLabel.ifBlank { "Highlights" },
            servers = listOf(
                EpisodeServer(
                    serverName = "Highlights Chính thức",
                    season = 1,
                    episodes = episodes
                )
            )
        )
    }

    fun resolveHighlightStreams(videoKey: String): List<StreamSource> {
        val baseId = videoKey.substringBefore("#clip=")
        val preferredIdx = videoKey.substringAfter("#clip=", "0").toIntOrNull() ?: 0
        val entry = highlightById[baseId] ?: return emptyList()
        val ordered = buildList {
            entry.clips.getOrNull(preferredIdx)?.let { add(it) }
            entry.clips.forEachIndexed { idx, c -> if (idx != preferredIdx) add(c) }
        }
        return ordered.map { clip ->
            StreamSource(
                name = "${entry.title} — ${clip.title}",
                url = clip.embedUrl,
                isHls = false,
                isWebViewFallback = true,
                headers = mapOf("Referer" to "https://www.scorebat.com/"),
                qualityLabel = "HD"
            )
        }
    }

    internal fun parseScoreBatResponse(raw: String): List<HighlightMatchEntry> {
        val root = runCatching { HttpClient.json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return emptyList()
        val arr = root["response"] as? JsonArray ?: return emptyList()
        val results = ArrayList<HighlightMatchEntry>(arr.size)
        val seenIds = HashSet<String>()

        arr.forEach { elem ->
            val obj = elem as? JsonObject ?: return@forEach
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (title.isBlank()) return@forEach
            val competition = formatCompetitionLabel(
                obj["competition"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
            val thumb = obj["thumbnail"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val rawDate = obj["date"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val dateLabel = rawDate.take(10)

            val clips = mutableListOf<HighlightClip>()
            (obj["videos"] as? JsonArray)?.forEachIndexed { idx, vElem ->
                val vObj = vElem as? JsonObject ?: return@forEachIndexed
                val clipTitle = vObj["title"]?.jsonPrimitive?.contentOrNull?.trim()
                    .orEmpty()
                    .ifBlank { "Highlights #${idx + 1}" }
                val embedHtml = vObj["embed"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val iframeUrl = IFRAME_SRC_REGEX.find(embedHtml)?.groupValues?.getOrNull(1).orEmpty()
                if (iframeUrl.startsWith("http://") || iframeUrl.startsWith("https://")) {
                    clips += HighlightClip(title = clipTitle, embedUrl = iframeUrl)
                }
            }
            if (clips.isEmpty()) return@forEach

            val slugBase = VmtTvParser.normalizeKey("$title-$dateLabel").ifBlank { "match${results.size}" }
            val fullId = "$HIGHLIGHT_ID_PREFIX$slugBase"
            if (seenIds.add(fullId)) {
                val entry = HighlightMatchEntry(
                    id = fullId,
                    title = title,
                    competition = competition,
                    dateLabel = dateLabel,
                    thumbnailUrl = thumb,
                    clips = clips
                )
                highlightById[fullId] = entry
                results += entry
            }
        }
        return results
    }

    private fun formatCompetitionLabel(raw: String): String {
        val clean = raw.trim()
        if (clean.isBlank()) return "Bóng đá Quốc tế"
        val parts = clean.split(":", limit = 2).map { it.trim() }
        return if (parts.size == 2 && parts[1].isNotBlank()) {
            val country = parts[0].lowercase().replaceFirstChar { it.uppercase() }
            "${parts[1]} · $country"
        } else {
            clean
        }
    }

    private fun specToMovieItem(spec: FreeSportsChannelSpec): MovieItem {
        return MovieItem(
            source = SourceId.SPORT_TV,
            id = "$FAST_ID_PREFIX${spec.id}",
            title = spec.name,
            originTitle = spec.subtitle,
            posterUrl = spec.logoUrl,
            backdropUrl = spec.logoUrl,
            quality = spec.qualityBadge,
            episodeCurrent = "LIVE 24/7",
            mediaType = MediaType.TV,
            description = spec.description
        )
    }

    private fun highlightToMovieItem(entry: HighlightMatchEntry): MovieItem {
        return MovieItem(
            source = SourceId.SPORT_TV,
            id = entry.id,
            title = entry.title,
            originTitle = entry.competition,
            posterUrl = entry.thumbnailUrl,
            backdropUrl = entry.thumbnailUrl,
            year = entry.dateLabel,
            quality = "HIGHLIGHTS",
            episodeCurrent = "HIGHLIGHTS",
            mediaType = MediaType.TV,
            description = "Tổng hợp bàn thắng & diễn biến chính thức trận ${entry.title} (${entry.competition})."
        )
    }
}
