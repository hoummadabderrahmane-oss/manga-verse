package com.mangaverse.app.data

import com.mangaverse.app.R

/**
 * PHASE 1 SAMPLE DATA.
 *
 * Every title, chapter count, cover, progress number and history row in this file is
 * invented placeholder content for building and reviewing the interface. None of it comes
 * from a content provider, none of it is loaded from the network, and every screen that
 * shows it also shows a "Sample data" marker. Titles are fictional on purpose.
 *
 * When Room (phase 2) and the provider layer (phase 4) land, this object is replaced by real
 * repositories and the marker goes away with it.
 */
object SampleData {

    const val DISCLAIMER = "Sample data. Nothing here is loaded from a provider yet."

    val categories = listOf(
        "Action", "Romance", "Fantasy", "Slice of life", "Thriller",
        "Sci-fi", "Comedy", "Drama", "Supernatural", "Historical"
    )

    /** Only a placeholder source exists in phase 1; no provider is connected. */
    val sources = listOf("All sources", "Sample source")

    val titles: List<MangaTitle> = listOf(
        MangaTitle(
            id = "t01", title = "Neon Requiem", author = "A. Kurose", kind = TitleKind.Manga,
            status = TitleStatus.Ongoing, genres = listOf("Action", "Sci-fi", "Thriller"),
            synopsis = "A courier runs memory shards through a city that forgot how to sleep. " +
                "Every delivery costs her one of her own.",
            chapterCount = 84, rating = 4.7f, source = "Sample source",
            updatedLabel = "2 hours ago", coverSeed = 11, featuredTag = "Featured", artRes = R.drawable.art_hero_neon
        ),
        MangaTitle(
            id = "t02", title = "The Quiet Blade", author = "M. Sato", kind = TitleKind.Manga,
            status = TitleStatus.Ongoing, genres = listOf("Action", "Historical", "Drama"),
            synopsis = "A retired swordswoman agrees to teach one student, then discovers the " +
                "student was sent to kill her.",
            chapterCount = 41, rating = 4.6f, source = "Sample source",
            updatedLabel = "5 hours ago", coverSeed = 23, featuredTag = "Featured"
        ),
        MangaTitle(
            id = "t03", title = "Skyline Bloom", author = "J. Ha", kind = TitleKind.Manhwa,
            status = TitleStatus.Ongoing, genres = listOf("Romance", "Drama", "Slice of life"),
            synopsis = "Two rooftop gardeners in a vertical city keep meeting on the wrong " +
                "nights and leaving notes in the soil.",
            chapterCount = 62, rating = 4.4f, source = "Sample source",
            updatedLabel = "Yesterday", coverSeed = 37, featuredTag = "Featured"
        ),
        MangaTitle(
            id = "t04", title = "The Lost Crown", author = "D. Wren", kind = TitleKind.Manga,
            status = TitleStatus.Ongoing, genres = listOf("Action", "Fantasy"),
            synopsis = "A blacksmith forges weapons that remember the hands that held them, and one of them is a crown nobody can find.",
            chapterCount = 118, rating = 4.8f, source = "Sample source",
            updatedLabel = "3 hours ago", coverSeed = 5, featuredTag = "Featured", artRes = R.drawable.art_cover_lost_crown
        ),
        MangaTitle(
            id = "t05", title = "Ghost Frequency", author = "R. Ikeda", kind = TitleKind.Manga,
            status = TitleStatus.Ongoing, genres = listOf("Thriller", "Supernatural"),
            synopsis = "A late-night radio host starts receiving calls from a station that went " +
                "off air thirty years ago.",
            chapterCount = 27, rating = 4.3f, source = "Sample source",
            updatedLabel = "6 hours ago", coverSeed = 44
        ),
        MangaTitle(
            id = "t06", title = "Paper Constellations", author = "S. Ueda", kind = TitleKind.Manga,
            status = TitleStatus.Completed, genres = listOf("Slice of life", "Romance"),
            synopsis = "A planetarium caretaker maps the sky for a town that is slowly losing " +
                "its night.",
            chapterCount = 36, rating = 4.8f, source = "Sample source",
            updatedLabel = "1 week ago", coverSeed = 18
        ),
        MangaTitle(
            id = "t07", title = "Shadow Realm", author = "K. Mori", kind = TitleKind.Manhwa,
            status = TitleStatus.Ongoing, genres = listOf("Action", "Adventure", "Thriller"),
            synopsis = "Three rival families run one city block. Nobody remembers who signed the " +
                "original lease.",
            chapterCount = 203, rating = 4.6f, source = "Sample source",
            updatedLabel = "1 hour ago", coverSeed = 29, artRes = R.drawable.art_cover_shadow_realm
        ),
        MangaTitle(
            id = "t08", title = "Aster and Ash", author = "L. Vane", kind = TitleKind.Webtoon,
            status = TitleStatus.Ongoing, genres = listOf("Fantasy", "Romance"),
            synopsis = "A cartographer and a fire mage share one map and disagree about every " +
                "border on it.",
            chapterCount = 74, rating = 4.2f, source = "Sample source",
            updatedLabel = "Today", coverSeed = 51
        ),
        MangaTitle(
            id = "t09", title = "Zero Gravity Club", author = "P. Lim", kind = TitleKind.Manhwa,
            status = TitleStatus.Hiatus, genres = listOf("Comedy", "Sci-fi", "Slice of life"),
            synopsis = "Five students, one broken orbital club room, and a strict rule about not " +
                "letting go of the handrail.",
            chapterCount = 45, rating = 4.1f, source = "Sample source",
            updatedLabel = "3 weeks ago", coverSeed = 8
        ),
        MangaTitle(
            id = "t10", title = "The Lantern Eater", author = "H. Aoki", kind = TitleKind.Manga,
            status = TitleStatus.Ongoing, genres = listOf("Supernatural", "Fantasy", "Drama"),
            synopsis = "Something in the river eats lanterns and, occasionally, the wishes " +
                "written on them.",
            chapterCount = 58, rating = 4.5f, source = "Sample source",
            updatedLabel = "8 hours ago", coverSeed = 34
        ),
        MangaTitle(
            id = "t11", title = "Last Train North", author = "T. Okafor", kind = TitleKind.Manga,
            status = TitleStatus.Completed, genres = listOf("Drama", "Slice of life"),
            synopsis = "A conductor works the final year of a line that is being closed, one " +
                "passenger at a time.",
            chapterCount = 22, rating = 4.7f, source = "Sample source",
            updatedLabel = "2 months ago", coverSeed = 62
        ),
        MangaTitle(
            id = "t12", title = "Eternal Bloom", author = "N. Feng", kind = TitleKind.Manga,
            status = TitleStatus.Ongoing, genres = listOf("Romance", "Drama"),
            synopsis = "A gardener keeps one tree alive through every winter. The tree keeps " +
                "a promise she does not remember making.",
            chapterCount = 96, rating = 4.5f, source = "Sample source",
            updatedLabel = "4 hours ago", coverSeed = 15, artRes = R.drawable.art_cover_eternal_bloom
        ),
        MangaTitle(
            id = "t13", title = "Small Hours", author = "E. Duarte", kind = TitleKind.Webtoon,
            status = TitleStatus.Ongoing, genres = listOf("Romance", "Drama"),
            synopsis = "A night-shift bakery and the two people who keep ordering the same thing " +
                "at four in the morning.",
            chapterCount = 39, rating = 4.4f, source = "Sample source",
            updatedLabel = "Today", coverSeed = 47
        ),
        MangaTitle(
            id = "t14", title = "The Cartographer's Debt", author = "V. Sorensen", kind = TitleKind.Manga,
            status = TitleStatus.Ongoing, genres = listOf("Fantasy", "Historical", "Drama"),
            synopsis = "Every map she draws is accurate. Every map she draws also changes the " +
                "place it describes.",
            chapterCount = 71, rating = 4.6f, source = "Sample source",
            updatedLabel = "12 hours ago", coverSeed = 3
        ),
        MangaTitle(
            id = "t15", title = "Static Garden", author = "C. Bello", kind = TitleKind.Webtoon,
            status = TitleStatus.Ongoing, genres = listOf("Sci-fi", "Slice of life", "Comedy"),
            synopsis = "A maintenance crew keeps a generation ship's garden alive, mostly by " +
                "arguing about the thermostat.",
            chapterCount = 130, rating = 4.0f, source = "Sample source",
            updatedLabel = "2 days ago", coverSeed = 26
        ),
        MangaTitle(
            id = "t16", title = "Nine Names for Rain", author = "Y. Tanaka", kind = TitleKind.Manga,
            status = TitleStatus.Ongoing, genres = listOf("Drama", "Supernatural"),
            synopsis = "A village keeps nine names for rain. The ninth one is only said when " +
                "someone is not coming back.",
            chapterCount = 31, rating = 4.9f, source = "Sample source",
            updatedLabel = "Yesterday", coverSeed = 58
        )
    )

