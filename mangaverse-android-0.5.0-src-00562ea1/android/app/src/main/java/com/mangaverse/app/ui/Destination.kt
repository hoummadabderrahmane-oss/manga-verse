package com.mangaverse.app.ui

import androidx.annotation.DrawableRes
import com.mangaverse.app.R

/** The five primary destinations, in bottom-bar order. */
enum class Destination(val label: String, @DrawableRes val icon: Int) {
    Discover("Discover", R.drawable.ic_nav_discover),
    Library("Library", R.drawable.ic_nav_library),
    Downloads("Downloads", R.drawable.ic_nav_downloads),
    History("History", R.drawable.ic_nav_history),
    Profile("Profile", R.drawable.ic_nav_profile)
}
