package com.mangaverse.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mangaverse.app.data.Shelf
import com.mangaverse.app.data.db.DownloadEntity
import com.mangaverse.app.data.db.LibraryEntity
import com.mangaverse.app.data.db.MangaEntity
import com.mangaverse.app.data.db.MangaVerseDatabase
import com.mangaverse.app.data.db.ReadingProgressEntity
import com.mangaverse.app.data.db.SyncState
import com.mangaverse.app.data.remote.AuthDto
import com.mangaverse.app.data.remote.CloudSync
import com.mangaverse.app.data.remote.DownloadDto
import com.mangaverse.app.data.remote.IssueDto
import com.mangaverse.app.data.remote.LibraryDto
import com.mangaverse.app.data.remote.LoginRequest
import com.mangaverse.app.data.remote.CatalogChaptersDto
import com.mangaverse.app.data.remote.ChapterStatusDto
import com.mangaverse.app.data.remote.CatalogPagesDto
import com.mangaverse.app.data.remote.CatalogProvidersDto
import com.mangaverse.app.data.remote.CatalogSearchDto
import com.mangaverse.app.data.remote.MangaVerseApi
import com.mangaverse.app.data.remote.MemorySecureStore
import com.mangaverse.app.data.remote.ProgressDto
import com.mangaverse.app.data.remote.RefreshRequest
import com.mangaverse.app.data.remote.RegisterRequest
import com.mangaverse.app.data.remote.SyncRequest
import com.mangaverse.app.data.remote.SyncResponse
import com.mangaverse.app.data.remote.TokensDto
import com.mangaverse.app.data.remote.UserDto
import com.mangaverse.app.data.repo.Clock
import com.mangaverse.app.data.repo.PreferencesRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A stand-in backend: records what the app sent and replays canned responses. */
private class FakeApi : MangaVerseApi {
    val syncRequests = mutableListOf<SyncRequest>()
    val responses = ArrayDeque<SyncResponse>()
    var failWith: Throwable? = null

    override suspend fun register(body: RegisterRequest) = AuthDto(UserDto("u1", body.email), TokensDto("access-1", "refresh-1"))
    override suspend fun login(body: LoginRequest) = AuthDto(UserDto("u1", body.email), TokensDto("access-1", "refresh-1"))
    override suspend fun refresh(body: RefreshRequest) = TokensDto("access-2", "refresh-2")
    override suspend fun logout(body: RefreshRequest) {}
    override suspend fun me() = UserDto("u1", "a@b.co")

    // Phase 4 catalogue gateway: unused by the sync tests, present because the API interface carries it.
    override suspend fun search(query: String, kind: String?, limit: Int, offset: Int) = CatalogSearchDto()
    override suspend fun providers() = CatalogProvidersDto()
    override suspend fun chapters(providerId: String, itemId: String, language: String, limit: Int, offset: Int) =
        CatalogChaptersDto()
    override suspend fun pages(providerId: String, chapterId: String, quality: String) = CatalogPagesDto()
    override suspend fun chapterStatus(providerId: String, chapterId: String) = ChapterStatusDto()