    fun title(id: String): MangaTitle? = titles.firstOrNull { it.id == id }

    val featured: List<MangaTitle> = titles.filter { it.featuredTag != null }

    val trending: List<MangaTitle> =
        listOf("t04", "t07", "t12", "t01", "t05", "t10").mapNotNull { id -> titles.firstOrNull { it.id == id } }

    val popularManhwa: List<MangaTitle> = titles.filter { it.kind == TitleKind.Manhwa }

    val recentlyUpdated: List<MangaTitle> =
        titles.filter { it.id in setOf("t08", "t13", "t07", "t01", "t04", "t12") }

    val newReleases: List<MangaTitle> =
        titles.filter { it.id in setOf("t16", "t14", "t11", "t06", "t09", "t02") }

    val library: List<LibraryEntry> = listOf(
        LibraryEntry("t01", Shelf.Reading, lastChapter = 47.0, totalChapters = 84, lastReadLabel = "2 hours ago", downloadedChapters = 12),
        LibraryEntry("t07", Shelf.Reading, lastChapter = 130.0, totalChapters = 203, lastReadLabel = "Yesterday", downloadedChapters = 3),
        LibraryEntry("t03", Shelf.Reading, lastChapter = 18.0, totalChapters = 62, lastReadLabel = "3 days ago"),
        LibraryEntry("t06", Shelf.Completed, lastChapter = 36.0, totalChapters = 36, lastReadLabel = "1 week ago", downloadedChapters = 36),
        LibraryEntry("t11", Shelf.Completed, lastChapter = 22.0, totalChapters = 22, lastReadLabel = "2 weeks ago"),
        LibraryEntry("t14", Shelf.PlanToRead, lastChapter = 0.0, totalChapters = 71, lastReadLabel = "Not started"),
        LibraryEntry("t05", Shelf.PlanToRead, lastChapter = 0.0, totalChapters = 27, lastReadLabel = "Not started"),
        LibraryEntry("t09", Shelf.OnHold, lastChapter = 12.0, totalChapters = 45, lastReadLabel = "1 month ago"),
        LibraryEntry("t02", Shelf.Dropped, lastChapter = 4.0, totalChapters = 41, lastReadLabel = "2 months ago"),
        LibraryEntry("t04", Shelf.Downloaded, lastChapter = 60.0, totalChapters = 118, lastReadLabel = "Today", downloadedChapters = 24),
        LibraryEntry("t10", Shelf.Downloaded, lastChapter = 31.0, totalChapters = 58, lastReadLabel = "4 days ago", downloadedChapters = 8)
    )

