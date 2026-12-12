package com.mangaverse.app.data.remote

import com.mangaverse.app.BuildConfig
import com.mangaverse.app.data.Shelf
import com.mangaverse.app.data.db.DownloadEntity
import com.mangaverse.app.data.db.LibraryEntity
import com.mangaverse.app.data.db.MangaVerseDatabase
import com.mangaverse.app.data.db.ReadingProgressEntity
import com.mangaverse.app.data.db.SyncState
import com.mangaverse.app.data.db.SyncTombstoneEntity
import com.mangaverse.app.data.repo.Clock
import com.mangaverse.app.data.repo.PreferencesRepository
import com.mangaverse.app.data.repo.SystemClock
import java.util.UUID

/** What one sync did, in words the Profile screen can show as-is. */
data class SyncOutcome(
    val ok: Boolean,
    val message: String,
    val pushed: Int = 0,
    val pulled: Int = 0,
    val conflicts: Int = 0,
    val rejected: Int = 0,
    val skipped: Int = 0
)

/**
 * Accounts and cloud sync against the MangaVerse backend.
 *
 * Room stays the source of truth: nothing here reads the UI's data or invents state. A sync pushes
 * the rows this device changed, then pulls everything the server has after the stored cursor and
 * applies it last-write-wins on `updatedAt`, the same rule the server applies
 * (backend/docs/API.md, "Conflict policy").
 *
 * Only library, reading progress and download *metadata* sync. Reading history, preferences and
 * download files stay on this device: the backend has no endpoint for them in this phase.
 */
