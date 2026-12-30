package com.hackerixy.ghostflix

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import android.app.AlertDialog
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.io.File
import java.util.zip.ZipInputStream
import java.util.Locale

@UnstableApi
class PlayerActivity : ComponentActivity() {
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private var sourceUri: Uri? = null
    private var mediaTitle: String = "Now playing"
    private val subtitleExtensions = setOf("srt", "vtt", "ass", "ssa", "ttml")
    private val subtitlePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importSubtitle(uri)
    }
    private val multipleSubtitlePicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri -> runCatching { importSingleSubtitle(uri) } }
            showImportedSubtitleChoices()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sourceUri = intent.data
        mediaTitle = intent.getStringExtra("title") ?: "Now playing"
        if (sourceUri == null) { finish(); return }
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(12, 8, 12, 8) }
        header.addView(TextView(this).apply { text = mediaTitle; setTextColor(Color.WHITE); textSize = 15f; maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(controlButton("Close") { finish() })
        root.addView(header)
        playerView = PlayerView(this).apply { useController = true; setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING); setBackgroundColor(Color.BLACK) }
        root.addView(playerView, LinearLayout.LayoutParams(-1, 0, 1f))
        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(4, 8, 4, 14) }
        controls.addView(controlButton("Audio") { chooseAudio() })
        controls.addView(controlButton("Subtitles") { chooseSubtitles() })
        controls.addView(controlButton("Import subtitles") { showImportOptions() })
        controls.addView(controlButton("Speed") { chooseSpeed() })
        root.addView(controls)
        setContentView(root)
        createPlayer()
    }

    private fun createPlayer() {
        val uri = sourceUri ?: return
        player = ExoPlayer.Builder(this).build().also { exo ->
            playerView.player = exo
            exo.setMediaItem(MediaItem.fromUri(uri))
            exo.prepare()
            exo.playWhenReady = true
        }
    }

    private fun showImportOptions() {
        AlertDialog.Builder(this).setTitle("Import subtitles")
            .setItems(arrayOf("Import ZIP (all episode subtitles)", "Import subtitle file(s)")) { _, which ->
                if (which == 0) subtitlePicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                else multipleSubtitlePicker.launch(arrayOf("text/*", "application/x-subrip", "application/octet-stream"))
            }.setNegativeButton("Cancel", null).show()
    }

    private fun subtitleDirectory(): File {
        val videoName = sourceUri?.lastPathSegment?.substringAfterLast('/') ?: mediaTitle
        val key = (videoName.substringBeforeLast('.', videoName) + "_" + mediaTitle)
            .replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
        return File(filesDir, "imported_subtitles/$key").apply { mkdirs() }
    }

    private fun importSubtitle(uri: Uri) {
        val name = queryDisplayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "subtitle"
        if (name.substringAfterLast('.', "").lowercase(Locale.ROOT) == "zip" ||
            contentResolver.getType(uri)?.contains("zip", true) == true) {
            val extracted = extractSubtitleZip(uri)
            if (extracted == 0) Toast.makeText(this, "No supported subtitle files found in ZIP", Toast.LENGTH_LONG).show()
            else {
                Toast.makeText(this, "Imported $extracted subtitle file(s)", Toast.LENGTH_LONG).show()
                showImportedSubtitleChoices()
            }
        } else {
            runCatching { importSingleSubtitle(uri) }
                .onSuccess { showImportedSubtitleChoices() }
                .onFailure { Toast.makeText(this, "Could not import subtitle: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    private fun importSingleSubtitle(uri: Uri) {
        val name = queryDisplayName(uri) ?: "subtitle.srt"
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in subtitleExtensions) throw IllegalArgumentException("Choose SRT, VTT, ASS, SSA or TTML")
        val safeName = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(120)
        val target = File(subtitleDirectory(), safeName)
        contentResolver.openInputStream(uri)?.use { input -> target.outputStream().buffered().use { input.copyTo(it) } }
            ?: throw IllegalStateException("Cannot read selected file")
        if (target.length() == 0L) { target.delete(); throw IllegalStateException("Subtitle file is empty") }
    }

    private fun extractSubtitleZip(uri: Uri): Int {
        val dir = subtitleDirectory()
        var count = 0
        contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(raw.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory) {
                        val rawName = entry.name.substringAfterLast('/')
                        val ext = rawName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                        if (ext in subtitleExtensions && rawName.isNotBlank()) {
                            val safeName = rawName.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(120)
                            val target = File(dir, safeName)
                            target.outputStream().buffered().use { output -> zip.copyTo(output) }
                            if (target.length() > 0L) count++ else target.delete()
                        }
                    }
                    zip.closeEntry()
                }
            }
        } ?: throw IllegalStateException("Cannot read ZIP file")
        return count
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun showImportedSubtitleChoices() {
        val files = subtitleDirectory().listFiles()?.filter { it.isFile && it.extension.lowercase(Locale.ROOT) in subtitleExtensions }
            ?.sortedBy { it.name.lowercase(Locale.ROOT) }.orEmpty()
        if (files.isEmpty()) return
        val videoBase = (sourceUri?.lastPathSegment ?: mediaTitle).substringAfterLast('/').substringBeforeLast('.')
        val matched = files.firstOrNull { it.nameWithoutExtension.equals(videoBase, true) }
        val choices = files.map { it.name }.toTypedArray()
        val preselected = matched?.let { files.indexOf(it) } ?: -1
        AlertDialog.Builder(this).setTitle("Choose subtitle for $mediaTitle")
            .setSingleChoiceItems(choices, preselected) { dialog, which ->
                attachExternalSubtitle(Uri.fromFile(files[which]))
                dialog.dismiss()
            }
            .setNeutralButton("Not now", null).show()
    }

    private fun chooseAudio() {
        val exo = player ?: return
        val groups = exo.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
        val choices = mutableListOf<Pair<String, Pair<Tracks.Group, Int>>>()
        groups.forEach { group -> for (i in 0 until group.length) if (group.isTrackSupported(i)) {
            val f = group.getTrackFormat(i); choices.add(Pair(f.label ?: f.language ?: "Audio " + (choices.size + 1), Pair(group, i)))
        } }
        if (choices.isEmpty()) { Toast.makeText(this, "No alternate audio tracks", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle("Select audio").setItems(choices.map { it.first }.toTypedArray()) { _, which ->
            val (group, index) = choices[which].second
            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(index))).build()
        }.setNegativeButton("Cancel", null).show()
    }

    private fun chooseSubtitles() {
        val exo = player ?: return
        val groups = exo.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
        val choices = mutableListOf<Pair<String, Pair<Tracks.Group?, Int>>>()
        choices.add(Pair("Off", Pair(null, -1)))
        groups.forEach { group -> for (i in 0 until group.length) if (group.isTrackSupported(i)) {
            val f = group.getTrackFormat(i); choices.add(Pair(f.label ?: f.language ?: "Subtitle " + choices.size, Pair(group, i)))
        } }
        AlertDialog.Builder(this).setTitle("Subtitles").setItems(choices.map { it.first }.toTypedArray()) { _, which ->
            val (group, index) = choices[which].second
            val builder = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, group == null)
            if (group != null) builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(index)))
            exo.trackSelectionParameters = builder.build()
        }.setNegativeButton("Cancel", null).show()
    }

    private fun attachExternalSubtitle(uri: Uri) {
        val exo = player ?: return
        val current = sourceUri ?: return
        val ext = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)
            ?: queryDisplayName(uri)?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
        val mime = when (ext) {
            "srt" -> MimeTypes.APPLICATION_SUBRIP
            "vtt" -> MimeTypes.TEXT_VTT
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            "ttml" -> MimeTypes.APPLICATION_TTML
            else -> contentResolver.getType(uri) ?: MimeTypes.APPLICATION_SUBRIP
        }
        val subtitle = MediaItem.SubtitleConfiguration.Builder(uri).setMimeType(mime)
            .setLanguage("und").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
        val item = MediaItem.Builder().setUri(current).setSubtitleConfigurations(listOf(subtitle)).build()
        val position = exo.currentPosition
        exo.setMediaItem(item, position); exo.prepare(); exo.playWhenReady = true
        Toast.makeText(this, "Subtitle loaded", Toast.LENGTH_SHORT).show()
    }

    private fun chooseSpeed() {
        val labels = arrayOf("0.5×", "0.75×", "1.0×", "1.25×", "1.5×", "1.75×", "2.0×")
        val speeds = floatArrayOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
        AlertDialog.Builder(this).setTitle("Playback speed").setItems(labels) { _, which -> player?.setPlaybackSpeed(speeds[which]) }.setNegativeButton("Cancel", null).show()
    }

    private fun controlButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; setTextColor(Color.WHITE)
        setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(83, 45, 150)))
        setOnClickListener { action() }
    }

    override fun onStop() { super.onStop(); playerView.player = null; player?.release(); player = null }
    override fun onStart() { super.onStart(); if (player == null && sourceUri != null && ::playerView.isInitialized) createPlayer() }
}
