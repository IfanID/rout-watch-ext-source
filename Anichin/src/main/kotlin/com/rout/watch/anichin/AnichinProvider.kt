package com.rout.watch.anichin

import android.util.Base64
import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageList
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
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.nodes.Element

/**
 * Anichin (anichin.moe), donghua subtitle Indonesia bertema AnimeStream.
 *
 * Beranda memuat blok "Rilisan Terbaru" dan blok "Rekomendasi" yang dipecah
 * per genre. Halaman episode tidak memuat daftar episode; daftar itu ada di
 * halaman series yang ditunjuk breadcrumb. Server video diserahkan ke
 * extractor bawaan Cloudstream, dengan pembungkus Dailymotion ditangani sendiri.
 *
 * Pola pengambilan embed dan pembungkus Dailymotion mengikuti repo MIT
 * rigaz29/cloudstream-sub-indo (Copyright (c) 2026 ExtremeBoy).
 */
class AnichinProvider : MainAPI() {
    override var mainUrl = "https://anichin.moe"
    override var name = "Anichin"
    override var lang = "id"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie)

    override val mainPage = mainPageOf(
        "" to "Rilisan Terbaru",
        RECOMMENDED to "Rekomendasi",
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (request.data == RECOMMENDED) {
            // Blok rekomendasi hanya ada di beranda dan tidak punya halaman lanjutan.
            if (page > 1) return newHomePageResponse(emptyList<HomePageList>(), hasNext = false)
            val home = app.get(mainUrl).document
            val gen = home.selectFirst(".series-gen")
                ?: return newHomePageResponse(emptyList<HomePageList>(), hasNext = false)
            // Satu tab nav per genre (#series-<id>), isinya satu wadah ber-id sama.
            val rows = gen.select("ul.nav-tabs a[href^=#]").mapNotNull { tab ->
                val pane = gen.getElementById(tab.attr("href").removePrefix("#")) ?: return@mapNotNull null
                val items = pane.select("article.bs").mapNotNull { it.toSearchResponse() }
                if (items.isEmpty()) null
                else HomePageList("${request.name}: ${tab.text().trim()}", items)
            }
            return newHomePageResponse(rows, hasNext = false)
        }

        // Rilisan terbaru ada di beranda; arsipnya di /anime/ dengan ?page=N.
        val url = if (page <= 1) mainUrl else "$mainUrl/anime/?order=update&page=$page"
        val document = app.get(url).document
        // Blok "Rilisan Terbaru" memakai .listupd.normal; arsip cukup .listupd.
        val cards = document.select(".listupd.normal article.bs")
            .ifEmpty { document.select("div.listupd article.bs") }
        val items = cards.mapNotNull { it.toSearchResponse() }.distinctBy { it.url }
        return newHomePageResponse(request.name, items, hasNext = items.isNotEmpty())
    }

    override suspend fun search(query: String): List<SearchResponse> =
        app.get(mainUrl, params = mapOf("s" to query)).document
            .select("div.listupd article.bs")
            .mapNotNull { it.toSearchResponse() }
            .distinctBy { it.url }

    override suspend fun load(url: String): LoadResponse {
        val document = app.get(url).document

        // Halaman episode tidak punya daftar episode; breadcrumb item kedua menunjuk series.
        val crumbs = document.select("div[itemtype*=BreadcrumbList] a[itemprop=item]")
        val seriesUrl = crumbs.getOrNull(1)?.attr("href")?.let { fixUrl(it) }
        val hasEplister = document.selectFirst("div.eplister") != null

        val page = if (!hasEplister && !seriesUrl.isNullOrBlank() && seriesUrl != url) {
            app.get(seriesUrl).document
        } else {
            document
        }

        val title = page.selectFirst("h1.entry-title")?.text()?.trim()?.ifBlank { null }
            ?: crumbs.getOrNull(1)?.text()?.trim()?.ifBlank { null }
            ?: throw ErrorLoadingException("Judul tidak ditemukan")

        val poster = page.selectFirst("div.thumb img")?.imageUrl()
            ?: page.selectFirst("meta[property=og:image]")?.attr("content")?.let { fixUrl(it) }

        val tags = page.select("div.genxed a").mapNotNull { it.text().trim().ifBlank { null } }
        val plot = page.select("div.desc p, div.bigcontent p").text().trim().ifBlank { null }

        val episodes = page.select("div.eplister ul li a").mapNotNull { link ->
            val href = fixUrlNull(link.attr("href")) ?: return@mapNotNull null
            newEpisode(href) {
                this.name = link.selectFirst(".epl-title")?.text()?.trim()?.ifBlank { null }
                this.episode = link.selectFirst(".epl-num")?.text()?.filter { it.isDigit() }?.toIntOrNull()
                this.posterUrl = poster
            }
        }

        if (episodes.isEmpty()) {
            return newMovieLoadResponse(title, url, TvType.AnimeMovie, url) {
                this.posterUrl = poster
                this.posterHeaders = imageHeaders()
                this.plot = plot
                this.tags = tags
            }
        }

        return newAnimeLoadResponse(title, url, TvType.Anime) {
            this.posterUrl = poster
            this.posterHeaders = imageHeaders()
            this.plot = plot
            this.tags = tags
            addEpisodes(DubStatus.Subbed, episodes)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val document = app.get(data, referer = "$mainUrl/").document

        // Kumpulkan setiap server sekali: iframe utama dan pilihan mirror ber-Base64.
        val embeds = linkedSetOf<String>()
        document.select("#embed_holder iframe[src], .player-embed iframe[src], #pembed iframe[src]").forEach { iframe ->
            iframe.attr("src").trim().ifBlank { null }?.let(embeds::add)
        }
        document.select("select.mirror option[value]").forEach { option ->
            decodeEmbed(option.attr("value"))?.let(embeds::add)
        }

        if (embeds.isEmpty()) return false

        embeds.forEach { embed -> extract(embed, data, subtitleCallback, callback) }
        return true
    }

    private suspend fun extract(
        url: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val full = if (url.startsWith("//")) "https:$url" else url
        // Dailymotion di balik pembungkus (player.nunadrama.sbs): ambil id videonya.
        if (full.contains("nunadrama") || full.contains("geo.dailymotion.com")) {
            val id = Regex("""video=([A-Za-z0-9]+)""").find(full)?.groupValues?.getOrNull(1)
            if (id != null) loadExtractor("https://www.dailymotion.com/embed/video/$id", referer, subtitleCallback, callback)
            return
        }

        // Server yang tidak tercakup extractor bawaan (abyss, embedorigin,
        // morencius) dibongkar di PlayerResolvers; sisanya diserahkan ke
        // loadExtractor.
        val resolved = PlayerResolvers.resolve(full, "$mainUrl/", mapOf("User-Agent" to BROWSER_UA))
        if (resolved.isNotEmpty()) {
            resolved.forEach { stream ->
                callback.invoke(
                    newExtractorLink(name, stream.label, stream.url, stream.type) {
                        this.referer = stream.referer
                        this.quality = stream.quality
                    }
                )
            }
            return
        }

        loadExtractor(full, referer, subtitleCallback, callback)
    }

    private fun Element.toSearchResponse(): AnimeSearchResponse? {
        val link = selectFirst("div.bsx > a.tip") ?: selectFirst("a.tip") ?: return null
        val href = fixUrlNull(link.attr("href")) ?: return null
        // .tt memuat nama series sebagai teks langsung, h2 berisi judul episode.
        val title = selectFirst(".tt")?.ownText()?.trim()?.ifBlank { null }
            ?: selectFirst(".tt h2")?.text()?.trim()?.ifBlank { null }
            ?: link.attr("title").trim().ifBlank { null }
            ?: return null

        val poster = selectFirst(".limit img")?.imageUrl()
        val isMovie = selectFirst(".typez")?.text()?.contains("Movie", ignoreCase = true) == true

        return newAnimeSearchResponse(title, href, if (isMovie) TvType.AnimeMovie else TvType.Anime) {
            this.posterUrl = poster
            this.posterHeaders = imageHeaders()
        }
    }

    /** Gambar kartu memakai data-src (lazy) lalu src; URL-nya dirapikan ke absolut. */
    private fun Element.imageUrl(): String? =
        (attr("data-src").ifBlank { null } ?: attr("src").ifBlank { null })?.let { fixUrl(it) }

    /** Ambil src iframe dari nilai mirror; nilai bisa Base64 atau URL langsung. */
    private fun decodeEmbed(value: String): String? {
        if (value.isBlank()) return null
        if (value.startsWith("http://") || value.startsWith("https://")) return value

        val decoded = runCatching { String(Base64.decode(value, Base64.DEFAULT)) }.getOrNull() ?: return null
        return IFRAME_SRC.find(decoded)?.groupValues?.getOrNull(1)?.trim()?.ifBlank { null }
            ?: HTTP_URL.find(decoded)?.value
    }

    // Gambar /wp-content/uploads menolak request tanpa Referer situs dan User-Agent browser.
    private fun imageHeaders() = mapOf("Referer" to "$mainUrl/", "User-Agent" to BROWSER_UA)

    private companion object {
        const val RECOMMENDED = "rekomendasi"
        const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Mobile Safari/537.36"

        val IFRAME_SRC = Regex("""src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val HTTP_URL = Regex("""https?://[^\s"'<>]+""")
    }
}
