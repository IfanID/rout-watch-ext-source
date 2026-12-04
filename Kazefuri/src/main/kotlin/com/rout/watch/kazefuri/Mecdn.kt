package com.rout.watch.kazefuri

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.newExtractorLink

/**
 * Pemutar "Premium" Kazefuri (judul halaman: Anichin Streaming Service).
 * Halaman /k.php?id=... hanya menyembunyikan playlist JW Player yang menunjuk
 * ke /hls/<id>.m3u8, jadi id-nya bisa dipakai langsung.
 */
class Mecdn : ExtractorApi() {
    override val name = "Mecdn"
    override val mainUrl = "https://vip69.mecdn.website"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val id = url.substringAfter("id=", "").substringBefore("&")
        if (id.isBlank()) return

        callback.invoke(
            newExtractorLink(name, name, "$mainUrl/hls/$id.m3u8")
        )
    }
}
