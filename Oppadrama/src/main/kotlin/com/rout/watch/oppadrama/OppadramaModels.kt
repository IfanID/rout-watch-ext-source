package com.rout.watch.oppadrama

import com.fasterxml.jackson.annotation.JsonProperty

/** Bentuk JSON dari POST https://vid.oppadrama.cc/api/stream. */
data class OppadramaStreamResponse(
    @JsonProperty("streaming_url") val streamingUrl: String? = null,
)

/**
 * Bentuk JSON dari GET https://embedorigin.cc/app/v1/play/<kode>. Playlist
 * HLS disimpan di [hls]; berkas tunggal (bila ada) di [mp4].
 */
data class EmbedoriginPlayResponse(
    @JsonProperty("hls") val hls: String? = null,
    @JsonProperty("mp4") val mp4: String? = null,
)
