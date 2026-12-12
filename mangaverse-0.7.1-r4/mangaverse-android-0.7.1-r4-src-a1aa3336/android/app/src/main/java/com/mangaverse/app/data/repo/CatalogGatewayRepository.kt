package com.mangaverse.app.data.repo

import com.mangaverse.app.data.db.CatalogDao
import com.mangaverse.app.data.db.CatalogQueryEntity
import com.mangaverse.app.data.db.CatalogTitleEntity
import com.mangaverse.app.data.remote.CatalogApi
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mangaverse.app.data.remote.CatalogChaptersDto
import com.mangaverse.app.data.remote.CatalogPagesDto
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

/** One chapter row, exactly as the gateway supplied it. */
data class CatalogChapter(
    val provider: String,
    val chapterId: String,
    /** The number as the source printed it ("12", "12.5"), never re-formatted here. */
    val numberLabel: String,
    val title: String?,
    val language: String,
    val pages: Int?,
    /** The group that released this chapter. Null means the source did not say, and the UI says so. */
    val scanlationGroup: String?,
    val sourceUrl: String?,
    val externalUrl: String?,
    /** False when the chapter cannot be opened in the reader (hosted on the publisher's site, or unavailable). */
    val readable: Boolean
)

/** A title's chapters plus the attribution and conditions that must travel with them. */
data class ChapterList(
    val provider: String,
    val providerName: String,
    val attribution: String,
    val termsUrl: String,
    val conditions: List<String>,
    val items: List<CatalogChapter>,
    val total: Int?,
    val hasMore: Boolean,
    val offset: Int,
    val unavailableReason: String?
)

/** Page image URLs for one chapter, with the lifetime of the base URL they point at. */
data class ReaderPages(
    val provider: String,
    val chapterId: String,
    val quality: String,
    val pageUrls: List<String>,
    val expiresInSeconds: Int,
    val attribution: String,
    val conditions: List<String>
)

/**
 * Whether a chapter may be read, answered before a reading session starts. When the check cannot be
 * made, the repository throws instead of returning a permissive default: the caller refuses.
 */
data class ChapterStatus(
    val provider: String,
    val chapterId: String,
    val removed: Boolean,
    val reason: String?,
    val requestedBy: String?,
    val scanlationGroup: String?,
    val readable: Boolean
)

/**
 * The backend refused a capability or a chapter. [message] is written to be shown to the reader:
 * it is the gateway's own reason, not a guess made here.
 */
