package com.mangaverse.app.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Sync-readiness convention (see docs/DATABASE.md):
 *  - updatedAt  epoch millis of the last local change, used for last-writer-wins later.
 *  - syncState  [SyncState.PENDING] after any local write, [SyncState.SYNCED] once a backend
 *               has acknowledged it. No backend exists yet, so every row stays PENDING.
 *  - remoteId   the server's id for rows that originate on a server (null until phase 6).
 */
object SyncState {
    const val SYNCED = 0
    const val PENDING = 1
}

@Entity(tableName = "manga")
data class MangaEntity(
    @PrimaryKey val id: String,
    val title: String,
    val author: String,
    val kind: String,
    val status: String,
    val synopsis: String,
    val chapterCount: Int,
    val rating: Float,
    val source: String,
    /** When the source last published a chapter (not when we last wrote the row). */
    val sourceUpdatedAt: Long,
    val coverSeed: Int,
    val featuredTag: String?,
    /** True for the invented phase 1 catalogue. Real provider rows (phase 4) are false. */
    val isSample: Boolean,
    val remoteId: String?,
    val updatedAt: Long,
    val syncState: Int
)

@Entity(
    tableName = "manga_genres",
    primaryKeys = ["mangaId", "genre"],
    foreignKeys = [ForeignKey(MangaEntity::class, ["id"], ["mangaId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("genre")]
)
data class MangaGenreEntity(val mangaId: String, val genre: String)

@Entity(
    tableName = "chapters",
    foreignKeys = [ForeignKey(MangaEntity::class, ["id"], ["mangaId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["mangaId", "number"], unique = true)]
)
data class ChapterEntity(
    @PrimaryKey val id: String,
    val mangaId: String,
    val number: Int,
    val title: String?,
    val pageCount: Int,
    val publishedAt: Long,
    val remoteId: String?
)

@Entity(
    tableName = "library_entries",
    foreignKeys = [ForeignKey(MangaEntity::class, ["id"], ["mangaId"], onDelete = ForeignKey.CASCADE)]
)
data class LibraryEntity(
    @PrimaryKey val mangaId: String,
    val shelf: String,
    val addedAt: Long,
    val updatedAt: Long,
    val syncState: Int
)

@Entity(
    tableName = "reading_progress",
    foreignKeys = [ForeignKey(MangaEntity::class, ["id"], ["mangaId"], onDelete = ForeignKey.CASCADE)]
)
data class ReadingProgressEntity(
    @PrimaryKey val mangaId: String,
    /** Double, not Int: chapter 12.5 must stay 12.5. Schema v5 changed this column to REAL. */
    val chapterNumber: Double,
    val page: Int,
    val totalPages: Int,
    val updatedAt: Long,
    val syncState: Int
)

@Entity(
    tableName = "reading_history",
    foreignKeys = [ForeignKey(MangaEntity::class, ["id"], ["mangaId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["mangaId", "chapterNumber"], unique = true), Index("readAt")]
)
data class ReadingHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mangaId: String,
    /** Double, not Int: a fractional chapter keeps its decimal in history too. Schema v5. */
    val chapterNumber: Double,
    val page: Int,
    val totalPages: Int,
    val readAt: Long,
    /** Added in schema v2: seconds spent reading this chapter (0 until the reader exists in phase 3). */
    val durationSeconds: Int = 0,
    val syncState: Int
)

/** Device-local: download files live on this device, so these rows are never synced. */
@Entity(
    tableName = "downloads",
    foreignKeys = [ForeignKey(MangaEntity::class, ["id"], ["mangaId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("mangaId"), Index("state")]
)
data class DownloadEntity(
    @PrimaryKey val id: String,
    val mangaId: String,
    val chapterNumber: Int,
    val state: String,
    val progress: Float,
    val sizeMb: Float,
    val note: String?,
    val createdAt: Long,
    val updatedAt: Long,
    /** Added in schema v3: download metadata is synced, the files themselves never leave the device. */
    val syncState: Int = SyncState.PENDING
)

/** Key/value user preferences. Keys starting with "local." are device-only and never sync. */
@Entity(tableName = "preferences")
data class PreferenceEntity(
    @PrimaryKey val key: String,
    val value: String,
    val updatedAt: Long,
    val syncState: Int
)

/** A record that a syncable row was deleted, so a backend can learn about the delete later.
 *  [payload] carries whatever the server needs to describe the deleted row (a shelf name for a
 *  library entry, the download's fields for a download record), because the row itself is gone. */
@Entity(tableName = "sync_tombstones", indices = [Index(value = ["entity", "entityKey"], unique = true)])
data class SyncTombstoneEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entity: String,
    val entityKey: String,
    val deletedAt: Long,
    val payload: String? = null
)

/**
 * Phase 4: a catalogue title fetched from the backend gateway, kept so Discover still has something
 * to show with no connection. This is provider metadata, not user data: it can be pruned, and it is
 * never the source of truth for the library, progress, history or downloads.
 */
@Entity(tableName = "catalog_titles")
data class CatalogTitleEntity(
    /** "<provider>:<providerId>" of the primary source, as the backend returns it. */
    @PrimaryKey val id: String,
    val title: String,
    val authorLine: String,
    val kind: String,
    val status: String,
    /** Comma separated, already normalised by the backend. */
    val genres: String,
    val synopsis: String,
    val chapterCount: Int,
    val rating: Float,
    val year: Int?,
    /** Provider-hosted cover URL. Null when the source may not supply artwork. */
    val coverUrl: String?,
    val sourceUrl: String,
    /** Attribution text the backend supplied, shown on the card and the detail screen. */
    val attribution: String,
    /** Enabled providers that carry this title, comma separated. */
    val providers: String,
    val fetchedAt: Long
)

/** One cached search, so an offline Discover can show what it last showed online. */
@Entity(tableName = "catalog_queries")
data class CatalogQueryEntity(
    /** "<kind>|<query>", lower-cased. */
    @PrimaryKey val key: String,
    /** Comma separated catalog_titles ids, in result order. */
    val itemIds: String,
    val fetchedAt: Long,
    val total: Int
)
