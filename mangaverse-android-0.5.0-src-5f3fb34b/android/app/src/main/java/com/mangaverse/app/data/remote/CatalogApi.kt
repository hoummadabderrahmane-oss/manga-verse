package com.mangaverse.app.data.remote

import com.google.gson.annotations.SerializedName
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * The backend catalogue gateway (backend/app/catalog). Android never talks to MangaDex,
 * MangaUpdates or anyone else directly: the gateway holds the compliance gate, the rate limits, the
 * shared cache and the attribution text, and the app just displays what it is given.
 */
data class CatalogSourceRefDto(
    val provider: String? = null,
    @SerializedName("provider_id") val providerId: String? = null,
    @SerializedName("source_url") val sourceUrl: String? = null,
    val attribution: String? = null
)

/**
 * Every field is nullable on purpose: Gson bypasses Kotlin's constructor defaults, so a field the
 * backend omits arrives as null, and a non-null type would crash the app on a valid response.
 */
data class CatalogTitleDto(
    val id: String? = null,
    val title: String? = null,
    @SerializedName("alt_titles") val altTitles: List<String>? = null,
    val description: String? = null,
    val authors: List<String>? = null,
    val genres: List<String>? = null,
    val kind: String? = null,
    val status: String? = null,
    val year: Int? = null,
    val rating: Float? = null,
    @SerializedName("rating_count") val ratingCount: Int? = null,
    @SerializedName("chapter_count") val chapterCount: Int? = null,
    @SerializedName("cover_url") val coverUrl: String? = null,
    @SerializedName("source_url") val sourceUrl: String? = null,
    val sources: List<CatalogSourceRefDto>? = null,
    val attribution: String? = null
)

data class CatalogSourceStatusDto(
    val provider: String? = null,
    val name: String? = null,
    val enabled: Boolean = false,
    val status: String? = null,
    val message: String? = null,
    val count: Int? = null,
    val attribution: String? = null,
    @SerializedName("terms_url") val termsUrl: String? = null,
    @SerializedName("reviewed_on") val reviewedOn: String? = null
)

data class CatalogSearchDto(
    val items: List<CatalogTitleDto>? = null,
    val total: Int = 0,
    val limit: Int = 0,
    val offset: Int = 0,
    val sort: String? = null,
    val query: String? = null,
    val sources: List<CatalogSourceStatusDto>? = null,
    val cached: Boolean = false,
    val degraded: Boolean = false
)

data class CatalogProvidersDto(
    @SerializedName("reviewed_on") val reviewedOn: String? = null,
    val providers: List<CatalogSourceStatusDto>? = null
)

interface CatalogApi {
    @GET("v1/catalog/search")
    suspend fun search(
        @Query("q") query: String,
        @Query("kind") kind: String?,
        @Query("limit") limit: Int = 30,
        @Query("offset") offset: Int = 0
    ): CatalogSearchDto

    @GET("v1/catalog/providers")
    suspend fun providers(): CatalogProvidersDto
}
