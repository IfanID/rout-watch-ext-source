package com.rout.watch.anichin

import android.util.Base64
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import org.json.JSONObject
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Satu tautan putar hasil bongkaran player, siap dipasang ke ExtractorLink. */
internal data class PlayerStream(
    val url: String,
    val label: String,
    val type: ExtractorLinkType,
    val referer: String,
    val quality: Int = 0,
)

/** Bentuk JSON dari GET https://embedorigin.cc/app/v1/play/<kode>. */
internal data class EmbedoriginPlayResponse(
    @JsonProperty("hls") val hls: String? = null,
    @JsonProperty("mp4") val mp4: String? = null,
)

/**
 * Pembongkar player yang tidak tercakup extractor bawaan Cloudstream, dipakai
 * halaman Anichin: abyssplayer (abyss), embedorigin (Origin), dan morencius
 * (VidHide/Earnvids). Logikanya mengikuti modul Oppadrama yang sudah terbukti.
 *
 * [siteBase] adalah alamat situs pemanggil ("https://anichin.moe/"); nilainya
 * dipakai sebagai parameter `ref` embedorigin dan Referer permintaan morencius.
 */
internal object PlayerResolvers {
    private const val ABYSS_REFERER = "https://abyssplayer.com/"
    private const val ABYSS_ORIGIN = "https://abyssplayer.com"
    private const val EMBEDORIGIN_HOST = "embedorigin.cc"
    private const val MORENCIUS_ORIGIN = "https://morencius.com"

