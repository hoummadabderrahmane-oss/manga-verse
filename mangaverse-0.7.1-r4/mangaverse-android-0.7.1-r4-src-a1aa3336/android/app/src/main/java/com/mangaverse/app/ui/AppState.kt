package com.mangaverse.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import com.mangaverse.app.data.*
import com.mangaverse.app.data.remote.httpFailureMessage
import com.mangaverse.app.data.repo.CatalogChapter
import com.mangaverse.app.data.repo.CatalogItem
import com.mangaverse.app.data.repo.CatalogRefusedException
import com.mangaverse.app.data.repo.CatalogSource
import com.mangaverse.app.data.repo.ReaderPageCache
import com.mangaverse.app.data.repo.ReaderPageLoader
import com.mangaverse.app.data.repo.UserPrefs
import com.mangaverse.app.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** How often an open reading session re-checks whether its chapter was removed, in seconds. */
const val REMOVAL_POLL_SECONDS = 30

/**
 * What the reader was opened for. The chapter's number label and its group travel with it, so the
 * reader can credit them without a second request.
 */
data class ReaderRequest(
    val provider: String,
    /** The catalogue id ("provider:providerId"), which is the local manga id once mirrored. */
    val catalogueId: String,
    val titleName: String,
    val chapterId: String,
    val chapterLabel: String,
    val scanlationGroup: String?,
    val attribution: String,
    val conditions: List<String>
)

/**
 * UI state, backed by the Room database through the repositories (phase 2).
 *
 * Reads: each repository Flow is collected into Compose state, so screens recompose when the
 * database changes. Writes: every mutation goes through a repository inside [scope]; the screens
 * then see the stored result, not a local copy. Preferences are applied to state immediately and
 * then stored. Only navigation (tab, open title) stays in memory, as it should.
 */
/** The two halves of Discover. Not a navigation destination: the bottom bar stays at five tabs. */
enum class DiscoverMode { Catalogue, Browser }

