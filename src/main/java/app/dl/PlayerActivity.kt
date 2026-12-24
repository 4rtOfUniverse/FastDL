package app.dl
import android.app.*
import android.content.*
import android.os.*
import android.widget.*
import androidx.media3.common.*
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.*
import androidx.media3.ui.PlayerView
import org.json.JSONObject
import kotlin.concurrent.thread

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerActivity : Activity() {
    companion object { var list = listOf<Q>() }
    private lateinit var p: ExoPlayer
    private var items = listOf<Q>()
    private var now: Q? = null
    private var room: Room? = null
    private var host = false
    private var link = ""
    private var remote = false
    private var server: LocalServer? = null
    private var hold = 0L
    private val main = Handler(Looper.getMainLooper())

    /** Changes made by sync must not be sent back as the user's own. */
    private fun quietly(f: () -> Unit) { remote = true; f(); remote = false }

    private fun play(q: Q, at: Long) {
        now = q
        val f = DefaultMediaSourceFactory(DefaultHttpDataSource.Factory().setDefaultRequestProperties(q.h).setAllowCrossProtocolRedirects(true))
        fun src(u: String) = f.createMediaSource(MediaItem.fromUri(u.substringBefore('\t').removeSuffix("#hls")))
        val v = src(q.url)
        val a = q.audio?.lines()?.map { src(it) }.orEmpty()
        quietly { p.setMediaSource(if (a.isEmpty()) v else MergingMediaSource(v, *a.toTypedArray()), at); p.prepare() }
    }

    private fun load(url: String) {
        link = url
        val ext = android.net.Uri.parse(url).path?.substringAfterLast('.')?.lowercase()
        if ("/local/" in url || ext in listOf("mp4", "mkv", "webm", "m3u8", "mpd")) { items = listOf(Q("Original", url, null, "video", emptyMap())); play(items[0], 0); return }
        thread {
            val res = runCatching { Fetch.load(applicationContext, url).get().list }
            runOnUiThread {
                if (isDestroyed || link != url) return@runOnUiThread
                items = res.getOrDefault(emptyList())
                val q = items.firstOrNull { (Regex("(\\d+)p").find(it.label)?.groupValues?.get(1)?.toInt() ?: 9999) <= 720 } ?: items.firstOrNull()
                if (q != null) play(q, 0) else Toast.makeText(this, "Video nahi mila", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun pickFile() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"), 7)

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val uri = data?.data
        if (request != 7 || result != RESULT_OK || uri == null) return
        server?.close()
        val s = LocalServer(applicationContext, uri).also { server = it }
        val url = s.url() ?: return Toast.makeText(this, "Pehle Wi-Fi ya hotspot on karo", Toast.LENGTH_LONG).show()
        quietly { p.seekTo(0) }; load(url); p.play(); changed()
    }

    private fun audios() {
        val groups = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val langs = now?.audio?.lines()?.map { it.substringAfter('\t', "und") }.orEmpty()
        val names = groups.mapIndexed { i, g ->
            val f = g.getTrackFormat(0)
            val code = langs.getOrNull(i) ?: f.language ?: "und"
            f.label ?: if (code == "und") "Track ${i + 1}" else java.util.Locale.forLanguageTag(code).displayLanguage.ifEmpty { code }
        }
        AlertDialog.Builder(this).setTitle("Audio chuno").setItems(names.toTypedArray()) { _, i ->
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(groups[i].mediaTrackGroup, 0)).build()
        }.show()
    }

    private fun state() = JSONObject().put("t", p.currentPosition).put("p", p.playWhenReady)

    private fun receive(m: String) = main.post {
        val j = runCatching { JSONObject(m) }.getOrNull() ?: return@post
        if (isDestroyed) return@post
        val v = j.optString("v")
        if (!host && v.startsWith("http") && v != link) load(v)
        if (!host && SystemClock.elapsedRealtime() < hold) return@post
        quietly {
            val t = j.optLong("t")
            if (Math.abs(p.currentPosition - t) > 1500) p.seekTo(t)
            p.playWhenReady = j.optBoolean("p")
        }
    }

    private fun changed() {
        if (remote) return
        val r = room ?: return
        if (host) r.send("s", state().put("v", link).toString(), true)
        else { hold = SystemClock.elapsedRealtime() + 3000; r.send("c", state().toString()) }
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val code = intent.getStringExtra("room")
        host = intent.getBooleanExtra("host", false)
        if (code == null && list.isEmpty()) return finish()
        p = ExoPlayer.Builder(this).build()
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { Toast.makeText(this@PlayerActivity, "Play nahi hua: ${error.errorCodeName}", Toast.LENGTH_LONG).show() }
            override fun onPlayWhenReadyChanged(play: Boolean, reason: Int) { if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) changed() }
            override fun onPositionDiscontinuity(a: Player.PositionInfo, b: Player.PositionInfo, reason: Int) { if (reason == Player.DISCONTINUITY_REASON_SEEK) changed() }
        })
        fun button(t: String, go: () -> Unit) = Button(this).apply { text = t; setOnClickListener { go() } }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; fitsSystemWindows = true; keepScreenOn = true
            addView(HorizontalScrollView(context).apply { addView(LinearLayout(context).apply {
                addView(button("Quality") { AlertDialog.Builder(this@PlayerActivity).setItems(items.map { it.label }.toTypedArray()) { _, i -> val on = p.playWhenReady; play(items[i], p.currentPosition); quietly { p.playWhenReady = on } }.show() })
                addView(button("Audio") { audios() })
                if (code != null) addView(button("Code: $code") { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("room", code)) })
                if (host) addView(button("Phone se") { pickFile() })
                if (host) addView(button("Video badlo") {
                    val e = EditText(this@PlayerActivity)
                    AlertDialog.Builder(this@PlayerActivity).setTitle("Naya link").setView(e).setPositiveButton("Chalao") { _, _ ->
                        Regex("https?://\\S+").find(e.text)?.let { quietly { p.seekTo(0) }; load(it.value); changed() }
                    }.show()
                })
            }) })
            addView(PlayerView(context).apply { player = p }, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        if (code == null) { items = list; play(list[intent.getIntExtra("i", 0)], 0); p.play(); return }
        room = Room(code, if (host) "c" else "s") { receive(it) }
        if (host) {
            val first = intent.getStringExtra("link").orEmpty()
            if (first.isEmpty()) pickFile() else { load(first); p.play() }
            main.post(object : Runnable { override fun run() { changed(); main.postDelayed(this, 2000) } })
        }
    }
    override fun onStop() { super.onStop(); if (::p.isInitialized && host) p.pause() }
    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        if (host) room?.send("s", "", true)
        room?.close()
        server?.close()
        if (::p.isInitialized) p.release()
        super.onDestroy()
    }
}
