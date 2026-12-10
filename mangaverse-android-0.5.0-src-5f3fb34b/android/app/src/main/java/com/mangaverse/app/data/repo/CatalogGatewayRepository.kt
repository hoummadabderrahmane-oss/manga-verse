package com.mangaverse.app.data.repo

import com.mangaverse.app.data.db.CatalogDao
import com.mangaverse.app.data.db.CatalogQueryEntity
import com.mangaverse.app.data.db.CatalogTitleEntity
import com.mangaverse.app.data.remote.CatalogApi
import com.mangaverse.app.data.remote.CatalogSourceStatusDto
import com.mangaverse.app.data.remote.CatalogTitleDto
import com.mangaverse.app.data.remote.RemoteApi
import com.mangaverse.app.data.remote.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException

/** One catalogue card, as the UI needs it. */
data class CatalogItem(
    val id: String,
    val title: String,
    val authorLine: String,
    val kind: String,
    val status: String,
    val genres: List<String>,
    val synopsis: String,
    val chapterCount: Int,
    val rating: Float,
    val year: Int?,
    val coverUrl: String?,
    val sourceUrl: String,
    /** Shown on the card and the detail screen, exactly as the backend supplied it. */
    val attribution: String,
    /** Enabled providers that carry this title. Never includes a disabled provider. */
    val providers: List<String>
)

/** A source the backend says is live. Disabled providers never reach this type. */
data class CatalogSource(val provider: String, val name: String, val attribution: String, val reviewedOn: String)

/** What a search produced: results plus whether they came from the network or the cache. */
data class CatalogOutcome(
    val items: List<CatalogItem>,
    val sources: List<CatalogSource>,
    val total: Int,
    val offline: Boolean,
    val degraded: Boolean
)

/**
 * Catalogue reads. The backend gateway is the only source of provider metadata; this class caches
 * what it receives so Discover still works with no connection, and it never writes to the user's
 * library, progress, history or downloads.
 */
class CatalogGatewayRepository(
    private val db: CatalogDao,
    private val baseUrl: suspend () -> String,
    private val store: SecureStore,
    private val clock: Clock = SystemClock,
    /** Tests pass a client pointed at a mock server; the app builds the real one. */
    private val api: (String) -> CatalogApi = { base -> RemoteApi.build(base, store) }
) {
    private var cachedApi: Pair<String, CatalogApi>? = null

    private suspend fun client(): CatalogApi {
        val base = baseUrl().ifBlank { return api("") }
        val current = cachedApi
        if (current != null && current.first == base) return current.second
        val built = api(base)
        cachedApi = base to built
        return built
    }

    fun observeCached(limit: Int = 40): Flow<List<CatalogItem>> =
        db.observeRecent(limit).map { rows -> rows.map { it.toItem() } }

    /**
     * Search through the gateway. On a network failure the last cached answer for the same
     * kind+query is returned with [CatalogOutcome.offline] set; with no cache, the caller gets the
     * exception and shows an error with a retry.
     */
    suspend fun search(query: String, kind: String?): CatalogOutcome = withContext(Dispatchers.IO) {
        val key = queryKey(query, kind)
        try {
            val response = client().search(query, kind?.takeIf { it != "All" })
            val items = response.items.orEmpty().filter { !it.id.isNullOrBlank() }
            val entities = items.map { it.toEntity(clock.now()) }
            if (entities.isNotEmpty()) db.upsertTitles(entities)
            db.upsertQuery(
                CatalogQueryEntity(key, entities.joinToString(",") { it.id }, clock.now(), response.total)
            )
            CatalogOutcome(
                items = items.map { it.toItem() },
                sources = response.sources.orEmpty().filter { it.enabled }.map { it.toSource() },
                total = response.total,
                offline = false,
                degraded = response.degraded
            )
        } catch (error: IOException) {
            cachedOutcome(key) ?: throw error
        } catch (error: retrofit2.HttpException) {
            if (error.code() in 500..599) cachedOutcome(key) ?: throw error else throw error
        }
    }

    /** The sources the backend says are live, for the "Metadata from ..." line. */
    suspend fun sources(): List<CatalogSource> = withContext(Dispatchers.IO) {
        runCatching {
            val response = client().providers()
            // The review date is a property of the whole compliance record, so the backend sends it
            // once at the top level; each source carries it so the UI can show it next to the name.
            val reviewed = response.reviewedOn.orEmpty()
            response.providers.orEmpty()
                .filter { it.enabled }
                .map { it.toSource(reviewed) }
        }.getOrDefault(emptyList())
    }

    private suspend fun cachedOutcome(key: String): CatalogOutcome? {
        val cached = db.query(key) ?: return null
        val ids = cached.itemIds.split(",").filter { it.isNotBlank() }
        if (ids.isEmpty()) return null
        val rows = db.titles(ids).associateBy { it.id }
        val items = ids.mapNotNull { rows[it]?.toItem() }
        if (items.isEmpty()) return null
        return CatalogOutcome(items, emptyList(), cached.total, offline = true, degraded = false)
    }

    private fun queryKey(query: String, kind: String?): String =
        "${(kind ?: "All").lowercase()}|${query.trim().lowercase()}"
}

