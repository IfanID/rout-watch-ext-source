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
 * mengalihkan ke sana. Setiap request wajib membawa cookie penanda manusia dan
 * User-Agent browser; tanpa UA itu server menjawab "Access Denied." sehingga
 * halaman tanpa player dianggap tidak punya tautan. Tautan putarnya diambil
 * dari API player vid.oppadrama.cc atau dibongkar dari player morencius.com,
 * sedangkan host lain dan tautan unduhan diserahkan ke extractor bawaan
 * Cloudstream.
 */
class OppadramaProvider : MainAPI() {
    // Domain oppa.biz me-redirect lintas-host ke IP ini, dan redirect itu membuang
    // header Cookie, jadi alamat IP dipakai langsung.
    override var mainUrl = ORIGIN
    override var name = "Oppadrama"
    override var lang = "id"
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)
    override val hasMainPage = true

    // Urutan mengikuti menu kategori di situs.
    override val mainPage = mainPageOf(
        "/" to "Episode Terbaru",
        "/series/?status=Ongoing&type=&order=update" to "Sedang Tayang",
        "/series/?status=&type=Drama&order=update" to "Drama",
        "/series/?country[]=south-korea&status=&type=Drama&order=update" to "Drama Korea",
        "/series/?country[]=china&type=Drama&order=update" to "Drama China",
        "/series/?country[]=thailand&status=&type=Drama&order=update" to "Drama Thailand",
        "/series/?country[]=japan&type=Drama&order=update" to "Drama Jepang",
        "/series/?country[]=taiwan&status=&type=Drama&order=update" to "Drama Taiwan",
        "/series/?country[]=philippines&type=Drama&order=update" to "Drama Filipina",
        "/series/?country[]=usa&type=Drama&order=update" to "Series Barat",
        "/network/netflix/" to "Netflix",
        "/series/?type=Movie&order=update" to "Film",
        "/series/?country[]=south-korea&status=&type=Movie&order=update" to "Film Korea",
        "/series/?country[]=china&type=Movie&order=update" to "Film China",
        "/series/?country[]=hong-kong&type=Movie&order=update" to "Film Hong Kong",
        "/series/?country[]=thailand&status=&type=Movie&order=update" to "Film Thailand",
        "/series/?country[]=japan&type=Movie&order=update" to "Film Jepang",
        "/series/?country[]=taiwan&status=&type=Movie&order=update" to "Film Taiwan",
        "/series/?country[]=philippines&type=Movie&order=update" to "Film Filipina",
        "/series/?country[]=india&status=&type=Movie&order=update" to "Film India",
        "/series/?country[]=united-states&status=&type=Movie&order=update" to "Film Barat",
        "/series/?type=TV+Show&order=update" to "Variety Show",
        "/series/?genre[0]=animation&type=&order=update" to "Animasi",
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val document = app.get(pagedUrl(request.data, page), headers = HUMAN_HEADERS).document
        val items = document.select("div.listupd article.bs").mapNotNull { it.toSearchResponse() }
        return newHomePageResponse(request.name, items, hasNext = hasNextPage(document, page))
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

        // Setiap embed dicoba sekali: iframe utama dan server mirror (Base64) digabung.
        for (source in playerSources(document)) {
            if (handleSource(source, subtitleCallback, callback)) found = true
        }

        // Tautan hoster (IceFile, Buzzheavier, dan sejenisnya) juga lewat extractor bawaan.
        document.select("div.dlbox ul li .e a[href]").forEach { anchor ->
            val href = anchor.attr("href")
            if (!href.startsWith("http")) return@forEach
            if (runCatching { loadExtractor(href, "$ORIGIN/", subtitleCallback, callback) }.getOrDefault(false)) {
                found = true
            }
        }

        return found
    }

    /**
     * Satu sumber player diproses berurutan: API vid.oppadrama.cc, player
     * morencius, player abyss, player gdriveplayer, player embedorigin, lalu
     * extractor bawaan Cloudstream. Mengembalikan true bila ada tautan yang
     * benar-benar dikirim ke [callback].
     */
    private suspend fun handleSource(
        source: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        FILE_CODE.find(source)?.groupValues?.getOrNull(1)?.let { fileCode ->
            fetchStreamUrl(fileCode)?.let { streamUrl ->
                callback.invoke(
                    newExtractorLink(name, "Oppadrama", streamUrl, ExtractorLinkType.M3U8) {
                        this.referer = "$ORIGIN/"
                    }
                )
                return true
            }
        }

        if (MORENCIUS_URL.containsMatchIn(source) && playMorencius(source, callback)) return true

        if (Abyss.matches(source) && playAbyss(source, callback)) return true

        if (GDRIVEPLAYER_URL.containsMatchIn(source) && playGdriveplayer(source, callback)) return true

        if (EMBEDORIGIN_URL.containsMatchIn(source) && playEmbedorigin(source, callback)) return true

        // Sisa server (embedorigin.cc dan sejenisnya) diserahkan ke extractor bawaan.
        return runCatching { loadExtractor(source, "$ORIGIN/", subtitleCallback, callback) }
            .getOrDefault(false)
    }

    /**
     * Server abyss menyimpan tautan putar di halaman embed; tautan itu lalu
     * diubah menjadi rute `/sora/` yang butuh Referer halaman player dan tidak
     * boleh membawa header Origin.
     */
    private suspend fun playAbyss(url: String, callback: (ExtractorLink) -> Unit): Boolean {
        val streams = Abyss.resolve(url, HUMAN_HEADERS)
        if (streams.isEmpty()) return false

        streams.forEach { stream ->
            callback.invoke(
                newExtractorLink(name, "Abyss", stream.url, ExtractorLinkType.VIDEO) {
                    this.referer = Abyss.REFERER
                    this.quality = stream.quality
                }
            )
        }
        return true
    }

    /**
     * gdriveplayer.to menyembunyikan tautan putar di balik skrip terobfuskasi:
     * kunci pendek dan payload Base64 di-XOR byte-per-byte. Hasil dekodenya
     * memuat nilai `HLS` menuju playlist m3u8 di host yang sama.
     */
    private suspend fun playGdriveplayer(url: String, callback: (ExtractorLink) -> Unit): Boolean {
        val html = runCatching {
            app.get(url, headers = HUMAN_HEADERS, referer = "$ORIGIN/").text
        }.getOrNull() ?: return false

        val script = decodeGdriveScript(html) ?: return false
        val hls = GDRIVE_HLS.find(script)?.groupValues?.getOrNull(1) ?: return false
        val streamUrl = if (hls.startsWith("http")) hls else "$GDRIVEPLAYER_ORIGIN/$hls"

        callback.invoke(
            newExtractorLink(name, "GDrivePlayer", streamUrl, ExtractorLinkType.M3U8) {
                this.referer = "$GDRIVEPLAYER_ORIGIN/"
            }
        )
        return true
    }

    /** Bongkar skrip XOR gdriveplayer: key dan payload Base64 diambil dari atributnya. */
    private fun decodeGdriveScript(html: String): String? {
        val packed = GDRIVE_PACKED.find(html) ?: return null
        val key = packed.groupValues[1].toByteArray(Charsets.ISO_8859_1)
        val payload = runCatching { Base64.decode(packed.groupValues[2], Base64.DEFAULT) }.getOrNull()
            ?: return null
        if (key.isEmpty()) return null

        val output = StringBuilder(payload.size)
        for (index in payload.indices) {
            val value = (payload[index].toInt() and 0xff) xor (key[index % key.size].toInt() and 0xff)
            output.append(value.toChar())
        }
        return output.toString()
    }

    /**
     * embedorigin.cc (label "Origin") memakai API JSON: halaman `/e/<kode>`
     * meminta playlist ke `app/v1/play/<kode>?embed=1&ref=<domain pemanggil>`.
     * Parameter `ref` wajib; tanpa itu server membalas 403 "Video embed
     * restricted for this domain". Referer header tidak berpengaruh.
     */
    private suspend fun playEmbedorigin(url: String, callback: (ExtractorLink) -> Unit): Boolean {
        val code = EMBEDORIGIN_URL.find(url)?.groupValues?.getOrNull(1) ?: return false
        val playUrl = "https://$EMBEDORIGIN_HOST/app/v1/play/$code?embed=1&ref=$ORIGIN/"

        val response = runCatching {
            app.get(
                playUrl,
                headers = HUMAN_HEADERS,
                referer = "https://$EMBEDORIGIN_HOST/",
            ).parsedSafe<EmbedoriginPlayResponse>()
        }.getOrNull() ?: return false

        val hls = response.hls?.ifBlank { null }
        val streamUrl = hls ?: response.mp4?.ifBlank { null } ?: return false
        val type = if (hls != null) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO

        callback.invoke(
            newExtractorLink(name, "Origin", streamUrl, type) {
                this.referer = "https://$EMBEDORIGIN_HOST/"
            }
        )
        return true
    }

    /**
     * morencius.com menyimpan konfigurasi player di dalam JavaScript terpack
     * (packer Dean Edwards). String itu dibongkar lebih dulu, lalu URL m3u8
     * diambil dari objek `links` sesuai urutan pilihan player di situs.
     *
     * Halaman player hanya dilayani bila Referer mengarah ke situs Oppadrama;
     * bila tidak, server mengalihkan ke halaman iklan "EarnVids".
     */
    private suspend fun playMorencius(url: String, callback: (ExtractorLink) -> Unit): Boolean {
        val html = runCatching {
            app.get(url, headers = HUMAN_HEADERS, referer = "$ORIGIN/").text
        }.getOrNull() ?: return false

        val packed = PACKED_JS.find(html) ?: return false
        val payload = packed.groupValues[1]
        val base = packed.groupValues[2].toIntOrNull() ?: return false
        val count = packed.groupValues[3].toIntOrNull() ?: return false
        val keys = packed.groupValues[4].split("|")
        val script = unpackJs(payload, base, count, keys)

        val stream = listOf("hls4", "hls3", "hls2")
            .asSequence()
            .mapNotNull { key -> Regex("\"$key\"\\s*:\\s*\"([^\"]+)\"").find(script)?.groupValues?.getOrNull(1) }
            .firstOrNull { it.isNotBlank() }
            ?: return false

        val streamUrl = if (stream.startsWith("/")) "$MORENCIUS_ORIGIN$stream" else stream
        callback.invoke(
            newExtractorLink(name, "Morencius", streamUrl, ExtractorLinkType.M3U8) {
                this.referer = url
            }
        )
        return true
    }

    /** Bongkar packer Dean Edwards: kembalikan tiap token angka menjadi kata kuncinya. */
    private fun unpackJs(payload: String, base: Int, count: Int, keys: List<String>): String {
        val digits = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"

        fun token(number: Int): String {
            if (number == 0) return "0"
            var value = number
            var text = ""
            while (value > 0) {
                text = digits[value % base] + text
                value /= base
            }
            return text
        }

        var result = payload
        for (index in count - 1 downTo 0) {
            val word = keys.getOrNull(index)?.takeIf { it.isNotEmpty() } ?: continue
            result = result.replace(
                Regex("\\b${Regex.escape(token(index))}\\b"),
                Regex.escapeReplacement(word),
            )
        }
        return result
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

    /** Kumpulkan semua iframe server: iframe utama dan pilihan mirror yang ter-encode Base64. */
    private fun playerSources(document: Document): List<String> {
        val sources = linkedSetOf<String>()

        document.selectFirst("div.player-embed iframe[src]")?.attr("src")
            ?.ifBlank { null }?.let(sources::add)

        document.select("select.mirror option[value]").forEach { option ->
            val html = decodeBase64(option.attr("value")) ?: return@forEach
            IFRAME_SRC.findAll(html).forEach { match ->
                match.groupValues[1].ifBlank { null }?.let(sources::add)
            }
        }

        return sources.toList()
    }

    /**
     * API player mengembalikan m3u8. Token di dalamnya terikat IP pemanggil dan
     * berumur pendek, jadi URL harus diambil baru setiap kali diputar.
     */
    private suspend fun fetchStreamUrl(fileCode: String): String? = runCatching {
        app.post(
            "$PLAYER_URL/api/stream",
            json = mapOf("filecode" to fileCode, "device" to "web"),
            referer = "$PLAYER_URL/",
            headers = HUMAN_HEADERS,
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

    /**
     * Bentuk halaman lanjutan berbeda per arsip: beranda, /network/, dan /genres/
     * memakai /path/page/N/, sedangkan arsip /series/ memakai ?page=N pada query.
     */
    private fun pagedUrl(pathAndQuery: String, page: Int): String {
        if (page <= 1) return "$ORIGIN$pathAndQuery"
        val path = pathAndQuery.substringBefore("?")
        val query = pathAndQuery.substringAfter("?", "")
        return if (query.isBlank()) {
            // Path arsip berakhiran "/" dan server menolak bentuk "//page/N/".
            "$ORIGIN${path.trimEnd('/')}/page/$page/"
        } else {
            "$ORIGIN${path.trimEnd('/')}/?page=$page&$query"
        }
    }

    /**
     * Deteksi halaman berikutnya. Arsip /series/ memakai tautan "Selanjutnya"
     * (div.hpage a.r), sedangkan /network/ dan /genres/ memakai nomor halaman
     * (div.pagination a.page-numbers).
     */
    private fun hasNextPage(document: Document, page: Int): Boolean {
        if (document.selectFirst("div.hpage a.r") != null) return true
        val next = page + 1
        return document.select("div.pagination a.page-numbers").any { link ->
            val href = link.attr("href")
            href.contains("/page/$next/") || href.contains("page=$next&") || href.endsWith("page=$next")
        }
    }

    private companion object {
        const val ORIGIN = "http://212.86.121.175"
        const val PLAYER_URL = "https://vid.oppadrama.cc"
        const val MORENCIUS_ORIGIN = "https://morencius.com"
        const val GDRIVEPLAYER_ORIGIN = "https://gdriveplayer.to"
        const val EMBEDORIGIN_HOST = "embedorigin.cc"

        // Situs menolak User-Agent non-browser dengan balasan "Access Denied.",
        // sehingga UA browser harus dipasang eksplisit; cookie menandai manusia.
        const val UA =
            "Mozilla/5.0 (Linux; Android 13; SM-G991B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        val HUMAN_HEADERS = mapOf(
            "User-Agent" to UA,
            "Cookie" to "user_is_human=true",
            "Accept-Language" to "id-ID,id;q=0.9,en;q=0.8",
        )

        val FILE_CODE = Regex("""vid\.oppadrama\.cc/e/([A-Za-z0-9]+)""")
        val IFRAME_SRC = Regex("""src="([^"]+)"""")
        val MORENCIUS_URL = Regex("""morencius\.com/""")
        val GDRIVEPLAYER_URL = Regex("""gdriveplayer\.[a-z]+/embed2\.php""")
        val EMBEDORIGIN_URL = Regex("""embedorigin\.cc/e/([A-Za-z0-9]+)""")
        val GDRIVE_PACKED =
            Regex("""var [A-Za-z_$][A-Za-z0-9_$]*\s*=\s*"([^"]+)"\s*,\s*[A-Za-z_$][A-Za-z0-9_$]*\s*=\s*atob\("([^"]+)"\)""")
        val GDRIVE_HLS = Regex("""HLS="([^"]+)"""")
        val PACKED_JS =
            Regex("""eval\(function\(p,a,c,k,e,d\)\{[\s\S]*?\}\('([\s\S]*?)',(\d+),(\d+),'([\s\S]*?)'\.split\('\|'\)""")
    }
}
