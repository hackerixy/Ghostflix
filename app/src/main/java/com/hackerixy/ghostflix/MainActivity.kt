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
                popup.setDownloadListener { link, agent, disposition, type, _ -> enqueueDownload(link, agent, disposition, type) }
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
                        if (which == 0) enqueueDownload(link, webView.settings.userAgentString, null, null)
                    }.show()
                true
            } else false
        }
        webView.setDownloadListener(DownloadListener { url, userAgent, disposition, mimeType, _ -> enqueueDownload(url, userAgent, disposition, mimeType) })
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
        popup.setDownloadListener { link, agent, disposition, type, _ -> enqueueDownload(link, agent, disposition, type) }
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
        val parsed = Uri.parse(url)
        if (parsed.scheme != "https" && parsed.scheme != "http") {
            Toast.makeText(this, "This link cannot be downloaded directly", Toast.LENGTH_LONG).show()
            return
        }
        // WebView properties must only be read on the UI thread.
        val pageUrl = if (::webView.isInitialized) webView.url else null
        Toast.makeText(this, "Checking video format…", Toast.LENGTH_SHORT).show()
        Thread {
            var connection: HttpURLConnection? = null
            try {
                val probe = URL(url).openConnection() as HttpURLConnection
                connection = probe
                probe.instanceFollowRedirects = true
                probe.requestMethod = "GET"
                probe.connectTimeout = 12000
                probe.readTimeout = 12000
                probe.setRequestProperty("Range", "bytes=0-31")
                if (!userAgent.isNullOrBlank()) probe.setRequestProperty("User-Agent", userAgent)
                if (!pageUrl.isNullOrBlank()) probe.setRequestProperty("Referer", pageUrl)
                CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let { probe.setRequestProperty("Cookie", it) }
                val response = probe.responseCode
                val sample = try { probe.inputStream.use { input -> val buffer = ByteArray(32); val count = input.read(buffer); if (count > 0) buffer.copyOf(count) else ByteArray(0) } } catch (_: Exception) { ByteArray(0) }
                val finalUrl = probe.url?.toString()?.takeIf { it.startsWith("http") } ?: url
                val headerDisposition = probe.getHeaderField("Content-Disposition") ?: disposition
                val headerMime = probe.contentType?.substringBefore(';')?.trim()?.takeIf { it.isNotBlank() } ?: mimeType
                if (response == 401 || response == 403) throw IllegalStateException("Server denied the download ($response); sign in or retry from the page")
                val guessedName = android.webkit.URLUtil.guessFileName(finalUrl, headerDisposition, headerMime)
                val detectedMime = detectVideoMime(sample, headerMime, guessedName)
                val filename = correctVideoExtension(safeFileName(guessedName), detectedMime)
                val finalMime = detectedMime ?: headerMime ?: URLConnection.guessContentTypeFromName(filename) ?: "application/octet-stream"
                runOnUiThread {
                    try {
                        val request = DownloadManager.Request(Uri.parse(finalUrl))
                            .setTitle(filename)
                            .setDescription("GFPlays • Save to device")
                            .setMimeType(finalMime)
                            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                            .setDestinationInExternalPublicDir(Environment.DIRECTORY_MOVIES, "GFPlays/$filename")
                            .setAllowedOverMetered(true).setAllowedOverRoaming(true)
                        if (!userAgent.isNullOrBlank()) request.addRequestHeader("User-Agent", userAgent)
                        if (!pageUrl.isNullOrBlank()) request.addRequestHeader("Referer", pageUrl)
                        CookieManager.getInstance().flush()
                        CookieManager.getInstance().getCookie(finalUrl)?.takeIf { it.isNotBlank() }?.let { request.addRequestHeader("Cookie", it) }
                        val id = (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                        val prefs = getSharedPreferences("gfplays_downloads", MODE_PRIVATE)
                        val ids = prefs.getStringSet("ids", emptySet())?.toMutableSet() ?: mutableSetOf()
                        ids.add(id.toString())
                        prefs.edit().putStringSet("ids", ids).apply()
                        Toast.makeText(this, "Saving to Movies/GFPlays: $filename", Toast.LENGTH_LONG).show()
                    } catch (e: Exception) {
                        Toast.makeText(this, "Download failed: " + (e.message ?: "unknown error"), Toast.LENGTH_LONG).show()
                    }
                }
            } catch (t: Throwable) {
                val detail = t.javaClass.simpleName + ": " + (t.message ?: "no details")
                android.util.Log.e("GFPlaysDownloader", "Download check failed for $url", t)
                runOnUiThread {
                    Toast.makeText(this, "Download check failed: " + detail, Toast.LENGTH_LONG).show()
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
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
        if (::webView.isInitialized) { (webView.parent as? android.view.ViewGroup)?.removeView(webView); webView.destroy() }
        super.onDestroy()
    }
}
