package com.bmkf.tv

import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.ui.components.buildCleanMovieSubtitle
import com.bmkf.tv.ui.components.normalizeYearLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvosUiUxOverhaulTest {

    @Test
    fun buildCleanMovieSubtitle_prioritizesLanguageAndEpisodeWithoutDroppingBehind4K() {
        assertEquals("2026", normalizeYearLabel("2026–"))

        val dubbed4kMovie = MovieItem(
            source = SourceId.KKPHIM,
            id = "m-4k",
            title = "Bom Tấn 4K",
            year = "2026–",
            quality = "4K HDR",
            lang = "Thuyết Minh + Vietsub",
            episodeCurrent = "Full",
            rating = "9.0",
            mediaType = MediaType.MOVIE
        )
        val movieSub = buildCleanMovieSubtitle(dubbed4kMovie)
        assertEquals("TM + Sub · 2026 · 4K", movieSub)

        val dubbedSeries = MovieItem(
            source = SourceId.COBEPHIM,
            id = "s-tm",
            title = "Phim Bộ Thuyết Minh",
            year = "2025",
            quality = "4K",
            lang = "Lồng tiếng",
            episodeCurrent = "Tập 08",
            mediaType = MediaType.SERIES
        )
        val seriesSub = buildCleanMovieSubtitle(dubbedSeries)
        assertEquals("Tập 8 · Lồng tiếng · 2025", seriesSub)
        assertTrue(seriesSub.contains("Lồng tiếng"))
    }
}