class CloudSync(
    private val db: MangaVerseDatabase,
    private val prefs: PreferencesRepository,
    private val store: SecureStore,
    private val clock: Clock = SystemClock,
    private val apiFactory: (String) -> MangaVerseApi = { url -> RemoteApi.build(url, store, {}, BuildConfig.DEBUG) }
) {
    private var cached: Pair<String, MangaVerseApi>? = null

    // --- server address ---
    suspend fun baseUrl(): String {
        // Refresh the live policy flag here, because every request path asks for the base URL first. That is
        // what makes turning the switch off block a URL that was saved while it was on.
        CleartextGate.allowInsecure = insecureServerAllowed()
        return prefs.value(KEY_BASE_URL)?.takeIf { it.isNotBlank() } ?: defaultBaseUrl
    }

    /**
     * Accepts "192.168.1.24:8000", "http://192.168.1.24:8000" or a full URL; returns what was stored.
     *
     * The result is always scheme://host[:port]/ and nothing else. A path in the field is refused rather
     * than silently kept: the app joins its own paths onto this address, so "host:8000/api" would send
     * every request to /api/v1/... and the server would answer 404 with nothing on screen to explain it.
     */
    suspend fun setBaseUrl(raw: String): String {
        var url = raw.trim()
        require(url.isNotEmpty()) { "Enter the server address" }
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "http://$url"
        val parsed = runCatching { java.net.URI(url) }.getOrNull()
        require(parsed != null && !parsed.host.isNullOrBlank()) {
            "Enter the server address, for example 192.168.1.24:8000"
        }
        val path = parsed.path.orEmpty().trimEnd('/')
        require(path.isEmpty()) {
            "Enter only the server address, for example 192.168.1.24:8000. A path such as /api is not part of it."
        }
        require(parsed.query == null && parsed.fragment == null) {
            "Enter only the server address, for example 192.168.1.24:8000."
        }
        val port = if (parsed.port == -1) "" else ":${parsed.port}"
        val normalised = parsed.scheme + "://" + parsed.host + port + "/"
        // Plain http to a LAN server is the owner's normal setup, but it must be a deliberate choice and it
        // must be a private address. See CleartextPolicy for exactly what is permitted and why.
        val verdict = CleartextPolicy.check(normalised, insecureServerAllowed())
        if (verdict is CleartextPolicy.Verdict.Refused) throw IllegalArgumentException(verdict.reason)
        prefs.set(KEY_BASE_URL, normalised)
        cached = null
        return normalised
    }

    // --- session ---
    /** The owner's explicit choice to allow a plain-HTTP server on his own network. Off by default. */
    suspend fun insecureServerAllowed(): Boolean =
        prefs.value(KEY_ALLOW_INSECURE)?.toBooleanStrictOrNull() ?: false

    suspend fun setInsecureServerAllowed(allowed: Boolean) {
        prefs.set(KEY_ALLOW_INSECURE, allowed.toString())
        CleartextGate.allowInsecure = allowed
        cached = null
    }

    suspend fun signedInEmail(): String? = prefs.value(KEY_EMAIL)?.takeIf { it.isNotBlank() }

    suspend fun isSignedIn(): Boolean = store.readTokens() != null

    suspend fun signIn(email: String, password: String): Result<Unit> = call {
        val auth = api().login(LoginRequest(email.trim().lowercase(), password))
        accept(auth, email.trim().lowercase())
    }

    suspend fun createAccount(email: String, password: String): Result<Unit> = call {
        val auth = api().register(RegisterRequest(email.trim().lowercase(), password))
        accept(auth, email.trim().lowercase())
    }

    suspend fun signOut() {
        val tokens = store.readTokens()
        if (tokens != null) runCatching { api().logout(RefreshRequest(tokens.refreshToken)) }
        store.clearTokens()
        prefs.set(KEY_EMAIL, "")
    }

    private suspend fun accept(auth: AuthDto, email: String) {
        store.writeTokens(StoredTokens(auth.tokens.accessToken, auth.tokens.refreshToken))
        prefs.set(KEY_EMAIL, email)
    }

    // --- sync ---
    suspend fun syncNow(): SyncOutcome {
        if (store.readTokens() == null) return SyncOutcome(false, "Not signed in")
        val deviceId = deviceId()
        val libRows = db.library().pending().take(BATCH)
        val progRows = db.progress().pending().take(BATCH)
        val dlRows = db.downloads().pending().take(BATCH)
        val tombstones = db.tombstones().all()
        val libTombs = tombstones.filter { it.entity == "library" }.take(BATCH)
        val dlTombs = tombstones.filter { it.entity == "downloads" }.take(BATCH)

        val push = SyncRequest(
            deviceId = deviceId,
            cursor = cursor(),
            library = libRows.map { LibraryDto(it.mangaId, it.shelf, it.addedAt, it.updatedAt, false) } +
                libTombs.map { LibraryDto(it.entityKey, it.payload ?: Shelf.PlanToRead.name, it.deletedAt, it.deletedAt, true) },
            progress = progRows.map { ProgressDto(it.mangaId, it.chapterNumber, it.page, it.totalPages, it.updatedAt) },
            downloads = dlRows.map { DownloadDto(it.id, it.mangaId, it.chapterNumber, it.state, it.progress, it.sizeMb, it.updatedAt, false) } +
                dlTombs.map { downloadTombstoneDto(it.entityKey, it.payload, it.deletedAt) }
        )

        var pushed = 0
        var pulled = 0
        var conflicts = 0
        var rejected = 0
        var skipped = 0
        var cursor = cursor()
        var resetCursor = false
        var pages = 0
        var request = push

        while (pages < MAX_PAGES) {
            val response = try {
                api().sync(request)
            } catch (error: Throwable) {
                return SyncOutcome(false, apiErrorMessage(error), pushed, pulled, conflicts, rejected, skipped)
            }
            conflicts += response.conflicts.size
            rejected += response.rejected.size

            // Pull first: a row the server refused may be resolved by the server's own copy arriving
            // in this same response, and it must not be marked synced until we know that.
            val applied = applyPulled(response)
            pulled += applied.first
            skipped += applied.second

            if (pages == 0) {
                pushed = push.library.size + push.progress.size + push.downloads.size
                val refused = (response.conflicts + response.rejected).map { it.entity to it.key }.toSet()
                acknowledgePush(libRows, progRows, dlRows, refused)
                forgetPushedTombstones(libTombs, dlTombs, response)
                if (hasUnresolvedConflict(response)) {
                    // The server holds a version it did not send us. Re-pull everything next time
                    // rather than pushing the same losing row forever.
                    resetCursor = true
                }
            }

            cursor = response.cursor
            pages++
            if (!response.hasMore) break
            request = SyncRequest(deviceId = deviceId, cursor = cursor)
        }

        prefs.set(KEY_CURSOR, (if (resetCursor) 0L else cursor).toString())

        val parts = buildList {
            add("$pushed sent")
            add("$pulled received")
            if (conflicts > 0) add("$conflicts kept the server copy")
            if (rejected > 0) add("$rejected refused by the server, kept for retry")
            if (skipped > 0) add("$skipped for titles this device does not have")
        }
        return SyncOutcome(true, "Synced: " + parts.joinToString(", "), pushed, pulled, conflicts, rejected, skipped)
    }

    /** True when the server reported a conflict for a row it did not also send back in this response. */
    private fun hasUnresolvedConflict(response: SyncResponse): Boolean {
        val returned = buildSet {
            response.library.forEach { add("library" to it.mangaId) }
            response.progress.forEach { add("progress" to it.mangaId) }
            response.downloads.forEach { add("downloads" to it.id) }
        }
        return response.conflicts.any { (it.entity to it.key) !in returned }
    }

    /**
     * Marks a row synced only when it still holds exactly what was sent, so a write during the call
     * is not lost. Rows the server put in `conflicts` or `rejected` are never acknowledged: a
     * rejected row stays pending and is retried, a conflicted row is left to the pulled copy.
     */
    private suspend fun acknowledgePush(
        libRows: List<LibraryEntity>,
        progRows: List<ReadingProgressEntity>,
        dlRows: List<DownloadEntity>,
        refused: Set<Pair<String, String>>
    ) {
        for (row in libRows) {
            if (("library" to row.mangaId) in refused) continue
            val now = db.library().get(row.mangaId)
            if (now != null && now.updatedAt == row.updatedAt && now.shelf == row.shelf) {
                db.library().upsert(now.copy(syncState = SyncState.SYNCED))
            }
        }
        for (row in progRows) {
            if (("progress" to row.mangaId) in refused) continue
            val now = db.progress().get(row.mangaId)
            if (now != null && now.updatedAt == row.updatedAt && now.chapterNumber == row.chapterNumber && now.page == row.page) {
                db.progress().upsert(now.copy(syncState = SyncState.SYNCED))
            }
        }
        for (row in dlRows) {
            if (("downloads" to row.id) in refused) continue
            val now = db.downloads().get(row.id)
            if (now != null && now.updatedAt == row.updatedAt) {
                db.downloads().upsert(now.copy(syncState = SyncState.SYNCED))
            }
        }
    }

    /** A tombstone is only dropped once the server has actually taken it. */
    private suspend fun forgetPushedTombstones(
        libTombs: List<SyncTombstoneEntity>,
        dlTombs: List<SyncTombstoneEntity>,
        response: SyncResponse
    ) {
        val refused = (response.conflicts + response.rejected).map { it.entity to it.key }.toSet()
        for (t in libTombs) if (("library" to t.entityKey) !in refused) db.tombstones().forget("library", t.entityKey)
        for (t in dlTombs) if (("downloads" to t.entityKey) !in refused) db.tombstones().forget("downloads", t.entityKey)
    }

    /**
     * Applies one pulled page with the same last-write-wins rule the server uses. A pulled delete is
     * applied only when it is at least as new as the local row, so a deletion made on another device
     * before a local re-add cannot erase the re-add.
     *
     * Returns (rows applied, rows skipped because the title is not local).
     */
    private suspend fun applyPulled(response: SyncResponse): Pair<Int, Int> {
        var applied = 0
        var skipped = 0

        for (dto in response.library) {
            val local = db.library().get(dto.mangaId)
            if (dto.deleted) {
                if (local == null) {
                    db.tombstones().forget("library", dto.mangaId)
                } else if (dto.updatedAt >= local.updatedAt) {
                    db.library().delete(dto.mangaId)
                    db.tombstones().forget("library", dto.mangaId)
                    applied++
                }
                continue
            }
            if (db.manga().get(dto.mangaId) == null) { skipped++; continue }
            if (local == null || dto.updatedAt >= local.updatedAt) {
                db.library().upsert(LibraryEntity(dto.mangaId, dto.shelf, dto.addedAt, dto.updatedAt, SyncState.SYNCED))
                db.tombstones().forget("library", dto.mangaId)
                applied++
            }
        }

        for (dto in response.progress) {
            if (db.manga().get(dto.mangaId) == null) { skipped++; continue }
            val local = db.progress().get(dto.mangaId)
            if (local == null || dto.updatedAt >= local.updatedAt) {
                db.progress().upsert(
                    ReadingProgressEntity(dto.mangaId, dto.chapterNumber, dto.page, dto.totalPages, dto.updatedAt, SyncState.SYNCED)
                )
                applied++
            }
        }

        for (dto in response.downloads) {
            val local = db.downloads().get(dto.id)
            if (dto.deleted) {
                if (local == null) {
                    db.tombstones().forget("downloads", dto.id)
                } else if (dto.updatedAt >= local.updatedAt) {
                    db.downloads().delete(dto.id)
                    db.tombstones().forget("downloads", dto.id)
                    applied++
                }
                continue
            }
            if (db.manga().get(dto.mangaId) == null) { skipped++; continue }
            if (local == null || dto.updatedAt >= local.updatedAt) {
                db.downloads().upsert(
                    DownloadEntity(
                        id = dto.id, mangaId = dto.mangaId, chapterNumber = dto.chapterNumber, state = dto.state,
                        progress = dto.progress, sizeMb = dto.sizeMb, note = local?.note,
                        createdAt = local?.createdAt ?: clock.now(), updatedAt = dto.updatedAt,
                        syncState = SyncState.SYNCED
                    )
                )
                applied++
            }
        }
        return applied to skipped
    }

    private fun downloadTombstoneDto(id: String, payload: String?, deletedAt: Long): DownloadDto {
        val parts = payload?.split("|")
        return DownloadDto(
            id = id,
            mangaId = parts?.getOrNull(0) ?: "unknown",
            chapterNumber = parts?.getOrNull(1)?.toIntOrNull() ?: 0,
            state = parts?.getOrNull(2)?.takeIf { it in DOWNLOAD_STATES } ?: "Queued",
            progress = parts?.getOrNull(3)?.toFloatOrNull() ?: 0f,
            sizeMb = parts?.getOrNull(4)?.toFloatOrNull() ?: 0f,
            updatedAt = deletedAt,
            deleted = true
        )
    }

    private suspend fun cursor(): Long = prefs.value(KEY_CURSOR)?.toLongOrNull() ?: 0L

    private suspend fun deviceId(): String {
        prefs.value(KEY_DEVICE)?.takeIf { it.isNotBlank() }?.let { return it }
        val id = "android-" + UUID.randomUUID().toString().replace("-", "").take(12)
        prefs.set(KEY_DEVICE, id)
        return id
    }

    private suspend fun api(): MangaVerseApi {
        val url = baseUrl()
        // Enforced on every call, not once at save time: the switch can be turned off while a URL is stored.
        CleartextGate.enforce(url)
        cached?.let { if (it.first == url) return it.second }
        val built = apiFactory(url)
        cached = url to built
        return built
    }

    private suspend fun <T> call(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (error: Throwable) {
        Result.failure(IllegalStateException(apiErrorMessage(error), error))
    }

    companion object {
        const val DEFAULT_DEBUG_URL = "http://10.0.2.2:8000/"
        const val DEFAULT_RELEASE_URL = "https://api.mangaverse.example/"
        const val KEY_BASE_URL = "local.api_base_url"
        /** "Allow plain-HTTP local server" in Profile. CleartextPolicy reads it; nothing else does. */
        const val KEY_ALLOW_INSECURE = "local.allow_insecure_server"
        const val KEY_CURSOR = "local.sync_cursor"
        const val KEY_DEVICE = "local.device_id"
        const val KEY_EMAIL = "local.account_email"
        private const val MAX_PAGES = 20
        private const val BATCH = 500
        private val DOWNLOAD_STATES = setOf("Queued", "Downloading", "Paused", "Failed", "Completed")

        /** Debug builds default to the emulator's alias for this machine; release needs a real HTTPS host. */
        val defaultBaseUrl: String get() = if (BuildConfig.DEBUG) DEFAULT_DEBUG_URL else DEFAULT_RELEASE_URL
    }
}
