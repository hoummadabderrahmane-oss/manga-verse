package com.mangaverse.app

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.mangaverse.app.data.db.MangaVerseDatabase
import com.mangaverse.app.data.db.SyncState
import com.mangaverse.app.data.db.SyncTombstoneEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Phase 3 schema change: v2 -> v3 adds downloads.syncState and sync_tombstones.payload. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationV3Test {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun statementsFor(version: Int): List<String> {
        val schema = JSONObject(
            File("schemas/com.mangaverse.app.data.db.MangaVerseDatabase/$version.json").readText()
        ).getJSONObject("database")
        val out = mutableListOf<String>()
        val ents = schema.getJSONArray("entities")
        for (i in 0 until ents.length()) {
            val e = ents.getJSONObject(i); val t = e.getString("tableName")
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

    private fun makeDatabaseAt(version: Int, name: String) {
        val statements = statementsFor(version)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx).name(name).callback(
                object : SupportSQLiteOpenHelper.Callback(version) {
                    override fun onCreate(db: SupportSQLiteDatabase) { statements.forEach { db.execSQL(it) } }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }
            ).build()
        )
        val raw = helper.writableDatabase
        raw.execSQL("INSERT INTO manga VALUES ('m1','Old','A','Manga','Ongoing','s',5,4.0,'Sample source',1,1,NULL,1,NULL,1,1)")
        raw.execSQL("INSERT INTO downloads VALUES ('d1','m1',2,'Completed',1.0,10.0,NULL,1,2)")
        helper.close()
    }

    @Test
    fun version2DownloadsSurviveAndBecomeSynced(): Unit = runBlocking {
        val name = "migrate-v3.db"
        ctx.deleteDatabase(name)
        makeDatabaseAt(2, name)
        val db = Room.databaseBuilder(ctx, MangaVerseDatabase::class.java, name)
            .allowMainThreadQueries().addMigrations(*MangaVerseDatabase.ALL_MIGRATIONS).build()
        val row = db.downloads().get("d1")
        assertNotNull(row)
        assertEquals("m1", row!!.mangaId)
        assertEquals(10.0f, row.sizeMb, 0.001f)
        assertEquals("downloads written before phase 3 must not be re-pushed", SyncState.SYNCED, row.syncState)
        assertEquals(0, db.downloads().pending().size)
        db.close(); ctx.deleteDatabase(name)
    }

    @Test
    fun tombstonesCanCarryAPayloadAfterUpgrade(): Unit = runBlocking {
        val name = "migrate-v3b.db"
        ctx.deleteDatabase(name)
        makeDatabaseAt(2, name)
        val db = Room.databaseBuilder(ctx, MangaVerseDatabase::class.java, name)
            .allowMainThreadQueries().addMigrations(*MangaVerseDatabase.ALL_MIGRATIONS).build()
        db.tombstones().insert(SyncTombstoneEntity(entity = "library", entityKey = "m1", deletedAt = 5L, payload = "Reading"))
        val stored = db.tombstones().all().single()
        assertEquals("Reading", stored.payload)
        assertEquals("library", stored.entity)
        db.close(); ctx.deleteDatabase(name)
    }

    @Test
    fun freshInstallCreatesTheCurrentSchemaVersion(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ctx, MangaVerseDatabase::class.java).allowMainThreadQueries().build()
        db.manga().count()
        // Phase 4 moved the schema to v4; a fresh install lands on whatever version ships today.
        assertEquals(5, db.openHelper.readableDatabase.version)
        db.close()
    }
}
