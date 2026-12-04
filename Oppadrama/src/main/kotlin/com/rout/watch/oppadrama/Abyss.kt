package com.rout.watch.oppadrama

import android.util.Base64
import com.lagradost.cloudstream3.app
import org.json.JSONObject
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Player abyss (abyssplayer.com), dipakai sejumlah episode lama Oppadrama sebagai
 * server utama.
 *
 * Halaman embed memuat satu variabel `datas` berisi JSON ter-Base64. Di dalamnya
 * ada alamat `media` terenkripsi AES-256-CTR dengan kunci MD5 heksadesimal dari
 * "user_id:slug:md5_id" (karakter ASCII). Teks JSON `datas` disimpan sebagai byte
 * mentah, sehingga harus didekode sebagai ISO-8859-1, bukan UTF-8.
 *
 * Tautan putarnya bukan MP4 langsung, melainkan rute `/sora/<size>/<token>` di
 * domain CDN. Token adalah AES-256-CTR atas "/mp4/<md5_id>/<res_id>/<size>?v=<slug>"
 * yang di-Base64 dua lapis. Password AES di sini bukan teks melainkan angka, dan
 * library MD5 halaman itu memperlakukan angka sebagai deret nilai digitnya
 * (mis. 452860622 menjadi byte 4,5,2,8,6,0,6,2,2).
 *
 * Server `/sora/` hanya menjawab bila Referer halaman player dipasang dan
 * permintaan tidak membawa header Origin.
 */
internal object Abyss {
    const val REFERER = "https://abyssplayer.com/"

    private const val PLAYER_ORIGIN = "https://abyssplayer.com"

