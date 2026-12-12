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
    version = 5,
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
                // No row is deleted on upgrade. Earlier sample rows stay where they are, labelled as
                // sample data; deleting them here would also risk a row the user had touched.

            }
        }

        /**
         * v4 -> v5: chapter numbers become REAL in reading_progress and reading_history.
         *
         * They were INTEGER, so reading chapter 12.5 saved 12 - the reader's own label had the decimal
         * but the row could not hold it, and the resume path sent the reader back to chapter 12. SQLite
         * cannot change a column's type in place, so both tables are rebuilt and their rows copied.
         * Whole-number chapters copy across unchanged.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reading_progress_new` (`mangaId` TEXT NOT NULL, " +
                        "`chapterNumber` REAL NOT NULL, `page` INTEGER NOT NULL, `totalPages` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, `syncState` INTEGER NOT NULL, PRIMARY KEY(`mangaId`), " +
                        "FOREIGN KEY(`mangaId`) REFERENCES `manga`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "INSERT INTO reading_progress_new (mangaId, chapterNumber, page, totalPages, updatedAt, syncState) " +
                        "SELECT mangaId, chapterNumber, page, totalPages, updatedAt, syncState FROM reading_progress"
                )
                db.execSQL("DROP TABLE reading_progress")
                db.execSQL("ALTER TABLE reading_progress_new RENAME TO reading_progress")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reading_history_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`mangaId` TEXT NOT NULL, `chapterNumber` REAL NOT NULL, `page` INTEGER NOT NULL, " +
                        "`totalPages` INTEGER NOT NULL, `readAt` INTEGER NOT NULL, " +
                        "`durationSeconds` INTEGER NOT NULL DEFAULT 0, `syncState` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`mangaId`) REFERENCES `manga`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "INSERT INTO reading_history_new (id, mangaId, chapterNumber, page, totalPages, readAt, durationSeconds, syncState) " +
                        "SELECT id, mangaId, chapterNumber, page, totalPages, readAt, durationSeconds, syncState FROM reading_history"
                )
                db.execSQL("DROP TABLE reading_history")
                db.execSQL("ALTER TABLE reading_history_new RENAME TO reading_history")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_reading_history_mangaId_chapterNumber` " +
                    "ON `reading_history` (`mangaId`, `chapterNumber`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_history_readAt` ON `reading_history` (`readAt`)")
            }
        }

        /** Every migration ever shipped, in order. Add new ones here; never edit an old one. */
        val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)

        fun open(context: Context): MangaVerseDatabase =
            Room.databaseBuilder(context.applicationContext, MangaVerseDatabase::class.java, FILE_NAME)
                .addMigrations(*ALL_MIGRATIONS)
                .build() // No destructive fallback: a missing migration must fail loudly, not wipe the library.
    }
}
