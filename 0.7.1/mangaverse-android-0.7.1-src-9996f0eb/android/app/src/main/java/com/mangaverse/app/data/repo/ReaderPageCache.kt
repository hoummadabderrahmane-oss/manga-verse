package com.mangaverse.app.data.repo

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * The reader's page cache, and the only place chapter images are ever held.
 *
 * The owner approved native MangaDex reading on 2026-12-11 with six conditions attached, and this
 * class is built to keep them:
 *
 *  - bounded: at most [MAX_PAGES] decoded pages, dropped least-recently-used first;
 *  - cleared when the reader closes: [clear] is called on close, so nothing survives the session;
 *  - no persistent chapter storage: this is memory only, and the HTTP client below has no cache
 *    configured, so no byte of a chapter reaches the disk;
 *  - no offline chapter downloads: nothing here is written anywhere, so a chapter cannot be read
 *    without a connection;
 *  - no re-hosting or redistribution: the app fetches from the provider's own host and never serves
 *    an image to anyone else;
 *  - longer-term caching needs separate approval: nothing here outlives the reader.
 *
 * Page URLs also expire (MangaDex issues them for 15 minutes), so a stale page is refetched rather
 * than served from anything durable.
 */
object ReaderPageCache {
    /** The current page plus its neighbours. A hard cap, not a target. */
    const val MAX_PAGES = 6

    private val cache = object : LruCache<String, ImageBitmap>(MAX_PAGES) {}

    /**
     * Which reading session the cache currently belongs to.
     *
     * A page download that started in one session must never write its bytes into the next one, or into a
     * session that has been stopped by a removal. Every load carries the generation it started with, and
     * [putForSession] refuses anything that is not the current one. [clear] bumps the generation, so a
     * download already in flight when a chapter is removed cannot repopulate the cache afterwards.
     */
    @Volatile
    private var generation: Long = 0L

    fun session(): Long = generation

    fun isCurrent(session: Long): Boolean = session == generation

    fun get(url: String): ImageBitmap? = cache.get(url)

    /** Writes a page into the current session. Kept for callers that are already in that session. */
    fun put(url: String, image: ImageBitmap) {
        cache.put(url, image)
    }

    /**
     * Writes a page only if the session that asked for it is still the current one. Returns false when the
     * page was refused, which is what happens to a download that finishes after a removal or a close.
     */
    fun putForSession(url: String, image: ImageBitmap, session: Long): Boolean {
        if (!isCurrent(session)) return false
        cache.put(url, image)
        return true
    }

    /**
     * Ends the current session: every page is dropped and every download already in flight is invalidated,
     * so none of them can write into the cache afterwards.
     */
    fun clear() {
        generation++
        cache.evictAll()
    }

    /** How many pages are held right now; the reader shows it, and tests assert on it. */
    val heldPages: Int get() = cache.size()

    val limit: Int get() = MAX_PAGES
}

/** Fetches one page image from the provider's own host. No disk cache is configured, by design. */
object ReaderPageLoader {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            // No .cache(...) here on purpose: OkHttp keeps nothing unless a cache is configured,
            // so a chapter image is never written to the device.
            .build()
    }

    /** Calls currently downloading a page, so a removal or a close can cancel them. */
    private val inFlight = java.util.Collections.synchronizedSet(mutableSetOf<okhttp3.Call>())

    /**
     * Downloads one page for the session that is open now.
     *
     * If that session ends while the bytes are on the wire - because a removal landed or the reader
     * closed - the result is refused instead of cached, and the caller gets an IOException rather than an
     * image it would go on showing.
     */
    suspend fun load(url: String, session: Long = ReaderPageCache.session()): ImageBitmap =
        withContext(Dispatchers.IO) {
            val cached = ReaderPageCache.get(url)
            if (cached != null) return@withContext cached
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "MangaVerse/0.6.1 (Android; chapter reader)")
                .build()
            val call = client.newCall(request)
            inFlight.add(call)
            try {
                val bytes = call.execute().use { response ->
                    if (!response.isSuccessful) throw java.io.IOException("page request failed: " + response.code)
                    response.body?.bytes() ?: throw java.io.IOException("empty page response")
                }
                if (!ReaderPageCache.isCurrent(session)) {
                    throw java.io.IOException("the reading session ended while this page was downloading")
                }
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: throw java.io.IOException("page was not a decodable image")
                val image = bitmap.asImageBitmap()
                if (!ReaderPageCache.putForSession(url, image, session)) {
                    throw java.io.IOException("the reading session ended while this page was downloading")
                }
                image
            } finally {
                inFlight.remove(call)
            }
        }

    /** Cancels every page download in progress. Called when a removal lands or the reader closes. */
    fun cancelAll() {
        val calls = synchronized(inFlight) { inFlight.toList() }
        calls.forEach { runCatching { it.cancel() } }
        synchronized(inFlight) { inFlight.clear() }
    }
}
