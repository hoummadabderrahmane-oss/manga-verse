package com.mangaverse.app

import android.app.Application
import com.mangaverse.app.data.AppContainer

class MangaVerseApp : Application() {
    val container: AppContainer by lazy { AppContainer.create(this) }
}
