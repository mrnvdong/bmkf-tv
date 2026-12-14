package com.bmkf.tv

import com.bmkf.tv.data.model.AppSettings
import com.bmkf.tv.data.model.DEFAULT_COLATV_URL
import com.bmkf.tv.data.model.DEFAULT_GAVANG_URL
import com.bmkf.tv.data.model.DEFAULT_XOILAC_URL
import com.bmkf.tv.data.network.SourceDirectorySync
import com.bmkf.tv.data.storage.LocalStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceDirectorySyncTest {

    @Test
    fun `applyRegistryJson updates default and legacy domains without touching custom Stremio manifest`() {
        val initial = AppSettings(
            coBeWebBaseUrl = "https://cobephim.club",
            k20ManifestUrl = "https://custom.stremio.example/manifest.json",
            xoiLacUrl = "https://xoilacz.ca",
            gaVangUrl = "https://gavang69.com/",
            colaTvUrl = "https://colatv111.live/"
        )

        val payload = """
            {
              "version": 1,
              "healthyCount": 9,
              "totalCount": 10,
              "sources": {
                "kkphim": { "healthy": true, "url": "https://phimapi.net", "apiUrl": "https://phimapi.net" },
                "vsmov": { "healthy": true, "url": "https://vsmov.com/api", "apiUrl": "https://vsmov.com/api" },
                "cobephim": { "healthy": true, "url": "https://cobephim.live", "webUrl": "https://cobephim.live", "apiUrl": "https://newapi.darkbytes.xyz/api/v1" },
                "nguonc": { "healthy": true, "url": "https://phim.nguonc.com/api", "apiUrl": "https://phim.nguonc.com/api" },
                "khophim": { "healthy": false, "url": "https://dead.khophim.example", "webUrl": "https://dead.khophim.example", "apiUrl": "https://kp.streamhub.solutions/publisher" },
                "xoilac": { "healthy": true, "url": "https://xoilaczzs.mobi" },
                "gavang": { "healthy": true, "url": "https://gavangtv2026b.com" },
                "xoiche": { "healthy": true, "url": "https://xoiche.live" },
                "cola": { "healthy": true, "url": "https://colatvwsi.cc", "webUrl": "https://colatvwsi.cc" }
              }
            }
        """.trimIndent()

        val applied = SourceDirectorySync.applyRegistryJson(initial, payload, nowMs = 9999L)
        assertNotNull(applied)
        val res = applied!!
        assertEquals(9, res.healthyCount)
        assertEquals(10, res.totalCount)

        val next = res.updatedSettings
        assertEquals("https://phimapi.net", next.kkPhimBaseUrl)
        assertEquals("https://cobephim.live", next.coBeWebBaseUrl)
        assertEquals("https://newapi.darkbytes.xyz/api/v1", next.coBeApiBaseUrl)
        // Custom user Stremio manifest must never be overwritten!
        assertEquals("https://custom.stremio.example/manifest.json", next.k20ManifestUrl)
        // Unhealthy khophim entry must not overwrite working local URL
        assertEquals(initial.khoPhimWebBaseUrl, next.khoPhimWebBaseUrl)
        // Legacy dead sports URLs upgraded cleanly
        assertEquals("https://xoilaczzs.mobi", next.xoiLacUrl)
        assertEquals("https://gavangtv2026b.com", next.gaVangUrl)
        assertEquals("https://colatvwsi.cc", next.colaTvUrl)
        assertEquals(9999L, next.lastSourceSyncEpochMs)
        assertTrue(res.changedFields.contains("kkPhimBaseUrl"))
        assertTrue(res.changedFields.contains("colaTvUrl"))
    }

    @Test
    fun `migrateSettings v10 replaces dead colatv111 xoilacz and gavang69 defaults`() {
        val old = AppSettings(
            schemaVersion = 9,
            xoiLacUrl = "https://xoilacz.ca",
            gaVangUrl = "https://gavang69.com/",
            colaTvUrl = "https://colatv111.live/"
        )
        val migrated = LocalStorage.migrateSettings(old, savedVersion = 9)
        assertEquals(10, migrated.schemaVersion)
        assertEquals(DEFAULT_XOILAC_URL, migrated.xoiLacUrl)
        assertEquals(DEFAULT_GAVANG_URL, migrated.gaVangUrl)
        assertEquals(DEFAULT_COLATV_URL, migrated.colaTvUrl)
    }
}
