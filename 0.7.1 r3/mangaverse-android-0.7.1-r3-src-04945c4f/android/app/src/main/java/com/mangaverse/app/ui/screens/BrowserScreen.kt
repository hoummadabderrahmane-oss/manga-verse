package com.mangaverse.app.ui.screens

import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mangaverse.app.ui.MangaVerseAppState
import com.mangaverse.app.ui.theme.MvColors

/**
 * The web browser inside Discover.
 *
 * THIS IS A GENERAL BROWSER, NOT A PROVIDER CAPABILITY. The owner asked for a browser he can use to look at
 * the web from inside the app, and that is all this is. It is deliberately not wired to the compliance
 * record, not gated as a provider capability, and not a reading surface:
 *
 *  - it never asks the backend for anything, and no provider's `embedded_browsing` capability is consulted
 *    or enabled by it (that capability stays ungrounded and closed in the compliance record);
 *  - it does not inject JavaScript, does not scrape the DOM, does not share cookies or headers with our own
 *    requests, and does not try to detect, hide or bypass any interstitial, consent screen or paywall;
 *  - pages are shown as the site serves them, under the site's own name and address, never presented as
 *    Manga Verse's own reading surface or branded as part of the app;
 *  - chapter reading stays in Manga Verse's own reader, which is separately gated.
 *
 * If a future change needs any of the above, it is a provider capability question for the compliance record
 * and the owner, not a change to this file.
 */
@Composable
fun BrowserScreen(state: MangaVerseAppState, modifier: Modifier = Modifier) {
    var address by remember(state.browserUrl) { mutableStateOf(state.browserUrl) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var lastReload by remember { mutableStateOf(state.browserReloadToken) }

    fun go(raw: String) {
        val url = normaliseAddress(raw) ?: return
        address = url
        state.openInBrowser(url)
    }

    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrowserButton("<", enabled = state.browserCanGoBack, tag = "browser-back") {
                webView?.goBack()
            }
            Spacer(Modifier.width(6.dp))
            BrowserButton(">", enabled = state.browserCanGoForward, tag = "browser-forward") {
                webView?.goForward()
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, MvColors.GlassEdgeSoft, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                BasicTextField(
                    value = address,
                    onValueChange = { address = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = MvColors.TextPrimary),
                    cursorBrush = SolidColor(MvColors.Gold),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { go(address) }),
                    modifier = Modifier.fillMaxWidth().testTag("browser-url")
                )
            }
            Spacer(Modifier.width(8.dp))
            BrowserButton("Go", enabled = true, tag = "browser-go") { go(address) }
            Spacer(Modifier.width(6.dp))
            BrowserButton("Reload", enabled = state.browserUrl.isNotBlank(), tag = "browser-reload") {
                state.reloadBrowser()
            }
        }

        if (state.browserLoading) {
            LinearProgressIndicator(
                progress = { state.browserProgress },
                modifier = Modifier.fillMaxWidth().height(2.dp).testTag("browser-progress"),
                color = MvColors.Gold,
                trackColor = Color.Transparent
            )
        }

        val browserError = state.browserError
        if (browserError != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MvColors.Danger.copy(alpha = 0.12f))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("browser-error"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    browserError,
                    style = MaterialTheme.typography.labelSmall,
                    color = MvColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "Retry",
                    style = MaterialTheme.typography.labelMedium,
                    color = MvColors.Gold,
                    modifier = Modifier.clickable { state.reloadBrowser() }.padding(8.dp)
                )
            }
        }

        if (state.browserTitle.isNotBlank()) {
            Text(
                state.browserTitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
            )
        }

        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f).testTag("browser-view"),
            factory = { context ->
                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    // JavaScript and DOM storage stay ON: most of the web needs them, and a browser without
                    // them is not a browser. That is not a weakening, it is the baseline for general web
                    // content. What is refused is our own script injection, file access and mixed content.
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = true

                    // Nothing on the device is reachable from a page: no file:// reads, no content:// reads,
                    // and no file-origin page reaching across to anything else.
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    @Suppress("DEPRECATION")
                    settings.allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    settings.allowUniversalAccessFromFileURLs = false

                    // An https page may never pull http subresources, so a page cannot be silently downgraded.
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW

                    // Google Safe Browsing, where this API level has it (API 26+; the app's minSdk is 26).
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        settings.setSafeBrowsingEnabled(true)
                    }

                    // NOTE, deliberately not changed: the app itself still talks to the owner's LAN backend
                    // over plain HTTP. That is the network security config for our own OkHttp traffic, a
                    // different setting from this WebView's mixed-content rule. Turning cleartext off
                    // globally would break the backend, so it stays as it is.
                    // No shared cookie jar with our API client: the app's own requests use OkHttp and never
                    // see this WebView's cookies, and this WebView never sees our tokens.
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: android.webkit.WebResourceRequest?
                        ): Boolean {
                            val target = request?.url?.toString().orEmpty()
                            return when (classifyNavigation(target)) {
                                BrowserNavigation.Load -> false // stay inside the app
                                BrowserNavigation.ExternalApp -> {
                                    val opened = runCatching {
                                        context.startActivity(
                                            android.content.Intent(
                                                android.content.Intent.ACTION_VIEW,
                                                android.net.Uri.parse(target)
                                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                        true
                                    }.getOrDefault(false)
                                    if (!opened) state.onBrowserError("No app on this device can open " + target)
                                    true
                                }
                                BrowserNavigation.Unsupported -> {
                                    state.onBrowserError(
                                        "This link uses a scheme the browser will not open: " + target
                                    )
                                    true
                                }
                            }
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: android.webkit.WebResourceRequest?,
                            error: android.webkit.WebResourceError?
                        ) {
                            if (request?.isForMainFrame == true) {
                                state.onBrowserError(
                                    (error?.description?.toString() ?: "The page could not be loaded") +
                                        " (" + (error?.errorCode ?: -1) + ")"
                                )
                            }
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            url?.let { state.onBrowserNavigated(it, title = null, loading = true, progress = 0f) }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            url?.let {
                                state.onBrowserNavigated(
                                    it,
                                    title = view?.title,
                                    loading = false,
                                    progress = 1f
                                )
                            }
                            state.onBrowserHistory(view?.canGoBack() == true, view?.canGoForward() == true)
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            state.onBrowserProgress(newProgress / 100f)
                        }

                        override fun onReceivedTitle(view: WebView?, title: String?) {
                            state.onBrowserNavigated(
                                state.browserUrl,
                                title = title,
                                loading = state.browserLoading,
                                progress = state.browserProgress
                            )
                        }
                    }
                    if (state.browserUrl.isNotBlank()) loadUrl(state.browserUrl)
                    webView = this
                }
            },
            update = { view ->
                if (state.browserUrl.isNotBlank() && view.url != state.browserUrl) view.loadUrl(state.browserUrl)
                if (state.browserReloadToken != lastReload) {
                    lastReload = state.browserReloadToken
                    view.reload()
                }
                state.onBrowserHistory(view.canGoBack(), view.canGoForward())
            }
        )
    }
}

