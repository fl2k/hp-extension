package com.github.recloudstream.testplugins

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.utils.*
import java.net.URLEncoder

class HotphimNasProvider : MainAPI() {
    override var mainUrl = "http://NAS_IP_PLACEHOLDER:8009"
    override var name = "HotPhim NAS"
    override var lang = "vi"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.TvSeries, TvType.Movie)

    private val imgHeaders = mapOf("Referer" to "https://hotphimvn.space")

    override val mainPage = mainPageOf(
        "hotphim/list?page=" to "Mới Cập Nhật",
        "hotphim/list?dub=1&page=" to "Thuyết Minh",
        "hotphim/list?status=ongoing&page=" to "Đang Phát Sóng",
        "hotphim/list?status=completed&page=" to "Đã Hoàn Thành",
        "hotphim/list?type=tv&page=" to "Phim Bộ",
        "hotphim/list?type=movie&page=" to "Phim Lẻ",
        "hotphim/list?genre=Cổ+Trang&page=" to "Cổ Trang",
        "hotphim/list?genre=Tình+Cảm&page=" to "Tình Cảm",
        "hotphim/list?genre=Ngôn+Tình&page=" to "Ngôn Tình",
        "hotphim/list?genre=Tiên+Hiệp&page=" to "Tiên Hiệp",
        "hotphim/list?genre=Huyền+Huyễn&page=" to "Huyền Huyễn",
        "hotphim/list?genre=Xuyên+Không&page=" to "Xuyên Không",
        "hotphim/list?genre=Hành+Động&page=" to "Hành Động",
        "hotphim/list?genre=Hoạt+Hình&page=" to "Hoạt Hình",
        "hotphim/list?genre=Phim+Ngắn&page=" to "Phim Ngắn"
    )

    data class SearchApiResult(
        @JsonProperty("slug") val slug: String,
        @JsonProperty("title") val title: String,
        @JsonProperty("year") val year: String?,
        @JsonProperty("image") val image: String?,
        @JsonProperty("type") val type: String?,
        @JsonProperty("language") val language: String?,
        @JsonProperty("status") val status: String?,
        @JsonProperty("status_raw") val statusRaw: String?,
        @JsonProperty("available_episodes") val availableEpisodes: Int?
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
        @JsonProperty("genres") val genres: String? = null,
        @JsonProperty("actors") val actorsRaw: Any? = null,
        @JsonProperty("is_movie") val isMovie: Boolean? = false,
        @JsonProperty("available_languages") val availableLanguages: List<DetailsLanguage>?
    ) {
        fun getActorList(): List<String> {
            return when (actorsRaw) {
                is List<*> -> actorsRaw.filterIsInstance<String>()
                    .flatMap { it.split(",") }
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                is String -> actorsRaw.split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                else -> emptyList()
            }
        }
    }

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

    private fun isMovieItem(item: SearchApiResult): Boolean {
        if (item.type.equals("movie", ignoreCase = true)) return true
        val raw = item.statusRaw ?: ""
        return item.availableEpisodes == null && raw.contains("full", ignoreCase = true)
    }

    private fun cleanHtmlText(text: String?): String? {
        return text
            ?.replace("&quot;", "\"")
            ?.replace("&amp;", "&")
            ?.replace("&#039;", "'")
            ?.replace("&apos;", "'")
            ?.replace("&lt;", "<")
            ?.replace("&gt;", ">")
    }

    private fun SearchApiResult.toSearchResponse(): SearchResponse {
        val item = this
        val isMovie = isMovieItem(item)
        val detailsUrl = "$mainUrl/details?slug=${item.slug}" + if (isMovie) "&isMovie=1" else ""

        return newTvSeriesSearchResponse(
            name = item.title,
            url = detailsUrl,
            type = if (isMovie) TvType.Movie else TvType.TvSeries
        ) {
            this.posterUrl = item.image?.takeIf { it.isNotBlank() }
            this.posterHeaders = imgHeaders
            this.year = item.year?.toIntOrNull()
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val raw = request.data.trimStart('/')
        val fullUrl = when {
            raw.startsWith("http") -> "$raw$page"
            raw.startsWith("hotphim/list") -> "$mainUrl/$raw$page"
            else -> {
                val encodedTag = URLEncoder.encode(request.data.trim(), "UTF-8")
                "$mainUrl/hotphim/list?genre=$encodedTag&page=$page"
            }
        }

        val res = app.get(fullUrl).parsedSafe<SearchApiResponse>()
            ?: return newHomePageResponse(request.name, emptyList())

        val items = res.results
            .groupBy { it.slug }
            .map { it.value.first().toSearchResponse() }

        return newHomePageResponse(
            name = request.name,
            list = items,
            hasNext = items.size >= 24
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val url = "$mainUrl/search?wd=$encodedQuery"

        val res = app.get(url).parsedSafe<SearchApiResponse>() ?: return emptyList()
        if (!res.success) return emptyList()

        return res.results
            .groupBy { it.slug }
            .map { it.value.first().toSearchResponse() }
    }

    override suspend fun load(url: String): LoadResponse? {
        val isMovieHint = url.contains("isMovie=1")
        val apiUrl = url.substringBefore("&isMovie=1")

        val res = app.get(apiUrl).parsedSafe<DetailsApiResponse>() ?: return null
        val movie = res.movie ?: return null

        val episodeMap = linkedMapOf<Int, Pair<String?, MutableMap<String, String>>>()

        movie.availableLanguages?.forEach { langGroup ->
            val mediaType = if (langGroup.type == "dub") "dub" else "sub"
            val label = langGroup.name.ifBlank { if (mediaType == "dub") "Thuyết Minh" else "Vietsub" }

            langGroup.episodes.forEach { ep ->
                val epNum = ep.number.filter { it.isDigit() }.toIntOrNull() ?: return@forEach
                val entry = episodeMap.getOrPut(epNum) { Pair(ep.title, linkedMapOf()) }
                entry.second[mediaType] = label
            }
        }

        val cleanPlot = cleanHtmlText(movie.description)
        val parsedTags = movie.genres
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }

        val cleanActors = movie.getActorList()

        var actorRecs = cleanActors
            .flatMap { actor ->
                val encodedActor = URLEncoder.encode(actor, "UTF-8")
                app.get("$mainUrl/search?wd=$encodedActor")
                    .parsedSafe<SearchApiResponse>()
                    ?.results
                    .orEmpty()
            }
            .filter { it.slug != movie.slug }
            .distinctBy { it.slug }
            .take(20)
            .map { it.toSearchResponse() }

        if (actorRecs.isEmpty() && !parsedTags.isNullOrEmpty()) {
            val encodedGenre = URLEncoder.encode(parsedTags.first(), "UTF-8")
            actorRecs = app.get("$mainUrl/hotphim/list?genre=$encodedGenre&page=1")
                .parsedSafe<SearchApiResponse>()
                ?.results
                ?.filter { it.slug != movie.slug }
                ?.distinctBy { it.slug }
                ?.take(20)
                ?.map { it.toSearchResponse() }
                .orEmpty()
        }

        if ((movie.isMovie == true || isMovieHint) && episodeMap.size <= 1) {
            val langMap = episodeMap.values.firstOrNull()?.second ?: linkedMapOf("sub" to "Vietsub")
            val tracksEncoded = langMap.entries.joinToString("|") { "${it.key}:${it.value}" }
            val dataStr = """{"slug":"${movie.slug}","year":${movie.year ?: 0},"ep":1,"tracks":"$tracksEncoded"}"""

            return newMovieLoadResponse(
                name = movie.title,
                url = url,
                type = TvType.Movie,
                dataUrl = dataStr
            ) {
                this.posterUrl = movie.poster?.takeIf { it.isNotBlank() }
                this.backgroundPosterUrl = movie.backgroundImage?.takeIf { it.isNotBlank() }
                this.posterHeaders = imgHeaders
                this.plot = cleanPlot
                this.year = movie.year
                this.tags = parsedTags
                this.recommendations = actorRecs
                addActors(cleanActors)
            }
        }

        val episodes = episodeMap.map { (epNum, info) ->
            val (epTitle, langMap) = info
            val tracksEncoded = langMap.entries.joinToString("|") { "${it.key}:${it.value}" }
            val dataStr = """{"slug":"${movie.slug}","year":${movie.year ?: 0},"ep":$epNum,"tracks":"$tracksEncoded"}"""

            newEpisode(dataStr) {
                this.name = epTitle?.takeIf { it.isNotBlank() } ?: "Tập $epNum"
                this.season = 1
                this.episode = epNum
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
            this.posterHeaders = imgHeaders
            this.plot = cleanPlot
            this.year = movie.year
            this.tags = parsedTags
            this.recommendations = actorRecs
            addActors(cleanActors)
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
        val ep = Regex(""""ep":(\d+)""").find(data)?.groupValues?.get(1) ?: "1"
        val tracksRaw = Regex(""""tracks":"([^"]+)"""").find(data)?.groupValues?.get(1) ?: "sub:Vietsub"

        val tracks = tracksRaw.split("|").mapNotNull { entry ->
            val parts = entry.split(":", limit = 2)
            if (parts.size == 2) Pair(parts[0], parts[1]) else null
        }

        for ((type, label) in tracks) {
            val url = "$mainUrl/sources?slug=$slug&year=$year&mediaType=$type&episodeId=$ep"
            val res = app.get(url, timeout = 60).parsedSafe<SourcesApiResponse>() ?: continue

            res.data?.url?.forEach { source ->
                val rawLink = source.proxyLink ?: source.link ?: return@forEach
                val link = if (rawLink.startsWith("/")) "$mainUrl$rawLink" else rawLink
                val isMp4 = link.contains("/proxy/stream", ignoreCase = true) ||
                    link.contains(".mp4", ignoreCase = true)

                callback(
                    newExtractorLink(
                        source = this.name,
                        name = "${this.name} - $label",
                        url = link,
                        type = if (isMp4) ExtractorLinkType.VIDEO else ExtractorLinkType.M3U8
                    ) {
                        this.referer = "$mainUrl/"
                        this.quality = Qualities.Unknown.value
                    }
                )
            }
        }
        return true
    }
}
