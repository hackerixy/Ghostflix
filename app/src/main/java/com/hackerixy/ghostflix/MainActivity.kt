package com.hackerixy.ghostflix

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import java.net.URLConnection
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private lateinit var progress: ProgressBar
    private lateinit var content: FrameLayout
    private val home = "https://ghostflix.st/"
    // Curated host blocklist for ad networks, trackers, popunders and common redirectors.
    private val blockedHosts = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
        "adnxs.com", "popads.net", "popcash.net", "exoclick.com", "propellerads.com", "outbrain.com",
        "scorecardresearch.com", "adform.net", "advertising.com", "adsrvr.org", " taboola.com".trim(),
        "zedo.com", "casalemedia.com", "criteo.com", "criteo.net", "rubiconproject.com", "pubmatic.com",
        "openx.net", "smartadserver.com", " lijit.com".trim(), "sharethrough.com", "triplelift.com",
        "33across.com", "undertone.com", "yieldmo.com", "media.net", "mgid.com", "revcontent.com",
        "content.ad", "disqusads.com", "inmobi.com", "unityads.unity3d.com", "applovin.com",
        "vungle.com", "ironsrc.com", "chartboost.com", "tapjoy.com", "adcolony.com",
        "trafficjunky.net", "juicyads.com", " ero-advertising.com".trim(), "hilltopads.net",
        "onclickads.net", " redirectvoluum.com".trim(), "clk.sh", "linkvertise.com", "adf.ly",
        "shorte.st", "bc.vc", " ouo.io".trim(), "analytics.google.com", "googletagmanager.com",
        "google-analytics.com", "connect.facebook.net", "facebook.com/tr", "hotjar.com",
        "mixpanel.com", "amplitude.com", "segment.io", "quantserve.com", "bluekai.com",
        "demdex.net", "krxd.net", " everesttech.net".trim(), "moatads.com", " branch.io".trim()
    )
    private val trustedSiteHost = "ghostflix.st"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this).apply { setBackgroundColor(Color.rgb(8, 9, 18)) }
        content = FrameLayout(this)
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        setContentView(root)
        showSplash()
        setupBrowser()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (content.getChildAt(0)?.tag == "downloads") showBrowser()
                else if (::webView.isInitialized && webView.canGoBack()) webView.goBack()
                else finish()
            }
        })
    }

    private fun showSplash() {
        val splash = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(Color.rgb(8, 9, 18)); alpha = 0f }
        splash.addView(android.widget.ImageView(this).apply { setImageResource(R.drawable.ic_gfplays); scaleType = android.widget.ImageView.ScaleType.FIT_CENTER }, LinearLayout.LayoutParams(dp(132), dp(132)))
        splash.addView(TextView(this).apply { text = "GFPlays"; textSize = 34f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-black", Typeface.BOLD); gravity = Gravity.CENTER })
        splash.addView(TextView(this).apply { text = "by Hackerixy"; textSize = 14f; setTextColor(Color.rgb(156, 164, 190)); gravity = Gravity.CENTER })
        root.addView(splash, FrameLayout.LayoutParams(-1, -1))
        splash.scaleX = 0.88f; splash.scaleY = 0.88f
        splash.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(650).setInterpolator(AccelerateDecelerateInterpolator()).withEndAction {
            splash.animate().alpha(0f).setStartDelay(1050).setDuration(450).withEndAction { root.removeView(splash); showBrowser() }.start()
        }.start()
    }

    private fun setupBrowser() {
        webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.mediaPlaybackRequiresUserGesture = false
        webView.settings.javaScriptCanOpenWindowsAutomatically = false
        webView.settings.setSupportMultipleWindows(true)
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = false
        webView.settings.safeBrowsingEnabled = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean = false
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                if (url != null && Uri.parse(url).host?.let { it == trustedSiteHost || it.endsWith(".$trustedSiteHost") } == true) {
                    view.evaluateJavascript("""
                        (function(){
                          if(document.getElementById("gfplays-ad-filter")) return;
                          var style=document.createElement("style");
                          style.id="gfplays-ad-filter";
                          style.textContent='ins.adsbygoogle, .ad-container, .ad-banner, .advertisement, .adsbygoogle, iframe[src*="doubleclick.net"], iframe[src*="popads.net"] { display:none !important; } ';
                          (document.head||document.documentElement).appendChild(style);
                        })();
                    """.trimIndent(), null)
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme?.lowercase(Locale.ROOT)
                if (scheme != "https" && scheme != "http") return true
                val host = uri.host?.lowercase(Locale.ROOT) ?: return true
                if (isBlockedHost(host)) return true

                // Only allow cross-site main-frame navigation when the user tapped a link.
                // This prevents scripts, popunders and ad landing pages from hijacking the tab.
                if (request.isForMainFrame && !request.hasGesture()) {
                    val currentHost = view.url?.let { Uri.parse(it).host?.lowercase(Locale.ROOT) }
                    val sameSite = currentHost != null &&
                        (host == currentHost || host.endsWith(".$currentHost") ||
                         currentHost.endsWith(".$host") ||
                         host == trustedSiteHost || host.endsWith(".$trustedSiteHost"))
                    if (!sameSite) return true
                }
                return false
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val uri = request.url
                val host = uri.host?.lowercase(Locale.ROOT) ?: return null
                val path = uri.encodedPath?.lowercase(Locale.ROOT).orEmpty()
                val adPath = path.contains("/popunder") || path.contains("/popup") ||
                    path.contains("/adserver") || path.endsWith("/ads.js") ||
                    path.contains("/advertisement/")
                if (isBlockedHost(host) || adPath) {
                    return WebResourceResponse("text/plain", "utf-8", 204, "Blocked", emptyMap(), null)
                }
                return super.shouldInterceptRequest(view, request)
            }
        }
        webView.setOnLongClickListener {
            val link = webView.hitTestResult?.extra
            if (link != null && (link.startsWith("https://") || link.startsWith("http://"))) {
                android.app.AlertDialog.Builder(this).setTitle("Save episode or video")
                    .setItems(arrayOf("Download linked file", "Cancel")) { _, which ->
                        if (which == 0) enqueueDownload(link, webView.settings.userAgentString, null, null)
                    }.show()
                true
            } else false
        }
        webView.setDownloadListener(DownloadListener { url, userAgent, disposition, mimeType, _ -> enqueueDownload(url, userAgent, disposition, mimeType) })
        webView.loadUrl(home)
    }

    private fun showBrowser() {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(8, 9, 18)) }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(10), dp(12), dp(10)); setBackgroundColor(Color.rgb(17, 19, 34)) }
        bar.addView(TextView(this).apply { text = "GFPlays"; textSize = 22f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-black", Typeface.BOLD) })
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(actionButton("Downloads") { showDownloads() })
        val body = FrameLayout(this)
        (webView.parent as? android.view.ViewGroup)?.removeView(webView)
        body.addView(webView, FrameLayout.LayoutParams(-1, -1))
        progress.progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(167, 83, 255))
        body.addView(progress, FrameLayout.LayoutParams(-1, dp(3), Gravity.TOP))
        page.addView(bar); page.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        content.removeAllViews(); content.addView(page)
    }

    private fun showDownloads() {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(8, 9, 18)); tag = "downloads" }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14)); setBackgroundColor(Color.rgb(17, 19, 34)) }
        bar.addView(TextView(this).apply { text = "Downloads"; textSize = 26f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(actionButton("Refresh") { showDownloads() })
        bar.addView(actionButton("Back") { showBrowser() })
        page.addView(bar)
        val scroll = ScrollView(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(24)) }
        scroll.addView(list); page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        val trackedIds = getSharedPreferences("gfplays_downloads", MODE_PRIVATE).getStringSet("ids", emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
        val cursor = manager.query(DownloadManager.Query())
        var count = 0
        cursor?.use { c ->
            val idCol = c.getColumnIndex(DownloadManager.COLUMN_ID)
            val titleCol = c.getColumnIndex(DownloadManager.COLUMN_TITLE)
            val statusCol = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val uriCol = c.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
            val mimeCol = c.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)
            val reasonCol = c.getColumnIndex(DownloadManager.COLUMN_REASON)
            val bytesCol = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val totalCol = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                if (!trackedIds.contains(id)) continue
                count++
                val status = c.getInt(statusCol)
                val label = c.getString(titleCol) ?: "Download"
                val mime = if (mimeCol >= 0) c.getString(mimeCol) ?: "" else ""
                val bytes = if (bytesCol >= 0) c.getLong(bytesCol) else 0L
                val total = if (totalCol >= 0) c.getLong(totalCol) else -1L
                val reason = if (reasonCol >= 0) c.getInt(reasonCol) else 0
                val state = when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> "Ready to play"
                    DownloadManager.STATUS_FAILED -> "Failed: " + downloadFailure(reason)
                    DownloadManager.STATUS_RUNNING -> "Downloading " + percent(bytes, total)
                    DownloadManager.STATUS_PAUSED -> "Paused"
                    else -> "Queued"
                }
                val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(14), dp(14), dp(14)); background = android.graphics.drawable.GradientDrawable().apply { setColor(Color.rgb(30, 32, 52)); cornerRadius = dp(16).toFloat() } }
                card.addView(TextView(this).apply { text = label; textSize = 16f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD })
                card.addView(TextView(this).apply { text = state; textSize = 13f; setTextColor(Color.rgb(165, 173, 197)) })
                if (status == DownloadManager.STATUS_SUCCESSFUL && (mime.startsWith("video/") || mime == "application/octet-stream")) {
                    card.addView(actionButton("Play in GFPlays") {
                        val fileUri = manager.getUriForDownloadedFile(id)
                        if (fileUri != null) startActivity(Intent(this, PlayerActivity::class.java).setData(fileUri).putExtra("title", label))
                        else Toast.makeText(this, "Downloaded file is unavailable", Toast.LENGTH_SHORT).show()
                    })
                }
                val lp = LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(10); list.addView(card, lp)
            }
        }
        if (count == 0) list.addView(TextView(this).apply { text = "No GFPlays downloads yet. Use a download link provided by the website and it will appear here."; textSize = 15f; setTextColor(Color.rgb(170, 178, 200)); setPadding(dp(8), dp(24), dp(8), dp(24)) })
        content.removeAllViews(); content.addView(page)
    }

    private fun enqueueDownload(url: String, userAgent: String?, disposition: String?, mimeType: String?) {
        try {
            val uri = Uri.parse(url)
            if (uri.scheme != "https" && uri.scheme != "http") { Toast.makeText(this, "This link requires browser-based downloading; direct download unavailable", Toast.LENGTH_LONG).show(); return }
            val rawName = disposition?.let { android.webkit.URLUtil.guessFileName(url, it, mimeType) }
                ?: android.webkit.URLUtil.guessFileName(url, null, mimeType)
            val filename = safeFileName(rawName)
            val type = mimeType?.substringBefore(';')?.trim()?.takeIf { it.isNotBlank() } ?: URLConnection.guessContentTypeFromName(filename) ?: "application/octet-stream"
            val finalName = if (filename.endsWith(".bin", true)) {
                val ext = when (type.lowercase(Locale.ROOT)) {
                    "video/x-matroska" -> ".mkv"
                    "video/mp4" -> ".mp4"
                    "video/webm" -> ".webm"
                    "video/quicktime" -> ".mov"
                    else -> null
                }
                if (ext != null) filename.dropLast(4) + ext else filename
            } else filename
            val request = DownloadManager.Request(uri).setTitle(finalName).setDescription("GFPlays download").setMimeType(type)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "GFPlays/$finalName")
                .setAllowedOverMetered(true).setAllowedOverRoaming(true)
            if (!userAgent.isNullOrBlank()) request.addRequestHeader("User-Agent", userAgent)
            val pageUrl = webView.url
            if (pageUrl != null && (pageUrl.startsWith("https://") || pageUrl.startsWith("http://"))) {
                val ref = Uri.parse(pageUrl)
                val origin = "${ref.scheme}://${ref.encodedAuthority}"
                request.addRequestHeader("Referer", if (ref.host == uri.host) pageUrl else "$origin/")
                val page = Uri.parse(pageUrl)
                if (page.host == uri.host) {
                    request.addRequestHeader("Origin", "${page.scheme}://${page.encodedAuthority}")
                }
            }
            CookieManager.getInstance().flush()
            CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let { request.addRequestHeader("Cookie", it) }
            val downloadId = (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            val prefs = getSharedPreferences("gfplays_downloads", MODE_PRIVATE)
            val ids = prefs.getStringSet("ids", emptySet())?.toMutableSet() ?: mutableSetOf()
            ids.add(downloadId.toString())
            prefs.edit().putStringSet("ids", ids).apply()
            Toast.makeText(this, "Download started — open Downloads in GFPlays", Toast.LENGTH_LONG).show()
        } catch (e: Exception) { Toast.makeText(this, "Download failed: " + (e.message ?: "unknown error"), Toast.LENGTH_LONG).show() }
    }

    private fun downloadFailure(reason: Int): String = when (reason) {
        401 -> "Login required (401)"
        403 -> "Server denied download (403)"
        404 -> "File not found (404)"
        429 -> "Too many requests (429)"
        1006 -> "Storage full"
        1007 -> "Storage unavailable"
        1008 -> "File already exists"
        1004 -> "HTTP data error"
        1005 -> "Too many redirects"
        1002 -> "Cannot resume download"
        1009 -> "Unknown storage error"
        else -> "Code $reason"
    }

    private fun isBlockedHost(host: String): Boolean =
        blockedHosts.any { host == it || host.endsWith(".$it") }

    private fun safeFileName(value: String) = value.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._ -]"), "_").take(120).ifBlank { "download" }
    private fun percent(done: Long, total: Long) = if (total > 0) ((done * 100 / total).coerceIn(0, 100)).toString() + "%" else "in progress"
    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply { text = label; isAllCaps = false; setTextColor(Color.WHITE); backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(103, 55, 190)); setOnClickListener { action() } }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        if (::webView.isInitialized) { (webView.parent as? android.view.ViewGroup)?.removeView(webView); webView.destroy() }
        super.onDestroy()
    }
}
