package app.dl
import android.app.*
import android.content.*
import android.media.*
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.*
import java.net.*
import java.nio.ByteBuffer
import java.util.concurrent.*
import java.util.concurrent.atomic.*
import kotlin.concurrent.thread

object Engine {
    private const val CHUNK = 4L shl 20
    val active = AtomicInteger()

    fun open(url: String, h: Map<String, String>, range: String? = null) =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000; readTimeout = 30000
            h.forEach { setRequestProperty(it.key, it.value) }
            setRequestProperty("Accept-Encoding", "identity")
            range?.let { setRequestProperty("Range", it) }
        }

    /** Multi-connection chunk queue; falls back to one stream if the server has no Range support. */
    fun fetch(url: String, h: Map<String, String>, out: File, progress: (Long, Long) -> Unit) {
        val probe = open(url, h, "bytes=0-0")
        val code = probe.responseCode
        val total = if (code == 206) probe.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: -1L else -1L
        probe.disconnect()
        val done = AtomicLong()
        if (total <= 0) {
            val c = open(url, h)
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            val len = c.contentLengthLong
            c.inputStream.use { i -> out.outputStream().use { o ->
                val b = ByteArray(1 shl 16)
                while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); progress(done.addAndGet(n.toLong()), len) }
            } }
            check(len < 0 || done.get() == len) { "Incomplete download" }
            return
        }
        RandomAccessFile(out, "rw").use { it.setLength(total) }
        val next = AtomicLong()
        val failed = AtomicBoolean()
        val pool = Executors.newFixedThreadPool(8)
        try {
            List(8) { pool.submit {
                RandomAccessFile(out, "rw").use { f ->
                    val b = ByteArray(1 shl 16)
                    while (!failed.get()) {
                        var pos = next.getAndAdd(CHUNK)
                        if (pos >= total) break
                        val end = minOf(pos + CHUNK, total) - 1
                        var tries = 0
                        while (pos <= end && !failed.get()) try {
                            val c = open(url, h, "bytes=$pos-$end")
                            if (c.responseCode != 206) {
                                if (c.responseCode == 429) Thread.sleep((c.getHeaderFieldInt("Retry-After", 5).coerceIn(1, 60)) * 1000L)
                                throw IOException("HTTP ${c.responseCode}")
                            }
                            c.inputStream.use { i ->
                                while (pos <= end) {
                                    val n = i.read(b, 0, minOf(b.size.toLong(), end - pos + 1).toInt())
                                    if (n < 0) break
                                    f.seek(pos); f.write(b, 0, n); pos += n
                                    progress(done.addAndGet(n.toLong()), total)
                                }
                            }
                            if (pos <= end) throw IOException("Connection closed early")
                        } catch (e: Exception) {
                            if (++tries > 5) { failed.set(true); throw e }
                            Thread.sleep(1000L * tries)
                        }
                    }
                }
            } }.forEach { it.get() }
        } finally { failed.set(true); pool.shutdown(); pool.awaitTermination(1, TimeUnit.MINUTES) }
    }

    @Suppress("DEPRECATION")
    fun builder(c: Context) = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, "dl") else Notification.Builder(c)

    private fun start(c: Context, i: Intent) { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) }

    @Suppress("DEPRECATION")
    private fun save(c: Context, src: File, name: String, mime: String): Uri {
        if (Build.VERSION.SDK_INT >= 29) {
            val cr = c.contentResolver
            val v = ContentValues().apply { put("_display_name", name); put("mime_type", mime); put("is_pending", 1) }
            val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
            try {
                cr.openOutputStream(uri)!!.use { o -> src.inputStream().use { it.copyTo(o, 1 shl 20) } }
                cr.update(uri, ContentValues().apply { put("is_pending", 0) }, null, null)
            } catch (e: Exception) { cr.delete(uri, null, null); throw e }
            return uri
        }
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
        var f = File(dir, name)
        if (f.exists()) f = File(dir, "${System.currentTimeMillis()}-$name")
        src.copyTo(f)
        MediaScannerConnection.scanFile(c, arrayOf(f.path), arrayOf(mime), null)
        return androidx.core.content.FileProvider.getUriForFile(c, "${c.packageName}.files", f)
    }

    private fun mux(video: File, audio: File, out: File, webm: Boolean) {
        val m = MediaMuxer(out.path, if (webm) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val src = listOf(video, audio).map { f -> MediaExtractor().apply { setDataSource(f.path); selectTrack(0) } }
        try {
            val ids = src.map { m.addTrack(it.getTrackFormat(0)) }
            m.start()
            val buf = ByteBuffer.allocate(8 shl 20)
            val info = MediaCodec.BufferInfo()
            src.forEachIndexed { k, x ->
                while (true) {
                    val n = x.readSampleData(buf, 0)
                    if (n < 0) break
                    val key = if (x.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    info.set(0, n, x.sampleTime, key)
                    m.writeSampleData(ids[k], buf, info)
                    x.advance()
                }
            }
            m.stop()
        } finally { src.forEach { it.release() }; m.release() }
    }

    fun download(ctx: Context, name: String, url: String, h: Map<String, String>, audio: String? = null, onSaved: (Uri) -> Unit = {}) {
        val app = ctx.applicationContext
        val nm = app.getSystemService(NotificationManager::class.java)
        val id = (System.nanoTime() % 100000).toInt() + 2
        fun note(text: String, pct: Int = -1) = nm.notify(id, builder(app)
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(name).setContentText(text)
            .setOnlyAlertOnce(true).apply { if (pct >= 0) setProgress(100, pct, false) }.build())
        val service = Intent(app, Keep::class.java)
        active.incrementAndGet()
        start(app, service)
        thread {
            val tmp = List(3) { File(app.cacheDir, "$id.$it") }
            try {
                var last = 0L
                val p = { d: Long, t: Long ->
                    val now = SystemClock.elapsedRealtime()
                    if (now - last > 700) { last = now; note("${d shr 20} MB", if (t > 0) (d * 100 / t).toInt() else -1) }
                }
                fetch(url, h, tmp[0], p)
                var result = tmp[0]
                if (audio != null) { fetch(audio, h, tmp[1], p); note("Merging…"); mux(tmp[0], tmp[1], tmp[2], name.endsWith(".webm")); result = tmp[2] }
                val mime = if (name.endsWith(".apk")) "application/vnd.android.package-archive"
                    else MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.').lowercase()) ?: "application/octet-stream"
                val uri = save(app, result, name, mime)
                note("Saved in Downloads"); onSaved(uri)
            } catch (e: Exception) { note("Failed: ${e.cause?.message ?: e.message}") }
            finally { tmp.forEach { it.delete() }; active.decrementAndGet(); start(app, service) }
        }
    }
}

class Keep : Service() {
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, f: Int, s: Int): Int {
        startForeground(1, Engine.builder(this).setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("FastDL working").build())
        if (Engine.active.get() == 0) stopSelf()
        return START_NOT_STICKY
    }
}
