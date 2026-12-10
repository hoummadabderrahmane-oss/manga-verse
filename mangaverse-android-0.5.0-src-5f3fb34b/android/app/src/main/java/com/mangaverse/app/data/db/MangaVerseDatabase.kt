package com.mangaverse.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        MangaEntity::class, MangaGenreEntity::class, ChapterEntity::class, LibraryEntity::class,
        ReadingProgressEntity::class, ReadingHistoryEntity::class, DownloadEntity::class,
        PreferenceEntity::class, SyncTombstoneEntity::class,
        CatalogTitleEntity::class, CatalogQueryEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class MangaVerseDatabase : RoomDatabase() {
    abstract fun manga(): MangaDao
    abstract fun chapters(): ChapterDao
    abstract fun library(): LibraryDao
    abstract fun progress(): ProgressDao
    abstract fun history(): HistoryDao
    abstract fun downloads(): DownloadDao
    abstract fun preferences(): PreferenceDao
    abstract fun tombstones(): TombstoneDao
    abstract fun catalog(): CatalogDao

    companion object {
        const val FILE_NAME = "mangaverse.db"

        /** v1 -> v2: reading_history gains durationSeconds (reading statistics). Existing rows get 0. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reading_history ADD COLUMN durationSeconds INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v2 -> v3 (phase 3): downloads become syncable, so the row needs a syncState like the
         * other synced tables, and tombstones need somewhere to keep the deleted row's fields.
         * Existing downloads start as SYNCED so the first sync does not push rows that were
         * created before there was a server.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN syncState INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sync_tombstones ADD COLUMN payload TEXT")
            }
        }

        /**
         * v3 -> v4 (phase 4): the catalogue stops being invented sample rows and becomes real
         * provider metadata cached from the backend, so two cache tables are added, and the
         * invented rows are removed - but only the ones no user row depends on. A sample title the
         * user put in their library, or read, or downloaded, stays: those rows are the user's, and
         * deleting the title would cascade them away. Nothing else is touched: library entries,
         * progress, history, downloads, preferences, tokens and sync state are all left alone.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `catalog_titles` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                        "`authorLine` TEXT NOT NULL, `kind` TEXT NOT NULL, `status` TEXT NOT NULL, `genres` TEXT NOT NULL, " +
                        "`synopsis` TEXT NOT NULL, `chapterCount` INTEGER NOT NULL, `rating` REAL NOT NULL, `year` INTEGER, " +
                        "`coverUrl` TEXT, `sourceUrl` TEXT NOT NULL, `attribution` TEXT NOT NULL, `providers` TEXT NOT NULL, " +
                        "`fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `catalog_queries` (`key` TEXT NOT NULL, `itemIds` TEXT NOT NULL, " +
                        "`fetchedAt` INTEGER NOT NULL, `total` INTEGER NOT NULL, PRIMARY KEY(`key`))"
                )
                // Sample rows the user never touched.
                val unreferenced = "SELECT m.id FROM manga m WHERE m.isSample = 1 " +
                    "AND NOT EXISTS (SELECT 1 FROM library_entries l WHERE l.mangaId = m.id) " +
                    "AND NOT EXISTS (SELECT 1 FROM reading_progress p WHERE p.mangaId = m.id) " +
                    "AND NOT EXISTS (SELECT 1 FROM reading_history h WHERE h.mangaId = m.id) " +
                    "AND NOT EXISTS (SELECT 1 FROM downloads d WHERE d.mangaId = m.id)"
                db.execSQL("DELETE FROM chapters WHERE mangaId IN ($unreferenced)")
                db.execSQL("DELETE FROM manga_genres WHERE mangaId IN ($unreferenced)")
                db.execSQL("DELETE FROM manga WHERE id IN ($unreferenced)")
            }
        }

        /** Every migration ever shipped, in order. Add new ones here; never edit an old one. */
        val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)

        fun open(context: Context): MangaVerseDatabase =
            Room.databaseBuilder(context.applicationContext, MangaVerseDatabase::class.java, FILE_NAME)
                .addMigrations(*ALL_MIGRATIONS)
                .build() // No destructive fallback: a missing migration must fail loudly, not wipe the library.
    }
}
