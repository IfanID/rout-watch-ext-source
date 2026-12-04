package com.rout.watch.idlix

import com.fasterxml.jackson.annotation.JsonProperty

/**
 * Bentuk JSON dari API Idlix (z3.idlixku.com).
 *
 * Satu [ApiItem] dipakai untuk beranda, pencarian, dan rekomendasi karena
 * ketiganya memuat field yang sama; field yang tidak ada cukup dibiarkan null.
 */
data class ApiBrowseResponse(
    @JsonProperty("data") val data: List<ApiItem>? = null,
    @JsonProperty("pagination") val pagination: ApiPagination? = null,
)

data class ApiPagination(
    @JsonProperty("page") val page: Int? = null,
    @JsonProperty("totalPages") val totalPages: Int? = null,
)

data class ApiSearchResponse(
    @JsonProperty("results") val results: List<ApiItem>? = null,
)

data class ApiItem(
    @JsonProperty("contentType") val contentType: String? = null,
    @JsonProperty("title") val title: String? = null,
    @JsonProperty("slug") val slug: String? = null,
    @JsonProperty("posterPath") val posterPath: String? = null,
    @JsonProperty("releaseDate") val releaseDate: String? = null,
    @JsonProperty("firstAirDate") val firstAirDate: String? = null,
    @JsonProperty("numberOfSeasons") val numberOfSeasons: Int? = null,
    // Nilainya kadang angka, kadang string ("7.34") tergantung endpoint.
    @JsonProperty("voteAverage") val voteAverage: Any? = null,
)

data class ApiDetail(
    @JsonProperty("title") val title: String? = null,
    @JsonProperty("slug") val slug: String? = null,
    @JsonProperty("overview") val overview: String? = null,
    @JsonProperty("posterPath") val posterPath: String? = null,
    @JsonProperty("backdropPath") val backdropPath: String? = null,
    @JsonProperty("releaseDate") val releaseDate: String? = null,
    @JsonProperty("firstAirDate") val firstAirDate: String? = null,
    @JsonProperty("runtime") val runtime: Int? = null,
    @JsonProperty("voteAverage") val voteAverage: Any? = null,
    @JsonProperty("trailerUrl") val trailerUrl: String? = null,
    @JsonProperty("genres") val genres: List<ApiNamed>? = null,
    @JsonProperty("cast") val cast: List<ApiCast>? = null,
    @JsonProperty("seasons") val seasons: List<ApiSeason>? = null,
)

data class ApiNamed(
    @JsonProperty("name") val name: String? = null,
)

data class ApiCast(
    @JsonProperty("name") val name: String? = null,
    @JsonProperty("character") val character: String? = null,
    @JsonProperty("profilePath") val profilePath: String? = null,
)

data class ApiSeason(
    @JsonProperty("seasonNumber") val seasonNumber: Int? = null,
    @JsonProperty("episodeCount") val episodeCount: Int? = null,
)

data class ApiSeasonResponse(
    @JsonProperty("season") val season: ApiSeasonDetail? = null,
)

data class ApiSeasonDetail(
    @JsonProperty("episodes") val episodes: List<ApiEpisode>? = null,
)

data class ApiEpisode(
    @JsonProperty("episodeNumber") val episodeNumber: Int? = null,
    @JsonProperty("name") val name: String? = null,
    @JsonProperty("overview") val overview: String? = null,
    @JsonProperty("stillPath") val stillPath: String? = null,
)

data class ApiStreamResponse(
    @JsonProperty("success") val success: Boolean? = null,
    @JsonProperty("m3u8s") val m3u8s: List<String>? = null,
    @JsonProperty("subtitles") val subtitles: List<ApiSubtitle>? = null,
)

data class ApiSubtitle(
    @JsonProperty("label") val label: String? = null,
    @JsonProperty("lang") val lang: String? = null,
    @JsonProperty("src") val src: String? = null,
)

/** Permintaan stream yang dibaca ulang dari data episode di [IdlixProvider.loadLinks]. */
data class StreamRequest(
    val type: String,
    val slug: String,
    val params: Map<String, String>,
)
