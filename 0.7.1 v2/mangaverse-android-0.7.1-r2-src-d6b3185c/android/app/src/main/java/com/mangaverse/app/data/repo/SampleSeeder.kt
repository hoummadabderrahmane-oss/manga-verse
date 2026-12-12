package com.mangaverse.app.data.repo

import com.mangaverse.app.data.SampleData
import com.mangaverse.app.data.db.*

/**
 * Writes the labelled sample content into a database, once, and only if it was never seeded.
 *
 * TEST AND PREVIEW USE ONLY. The app never calls this: [MangaVerseAppState] does not seed, so a
 * fresh install starts empty. Tests call it to give screens and screenshots something labelled to
 * render. Rows it writes are flagged isSample and shown with a SAMPLE DATA badge.
 */
class SampleSeeder(private val db: MangaVerseDatabase, private val clock: Clock = SystemClock) {
    suspend fun seedIfNeeded(): Boolean {
        if (db.preferences().value(KEY) != null) return false
        val now = clock.now()
        val manga = SampleData.titles.map {
            MangaEntity(it.id, it.title, it.author, it.kind.name, it.status.name, it.synopsis, it.chapterCount,
                it.rating, it.source, now - TimeLabels.sampleOffsetMs(it.updatedLabel), it.coverSeed, it.featuredTag,
                true, null, now, SyncState.SYNCED)
        }
        val genres = SampleData.titles.flatMap { t -> t.genres.map { MangaGenreEntity(t.id, it) } }
        val pageOverride = SampleData.history.associate { (it.titleId to it.chapter) to it.totalPages }
        val chapters = SampleData.titles.flatMap { t ->
            (1..t.chapterCount).map { n ->
                ChapterEntity("${t.id}-c$n", t.id, n, "Chapter $n",
                    pageOverride[t.id to n.toDouble()] ?: (18 + (t.coverSeed * 7 + n * 13) % 30),
                    now - (t.chapterCount - n) * 86_400_000L, null)
            }
        }
        db.manga().upsertAll(manga); db.manga().upsertGenres(genres); db.chapters().upsertAll(chapters)
        val histByTitle = SampleData.history.associateBy { it.titleId }
        SampleData.library.forEach { e ->
            val offset = TimeLabels.sampleOffsetMs(e.lastReadLabel)
            db.library().upsert(LibraryEntity(e.titleId, e.shelf.name, now - offset - 86_400_000L, now - offset, SyncState.PENDING))
        }
        val progressIds = (SampleData.library.filter { it.lastChapter > 0 }.map { it.titleId } + SampleData.history.map { it.titleId }).toSet()
        progressIds.forEach { id ->
            val lib = SampleData.library.firstOrNull { it.titleId == id }
            val h = histByTitle[id]
            val chapter: Double = h?.chapter ?: lib!!.lastChapter
            val total = pageOverride[id to chapter] ?: (18 + ((SampleData.title(id)?.coverSeed ?: 0) * 7 + chapter.toInt() * 13) % 30)
            val at = now - TimeLabels.sampleOffsetMs(h?.readAtLabel ?: lib!!.lastReadLabel)
            db.progress().upsert(ReadingProgressEntity(id, chapter, h?.page ?: total, total, at, SyncState.PENDING))
        }
        SampleData.history.forEach { h ->
            val at = now - TimeLabels.sampleOffsetMs(h.readAtLabel)
            db.history().upsert(ReadingHistoryEntity(mangaId = h.titleId, chapterNumber = h.chapter, page = h.page,
                totalPages = h.totalPages, readAt = at, durationSeconds = (8 + (h.page * 37) % 30) * 60, syncState = SyncState.PENDING))
        }
        db.downloads().upsertAll(SampleData.downloads.mapIndexed { i, d ->
            DownloadEntity(d.id, d.titleId, d.chapter, d.state.name, d.progress, d.sizeMb, d.note, now + i, now)
        })
        db.preferences().upsert(PreferenceEntity(KEY, "1", now, SyncState.SYNCED))
        return true
    }

    companion object { const val KEY = "local.sample_seeded" }
}
