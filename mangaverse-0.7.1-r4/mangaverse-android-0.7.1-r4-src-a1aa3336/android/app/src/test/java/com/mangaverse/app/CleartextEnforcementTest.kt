package com.mangaverse.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mangaverse.app.data.db.MangaVerseDatabase
import com.mangaverse.app.data.remote.AuthDto
import com.mangaverse.app.data.remote.CatalogChaptersDto
import com.mangaverse.app.data.remote.CatalogPagesDto
import com.mangaverse.app.data.remote.CatalogProvidersDto
import com.mangaverse.app.data.remote.CatalogSearchDto
import com.mangaverse.app.data.remote.ChapterStatusDto
import com.mangaverse.app.data.remote.CleartextGate
import com.mangaverse.app.data.remote.CleartextPolicy
import com.mangaverse.app.data.remote.CloudSync
import com.mangaverse.app.data.remote.LoginRequest
import com.mangaverse.app.data.remote.MangaVerseApi
import com.mangaverse.app.data.remote.MemorySecureStore
import com.mangaverse.app.data.remote.RefreshRequest
import com.mangaverse.app.data.remote.RegisterRequest
import com.mangaverse.app.data.remote.RemoteApi
import com.mangaverse.app.data.remote.SyncRequest
import com.mangaverse.app.data.remote.SyncResponse
import com.mangaverse.app.data.remote.TokensDto
import com.mangaverse.app.data.remote.UserDto
import com.mangaverse.app.data.repo.Clock
import com.mangaverse.app.data.repo.PreferencesRepository
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Turning the local-server switch off must stop a plain-http address that was already saved, on every request
 * path, not only when the address is entered.
 *
 * These tests prove it by counting the requests that actually reach a server, because a refusal that still
 * sends the request would pass an exception-only assertion.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CleartextEnforcementTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: MangaVerseDatabase
    private lateinit var prefs: PreferencesRepository
    private lateinit var store: MemorySecureStore
    private lateinit var server: MockWebServer
    private val now = 1_800_000_000_000L

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, MangaVerseDatabase::class.java).allowMainThreadQueries().build()
        prefs = PreferencesRepository(db, Clock { now })
        store = MemorySecureStore()
        server = MockWebServer().also { it.start() }
        CleartextGate.allowInsecure = false
    }

    @After fun tearDown() {
        server.shutdown()
        db.close()
        CleartextGate.allowInsecure = false
    }

    /** A sync client that talks real HTTP to the mock server, so requests can be counted. */
    private fun cloudOverRealHttp() = CloudSync(db, prefs, store, Clock { now }) { url ->
        RemoteApi.build(url, store)
    }

    private fun authBody() = """{"user":{"id":"u1","email":"a@b.co"},"tokens":{"access_token":"access-1","refresh_token":"refresh-1"}}"""

    @Test fun savedPlainHttpAddressStopsSendingRequestsWhenTheSwitchIsTurnedOff() = runBlocking {
        val cloud = cloudOverRealHttp()
        cloud.setInsecureServerAllowed(true)
        cloud.setBaseUrl(server.url("/").toString())
        server.enqueue(MockResponse().setBody(authBody()))

        cloud.signIn("a@b.co", "long-enough-password").getOrThrow()
        assertEquals("the allowed request reached the server", 1, server.requestCount)

        cloud.setInsecureServerAllowed(false)
        server.enqueue(MockResponse().setBody(authBody()))

        val refused = cloud.signIn("a@b.co", "long-enough-password")

        assertTrue("the request is refused", refused.isFailure)
        val cause = generateSequence(refused.exceptionOrNull()) { it.cause }.last()
        assertTrue(
            "the refusal comes from the policy, not from a socket error after sending",
            cause is CleartextPolicy.InsecureServerBlockedException
        )
        assertTrue(
            "the refusal tells the owner which switch to turn on",
            refused.exceptionOrNull()!!.message!!.contains("plain http", ignoreCase = true)
        )
        assertEquals("no request left the app after the switch went off", 1, server.requestCount)
    }

    @Test fun syncAfterTurningTheSwitchOffSendsNothing() = runBlocking {
        val cloud = cloudOverRealHttp()
        cloud.setInsecureServerAllowed(true)
        cloud.setBaseUrl(server.url("/").toString())
        server.enqueue(MockResponse().setBody(authBody()))
        cloud.signIn("a@b.co", "long-enough-password").getOrThrow()
        val before = server.requestCount

        cloud.setInsecureServerAllowed(false)
        val outcome = cloud.syncNow()

        assertTrue("sync reports the refusal", outcome.message.contains("plain", ignoreCase = true) || !outcome.ok)
        assertEquals("sync sent nothing", before, server.requestCount)
    }

    @Test fun httpsKeepsWorkingWithTheSwitchOff() = runBlocking {
        // The switch only ever governs plain http. A refusal here would break the normal remote backend.
        val api = RecordingApi()
        val cloud = CloudSync(db, prefs, store, Clock { now }) { api }
        cloud.setInsecureServerAllowed(false)
        cloud.setBaseUrl("https://mangaverse.example/")

        cloud.signIn("a@b.co", "long-enough-password").getOrThrow()

        assertEquals("the https call went through", 1, api.loginCalls)
    }

    private class RecordingApi : MangaVerseApi {
        var loginCalls = 0
        override suspend fun register(body: RegisterRequest): AuthDto {
            loginCalls++
            return AuthDto(UserDto("u1", body.email), TokensDto("access-1", "refresh-1"))
        }
        override suspend fun login(body: LoginRequest): AuthDto {
            loginCalls++
            return AuthDto(UserDto("u1", body.email), TokensDto("access-1", "refresh-1"))
        }
        override suspend fun refresh(body: RefreshRequest) = TokensDto("access-2", "refresh-2")
        override suspend fun logout(body: RefreshRequest) {}
        override suspend fun me() = UserDto("u1", "a@b.co")
        override suspend fun sync(body: SyncRequest) = SyncResponse(cursor = body.cursor)
        override suspend fun search(query: String, kind: String?, limit: Int, offset: Int) = CatalogSearchDto()
        override suspend fun providers() = CatalogProvidersDto()
        override suspend fun chapters(providerId: String, itemId: String, language: String, limit: Int, offset: Int) =
            CatalogChaptersDto()
        override suspend fun pages(providerId: String, chapterId: String, quality: String) = CatalogPagesDto()
        override suspend fun chapterStatus(providerId: String, chapterId: String) = ChapterStatusDto()
    }
}
