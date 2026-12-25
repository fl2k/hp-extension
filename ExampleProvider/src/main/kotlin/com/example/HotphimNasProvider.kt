package com.github.recloudstream.testplugins // Note: Update this if your folder path is com/github/recloudstream/testplugins

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import java.net.URLEncoder

class HotphimNasProvider : MainAPI() {
    override var mainUrl = "http://NAS_IP_PLACEHOLDER:8009"
    override var name = "HotPhim NAS"
    override var lang = "vi"
    override val hasMainPage = false
    override val supportedTypes = setOf(TvType.TvSeries, TvType.Movie)

    data class SearchApiResult(
        @JsonProperty("slug") val slug: String,
        @JsonProperty("title") val title: String,
        @JsonProperty("year") val year: String?,
        @JsonProperty("image") val image: String?,
        @JsonProperty("type") val type: String?,
        @JsonProperty("language") val language: String?
    )
    data class SearchApiResponse(
        @JsonProperty("success") val success: Boolean,
        @JsonProperty("results") val results: List<SearchApiResult>
    )

    data class DetailsEpisode(
        @JsonProperty("number") val number: String,
        @JsonProperty("title") val title: String?
    )
    data class DetailsLanguage(
        @JsonProperty("name") val name: String,
        @JsonProperty("type") val type: String, 
        @JsonProperty("episodes") val episodes: List<DetailsEpisode>
    )
    data class DetailsMovie(
        @JsonProperty("slug") val slug: String,
        @JsonProperty("title") val title: String,
        @JsonProperty("poster") val poster: String?,
        @JsonProperty("background_image") val backgroundImage: String?,
        @JsonProperty("description") val description: String?,
        @JsonProperty("year") val year: Int?,
        @JsonProperty("available_languages") val availableLanguages: List<DetailsLanguage>?
    )
    data class DetailsApiResponse(
        @JsonProperty("success") val success: Boolean,
        @JsonProperty("movie") val movie: DetailsMovie?
    )

    data class SourceUrl(
        @JsonProperty("proxy_link") val proxyLink: String?,
        @JsonProperty("link") val link: String?
    )
    data class SourcesData(
        @JsonProperty("url") val url: List<SourceUrl>?
    )
    data class SourcesApiResponse(
        @JsonProperty("data") val data: SourcesData?
    )

    override suspend fun search(query: String): List<SearchResponse> {
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val url = "$mainUrl/search?wd=$encodedQuery"
        
        val res = app.get(url).parsedSafe<SearchApiResponse>() ?: return emptyList()
        if (!res.success) return emptyList()

        val uniqueResults = res.results.groupBy { it.slug }.map { it.value.first() }

        return uniqueResults.map { item ->
            val type = if (item.type == "movie") TvType.Movie else TvType.TvSeries
            
            newTvSeriesSearchResponse(
                name = item.title,
                url = "$mainUrl/details?slug=${item.slug}",
                type = type
            ) {
                this.posterUrl = item.image?.takeIf { it.isNotBlank() }
                this.year = item.year?.toIntOrNull()
            }
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        val res = app.get(url).parsedSafe<DetailsApiResponse>() ?: return null
        val movie = res.movie ?: return null

        val episodes = mutableListOf<Episode>()
        var seasonIndex = 1
        
        movie.availableLanguages?.forEach { langGroup ->
            val mediaType = if (langGroup.type == "dub") "dub" else "sub"
            val currentSeason = seasonIndex++
            
            langGroup.episodes.forEach { ep ->
                val epNum = ep.number.filter { it.isDigit() }.toIntOrNull() ?: return@forEach
                
                val dataStr = """{"slug":"${movie.slug}","year":${movie.year ?: 0},"ep":$epNum,"type":"$mediaType"}"""
                
                episodes.add(
                    newEpisode(dataStr) {
                        this.name = "${langGroup.name} - ${ep.title ?: "Tập $epNum"}"
                        this.season = currentSeason
                        this.episode = epNum
                    }
                )
            }
        }

        return newTvSeriesLoadResponse(
            name = movie.title,
            url = url,
            type = TvType.TvSeries,
            episodes = episodes
        ) {
            this.posterUrl = movie.poster?.takeIf { it.isNotBlank() }
            this.backgroundPosterUrl = movie.backgroundImage?.takeIf { it.isNotBlank() }
            this.plot = movie.description
            this.year = movie.year
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val slug = Regex(""""slug":"([^"]+)"""").find(data)?.groupValues?.get(1) ?: return false
        val year = Regex(""""year":(\d+)""").find(data)?.groupValues?.get(1) ?: "0"
        val ep   = Regex(""""ep":(\d+)""").find(data)?.groupValues?.get(1) ?: "1"
        val type = Regex(""""type":"([^"]+)"""").find(data)?.groupValues?.get(1) ?: "sub"

        val url = "$mainUrl/sources?slug=$slug&year=$year&mediaType=$type&episodeId=$ep"
        
        val res = app.get(url, timeout = 60).parsedSafe<SourcesApiResponse>() ?: return false
        
        res.data?.url?.forEach { source ->
            val link = source.proxyLink ?: source.link ?: return@forEach
            
            callback(
                newExtractorLink(
                    source = this.name,
                    name = "${this.name} ${type.uppercase()}",
                    url = link,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.referer = "$mainUrl/"
                    this.quality = Qualities.Unknown.value
                }
            )
        }
        return true
    }
}
