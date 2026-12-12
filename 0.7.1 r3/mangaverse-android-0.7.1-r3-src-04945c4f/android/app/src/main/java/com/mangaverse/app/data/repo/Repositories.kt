package com.mangaverse.app.data.repo

import com.mangaverse.app.data.*
import androidx.room.withTransaction
import com.mangaverse.app.data.db.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

private inline fun <reified E : Enum<E>> parse(name: String, fallback: E): E =
    enumValues<E>().firstOrNull { it.name == name } ?: fallback

fun interface Clock { fun now(): Long }
val SystemClock = Clock { System.currentTimeMillis() }

/** Titles and chapters. Phase 4 will write provider rows here; today only the labelled sample catalogue exists. */
class CatalogRepository(private val db: MangaVerseDatabase, private val clock: Clock = SystemClock) {
    fun observeTitles(): Flow<List<MangaTitle>> =
        combine(db.manga().observeAll(), db.manga().observeGenres()) { rows, genres ->
            val byManga = genres.groupBy { it.mangaId }
            val now = clock.now()
            rows.map { m ->
                MangaTitle(
                    id = m.id, title = m.title, author = m.author,
                    kind = parse(m.kind, TitleKind.Manga), status = parse(m.status, TitleStatus.Ongoing),
                    genres = byManga[m.id].orEmpty().map { it.genre },
                    synopsis = m.synopsis, chapterCount = m.chapterCount, rating = m.rating,
                    source = m.source, updatedLabel = TimeLabels.relative(now, m.sourceUpdatedAt),
                    coverSeed = m.coverSeed, featuredTag = m.featuredTag,
                    artRes = if (m.isSample) SampleData.title(m.id)?.artRes else null
                )
            }
        }

    /** Newest chapter numbers first, [limit] of them. */
    fun observeLatestChapters(mangaId: String, limit: Int): Flow<List<Int>> =
        db.chapters().observeLatest(mangaId, limit).map { rows -> rows.map { it.number } }
}

class LibraryRepository(private val db: MangaVerseDatabase, private val clock: Clock = SystemClock) {
    /** Library rows joined with reading progress and completed downloads. */
    fun observe(): Flow<List<LibraryEntry>> =
        combine(
            db.library().observeAll(), db.progress().observeAll(),
            db.downloads().observeAll(), db.manga().observeAll()
        ) { lib, progress, downloads, manga ->
            val now = clock.now()
            val prog = progress.associateBy { it.mangaId }
            val done = downloads.filter { it.state == DownloadState.Completed.name }.groupingBy { it.mangaId }.eachCount()
            val total = manga.associate { it.id to it.chapterCount }
            lib.map { l ->
                val p = prog[l.mangaId]
                LibraryEntry(
                    titleId = l.mangaId,
                    shelf = parse(l.shelf, Shelf.PlanToRead),
                    lastChapter = p?.chapterNumber ?: 0.0,
                    totalChapters = total[l.mangaId] ?: 0,
                    lastReadLabel = if (p == null || p.chapterNumber == 0.0) "Not started" else TimeLabels.relative(now, p.updatedAt),
                    downloadedChapters = done[l.mangaId] ?: 0
                )
            }
        }

    /**
     * Adds a real catalogue title to the library.
     *
     * Library rows and reading progress have a foreign key to the local manga table, and a catalogue
     * title has no row there until someone saves or reads it, so the title is mirrored first. The
     * mirror is a real provider row (isSample = false); it is not the invented phase 1 catalogue.
     */
    suspend fun addCatalogueTitle(item: com.mangaverse.app.data.repo.CatalogItem,
                                  shelf: Shelf = Shelf.Reading) {
        mirrorCatalogueTitle(item)
        add(item.id, shelf)
    }

