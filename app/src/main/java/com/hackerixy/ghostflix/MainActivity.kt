package com.hackerixy.ghostflix

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import java.net.HttpURLConnection
import java.net.URL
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
    private val downloadUiHandler = Handler(Looper.getMainLooper())
    private var downloadUiRunnable: Runnable? = null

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
            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean {
                if (!isUserGesture || resultMsg == null) return false
                val popup = WebView(this@MainActivity)
                popup.settings.javaScriptEnabled = true
                popup.settings.domStorageEnabled = true
                popup.settings.javaScriptCanOpenWindowsAutomatically = true
                popup.settings.setSupportMultipleWindows(true)
                popup.settings.safeBrowsingEnabled = true
                CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true)
                popup.webViewClient = WebViewClient()
                popup.webChromeClient = WebChromeClient()
                popup.setDownloadListener { link, agent, disposition, type, _ -> enqueueDownload(link, agent, disposition, type, popup.url, popup.title) }
                val dialog = android.app.Dialog(this@MainActivity)
                val layout = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(8, 9, 18)) }
                val bar = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(6), dp(12), dp(6)); setBackgroundColor(Color.rgb(17, 19, 34)) }
                bar.addView(TextView(this@MainActivity).apply { text = "New tab"; setTextColor(Color.WHITE); textSize = 16f }, LinearLayout.LayoutParams(0, -2, 1f))
                bar.addView(actionButton("Close tab") { dialog.dismiss() })
                layout.addView(bar); layout.addView(popup, LinearLayout.LayoutParams(-1, 0, 1f))
                dialog.setContentView(layout)
                dialog.setOnDismissListener { (popup.parent as? android.view.ViewGroup)?.removeView(popup); popup.stopLoading(); popup.destroy() }
                dialog.show(); dialog.window?.setLayout(-1, -1)
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                transport.webView = popup
                resultMsg.sendToTarget()
                return true
            }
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
                if (isBlockedHost(host)) {
                    if (request.isForMainFrame && request.hasGesture()) openLinkInNewTab(uri.toString())
                    return true
                }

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
                        if (which == 0) enqueueDownload(link, webView.settings.userAgentString, null, null, webView.url, webView.title)
                    }.show()
                true
            } else false
        }
        webView.setDownloadListener(DownloadListener { url, userAgent, disposition, mimeType, _ -> enqueueDownload(url, userAgent, disposition, mimeType, webView.url, webView.title) })
        webView.loadUrl(home)
    }

    private fun openLinkInNewTab(url: String) {
        val popup = WebView(this)
        popup.settings.javaScriptEnabled = true
        popup.settings.domStorageEnabled = true
        popup.settings.safeBrowsingEnabled = true
        CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true)
        popup.webViewClient = WebViewClient()
        popup.webChromeClient = WebChromeClient()
        popup.setDownloadListener { link, agent, disposition, type, _ -> enqueueDownload(link, agent, disposition, type, popup.url, popup.title) }
        val dialog = android.app.Dialog(this)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(8, 9, 18)) }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(6), dp(12), dp(6)); setBackgroundColor(Color.rgb(17, 19, 34)) }
        bar.addView(TextView(this).apply { text = "Ad page • New tab"; textSize = 16f; setTextColor(Color.WHITE) }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(actionButton("Close") { dialog.dismiss() })
        layout.addView(bar); layout.addView(popup, LinearLayout.LayoutParams(-1, 0, 1f))
        dialog.setContentView(layout)
        dialog.setOnDismissListener { (popup.parent as? android.view.ViewGroup)?.removeView(popup); popup.stopLoading(); popup.destroy() }
        dialog.show(); dialog.window?.setLayout(-1, -1)
        popup.loadUrl(url)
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
        downloadUiRunnable?.let { downloadUiHandler.removeCallbacks(it) }
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(8, 9, 18)); tag = "downloads" }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14)); setBackgroundColor(Color.rgb(17, 19, 34)) }
        bar.addView(TextView(this).apply { text = "Offline Library"; textSize = 24f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(actionButton("Refresh") { showDownloads() })
        bar.addView(actionButton("Back") { downloadUiRunnable?.let { downloadUiHandler.removeCallbacks(it) }; showBrowser() })
        page.addView(bar)
        page.addView(TextView(this).apply { text = "Your saved videos • available on this device"; textSize = 13f; setTextColor(Color.rgb(160, 168, 193)); setPadding(dp(16), dp(10), dp(16), dp(4)) })
        val scroll = ScrollView(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(24)) }
        scroll.addView(list); page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        content.removeAllViews(); content.addView(page)
        val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        val trackedIds = getSharedPreferences("gfplays_downloads", MODE_PRIVATE).getStringSet("ids", emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
        data class DownloadRow(val id: Long, val title: TextView, val state: TextView, val bar: ProgressBar, val play: Button, val cancel: Button)
        data class SpeedSample(var bytes: Long, var atMs: Long)
        val speedSamples = mutableMapOf<Long, SpeedSample>()
        val rows = mutableListOf<DownloadRow>()
        if (trackedIds.isEmpty()) list.addView(TextView(this).apply { text = "No saved videos yet. Start a download from a video link and it will appear here."; textSize = 15f; setTextColor(Color.rgb(170, 178, 200)); setPadding(dp(8), dp(24), dp(8), dp(24)) })
        else {
            var lastCategory: String? = null
            val categoryPrefs = getSharedPreferences("gfplays_downloads", MODE_PRIVATE)
            trackedIds.sortedBy { categoryPrefs.getString("category_$it", "Other videos") ?: "Other videos" }.forEach { id ->
            val categoryName = categoryPrefs.getString("category_$id", "Other videos") ?: "Other videos"
            if (categoryName != lastCategory) {
                list.addView(TextView(this).apply { text = categoryName; textSize = 18f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; setPadding(dp(4), dp(16), dp(4), dp(8)) })
                lastCategory = categoryName
            }
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(14), dp(14), dp(14)); background = android.graphics.drawable.GradientDrawable().apply { setColor(Color.rgb(30, 32, 52)); cornerRadius = dp(16).toFloat() } }
            val title = TextView(this).apply { text = "Saved video"; textSize = 16f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD }
            val state = TextView(this).apply { text = "Checking download…"; textSize = 13f; setTextColor(Color.rgb(165, 173, 197)); setPadding(0, dp(6), 0, dp(5)) }
            val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(167, 83, 255)) }
            val play = actionButton("Play offline") {
                val uri = manager.getUriForDownloadedFile(id)
                if (uri != null) startActivity(Intent(this, PlayerActivity::class.java).setData(uri).putExtra("title", title.text.toString()))
                else Toast.makeText(this, "This video is not ready yet", Toast.LENGTH_SHORT).show()
            }.apply { isEnabled = false }
            val cancel = actionButton("Remove download") {
                try {
                    manager.remove(id)
                    val current = getSharedPreferences("gfplays_downloads", MODE_PRIVATE)
                        .getStringSet("ids", emptySet())?.toMutableSet() ?: mutableSetOf()
                    current.remove(id.toString())
                    getSharedPreferences("gfplays_downloads", MODE_PRIVATE).edit().putStringSet("ids", current).remove("category_$id").apply()
                    speedSamples.remove(id)
                    showDownloads()
                    Toast.makeText(this, "Download removed", Toast.LENGTH_SHORT).show()
                } catch (t: Throwable) {
                    Toast.makeText(this, "Could not remove download: ${t.message ?: "unknown error"}", Toast.LENGTH_SHORT).show()
                }
            }
            card.addView(title); card.addView(state); card.addView(pb, LinearLayout.LayoutParams(-1, dp(6)))
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            actions.addView(play, LinearLayout.LayoutParams(0, -2, 1f))
            actions.addView(cancel, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(actions)
            val lp = LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(10); list.addView(card, lp)
            rows.add(DownloadRow(id, title, state, pb, play, cancel))
            }
        }
        val refresh = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed || content.getChildAt(0)?.tag != "downloads") return
                try {
                    rows.forEach { row ->
                        val cursor = manager.query(DownloadManager.Query().setFilterById(row.id))
                        cursor?.use { cur ->
                            if (!cur.moveToFirst()) { row.state.text = "Download record unavailable"; return@use }
                            fun col(name: String) = cur.getColumnIndex(name)
                            val ti=col(DownloadManager.COLUMN_TITLE); val si=col(DownloadManager.COLUMN_STATUS)
                            val bi=col(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR); val zi=col(DownloadManager.COLUMN_TOTAL_SIZE_BYTES); val ri=col(DownloadManager.COLUMN_REASON)
                            if (ti>=0) row.title.text=cur.getString(ti) ?: "Saved video"
                            val status=if(si>=0) cur.getInt(si) else DownloadManager.STATUS_FAILED
                            val bytes=if(bi>=0) cur.getLong(bi) else 0L
                            val total=if(zi>=0) cur.getLong(zi) else -1L
                            val reason=if(ri>=0) cur.getInt(ri) else 0
                            row.bar.isIndeterminate=status==DownloadManager.STATUS_PENDING || status==DownloadManager.STATUS_PAUSED || (status==DownloadManager.STATUS_RUNNING && total<=0)
                            row.bar.progress=if(total>0) ((bytes*100L/total).toInt()).coerceIn(0,100) else 0
                            row.play.isEnabled=status==DownloadManager.STATUS_SUCCESSFUL
                            row.cancel.visibility=View.VISIBLE
                            row.cancel.text=if(status==DownloadManager.STATUS_PENDING || status==DownloadManager.STATUS_RUNNING || status==DownloadManager.STATUS_PAUSED) "Cancel download" else "Remove download"
                            val now=android.os.SystemClock.elapsedRealtime()
                            val sample=speedSamples[row.id]
                            val speed=if(sample!=null && now>sample.atMs && bytes>=sample.bytes) {
                                ((bytes-sample.bytes)*1000L/(now-sample.atMs)).coerceAtLeast(0L)
                            } else 0L
                            speedSamples[row.id]=SpeedSample(bytes,now)
                            val category = getSharedPreferences("gfplays_downloads", MODE_PRIVATE).getString("category_${row.id}", "Other videos") ?: "Other videos"
                            row.state.text="$category • " + when(status) {
                                DownloadManager.STATUS_PENDING -> "Waiting to start"
                                DownloadManager.STATUS_RUNNING -> "Downloading • " + percent(bytes,total) + " • " + formatBytes(bytes) + " / " + formatBytes(total) + " • " + formatBytes(speed) + "/s"
                                DownloadManager.STATUS_PAUSED -> "Paused • " + downloadFailure(reason)
                                DownloadManager.STATUS_SUCCESSFUL -> "Downloaded • 100% • " + formatBytes(bytes) + " • Saved in Movies/GFPlays"
                                DownloadManager.STATUS_FAILED -> "Download failed • " + downloadFailure(reason)
                                else -> "Preparing download…"
                            }
                        }
                    }
                } catch(t: Throwable) { android.util.Log.e("GFPlaysDownloads","Progress refresh failed",t) }
                downloadUiHandler.postDelayed(this,1000L)
            }
        }
        downloadUiRunnable=refresh
        downloadUiHandler.post(refresh)
    }

    private fun formatBytes(value: Long): String {
        if(value<0) return "Size unknown"
        if(value<1024) return "$value B"
        val kb=value/1024.0
        if(kb<1024) return String.format(Locale.ROOT,"%.1f KB",kb)
        val mb=kb/1024.0
        if(mb<1024) return String.format(Locale.ROOT,"%.1f MB",mb)
        return String.format(Locale.ROOT,"%.2f GB",mb/1024.0)
    }

    private fun enqueueDownload(
        url: String,
        userAgent: String?,
        disposition: String?,
        mimeType: String?,
        referer: String? = null,
        pageTitle: String? = null
    ) {
        val parsed = Uri.parse(url)
        if (parsed.scheme != "https" && parsed.scheme != "http") {
            Toast.makeText(this, "This link cannot be downloaded directly", Toast.LENGTH_LONG).show()
            return
        }

        // Do not preflight the media URL: some hosts reject probe requests,
        // consume one-time links, or require the exact WebView Referer.
        try {
            // URL paths often end in opaque tokens or ".bin" even when the server
            // supplies the real media filename in Content-Disposition. Prefer the
            // server-provided filename; only trust the URL path when it has a known
            // video extension.
            val guessed = android.webkit.URLUtil.guessFileName(url, disposition, mimeType)
            val pathName = parsed.lastPathSegment.orEmpty()
            val knownVideoExtensions = setOf("mp4", "mkv", "webm", "mov", "avi")
            fun videoNamedCandidate(value: String?): String? {
                if (value.isNullOrBlank()) return null
                val cleaned = value.trim().trim('"', '\'')
                val candidate = cleaned.substringAfterLast('/')
                return candidate.takeIf {
                    it.substringAfterLast('.', "").lowercase(Locale.ROOT) in knownVideoExtensions
                }
            }
            // Some hosts use an opaque URL ending in .bin while exposing the real
            // media filename in Content-Disposition or a query parameter.
            val dispositionName = Regex("""(?i)filename\*?\s*=\s*(?:UTF-8''|")?([^";]+)""")
                .find(disposition.orEmpty())?.groupValues?.getOrNull(1)
                ?.let { Uri.decode(it) }
            val queryName = listOf("filename", "file", "name", "download", "title")
                .firstNotNullOfOrNull { key -> parsed.getQueryParameter(key)?.let(::videoNamedCandidate) }
            val preferredName = videoNamedCandidate(dispositionName)
                ?: queryName
                ?: videoNamedCandidate(pathName)
                ?: guessed
            var filename = safeFileName(preferredName)
            var resolvedMime = mimeType?.substringBefore(';')?.trim()?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                ?: URLConnection.guessContentTypeFromName(filename) ?: "application/octet-stream"
            val ext = filename.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (resolvedMime == "application/octet-stream") resolvedMime = when(ext) {
                "mp4" -> "video/mp4"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "mov" -> "video/quicktime"; "avi" -> "video/x-msvideo"; else -> resolvedMime
            }
            val videoExtension = when(resolvedMime.lowercase(Locale.ROOT)) {
                "video/mp4" -> ".mp4"; "video/x-matroska" -> ".mkv"; "video/webm" -> ".webm"; "video/quicktime" -> ".mov"; "video/x-msvideo" -> ".avi"; else -> null
            }
            if (videoExtension != null && ext !in setOf("mp4","mkv","webm","mov","avi")) filename = filename.substringBeforeLast('.', filename) + videoExtension

            val rawLabel = pageTitle?.takeIf { it.isNotBlank() && !it.equals("ghostflix", true) } ?: parsed.getQueryParameter("title") ?: filename.substringBeforeLast(".", filename)
            val seriesCategory = safeFileName(rawLabel.replace(Regex("(?i)\\s*[-|:]?\\s*(S\\d{1,2}E\\d{1,2}|Season\\s*\\d+|Episode\\s*\\d+).*"), "").trim().ifBlank { "Other videos" })
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(filename)
                .setDescription("GFPlays • Save to device")
                .setMimeType(resolvedMime)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_MOVIES, "GFPlays/$seriesCategory/$filename")
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)

            if (!userAgent.isNullOrBlank()) request.addRequestHeader("User-Agent", userAgent)
            if (!referer.isNullOrBlank()) request.addRequestHeader("Referer", referer)
            CookieManager.getInstance().flush()
            CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let {
                request.addRequestHeader("Cookie", it)
            }

            val id = (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            val prefs = getSharedPreferences("gfplays_downloads", MODE_PRIVATE)
            val ids = prefs.getStringSet("ids", emptySet())?.toMutableSet() ?: mutableSetOf()
            ids.add(id.toString())
            prefs.edit().putStringSet("ids", ids).putString("category_$id", seriesCategory).apply()
            Toast.makeText(this, "Download queued: Movies/GFPlays/$seriesCategory/$filename", Toast.LENGTH_LONG).show()
        } catch (t: Throwable) {
            android.util.Log.e("GFPlaysDownloader", "Could not queue download for $url", t)
            Toast.makeText(
                this,
                "Download failed: " + t.javaClass.simpleName + ": " + (t.message ?: "no details"),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun detectVideoMime(sample: ByteArray, serverMime: String?, filename: String): String? {
        val mime = serverMime?.lowercase(Locale.ROOT)
        if (mime != null && mime.startsWith("video/")) return mime
        if (sample.size >= 8 && sample[4] == 'f'.code.toByte() && sample[5] == 't'.code.toByte() && sample[6] == 'y'.code.toByte() && sample[7] == 'p'.code.toByte()) {
            return if (mime == "video/quicktime" || filename.endsWith(".mov", true)) "video/quicktime" else "video/mp4"
        }
        if (sample.size >= 4 && sample[0] == 0x1A.toByte() && sample[1] == 0x45.toByte() && sample[2] == 0xDF.toByte() && sample[3] == 0xA3.toByte()) {
            return if (mime == "video/webm" || filename.endsWith(".webm", true)) "video/webm" else "video/x-matroska"
        }
        if (sample.size >= 12 && sample.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "AVI ") return "video/x-msvideo"
        return null
    }

    private fun correctVideoExtension(name: String, mime: String?): String {
        val extension = when (mime) {
            "video/x-matroska" -> ".mkv"
            "video/mp4" -> ".mp4"
            "video/webm" -> ".webm"
            "video/quicktime" -> ".mov"
            "video/x-msvideo" -> ".avi"
            else -> null
        } ?: return name
        val existing = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (existing in setOf("mkv", "mp4", "webm", "mov", "avi")) return name
        return if (existing.isNotBlank()) name.substringBeforeLast('.') + extension else name + extension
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
        downloadUiRunnable?.let { downloadUiHandler.removeCallbacks(it) }
        if (::webView.isInitialized) { (webView.parent as? android.view.ViewGroup)?.removeView(webView); webView.destroy() }
        super.onDestroy()
    }
}
