package com.mangaverse.app.data.remote

import com.google.gson.annotations.SerializedName
import retrofit2.http.GET
import retrofit2.http.Path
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

/** One chapter row from the gateway. `readable` false means the chapter is not readable here. */
data class CatalogChapterDto(
    val provider: String? = null,
    @SerializedName("chapter_id") val chapterId: String? = null,
    val number: Float? = null,
    @SerializedName("number_label") val numberLabel: String? = null,
    val title: String? = null,
    val language: String? = null,
    val pages: Int? = null,
    @SerializedName("published_at") val publishedAt: String? = null,
    @SerializedName("scanlation_group") val scanlationGroup: String? = null,
    @SerializedName("source_url") val sourceUrl: String? = null,
    @SerializedName("external_url") val externalUrl: String? = null,
    val readable: Boolean = true
)

data class CatalogChaptersDto(
    val provider: String? = null,
    @SerializedName("provider_name") val providerName: String? = null,
    val attribution: String? = null,
    @SerializedName("terms_url") val termsUrl: String? = null,
    val conditions: List<String>? = null,
    val items: List<CatalogChapterDto>? = null,
    val total: Int? = null,
    val limit: Int = 0,
    val offset: Int = 0,
    @SerializedName("has_more") val hasMore: Boolean = false,
    @SerializedName("unavailable_reason") val unavailableReason: String? = null
)

/**
 * Page image URLs for one chapter. The images stay on the provider's own host and the base URL is
 * only good for [expiresInSeconds]; nothing here is a download.
 */
data class CatalogPagesDto(
    val provider: String? = null,
    @SerializedName("chapter_id") val chapterId: String? = null,
    val quality: String? = null,
    @SerializedName("base_url") val baseUrl: String? = null,
    val pages: List<String>? = null,
    @SerializedName("issued_at") val issuedAt: String? = null,
    @SerializedName("expires_in_seconds") val expiresInSeconds: Int? = null,
    val attribution: String? = null,
    @SerializedName("scanlation_group") val scanlationGroup: String? = null,
    val conditions: List<String>? = null
)

/**
 * The answer to "may this chapter be read here?" asked before a reading session starts.
 * `removed` true means a scanlation group asked for it to go, and `reason` says why.
 */
data class ChapterStatusDto(
    val provider: String? = null,
    @SerializedName("chapter_id") val chapterId: String? = null,
    val removed: Boolean = false,
    val reason: String? = null,
    @SerializedName("requested_by") val requestedBy: String? = null,
    @SerializedName("scanlation_group") val scanlationGroup: String? = null,
    val readable: Boolean = true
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

    @GET("v1/catalog/titles/{providerId}/{itemId}/chapters")
    suspend fun chapters(
        @Path("providerId") providerId: String,
        @Path("itemId") itemId: String,
        @Query("language") language: String = "en",
        @Query("limit") limit: Int = 100,
        @Query("offset") offset: Int = 0
    ): CatalogChaptersDto

    @GET("v1/catalog/chapters/{providerId}/{chapterId}/status")
    suspend fun chapterStatus(
        @Path("providerId") providerId: String,
        @Path("chapterId") chapterId: String
    ): ChapterStatusDto

    @GET("v1/catalog/chapters/{providerId}/{chapterId}/pages")
    suspend fun pages(
        @Path("providerId") providerId: String,
        @Path("chapterId") chapterId: String,
        @Query("quality") quality: String = "data-saver"
    ): CatalogPagesDto
}
