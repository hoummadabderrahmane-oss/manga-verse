package com.mangaverse.app

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.mangaverse.app.data.db.MangaVerseDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Phase 4 schema change: v3 -> v4 adds the catalogue cache tables and deletes nothing. This test
 * builds a v3 database by hand, puts a sample title the user never touched next to a sample title
 * they did (library, progress, history, download), and proves every row survives the upgrade.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationV4Test {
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

    private fun makeVersion3Database(name: String) {
        val statements = statementsFor(3)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx).name(name).callback(
                object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) { statements.forEach { db.execSQL(it) } }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }
            ).build()
        )
        val db = helper.writableDatabase
        fun manga(id: String, sample: Int) = db.execSQL(
            "INSERT INTO manga (id,title,author,kind,status,synopsis,chapterCount,rating,source,sourceUpdatedAt," +
                "coverSeed,featuredTag,isSample,remoteId,updatedAt,syncState) VALUES " +
                "('$id','Title $id','Author','Manga','Ongoing','s',3,4.0,'Sample source',1,1,NULL,$sample,NULL,1,1)"
        )
        manga("s-orphan", 1)   // invented, user never touched it
        manga("s-used", 1)     // invented, but the user put it in their library and read it
        manga("u-real", 0)     // not sample at all

        listOf("s-orphan", "s-used", "u-real").forEach { id ->
            db.execSQL("INSERT INTO chapters (id,mangaId,number,title,pageCount,publishedAt,remoteId) VALUES ('$id-c1','$id',1,'Chapter 1',18,1,NULL)")
            db.execSQL("INSERT INTO manga_genres (mangaId,genre) VALUES ('$id','Drama')")
        }
        db.execSQL("INSERT INTO library_entries (mangaId,shelf,addedAt,updatedAt,syncState) VALUES ('s-used','Reading',10,10,1)")
        db.execSQL("INSERT INTO reading_progress (mangaId,chapterNumber,page,totalPages,updatedAt,syncState) VALUES ('s-used',2,7,20,11,1)")
        db.execSQL("INSERT INTO reading_history (mangaId,chapterNumber,page,totalPages,readAt,durationSeconds,syncState) VALUES ('s-used',2,7,20,11,300,1)")
        db.execSQL("INSERT INTO downloads (id,mangaId,chapterNumber,state,progress,sizeMb,note,createdAt,updatedAt,syncState) VALUES ('d1','s-used',2,'Completed',1.0,9.5,NULL,12,12,0)")
        db.execSQL("INSERT INTO preferences (key,value,updatedAt,syncState) VALUES ('local.sample_seeded','1',1,0)")
        helper.close()
    }

    @Test
    fun upgradeDeletesNoRowsAtAll(): Unit = runBlocking {
        val name = "migrate-v4.db"
        ctx.deleteDatabase(name)
        makeVersion3Database(name)
        val db = Room.databaseBuilder(ctx, MangaVerseDatabase::class.java, name)
            .allowMainThreadQueries().addMigrations(*MangaVerseDatabase.ALL_MIGRATIONS).build()
        assertNotNull("an untouched sample title is kept, not deleted", db.manga().get("s-orphan"))
        assertEquals("its chapters stay with it", 1, db.chapters().countFor("s-orphan"))
        assertEquals("its genres stay with it", 1, db.manga().genreCount("s-orphan"))
        assertEquals("every manga row is still there", 3, db.manga().count())
        db.close(); ctx.deleteDatabase(name)
    }

    @Test
    fun sampleRowWithUserDataIsKeptAlongWithEveryUserRow(): Unit = runBlocking {
        val name = "migrate-v4b.db"
        ctx.deleteDatabase(name)
        makeVersion3Database(name)
        val db = Room.databaseBuilder(ctx, MangaVerseDatabase::class.java, name)
            .allowMainThreadQueries().addMigrations(*MangaVerseDatabase.ALL_MIGRATIONS).build()

        assertNotNull("a sample title in the user's library must survive", db.manga().get("s-used"))
        assertNotNull("a real (non-sample) title must survive", db.manga().get("u-real"))
        assertEquals("the chapter the user's title carries survives", 1, db.chapters().countFor("s-used"))
        assertEquals(1, db.manga().genreCount("s-used"))

        assertNotNull(db.library().get("s-used"))
        assertEquals("Reading", db.library().get("s-used")!!.shelf)
        assertEquals(2.0, db.progress().get("s-used")!!.chapterNumber, 0.0001)
        assertEquals(1, db.history().count())
        assertEquals(9.5f, db.downloads().get("d1")!!.sizeMb, 0.001f)

        assertEquals("preferences and sync state are untouched", "1", db.preferences().value("local.sample_seeded"))
        db.close(); ctx.deleteDatabase(name)
    }

    @Test
    fun catalogueCacheTablesExistAndAreEmptyAfterUpgrade(): Unit = runBlocking {
        val name = "migrate-v4c.db"
        ctx.deleteDatabase(name)
        makeVersion3Database(name)
        val db = Room.databaseBuilder(ctx, MangaVerseDatabase::class.java, name)
            .allowMainThreadQueries().addMigrations(*MangaVerseDatabase.ALL_MIGRATIONS).build()
        assertEquals(0, db.catalog().count())
        assertNull(db.catalog().query("all|"))
        assertEquals("the database is at the current schema version", 5, db.openHelper.readableDatabase.version)
        db.close(); ctx.deleteDatabase(name)
    }
}
