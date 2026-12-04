package com.rout.watch.anichin

import android.util.Base64
import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.fixUrl
import com.lagradost.cloudstream3.fixUrlNull
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Anichin (anichin.moe), situs donghua ber-tema AnimeStream.
 *
 * Katalog, pencarian, detail, dan daftar episode semuanya ada di HTML. Daftar
 * server video disimpan sebagai iframe ber-Base64 di dalam select.mirror,
 * lalu tiap server diserahkan ke extractor bawaan Cloudstream.
 */
class AnichinProvider : MainAPI() {
    override var mainUrl = "https://anichin.moe"
    override var name = "Anichin"
    override var lang = "id"
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie)
    override val hasMainPage = true
    override val hasDownloadSupport = true

    // Nilai data adalah path beserta query-nya; halaman lanjutan dibentuk di pagedUrl.
    override val mainPage = mainPageOf(
        "/" to "Rilisan Terbaru",
        "/anime/?status=&type=&order=update" to "Donghua",
        "/anime/?status=&type=Movie&order=update" to "Movie",
        "/ongoing/" to "Sedang Tayang",
        "/completed/" to "Selesai",
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val document = app.get(pagedUrl(request.data, page), referer = "$mainUrl/").document
        val items = document.select("div.listupd article.bs").mapNotNull { it.toSearchResponse() }
        val hasNext = document.selectFirst("div.hpage a.r, div.pagination a.next") != null
        return newHomePageResponse(request.name, items, hasNext = hasNext)
    }

    override suspend fun search(query: String): List<SearchResponse> =
        app.get("$mainUrl/", params = mapOf("s" to query), referer = "$mainUrl/").document
            .select("div.listupd article.bs")
            .mapNotNull { it.toSearchResponse() }

    override suspend fun load(url: String): LoadResponse {
        val document = app.get(url, referer = "$mainUrl/").document

        // Halaman episode menautkan balik ke halaman induk lewat "Semua Episode".
        val parentUrl = document.selectFirst("div.naveps .nvs.nvsc > a[href]")?.attr("href")
        if (!parentUrl.isNullOrBlank()) return loadSeries(fixUrl(parentUrl))

        val episodes = parseEpisodes(document, posterOf(document))
        return if (episodes.isEmpty()) loadSingle(url, document) else buildAnime(url, document, episodes, TvType.Anime)
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val document = app.get(data, referer = "$mainUrl/").document

        // Tiap server disimpan sebagai iframe ber-Base64 di dalam <select class="mirror">.
        val iframes = document.select("select.mirror option")
            .mapNotNull { option -> option.attr("value").toIframeSrc() }
            .plus(document.select("div.player-embed iframe").mapNotNull { it.attr("src").ifBlank { null } })
            .distinct()

        iframes.forEach { source ->
            loadExtractor(source, data, subtitleCallback, callback)
        }
        return iframes.isNotEmpty()
    }

    private suspend fun loadSeries(url: String, document: Document? = null): LoadResponse {
        val page = document ?: app.get(url, referer = "$mainUrl/").document
        return buildAnime(url, page, parseEpisodes(page, posterOf(page)), TvType.Anime)
    }

    /** Halaman tanpa daftar episode (mis. movie tunggal) diperlakukan sebagai satu episode. */
    private suspend fun loadSingle(url: String, document: Document): LoadResponse {
        val title = titleOf(document) ?: throw ErrorLoadingException("Judul tidak ditemukan")
        val episodes = listOf(newEpisode(url) { this.name = title })
        return buildAnime(url, document, episodes, TvType.AnimeMovie)
    }

    private suspend fun buildAnime(
        url: String,
        document: Document,
        episodes: List<Episode>,
        type: TvType
    ): LoadResponse {
        val title = titleOf(document) ?: throw ErrorLoadingException("Judul tidak ditemukan")
        return newAnimeLoadResponse(title, url, type) {
            this.posterUrl = posterOf(document)
            this.plot = plotOf(document)
            this.tags = tagsOf(document)
            addEpisodes(DubStatus.Subbed, episodes)
        }
    }

    private fun parseEpisodes(document: Document, poster: String?): List<Episode> =
        document.select("div.eplister ul li a[href]").mapNotNull { link ->
            val href = fixUrlNull(link.attr("href")) ?: return@mapNotNull null
            // Nomor episode kadang menempel teks seperti "237 END", jadi diambil angkanya saja.
            val number = link.selectFirst(".epl-num")?.text()?.filter { it.isDigit() }?.toIntOrNull()
            newEpisode(href) {
                this.name = link.selectFirst(".epl-title")?.text()?.trim()?.ifBlank { null }
                    ?: "Episode $number"
                this.episode = number
                this.posterUrl = poster
            }
        }

    private fun Element.toSearchResponse(): AnimeSearchResponse? {
        val link = selectFirst("div.bsx > a.tip")
            ?: selectFirst("a.tip")
            ?: selectFirst("h4 a.series")
            ?: selectFirst("a.series")
            ?: return null
        val href = fixUrlNull(link.attr("href")) ?: return null
        val title = link.attr("title").ifBlank { selectFirst(".tt h2")?.text().orEmpty() }.trim()
        if (title.isBlank()) return null

        val poster = selectFirst("img.ts-post-image")?.attr("src")?.ifBlank { null }
        return newAnimeSearchResponse(title, href, selectFirst(".typez").toTvType()) {
            this.posterUrl = poster
        }
    }

    private fun Element?.toTvType(): TvType =
        if (this?.text()?.contains("Movie", ignoreCase = true) == true) TvType.AnimeMovie else TvType.Anime

    private fun String.toIframeSrc(): String? {
        if (isBlank()) return null
        val decoded = runCatching { String(Base64.decode(this, Base64.DEFAULT)) }.getOrNull()
            ?: return null
        return IFRAME_SRC.find(decoded)?.groupValues?.getOrNull(1)
    }

    private fun titleOf(document: Document): String? =
        document.selectFirst(".entry-title")?.text()?.trim()?.ifBlank { null }

    private fun posterOf(document: Document): String? =
        document.selectFirst("div.bigcontent .thumb img")?.attr("src")?.ifBlank { null }
            ?: document.selectFirst("img.ts-post-image")?.attr("src")?.ifBlank { null }
            ?: document.selectFirst("meta[property=og:image]")?.attr("content")?.ifBlank { null }

    private fun plotOf(document: Document): String? =
        document.selectFirst("div.bigcontent .infox .desc")?.text()?.trim()?.ifBlank { null }
            ?: document.selectFirst("div.bigcontent .mindesc")?.text()?.trim()?.ifBlank { null }

    private fun tagsOf(document: Document): List<String> =
        document.select("div.genxed a[href^=/genres/]").mapNotNull { it.text().trim().ifBlank { null } }

    /** Arsip /anime/ memakai ?page=N, arsip WordPress lain memakai /page/N/. */
    private fun pagedUrl(data: String, page: Int): String {
        if (page <= 1) return "$mainUrl$data"
        if (data.contains("/anime")) return "$mainUrl$data&page=$page"
        if (data == "/") return "$mainUrl/page/$page/"
        val path = data.substringBefore("?")
        val query = data.substringAfter("?", "")
        val suffix = if (query.isBlank()) "" else "?$query"
        return "$mainUrl$path/page/$page/$suffix"
    }

    private companion object {
        val IFRAME_SRC = Regex("""src="([^"]+)"""")
    }
}