    private val QUERY_SLUG = Regex("""[?&]v=([A-Za-z0-9_-]{6,20})""")
    private val PATH_SLUG = Regex("""https?://player\.abyssplayer\.com/([A-Za-z0-9_-]{6,20})""")
    private val DATAS = Regex("""datas\s*=\s*"([^"]+)"""")
    private val QUALITY = Regex("""(\d{3,4})""")

    private const val HEX = "0123456789abcdef"
    private const val BASE64_FLAGS = Base64.NO_WRAP or Base64.NO_PADDING

    /** Satu resolusi siap putar: label seperti "360p" dan URL `/sora/` lengkap. */
    data class Stream(val label: String, val quality: Int, val url: String)

    /** True bila [url] menunjuk halaman embed abyss. */
    fun matches(url: String): Boolean =
        url.contains("abyssplayer.com", ignoreCase = true) ||
            url.contains("abyss.to", ignoreCase = true) ||
            url.contains("abysscdn.com", ignoreCase = true)

    /**
     * Ubah satu halaman embed abyss menjadi daftar tautan `/sora/` siap putar.
     * Daftar kosong berarti halaman tidak memuat data yang bisa dipakai.
     */
    suspend fun resolve(embedUrl: String, headers: Map<String, String>): List<Stream> {
        val slug = slugOf(embedUrl) ?: return emptyList()
        val html = fetchEmbed(slug, embedUrl, headers) ?: return emptyList()
        return streamsFrom(html)
    }

    private fun slugOf(url: String): String? =
        QUERY_SLUG.find(url)?.groupValues?.get(1)
            ?: PATH_SLUG.find(url)?.groupValues?.get(1)

    /**
     * Utamakan bentuk kanonik `?v=<slug>`; bila tidak memuat `datas`, pakai URL
     * embed apa adanya sebagai cadangan.
     */
    private suspend fun fetchEmbed(
        slug: String,
        embedUrl: String,
        headers: Map<String, String>,
    ): String? {
        val canonical = "$PLAYER_ORIGIN/?v=$slug"
        val primary = runCatching { app.get(canonical, headers = headers).text }.getOrNull()
        if (primary != null && DATAS.containsMatchIn(primary)) return primary
        return runCatching { app.get(embedUrl, headers = headers).text }.getOrNull()
    }

    private fun streamsFrom(html: String): List<Stream> {
        val datas = DATAS.find(html)?.groupValues?.get(1) ?: return emptyList()
        val root = runCatching { JSONObject(decodeLatin1(datas)) }.getOrNull() ?: return emptyList()

        val slug = root.optString("slug").ifBlank { return emptyList() }
        val media = root.optString("media").ifBlank { return emptyList() }
        val md5Id = root.opt("md5_id")?.takeIf { it != JSONObject.NULL }?.toString() ?: return emptyList()
        val userId = root.opt("user_id")?.takeIf { it != JSONObject.NULL }?.toString() ?: return emptyList()

        val mediaJson = decryptMedia(userId, slug, md5Id, media) ?: return emptyList()
        val mp4 = runCatching { JSONObject(mediaJson).getJSONObject("mp4") }.getOrNull() ?: return emptyList()

        val domains = mp4.optJSONArray("domains").toStringList()
        val sources = mp4.optJSONArray("sources") ?: return emptyList()

        val streams = mutableListOf<Stream>()
        for (index in 0 until sources.length()) {
            val source = sources.optJSONObject(index) ?: continue
            if (!source.optBoolean("status", true)) continue

            val size = source.optLong("size")
            val resId = source.opt("res_id")?.takeIf { it != JSONObject.NULL }?.toString() ?: continue
            if (size <= 0) continue

            val sub = source.optString("sub")
            val domain = domains.firstOrNull { sub.isNotBlank() && it.startsWith(sub) }
                ?: domains.firstOrNull() ?: continue

            val token = soraToken("/mp4/$md5Id/$resId/$size?v=$slug", size)
            streams.add(
                Stream(
                    label = source.optString("label"),
                    quality = QUALITY.find(source.optString("label"))?.value?.toIntOrNull() ?: 0,
                    url = "https://$domain/sora/$size/$token",
                )
            )
        }
        return streams
    }

    private fun org.json.JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optString(it).ifBlank { null } }
    }

    /** Dekripsi `media` memakai kunci MD5 dari identitas video. */
    private fun decryptMedia(userId: String, slug: String, md5Id: String, media: String): String? =
        runCatching {
            val key = md5Hex("$userId:$slug:$md5Id".toByteArray(Charsets.UTF_8)).toByteArray(Charsets.US_ASCII)
            val cipherText = ByteArray(media.length) { media[it].code.toByte() }
            String(aesCtr(Cipher.DECRYPT_MODE, key, cipherText), Charsets.UTF_8)
        }.getOrNull()

    /**
     * Token `/sora/`: enkripsi data, lalu Base64 dua lapis tanpa padding.
     * Kunci berasal dari MD5 angka ukuran (deret nilai digitnya).
     */
    private fun soraToken(data: String, size: Long): String {
        val key = md5Hex(digitBytes(size)).toByteArray(Charsets.US_ASCII)
        val encrypted = aesCtr(Cipher.ENCRYPT_MODE, key, data.toByteArray(Charsets.UTF_8))
        val inner = Base64.encodeToString(encrypted, BASE64_FLAGS)
        return Base64.encodeToString(inner.toByteArray(Charsets.ISO_8859_1), BASE64_FLAGS)
    }

    private fun aesCtr(mode: Int, key: ByteArray, input: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(key, 0, 16))
        return cipher.doFinal(input)
    }

    /** Library MD5 di halaman memperlakukan angka sebagai deret nilai digit. */
    private fun digitBytes(size: Long): ByteArray {
        val text = size.toString()
        return ByteArray(text.length) { (text[it] - '0').toByte() }
    }

    private fun md5Hex(text: String): String = md5Hex(text.toByteArray(Charsets.UTF_8))

    private fun md5Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("MD5").digest(bytes)
        val out = StringBuilder(digest.size * 2)
        for (byte in digest) {
            out.append(HEX[(byte.toInt() shr 4) and 0xf]).append(HEX[byte.toInt() and 0xf])
        }
        return out.toString()
    }

    /** `datas` menyimpan byte mentah, jadi JSON-nya harus dibaca sebagai latin1. */
    private fun decodeLatin1(value: String): String =
        String(Base64.decode(value, Base64.DEFAULT), Charsets.ISO_8859_1)
}
