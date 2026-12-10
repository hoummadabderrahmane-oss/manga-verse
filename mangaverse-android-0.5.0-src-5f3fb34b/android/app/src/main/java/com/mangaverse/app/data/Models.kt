package com.mangaverse.app.data

/** What kind of comic this is. Used for the source filter and the badges. */
enum class TitleKind(val label: String) { Manga("Manga"), Manhwa("Manhwa"), Webtoon("Webtoon") }

enum class TitleStatus(val label: String) { Ongoing("Ongoing"), Completed("Completed"), Hiatus("On hiatus") }

/** Library shelves, in the order the tabs appear. */
enum class Shelf(val label: String) {
    Reading("Reading"),
    Completed("Completed"),
    PlanToRead("Plan to read"),
    OnHold("On hold"),
    Dropped("Dropped"),
    Downloaded("Downloaded")
}

data class MangaTitle(
    val id: String,
    val title: String,
    val author: String,
    val kind: TitleKind,
    val status: TitleStatus,
    val genres: List<String>,
    val synopsis: String,
    val chapterCount: Int,
    val rating: Float,
    val source: String,
    val updatedLabel: String,
    val coverSeed: Int,
    val featuredTag: String? = null,
    /** Bundled artwork from the owner's own design mockup (drawable res id), if this sample title has one. */
    @androidx.annotation.DrawableRes val artRes: Int? = null
)

data class LibraryEntry(
    val titleId: String,
    val shelf: Shelf,
    val lastChapter: Int,
    val totalChapters: Int,
    val lastReadLabel: String,
    val downloadedChapters: Int = 0
)

data class HistoryEntry(
    val titleId: String,
    val chapter: Int,
    val page: Int,
    val totalPages: Int,
    val readAtLabel: String
)

enum class DownloadState(val label: String) {
    Queued("Queued"),
    Downloading("Downloading"),
    Paused("Paused"),
    Failed("Failed"),
    Completed("Completed")
}

data class DownloadTask(
    val id: String,
    val titleId: String,
    val chapter: Int,
    val state: DownloadState,
    val progress: Float,
    val sizeMb: Float,
    val note: String? = null
)

data class ReadingStats(
    val titlesRead: Int,
    val chaptersCompleted: Int,
    val minutesThisWeek: Int,
    val dayStreak: Int,
    val weeklyMinutes: List<Int>
)
