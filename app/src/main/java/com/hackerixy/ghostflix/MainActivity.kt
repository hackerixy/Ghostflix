package com.hackerixy.ghostflix

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.provider.DocumentsContract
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
import android.webkit.JavascriptInterface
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
    // Media requests observed by WebView; many custom players do not expose a DOM <video> URL.
    private val observedVideoRequests = java.util.concurrent.ConcurrentHashMap<String, Long>()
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


    private inner class OnlineVideoDownloadBridge {
        @JavascriptInterface
        fun downloadLatestObservedVideo() {
            runOnUiThread {
                val candidate = observedVideoRequests.entries
                    .filter { (url, _) ->
                        val path = Uri.parse(url).encodedPath.orEmpty().lowercase(Locale.ROOT)
                        !path.endsWith(".m3u8") && !path.endsWith(".mpd")
                    }
                    .maxByOrNull { it.value }?.key
                if (candidate.isNullOrBlank()) {
                    Toast.makeText(this@MainActivity, "No direct video request captured yet. Start playback, wait a few seconds, then try again.", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                enqueueDownload(candidate, webView.settings.userAgentString, null, null, webView.url, webView.title)
            }
        }

        @JavascriptInterface
        fun downloadCurrentVideo(url: String?, title: String?, mime: String?, subtitlesJson: String?) {
            runOnUiThread {
                val candidate = url?.trim().orEmpty()
                if (!candidate.startsWith("https://") && !candidate.startsWith("http://")) {
                    Toast.makeText(this@MainActivity, "This player does not expose a direct video URL", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                val lower = candidate.substringBefore('?').lowercase(Locale.ROOT)
                if (lower.endsWith(".m3u8") || lower.endsWith(".mpd")) {
                    Toast.makeText(this@MainActivity, "This is a segmented stream. Direct file download is not available for this source.", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                val subtitleUrls = try {
                    val array = org.json.JSONArray(subtitlesJson ?: "[]")
                    (0 until array.length()).map { array.optString(it) }
                        .filter { it.startsWith("https://") || it.startsWith("http://") }.distinct()
                } catch (_: Exception) { emptyList() }
                enqueueDownload(candidate, webView.settings.userAgentString, null,
                    mime?.takeIf { it.isNotBlank() }, webView.url,
                    title?.takeIf { it.isNotBlank() } ?: webView.title, subtitleUrls)
            }
        }
    }

    private fun installLongPressVideoDownload(view: WebView?) {
        val target = view ?: return
        val script = "(function(){if(window.__gfLongPressDownloadInstalled)return;window.__gfLongPressDownloadInstalled=true;" +
          "var timer=null,fired=false,startX=0,startY=0;" +
          "function bind(v){if(v.__gfLongPressBound)return;v.__gfLongPressBound=true;" +
          "v.addEventListener('contextmenu',function(e){if(fired){e.preventDefault();e.stopPropagation();fired=false;}},true);" +
          "v.addEventListener('touchstart',function(e){if(!e.touches||!e.touches.length)return;var t=e.touches[0];startX=t.clientX;startY=t.clientY;fired=false;clearTimeout(timer);" +
          "timer=setTimeout(function(){var src=v.currentSrc||v.src||'';if(!src)return;fired=true;try{var tracks=[];try{var d=v.ownerDocument;d.querySelectorAll('track[src]').forEach(function(t){var u=new URL(t.getAttribute('src'),d.location.href).href;var lang=(t.srclang||'').toLowerCase(),label=(t.label||'').toLowerCase();if(/^https?:/i.test(u))tracks.push({url:u,en:/^(en|eng)([-_]|$)/.test(lang)||/english|\\ben\\b/.test(label)||/english/i.test(u),sel:t.default||(t.track&&t.track.mode==='showing')});});var english=tracks.filter(function(x){return x.en});if(english.length)tracks=english;else{var selected=tracks.filter(function(x){return x.sel});if(selected.length)tracks=selected;}}catch(_){}window.GFPlaysDownload.downloadCurrentVideo(src,document.title,'',JSON.stringify(tracks.map(function(x){return x.url;})));}catch(_){}},700);},{passive:true});" +
          "['touchend','touchcancel'].forEach(function(n){v.addEventListener(n,function(){clearTimeout(timer);},{passive:true});});" +
          "v.addEventListener('touchmove',function(e){if(!e.touches||!e.touches.length)return;var t=e.touches[0];if(Math.abs(t.clientX-startX)>12||Math.abs(t.clientY-startY)>12)clearTimeout(timer);},{passive:true});" +
          "v.addEventListener('mousedown',function(e){if(e.button!==0)return;fired=false;clearTimeout(timer);timer=setTimeout(function(){var src=v.currentSrc||v.src||'';if(!src)return;fired=true;try{var tracks=[];try{var d=v.ownerDocument;d.querySelectorAll('track[src]').forEach(function(t){var u=new URL(t.getAttribute('src'),d.location.href).href;var lang=(t.srclang||'').toLowerCase(),label=(t.label||'').toLowerCase();if(/^https?:/i.test(u))tracks.push({url:u,en:/^(en|eng)([-_]|$)/.test(lang)||/english|\\ben\\b/.test(label)||/english/i.test(u),sel:t.default||(t.track&&t.track.mode==='showing')});});var english=tracks.filter(function(x){return x.en});if(english.length)tracks=english;else{var selected=tracks.filter(function(x){return x.sel});if(selected.length)tracks=selected;}}catch(_){}window.GFPlaysDownload.downloadCurrentVideo(src,document.title,'',JSON.stringify(tracks.map(function(x){return x.url;})));}catch(_){}},700);});" +
          "['mouseup','mouseleave'].forEach(function(n){v.addEventListener(n,function(){clearTimeout(timer);});});}" +
          "function scan(){document.querySelectorAll('video').forEach(bind);document.querySelectorAll('iframe').forEach(function(f){try{if(f.contentDocument)f.contentDocument.querySelectorAll('video').forEach(bind);}catch(_){}});}" +
          "scan();new MutationObserver(scan).observe(document.documentElement,{childList:true,subtree:true});})();";
        target.evaluateJavascript(script, null)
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
        webView.addJavascriptInterface(OnlineVideoDownloadBridge(), "GFPlaysDownload")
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
                installLongPressVideoDownload(view)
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

                // Record direct media fetches made by HTML5 and custom JavaScript players.
                // Do not treat HLS/DASH manifests or subtitle files as downloadable video files.
                val lowerUrl = uri.toString().lowercase(Locale.ROOT)
                val accept = request.requestHeaders.entries
                    .firstOrNull { it.key.equals("Accept", true) }?.value.orEmpty().lowercase(Locale.ROOT)
                val directVideoExtension = listOf(".mp4", ".mkv", ".webm", ".mov", ".avi")
                    .any { ext -> path.endsWith(ext) }
                val videoRequest = directVideoExtension || accept.contains("video/")
                val notManifestOrSubtitle = !path.endsWith(".m3u8") && !path.endsWith(".mpd") &&
                    !listOf(".vtt", ".srt", ".ass", ".ssa", ".ttml").any { path.endsWith(it) }
                if (videoRequest && notManifestOrSubtitle && (lowerUrl.startsWith("https://") || lowerUrl.startsWith("http://"))) {
                    observedVideoRequests[uri.toString()] = System.currentTimeMillis()
                    if (observedVideoRequests.size > 80) {
                        val oldest = observedVideoRequests.entries.minByOrNull { it.value }?.key
                        if (oldest != null) observedVideoRequests.remove(oldest)
                    }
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
        val playerDownloadButton = actionButton("⬇ Download video") {
            val script = """(function(){
                function send(doc){
                    var videos=Array.from(doc.querySelectorAll('video'));
                    var v=videos.find(function(x){return !!(x.currentSrc||x.src)}) || videos[0];
                    if(!v) return false;
                    var src=v.currentSrc||v.src||'';
                    if(!/^https?:/i.test(src)) return false;
                    var tracks=[];
                    try {
                        doc.querySelectorAll('track[src]').forEach(function(t){
                            var u=new URL(t.getAttribute('src'),doc.location.href).href;
                            var lang=(t.srclang||'').toLowerCase(), label=(t.label||'').toLowerCase();
                            if(/^https?:/i.test(u)) tracks.push({url:u,en:/^(en|eng)([-_]|$)/.test(lang)||/english/i.test(label+' '+u),sel:t.default||(t.track&&t.track.mode==='showing')});
                        });
                    } catch(_){}
                    var english=tracks.filter(function(x){return x.en;});
                    if(english.length) tracks=english;
                    else {var selected=tracks.filter(function(x){return x.sel;});if(selected.length)tracks=selected;}
                    window.GFPlaysDownload.downloadCurrentVideo(src,doc.title||document.title,v.currentSrc?'':(v.type||''),JSON.stringify(tracks.map(function(x){return x.url;})));
                    return true;
                }
                if(send(document)) return 'sent';
                var frames=Array.from(document.querySelectorAll('iframe'));
                for(var i=0;i<frames.length;i++){try{if(frames[i].contentDocument&&send(frames[i].contentDocument))return 'sent';}catch(_){}}
                // Fallback to native network-request capture for custom players that hide their source.
                if(window.GFPlaysDownload) { window.GFPlaysDownload.downloadLatestObservedVideo(); return 'observed'; }
                return 'missing';
            })();"""
            webView.evaluateJavascript(script) { result ->
                if (result == "\"missing\"") Toast.makeText(this, "No accessible video source found on this page. Try opening the video first.", Toast.LENGTH_LONG).show()
            }
        }.apply { textSize = 13f; elevation = dp(8).toFloat() }
        val downloadButtonParams = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(dp(12), dp(12), dp(16), dp(22))
        }
        body.addView(playerDownloadButton, downloadButtonParams)
        progress.progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(167, 83, 255))
        body.addView(progress, FrameLayout.LayoutParams(-1, dp(3), Gravity.TOP))
        page.addView(bar); page.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        content.removeAllViews(); content.addView(page)
    }

    private fun openDownloadFolder() {
        val folder = java.io.File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "GFPlays")
        if (!folder.exists()) folder.mkdirs()
        val authority = "com.android.externalstorage.documents"
        val documentId = "primary:Movies/GFPlays"
        try {
            // Ask the installed file manager to open this exact directory directly.
            val folderUri = DocumentsContract.buildDocumentUri(authority, documentId)
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(folderUri, "vnd.android.document/directory")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (viewIntent.resolveActivity(packageManager) != null) {
                startActivity(viewIntent)
            } else {
                // Compatibility fallback for file managers that only support the folder picker.
                val treeUri = DocumentsContract.buildTreeDocumentUri(authority, documentId)
                startActivity(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    putExtra(DocumentsContract.EXTRA_INITIAL_URI, treeUri)
                })
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Open Internal storage > Movies > GFPlays in your file manager.", Toast.LENGTH_LONG).show()
        }
    }

    private fun showDownloads() {
        downloadUiRunnable?.let { downloadUiHandler.removeCallbacks(it) }
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(8, 9, 18)); tag = "downloads" }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14)); setBackgroundColor(Color.rgb(17, 19, 34)) }
        bar.addView(TextView(this).apply { text = "Offline Library"; textSize = 24f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(actionButton("Open Folder") { openDownloadFolder() })
        bar.addView(actionButton("Refresh") { showDownloads() })
        bar.addView(actionButton("Back") { showBrowser() })
        page.addView(bar)
        page.addView(TextView(this).apply { text = "Saved videos • background downloads • pause and resume"; textSize = 13f; setTextColor(Color.rgb(160, 168, 193)); setPadding(dp(16), dp(10), dp(16), dp(4)) })
        val scroll = ScrollView(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(24)) }
        scroll.addView(list); page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        content.removeAllViews(); content.addView(page)
        val prefs = getSharedPreferences("gfplays_resumable", MODE_PRIVATE)
        val ids = prefs.getStringSet("ids", emptySet())?.toList().orEmpty().sortedBy { prefs.getString("category_$it", "Other videos") }
        if (ids.isEmpty()) list.addView(TextView(this).apply { text = "No saved videos yet. Start a download from a video link."; textSize = 15f; setTextColor(Color.rgb(170,178,200)); setPadding(dp(8),dp(24),dp(8),dp(24)) })
        var lastCategory = ""
        ids.sortedBy { prefs.getString("category_$it", "Other videos") }.forEach { id ->
            val category = prefs.getString("category_$id", "Other videos") ?: "Other videos"
            if (category != lastCategory) {
                list.addView(TextView(this).apply { text = category; textSize = 18f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; setPadding(dp(4),dp(16),dp(4),dp(8)) })
                lastCategory = category
            }
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14),dp(14),dp(14),dp(14)); background = android.graphics.drawable.GradientDrawable().apply { setColor(Color.rgb(30,32,52)); cornerRadius = dp(16).toFloat() } }
            val title = TextView(this).apply { text = prefs.getString("title_$id", "Saved video"); textSize = 16f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD }
            val state = TextView(this).apply { textSize = 13f; setTextColor(Color.rgb(165,173,197)); setPadding(0,dp(6),0,dp(5)) }
            val pb = ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply { max=100; progressTintList=android.content.res.ColorStateList.valueOf(Color.rgb(167,83,255)) }
            val actions = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
            val play = actionButton("Play offline") {
                val path = prefs.getString("path_$id", null)
                if (path.isNullOrBlank()) {
                    Toast.makeText(this@MainActivity,"Video is not ready yet",Toast.LENGTH_SHORT).show()
                } else if (path.startsWith("content://")) {
                    startActivity(Intent(this@MainActivity,PlayerActivity::class.java).setData(Uri.parse(path)).putExtra("title",title.text.toString()).putExtra("video_id",id))
                } else {
                    val file = java.io.File(path)
                    if (file.exists()) startActivity(Intent(this@MainActivity,PlayerActivity::class.java).setData(Uri.fromFile(file)).putExtra("title",title.text.toString()).putExtra("video_id",id))
                    else Toast.makeText(this@MainActivity,"Downloaded file could not be found",Toast.LENGTH_SHORT).show()
                }
            }
            val status = prefs.getString("status_$id","Queued") ?: "Queued"
            val toggle = actionButton(if(status=="Paused" || status=="Failed") "Resume" else "Pause") {
                val current = prefs.getString("status_$id","")
                val action = if(current=="Paused" || current=="Failed") DownloadService.ACTION_RESUME else DownloadService.ACTION_PAUSE
                DownloadService.send(this@MainActivity,Intent(this@MainActivity,DownloadService::class.java).setAction(action).putExtra(DownloadService.EXTRA_ID,id))
                showDownloads()
            }
            val remove = actionButton("Remove") {
                DownloadService.send(this@MainActivity,Intent(this@MainActivity,DownloadService::class.java).setAction(DownloadService.ACTION_REMOVE).putExtra(DownloadService.EXTRA_ID,id))
                showDownloads()
            }
            actions.addView(play,LinearLayout.LayoutParams(0,-2,1f)); actions.addView(toggle,LinearLayout.LayoutParams(0,-2,1f)); actions.addView(remove,LinearLayout.LayoutParams(0,-2,1f))
            card.addView(title); card.addView(state); card.addView(pb,LinearLayout.LayoutParams(-1,dp(6))); card.addView(actions)
            val lp=LinearLayout.LayoutParams(-1,-2); lp.bottomMargin=dp(10); list.addView(card,lp)
        }
        val refresh = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed || content.getChildAt(0)?.tag != "downloads") return
                ids.forEach { id ->
                    val bytes=prefs.getLong("bytes_$id",0L); val total=prefs.getLong("total_$id",-1L)
                    val status=prefs.getString("status_$id","Queued") ?: "Queued"
                    val error=prefs.getString("error_$id","") ?: ""
                    val speed=prefs.getLong("speed_$id",0L)
                    val cardIndex = ids.indexOf(id)
                    // Views are located by their stable card order, without querying DownloadManager.
                    val card = findCardForId(list, cardIndex)
                    if (card != null) {
                        val titleView=card.getChildAt(0) as TextView
                        val stateView=card.getChildAt(1) as TextView
                        val progressView=card.getChildAt(2) as ProgressBar
                        val actionsView=card.getChildAt(3) as LinearLayout
                        val playButton=actionsView.getChildAt(0) as Button
                        val toggleButton=actionsView.getChildAt(1) as Button
                        playButton.isEnabled=status=="Downloaded"
                        toggleButton.text=if(status=="Paused" || status=="Failed") "Resume" else "Pause"
                        progressView.isIndeterminate=total<=0 && status in setOf("Queued","Connecting","Downloading","Resuming")
                        progressView.progress=if(total>0) ((bytes*100L/total).toInt()).coerceIn(0,100) else 0
                        stateView.text=when(status) {
                            "Downloaded" -> "Downloaded • 100% • ${formatBytes(bytes)} • Movies/GFPlays"
                            "Paused" -> "Paused • ${percent(bytes,total)} • ${formatBytes(bytes)} / ${formatBytes(total)}"
                            "Failed" -> "Failed • $error • partial data retained"
                            else -> "$status • ${percent(bytes,total)} • ${formatBytes(bytes)} / ${formatBytes(total)} • ${formatBytes(speed)}/s"
                        }
                    }
                }
                downloadUiHandler.postDelayed(this,1000L)
            }
        }
        downloadUiRunnable=refresh
        downloadUiHandler.post(refresh)
    }

    private fun findCardForId(list: LinearLayout, target: Int): LinearLayout? {
        var index = -1
        for (i in 0 until list.childCount) {
            val child = list.getChildAt(i)
            if (child is LinearLayout && child.childCount == 4 && child.getChildAt(2) is ProgressBar) {
                index++
                if (index == target) return child
            }
        }
        return null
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
        pageTitle: String? = null,
        discoveredSubtitleUrls: List<String>? = null
    ) {
        val parsed = Uri.parse(url)
        if (parsed.scheme != "https" && parsed.scheme != "http") {
            Toast.makeText(this, "This link cannot be downloaded directly", Toast.LENGTH_LONG).show()
            return
        }
        try {
            val guessed = android.webkit.URLUtil.guessFileName(url, disposition, mimeType)
            val pathName = parsed.lastPathSegment.orEmpty()
            val extensions = setOf("mp4","mkv","webm","mov","avi")
            fun videoName(value: String?): String? {
                if (value.isNullOrBlank()) return null
                val name=value.trim().trim('"').substringAfterLast('/')
                return name.takeIf { it.substringAfterLast('.', "").lowercase(Locale.ROOT) in extensions }
            }
            val dispositionName = Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE).find(disposition.orEmpty())?.groupValues?.getOrNull(1)?.let { Uri.decode(it) }
            val queryName=listOf("filename","file","name","download","title").firstNotNullOfOrNull { parsed.getQueryParameter(it)?.let(::videoName) }
            var filename=safeFileName(videoName(dispositionName) ?: queryName ?: videoName(pathName) ?: guessed)
            val rawLabel=pageTitle?.takeIf { it.isNotBlank() && !it.equals("ghostflix",true) } ?: parsed.getQueryParameter("title") ?: filename.substringBeforeLast(".",filename)
            val category=safeFileName(rawLabel.replace(Regex("(?i)\\s*[-|:]?\\s*(S\\d{1,2}E\\d{1,2}|Season\\s*\\d+|Episode\\s*\\d+).*"),"").trim().ifBlank { "Other videos" })
            val id=java.util.UUID.randomUUID().toString()
            val startVideoFirst: (List<String>) -> Unit = { subtitleUrls ->
                DownloadService.send(this,Intent(this,DownloadService::class.java).setAction(DownloadService.ACTION_START)
                    .putExtra(DownloadService.EXTRA_ID,id).putExtra(DownloadService.EXTRA_URL,url)
                    .putExtra(DownloadService.EXTRA_TITLE,filename).putExtra(DownloadService.EXTRA_CATEGORY,category)
                    .putExtra(DownloadService.EXTRA_AGENT,userAgent ?: webView.settings.userAgentString)
                    .putExtra(DownloadService.EXTRA_REFERER,referer).putExtra(DownloadService.EXTRA_MIME,mimeType)
                    .putExtra(DownloadService.EXTRA_SUBTITLES,org.json.JSONArray(subtitleUrls).toString()))
                val note = if (subtitleUrls.isEmpty()) " • no separate subtitle links detected" else " • ${subtitleUrls.size} subtitle track(s) after video"
                Toast.makeText(this,"Video priority: $category / $filename$note",Toast.LENGTH_LONG).show()
            }
            // Prefer English tracks from the page/player used for online playback.
            // Same-origin embedded players are inspected as well; cross-origin frames are browser-isolated.
            val subtitleScript = """(function(){var docs=[document];document.querySelectorAll('iframe').forEach(function(f){try{if(f.contentDocument)docs.push(f.contentDocument)}catch(_){}});var found=[];var re=/\\.(srt|vtt|ass|ssa|sub|idx)(?:$|[?#])/i;docs.forEach(function(d){d.querySelectorAll('track[src]').forEach(function(t){try{var u=new URL(t.getAttribute('src'),d.location.href).href;var lang=(t.srclang||'').toLowerCase();var label=(t.label||'').toLowerCase();var english=/^(en|eng)([-_]|$)/.test(lang)||/english|\\ben\\b/.test(label)||/english|\\ben([._-]|%20)/i.test(u);if(/^https?:/i.test(u))found.push({url:u,english:english,selected:t.default||(t.track&&t.track.mode==='showing')})}catch(_){}});d.querySelectorAll('a[href]').forEach(function(a){try{var u=new URL(a.href,d.location.href).href;if(re.test(u)&&/^https?:/i.test(u)){var english=/english|\\ben([._-]|%20)/i.test(u+' '+(a.textContent||''));found.push({url:u,english:english,selected:false})}}catch(_){}})});var seen={};found=found.filter(function(x){if(seen[x.url])return false;seen[x.url]=true;return true});var en=found.filter(function(x){return x.english});if(en.length)found=en;else{var chosen=found.filter(function(x){return x.selected});if(chosen.length)found=chosen}return JSON.stringify(found.map(function(x){return x.url}))})()"""
            if (!discoveredSubtitleUrls.isNullOrEmpty()) {
                startVideoFirst(discoveredSubtitleUrls)
            } else {
                webView.evaluateJavascript(subtitleScript) { raw ->
                    val urls = try {
                        val decoded = org.json.JSONTokener(raw ?: "null").nextValue()
                        val array = if (decoded is String) org.json.JSONArray(decoded) else org.json.JSONArray()
                        (0 until array.length()).map { array.optString(it) }
                            .filter { it.startsWith("https://") || it.startsWith("http://") }.distinct()
                    } catch (_: Exception) { emptyList() }
                    startVideoFirst(urls)
                }
            }
        } catch(t:Throwable) {
            android.util.Log.e("GFPlaysDownloader","Could not start download",t)
            Toast.makeText(this,"Download failed: ${t.message ?: t.javaClass.simpleName}",Toast.LENGTH_LONG).show()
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
