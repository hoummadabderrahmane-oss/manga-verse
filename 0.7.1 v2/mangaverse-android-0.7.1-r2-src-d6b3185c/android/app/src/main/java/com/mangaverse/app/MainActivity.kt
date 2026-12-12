package com.mangaverse.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.mangaverse.app.ui.MangaVerseAppState
import com.mangaverse.app.ui.MangaVerseRoot

class MainActivity : ComponentActivity() {

    private lateinit var appState: MangaVerseAppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        appState = MangaVerseAppState((application as MangaVerseApp).container, lifecycleScope)
        setContent {
            MangaVerseRoot(appState)
        }
    }
}
