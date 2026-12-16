package com.example.quranplayer

import android.Manifest
import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import androidx.appcompat.app.AlertDialog
data class Track(val name: String, val fileName: String, var position: Long = 0L, var lastPlayed: Long = 0L)

class MainActivity : AppCompatActivity() {
    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var resumeButton: Button
    private var tracks = mutableListOf<Track>()
    private var service: PlaybackService? = null
    private var bound = false
    private val handler = Handler(Looper.getMainLooper())
    private var activeFileName: String? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as PlaybackService.LocalBinder).getService()
            bound = true
        }
        override fun onServiceDisconnected(name: ComponentName?) { service = null; bound = false }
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
            } catch (_: Exception) { }
        }
        saveTracks()
        renderTracks()
        Toast.makeText(this, "$count audio file(s) imported", Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("quran_player", MODE_PRIVATE)
        loadTracks()
        buildUi()
        val intent = Intent(this, PlaybackService::class.java)
        ContextCompat.startForegroundService(this, intent)
        bindService(intent, connection, Context.BIND_AUTO_CREATE)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        handler.post(saveLoop)
    }

    private fun buildUi() {
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(0xFFF7F8F5.toInt())
        }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(TextView(this).apply {
            text = "Quran Translation Player"
            textSize = 25f; setTextColor(0xFF145B3A.toInt()); gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "Offline listening • Your progress is saved automatically"
            textSize = 13f; gravity = Gravity.CENTER; setPadding(0, 8, 0, 20)
        })
        status = TextView(this).apply { text = "No Surah playing"; textSize = 17f; setPadding(0, 12, 0, 12) }
        root.addView(status)
        resumeButton = Button(this).apply {
            text = "Resume Last Listening"
            setOnClickListener { resumeLast() }
        }
        root.addView(resumeButton)
        root.addView(Button(this).apply {
            text = "Import Audio Files"
            setOnClickListener { importPicker.launch(arrayOf("audio/mpeg", "audio/*")) }
        })
        root.addView(Button(this).apply {
            text = "Pause"
            setOnClickListener { saveCurrentPosition(); service?.pause(); status.text = "Paused — position saved" }
        })
        root.addView(Button(this).apply {
            text = "Listening History"
            setOnClickListener { showHistory() }
        })
        root.addView(TextView(this).apply {
            text = "MY SURAH LIBRARY"; textSize = 14f; setTextColor(0xFF145B3A.toInt())
            setPadding(0, 24, 0, 8)
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        renderTracks()
    }

    private fun renderTracks() {
        list.removeAllViews()
        if (tracks.isEmpty()) {
            list.addView(TextView(this).apply { text = "No audio imported yet."; setPadding(0, 12, 0, 12) })
        }
        tracks.forEach { track ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val play = Button(this).apply {
                text = track.name
                isAllCaps = false
                setOnClickListener { playTrack(track, track.position) }
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            val delete = Button(this).apply {
                text = "×"
                setOnClickListener {
                    File(filesDir, "audio/${track.fileName}").delete()
                    tracks.remove(track); saveTracks(); renderTracks()
                }
            }
            row.addView(play); row.addView(delete); list.addView(row)
        }
    }

    private fun playTrack(track: Track, position: Long) {
        val file = File(filesDir, "audio/${track.fileName}")
        if (!file.exists()) { Toast.makeText(this, "Audio file not found", Toast.LENGTH_SHORT).show(); return }
        saveCurrentPosition()
        activeFileName = track.fileName
        track.lastPlayed = System.currentTimeMillis()
        saveTracks()
        status.text = "Playing: ${track.name}"
        if (bound) service?.play(file, track.name, position)
        else {
            val intent = Intent(this, PlaybackService::class.java)
            ContextCompat.startForegroundService(this, intent)
            bindService(intent, connection, Context.BIND_AUTO_CREATE)
            Toast.makeText(this, "Please tap the Surah again in a moment.", Toast.LENGTH_SHORT).show()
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

    private val saveLoop = object : Runnable {
        override fun run() {
            saveCurrentPosition()
            handler.postDelayed(this, 5000)
        }
    }

    private fun saveCurrentPosition() {
        val name = activeFileName ?: return
        val current = tracks.find { it.fileName == name } ?: return
        val p = service?.player
        if (p != null && p.currentMediaItem != null) {
            current.position = p.currentPosition.coerceAtLeast(0)
            current.lastPlayed = System.currentTimeMillis()
            saveTracks()
        }
    }

    private fun showHistory() {
        val ordered = tracks.sortedByDescending { it.lastPlayed }
        val lines = ordered.map {
            val mins = it.position / 60000
            val secs = (it.position / 1000) % 60
            "${it.name}\nLast position: ${String.format(Locale.US, "%02d:%02d", mins, secs)}"
        }
        AlertDialog.Builder(this).setTitle("Listening History")
            .setItems(lines.toTypedArray()) { _, which ->
                val t = ordered[which]; playTrack(t, t.position)
            }.setPositiveButton("Close", null).show()
    }

    private fun loadTracks() {
        tracks.clear()
        val array = try { JSONArray(prefs.getString("tracks", "[]")) } catch (_: Exception) { JSONArray() }
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            tracks.add(Track(o.optString("name"), o.optString("file"), o.optLong("position"), o.optLong("lastPlayed")))
        }
    }

    private fun saveTracks() {
        val array = JSONArray()
        tracks.forEach {
            array.put(JSONObject().put("name", it.name).put("file", it.fileName)
                .put("position", it.position).put("lastPlayed", it.lastPlayed))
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
        while (candidate.exists()) candidate = File(dir, "$base ($n).$ext").also { n++ }
        return candidate
    }

    override fun onPause() { saveCurrentPosition(); super.onPause() }

    override fun onDestroy() {
        saveCurrentPosition()
        handler.removeCallbacks(saveLoop)
        if (bound) unbindService(connection)
        super.onDestroy()
    }
}
