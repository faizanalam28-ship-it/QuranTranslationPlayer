package com.example.quranplayer

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.Player
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class Track(
    val name: String,
    val fileName: String,
    var position: Long = 0L,
    var duration: Long = 0L,
    var lastPlayed: Long = 0L
)

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var rootContainer: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var libraryList: LinearLayout
    private lateinit var libraryHeader: TextView

    private lateinit var nowPlayingTitle: TextView
    private lateinit var nowPlayingMeta: TextView
    private lateinit var elapsedText: TextView
    private lateinit var durationText: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var playPauseBtn: Button
    private lateinit var speedBtn: Button
    private lateinit var resumeBtn: Button

    private var tracks = mutableListOf<Track>()
    private var service: PlaybackService? = null
    private var bound = false
    private var isUserSeeking = false
    private var activeFileName: String? = null
    private var pendingPlay: Pair<Track, Long>? = null
    private var sortByRecent = false

    private val speeds = floatArrayOf(1.0f, 1.25f, 1.5f, 0.75f)
    private var speedIndex = 0

    private val uiHandler = Handler(Looper.getMainLooper())

    private val colorBg = 0xFFF3F5F2.toInt()
    private val colorCard = 0xFFFFFFFF.toInt()
    private val colorPrimary = 0xFF0F5132.toInt()
    private val colorPrimarySoft = 0xFFE6F0EB.toInt()
    private val colorText = 0xFF1B2420.toInt()
    private val colorMuted = 0xFF5A6862.toInt()
    private val colorBorder = 0xFFDCE3DF.toInt()
    private val colorDangerSoft = 0xFFFDECEC.toInt()
    private val colorDanger = 0xFFB42318.toInt()

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            runOnUiThread {
                syncDurationAndUi()
                renderTracks()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            runOnUiThread {
                syncDurationAndUi()
                renderTracks()
            }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val svc = (binder as PlaybackService.LocalBinder).getService()
            service = svc
            bound = true
            svc.player.addListener(playerListener)
            pendingPlay?.let { (track, pos) ->
                pendingPlay = null
                startPlaybackNow(track, pos)
            }
            syncDurationAndUi()
            renderTracks()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service?.player?.removeListener(playerListener)
            service = null
            bound = false
            updatePlayPauseLabel()
        }
    }

    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNullOrEmpty()) return@registerForActivityResult
        var count = 0
        uris.forEach { uri ->
            try {
                val display = displayName(uri) ?: "Surah_${System.currentTimeMillis()}.mp3"
                val safe = display.replace(Regex("[^A-Za-z0-9._ -]"), "_")
                val destination = uniqueFile(safe)
                contentResolver.openInputStream(uri)?.use { input ->
                    destination.outputStream().use { output -> input.copyTo(output) }
                }
                tracks.add(Track(display, destination.name))
                count++
            } catch (_: Exception) {
            }
        }
        saveTracks()
        renderTracks()
        Toast.makeText(this, "$count audio file(s) imported", Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        prefs = getSharedPreferences("quran_player", MODE_PRIVATE)
        loadTracks()
        buildUi()
        applyWindowInsets()

        val intent = Intent(this, PlaybackService::class.java)
        ContextCompat.startForegroundService(this, intent)
        bindService(intent, connection, Context.BIND_AUTO_CREATE)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }

        restoreLastTrackPreview()
        uiHandler.post(tickerLoop)
    }

    private fun applyWindowInsets() {
        val baseLeft = dp(16)
        val baseRight = dp(16)
        val baseTop = dp(16)
        val baseBottom = dp(24)

        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                baseLeft + systemBars.left,
                baseTop + systemBars.top,
                baseRight + systemBars.right,
                baseBottom + systemBars.bottom
            )
            insets
        }
    }

    private fun buildUi() {
        scrollView = ScrollView(this).apply {
            setBackgroundColor(colorBg)
            isFillViewport = true
            clipToPadding = false
        }

        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(24))
        }
        scrollView.addView(rootContainer)
        setContentView(scrollView)

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(16))
        }

        val titleBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleBlock.addView(TextView(this).apply {
            text = "Quran Translation Player"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorPrimary)
        })
        titleBlock.addView(TextView(this).apply {
            text = "Offline audio • Auto-saved progress"
            textSize = 13f
            setTextColor(colorMuted)
            setPadding(0, dp(2), 0, 0)
        })

        val importBtn = Button(this).apply {
            text = "+ Import"
            textSize = 13f
            isAllCaps = false
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = pillDrawable(colorPrimary, dp(12).toFloat())
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { importPicker.launch(arrayOf("audio/mpeg", "audio/*")) }
        }

        headerRow.addView(titleBlock)
        headerRow.addView(importBtn)
        rootContainer.addView(headerRow)

        val playerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable(colorCard, colorBorder, dp(16).toFloat(), dp(1))
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

        val topPlayerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topPlayerRow.addView(TextView(this).apply {
            text = "NOW PLAYING"
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            letterSpacing = 0.08f
            setTextColor(colorPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })

        speedBtn = Button(this).apply {
            text = "1.0x"
            textSize = 12f
            isAllCaps = false
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorPrimary)
            background = pillDrawable(colorPrimarySoft, dp(10).toFloat())
            minimumWidth = 0
            minimumHeight = 0
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { cyclePlaybackSpeed() }
        }
        topPlayerRow.addView(speedBtn)
        playerCard.addView(topPlayerRow)

        nowPlayingTitle = TextView(this).apply {
            text = "No Surah selected"
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorText)
            maxLines = 2
            setPadding(0, dp(6), 0, dp(2))
        }
        playerCard.addView(nowPlayingTitle)

        nowPlayingMeta = TextView(this).apply {
            text = "Import MP3 files to begin offline listening"
            textSize = 13f
            setTextColor(colorMuted)
            setPadding(0, 0, 0, dp(12))
        }
        playerCard.addView(nowPlayingMeta)

        seekBar = SeekBar(this).apply {
            max = 1000
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(colorPrimary)
            thumbTintList = android.content.res.ColorStateList.valueOf(colorPrimary)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val dur = currentTrackDuration()
                        if (dur > 0) {
                            val targetMs = (dur * progress) / 1000L
                            elapsedText.text = formatTime(targetMs)
                        }
                    }
                }

                override fun onStartTrackingTouch(bar: SeekBar?) {
                    isUserSeeking = true
                }

                override fun onStopTrackingTouch(bar: SeekBar?) {
                    val dur = currentTrackDuration()
                    val targetMs = if (dur > 0 && bar != null) (dur * bar.progress) / 1000L else 0L
                    seekToPosition(targetMs)
                    isUserSeeking = false
                }
            })
        }
        playerCard.addView(seekBar)

        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(2), dp(4), dp(14))
        }
        elapsedText = TextView(this).apply {
            text = "00:00"
            textSize = 12f
            setTextColor(colorMuted)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        durationText = TextView(this).apply {
            text = "00:00"
            textSize = 12f
            setTextColor(colorMuted)
        }
        timeRow.addView(elapsedText)
        timeRow.addView(durationText)
        playerCard.addView(timeRow)

        val controlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val rewindBtn = Button(this).apply {
            text = "↺ 15s"
            textSize = 13f
            isAllCaps = false
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorText)
            background = cardDrawable(colorBg, colorBorder, dp(12).toFloat(), dp(1))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply { rightMargin = dp(8) }
            setOnClickListener { seekRelative(-15_000L) }
        }

        playPauseBtn = Button(this).apply {
            text = "▶  Play"
            textSize = 15f
            isAllCaps = false
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = pillDrawable(colorPrimary, dp(14).toFloat())
            setPadding(dp(18), dp(10), dp(18), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1.4f)
            setOnClickListener { togglePlayPause() }
        }

        val forwardBtn = Button(this).apply {
            text = "15s ↻"
            textSize = 13f
            isAllCaps = false
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorText)
            background = cardDrawable(colorBg, colorBorder, dp(12).toFloat(), dp(1))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply { leftMargin = dp(8) }
            setOnClickListener { seekRelative(15_000L) }
        }

        controlsRow.addView(rewindBtn)
        controlsRow.addView(playPauseBtn)
        controlsRow.addView(forwardBtn)
        playerCard.addView(controlsRow)

        rootContainer.addView(playerCard)

        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(18) }
        }

        resumeBtn = Button(this).apply {
            text = "▶ Resume Last"
            textSize = 13f
            isAllCaps = false
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorPrimary)
            background = cardDrawable(colorPrimarySoft, colorPrimary, dp(12).toFloat(), dp(1))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(6) }
            setOnClickListener { resumeLast() }
        }

        val historyBtn = Button(this).apply {
            text = "🕒 History"
            textSize = 13f
            isAllCaps = false
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorText)
            background = cardDrawable(colorCard, colorBorder, dp(12).toFloat(), dp(1))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(6) }
            setOnClickListener { showHistory() }
        }

        quickRow.addView(resumeBtn)
        quickRow.addView(historyBtn)
        rootContainer.addView(quickRow)

        val libHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }

        libraryHeader = TextView(this).apply {
            text = "MY SURAH LIBRARY"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            letterSpacing = 0.08f
            setTextColor(colorMuted)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val sortBtn = TextView(this).apply {
            text = "Sort: A–Z"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorPrimary)
            setPadding(dp(8), dp(4), dp(4), dp(4))
            setOnClickListener {
                sortByRecent = !sortByRecent
                text = if (sortByRecent) "Sort: Recent" else "Sort: A–Z"
                renderTracks()
            }
        }

        libHeaderRow.addView(libraryHeader)
        libHeaderRow.addView(sortBtn)
        rootContainer.addView(libHeaderRow)

        libraryList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        rootContainer.addView(libraryList)

        renderTracks()
    }

    private fun restoreLastTrackPreview() {
        val last = tracks.maxByOrNull { it.lastPlayed } ?: return
        activeFileName = last.fileName
        nowPlayingTitle.text = last.name
        val posStr = formatTime(last.position)
        val durStr = if (last.duration > 0) formatTime(last.duration) else "--:--"
        nowPlayingMeta.text = "Saved at $posStr / $durStr • Tap Play to resume"
        elapsedText.text = posStr
        durationText.text = if (last.duration > 0) durStr else "00:00"
        seekBar.progress = if (last.duration > 0) ((last.position * 1000L) / last.duration).toInt().coerceIn(0, 1000) else 0
    }

    private fun orderedTracks(): List<Track> {
        return if (sortByRecent) {
            tracks.sortedByDescending { it.lastPlayed }
        } else {
            tracks.sortedBy { it.name.lowercase(Locale.ROOT) }
        }
    }

    private fun renderTracks() {
        libraryHeader.text = "MY SURAH LIBRARY (${tracks.size})"
        libraryList.removeAllViews()

        if (tracks.isEmpty()) {
            val emptyCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = cardDrawable(colorCard, colorBorder, dp(14).toFloat(), dp(1))
                setPadding(dp(20), dp(28), dp(20), dp(28))
            }
            emptyCard.addView(TextView(this).apply {
                text = "No Surah audio imported yet"
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(colorText)
                gravity = Gravity.CENTER
            })
            emptyCard.addView(TextView(this).apply {
                text = "Tap \"+ Import\" above to add MP3 translation files."
                textSize = 13f
                setTextColor(colorMuted)
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
            })
            libraryList.addView(emptyCard)
            return
        }

        orderedTracks().forEach { track ->
            val isActive = track.fileName == activeFileName
            val isPlayingNow = isActive && (service?.player?.isPlaying == true)

            val itemCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = cardDrawable(
                    if (isActive) colorPrimarySoft else colorCard,
                    if (isActive) colorPrimary else colorBorder,
                    dp(14).toFloat(),
                    if (isActive) dp(2) else dp(1)
                )
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
                setOnClickListener { playTrack(track, track.position) }
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val badge = TextView(this).apply {
                text = if (isPlayingNow) "❚❚" else "▶"
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (isActive) Color.WHITE else colorPrimary)
                gravity = Gravity.CENTER
                background = pillDrawable(if (isActive) colorPrimary else colorPrimarySoft, dp(10).toFloat())
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(12) }
            }

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            infoCol.addView(TextView(this).apply {
                text = track.name
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(colorText)
                maxLines = 2
            })

            val posStr = formatTime(track.position)
            val durStr = if (track.duration > 0) formatTime(track.duration) else "--:--"
            val pct = if (track.duration > 0) ((track.position * 100L) / track.duration).toInt().coerceIn(0, 100) else 0

            infoCol.addView(TextView(this).apply {
                text = if (track.duration > 0) "Saved: $posStr / $durStr ($pct%)" else "Saved: $posStr"
                textSize = 12f
                setTextColor(colorMuted)
                setPadding(0, dp(2), 0, 0)
            })

            val deleteBtn = ImageButton(this).apply {
                setImageResource(android.R.drawable.ic_menu_delete)
                contentDescription = "Delete ${track.name}"
                setColorFilter(colorDanger)
                background = pillDrawable(colorDangerSoft, dp(10).toFloat())
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { leftMargin = dp(8) }
                setOnClickListener { confirmDeleteTrack(track) }
            }

            topRow.addView(badge)
            topRow.addView(infoCol)
            topRow.addView(deleteBtn)
            itemCard.addView(topRow)

            if (track.duration > 0 || track.position > 0) {
                val miniBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 1000
                    progress = if (track.duration > 0) {
                        ((track.position * 1000L) / track.duration).toInt().coerceIn(0, 1000)
                    } else 0
                    progressTintList = android.content.res.ColorStateList.valueOf(colorPrimary)
                    progressBackgroundTintList = android.content.res.ColorStateList.valueOf(colorBorder)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(4)
                    ).apply { topMargin = dp(10) }
                }
                itemCard.addView(miniBar)
            }

            libraryList.addView(itemCard)
        }
    }

    private fun confirmDeleteTrack(track: Track) {
        AlertDialog.Builder(this)
            .setTitle("Remove Surah?")
            .setMessage("Delete \"${track.name}\" and its saved listening progress from this device?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                if (activeFileName == track.fileName) {
                    service?.player?.stop()
                    service?.player?.clearMediaItems()
                    activeFileName = null
                    nowPlayingTitle.text = "No Surah selected"
                    nowPlayingMeta.text = "Select a Surah from your library"
                    elapsedText.text = "00:00"
                    durationText.text = "00:00"
                    seekBar.progress = 0
                    updatePlayPauseLabel()
                }
                File(filesDir, "audio/${track.fileName}").delete()
                tracks.remove(track)
                saveTracks()
                renderTracks()
            }
            .show()
    }

    private fun playTrack(track: Track, position: Long) {
        val file = File(filesDir, "audio/${track.fileName}")
        if (!file.exists()) {
            Toast.makeText(this, "Audio file not found", Toast.LENGTH_SHORT).show()
            return
        }
        saveCurrentPosition(forceTimestamp = false)
        activeFileName = track.fileName
        track.lastPlayed = System.currentTimeMillis()
        saveTracks()

        nowPlayingTitle.text = track.name
        nowPlayingMeta.text = "Loading audio..."
        renderTracks()

        if (bound && service != null) {
            startPlaybackNow(track, position)
        } else {
            pendingPlay = track to position
            val intent = Intent(this, PlaybackService::class.java)
            ContextCompat.startForegroundService(this, intent)
            bindService(intent, connection, Context.BIND_AUTO_CREATE)
        }
    }

    private fun startPlaybackNow(track: Track, position: Long) {
        val file = File(filesDir, "audio/${track.fileName}")
        if (!file.exists()) return
        service?.player?.setPlaybackSpeed(speeds[speedIndex])
        service?.play(file, track.name, position)
        syncDurationAndUi()
        updatePlayPauseLabel()
    }

    private fun togglePlayPause() {
        val p = service?.player
        if (p != null && p.isPlaying) {
            saveCurrentPosition(forceTimestamp = false)
            service?.pause()
            nowPlayingMeta.text = "Paused • Position saved at ${formatTime(currentTrackPosition())}"
            updatePlayPauseLabel()
            renderTracks()
            return
        }

        val current = tracks.find { it.fileName == activeFileName }
        if (current != null) {
            if (p != null && p.currentMediaItem != null && p.playbackState != Player.STATE_IDLE) {
                current.lastPlayed = System.currentTimeMillis()
                saveTracks()
                p.setPlaybackSpeed(speeds[speedIndex])
                p.playWhenReady = true
                updatePlayPauseLabel()
                renderTracks()
            } else {
                playTrack(current, current.position)
            }
        } else {
            resumeLast()
        }
    }

    private fun resumeLast() {
        val last = tracks.maxByOrNull { it.lastPlayed }
        if (last == null) {
            Toast.makeText(this, "Import audio files first.", Toast.LENGTH_SHORT).show()
            return
        }
        playTrack(last, last.position)
    }

    private fun seekRelative(deltaMs: Long) {
        val current = tracks.find { it.fileName == activeFileName } ?: return
        val dur = currentTrackDuration()
        val basePos = currentTrackPosition()
        val target = if (dur > 0) (basePos + deltaMs).coerceIn(0L, dur) else (basePos + deltaMs).coerceAtLeast(0L)
        seekToPosition(target)
        current.position = target
        saveTracks()
        elapsedText.text = formatTime(target)
    }

    private fun seekToPosition(targetMs: Long) {
        val current = tracks.find { it.fileName == activeFileName } ?: return
        val clamped = targetMs.coerceAtLeast(0L)
        current.position = clamped
        saveTracks()
        val p = service?.player
        if (p != null && p.currentMediaItem != null) {
            p.seekTo(clamped)
        }
        elapsedText.text = formatTime(clamped)
        if (current.duration > 0) {
            seekBar.progress = ((clamped * 1000L) / current.duration).toInt().coerceIn(0, 1000)
        }
    }

    private fun cyclePlaybackSpeed() {
        speedIndex = (speedIndex + 1) % speeds.size
        val chosen = speeds[speedIndex]
        speedBtn.text = String.format(Locale.US, "%.2gx", chosen)
        service?.player?.setPlaybackSpeed(chosen)
    }

    private fun currentTrackDuration(): Long {
        val p = service?.player
        val svcDur = p?.duration ?: 0L
        val current = tracks.find { it.fileName == activeFileName }
        if (svcDur > 0L && current != null && current.duration != svcDur) {
            current.duration = svcDur
            saveTracks()
        }
        return if (svcDur > 0L) svcDur else (current?.duration ?: 0L)
    }

    private fun currentTrackPosition(): Long {
        val p = service?.player
        val current = tracks.find { it.fileName == activeFileName }
        return if (p != null && p.currentMediaItem != null && p.playbackState != Player.STATE_IDLE) {
            p.currentPosition.coerceAtLeast(0L)
        } else {
            current?.position ?: 0L
        }
    }

    private val tickerLoop = object : Runnable {
        override fun run() {
            val isPlaying = service?.player?.isPlaying == true
            val current = tracks.find { it.fileName == activeFileName }

            if (current != null) {
                val pos = currentTrackPosition()
                val dur = currentTrackDuration()

                if (!isUserSeeking) {
                    elapsedText.text = formatTime(pos)
                    durationText.text = if (dur > 0) formatTime(dur) else "00:00"
                    seekBar.progress = if (dur > 0) ((pos * 1000L) / dur).toInt().coerceIn(0, 1000) else 0
                }

                if (isPlaying) {
                    current.position = pos
                    current.lastPlayed = System.currentTimeMillis()
                    saveTracks()
                    nowPlayingMeta.text = "Playing • Auto-saving progress"
                }
            }

            updatePlayPauseLabel()
            uiHandler.postDelayed(this, 500L)
        }
    }

    private fun syncDurationAndUi() {
        val current = tracks.find { it.fileName == activeFileName } ?: return
        val pos = currentTrackPosition()
        val dur = currentTrackDuration()
        nowPlayingTitle.text = current.name
        elapsedText.text = formatTime(pos)
        durationText.text = if (dur > 0) formatTime(dur) else "00:00"
        if (!isUserSeeking && dur > 0) {
            seekBar.progress = ((pos * 1000L) / dur).toInt().coerceIn(0, 1000)
        }
        val playing = service?.player?.isPlaying == true
        nowPlayingMeta.text = if (playing) {
            "Playing • Auto-saving progress"
        } else {
            "Saved at ${formatTime(pos)} • Tap Play to resume"
        }
        updatePlayPauseLabel()
    }

    private fun updatePlayPauseLabel() {
        val playing = service?.player?.isPlaying == true
        playPauseBtn.text = if (playing) "❚❚  Pause" else "▶  Play"
    }

    private fun saveCurrentPosition(forceTimestamp: Boolean = false) {
        val name = activeFileName ?: return
        val current = tracks.find { it.fileName == name } ?: return
        val p = service?.player
        if (p != null && p.currentMediaItem != null && p.playbackState != Player.STATE_IDLE) {
            current.position = p.currentPosition.coerceAtLeast(0L)
            if (p.duration > 0L) current.duration = p.duration
            if (p.isPlaying || forceTimestamp) {
                current.lastPlayed = System.currentTimeMillis()
            }
            saveTracks()
        }
    }

    private fun showHistory() {
        val ordered = tracks.sortedByDescending { it.lastPlayed }.filter { it.lastPlayed > 0L || it.position > 0L }
        if (ordered.isEmpty()) {
            Toast.makeText(this, "No listening history yet.", Toast.LENGTH_SHORT).show()
            return
        }
        val lines = ordered.map { track ->
            val posStr = formatTime(track.position)
            val durStr = if (track.duration > 0) formatTime(track.duration) else "--:--"
            "${track.name}\nResume at $posStr / $durStr"
        }
        AlertDialog.Builder(this)
            .setTitle("Listening History")
            .setItems(lines.toTypedArray()) { _, which ->
                val chosen = ordered[which]
                playTrack(chosen, chosen.position)
            }
            .setPositiveButton("Close", null)
            .show()
    }

    private fun formatTime(ms: Long): String {
        val safeMs = ms.coerceAtLeast(0L)
        val totalSeconds = safeMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    private fun loadTracks() {
        tracks.clear()
        val array = try {
            JSONArray(prefs.getString("tracks", "[]"))
        } catch (_: Exception) {
            JSONArray()
        }
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            tracks.add(
                Track(
                    name = obj.optString("name"),
                    fileName = obj.optString("file"),
                    position = obj.optLong("position"),
                    duration = obj.optLong("duration"),
                    lastPlayed = obj.optLong("lastPlayed")
                )
            )
        }
    }

    private fun saveTracks() {
        val array = JSONArray()
        tracks.forEach { t ->
            array.put(
                JSONObject()
                    .put("name", t.name)
                    .put("file", t.fileName)
                    .put("position", t.position)
                    .put("duration", t.duration)
                    .put("lastPlayed", t.lastPlayed)
            )
        }
        prefs.edit().putString("tracks", array.toString()).apply()
    }

    private fun displayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return null
    }

    private fun uniqueFile(name: String): File {
        val dir = File(filesDir, "audio").apply { mkdirs() }
        var candidate = File(dir, name)
        var n = 1
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "mp3")
        while (candidate.exists()) {
            candidate = File(dir, "$base ($n).$ext")
            n++
        }
        return candidate
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun cardDrawable(fillColor: Int, strokeColor: Int, radius: Float, strokeWidth: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(fillColor)
            setStroke(strokeWidth, strokeColor)
        }
    }

    private fun pillDrawable(fillColor: Int, radius: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(fillColor)
        }
    }

    override fun onPause() {
        saveCurrentPosition(forceTimestamp = false)
        super.onPause()
    }

    override fun onDestroy() {
        saveCurrentPosition(forceTimestamp = false)
        uiHandler.removeCallbacks(tickerLoop)
        if (bound) {
            service?.player?.removeListener(playerListener)
            unbindService(connection)
            bound = false
        }
        super.onDestroy()
    }
}
