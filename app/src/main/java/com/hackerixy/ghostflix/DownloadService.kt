package com.hackerixy.ghostflix

import android.app.*
import android.content.*
import android.net.Uri
import android.content.ContentValues
import android.provider.MediaStore
import android.os.*
import android.webkit.CookieManager
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.Locale

class DownloadService : Service() {
    companion object {
        const val ACTION_START = "gf.download.START"
        const val ACTION_PAUSE = "gf.download.PAUSE"
        const val ACTION_RESUME = "gf.download.RESUME"
        const val ACTION_REMOVE = "gf.download.REMOVE"
        const val EXTRA_ID = "download_id"
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_CATEGORY = "category"
        const val EXTRA_AGENT = "agent"
        const val EXTRA_REFERER = "referer"
        const val EXTRA_MIME = "mime"
        const val EXTRA_SUBTITLES = "subtitle_urls"
        private const val CHANNEL = "gf_downloads"
        private const val NOTIFICATION = 7301
        fun send(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent.setClass(context, DownloadService::class.java))
            else context.startService(intent.setClass(context, DownloadService::class.java))
        }
    }

    private val executor = Executors.newCachedThreadPool()
    private val jobs = ConcurrentHashMap<String, Future<*>>()
    private val paused = ConcurrentHashMap<String, Boolean>()
    private val connections = ConcurrentHashMap<String, HttpURLConnection>()
    private val prefs by lazy { getSharedPreferences("gfplays_resumable", MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "GFPlays downloads", NotificationManager.IMPORTANCE_LOW))
        startForeground(NOTIFICATION, notification("Preparing downloads"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            val ids = prefs.getStringSet("ids", emptySet()) ?: emptySet()
            ids.filter { prefs.getString("status_$it", "") in setOf("Queued", "Downloading", "Connecting", "Resuming") }.forEach { id ->
                paused[id] = false
                launch(id)
            }
            updateNotification()
            return START_STICKY
        }
        val id = intent.getStringExtra(EXTRA_ID) ?: return START_STICKY
        when (intent.action) {
            ACTION_START -> {
                prefs.edit()
                    .putString("url_$id", intent.getStringExtra(EXTRA_URL))
                    .putString("title_$id", intent.getStringExtra(EXTRA_TITLE))
                    .putString("category_$id", intent.getStringExtra(EXTRA_CATEGORY))
                    .putString("agent_$id", intent.getStringExtra(EXTRA_AGENT))
                    .putString("referer_$id", intent.getStringExtra(EXTRA_REFERER))
                    .putString("mime_$id", intent.getStringExtra(EXTRA_MIME))
                    .putString("subtitles_$id", intent.getStringExtra(EXTRA_SUBTITLES) ?: "[]")
                    .putStringSet("ids", (prefs.getStringSet("ids", emptySet()) ?: emptySet()) + id)
                    .apply()
                paused[id] = false
                setStatus(id, "Connecting")
                launch(id)
            }
            ACTION_RESUME -> { paused[id] = false; setStatus(id, "Resuming"); launch(id) }
            ACTION_PAUSE -> { paused[id] = true; connections[id]?.disconnect(); setStatus(id, "Paused") }
            ACTION_REMOVE -> {
                paused[id] = true; connections[id]?.disconnect(); jobs.remove(id)?.cancel(true)
                fileFor(id).delete()
                val subtitleUris = runCatching { org.json.JSONArray(prefs.getString("subtitle_media_uris_$id", "[]") ?: "[]") }.getOrNull()
                if (subtitleUris != null) {
                    for (index in 0 until subtitleUris.length()) {
                        val subtitleUri = subtitleUris.optString(index)
                        if (subtitleUri.startsWith("content://")) runCatching { contentResolver.delete(Uri.parse(subtitleUri), null, null) }
                    }
                }
                val savedPath = prefs.getString("path_$id", null)
                if (!savedPath.isNullOrBlank()) {
                    if (savedPath.startsWith("content://")) runCatching { contentResolver.delete(Uri.parse(savedPath), null, null) }
                    else runCatching { File(savedPath).delete() }
                }
                val ids = (prefs.getStringSet("ids", emptySet()) ?: emptySet()).toMutableSet().apply { remove(id) }
                prefs.edit().putStringSet("ids", ids).remove("url_$id").remove("title_$id").remove("category_$id").remove("agent_$id").remove("referer_$id").remove("mime_$id").remove("subtitles_$id").remove("status_$id").remove("bytes_$id").remove("total_$id").remove("speed_$id").remove("path_$id").remove("subtitle_media_uris_$id").apply()
            }
        }
        updateNotification()
        return START_STICKY
    }

    private fun launch(id: String) {
        if (jobs[id]?.isDone == false) return
        jobs[id] = executor.submit { download(id) }
    }

    private fun fileFor(id: String): File {
        val category = safe(prefs.getString("category_$id", "Other videos") ?: "Other videos")
        val dir = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "GFPlays/$category")
        dir.mkdirs()
        val title = safe(prefs.getString("title_$id", "video.mp4") ?: "video.mp4")
        return File(dir, title + ".part")
    }

    private fun download(id: String) {
        val part = fileFor(id)
        val finalFile = File(part.parentFile, part.name.removeSuffix(".part"))
        try {
            val url = prefs.getString("url_$id", null) ?: throw Exception("Missing download URL")
            val offset = if (part.exists()) part.length() else 0L
            setStatus(id, if (offset > 0) "Resuming" else "Connecting")
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000; readTimeout = 30000; instanceFollowRedirects = true
                setRequestProperty("Accept-Encoding", "identity")
                prefs.getString("agent_$id", null)?.let { setRequestProperty("User-Agent", it) }
                prefs.getString("referer_$id", null)?.let { setRequestProperty("Referer", it) }
                CookieManager.getInstance().getCookie(url)?.let { setRequestProperty("Cookie", it) }
                if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
            }
            connections[id] = conn
            conn.connect()
            val code = conn.responseCode
            if (offset > 0 && code != HttpURLConnection.HTTP_PARTIAL) {
                conn.disconnect(); part.delete()
                download(id); return
            }
            if (code !in 200..299) throw Exception("HTTP $code")
            val total = if (code == HttpURLConnection.HTTP_PARTIAL) {
                val range = conn.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                range ?: (conn.contentLengthLong.takeIf { it >= 0 }?.plus(offset) ?: -1L)
            } else conn.contentLengthLong
            prefs.edit().putLong("total_$id", total).apply()
            setStatus(id, "Downloading")
            val input = conn.inputStream
            RandomAccessFile(part, "rw").use { out ->
                out.seek(if (code == HttpURLConnection.HTTP_PARTIAL) offset else 0L)
                val buffer = ByteArray(256 * 1024)
                var lastBytes = part.length()
                var lastTime = SystemClock.elapsedRealtime()
                var speed = 0L
                while (true) {
                    if (paused[id] == true || Thread.currentThread().isInterrupted) break
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastTime >= 1000) {
                        val current = out.filePointer
                        speed = ((current - lastBytes) * 1000L / (now - lastTime)).coerceAtLeast(0)
                        lastBytes = current; lastTime = now
                        prefs.edit().putLong("bytes_$id", current).putLong("speed_$id", speed).apply()
                        updateNotification()
                    }
                }
            }
            input.close()
            conn.disconnect()
            connections.remove(id)
            if (paused[id] == true) { setStatus(id, "Paused"); return }
            if (total > 0 && part.length() != total) throw Exception("Incomplete file: ${part.length()} / $total bytes")
            if (finalFile.exists()) finalFile.delete()
            if (!part.renameTo(finalFile)) throw Exception("Could not finalize downloaded file")
            val videoBytes = finalFile.length()
            setStatus(id, "Downloading")
            val sidecars = downloadSubtitleFiles(id, finalFile.parentFile)
            val category = prefs.getString("category_$id", "Other videos") ?: "Other videos"
            val savedLocation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val videoUri = publishToMovies(finalFile, category, videoMime(finalFile.name))
                    ?: throw Exception("Could not save video to Movies/GFPlays")
                val publishedSubtitleUris = org.json.JSONArray()
                sidecars.forEach { subtitle ->
                    runCatching { publishToMovies(subtitle, category, subtitleMime(subtitle.extension)) }
                        .getOrNull()?.let { publishedSubtitleUris.put(it.toString()) }
                }
                prefs.edit().putString("subtitle_media_uris_$id", publishedSubtitleUris.toString()).apply()
                finalFile.delete()
                sidecars.forEach { it.delete() }
                videoUri.toString()
            } else {
                finalFile.absolutePath
            }
            prefs.edit().putLong("bytes_$id", videoBytes).putLong("speed_$id", 0).putString("path_$id", savedLocation).apply()
            setStatus(id, "Downloaded")
        } catch (t: Throwable) {
            connections.remove(id)?.disconnect()
            if (paused[id] == true) setStatus(id, "Paused")
            else { prefs.edit().putString("error_$id", t.message ?: t.javaClass.simpleName).apply(); setStatus(id, "Failed") }
        } finally {
            connections.remove(id)?.disconnect()
            jobs.remove(id)
            updateNotification()
        }
    }

    // Download the video first, then fetch separate subtitle sidecars into the same folder.
    private fun downloadSubtitleFiles(id: String, directory: File): List<File> {
        val saved = mutableListOf<File>()
        val urls = try {
            val array = org.json.JSONArray(prefs.getString("subtitles_$id", "[]") ?: "[]")
            (0 until array.length()).map { array.optString(it) }.distinct()
        } catch (_: Exception) { emptyList() }
        urls.forEachIndexed { index, subtitleUrl ->
            if (paused[id] == true || Thread.currentThread().isInterrupted) return saved
            var connection: HttpURLConnection? = null
            try {
                val uri = Uri.parse(subtitleUrl)
                if (uri.scheme != "http" && uri.scheme != "https") return@forEachIndexed
                connection = (URL(subtitleUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("Accept-Encoding", "identity")
                    prefs.getString("agent_$id", null)?.let { setRequestProperty("User-Agent", it) }
                    prefs.getString("referer_$id", null)?.let { setRequestProperty("Referer", it) }
                    CookieManager.getInstance().getCookie(subtitleUrl)?.let { setRequestProperty("Cookie", it) }
                }
                if (connection.responseCode !in 200..299) return@forEachIndexed
                val rawName = uri.lastPathSegment?.takeIf { it.contains('.') } ?: "subtitle-${index + 1}.vtt"
                val extension = rawName.substringAfterLast('.', "vtt").lowercase(Locale.ROOT)
                    .takeIf { it in setOf("srt", "vtt", "ass", "ssa", "sub", "idx") } ?: "vtt"
                val baseName = safe(rawName.substringBeforeLast('.', "subtitle-${index + 1}"))
                val target = File(directory, "$baseName.$extension")
                val temp = File(directory, "$baseName.$extension.part")
                connection.inputStream.use { input ->
                    temp.outputStream().buffered().use { output -> input.copyTo(output, 64 * 1024) }
                }
                if (temp.length() > 0) {
                    if (target.exists()) target.delete()
                    if (temp.renameTo(target)) saved.add(target)
                } else temp.delete()
            } catch (_: Exception) {
                // A subtitle failure must not delete or mark the video download as failed.
            } finally {
                connection?.disconnect()
            }
        }
        return saved
    }

    // Publish completed media through MediaStore so Android 10+ exposes it in Movies/GFPlays.
    private fun publishToMovies(source: File, category: String, mime: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, source.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/GFPlays/${safe(category)}/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = if (mime.startsWith("video/")) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Files.getContentUri("external")
        }
        val uri = contentResolver.insert(collection, values) ?: return null
        try {
            contentResolver.openOutputStream(uri, "w")?.use { output ->
                source.inputStream().buffered().use { input -> input.copyTo(output, 256 * 1024) }
            } ?: throw Exception("Cannot open public media output")
            val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            contentResolver.update(uri, ready, null, null)
            return uri
        } catch (t: Throwable) {
            contentResolver.delete(uri, null, null)
            throw t
        }
    }

    private fun videoMime(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "avi" -> "video/x-msvideo"
        else -> "video/mp4"
    }

    private fun subtitleMime(extension: String): String = when (extension.lowercase(Locale.ROOT)) {
        "vtt" -> "text/vtt"
        "srt", "ass", "ssa" -> "text/plain"
        else -> "application/octet-stream"
    }

    private fun setStatus(id: String, value: String) { prefs.edit().putString("status_$id", value).apply() }
    private fun updateNotification() {
        val ids = prefs.getStringSet("ids", emptySet()) ?: emptySet()
        val active = ids.count { prefs.getString("status_$it", "") in setOf("Downloading", "Connecting", "Resuming") }
        val pausedCount = ids.count { prefs.getString("status_$it", "") == "Paused" }
        if (active == 0) {
            stopForeground(true)
            stopSelf()
        } else {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION, notification("$active active • $pausedCount paused"))
        }
    }
    private fun notification(text: String) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("GFPlays downloads")
        .setContentText(text).setOngoing(true).setOnlyAlertOnce(true).build()
    private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(100).ifBlank { "video" }
    override fun onBind(intent: Intent?) = null
    override fun onDestroy() { connections.values.forEach { it.disconnect() }; executor.shutdownNow(); super.onDestroy() }
}