class CatalogRefusedException(val capability: String?, message: String) : Exception(message)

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
        // The catalogue goes through the same gate as sync: a saved http address stops working when the
        // owner turns the switch off.
        com.mangaverse.app.data.remote.CleartextGate.enforce(base)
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

    /**
     * A title's chapters, through the gateway. Nothing is cached to disk: if the request fails the
     * caller shows the error, because a stale chapter list could offer a chapter that is gone.
     */
    suspend fun chapters(
        item: CatalogItem,
        language: String = "en",
        limit: Int = 100,
        offset: Int = 0
    ): ChapterList = withContext(Dispatchers.IO) {
        val (provider, providerId) = split(item.id)
        val response = calling { client().chapters(provider, providerId, language, limit, offset) }
        ChapterList(
            provider = response.provider ?: provider,
            providerName = response.providerName.orEmpty(),
            attribution = response.attribution.orEmpty(),
            termsUrl = response.termsUrl.orEmpty(),
            conditions = response.conditions.orEmpty(),
            items = response.items.orEmpty()
                .filter { !it.chapterId.isNullOrBlank() }
                .map { it.toChapter(provider) },
            total = response.total,
            hasMore = response.hasMore,
            offset = response.offset,
            unavailableReason = response.unavailableReason
        )
    }

    /**
     * Asks whether this chapter may be read. Called before every reading session, so a removed
     * chapter never starts to render. Any failure here is the caller's signal to refuse: an
     * unreadable answer is never treated as permission.
     */
    suspend fun chapterStatus(provider: String, chapterId: String): ChapterStatus =
        withContext(Dispatchers.IO) {
            val response = calling { client().chapterStatus(provider, chapterId) }
            ChapterStatus(
                provider = response.provider ?: provider,
                chapterId = response.chapterId ?: chapterId,
                removed = response.removed,
                reason = response.reason,
                requestedBy = response.requestedBy,
                scanlationGroup = response.scanlationGroup,
                readable = response.readable && !response.removed
            )
        }

    /**
     * Page URLs for one chapter. These are the provider's own image URLs with the lifetime the
     * provider gave them; the reader holds them in memory only and drops them when it closes.
     */
    suspend fun pages(provider: String, chapterId: String, quality: String = "data-saver"): ReaderPages =
        withContext(Dispatchers.IO) {
            val response = calling { client().pages(provider, chapterId, quality) }
            ReaderPages(
                provider = response.provider ?: provider,
                chapterId = response.chapterId ?: chapterId,
                quality = response.quality ?: quality,
                pageUrls = response.pages.orEmpty().filter { it.isNotBlank() },
                expiresInSeconds = response.expiresInSeconds ?: 0,
                attribution = response.attribution.orEmpty(),
                conditions = response.conditions.orEmpty()
            )
        }

    /**
     * Runs a gateway call and turns its refusals into something a screen can show. A 403 carries the
     * backend's capability and reason; a 502 carries the reason as plain text.
     */
    private suspend fun <T> calling(block: suspend () -> T): T = try {
        block()
    } catch (error: retrofit2.HttpException) {
        if (error.code() == 403 || error.code() == 451 || error.code() == 502) throw refused(error)
        else throw error
    }

    private fun refused(error: retrofit2.HttpException): CatalogRefusedException {
        val raw = runCatching { error.response()?.errorBody()?.string() }.getOrNull().orEmpty()
        val parsed = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull()
        val inner = parsed?.getAsJsonObject("error")
        val message = inner?.get("message")
        if (message != null && message.isJsonObject) {
            val detail: JsonObject = message.asJsonObject
            val capability = detail.get("capability")?.takeIf { !it.isJsonNull }?.asString
            val reason = detail.get("reason")?.takeIf { !it.isJsonNull }?.asString
            val text = when {
                capability == "native_reading" && reason != null ->
                    "Reading is closed in this build: " + reason
                capability == "native_reading" ->
                    "Reading is closed in this build. The owner has approved it but has not activated it yet."
                capability != null && reason != null ->
                    "This source is not approved for " + capability.replace('_', ' ') + ": " + reason
                capability != null -> "This source is not approved for " + capability.replace('_', ' ')
                reason != null -> reason
                else -> "The source refused this request."
            }
            return CatalogRefusedException(capability, text)
        }
        if (error.code() == 451) {
            val removed = inner?.get("message")
            val reason = removed?.takeIf { it.isJsonObject }
                ?.asJsonObject?.get("reason")?.takeIf { !it.isJsonNull }?.asString
            return CatalogRefusedException(
                "removed",
                "This chapter was removed at the scanlation group's request" +
                    (reason?.let { ": " + it } ?: ".") + " Nothing was downloaded."
            )
        }
        val text = message?.takeIf { it.isJsonPrimitive }?.asString
            ?: "The source refused this request."
        return CatalogRefusedException(null, text)
    }

    /** The gateway's ids are "<provider>:<provider_id>". */
    private fun split(id: String): Pair<String, String> {
        val at = id.indexOf(':')
        return if (at <= 0) "" to id else id.substring(0, at) to id.substring(at + 1)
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

private fun com.mangaverse.app.data.remote.CatalogChapterDto.toChapter(fallbackProvider: String) = CatalogChapter(
    provider = provider?.takeIf { it.isNotBlank() } ?: fallbackProvider,
    chapterId = chapterId.orEmpty(),
    numberLabel = numberLabel?.takeIf { it.isNotBlank() }
        ?: number?.let { if (it == it.toInt().toFloat()) it.toInt().toString() else it.toString() }
        ?: "?",
    title = title?.takeIf { it.isNotBlank() },
    language = language?.takeIf { it.isNotBlank() } ?: "en",
    pages = pages,
    // A group called "Unknown" tells nobody anything; a missing group is reported as not stated.
    scanlationGroup = scanlationGroup?.trim()?.takeIf {
        it.isNotBlank() && it.lowercase() !in setOf("unknown", "n/a", "none")
    },
    sourceUrl = sourceUrl?.takeIf { it.isNotBlank() },
    externalUrl = externalUrl?.takeIf { it.isNotBlank() },
    readable = readable
)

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
