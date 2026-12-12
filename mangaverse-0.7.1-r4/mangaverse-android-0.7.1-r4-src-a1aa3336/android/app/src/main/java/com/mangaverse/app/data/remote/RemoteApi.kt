package com.mangaverse.app.data.remote

import com.google.gson.Gson
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The `{"error": {"code", "message"}}` envelope the backend returns for every failure. */
internal data class ErrorEnvelope(val error: ErrorBody? = null)
internal data class ErrorBody(val code: String? = null, val message: String? = null)

/**
 * Attaches the stored access token. On a 401 it swaps the refresh token for a new pair once and
 * replays the original request; if that fails the tokens are dropped, which is what "signed out"
 * means to the app.
 *
 * JSON here goes through Gson rather than org.json: Gson is plain Java, so this path behaves the
 * same on a device and in a JVM unit test (org.json's methods are stubs outside Android).
 */
internal class AuthInterceptor(
    private val store: SecureStore,
    private val baseUrl: String,
    private val onSessionLost: () -> Unit,
    private val gson: Gson = Gson()
) : Interceptor {
    private val refreshClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).build()

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val tokens = store.readTokens()
        val authorised = if (tokens != null && original.header("Authorization") == null) {
            original.newBuilder().header("Authorization", "Bearer ${tokens.accessToken}").build()
        } else original
        val response = chain.proceed(authorised)
        if (response.code != 401 || tokens == null || original.header("Authorization") != null) return response

        val fresh = refresh(tokens.refreshToken)
        if (fresh == null) {
            store.clearTokens()
            onSessionLost()
            return response
        }
        store.writeTokens(fresh)
        response.close()
        return chain.proceed(original.newBuilder().header("Authorization", "Bearer ${fresh.accessToken}").build())
    }

    private fun refresh(refreshToken: String): StoredTokens? {
        // A refresh is a request to the same host, so it gets the same policy check. With the switch off, an
        // http address makes no call at all rather than one that would fail at the socket.
        if (!CleartextGate.permitted(baseUrl)) return null
        return try {
            val body = gson.toJson(RefreshRequest(refreshToken)).toRequestBody(JSON)
            val request = Request.Builder().url(baseUrl.trimEnd('/') + "/v1/auth/refresh").post(body).build()
            refreshClient.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    null
                } else {
                    val tokens = gson.fromJson(text, TokensDto::class.java)
                    StoredTokens(tokens.accessToken, tokens.refreshToken)
                }
            }
        } catch (error: Exception) {
            null
        }
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}

object RemoteApi {
    fun build(
        baseUrl: String,
        store: SecureStore,
        onSessionLost: () -> Unit = {},
        logBodies: Boolean = false
    ): MangaVerseApi {
        val builder = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(store, baseUrl, onSessionLost))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
        if (logBodies) {
            builder.addInterceptor(HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC })
        }
        val normalised = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        return Retrofit.Builder()
            .baseUrl(normalised)
            .client(builder.build())
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(MangaVerseApi::class.java)
    }
}

/** A message that is safe and useful to show the user for a failed call. */
fun apiErrorMessage(error: Throwable): String = when (error) {
    is HttpException -> {
        val body = runCatching { error.response()?.errorBody()?.string() }.getOrNull().orEmpty()
        val server = runCatching { Gson().fromJson(body, ErrorEnvelope::class.java)?.error?.message }
            .getOrNull()?.takeIf { it.isNotBlank() }
        when {
            server != null -> server
            error.code() == 401 -> "Wrong email or password"
            error.code() == 429 -> "Too many attempts. Try again later."
            else -> httpFailureMessage(error)
        }
    }
    is IOException -> "Cannot reach the server. Check the URL and that the server is running."
    else -> error.message ?: "Something went wrong"
}

/**
 * A failed call, named by the address that answered it.
 *
 * A bare "HTTP 404 Not Found" hides the one fact that settles it: which URL was called. With the URL in
 * the message, a wrong port, a wrong host or an address that points at something other than this API is
 * visible on the phone. A 404 from a server that answered is almost always one of those, because every
 * route this app calls is served by the MangaVerse backend itself.
 */
fun httpFailureMessage(error: HttpException): String {
    val request = runCatching { error.response()?.raw()?.request }.getOrNull()
    val url = request?.url?.toString().orEmpty()
    val where = if (url.isNotEmpty()) " for $url" else ""
    val hint = when (error.code()) {
        404 -> " That address did not recognise the request. Check the server address and port in" +
            " Profile, and that the MangaVerse backend is the service listening there."
        502, 503 -> " The server is reachable but cannot serve this right now."
        in 500..599 -> " The server failed on this request."
        else -> ""
    }
    return "The server answered HTTP " + error.code() + where + "." + hint
}
