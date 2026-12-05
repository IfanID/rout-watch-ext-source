package com.rout.watch.kazefuri

import android.util.Base64
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLinkType

/** Satu tautan putar hasil bongkaran player, siap dipasang ke ExtractorLink. */
internal data class PlayerStream(
    val url: String,
    val label: String,
    val type: ExtractorLinkType,
    val referer: String,
    val quality: Int = 0,
)

/**
 * Pembongkar server Kazefuri yang tidak tercakup extractor bawaan: wrapper
 * Dailymotion (nunadrama / geo.dailymotion), morencius (packer Dean Edwards),
 * dan rmb.anichin.bio (layanan "Anichin Streaming Service", sama seperti Mecdn
 * tetapi dengan rute /hls/<id>.m3u8).
 */
internal object PlayerResolvers {
    private const val MORENCIUS_ORIGIN = "https://morencius.com"
    private const val RMB_ORIGIN = "https://rmb.anichin.bio"

    private val DAILYMOTION_VIDEO = Regex("""[?&]video=([A-Za-z0-9]+)""")
    private val PACKED_JS =
        Regex("""eval\(function\(p,a,c,k,e,d\)\{[\s\S]*?\}\('([\s\S]*?)',(\d+),(\d+),'([\s\S]*?)'\.split\('\|'\)""")

    /** True bila [url] adalah pembungkus Dailymotion (id video ada di parameter `video`). */
    fun isDailymotionWrapper(url: String): Boolean =
        url.contains("nunadrama") ||
            url.contains("geo.dailymotion.com") ||
            url.contains("go.dailymotion.com")

    /** Ubah pembungkus Dailymotion menjadi URL embed Dailymotion yang dikenali extractor bawaan. */
    fun dailymotionEmbed(url: String): String? {
        val id = DAILYMOTION_VIDEO.find(url)?.groupValues?.getOrNull(1) ?: return null
        return "https://www.dailymotion.com/embed/video/$id"
    }

    /**
     * Bongkar [url] bila hostnya dikenal. Daftar kosong berarti bukan host yang
     * ditangani di sini atau pembongkarannya gagal.
     */
    suspend fun resolve(
        url: String,
        siteBase: String,
        headers: Map<String, String>,
    ): List<PlayerStream> = when {
        url.contains("morencius.com/") -> morencius(url, siteBase, headers)
        url.contains("rmb.anichin.bio") -> rmb(url)
        else -> emptyList()
    }

    /**
     * morencius.com menyimpan konfigurasi player di JavaScript terpack (packer
     * Dean Edwards). String itu dibongkar lebih dulu, lalu URL m3u8 diambil dari
     * objek `links`.
     */
    private suspend fun morencius(
        url: String,
        siteBase: String,
        headers: Map<String, String>,
    ): List<PlayerStream> {
        val html = runCatching {
            app.get(url, headers = headers, referer = siteBase).text
        }.getOrNull() ?: return emptyList()

        val packed = PACKED_JS.find(html) ?: return emptyList()
        val payload = packed.groupValues[1]
        val base = packed.groupValues[2].toIntOrNull() ?: return emptyList()
        val count = packed.groupValues[3].toIntOrNull() ?: return emptyList()
        val keys = packed.groupValues[4].split("|")
        val script = unpackJs(payload, base, count, keys)

        val stream = listOf("hls4", "hls3", "hls2")
            .asSequence()
            .mapNotNull { key -> Regex("\"$key\"\\s*:\\s*\"([^\"]+)\"").find(script)?.groupValues?.getOrNull(1) }
            .firstOrNull { it.isNotBlank() }
            ?: return emptyList()

        val streamUrl = if (stream.startsWith("/")) "$MORENCIUS_ORIGIN$stream" else stream
        return listOf(PlayerStream(streamUrl, "Morencius", ExtractorLinkType.M3U8, url))
    }

    /** rmb.anichin.bio menyembunyikan playlist JW Player di /hls/<id>.m3u8. */
    private fun rmb(url: String): List<PlayerStream> {
        val id = url.substringAfter("id=", "").substringBefore("&")
        if (id.isBlank()) return emptyList()
        return listOf(PlayerStream("$RMB_ORIGIN/hls/$id.m3u8", "RMB", ExtractorLinkType.M3U8, "$RMB_ORIGIN/"))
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
}
