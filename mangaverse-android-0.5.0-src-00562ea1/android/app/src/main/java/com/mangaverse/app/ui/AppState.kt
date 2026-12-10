package com.mangaverse.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import com.mangaverse.app.data.*
import com.mangaverse.app.data.repo.CatalogItem
import com.mangaverse.app.data.repo.CatalogSource
import com.mangaverse.app.data.repo.UserPrefs
import com.mangaverse.app.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * UI state, backed by the Room database through the repositories (phase 2).
 *
 * Reads: each repository Flow is collected into Compose state, so screens recompose when the
 * database changes. Writes: every mutation goes through a repository inside [scope]; the screens
 * then see the stored result, not a local copy. Preferences are applied to state immediately and
 * then stored. Only navigation (tab, open title) stays in memory, as it should.
 */
class MangaVerseAppState(private val container: AppContainer, private val scope: CoroutineScope) {

    var tab by mutableStateOf(Destination.Discover)
    var openTitleId by mutableStateOf<String?>(null)

    var titles by mutableStateOf<List<MangaTitle>>(emptyList()); private set
    var library by mutableStateOf<List<LibraryEntry>>(emptyList()); private set
    var history by mutableStateOf<List<HistoryEntry>>(emptyList()); private set
    var downloads by mutableStateOf<List<DownloadTask>>(emptyList()); private set
    var stats by mutableStateOf(ReadingStats(0, 0, 0, 0, List(7) { 0 })); private set
    var prefs by mutableStateOf(UserPrefs()); private set
    /** False until the first database read has landed, so screens can avoid flashing "empty". */
    var loaded by mutableStateOf(false); private set

    // --- account and cloud sync (phase 3) ---
    var signedInEmail by mutableStateOf<String?>(null); private set
    var serverUrl by mutableStateOf(""); private set
    var cloudStatus by mutableStateOf("Not synced yet"); private set
    var cloudError by mutableStateOf<String?>(null); private set
    var cloudBusy by mutableStateOf(false); private set

    // --- phase 4: real catalogue metadata, through the backend gateway only ---
    var catalogItems by mutableStateOf<List<CatalogItem>>(emptyList()); private set
    var catalogSources by mutableStateOf<List<CatalogSource>>(emptyList()); private set
    var catalogKind by mutableStateOf("All"); private set
    var catalogQuery by mutableStateOf(""); private set
    var catalogLoading by mutableStateOf(false); private set
    var catalogError by mutableStateOf<String?>(null); private set
    /** True when the list on screen came from the saved cache because the server was unreachable. */
    var catalogOffline by mutableStateOf(false); private set
    /** True when the backend answered but at least one source failed. */
    var catalogDegraded by mutableStateOf(false); private set
    private var catalogJob: Job? = null

    private val jobs = mutableListOf<Job>()

    init {
        // No sample seeding here: an install must never show invented manga, library rows, history or
        // downloads. SampleSeeder is kept for tests and previews only.
        jobs += collect(container.catalog.observeTitles()) { titles = it; loaded = true }
        jobs += collect(container.catalogGateway.observeCached()) { cached ->
            // The cache fills the screen only while there is nothing fresher to show.
            if (catalogItems.isEmpty() && !catalogLoading) catalogItems = cached
        }
        jobs += collect(container.library.observe()) { library = it }
        jobs += collect(container.reading.observeHistory()) { history = it }
        jobs += collect(container.downloads.observe()) { downloads = it }
        jobs += collect(container.reading.observeStats()) { stats = it }
        jobs += collect(container.preferences.observe()) { prefs = it }
        jobs += scope.launch {
            serverUrl = container.cloud.baseUrl()
            signedInEmail = if (container.cloud.isSignedIn()) container.cloud.signedInEmail() else null
            if (signedInEmail != null) {
                runSync(automatic = true)
                refreshCatalogue()
            }
        }
    }

    private fun <T> collect(flow: Flow<T>, sink: (T) -> Unit): Job = scope.launch { flow.collect { sink(it) } }

    fun close() { jobs.forEach { it.cancel() } }