    suspend fun mirrorCatalogueTitle(item: com.mangaverse.app.data.repo.CatalogItem) {
        if (db.manga().get(item.id) != null) return
        val now = clock.now()
        db.manga().upsertAll(listOf(
            MangaEntity(
                id = item.id,
                title = item.title,
                author = item.authorLine,
                kind = item.kind,
                status = item.status,
                synopsis = item.synopsis,
                chapterCount = item.chapterCount,
                rating = item.rating,
                source = item.providers.joinToString(", ").ifBlank { "Provider" },
                sourceUpdatedAt = now,
                coverSeed = (item.id.hashCode() and 0x7fffffff) % 97,
                featuredTag = null,
                isSample = false,
                remoteId = item.id,
                updatedAt = now,
                syncState = SyncState.PENDING
            )
        ))
        db.manga().upsertGenres(item.genres.map { MangaGenreEntity(item.id, it) })
    }

    suspend fun add(mangaId: String, shelf: Shelf = Shelf.PlanToRead) {
        if (db.manga().get(mangaId) == null || db.library().get(mangaId) != null) return
        val now = clock.now()
        db.library().upsert(LibraryEntity(mangaId, shelf.name, now, now, SyncState.PENDING))
        db.tombstones().forget("library", mangaId)
    }

    suspend fun remove(mangaId: String) {
        val row = db.library().get(mangaId)
        if (db.library().delete(mangaId) > 0) {
            // The shelf goes into the tombstone: the server needs a valid shelf for the deleted row.
            db.tombstones().insert(
                SyncTombstoneEntity(entity = "library", entityKey = mangaId, deletedAt = clock.now(),
                    payload = row?.shelf ?: Shelf.PlanToRead.name)
            )
        }
    }

    suspend fun setShelf(mangaId: String, shelf: Shelf) {
        val row = db.library().get(mangaId) ?: return
        db.library().upsert(row.copy(shelf = shelf.name, updatedAt = clock.now(), syncState = SyncState.PENDING))
    }
}

class ReadingRepository(private val db: MangaVerseDatabase, private val clock: Clock = SystemClock) {
    fun observeHistory(): Flow<List<HistoryEntry>> = db.history().observeAll().map { rows ->
        val now = clock.now()
        rows.map { HistoryEntry(it.mangaId, it.chapterNumber, it.page, it.totalPages, TimeLabels.historyLabel(now, it.readAt)) }
    }

    /** Saves the reading position and writes/refreshes the history row for that chapter, in one transaction. */
    suspend fun saveProgress(mangaId: String, chapter: Double, page: Int, totalPages: Int, durationSeconds: Int = 0) {
        if (db.manga().get(mangaId) == null) return
        val now = clock.now()
        db.withTransaction {
            db.progress().upsert(ReadingProgressEntity(mangaId, chapter, page, totalPages, now, SyncState.PENDING))
            val old = db.history().find(mangaId, chapter)
            db.history().upsert(
                ReadingHistoryEntity(
                    id = old?.id ?: 0, mangaId = mangaId, chapterNumber = chapter, page = page,
                    totalPages = totalPages, readAt = now,
                    durationSeconds = (old?.durationSeconds ?: 0) + durationSeconds, syncState = SyncState.PENDING
                )
            )
        }
    }

    suspend fun clearHistory() {
        val now = clock.now()
        db.withTransaction {
            db.history().clear()
            db.tombstones().insert(SyncTombstoneEntity(entity = "reading_history", entityKey = "*", deletedAt = now))
        }
    }

    /** Statistics derived from stored progress and history, never from constants. */
    fun observeStats(zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Flow<ReadingStats> =
        combine(db.progress().observeAll(), db.history().observeAll()) { progress, history ->
            val today = java.time.Instant.ofEpochMilli(clock.now()).atZone(zone).toLocalDate()
            fun dayOf(ts: Long) = java.time.Instant.ofEpochMilli(ts).atZone(zone).toLocalDate()
            val perDay = (6 downTo 0).map { back ->
                val d = today.minusDays(back.toLong())
                history.filter { dayOf(it.readAt) == d }.sumOf { it.durationSeconds } / 60
            }
            val days = history.map { dayOf(it.readAt) }.toSet()
            var streak = 0
            var d = if (today in days) today else today.minusDays(1)
            while (d in days) { streak++; d = d.minusDays(1) }
            ReadingStats(
                titlesRead = progress.count { it.chapterNumber > 0 },
                chaptersCompleted = progress.sumOf { it.chapterNumber }.toInt(),
                minutesThisWeek = perDay.sum(),
                dayStreak = streak,
                weeklyMinutes = perDay
            )
        }
}

class DownloadRepository(private val db: MangaVerseDatabase, private val clock: Clock = SystemClock) {
    fun observe(): Flow<List<DownloadTask>> = db.downloads().observeAll().map { rows ->
        rows.map {
            DownloadTask(it.id, it.mangaId, it.chapterNumber, parse(it.state, DownloadState.Queued), it.progress, it.sizeMb, it.note)
        }
    }