class MangaVerseAppState(
    private val container: AppContainer,
    private val scope: CoroutineScope,
    /** How often an open reader re-checks for a removal. Tests shorten it; the app uses 30 seconds. */
    private val removalPollSeconds: Int = REMOVAL_POLL_SECONDS
) {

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

    // --- phase 5: chapters, and the native MangaDex reader ---
    var chapters by mutableStateOf<List<CatalogChapter>>(emptyList()); private set
    /** Which title the list on screen belongs to, so a stale list is never shown for another title. */
    var chaptersTitleId by mutableStateOf<String?>(null); private set
    var chaptersProviderName by mutableStateOf(""); private set
    var chaptersConditions by mutableStateOf<List<String>>(emptyList()); private set
    var chaptersUnavailable by mutableStateOf<String?>(null); private set
    var chaptersLoading by mutableStateOf(false); private set
    var chaptersLoadingMore by mutableStateOf(false); private set
    var chaptersError by mutableStateOf<String?>(null); private set
    var chaptersHasMore by mutableStateOf(false); private set
    var chaptersTotal by mutableStateOf<Int?>(null); private set
    private var chaptersJob: Job? = null

    var reader by mutableStateOf<ReaderRequest?>(null); private set
    var readerPageUrls by mutableStateOf<List<String>>(emptyList()); private set
    var readerExpiresInSeconds by mutableStateOf(0); private set
    var readerLoading by mutableStateOf(false); private set
    var readerError by mutableStateOf<String?>(null); private set
    private var readerJob: Job? = null
    /** Polls the removal status while a chapter is open; see watchForRemovalDuringTheSession. */
    private var readerWatchJob: Job? = null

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

    fun close() {
        jobs.forEach { it.cancel() }
        readerWatchJob?.cancel()
    }

    /**
     * "Allow plain-HTTP local server", the owner's explicit opt-in for reaching his own backend over http on
     * the LAN. Off by default, and it never makes a public http address acceptable: CleartextPolicy decides.
     */
    var allowInsecureServer by mutableStateOf(false); private set

    /** Reads the stored switch once the Profile screen asks for it. */
    fun refreshInsecureServerPref() {
        scope.launch {
            allowInsecureServer = runCatching { container.cloud.insecureServerAllowed() }.getOrDefault(false)
        }
    }

    fun allowInsecureServer(allowed: Boolean) {
        allowInsecureServer = allowed
        scope.launch { container.cloud.setInsecureServerAllowed(allowed) }
    }

    // --- Discover: catalogue or the general web browser ---

    /**
     * Which half of Discover is showing. This is a view mode, not a capability: the browser below is a plain
     * web browser and has nothing to do with the provider compliance record. No provider's
     * `embedded_browsing` capability is consulted, enabled or implied by it, and the five bottom tabs are
     * unchanged (the owner rejected a sixth tab).
     */
    var discoverMode by mutableStateOf(DiscoverMode.Catalogue); private set

    var browserUrl by mutableStateOf(""); private set
    var browserTitle by mutableStateOf(""); private set
    var browserLoading by mutableStateOf(false); private set
    var browserProgress by mutableStateOf(0f); private set
    var browserCanGoBack by mutableStateOf(false); private set
    var browserCanGoForward by mutableStateOf(false); private set
    var browserError by mutableStateOf<String?>(null); private set
    /** Bumped by reload; the screen watches it and asks the WebView to reload. */
    var browserReloadToken by mutableStateOf(0); private set

    fun showCatalogue() { discoverMode = DiscoverMode.Catalogue }

    /** Opens the browser on Discover. Used by the mode switch and by "Open on source site". */
    fun openInBrowser(url: String) {
        val target = url.trim()
        if (target.isEmpty()) return
        discoverMode = DiscoverMode.Browser
        tab = Destination.Discover
        browserUrl = target
        browserTitle = ""
        browserProgress = 0f
        browserLoading = true
        browserCanGoBack = false
        browserCanGoForward = false
        browserError = null
    }

    fun reloadBrowser() {
        browserError = null
        browserLoading = true
        browserProgress = 0f
        browserReloadToken++
    }

    fun onBrowserError(message: String) {
        browserError = message
        browserLoading = false
    }

    /** Called by the WebView as pages start, finish and report a title. */
    fun onBrowserNavigated(url: String, title: String?, loading: Boolean, progress: Float) {
        if (url.isNotBlank()) browserUrl = url
        if (title != null) browserTitle = title
        browserLoading = loading
        browserProgress = progress.coerceIn(0f, 1f)
    }

    fun onBrowserProgress(progress: Float) { browserProgress = progress.coerceIn(0f, 1f) }

    fun onBrowserHistory(canGoBack: Boolean, canGoForward: Boolean) {
        browserCanGoBack = canGoBack
        browserCanGoForward = canGoForward
    }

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
                        error is retrofit2.HttpException -> httpFailureMessage(error)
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

    /** Loads a title's chapters through the gateway. Safe to call again for a retry. */
    fun loadChapters(item: CatalogItem) {
        if (chaptersLoading && chaptersTitleId == item.id) return
        chaptersJob?.cancel()
        chaptersTitleId = item.id
        chaptersLoading = true
        chaptersError = null
        chaptersJob = scope.launch {
            runCatching { container.catalogGateway.chapters(item) }
                .onSuccess { list ->
                    chapters = list.items
                    chaptersProviderName = list.providerName.ifBlank { list.provider }
                    chaptersConditions = list.conditions
                    chaptersUnavailable = list.unavailableReason
                    chaptersHasMore = list.hasMore
                    chaptersTotal = list.total
                }
                .onFailure { error ->
                    chapters = emptyList()
                    chaptersError = describe(error)
                }
            chaptersLoading = false
        }
    }

    fun retryChapters(item: CatalogItem) {
        chaptersTitleId = null
        loadChapters(item)
    }

    /** Fetches the next page of chapters and appends it; never duplicates a chapter already shown. */
    fun loadMoreChapters(item: CatalogItem) {
        if (chaptersLoading || chaptersLoadingMore || !chaptersHasMore) return
        chaptersLoadingMore = true
        val seen = chapters.map { it.chapterId }.toSet()
        scope.launch {
            runCatching { container.catalogGateway.chapters(item, offset = chapters.size) }
                .onSuccess { list ->
                    chapters = chapters + list.items.filter { it.chapterId !in seen }
                    chaptersHasMore = list.hasMore
                    chaptersTotal = list.total
                }
                .onFailure { chaptersError = describe(it) }
            chaptersLoadingMore = false
        }
    }

    /**
     * Opens a chapter in the native reader. Page URLs are fetched fresh each time, because the
     * provider only guarantees them for a short while; the cache is emptied when the reader closes.
     */
    fun openReader(item: CatalogItem, chapter: CatalogChapter) {
        if (!chapter.readable) return
        reader = ReaderRequest(
            provider = chapter.provider,
            catalogueId = item.id,
            titleName = item.title,
            chapterId = chapter.chapterId,
            chapterLabel = chapter.numberLabel,
            scanlationGroup = chapter.scanlationGroup,
            attribution = item.attribution,
            conditions = chaptersConditions
        )
        // Reading a chapter puts the title in the library, on the Reading shelf.
        scope.launch { container.library.addCatalogueTitle(item) }
        checkRemovalThenLoad(item, chapter)
    }

    /**
     * The removal check that runs before every reading session.
     *
     * A removed chapter is refused here, before a single page is requested, and any cached pages are
     * dropped so nothing readable is left behind. If the check cannot be completed, the answer is
     * refusal, not permission.
     */
    private fun checkRemovalThenLoad(item: CatalogItem, chapter: CatalogChapter) {
        val request = reader ?: return
        readerJob?.cancel()
        readerLoading = true
        readerError = null
        readerPageUrls = emptyList()
        readerJob = scope.launch {
            val status = runCatching {
                container.catalogGateway.chapterStatus(chapter.provider, chapter.chapterId)
            }.getOrNull()
            if (status == null) {
                // Fail closed: an unanswered check is not permission to read.
                ReaderPageCache.clear()
                readerError = "Could not check whether this chapter was removed, so it was not opened. " +
                    "Try again when the server is reachable."
                readerLoading = false
                return@launch
            }
            if (status.removed || !status.readable) {
                ReaderPageCache.clear()
                readerError = "This chapter was removed at the scanlation group's request" +
                    (status.reason?.let { ": " + it } ?: ".") +
                    (status.requestedBy?.let { " (requested by " + it + ")" } ?: "")
                readerLoading = false
                return@launch
            }
            runCatching { container.catalogGateway.pages(chapter.provider, chapter.chapterId) }
                .onSuccess { pages ->
                    readerPageUrls = pages.pageUrls
                    readerExpiresInSeconds = pages.expiresInSeconds
                }
                .onFailure { error ->
                    // A refusal that arrives here (451 mid-flight) invalidates what we cached too.
                    if (error is CatalogRefusedException && error.capability == "removed") {
                        ReaderPageCache.clear()
                    }
                    readerPageUrls = emptyList()
                    readerError = describe(error)
                }
            readerLoading = false
            if (readerError == null) watchForRemovalDuringTheSession(chapter)
        }
    }

    /**
     * Watches for a removal that lands while the reader is already open.
     *
     * Two guards, and the difference matters if he asks how fast it notices:
     *  - every page request goes through the backend, which refuses a removed chapter, so the moment he
     *    scrolls after a removal he is stopped and the cached pages are dropped;
     *  - this loop asks the status endpoint every REMOVAL_POLL_SECONDS even if he is not scrolling, so an
     *    open chapter stops showing pages within half a minute without him touching it.
     * Both paths clear the cache and leave nothing readable on screen.
     */
    private fun watchForRemovalDuringTheSession(chapter: CatalogChapter) {
        readerWatchJob?.cancel()
        readerWatchJob = scope.launch {
            while (true) {
                delay(removalPollSeconds * 1000L)
                val current = reader
                if (current == null || current.chapterId != chapter.chapterId) return@launch
                val status = runCatching {
                    container.catalogGateway.chapterStatus(chapter.provider, chapter.chapterId)
                }.getOrNull()
                if (status == null) {
                    // Fail closed. A check that could not be completed is not permission to keep reading,
                    // so the session stops exactly as it would for a removal.
                    stopReadingNow(
                        "Could not confirm whether this chapter was removed, so reading stopped. " +
                            "Close the reader and try again when the server is reachable."
                    )
                    return@launch
                }
                if (!status.removed && status.readable) continue
                stopReadingNow(
                    "This chapter was removed at the scanlation group's request" +
                        (status.reason?.let { ": " + it } ?: ".") +
                        (status.requestedBy?.let { " (requested by " + it + ")" } ?: "") +
                        " Reading stopped and the cached pages were dropped."
                )
                return@launch
            }
        }
    }

    /**
     * Stops the open session immediately.
     *
     * Order matters: the cache is invalidated first, which bumps the session generation, so any page
     * download already on the wire is refused when it lands. Then the downloads are cancelled, the page
     * list is emptied so nothing stays on screen, and the reason is shown.
     */
    private fun stopReadingNow(reason: String) {
        ReaderPageCache.clear()
        ReaderPageLoader.cancelAll()
        readerPageUrls = emptyList()
        readerError = reason
    }

    /**
     * Saves where the reader is. Progress and history are device-local, and the chapter number keeps its
     * decimal: reading chapter 12.5 saves 12.5, so the resume path returns to 12.5 and not to 12.
     */
    fun saveReaderProgress(pageIndex: Int) {
        val request = reader ?: return
        val total = readerPageUrls.size
        if (total == 0) return
        val chapterNumber = request.chapterLabel.toDoubleOrNull() ?: return
        saveProgress(request.catalogueId, chapterNumber, pageIndex + 1, total)
    }

    fun reloadReaderPages() = loadReaderPages()

    private fun loadReaderPages() {
        val request = reader ?: return
        readerJob?.cancel()
        readerLoading = true
        readerError = null
        readerJob = scope.launch {
            runCatching { container.catalogGateway.pages(request.provider, request.chapterId) }
                .onSuccess { pages ->
                    readerPageUrls = pages.pageUrls
                    readerExpiresInSeconds = pages.expiresInSeconds
                }
                .onFailure { error ->
                    readerPageUrls = emptyList()
                    readerError = describe(error)
                }
            readerLoading = false
        }
    }

    /** Closes the reader and drops every cached page, as the approval conditions require. */
    fun closeReader() {
        readerJob?.cancel()
        readerWatchJob?.cancel()
        readerWatchJob = null
        ReaderPageLoader.cancelAll()
        reader = null
        readerPageUrls = emptyList()
        readerError = null
        readerExpiresInSeconds = 0
        ReaderPageCache.clear()
    }

    /** The messages a screen may show. Nothing here invents a cause it was not given. */
    private fun describe(error: Throwable): String = when {
        error is CatalogRefusedException -> error.message ?: "The source refused this request."
        error is retrofit2.HttpException && error.code() == 401 ->
            "Sign in from Profile to read chapters."
        error is java.io.IOException -> "Could not reach the server."
        error is retrofit2.HttpException -> httpFailureMessage(error)
        else -> error.message ?: "Something went wrong."
    }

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
    fun saveProgress(titleId: String, chapter: Double, page: Int, totalPages: Int, durationSeconds: Int = 0) {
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