    // --- catalogue (phase 4) ---
    /** Runs a catalogue search through the backend. Typing is debounced; every call is cancellable. */
    fun searchCatalogue(query: String, kind: String = catalogKind) {
        catalogQuery = query
        catalogKind = kind
        catalogJob?.cancel()
        catalogLoading = true
        catalogError = null
        catalogJob = scope.launch {
            delay(250)
            runCatching { container.catalogGateway.search(query, kind) }
                .onSuccess { outcome ->
                    catalogItems = outcome.items
                    if (outcome.sources.isNotEmpty()) catalogSources = outcome.sources
                    catalogOffline = outcome.offline
                    catalogDegraded = outcome.degraded
                }
                .onFailure { error ->
                    catalogError = when {
                        error is retrofit2.HttpException && error.code() == 401 ->
                            "Sign in from Profile to load the catalogue."
                        error is java.io.IOException -> "Could not reach the server."
                        else -> error.message ?: "Could not load the catalogue."
                    }
                }
            catalogLoading = false
        }
    }

    fun setCatalogueKind(kind: String) = searchCatalogue(catalogQuery, kind)
    fun retryCatalogue() = searchCatalogue(catalogQuery, catalogKind)

    /** Loads the catalogue and the live source list (used on first open and after signing in). */
    fun refreshCatalogue() {
        searchCatalogue(catalogQuery, catalogKind)
        scope.launch { catalogSources = container.catalogGateway.sources().ifEmpty { catalogSources } }
    }

    fun catalogueItem(id: String): CatalogItem? = catalogItems.firstOrNull { it.id == id }

