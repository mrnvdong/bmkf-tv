package com.bmkf.tv

import com.bmkf.tv.data.model.DEFAULT_COBE_WEB_URL
import com.bmkf.tv.data.model.DEFAULT_COLATV_URL
import com.bmkf.tv.data.model.DEFAULT_GAVANG_URL
import com.bmkf.tv.data.model.DEFAULT_KHOPHIM_API_BASE
import com.bmkf.tv.data.model.DEFAULT_KHOPHIM_WEB_BASE
import com.bmkf.tv.data.model.DEFAULT_NGUONC_API_URL
import com.bmkf.tv.data.model.DEFAULT_SPORT_TV_URL
import com.bmkf.tv.data.model.DEFAULT_XOICHE_URL
import com.bmkf.tv.data.model.DEFAULT_XOILAC_URL
import com.bmkf.tv.data.source.CoBePhimProvider
import com.bmkf.tv.data.source.ColaTvClient
import com.bmkf.tv.data.source.GaVangClient
import com.bmkf.tv.data.source.K20StremioProvider
import com.bmkf.tv.data.source.KhoPhimProvider
import com.bmkf.tv.data.source.KkPhimProvider
import com.bmkf.tv.data.source.ShowBoxProvider
import com.bmkf.tv.data.source.SportTvProvider
import com.bmkf.tv.data.source.VsMovProvider
import com.bmkf.tv.data.source.XoiCheClient
import com.bmkf.tv.data.source.XoiLacClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * On-demand live E2E smoke test against all real Movie & Sport TV upstream servers.
 * Run with: `./gradlew testDebugUnitTest -Dbmkf.liveSmoke=true`
 */
class LiveProvidersSmokeTest {

