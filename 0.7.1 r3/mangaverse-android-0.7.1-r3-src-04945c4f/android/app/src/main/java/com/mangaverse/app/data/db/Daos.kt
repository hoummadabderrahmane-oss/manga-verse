package com.mangaverse.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class GenreRow(val mangaId: String, val genre: String)
data class CountRow(val mangaId: String, val n: Int)

@Dao
interface MangaDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<MangaEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGenres(rows: List<MangaGenreEntity>)

    @Query("SELECT * FROM manga ORDER BY id")
    fun observeAll(): Flow<List<MangaEntity>>

    @Query("SELECT * FROM manga_genres ORDER BY mangaId, genre")
    fun observeGenres(): Flow<List<MangaGenreEntity>>

    @Query("SELECT * FROM manga WHERE id = :id")
    suspend fun get(id: String): MangaEntity?

    @Query("SELECT COUNT(*) FROM manga")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM manga_genres WHERE mangaId = :id")
    suspend fun genreCount(id: String): Int
}

@Dao
interface ChapterDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<ChapterEntity>)

    @Query("SELECT * FROM chapters WHERE mangaId = :mangaId ORDER BY number DESC LIMIT :limit")
    fun observeLatest(mangaId: String, limit: Int): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapters WHERE mangaId = :mangaId AND number = :number")
    suspend fun get(mangaId: String, number: Int): ChapterEntity?

    @Query("SELECT COUNT(*) FROM chapters WHERE mangaId = :mangaId")
    suspend fun countFor(mangaId: String): Int
}

@Dao
interface LibraryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: LibraryEntity)

    @Query("SELECT * FROM library_entries ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<LibraryEntity>>

    @Query("SELECT * FROM library_entries WHERE mangaId = :id")
    suspend fun get(id: String): LibraryEntity?

    @Query("DELETE FROM library_entries WHERE mangaId = :id")
    suspend fun delete(id: String): Int

    @Query("SELECT * FROM library_entries WHERE syncState = 1")
    suspend fun pending(): List<LibraryEntity>
}

@Dao
interface ProgressDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: ReadingProgressEntity)

    @Query("SELECT * FROM reading_progress")
    fun observeAll(): Flow<List<ReadingProgressEntity>>

    @Query("SELECT * FROM reading_progress WHERE mangaId = :id")
    suspend fun get(id: String): ReadingProgressEntity?

    @Query("SELECT * FROM reading_progress WHERE syncState = 1")
    suspend fun pending(): List<ReadingProgressEntity>
}

@Dao
interface HistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: ReadingHistoryEntity): Long

    @Query("SELECT * FROM reading_history WHERE mangaId = :mangaId AND chapterNumber = :chapter")
    suspend fun find(mangaId: String, chapter: Double): ReadingHistoryEntity?

    @Query("SELECT * FROM reading_history ORDER BY readAt DESC")
    fun observeAll(): Flow<List<ReadingHistoryEntity>>

    @Query("SELECT COUNT(*) FROM reading_history")
    suspend fun count(): Int

    @Query("DELETE FROM reading_history")
    suspend fun clear(): Int

    @Query("SELECT * FROM reading_history WHERE syncState = 1")
    suspend fun pending(): List<ReadingHistoryEntity>
}

@Dao
interface DownloadDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: DownloadEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<DownloadEntity>)

    @Query("SELECT * FROM downloads ORDER BY createdAt, id")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun get(id: String): DownloadEntity?

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: String): Int

    @Query("SELECT * FROM downloads WHERE syncState = 1")
    suspend fun pending(): List<DownloadEntity>

    @Query("SELECT * FROM downloads")
    suspend fun all(): List<DownloadEntity>
}

@Dao
interface PreferenceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: PreferenceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<PreferenceEntity>)

    @Query("SELECT * FROM preferences")
    fun observeAll(): Flow<List<PreferenceEntity>>

    @Query("SELECT value FROM preferences WHERE key = :key")
    suspend fun value(key: String): String?
}

@Dao
interface TombstoneDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(row: SyncTombstoneEntity)

    @Query("DELETE FROM sync_tombstones WHERE entity = :entity AND entityKey = :key")
    suspend fun forget(entity: String, key: String)

    @Query("SELECT * FROM sync_tombstones ORDER BY deletedAt")
    suspend fun all(): List<SyncTombstoneEntity>
}

/**
 * Phase 4 cache of catalogue metadata from the backend. Reads are for display only; nothing here is
 * ever merged into the user's library, progress, history or downloads.
 */
@Dao
interface CatalogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTitles(rows: List<CatalogTitleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuery(row: CatalogQueryEntity)

    @Query("SELECT * FROM catalog_queries WHERE key = :key")
    suspend fun query(key: String): CatalogQueryEntity?

    @Query("SELECT * FROM catalog_titles WHERE id IN (:ids)")
    suspend fun titles(ids: List<String>): List<CatalogTitleEntity>

    @Query("SELECT * FROM catalog_titles ORDER BY fetchedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<CatalogTitleEntity>>

    @Query("SELECT COUNT(*) FROM catalog_titles")
    suspend fun count(): Int

    @Query("DELETE FROM catalog_titles WHERE fetchedAt < :before")
    suspend fun prune(before: Long)
}
