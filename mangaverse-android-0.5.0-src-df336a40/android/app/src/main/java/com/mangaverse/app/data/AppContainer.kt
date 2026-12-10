package com.mangaverse.app.data

import android.content.Context
import com.mangaverse.app.data.db.MangaVerseDatabase
import com.mangaverse.app.data.remote.CloudSync
import com.mangaverse.app.data.remote.KeystoreSecureStore
import com.mangaverse.app.data.remote.MemorySecureStore
import com.mangaverse.app.data.remote.SecureStore
import com.mangaverse.app.data.repo.*

/**
 * Wires the database to the repositories and the backend client. One per process (see MangaVerseApp).
 * [secureStore] holds the sign-in tokens; the real app passes a Keystore-backed one, tests pass a
 * memory store because the JVM has no AndroidKeyStore.
 */
class AppContainer(
    val db: MangaVerseDatabase,
    clock: Clock = SystemClock,
    val secureStore: SecureStore = MemorySecureStore()
) {
    val catalog = CatalogRepository(db, clock)
    val library = LibraryRepository(db, clock)
    val reading = ReadingRepository(db, clock)
    val downloads = DownloadRepository(db, clock)
    val preferences = PreferencesRepository(db, clock)
    val seeder = SampleSeeder(db, clock)
    val cloud = CloudSync(db, preferences, secureStore, clock)

    /** Phase 4: real provider metadata, always through the backend gateway. */
    val catalogGateway = CatalogGatewayRepository(db.catalog(), { cloud.baseUrl() }, secureStore, clock)

    companion object {
        fun create(context: Context) =
            AppContainer(MangaVerseDatabase.open(context), secureStore = KeystoreSecureStore(context))
    }
}
