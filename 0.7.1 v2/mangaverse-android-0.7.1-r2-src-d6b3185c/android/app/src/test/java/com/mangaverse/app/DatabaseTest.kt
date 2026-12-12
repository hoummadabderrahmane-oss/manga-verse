package com.mangaverse.app

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.mangaverse.app.data.*
import com.mangaverse.app.data.db.*
import com.mangaverse.app.data.repo.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Phase 2 database tests. They run on the JVM under Robolectric with a real SQLite, not on a device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: MangaVerseDatabase
    private var now = 1_800_000_000_000L
    private val clock = Clock { now }
    private lateinit var c: AppContainer

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, MangaVerseDatabase::class.java).allowMainThreadQueries().build()
        c = AppContainer(db, clock)
    }
    @After fun tearDown() { db.close() }

    private fun seeded() = runBlocking { c.seeder.seedIfNeeded() }

    @Test fun seedWritesSampleCatalogueAndIsIdempotent() {
        assertTrue(seeded())
        val n = runBlocking { db.manga().count() }
        assertEquals(SampleData.titles.size, n)
        assertFalse(seeded())
        assertEquals(n, runBlocking { db.manga().count() })
        val titles = runBlocking { c.catalog.observeTitles().first() }
        assertEquals(SampleData.titles.size, titles.size)
        assertEquals(SampleData.title("t01")!!.genres.toSet(), titles.first { it.id == "t01" }.genres.toSet())
        assertEquals(SampleData.title("t01")!!.artRes, titles.first { it.id == "t01" }.artRes)
    }

    @Test fun everySeededTitleIsFlaggedSample() {
        seeded()
        val rows = runBlocking { db.manga().observeAll().first() }
        assertTrue(rows.all { it.isSample })
    }

    @Test fun seededLibraryMatchesSampleShelvesAndProgress() {
        seeded()
        val lib = runBlocking { c.library.observe().first() }
        assertEquals(SampleData.library.size, lib.size)
        val t01 = lib.first { it.titleId == "t01" }
        assertEquals(Shelf.Reading, t01.shelf)
        assertEquals(47.0, t01.lastChapter, 0.0001)
        assertEquals(0.0, lib.first { it.titleId == "t14" }.lastChapter, 0.0001)
        assertEquals("Not started", lib.first { it.titleId == "t14" }.lastReadLabel)
    }

    @Test fun addRemoveAndShelfChangePersistWithTombstones() = runBlocking {
        seeded()
        c.library.add("t15", Shelf.Reading)
        assertEquals(Shelf.Reading, c.library.observe().first().first { it.titleId == "t15" }.shelf)
        c.library.setShelf("t15", Shelf.Completed)
        assertEquals(Shelf.Completed, c.library.observe().first().first { it.titleId == "t15" }.shelf)
        assertEquals(SyncState.PENDING, db.library().get("t15")!!.syncState)
        c.library.remove("t15")
        assertNull(db.library().get("t15"))
        assertEquals(1, db.tombstones().all().count { it.entity == "library" && it.entityKey == "t15" })
        c.library.add("t15")
        assertEquals(0, db.tombstones().all().count { it.entityKey == "t15" })
    }

    @Test fun addingAnUnknownTitleIsIgnored() = runBlocking {
        seeded()
        c.library.add("does-not-exist")
        assertNull(db.library().get("does-not-exist"))
    }

    @Test fun saveProgressWritesProgressAndOneHistoryRowPerChapter() = runBlocking {
        seeded()
        now += 1000
        c.reading.saveProgress("t03", 19.0, 5, 30, durationSeconds = 120)
        now += 1000
        c.reading.saveProgress("t03", 19.0, 9, 30, durationSeconds = 60)
        val p = db.progress().get("t03")!!
        assertEquals(19.0, p.chapterNumber, 0.0001); assertEquals(9, p.page)
        val rows = db.history().observeAll().first().filter { it.mangaId == "t03" && it.chapterNumber == 19.0 }
        assertEquals(1, rows.size)
        assertEquals(180, rows[0].durationSeconds)
        assertEquals(19.0, c.library.observe().first().first { it.titleId == "t03" }.lastChapter, 0.0001)
        assertEquals("Today", c.reading.observeHistory().first().first().readAtLabel.substringBefore(','))
    }

    @Test fun saveProgressForUnknownTitleIsIgnored() = runBlocking {
        seeded()
        c.reading.saveProgress("nope", 1.0, 1, 10)
        assertNull(db.progress().get("nope"))
    }

    @Test fun clearHistoryEmptiesTableAndRecordsTombstone() = runBlocking {
        seeded()
        assertTrue(db.history().count() > 0)
        c.reading.clearHistory()
        assertEquals(0, db.history().count())
        assertTrue(db.tombstones().all().any { it.entity == "reading_history" })
        assertNotNull(db.progress().get("t01"))
    }

    @Test fun deletingATitleCascadesToItsRows() = runBlocking {
        seeded()
        assertTrue(db.chapters().countFor("t01") > 0)
        db.openHelper.writableDatabase.execSQL("DELETE FROM manga WHERE id = 't01'")
        assertEquals(0, db.chapters().countFor("t01"))
        assertNull(db.library().get("t01"))
        assertNull(db.progress().get("t01"))
        assertEquals(0, db.manga().genreCount("t01"))
        assertTrue(db.downloads().observeAll().first().none { it.mangaId == "t01" })
    }

    @Test fun downloadActionsAreStored() = runBlocking {
        seeded()
        c.downloads.update("d1") { it.copy(state = DownloadState.Paused) }
        assertEquals(DownloadState.Paused, c.downloads.observe().first().first { it.id == "d1" }.state)
        c.downloads.remove("d2")
        assertTrue(c.downloads.observe().first().none { it.id == "d2" })
    }

    @Test fun preferencesRoundTripAndDefaults() = runBlocking {
        assertEquals(UserPrefs(), c.preferences.observe().first())
        c.preferences.set("wifi_only", "false")
        c.preferences.set("reader_mode", "Paged")
        c.preferences.set("concurrent_downloads", "5.0")
        val p = c.preferences.observe().first()
        assertFalse(p.wifiOnly); assertEquals("Paged", p.readerMode); assertEquals(5f, p.concurrentDownloads)
        assertEquals(SyncState.SYNCED, run { c.preferences.set("local.x", "1"); db.preferences().observeAll().first().first { it.key == "local.x" }.syncState })
    }

    @Test fun statsAreDerivedFromHistory() = runBlocking {
        seeded()
        val s = c.reading.observeStats().first()
        assertEquals(7, s.weeklyMinutes.size)
        assertEquals(s.weeklyMinutes.sum(), s.minutesThisWeek)
        assertTrue(s.minutesThisWeek > 0)
        assertTrue(s.dayStreak >= 1)
        assertEquals(db.progress().observeAll().first().count { it.chapterNumber > 0 }, s.titlesRead)
        c.reading.clearHistory()
        val after = c.reading.observeStats().first()
        assertEquals(0, after.minutesThisWeek); assertEquals(0, after.dayStreak)
    }

    @Test fun dataSurvivesClosingAndReopeningTheDatabaseFile() = runBlocking {
        val name = "restart-test.db"
        ctx.deleteDatabase(name)
        fun open() = Room.databaseBuilder(ctx, MangaVerseDatabase::class.java, name).allowMainThreadQueries().addMigrations(*MangaVerseDatabase.ALL_MIGRATIONS).build()
        val first = open(); val c1 = AppContainer(first, clock)
        c1.seeder.seedIfNeeded()
        c1.library.add("t15", Shelf.OnHold)
        c1.reading.saveProgress("t15", 7.0, 3, 25)
        c1.preferences.set("theme_mode", "Light")
        first.close()
        val second = open(); val c2 = AppContainer(second, clock)
        assertFalse("seed must not run twice", c2.seeder.seedIfNeeded())
        val e = c2.library.observe().first().first { it.titleId == "t15" }
        assertEquals(Shelf.OnHold, e.shelf); assertEquals(7.0, e.lastChapter, 0.0001)
        assertEquals("Light", c2.preferences.observe().first().themeMode)
        assertEquals(SampleData.titles.size, second.manga().count())
        second.close(); ctx.deleteDatabase(name); Unit
    }

    @Test fun migrationFromVersion1KeepsRowsAndAddsDuration() = runBlocking {
        val name = "migrate-test.db"
        ctx.deleteDatabase(name)
        val schema = JSONObject(File("schemas/com.mangaverse.app.data.db.MangaVerseDatabase/1.json").readText()).getJSONObject("database")
        assertEquals(1, schema.getInt("version"))
        fun statements(): List<String> {
            val out = mutableListOf<String>()
            val ents = schema.getJSONArray("entities")
            for (i in 0 until ents.length()) {
                val e = ents.getJSONObject(i); val t = e.getString("tableName")
                out += e.getString("createSql").replace("\${TABLE_NAME}", t)
                val idx = e.optJSONArray("indices")
                if (idx != null) for (j in 0 until idx.length()) out += idx.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", t)
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) out += setup.getString(i)
            return out
        }
        val v1 = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx).name(name).callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) { statements().forEach { db.execSQL(it) } }
                override fun onUpgrade(db: SupportSQLiteDatabase, o: Int, n: Int) {}
            }).build()
        )
        val raw = v1.writableDatabase
        raw.execSQL("INSERT INTO manga VALUES ('m1','Old','A','Manga','Ongoing','s',5,4.0,'Sample source',1,1,NULL,1,NULL,1,1)")
        raw.execSQL("INSERT INTO reading_history (mangaId,chapterNumber,page,totalPages,readAt,syncState) VALUES ('m1',3,4,20,99,1)")
        v1.close()
        val migrated = Room.databaseBuilder(ctx, MangaVerseDatabase::class.java, name).allowMainThreadQueries()
            .addMigrations(*MangaVerseDatabase.ALL_MIGRATIONS).build()
        val row = migrated.history().observeAll().first().single()
        assertEquals("m1", row.mangaId); assertEquals(3.0, row.chapterNumber, 0.0001); assertEquals(99L, row.readAt)
        assertEquals(0, row.durationSeconds)
        assertEquals("Old", migrated.manga().get("m1")!!.title)
        migrated.close(); ctx.deleteDatabase(name); Unit
    }

    @Test fun missingMigrationFailsInsteadOfWipingData() {
        val name = "nomig-test.db"; ctx.deleteDatabase(name)
        val schema = JSONObject(File("schemas/com.mangaverse.app.data.db.MangaVerseDatabase/1.json").readText()).getJSONObject("database")
        val v1 = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx).name(name).callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    val ents = schema.getJSONArray("entities")
                    for (i in 0 until ents.length()) { val e = ents.getJSONObject(i); db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", e.getString("tableName"))) }
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, o: Int, n: Int) {}
            }).build()
        )
        v1.writableDatabase; v1.close()
        val noMig = Room.databaseBuilder(ctx, MangaVerseDatabase::class.java, name).allowMainThreadQueries().build()
        val failed = try { noMig.openHelper.writableDatabase; false } catch (e: IllegalStateException) { true }
        assertTrue("opening v1 file without a migration must throw", failed)
        noMig.close(); ctx.deleteDatabase(name)
    }

    @Test fun timeLabels() {
        val h = 3_600_000L
        assertEquals("2 hours ago", TimeLabels.relative(10 * h, 8 * h))
        assertEquals("Yesterday", TimeLabels.relative(40 * h, 14 * h))
        assertEquals("3 days ago", TimeLabels.relative(100 * h, 28 * h))
        assertEquals("2 months ago", TimeLabels.relative(70 * 24 * h, 0))
        assertEquals(2 * h, TimeLabels.sampleOffsetMs("2 hours ago"))
        assertEquals(7 * 24 * h, TimeLabels.sampleOffsetMs("1 week ago"))
        assertTrue(TimeLabels.sampleOffsetMs("Yesterday, 22:05") >= 24 * h)
    }
}
