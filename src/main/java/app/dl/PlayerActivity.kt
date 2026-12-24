package app.dl
import android.app.*
import android.os.Bundle
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.*
import androidx.media3.ui.PlayerView

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerActivity : Activity() {
    companion object { var list = listOf<Q>() }
    private var player: ExoPlayer? = null

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        if (list.isEmpty()) return finish()
        val p = ExoPlayer.Builder(this).build().also { player = it }
        p.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                Toast.makeText(this@PlayerActivity, "Play nahi hua: ${error.errorCodeName}", Toast.LENGTH_LONG).show()
            }
        })
        fun source(q: Q): MediaSource {
            val f = DefaultMediaSourceFactory(DefaultHttpDataSource.Factory().setDefaultRequestProperties(q.h).setAllowCrossProtocolRedirects(true))
            val v = f.createMediaSource(MediaItem.fromUri(q.url))
            return q.audio?.let { MergingMediaSource(v, f.createMediaSource(MediaItem.fromUri(it))) } ?: v
        }
        fun play(i: Int, at: Long) { p.setMediaSource(source(list[i]), at); p.prepare(); p.play() }
        val quality = Button(this).apply { text = "Quality"; setOnClickListener {
            AlertDialog.Builder(context).setItems(list.map { it.label }.toTypedArray()) { _, i -> play(i, p.currentPosition) }.show()
        } }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; fitsSystemWindows = true; keepScreenOn = true
            addView(quality)
            addView(PlayerView(context).apply { player = p }, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        play(intent.getIntExtra("i", 0), 0)
    }
    override fun onStop() { super.onStop(); player?.pause() }
    override fun onDestroy() { player?.release(); super.onDestroy() }
}