@Composable
private fun BrowserButton(label: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.03f))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(tag)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) MvColors.TextPrimary else MvColors.TextMuted
        )
    }
}

/** What the browser should do with a link it was asked to open. */
enum class BrowserNavigation { Load, ExternalApp, Unsupported }

/**
 * Decides how a link is handled, deliberately rather than by accident.
 *
 * http and https load inside the app. A scheme another app owns (mailto:, tel:, sms:, intent:) is handed to
 * the system so the right app opens, and if nothing can handle it the browser says so instead of crashing.
 * Everything else - javascript:, file:, content:, data: and anything unknown - is refused, because a general
 * browser inside an app has no business running script from a URL or reading local files.
 */
fun classifyNavigation(url: String): BrowserNavigation {
    val scheme = url.substringBefore(":", "").lowercase()
    return when (scheme) {
        "http", "https" -> BrowserNavigation.Load
        "mailto", "tel", "sms", "intent", "market", "geo" -> BrowserNavigation.ExternalApp
        else -> BrowserNavigation.Unsupported
    }
}

/**
 * Turns what a person types into a URL. Anything without a scheme is treated as https, and a bare word with
 * no dot is treated as a search on the web rather than a host, which is what people expect from an address
 * bar. Nothing else is rewritten.
 */
fun normaliseAddress(raw: String): String? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    if (text.startsWith("http://") || text.startsWith("https://")) return text
    val looksLikeHost = text.contains(".") && !text.contains(" ")
    return if (looksLikeHost) "https://$text" else "https://duckduckgo.com/?q=" + java.net.URLEncoder.encode(text, "UTF-8")
}
