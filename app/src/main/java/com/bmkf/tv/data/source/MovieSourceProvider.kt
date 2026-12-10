package com.bmkf.tv.data.source

import com.bmkf.tv.data.model.CatalogTab
import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.GenreItem
import com.bmkf.tv.data.model.HomeSection
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieDetail
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.PagedMovies
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.StreamSource

interface MovieSourceProvider {
    val sourceId: SourceId

    suspend fun getCatalogTabs(): List<CatalogTab>

    suspend fun getHomeSections(): List<HomeSection>

    suspend fun getCatalog(
        catalogId: String,
        page: Int = 1,
        genre: String? = null
    ): PagedMovies

    suspend fun getGenres(): List<GenreItem>

    suspend fun search(query: String, page: Int = 1): List<MovieItem>

    suspend fun getMovieDetail(id: String, mediaType: MediaType): MovieDetail

    suspend fun resolveStream(episode: EpisodeItem, detail: MovieDetail): List<StreamSource>
}

private val QUALITY_TOKEN_REGEX = Regex("""\b(?:2160p|1080p|720p|480p|360p|4k|2k|8k)\b""", RegexOption.IGNORE_CASE)

internal fun extractEpisodeNumber(name: String, fallbackIndex: Int): Int {
    val cleaned = QUALITY_TOKEN_REGEX.replace(name, " ")
    val match = Regex("""\d+""").find(cleaned)
    return match?.value?.toIntOrNull() ?: fallbackIndex
}