private fun CatalogTitleDto.toEntity(now: Long) = CatalogTitleEntity(
    id = id.orEmpty(),
    title = title?.takeIf { it.isNotBlank() } ?: "(untitled)",
    authorLine = authors.orEmpty().joinToString(", "),
    kind = kind ?: "Unknown",
    status = status ?: "Unknown",
    genres = genres.orEmpty().joinToString(","),
    synopsis = description.orEmpty(),
    chapterCount = chapterCount ?: 0,
    rating = rating ?: 0f,
    year = year,
    coverUrl = coverUrl?.takeIf { it.isNotBlank() },
    sourceUrl = sourceUrl.orEmpty(),
    attribution = attribution.orEmpty(),
    providers = sources.orEmpty().mapNotNull { it.provider }.joinToString(","),
    fetchedAt = now
)

private fun CatalogTitleDto.toItem() = CatalogItem(
    id = id.orEmpty(),
    title = title?.takeIf { it.isNotBlank() } ?: "(untitled)",
    authorLine = authors.orEmpty().joinToString(", "),
    kind = kind ?: "Unknown",
    status = status ?: "Unknown",
    genres = genres.orEmpty(),
    synopsis = description.orEmpty(),
    chapterCount = chapterCount ?: 0,
    rating = rating ?: 0f,
    year = year,
    coverUrl = coverUrl?.takeIf { it.isNotBlank() },
    sourceUrl = sourceUrl.orEmpty(),
    attribution = attribution.orEmpty(),
    providers = sources.orEmpty().mapNotNull { it.provider }.ifEmpty { providersFallback() }
)

private fun CatalogTitleDto.providersFallback(): List<String> =
    listOfNotNull(id.orEmpty().substringBefore(":").takeIf { it.isNotBlank() })

private fun CatalogTitleEntity.toItem() = CatalogItem(
    id = id,
    title = title,
    authorLine = authorLine,
    kind = kind,
    status = status,
    genres = genres.split(",").filter { it.isNotBlank() },
    synopsis = synopsis,
    chapterCount = chapterCount,
    rating = rating,
    year = year,
    coverUrl = coverUrl,
    sourceUrl = sourceUrl,
    attribution = attribution,
    providers = providers.split(",").filter { it.isNotBlank() }
)

private fun CatalogSourceStatusDto.toSource(reviewedOnFallback: String = "") = CatalogSource(
    provider = provider.orEmpty(),
    name = name?.takeIf { it.isNotBlank() } ?: provider.orEmpty(),
    attribution = attribution.orEmpty(),
    reviewedOn = reviewedOn?.takeIf { it.isNotBlank() } ?: reviewedOnFallback
)
