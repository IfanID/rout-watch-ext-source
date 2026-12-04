package com.rout.watch.oppadrama

import android.util.Base64
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.fixUrl
import com.lagradost.cloudstream3.fixUrlNull
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Oppadrama (oppa.biz), situs drama Korea bergaya WordPress.
 *
 * Situs aslinya hanya dilayani dari satu alamat IP dan domain oppa.biz selalu
 * mengalihkan ke sana. Setiap request wajib membawa cookie penanda manusia,
 * kalau tidak akan dijawab halaman "Verifying your browser". Tautan putarnya
 * diambil dari API player vid.oppadrama.cc, sedangkan tautan unduhan
 * diserahkan ke extractor bawaan Cloudstream.
 */
class OppadramaProvider : MainAPI() {
    // Domain oppa.biz me-redirect lintas-host ke IP ini, dan redirect itu membuang
    // header Cookie, jadi alamat IP dipakai langsung.
    override var mainUrl = ORIGIN
    override var name = "Oppadrama"
    override var lang = "id"
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)
    override val hasMainPage = true

    // Nilai data adalah path beserta query-nya; halaman lanjutan dibentuk di pagedUrl.
    override val mainPage = mainPageOf(
        "/" to "Episode Terbaru",
        "/series/?status=Ongoing&type=&order=update" to "Sedang Tayang",
        "/series/?country[]=south-korea&status=&type=Drama&order=update" to "Drama Korea",
        "/series/?type=Movie&order=update" to "Film",
        "/series/?type=TV+Show&order=update" to "Variety",
        "/series/?status=Completed&type=Drama&order=update" to "Selesai",
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val document = app.get(pagedUrl(request.data, page), headers = HUMAN_HEADERS).document
        val items = document.select("div.listupd article.bs").mapNotNull { it.toSearchResponse() }
        val hasNext = document.selectFirst("div.hpage a.r, div.pagination a.next") != null
        return newHomePageResponse(request.name, items, hasNext = hasNext)
    }

    override suspend fun search(query: String): List<SearchResponse> =
        app.get("$ORIGIN/", params = mapOf("s" to query), headers = HUMAN_HEADERS).document
            .select("div.listupd article.bs")
            .mapNotNull { it.toSearchResponse() }

    override suspend fun load(url: String): LoadResponse {
        val document = app.get(url, headers = HUMAN_HEADERS).document

        // Halaman episode menautkan balik ke halaman induk lewat "Semua Episode".
        val parentUrl = document.selectFirst("div.naveps .nvs.nvsc > a[href]")?.attr("href")
        if (!parentUrl.isNullOrBlank()) return loadSeries(fixUrl(parentUrl))

        return if (document.selectFirst("div.eplister") != null) {
            loadSeries(url, document)
        } else {
            loadMovie(url, document)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val document = app.get(data, headers = HUMAN_HEADERS).document
        var found = false

        playerFileCodes(document).forEach { fileCode ->
            val streamUrl = fetchStreamUrl(fileCode) ?: return@forEach
            found = true
            callback.invoke(
                newExtractorLink(name, "Vidara", streamUrl, ExtractorLinkType.M3U8) {
                    this.referer = "$ORIGIN/"
                }
            )
        }

        // Tautan hoster (Buzzheavier, DataNodes, dan sejenisnya) lewat extractor bawaan.
        document.select("div.dlbox ul li .e a[href]").forEach { anchor ->
            val href = anchor.attr("href")
            if (!href.startsWith("http")) return@forEach
            found = true
            loadExtractor(href, "$ORIGIN/", subtitleCallback, callback)
        }

        return found
    }

    private suspend fun loadSeries(url: String, document: Document? = null): LoadResponse {
        val page = document ?: app.get(url, headers = HUMAN_HEADERS).document
        val poster = posterOf(page)
        val title = titleOf(page) ?: throw ErrorLoadingException("Judul tidak ditemukan")
        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, parseEpisodes(page, poster)) {
            this.posterUrl = poster
            this.plot = plotOf(page)
            this.tags = tagsOf(page)
        }
    }

    private suspend fun loadMovie(url: String, document: Document): LoadResponse {
        val title = titleOf(document) ?: throw ErrorLoadingException("Judul tidak ditemukan")
        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = posterOf(document)
            this.plot = plotOf(document)
            this.tags = tagsOf(document)
        }
    }

    private fun parseEpisodes(document: Document, poster: String?): List<Episode> =
        document.select("div.eplister ul li a[href]").mapNotNull { link ->
            val href = fixUrlNull(link.attr("href")) ?: return@mapNotNull null
            val number = link.selectFirst(".epl-num")?.text()?.filter { it.isDigit() }?.toIntOrNull()
            newEpisode(href) {
                this.name = link.selectFirst(".epl-title")?.text()?.trim()?.ifBlank { null }
                    ?: "Episode $number"
                this.episode = number
                this.posterUrl = poster
            }
        }

    /** Kode player diambil dari iframe utama dan dari daftar mirror yang ter-encode Base64. */
    private fun playerFileCodes(document: Document): List<String> {
        val codes = linkedSetOf<String>()

        document.selectFirst("div.player-embed iframe[src]")?.attr("src")
            ?.let { source -> FILE_CODE.find(source)?.groupValues?.getOrNull(1)?.let(codes::add) }

        document.select("select.mirror option[value]").forEach { option ->
            val html = decodeBase64(option.attr("value")) ?: return@forEach
            IFRAME_SRC.findAll(html).forEach { match ->
                FILE_CODE.find(match.groupValues[1])?.groupValues?.getOrNull(1)?.let(codes::add)
            }
        }

        return codes.toList()
    }

    /**
     * API player mengembalikan m3u8. Token di dalamnya terikat IP pemanggil dan
     * berumur pendek, jadi URL harus diambil baru setiap kali diputar.
     */
    private suspend fun fetchStreamUrl(fileCode: String): String? = runCatching {
        app.post(
            "$PLAYER_URL/api/stream",
            json = mapOf("filecode" to fileCode, "device" to "web"),
        ).parsedSafe<OppadramaStreamResponse>()?.streamingUrl?.ifBlank { null }
    }.getOrNull()

    private fun decodeBase64(value: String): String? {
        if (value.isBlank()) return null
        return runCatching { String(Base64.decode(value, Base64.DEFAULT)) }.getOrNull()
    }

    private fun Element.toSearchResponse(): SearchResponse? {
        val link = selectFirst("div.bsx > a.tip") ?: selectFirst("a.tip") ?: return null
        val href = fixUrlNull(link.attr("href")) ?: return null
        val title = link.attr("title").ifBlank { selectFirst(".tt h2")?.text().orEmpty() }.trim()
        if (title.isBlank()) return null

        val poster = selectFirst("img.ts-post-image")?.attr("src")?.ifBlank { null }
        val isMovie = selectFirst("span.epx")?.text()?.contains("Movie", ignoreCase = true) == true
        return if (isMovie) {
            newMovieSearchResponse(title, href, TvType.Movie) { this.posterUrl = poster }
        } else {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) { this.posterUrl = poster }
        }
    }

    private fun titleOf(document: Document): String? =
        document.selectFirst("h1.entry-title")?.text()?.trim()?.ifBlank { null }

    private fun posterOf(document: Document): String? =
        document.selectFirst("div.thumb img")?.attr("src")?.ifBlank { null }
            ?: document.selectFirst("img.ts-post-image")?.attr("src")?.ifBlank { null }
            ?: document.selectFirst("meta[property=og:image]")?.attr("content")?.ifBlank { null }

    private fun plotOf(document: Document): String? =
        document.selectFirst("div.bigcontent .desc")?.text()?.trim()?.ifBlank { null }
            ?: document.selectFirst("div.bigcontent .mindesc")?.text()?.trim()?.ifBlank { null }

    private fun tagsOf(document: Document): List<String> =
        document.select("div.genxed a").mapNotNull { it.text().trim().ifBlank { null } }

    /** Halaman beranda memakai /page/N/; arsip /series/ dan /az-lists/ memakai path/N/. */
    private fun pagedUrl(pathAndQuery: String, page: Int): String {
        if (page <= 1) return "$ORIGIN$pathAndQuery"
        if (pathAndQuery == "/") return "$ORIGIN/page/$page/"
        val path = pathAndQuery.substringBefore("?")
        val query = pathAndQuery.substringAfter("?", "")
        val suffix = if (query.isBlank()) "" else "?$query"
        return "$ORIGIN$path/page/$page/$suffix"
    }

    private companion object {
        const val ORIGIN = "http://212.86.121.175"
        const val PLAYER_URL = "https://vid.oppadrama.cc"

        // Tanpa cookie ini origin menjawab halaman "Verifying your browser".
        val HUMAN_HEADERS = mapOf("Cookie" to "user_is_human=true")

        val FILE_CODE = Regex("""vid\.oppadrama\.cc/e/([A-Za-z0-9]+)""")
        val IFRAME_SRC = Regex("""src="([^"]+)"""")
    }
}
