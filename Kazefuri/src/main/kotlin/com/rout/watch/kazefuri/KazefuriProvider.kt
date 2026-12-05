package com.rout.watch.kazefuri

import android.util.Base64
import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.DubStatus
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
import com.lagradost.cloudstream3.utils.PreferenceDelegate
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.nodes.Element

class KazefuriProvider : MainAPI() {
    override var mainUrl = "https://sv4.kazefuri.cloud"
    override var name = "Kazefuri"
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie)
    override var lang = "id"

    override val hasMainPage = true
    override val hasDownloadSupport = true

    override val mainPage = mainPageOf(
        "" to "Series Terbaru",
        "today" to "Terpopuler Hari Ini",
        "popular" to "Populer",
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (request.data.isNotBlank()) {
            // Daftar populer hanya ada di beranda dan tidak punya halaman lanjutan.
            if (page > 1) return newHomePageResponse(request.name, emptyList(), hasNext = false)
            val home = app.get(mainUrl).document
            val items = when (request.data) {
                "today" -> home.selectFirst("div.releases.hothome")?.nextElementSibling()
                    ?.select("article.bs")
                    ?.mapNotNull { it.toSearchResponse() }
                    .orEmpty()
                // Rentang "Populer" dipilih pengguna di pengaturan plugin.
                "popular" -> home.select("div.wpop-$popularRange li")
                    .mapNotNull { it.toSearchResponse() }
                else -> emptyList()
            }
            return newHomePageResponse(request.name, items, hasNext = false)
        }

        // Arsip series pakai urutan "Latest Update" (order=update) dan halaman lewat ?page=N.
        // Catatan: /anime/page/N/ tidak berfungsi di situs ini (selalu mengembalikan halaman 1).
        val url = if (page <= 1) "$mainUrl/anime/?order=update"
        else "$mainUrl/anime/?order=update&page=$page"
        val items = app.get(url).document
            .select("div.listupd article.bs")
            .mapNotNull { it.toSearchResponse() }
        return newHomePageResponse(request.name, items, hasNext = items.isNotEmpty())
    }

    override suspend fun search(query: String): List<SearchResponse> {
        return app.get("$mainUrl/", params = mapOf("s" to query)).document
            .select("div.listupd article.bs")
            .mapNotNull { it.toSearchResponse() }
    }

    override suspend fun load(url: String): LoadResponse = loadPage(url, allowRedirect = true)

    private suspend fun loadPage(url: String, allowRedirect: Boolean): LoadResponse {
        val document = app.get(url).document

        val title = document.selectFirst("h1.entry-title")?.text()?.trim()
            ?: throw ErrorLoadingException("Judul tidak ditemukan")

        val posterUrl = document.selectFirst("div.thumb img")?.attr("src")
            ?: document.selectFirst("div.bigcover img")?.attr("src")

        val tags = document.select("div.genxed a").map { it.text() }

        val episodes = document.select("div.eplister ul li a").mapNotNull { element ->
            val href = fixUrlNull(element.attr("href")) ?: return@mapNotNull null
            newEpisode(href) {
                this.name = element.selectFirst(".epl-title")?.text()?.trim()
                this.episode = element.selectFirst(".epl-num")?.text()?.toIntOrNull()
                this.posterUrl = posterUrl
            }
        }

        // Halaman episode tanpa daftar episode (mis. dari "Terpopuler Hari Ini");
        // lanjut ke halaman series-nya supaya daftar episode tetap utuh.
        if (episodes.isEmpty() && allowRedirect) {
            val seriesUrl = document.selectFirst("span.year > a")?.attr("href")
            if (!seriesUrl.isNullOrBlank()) {
                val fixed = fixUrl(seriesUrl)
                if (fixed != url) return loadPage(fixed, allowRedirect = false)
            }
        }

        return newAnimeLoadResponse(title, url, TvType.Anime) {
            this.posterUrl = posterUrl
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
        val document = app.get(data).document

        // Tiap server disimpan sebagai iframe ber-base64 di dalam <select class="mirror">.
        val iframes = document.select("select.mirror option")
            .mapNotNull { option -> option.attr("value").toIframeSrc() }
            .plus(document.select("div.player-embed iframe").mapNotNull { it.attr("src").ifBlank { null } })
            .distinct()

        iframes.forEach { src ->
            if (extract(src, data, subtitleCallback, callback)) return@forEach
            loadExtractor(src, data, subtitleCallback, callback)
        }
        return iframes.isNotEmpty()
    }

    /**
     * Server yang tidak tercakup extractor bawaan ditangani lebih dulu:
     * pembungkus Dailymotion (nunadrama/geo/go) dialihkan ke embed Dailymotion,
     * sedangkan morencius dan rmb.anichin.bio dibongkar langsung. Mengembalikan
     * true bila [src] sudah selesai ditangani.
     */
    private suspend fun extract(
        src: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        if (PlayerResolvers.isDailymotionWrapper(src)) {
            val embed = PlayerResolvers.dailymotionEmbed(src) ?: return false
            loadExtractor(embed, referer, subtitleCallback, callback)
            return true
        }

        val resolved = PlayerResolvers.resolve(src, "$mainUrl/", mapOf("User-Agent" to BROWSER_UA))
        if (resolved.isEmpty()) return false

        resolved.forEach { stream ->
            callback.invoke(
                newExtractorLink(name, stream.label, stream.url, stream.type) {
                    this.referer = stream.referer
                    this.quality = stream.quality
                }
            )
        }
        return true
    }

    private fun Element.toSearchResponse(): AnimeSearchResponse? {
        // Kartu "Terbaru" memakai a.tip. Kartu populer punya dua a.series:
        // pembungkus gambar (tanpa teks) dan link judul di dalam h4.
        val link = this.selectFirst("a.tip")
            ?: this.selectFirst("h4 a.series")
            ?: this.selectFirst("a.series")
            ?: return null
        val href = fixUrlNull(link.attr("href")) ?: return null
        val title = link.attr("title").ifBlank { link.text() }.trim()
        if (title.isBlank()) return null

        return newAnimeSearchResponse(title, href, this.selectFirst(".typez").toTvType()) {
            this.posterUrl = this@toSearchResponse.selectFirst("img")?.attr("src")
        }
    }

    private fun String.toIframeSrc(): String? {
        if (isBlank()) return null
        val decoded = try {
            String(Base64.decode(this, Base64.DEFAULT))
        } catch (_: IllegalArgumentException) {
            return null
        }
        return IFRAME_SRC.find(decoded)?.groupValues?.get(1)
    }

    private fun Element?.toTvType(): TvType =
        if (this?.text()?.contains("Movie", ignoreCase = true) == true) TvType.AnimeMovie else TvType.Anime

    companion object {
        /** Rentang daftar "Populer", nilainya cocok dengan kelas div.wpop-<range> di beranda. */
        val POPULAR_RANGES = listOf("weekly", "monthly", "alltime")
        val POPULAR_LABELS = arrayOf("Mingguan", "Bulanan", "Sepanjang Waktu")

        // Dipilih lewat pengaturan plugin (tombol gear di beranda).
        var popularRange: String by PreferenceDelegate("kazefuri_popular_range", "weekly")

        // UA browser untuk permintaan ke host embed yang menolak klien kosong.
        private const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Mobile Safari/537.36"

        private val IFRAME_SRC = Regex("""src="([^"]+)"""")
    }
}
