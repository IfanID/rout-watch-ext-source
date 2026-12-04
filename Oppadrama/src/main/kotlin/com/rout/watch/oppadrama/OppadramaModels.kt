package com.rout.watch.oppadrama

import com.fasterxml.jackson.annotation.JsonProperty

/** Bentuk JSON dari POST https://vid.oppadrama.cc/api/stream. */
data class OppadramaStreamResponse(
    @JsonProperty("streaming_url") val streamingUrl: String? = null,
)
