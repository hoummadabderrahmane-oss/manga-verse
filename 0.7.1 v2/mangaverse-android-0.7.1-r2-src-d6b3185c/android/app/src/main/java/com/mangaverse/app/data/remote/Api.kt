package com.mangaverse.app.data.remote

import com.google.gson.annotations.SerializedName
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

/**
 * The backend's JSON, field for field (see backend/docs/API.md). Field names are snake_case on the
 * wire; Gson maps them through @SerializedName. Unknown fields (server_seq) are ignored on purpose:
 * the app never needs the server's ordering counter, only the cursor.
 */
data class RegisterRequest(val email: String, val password: String)
data class LoginRequest(val email: String, val password: String)
data class RefreshRequest(@SerializedName("refresh_token") val refreshToken: String)

data class UserDto(val id: String, val email: String)

data class TokensDto(
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("refresh_token") val refreshToken: String,
    @SerializedName("expires_in") val expiresIn: Int = 900
)

data class AuthDto(val user: UserDto, val tokens: TokensDto)

data class LibraryDto(
    @SerializedName("manga_id") val mangaId: String,
    val shelf: String,
    @SerializedName("added_at") val addedAt: Long,
    @SerializedName("updated_at") val updatedAt: Long,
    val deleted: Boolean = false
)

data class ProgressDto(
    @SerializedName("manga_id") val mangaId: String,
    @SerializedName("chapter_number") val chapterNumber: Double,
    val page: Int,
    @SerializedName("total_pages") val totalPages: Int,
    @SerializedName("updated_at") val updatedAt: Long
)

data class DownloadDto(
    val id: String,
    @SerializedName("manga_id") val mangaId: String,
    @SerializedName("chapter_number") val chapterNumber: Int,
    val state: String,
    val progress: Float,
    @SerializedName("size_mb") val sizeMb: Float,
    @SerializedName("updated_at") val updatedAt: Long,
    val deleted: Boolean = false
)

data class SyncRequest(
    @SerializedName("device_id") val deviceId: String,
    val cursor: Long,
    val library: List<LibraryDto> = emptyList(),
    val progress: List<ProgressDto> = emptyList(),
    val downloads: List<DownloadDto> = emptyList()
)

data class IssueDto(val entity: String, val key: String, val reason: String)

data class SyncResponse(
    val cursor: Long,
    @SerializedName("has_more") val hasMore: Boolean = false,
    val library: List<LibraryDto> = emptyList(),
    val progress: List<ProgressDto> = emptyList(),
    val downloads: List<DownloadDto> = emptyList(),
    val conflicts: List<IssueDto> = emptyList(),
    val rejected: List<IssueDto> = emptyList()
)

/** Everything the app may ask the backend, including the phase 4 catalogue gateway. */
interface MangaVerseApi : CatalogApi {
    @POST("v1/auth/register")
    suspend fun register(@Body body: RegisterRequest): AuthDto

    @POST("v1/auth/login")
    suspend fun login(@Body body: LoginRequest): AuthDto

    @POST("v1/auth/refresh")
    suspend fun refresh(@Body body: RefreshRequest): TokensDto

    @POST("v1/auth/logout")
    suspend fun logout(@Body body: RefreshRequest)

    @GET("v1/auth/me")
    suspend fun me(): UserDto

    @POST("v1/sync")
    suspend fun sync(@Body body: SyncRequest): SyncResponse
}