    private val ABYSS_QUERY_SLUG = Regex("""[?&]v=([A-Za-z0-9_-]{6,20})""")
    private val ABYSS_PATH_SLUG = Regex("""https?://player\.abyssplayer\.com/([A-Za-z0-9_-]{6,20})""")
    private val ABYSS_DATAS = Regex("""datas\s*=\s*"([^"]+)"""")
    private val ABYSS_QUALITY = Regex("""(\d{3,4})""")
    private const val ABYSS_HEX = "0123456789abcdef"
    private const val ABYSS_BASE64_FLAGS = Base64.NO_WRAP or Base64.NO_PADDING

    private val EMBEDORIGIN = Regex("""embedorigin\.cc/e/([A-Za-z0-9]+)""")
    private val MORENCIUS = Regex("""morencius\.com/""")
    private val PACKED_JS =
        Regex("""eval\(function\(p,a,c,k,e,d\)\{[\s\S]*?\}\('([\s\S]*?)',(\d+),(\d+),'([\s\S]*?)'\.split\('\|'\)""")

    /**
     * Bongkar [url] bila hostnya dikenal. Daftar kosong berarti bukan host yang
     * ditangani di sini atau pembongkarannya gagal, sehingga pemanggil boleh
     * menyerahkannya ke extractor bawaan.
     */
    suspend fun resolve(
        url: String,
        siteBase: String,
        headers: Map<String, String>,
    ): List<PlayerStream> = when {
        matchesAbyss(url) -> resolveAbyss(url, headers)
        EMBEDORIGIN.containsMatchIn(url) -> resolveEmbedorigin(url, siteBase, headers)
        MORENCIUS.containsMatchIn(url) -> resolveMorencius(url, siteBase, headers)
        else -> emptyList()
    }

    private fun matchesAbyss(url: String): Boolean =
        url.contains("abyssplayer.com", ignoreCase = true) ||
            url.contains("abyss.to", ignoreCase = true) ||
            url.contains("abysscdn.com", ignoreCase = true)

    /**
     * Server abyss menyimpan tautan putar di halaman embed. Satu variabel
     * `datas` berisi JSON ter-Base64; di dalamnya ada alamat `media`
     * terenkripsi AES-256-CTR dengan kunci MD5 dari "user_id:slug:md5_id".
     * Teks JSON-nya byte mentah sehingga harus didekode sebagai ISO-8859-1.
     *
     * Tautan putarnya bukan MP4 langsung, melainkan rute `/sora/<size>/<token>`
     * di domain CDN; token adalah AES-256-CTR atas
     * "/mp4/<md5_id>/<res_id>/<size>?v=<slug>" yang di-Base64 dua lapis.
     * Rute itu butuh Referer halaman player dan tidak boleh membawa Origin.
     */
    private suspend fun resolveAbyss(
        embedUrl: String,
        headers: Map<String, String>,
    ): List<PlayerStream> {
        val slug = ABYSS_QUERY_SLUG.find(embedUrl)?.groupValues?.get(1)
            ?: ABYSS_PATH_SLUG.find(embedUrl)?.groupValues?.get(1)
            ?: return emptyList()

        val canonical = "$ABYSS_ORIGIN/?v=$slug"
        val primary = runCatching { app.get(canonical, headers = headers).text }.getOrNull()
        val html = if (primary != null && ABYSS_DATAS.containsMatchIn(primary)) {
            primary
        } else {
            runCatching { app.get(embedUrl, headers = headers).text }.getOrNull()
        } ?: return emptyList()

        val datas = ABYSS_DATAS.find(html)?.groupValues?.get(1) ?: return emptyList()
        val root = runCatching { JSONObject(decodeLatin1(datas)) }.getOrNull() ?: return emptyList()

        val mediaslug = root.optString("slug").ifBlank { return emptyList() }
        val media = root.optString("media").ifBlank { return emptyList() }
        val md5Id = root.opt("md5_id")?.takeIf { it != JSONObject.NULL }?.toString() ?: return emptyList()
        val userId = root.opt("user_id")?.takeIf { it != JSONObject.NULL }?.toString() ?: return emptyList()

        val mediaJson = decryptAbyssMedia(userId, mediaslug, md5Id, media) ?: return emptyList()
        val mp4 = runCatching { JSONObject(mediaJson).getJSONObject("mp4") }.getOrNull() ?: return emptyList()

        val domains = mp4.optJSONArray("domains").toStringList()
        val sources = mp4.optJSONArray("sources") ?: return emptyList()

        val streams = mutableListOf<PlayerStream>()
        for (index in 0 until sources.length()) {
            val source = sources.optJSONObject(index) ?: continue
            if (!source.optBoolean("status", true)) continue

            val size = source.optLong("size")
            val resId = source.opt("res_id")?.takeIf { it != JSONObject.NULL }?.toString() ?: continue
            if (size <= 0) continue

            val sub = source.optString("sub")
            val domain = domains.firstOrNull { sub.isNotBlank() && it.startsWith(sub) }
                ?: domains.firstOrNull() ?: continue

            val token = abyssSoraToken("/mp4/$md5Id/$resId/$size?v=$mediaslug", size)
            val label = source.optString("label")
            streams.add(
                PlayerStream(
                    url = "https://$domain/sora/$size/$token",
                    label = "Abyss",
                    type = ExtractorLinkType.VIDEO,
                    referer = ABYSS_REFERER,
                    quality = ABYSS_QUALITY.find(label)?.value?.toIntOrNull() ?: 0,
                )
            )
        }
        return streams
    }

    /**
     * embedorigin.cc (label "Origin") memakai API JSON: halaman `/e/<kode>`
     * meminta playlist ke `app/v1/play/<kode>?embed=1&ref=<domain pemanggil>`.
     * Parameter `ref` wajib; tanpa itu server membalas 403 "Video embed
     * restricted for this domain". Referer header tidak berpengaruh.
     */
    private suspend fun resolveEmbedorigin(
        url: String,
        siteBase: String,
        headers: Map<String, String>,
    ): List<PlayerStream> {
        val code = EMBEDORIGIN.find(url)?.groupValues?.getOrNull(1) ?: return emptyList()
        val playUrl = "https://$EMBEDORIGIN_HOST/app/v1/play/$code?embed=1&ref=$siteBase"

        val response = runCatching {
            app.get(
                playUrl,
                headers = headers,
                referer = "https://$EMBEDORIGIN_HOST/",
            ).parsedSafe<EmbedoriginPlayResponse>()
        }.getOrNull() ?: return emptyList()

        val hls = response.hls?.ifBlank { null }
        val streamUrl = hls ?: response.mp4?.ifBlank { null } ?: return emptyList()
        val type = if (hls != null) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
        return listOf(PlayerStream(streamUrl, "Origin", type, "https://$EMBEDORIGIN_HOST/"))
    }

    /**
     * morencius.com menyimpan konfigurasi player di JavaScript terpack (packer
     * Dean Edwards). String itu dibongkar lebih dulu, lalu URL m3u8 diambil
     * dari objek `links`. Halaman hanya dilayani bila Referer mengarah ke situs
     * pemanggil; bila tidak, server mengalihkan ke iklan "EarnVids".
     */
    private suspend fun resolveMorencius(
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

    /** Dekripsi `media` memakai kunci MD5 dari identitas video. */
    private fun decryptAbyssMedia(userId: String, slug: String, md5Id: String, media: String): String? =
        runCatching {
            val key = md5Hex("$userId:$slug:$md5Id".toByteArray(Charsets.UTF_8)).toByteArray(Charsets.US_ASCII)
            val cipherText = ByteArray(media.length) { media[it].code.toByte() }
            String(abyssAesCtr(Cipher.DECRYPT_MODE, key, cipherText), Charsets.UTF_8)
        }.getOrNull()

    /** Token `/sora/`: enkripsi data, lalu Base64 dua lapis tanpa padding. */
    private fun abyssSoraToken(data: String, size: Long): String {
        val key = md5Hex(abyssDigitBytes(size)).toByteArray(Charsets.US_ASCII)
        val encrypted = abyssAesCtr(Cipher.ENCRYPT_MODE, key, data.toByteArray(Charsets.UTF_8))
        val inner = Base64.encodeToString(encrypted, ABYSS_BASE64_FLAGS)
        return Base64.encodeToString(inner.toByteArray(Charsets.ISO_8859_1), ABYSS_BASE64_FLAGS)
    }

    private fun abyssAesCtr(mode: Int, key: ByteArray, input: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(key, 0, 16))
        return cipher.doFinal(input)
    }

    /** Library MD5 halaman memperlakukan angka sebagai deret nilai digitnya. */
    private fun abyssDigitBytes(size: Long): ByteArray {
        val text = size.toString()
        return ByteArray(text.length) { (text[it] - '0').toByte() }
    }

    private fun md5Hex(text: String): String = md5Hex(text.toByteArray(Charsets.UTF_8))

    private fun md5Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("MD5").digest(bytes)
        val out = StringBuilder(digest.size * 2)
        for (byte in digest) {
            out.append(ABYSS_HEX[(byte.toInt() shr 4) and 0xf]).append(ABYSS_HEX[byte.toInt() and 0xf])
        }
        return out.toString()
    }

    /** `datas` menyimpan byte mentah, jadi JSON-nya harus dibaca sebagai latin1. */
    private fun decodeLatin1(value: String): String =
        String(Base64.decode(value, Base64.DEFAULT), Charsets.ISO_8859_1)

    private fun org.json.JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optString(it).ifBlank { null } }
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