    suspend fun update(id: String, block: (DownloadTask) -> DownloadTask) {
        val row = db.downloads().get(id) ?: return
        val t = block(DownloadTask(row.id, row.mangaId, row.chapterNumber, parse(row.state, DownloadState.Queued), row.progress, row.sizeMb, row.note))
        db.downloads().upsert(row.copy(state = t.state.name, progress = t.progress, note = t.note,
            updatedAt = clock.now(), syncState = SyncState.PENDING))
    }

    suspend fun remove(id: String) {
        val row = db.downloads().get(id)
        if (db.downloads().delete(id) > 0 && row != null) {
            db.tombstones().insert(
                SyncTombstoneEntity(entity = "downloads", entityKey = id, deletedAt = clock.now(),
                    payload = "${row.mangaId}|${row.chapterNumber}|${row.state}|${row.progress}|${row.sizeMb}")
            )
        }
    }
}

/** Typed user preferences stored as key/value rows. */
data class UserPrefs(
    val themeMode: String = "Dark", val wifiOnly: Boolean = true, val concurrentDownloads: Float = 3f,
    val autoCleanup: Boolean = true, val storageLimitGb: Float = 2f, val readerMode: String = "Webtoon",
    val readingDirection: String = "Left to right", val fitMode: String = "Fit width", val keepScreenOn: Boolean = true,
    val notifyNewChapters: Boolean = true, val notifyDownloads: Boolean = false, val syncEnabled: Boolean = false
)

class PreferencesRepository(private val db: MangaVerseDatabase, private val clock: Clock = SystemClock) {
    fun observe(): Flow<UserPrefs> = db.preferences().observeAll().map { rows ->
        val m = rows.associate { it.key to it.value }
        val d = UserPrefs()
        UserPrefs(
            themeMode = m["theme_mode"] ?: d.themeMode,
            wifiOnly = m["wifi_only"]?.toBooleanStrictOrNull() ?: d.wifiOnly,
            concurrentDownloads = m["concurrent_downloads"]?.toFloatOrNull() ?: d.concurrentDownloads,
            autoCleanup = m["auto_cleanup"]?.toBooleanStrictOrNull() ?: d.autoCleanup,
            storageLimitGb = m["storage_limit_gb"]?.toFloatOrNull() ?: d.storageLimitGb,
            readerMode = m["reader_mode"] ?: d.readerMode,
            readingDirection = m["reading_direction"] ?: d.readingDirection,
            fitMode = m["fit_mode"] ?: d.fitMode,
            keepScreenOn = m["keep_screen_on"]?.toBooleanStrictOrNull() ?: d.keepScreenOn,
            notifyNewChapters = m["notify_new_chapters"]?.toBooleanStrictOrNull() ?: d.notifyNewChapters,
            notifyDownloads = m["notify_downloads"]?.toBooleanStrictOrNull() ?: d.notifyDownloads,
            syncEnabled = m["sync_enabled"]?.toBooleanStrictOrNull() ?: d.syncEnabled
        )
    }

    suspend fun value(key: String): String? = db.preferences().value(key)

    suspend fun set(key: String, value: String) {
        db.preferences().upsert(PreferenceEntity(key, value, clock.now(), if (key.startsWith("local.")) SyncState.SYNCED else SyncState.PENDING))
    }
}