    override suspend fun sync(body: SyncRequest): SyncResponse {
        syncRequests += body
        failWith?.let { throw it }
        return responses.removeFirstOrNull() ?: SyncResponse(cursor = body.cursor, hasMore = false)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CloudSyncTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: MangaVerseDatabase
    private lateinit var prefs: PreferencesRepository
    private lateinit var store: MemorySecureStore
    private lateinit var api: FakeApi
    private lateinit var cloud: CloudSync
    private var now = 1_800_000_000_000L

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ctx, MangaVerseDatabase::class.java).allowMainThreadQueries().build()
        prefs = PreferencesRepository(db, Clock { now })
        store = MemorySecureStore()
        api = FakeApi()
        cloud = CloudSync(db, prefs, store, Clock { now }) { api }
        // These tests use plain-http LAN addresses, which the cleartext policy allows once the owner turns the
        // switch on. The refusal without it has its own test below.
        cloud.setInsecureServerAllowed(true)
        db.manga().upsertAll(listOf(
            manga("t01"), manga("t02")
        ))
    }

    @After fun tearDown() { db.close() }

    private fun manga(id: String) = MangaEntity(
        id = id, title = "Title $id", author = "A", kind = "Manga", status = "Ongoing", synopsis = "",
        chapterCount = 10, rating = 4f, source = "sample", sourceUpdatedAt = now, coverSeed = 1,
        featuredTag = null, isSample = true, remoteId = null, updatedAt = now, syncState = SyncState.SYNCED
    )

    private fun signIn() = runBlocking { cloud.signIn("a@b.co", "long-enough-password").getOrThrow() }

    @Test fun signInKeepsTokensOutOfTheDatabase() = runBlocking {
        signIn()
        assertEquals("access-1", store.readTokens()?.accessToken)
        assertEquals("a@b.co", cloud.signedInEmail())
        // nothing token-shaped is written to preferences
        assertEquals(null, prefs.value("local.access_token"))
    }

    @Test fun syncPushesPendingRowsAndMarksThemSynced() = runBlocking {
        signIn()
        db.library().upsert(LibraryEntity("t01", Shelf.Reading.name, now, now, SyncState.PENDING))
        db.progress().upsert(ReadingProgressEntity("t01", 4.0, 12, 20, now, SyncState.PENDING))
        db.downloads().upsert(DownloadEntity("d1", "t01", 4, "Completed", 1f, 18.4f, null, now, now, SyncState.PENDING))

        val outcome = cloud.syncNow()

        assertTrue(outcome.message, outcome.ok)
        val sent = api.syncRequests.single()
        assertEquals(1, sent.library.size)
        assertEquals(1, sent.progress.size)
        assertEquals(1, sent.downloads.size)
        assertEquals("t01", sent.library.first().mangaId)
        assertEquals(4.0, sent.progress.first().chapterNumber, 0.0001)
        assertEquals(SyncState.SYNCED, db.library().get("t01")!!.syncState)
        assertEquals(SyncState.SYNCED, db.progress().get("t01")!!.syncState)
        assertEquals(SyncState.SYNCED, db.downloads().get("d1")!!.syncState)
        assertEquals(0, db.library().pending().size)
    }

    @Test fun syncSendsLibraryTombstoneWithItsShelf() = runBlocking {
        signIn()
        db.library().upsert(LibraryEntity("t01", Shelf.Reading.name, now, now, SyncState.SYNCED))
        val library = com.mangaverse.app.data.repo.LibraryRepository(db, Clock { now })
        library.remove("t01")

        cloud.syncNow()

        val sent = api.syncRequests.single().library.single()
        assertTrue(sent.deleted)
        assertEquals("Reading", sent.shelf)
        assertEquals("tombstones are dropped once the server took them", 0, db.tombstones().all().size)
    }

    @Test fun pulledRowWinsWhenItIsNewer() = runBlocking {
        signIn()
        db.library().upsert(LibraryEntity("t01", Shelf.Reading.name, now, now, SyncState.SYNCED))
        api.responses += SyncResponse(
            cursor = 9, hasMore = false,
            library = listOf(LibraryDto("t01", "Completed", now, now + 5_000, false))
        )

        val outcome = cloud.syncNow()

        assertEquals(1, outcome.pulled)
        assertEquals("Completed", db.library().get("t01")!!.shelf)
        assertEquals(now + 5_000, db.library().get("t01")!!.updatedAt)
        assertEquals(SyncState.SYNCED, db.library().get("t01")!!.syncState)
        assertEquals(9L, prefs.value(CloudSync.KEY_CURSOR)?.toLong())
    }

    @Test fun newerLocalRowIsNotOverwrittenByAnOlderServerRow() = runBlocking {
        signIn()
        db.library().upsert(LibraryEntity("t01", Shelf.Reading.name, now, now + 9_000, SyncState.SYNCED))
        api.responses += SyncResponse(cursor = 4, library = listOf(LibraryDto("t01", "Dropped", now, now + 1_000, false)))

        cloud.syncNow()

        assertEquals(Shelf.Reading.name, db.library().get("t01")!!.shelf)
        assertEquals(now + 9_000, db.library().get("t01")!!.updatedAt)
    }

    @Test fun serverDeleteRemovesTheLocalRow() = runBlocking {
        signIn()
        db.library().upsert(LibraryEntity("t01", Shelf.Reading.name, now, now, SyncState.SYNCED))
        api.responses += SyncResponse(cursor = 5, library = listOf(LibraryDto("t01", "Reading", now, now + 1_000, true)))

        cloud.syncNow()

        assertNull(db.library().get("t01"))
    }

    @Test fun rowsForTitlesThisDeviceDoesNotHaveAreCountedAndSkipped() = runBlocking {
        signIn()
        api.responses += SyncResponse(
            cursor = 6,
            library = listOf(LibraryDto("t99", "Reading", now, now, false)),
            progress = listOf(ProgressDto("t99", 1.0, 1, 10, now))
        )

        val outcome = cloud.syncNow()

        assertTrue(outcome.skipped >= 2)
        assertNull(db.library().get("t99"))
        assertNull(db.progress().get("t99"))
    }

    @Test fun syncWithoutSignInDoesNothing() = runBlocking {
        val outcome = cloud.syncNow()
        assertFalse(outcome.ok)
        assertEquals("Not signed in", outcome.message)
        assertTrue(api.syncRequests.isEmpty())
    }

    @Test fun pagesAreFollowedUntilHasMoreIsFalse() = runBlocking {
        signIn()
        api.responses += SyncResponse(cursor = 3, hasMore = true, progress = listOf(ProgressDto("t01", 1.0, 2, 20, now)))
        api.responses += SyncResponse(cursor = 8, hasMore = false, progress = listOf(ProgressDto("t02", 2.0, 3, 20, now + 1)))

        val outcome = cloud.syncNow()

        assertEquals(2, api.syncRequests.size)
        assertEquals(3L, api.syncRequests[1].cursor)
        assertEquals(2, outcome.pulled)
        assertEquals(2.0, db.progress().get("t02")!!.chapterNumber, 0.0001)
        assertEquals(8L, prefs.value(CloudSync.KEY_CURSOR)?.toLong())
    }

    @Test fun conflictsFromTheServerAreReported() = runBlocking {
        signIn()
        db.library().upsert(LibraryEntity("t01", Shelf.Reading.name, now, now, SyncState.PENDING))
        api.responses += SyncResponse(
            cursor = 2,
            library = listOf(LibraryDto("t01", "Reading", now, now, false)),
            conflicts = listOf(IssueDto("library", "t01", "server has a newer or equal version"))
        )

        val outcome = cloud.syncNow()

        assertEquals(1, outcome.conflicts)
        assertTrue(outcome.message.contains("kept the server copy"))
        assertEquals("a tie keeps the server row and stops the row flapping", SyncState.SYNCED, db.library().get("t01")!!.syncState)
    }

    @Test fun networkFailureIsReportedAndRowsStayPending() = runBlocking {
        signIn()
        db.library().upsert(LibraryEntity("t01", Shelf.Reading.name, now, now, SyncState.PENDING))
        api.failWith = java.io.IOException("boom")

        val outcome = cloud.syncNow()

        assertFalse(outcome.ok)
        assertTrue(outcome.message.startsWith("Cannot reach the server"))
        assertEquals(SyncState.PENDING, db.library().get("t01")!!.syncState)
    }

    @Test fun serverAddressIsNormalised() = runBlocking {
        assertEquals("http://192.168.1.24:8000/", cloud.setBaseUrl(" 192.168.1.24:8000 "))
        assertEquals("http://192.168.1.24:8000/", cloud.baseUrl())
        assertEquals("https://sync.example.com/", cloud.setBaseUrl("https://sync.example.com"))
    }

    @Test fun aPathInTheServerAddressIsRefused() = runBlocking {
        // The app joins its own paths onto this address, so a path here sends every request to the wrong
        // place and the server answers 404 with nothing to explain it. Refuse it and say what to type.
        val error = runCatching { cloud.setBaseUrl("http://192.168.1.39:8001/api") }.exceptionOrNull()
        assertTrue("expected a refusal, got " + error, error is IllegalArgumentException)
        assertTrue(error!!.message!!, error.message!!.contains("Enter only the server address"))
    }

    @Test fun aQueryOrFragmentInTheServerAddressIsRefused() = runBlocking {
        assertTrue(runCatching { cloud.setBaseUrl("192.168.1.39:8001?x=1") }.exceptionOrNull()
            is IllegalArgumentException)
    }

    @Test fun theStoredAddressIsAlwaysOneHostWithOneTrailingSlash() = runBlocking {
        assertEquals("http://192.168.1.24:8000/", cloud.setBaseUrl("192.168.1.24:8000//"))
        assertEquals("http://192.168.1.24:8000/", cloud.setBaseUrl("http://192.168.1.24:8000/"))
        assertEquals("https://sync.example.com/", cloud.setBaseUrl("https://sync.example.com/"))
    }

    @Test fun aPlainHttpLanAddressIsRefusedUntilTheSwitchIsOn() = runBlocking {
        cloud.setInsecureServerAllowed(false)
        val refused = runCatching { cloud.setBaseUrl("192.168.1.24:8000") }.exceptionOrNull()
        assertTrue("expected a refusal, got " + refused, refused is IllegalArgumentException)
        assertTrue(refused!!.message!!, refused.message!!.contains("Allow plain-HTTP local server"))
        assertEquals("https://mangaverse.example/", cloud.setBaseUrl("https://mangaverse.example"))
        cloud.setInsecureServerAllowed(true)
        val public = runCatching { cloud.setBaseUrl("http://mangadex.org") }.exceptionOrNull()
        assertTrue("expected a refusal, got " + public, public is IllegalArgumentException)
    }

    // --- regression tests for the 0.4.1 review ---

    @Test fun conflictedRowIsNotMarkedSynced() = runBlocking {
        signIn()
        db.library().upsert(LibraryEntity("t01", Shelf.Reading.name, now, now, SyncState.PENDING))
        api.responses += SyncResponse(
            cursor = 2,
            conflicts = listOf(IssueDto("library", "t01", "server has a newer or equal version"))
        )

        val outcome = cloud.syncNow()

        assertEquals(1, outcome.conflicts)
        assertEquals("a row the server refused must stay pending", SyncState.PENDING, db.library().get("t01")!!.syncState)
        assertEquals("the next sync must re-pull so the tie can be resolved",
            0L, prefs.value(CloudSync.KEY_CURSOR)?.toLong())
    }

    @Test fun conflictResolvedByTheSamePullIsMarkedSynced() = runBlocking {
        signIn()
        db.library().upsert(LibraryEntity("t01", Shelf.Reading.name, now, now, SyncState.PENDING))
        api.responses += SyncResponse(
            cursor = 2,
            library = listOf(LibraryDto("t01", "Completed", now, now, false)),
            conflicts = listOf(IssueDto("library", "t01", "server has a newer or equal version"))
        )

        cloud.syncNow()

        assertEquals("Completed", db.library().get("t01")!!.shelf)
        assertEquals(SyncState.SYNCED, db.library().get("t01")!!.syncState)
    }

    @Test fun rejectedChangeStaysRetryable() = runBlocking {
        signIn()
        db.progress().upsert(ReadingProgressEntity("t01", 1.0, 1, 10, now, SyncState.PENDING))
        api.responses += SyncResponse(
            cursor = 0,
            rejected = listOf(IssueDto("progress", "t01", "updated_at is too far in the future"))
        )

        val outcome = cloud.syncNow()

        assertEquals(1, outcome.rejected)
        assertEquals("a rejected row must stay pending so it can be retried",
            SyncState.PENDING, db.progress().get("t01")!!.syncState)
    }

    @Test fun oldServerTombstoneDoesNotEraseANewerLocalRow() = runBlocking {
        signIn()
        // deleted on another device at now-10s, then re-added here at now
        db.library().upsert(LibraryEntity("t01", Shelf.Reading.name, now, now, SyncState.SYNCED))
        api.responses += SyncResponse(
            cursor = 5,
            library = listOf(LibraryDto("t01", "Reading", now - 10_000, now - 10_000, true))
        )

        cloud.syncNow()

        assertNotNull("an old deletion must not erase a newer local re-add", db.library().get("t01"))
        assertEquals(now, db.library().get("t01")!!.updatedAt)
    }

    @Test fun newerServerTombstoneStillDeletesTheLocalRow() = runBlocking {
        signIn()
        db.library().upsert(LibraryEntity("t01", Shelf.Reading.name, now, now, SyncState.SYNCED))
        api.responses += SyncResponse(
            cursor = 6,
            library = listOf(LibraryDto("t01", "Reading", now, now + 1_000, true))
        )

        cloud.syncNow()

        assertNull(db.library().get("t01"))
    }

    @Test fun oldDownloadTombstoneDoesNotEraseANewerLocalRecord() = runBlocking {
        signIn()
        db.downloads().upsert(DownloadEntity("d1", "t01", 4, "Completed", 1f, 18.4f, null, now, now, SyncState.SYNCED))
        api.responses += SyncResponse(
            cursor = 7,
            downloads = listOf(DownloadDto("d1", "t01", 4, "Completed", 1f, 18.4f, now - 5_000, true))
        )

        cloud.syncNow()

        assertNotNull(db.downloads().get("d1"))
    }

    @Test fun olderPushDoesNotResurrectADeletedRow() = runBlocking {
        signIn()
        // the delete happened here at now; a stale local edit from now-5s must not win
        db.library().upsert(LibraryEntity("t01", Shelf.Reading.name, now, now, SyncState.SYNCED))
        api.responses += SyncResponse(cursor = 3, library = listOf(LibraryDto("t01", "Reading", now, now, true)))

        cloud.syncNow()

        assertNull(db.library().get("t01"))
        assertEquals("the delete is not pushed back as a live row", 0, db.library().pending().size)
    }
}
