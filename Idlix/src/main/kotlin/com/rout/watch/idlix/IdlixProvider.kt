package com.rout.watch.idlix

import com.lagradost.cloudstream3.Actor
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.PreferenceDelegate
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import java.net.URLDecoder

/**
 * Idlix (idlixmovie.com) lewat API publiknya di z3.idlixku.com.
 *
 * Katalog dan detail diambil dari API, sedangkan tautan putar diambil dari
 * endpoint /api/stream milik frontend karena di situ subtitle Indonesia sudah
 * disiapkan. Tanpa login server membatasi resolusi pada 720p; akun yang masuk
 * lewat pengaturan mengirim header auth sehingga resolusi bisa sampai 1080p.
 */
class IdlixProvider : MainAPI() {
    override var mainUrl = "https://z3.idlixku.com"
    override var name = "Idlix"
    override var lang = "id"
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)
    override val hasMainPage = true

    override val mainPage = mainPageOf(
        "movies" to "Film Terbaru",
        "series" to "Series Terbaru",
        "netflix" to "Netflix",
        "disney-plus" to "Disney+",
        "hbo" to "HBO",
        "prime-video" to "Amazon Prime",
        "apple-tv-plus" to "Apple TV+",
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = when (request.data) {
            "movies" -> "$mainUrl/api/movies?page=$page&limit=36&sort=createdAt"
            "series" -> "$mainUrl/api/series?page=$page&limit=36&sort=createdAt"
            // Lima bagian lain hanya memfilter beranda berdasarkan jaringan rilis.
            else -> "$mainUrl/api/browse?page=$page&limit=36&sort=latest&network=${request.data}"
        }
        val parsed = app.get(url, referer = "$mainUrl/").parsedSafe<ApiBrowseResponse>()
        val items = parsed?.data.orEmpty().mapNotNull { it.toSearchResponse() }
        val hasNext = (parsed?.pagination?.page ?: page) < (parsed?.pagination?.totalPages ?: page)
        return newHomePageResponse(request.name, items, hasNext = hasNext)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val parsed = app.get(
            "$mainUrl/api/search",
            params = mapOf("q" to query, "page" to "1", "limit" to "20"),
            referer = "$mainUrl/",
        ).parsedSafe<ApiSearchResponse>()
        return parsed?.results.orEmpty().mapNotNull { it.toSearchResponse() }
    }

    override suspend fun load(url: String): LoadResponse {
        val parsed = app.get(url, referer = "$mainUrl/").parsedSafe<ApiDetail>()
            ?: throw ErrorLoadingException("Gagal memuat detail")
        val slug = parsed.slug ?: throw ErrorLoadingException("Slug tidak ditemukan")
        val title = parsed.title ?: slug

        val poster = parsed.posterPath.toTmdb("w342")
        val backdrop = parsed.backdropPath.toTmdb("w780")
        val tags = parsed.genres.orEmpty().mapNotNull { it.name }
        val year = (parsed.releaseDate ?: parsed.firstAirDate)?.take(4)?.toIntOrNull()
        val score = parsed.voteAverage.toScore()
        val actors = parsed.cast.orEmpty().mapNotNull { cast ->
            cast.name?.let { Actor(it, cast.profilePath.toTmdb("w185")) }
        }
        val trailer = parsed.trailerUrl
        val related = loadRelated(url, slug)

        if (url.contains("/movies/")) {
            return newMovieLoadResponse(title, url, TvType.Movie, "movie/$slug") {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.year = year
                this.plot = parsed.overview
                this.tags = tags
                this.score = score
                this.duration = parsed.runtime
                this.recommendations = related
                addActors(actors)
                addTrailer(trailer)
            }
        }

        // Daftar episode tidak ada di detail series, jadi diambil per season.
        val episodes = mutableListOf<Episode>()
        parsed.seasons.orEmpty().forEach { season ->
            val number = season.seasonNumber ?: return@forEach
            val seasonDetail = app.get(
                "$mainUrl/api/series/$slug/season/$number",
                referer = "$mainUrl/",
            ).parsedSafe<ApiSeasonResponse>()?.season
            seasonDetail?.episodes.orEmpty().forEach { episode ->
                val episodeNumber = episode.episodeNumber ?: return@forEach
                episodes.add(
                    newEpisode(seriesData(slug, number, episodeNumber)) {
                        this.name = episode.name
                        this.season = number
                        this.episode = episodeNumber
                        this.posterUrl = episode.stillPath.toTmdb("w300")
                        this.description = episode.overview
                    }
                )
            }
        }

        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
            this.posterUrl = poster
            this.backgroundPosterUrl = backdrop
            this.year = year
            this.plot = parsed.overview
            this.tags = tags
            this.score = score
            this.recommendations = related
            addActors(actors)
            addTrailer(trailer)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val request = parseRequest(data) ?: return false
        val stream = fetchStream(request) ?: return false

        stream.m3u8s.orEmpty().forEach { raw ->
            // m3u8 dari API sebenarnya sudah menunjuk CDN lewat parameter url.
            val direct = raw.toDirectUrl() ?: return@forEach
            callback.invoke(
                newExtractorLink(name, name, direct, ExtractorLinkType.M3U8) {
                    this.quality = direct.streamQuality()
                    this.referer = "$WEB_URL/"
                    this.headers = mapOf("Referer" to "$WEB_URL/")
                }
            )
        }

        stream.subtitles.orEmpty().forEach { subtitle ->
            if (!isSubtitleWanted(subtitle.lang)) return@forEach
            // Terjemahan ke Indonesia dikerjakan di server Idlix, jadi URL proksi
            // harus dipakai apa adanya; membongkar parameternya justru mengambil
            // berkas asli berbahasa Inggris.
            val src = subtitle.src?.ifBlank { null } ?: return@forEach
            val href = if (src.startsWith("http")) src else "$WEB_URL$src"
            subtitleCallback.invoke(newSubtitleFile(subtitle.lang.toLanguageName(), href))
        }

        return stream.m3u8s.orEmpty().isNotEmpty()
    }

    private suspend fun loadRelated(url: String, slug: String): List<SearchResponse> {
        val path = if (url.contains("/movies/")) "$mainUrl/api/movies/$slug/related"
        else "$mainUrl/api/series/$slug/related"
        return runCatching {
            app.get(path, referer = "$mainUrl/").parsedSafe<ApiBrowseResponse>()?.data
        }.getOrNull().orEmpty().mapNotNull { it.toSearchResponse() }
    }

    /** Endpoint /api/stream sering 504/000, jadi dicoba beberapa kali. */
    private suspend fun fetchStream(request: StreamRequest): ApiStreamResponse? {
        repeat(STREAM_RETRY) {
            val parsed = runCatching {
                app.get(
                    "$WEB_URL/api/stream/${request.type}/${request.slug}",
                    params = request.params + ("lang" to "id"),
                    referer = "$WEB_URL/",
                    headers = authHeaders(),
                ).parsedSafe<ApiStreamResponse>()
            }.getOrNull()
            if (!parsed?.m3u8s.isNullOrEmpty()) return parsed
        }
        return null
    }

    /**
     * Header akun untuk request stream. Tanpa login hasilnya kosong, sehingga
     * permintaan berjalan sebagai tamu dan resolusi terbatas (720p di play-info).
     */
    private fun authHeaders(): Map<String, String> {
        val token = IdlixProvider.authToken
        if (token.isBlank()) return emptyMap()
        return mapOf(
            "Authorization" to "Bearer $token",
            "Cookie" to "access_token=$token; has_session=1; has_access=1",
        )
    }

    private fun parseRequest(data: String): StreamRequest? {
        if (data.startsWith("movie/")) {
            val slug = data.removePrefix("movie/").takeIf { it.isNotBlank() } ?: return null
            return StreamRequest("movie", slug, emptyMap())
        }
        val slug = data.substringAfter("series/", "").substringBefore("?")
        if (slug.isBlank()) return null
        val season = SEASON_PATTERN.find(data)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
        val episode = EPISODE_PATTERN.find(data)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
        return StreamRequest(
            "series",
            slug,
            mapOf("season" to season.toString(), "episode" to episode.toString()),
        )
    }

    private fun ApiItem.toSearchResponse(): SearchResponse? {
        val title = title ?: return null
        val slug = slug ?: return null
        val poster = posterPath.toTmdb("w342")
        val year = (releaseDate ?: firstAirDate)?.take(4)?.toIntOrNull()
        return when {
            contentType?.contains("movie", ignoreCase = true) == true ->
                newMovieSearchResponse(title, movieItemUrl(slug), TvType.Movie) {
                    this.posterUrl = poster
                    this.year = year
                }

            else ->
                newTvSeriesSearchResponse(title, seriesItemUrl(slug), TvType.TvSeries) {
                    this.posterUrl = poster
                    this.year = year
                }
        }
    }

    /** Terjemahkan nilai voteAverage yang bisa berupa angka maupun string. */
    private fun Any?.toScore(): Score? {
        val value = when (this) {
            is Number -> toDouble()
            is String -> toDoubleOrNull()
            else -> null
        } ?: return null
        return Score.from10(value)
    }

    private fun String?.toTmdb(size: String): String? =
        this?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/$size$it" }

    /** Ambil URL asli dari parameter url di tautan proxy Idlix. */
    private fun String.toDirectUrl(): String? {
        if (startsWith("http")) return this
        val encoded = substringAfter("url=", "").substringBefore("&")
        if (encoded.isBlank() || encoded == this) return null
        return runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrNull()
    }

    private fun String.streamQuality(): Int =
        Regex("""/(\d{3,4})\.m3u8""").find(this)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: Qualities.Unknown.value

    /** Hanya subtitle Indonesia yang dipakai. */
    private fun isSubtitleWanted(lang: String?): Boolean {
        val code = lang?.lowercase().orEmpty()
        return code.isBlank() || code.startsWith("id")
    }

    private fun String?.toLanguageName(): String = when (this?.lowercase()) {
        "id" -> "Indonesian"
        "en" -> "English"
        null, "" -> "Unknown"
        else -> this
    }

    private fun movieItemUrl(slug: String) = "$mainUrl/api/movies/$slug"

    private fun seriesItemUrl(slug: String) = "$mainUrl/api/series/$slug"

    private fun seriesData(slug: String, season: Int, episode: Int) =
        "series/$slug?season=$season&episode=$episode"

    companion object {
        const val WEB_URL = "https://idlixmovie.com"

        // Jumlah percobaan saat endpoint stream gagal (504/000).
        const val STREAM_RETRY = 3

        // Sesi akun; diisi lewat panel login di pengaturan.
        var authToken: String by PreferenceDelegate("idlix_auth_token", "")
        var authIdentifier: String by PreferenceDelegate("idlix_auth_identifier", "")
        var authUsername: String by PreferenceDelegate("idlix_auth_username", "")

        /** True bila access token akun tersimpan. */
        val isLoggedIn: Boolean get() = authToken.isNotBlank()

        private val SEASON_PATTERN = Regex("[?&]season=(\\d+)")
        private val EPISODE_PATTERN = Regex("[?&]episode=(\\d+)")
    }
}