    @Test
    fun allLiveMovieAndSportProvidersReturnRealItemsAndStreams() = runBlocking {
        assumeTrue(System.getProperty("bmkf.liveSmoke") == "true")

        // 1. KKPhim
        val kk = KkPhimProvider({ "https://phimapi.com" }, { "" })
        val kkHome = kk.getHomeSections()
        assertTrue("KKPhim home empty", kkHome.isNotEmpty() && kkHome.first().movies.isNotEmpty())
        val kkDetail = kk.getMovieDetail(kkHome.first().movies.first().id, kkHome.first().movies.first().mediaType)
        assertTrue("KKPhim detail servers empty", kkDetail.servers.isNotEmpty())

        // 2. VSMOV
        val vs = VsMovProvider({ "https://vsmov.com/api" }, { "" })
        val vsHome = vs.getHomeSections()
        assertTrue("VSMOV home empty", vsHome.isNotEmpty() && vsHome.first().movies.isNotEmpty())
        val vsDetail = vs.getMovieDetail(vsHome.first().movies.first().id, vsHome.first().movies.first().mediaType)
        assertTrue("VSMOV detail servers empty", vsDetail.servers.isNotEmpty())

        // 3. CoBePhim (cobephim.rest)
        val cb = CoBePhimProvider(
            { "https://egluy2hhb21vaw5ndw9pbmhl.darkbytes.xyz/api/v1" },
            { DEFAULT_COBE_WEB_URL },
            { "" }
        )
        val cbHome = cb.getHomeSections()
        assertTrue("CoBePhim home empty", cbHome.isNotEmpty() && cbHome.first().movies.isNotEmpty())
        val cbCatalog = cb.getCatalog("phim-le", 1, null)
        assertTrue("CoBePhim SSR /phim-le empty", cbCatalog.items.isNotEmpty())
        val cbFirst = cbHome.first().movies.first()
        val cbDetail = cb.getMovieDetail(cbFirst.id, cbFirst.mediaType)
        assertTrue("CoBePhim detail servers empty", cbDetail.servers.isNotEmpty())
        val cbStreams = cb.resolveStream(cbDetail.servers.first().episodes.first(), cbDetail)
        assertTrue("CoBePhim streams empty", cbStreams.isNotEmpty())
        assertTrue("CoBePhim should not contain dead sc.k-20.xyz", cbStreams.none { it.url.contains("sc.k-20.xyz") })

        // 4. NguonC (SourceId.K20 Dual-Engine)
        val nc = K20StremioProvider { DEFAULT_NGUONC_API_URL }
        val ncHome = nc.getHomeSections()
        assertTrue("NguonC home empty", ncHome.isNotEmpty() && ncHome.first().movies.size >= 15)
        val ncSearch = nc.search("tình", 1)
        assertTrue("NguonC search empty", ncSearch.isNotEmpty())
        val ncFirst = ncHome.first().movies.first()
        val ncDetail = nc.getMovieDetail(ncFirst.id, ncFirst.mediaType)
        assertTrue("NguonC detail servers empty", ncDetail.servers.isNotEmpty())
        val ncStreams = nc.resolveStream(ncDetail.servers.first().episodes.first(), ncDetail)
        assertTrue("NguonC streams empty", ncStreams.isNotEmpty())

        // 5. KhoPhim (Public SSR Web Mode)
        val kp = KhoPhimProvider({ DEFAULT_KHOPHIM_API_BASE }, { "" }, { DEFAULT_KHOPHIM_WEB_BASE })
        val kpHome = kp.getHomeSections()
        assertTrue("KhoPhim home empty", kpHome.isNotEmpty() && kpHome.first().movies.isNotEmpty())
        val kpFirst = kpHome.first().movies.first()
        val kpDetail = kp.getMovieDetail(kpFirst.id, kpFirst.mediaType)
        assertTrue("KhoPhim detail servers empty", kpDetail.servers.isNotEmpty())

        // 6. ShowBox Cinemeta catalog
        val sb = ShowBoxProvider({ "" }, { "" })
        val sbHome = sb.getHomeSections()
        assertTrue("ShowBox Cinemeta home empty", sbHome.isNotEmpty() && sbHome.first().movies.isNotEmpty())

        // 7. Sport TV Engines (Gà Vàng v2, Cola TV, Xôi Chè, Xôi Lạc, Nuvio)
        val gv = GaVangClient { DEFAULT_GAVANG_URL }
        val gvLive = gv.fetchMatches("live", bypassCache = true)
        assertTrue("GaVang matches empty", gvLive.isNotEmpty())
        val gvStreams = gv.resolveMatchStreams(gvLive.first().id)
        // Note: if top match is currently LIVE with active BLV, gvStreams will be non-empty HLS+FLV
        val gvAnyLiveWithStreams = gvLive.take(3).any { gv.resolveMatchStreams(it.id).isNotEmpty() }
        assertTrue("GaVang v2 runtime streams failed on top 3 live matches", gvStreams.isNotEmpty() || gvAnyLiveWithStreams)

        val cl = ColaTvClient(entryUrlProvider = { DEFAULT_COLATV_URL })
        val clMatches = cl.fetchMatches("all", bypassCache = true)
        assertTrue("ColaTV matches empty", clMatches.isNotEmpty())

        val xc = XoiCheClient { DEFAULT_XOICHE_URL }
        val xcMatches = xc.fetchMatches("all", bypassCache = true)
        assertTrue("XoiChe matches empty", xcMatches.isNotEmpty())

        val xl = XoiLacClient { DEFAULT_XOILAC_URL }
        val xlMatches = xl.fetchMatches("all", bypassCache = true)
        assertTrue("XoiLac matches empty", xlMatches.isNotEmpty())

        val sport = SportTvProvider(
            configUrlProvider = { DEFAULT_SPORT_TV_URL },
            xoiLacUrlProvider = { DEFAULT_XOILAC_URL },
            gaVangUrlProvider = { DEFAULT_GAVANG_URL },
            xoiCheUrlProvider = { DEFAULT_XOICHE_URL },
            colaTvUrlProvider = { DEFAULT_COLATV_URL }
        )
        val sportTabs = sport.getCatalogTabs()
        assertTrue("SportTv tabs empty", sportTabs.size >= 8)
    }
}
