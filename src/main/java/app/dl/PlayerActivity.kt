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

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerActivity : Activity() {
    companion object { var list = listOf<Q>(); var page = "" }
    private lateinit var p: ExoPlayer
    private var index = 0
    private var audio: String? = null
    private var applying = false
    private var quietUntil = 0L
    private var loading = ""
    private val beat = Handler(Looper.getMainLooper())

    private fun source(q: Q): MediaSource {
        val f = DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(this, DefaultHttpDataSource.Factory().setDefaultRequestProperties(q.h).setAllowCrossProtocolRedirects(true)))
        val v = f.createMediaSource(MediaItem.fromUri(q.url))
        val a = if (q.audio == null) null else audio ?: q.audio.substringBefore('\n').substringAfter('\t')
        return if (a == null) v else MergingMediaSource(v, f.createMediaSource(MediaItem.fromUri(a)))
    }
    private fun play(i: Int, at: Long) { applying = true; index = i; p.setMediaSource(source(list[i]), at); p.prepare(); p.play(); applying = false }
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    private fun publish() {
        if (Party.owner) Party.send(JSONObject().put("page", if (page.startsWith("content:")) Share.serve(this, page) else page).put("pos", p.currentPosition).put("play", p.playWhenReady))
    }
    private fun command() {
        if (applying || !Party.active) return
        if (Party.owner) return publish()
        quietUntil = SystemClock.elapsedRealtime() + 2000
        Party.send(JSONObject().put("pos", p.currentPosition).put("play", p.playWhenReady))
    }

    private fun receive(j: JSONObject) {
        val link = j.optString("page")
        if (!Party.owner && link.isNotEmpty() && link != page) return open(link)
        if (list.isEmpty() || (!Party.owner && SystemClock.elapsedRealtime() < quietUntil)) return
        applying = true
        val drift = Math.abs(p.currentPosition - j.optLong("pos"))
        // While buffering, a small drift must not trigger another seek, or a slow phone never starts
        if (drift > 10_000 || (drift > 2000 && p.playbackState != Player.STATE_BUFFERING)) p.seekTo(j.optLong("pos"))
        p.playWhenReady = j.optBoolean("play")
        applying = false
        if (Party.owner) publish()
    }

    private fun open(link: String) {
        if (loading == link) return
        loading = link; toast("Room ka video load ho raha hai…")
        Thread {
            val info = (if ("/fdl/" in link) null else runCatching { Fetch.load(applicationContext, link).get() }.getOrNull())
                ?: Info("video", listOf(Q("Stream", link, null, "m3u8", emptyMap())), "", "")
            runOnUiThread { if (!isDestroyed && loading == link) { list = info.list; page = link; audio = null; play(0, Party.last?.optLong("pos") ?: 0) } }
        }.start()
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val joining = Party.active && !Party.owner
        if (list.isEmpty() && !joining) return finish()
        p = ExoPlayer.Builder(this).setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(50_000, 180_000, 1_000, 2_000).setBackBuffer(30_000, true).build()).build()
        p.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) command() }
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) { if (reason == Player.DISCONTINUITY_REASON_SEEK) command() }
            override fun onPlayerError(error: PlaybackException) { toast("Play nahi hua: ${error.errorCodeName}") }
        })
        val quality = pill("Quality", "#FFFDF7") {
            AlertDialog.Builder(this).setItems(list.map { it.label.substringAfter("  ") }.toTypedArray()) { _, i -> play(i, p.currentPosition) }.show()
        }
        val language = pill("Audio", "#FFFDF7") {
            val t = list.getOrNull(index)?.tracks.orEmpty()
            if (t.size < 2) toast("Is quality me ek hi audio hai (stream ho to player settings dekho)")
            else AlertDialog.Builder(this).setItems(t.map { it.first }.toTypedArray()) { _, i -> audio = t[i].second; play(index, p.currentPosition) }.show()
        }
        val room = pill("Watch party", "#FFD6A5") {
            val b = AlertDialog.Builder(this).setTitle(if (Party.active) "Room code: ${Party.code}" else "Dosto ke saath dekho")
            if (Party.active) b.setPositiveButton("Code copy") { _, _ -> getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("room", Party.code)) }
                .setNegativeButton("Room chhodo") { _, _ -> Party.leave(); Share.stop() }
            else b.setPositiveButton("Room banao") { _, _ ->
                val code = (1..8).map { "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"[java.security.SecureRandom().nextInt(32)] }.joinToString("")
                Party.start(code, true) { toast(it) }
                if (page.startsWith("content:") && Share.serve(this, page).isEmpty()) toast("Phone ki video ke liye sabko same Wi-Fi ya hotspot par hona chahiye")
                toast("Room code: $code (button dabakar copy karo)")
            }
            b.show()
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; fitsSystemWindows = true; keepScreenOn = true; setBackgroundColor(PAPER)
            addView(LinearLayout(context).apply { addView(quality, cell()); addView(language, cell()); addView(room, cell()) })
            addView(PlayerView(context).apply { player = p; setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS) }, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        Party.onMessage = { receive(it) }
        if (joining) Party.last?.let { receive(it) } else play(intent.getIntExtra("i", 0), 0)
        beat.post(object : Runnable { override fun run() { publish(); beat.postDelayed(this, 2000) } })
    }
    override fun onStop() { super.onStop(); if (::p.isInitialized) { applying = true; p.pause(); applying = false } }
    override fun onDestroy() {
        beat.removeCallbacksAndMessages(null); Party.onMessage = null; Share.stop()
        if (Party.active && !Party.owner) Party.leave()
        if (::p.isInitialized) p.release()
        super.onDestroy()
    }
}
