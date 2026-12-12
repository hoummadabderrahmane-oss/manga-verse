package com.mangaverse.app

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.mangaverse.app.data.db.MangaVerseDatabase
import com.mangaverse.app.data.db.ReadingHistoryEntity
import com.mangaverse.app.data.db.ReadingProgressEntity
import com.mangaverse.app.data.db.SyncState
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Phase 5 schema change: v4 -> v5 makes chapter numbers REAL in reading_progress and reading_history.
 *
 * A chapter number can be fractional (12.5). The old columns were INTEGER, so the reader saved 12 and
 * resumed at 12. This test builds a v4 database with whole-number rows, upgrades it, and proves the old
 * rows survive and a fractional number now round-trips.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationV5Test {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun statementsFor(version: Int): List<String> {
        val schema = JSONObject(
            File("schemas/com.mangaverse.app.data.db.MangaVerseDatabase/$version.json").readText()
        ).getJSONObject("database")
        val out = mutableListOf<String>()
        val ents = schema.getJSONArray("entities")
        for (i in 0 until ents.length()) {
            val e = ents.getJSONObject(i)
            val t = e.getString("tableName")
            out += e.getString("createSql").replace("\${TABLE_NAME}", t)
            val idx = e.optJSONArray("indices")
            if (idx != null) for (j in 0 until idx.length()) {
                out += idx.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", t)
            }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) out += setup.getString(i)
        return out
    }

    private fun makeVersion4Database(name: String) {
        val statements = statementsFor(4)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx).name(name).callback(
                object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) { statements.forEach { db.execSQL(it) } }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }
            ).build()
        )
        val db = helper.writableDatabase
        db.execSQL(
            "INSERT INTO manga (id,title,author,kind,status,synopsis,chapterCount,rating,source,sourceUpdatedAt," +
                "coverSeed,featuredTag,isSample,remoteId,updatedAt,syncState) VALUES " +
                "('u1','Title','Author','Manga','Ongoing','s',20,4.0,'MangaDex',1,1,NULL,0,NULL,1,1)"
        )
        db.execSQL(
            "INSERT INTO reading_progress (mangaId,chapterNumber,page,totalPages,updatedAt,syncState) " +
                "VALUES ('u1',12,5,17,100,1)"
        )
        db.execSQL(
            "INSERT INTO reading_history (mangaId,chapterNumber,page,totalPages,readAt,durationSeconds,syncState) " +
                "VALUES ('u1',12,5,17,100,60,1)"
        )
        helper.close()
    }

    @Test
    fun wholeNumberRowsSurviveAndFractionalChapterNumbersRoundTrip(): Unit = runBlocking {
        val name = "migrate-v5.db"
        ctx.deleteDatabase(name)
        makeVersion4Database(name)

        val db = Room.databaseBuilder(ctx, MangaVerseDatabase::class.java, name)
            .allowMainThreadQueries().addMigrations(*MangaVerseDatabase.ALL_MIGRATIONS).build()

        val progress = db.progress().get("u1")
        assertEquals("the old row is still there", 12.0, progress!!.chapterNumber, 0.0001)
        assertEquals(5, progress.page)
        assertEquals(17, progress.totalPages)
        assertEquals("history kept the chapter too", 1, db.history().count())

        // The point of the migration: 12.5 is stored and read back as 12.5, not 12.
        db.progress().upsert(ReadingProgressEntity("u1", 12.5, 6, 17, 200, SyncState.PENDING))
        assertEquals(12.5, db.progress().get("u1")!!.chapterNumber, 0.0001)

        db.history().upsert(
            ReadingHistoryEntity(mangaId = "u1", chapterNumber = 12.5, page = 6, totalPages = 17,
                readAt = 200, durationSeconds = 30, syncState = SyncState.PENDING)
        )
        assertEquals(2, db.history().count())
        db.close(); ctx.deleteDatabase(name)
    }
}