    /** "Metadata: MangaDex, MangaUpdates" - only sources the backend says are enabled. */
    val catalogueAttribution: String
        get() = catalogSources.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.name }?.let { "Metadata from $it" }
            ?: catalogItems.firstOrNull()?.attribution.orEmpty()

    // --- catalogue views (curation of the sample catalogue; real lists arrive with providers) ---
    fun title(id: String): MangaTitle? = titles.firstOrNull { it.id == id }
    private fun pick(vararg ids: String) = ids.mapNotNull { id -> titles.firstOrNull { it.id == id } }
    val featured: List<MangaTitle> get() = titles.filter { it.featuredTag != null }
    val trending: List<MangaTitle> get() = pick("t04", "t07", "t12", "t01", "t05", "t10")
    val popularManhwa: List<MangaTitle> get() = titles.filter { it.kind == TitleKind.Manhwa }
    val recentlyUpdated: List<MangaTitle> get() = pick("t08", "t13", "t07", "t01", "t04", "t12")
    val newReleases: List<MangaTitle> get() = pick("t16", "t14", "t11", "t06", "t09", "t02")

    fun chapters(titleId: String, limit: Int = 12): Flow<List<Int>> = container.catalog.observeLatestChapters(titleId, limit)

    // --- theme and preferences ---
    var themeMode: ThemeMode
        get() = ThemeMode.entries.firstOrNull { it.name == prefs.themeMode } ?: ThemeMode.Dark
        set(v) = edit("theme_mode", v.name) { copy(themeMode = v.name) }
    var wifiOnly: Boolean
        get() = prefs.wifiOnly
        set(v) = edit("wifi_only", v.toString()) { copy(wifiOnly = v) }
    var concurrentDownloads: Float
        get() = prefs.concurrentDownloads
        set(v) = edit("concurrent_downloads", v.toString()) { copy(concurrentDownloads = v) }
    var autoCleanup: Boolean
        get() = prefs.autoCleanup
        set(v) = edit("auto_cleanup", v.toString()) { copy(autoCleanup = v) }
    var storageLimitGb: Float
        get() = prefs.storageLimitGb
        set(v) = edit("storage_limit_gb", v.toString()) { copy(storageLimitGb = v) }
    var readerMode: String
        get() = prefs.readerMode
        set(v) = edit("reader_mode", v) { copy(readerMode = v) }
    var readingDirection: String
        get() = prefs.readingDirection
        set(v) = edit("reading_direction", v) { copy(readingDirection = v) }
    var fitMode: String
        get() = prefs.fitMode
        set(v) = edit("fit_mode", v) { copy(fitMode = v) }
    var keepScreenOn: Boolean
        get() = prefs.keepScreenOn
        set(v) = edit("keep_screen_on", v.toString()) { copy(keepScreenOn = v) }
    var notifyNewChapters: Boolean
        get() = prefs.notifyNewChapters
        set(v) = edit("notify_new_chapters", v.toString()) { copy(notifyNewChapters = v) }
    var notifyDownloads: Boolean
        get() = prefs.notifyDownloads
        set(v) = edit("notify_downloads", v.toString()) { copy(notifyDownloads = v) }
    var syncEnabled: Boolean
        get() = prefs.syncEnabled
        set(v) = edit("sync_enabled", v.toString()) { copy(syncEnabled = v) }

    private fun edit(key: String, value: String, apply: UserPrefs.() -> UserPrefs) {
        prefs = prefs.apply()
        scope.launch { container.preferences.set(key, value) }
    }

    // --- account and cloud sync ---
    fun updateServerUrl(raw: String) {
        scope.launch {
            runCatching { container.cloud.setBaseUrl(raw) }
                .onSuccess { serverUrl = it; cloudError = null }
                .onFailure { cloudError = it.message }
        }
    }

    fun signIn(email: String, password: String) = account { container.cloud.signIn(email, password) }

    fun createAccount(email: String, password: String) = account { container.cloud.createAccount(email, password) }

    private fun account(block: suspend () -> Result<Unit>) {
        cloudBusy = true
        scope.launch {
            val result = block()
            cloudBusy = false
            result.onSuccess {
                signedInEmail = container.cloud.signedInEmail()
                cloudError = null
                cloudStatus = "Signed in. Syncing now..."
                runSync(automatic = true)
            }.onFailure { cloudError = it.message }
        }
    }

    fun signOut() {
        scope.launch {
            container.cloud.signOut()
            signedInEmail = null
            cloudStatus = "Signed out"
            cloudError = null
        }
    }

    fun syncNow() { scope.launch { runSync(automatic = false) } }

    /** Debounced push after a local change, so a burst of edits costs one request. */
    private var pendingSync: Job? = null
    private fun scheduleSync() {
        if (signedInEmail == null || !prefs.syncEnabled) return
        pendingSync?.cancel()
        pendingSync = scope.launch { delay(2500); runSync(automatic = true) }
    }

    private suspend fun runSync(automatic: Boolean) {
        if (container.secureStore.readTokens() == null) return
        if (cloudBusy) return
        cloudBusy = true
        val outcome = container.cloud.syncNow()
        cloudBusy = false
        cloudStatus = outcome.message
        if (!outcome.ok) {
            cloudError = outcome.message
            if (outcome.message == "Not signed in") signedInEmail = null
        } else {
            cloudError = null
        }
        if (automatic && !outcome.ok) Unit
    }

    // --- navigation ---
    fun openTitle(id: String) { openTitleId = id }
    fun closeTitle() { openTitleId = null }

    // --- library ---
    fun entryFor(titleId: String): LibraryEntry? = library.firstOrNull { it.titleId == titleId }
    fun addToLibrary(titleId: String, shelf: Shelf = Shelf.PlanToRead) {
        scope.launch { container.library.add(titleId, shelf) }; scheduleSync()
    }
    fun removeFromLibrary(titleId: String) {
        scope.launch { container.library.remove(titleId) }; scheduleSync()
    }
    fun setShelf(titleId: String, shelf: Shelf) {
        scope.launch { container.library.setShelf(titleId, shelf) }; scheduleSync()
    }

    // --- reading progress and history (the reader calls saveProgress in phase 3) ---
    fun saveProgress(titleId: String, chapter: Int, page: Int, totalPages: Int, durationSeconds: Int = 0) {
        scope.launch { container.reading.saveProgress(titleId, chapter, page, totalPages, durationSeconds) }
        scheduleSync()
    }
    fun clearHistory() { scope.launch { container.reading.clearHistory() } }

    // --- download records (the queue engine arrives in phase 5; these rows are stored, not executed) ---
    fun pauseDownload(id: String) = update(id) { it.copy(state = DownloadState.Paused) }
    fun resumeDownload(id: String) = update(id) {
        if (it.state == DownloadState.Completed) it else it.copy(state = DownloadState.Downloading, note = null)
    }
    fun retryDownload(id: String) = update(id) { it.copy(state = DownloadState.Queued, progress = 0f, note = null) }
    fun cancelDownload(id: String) = update(id) { it.copy(state = DownloadState.Paused, note = "Cancelled by you") }
    fun removeDownload(id: String) { scope.launch { container.downloads.remove(id) }; scheduleSync() }
    private fun update(id: String, block: (DownloadTask) -> DownloadTask) {
        scope.launch { container.downloads.update(id, block) }; scheduleSync()
    }

    val queuedCount: Int get() = downloads.count { it.state != DownloadState.Completed }
    val usedStorageMb: Float get() = downloads.filter { it.state == DownloadState.Completed }.sumOf { it.sizeMb.toDouble() }.toFloat()
}