    val history: List<HistoryEntry> = listOf(
        HistoryEntry("t01", chapter = 47.0, page = 12, totalPages = 42, readAtLabel = "Today, 11:42"),
        HistoryEntry("t07", chapter = 130.0, page = 6, totalPages = 58, readAtLabel = "Yesterday, 22:05"),
        HistoryEntry("t04", chapter = 60.0, page = 31, totalPages = 47, readAtLabel = "Yesterday, 19:18"),
        HistoryEntry("t13", chapter = 39.0, page = 4, totalPages = 36, readAtLabel = "2 days ago"),
        HistoryEntry("t06", chapter = 36.0, page = 22, totalPages = 24, readAtLabel = "1 week ago"),
        HistoryEntry("t10", chapter = 31.0, page = 9, totalPages = 40, readAtLabel = "4 days ago")
    )

    val downloads: List<DownloadTask> = listOf(
        DownloadTask("d1", "t01", chapter = 48, state = DownloadState.Downloading, progress = 0.62f, sizeMb = 18.4f),
        DownloadTask("d2", "t01", chapter = 49, state = DownloadState.Queued, progress = 0f, sizeMb = 17.9f),
        DownloadTask("d3", "t04", chapter = 61, state = DownloadState.Paused, progress = 0.31f, sizeMb = 21.2f),
        DownloadTask("d4", "t07", chapter = 131, state = DownloadState.Failed, progress = 0.08f, sizeMb = 24.6f, note = "Sample failure. Nothing was actually downloaded."),
        DownloadTask("d5", "t03", chapter = 19, state = DownloadState.Completed, progress = 1f, sizeMb = 15.3f)
    )

    val stats = ReadingStats(
        titlesRead = 11,
        chaptersCompleted = 214,
        minutesThisWeek = 316,
        dayStreak = 9,
        weeklyMinutes = listOf(40, 62, 18, 75, 51, 44, 26)
    )

    /** Chapters for the details shell. Invented, and labelled as sample on screen. */
    fun chaptersFor(title: MangaTitle): List<Int> =
        (title.chapterCount downTo (title.chapterCount - 11).coerceAtLeast(1)).toList()
}
