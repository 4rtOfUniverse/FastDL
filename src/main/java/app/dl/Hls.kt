package app.dl
import android.app.*
import java.io.File
import java.net.URL
import java.util.concurrent.*
import javax.crypto.Cipher
import javax.crypto.spec.*
import kotlin.concurrent.thread

object Hls {
    private class Seg(val url: String, val key: String?, val iv: ByteArray)
    private fun get(u: String, h: Map<String, String>) = Engine.open(u, h).run {
        check(responseCode in 200..299) { "HTTP $responseCode" }; inputStream.use { it.readBytes() }
    }
    private fun attr(l: String, k: String) = Regex("[:,]$k=(\"[^\"]*\"|[^,]*)").find(l)?.groupValues?.get(1)?.trim('"')
    private fun abs(base: String, u: String) = URL(URL(base), u).toString()

    /** (height or bitrate, video playlist, separate audio playlist) from a master playlist, best first. */
    private fun variants(url: String, lines: List<String>): List<Triple<Int, String, String?>> {
        val audio = lines.filter { it.startsWith("#EXT-X-MEDIA:") && attr(it, "TYPE") == "AUDIO" && attr(it, "URI") != null }
        return lines.indices.filter { lines[it].startsWith("#EXT-X-STREAM-INF") }.mapNotNull { i ->
            val l = lines[i]
            val next = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: return@mapNotNull null
            val size = attr(l, "RESOLUTION")?.substringAfter('x')?.toIntOrNull() ?: ((attr(l, "BANDWIDTH")?.toIntOrNull() ?: 0) / 1000)
            val group = audio.filter { attr(it, "GROUP-ID") == attr(l, "AUDIO") }.sortedByDescending { attr(it, "DEFAULT") == "YES" }.take(8)
                .joinToString("\n") { abs(url, attr(it, "URI")!!) + "#hls\t" + (attr(it, "LANGUAGE") ?: attr(it, "NAME") ?: "und") }.ifEmpty { null }
            Triple(size, abs(url, next), group)
        }.sortedByDescending { it.first }.distinctBy { it.first }
    }

    fun pick(a: Activity, title: String, q: Q) = thread {
        try {
            val list = variants(q.url, String(get(q.url, q.h)).lines()).ifEmpty { listOf(Triple(0, q.url, null)) }
            a.runOnUiThread {
                AlertDialog.Builder(a).setTitle("Quality chuno").setItems(list.map { if (it.first > 0) "${it.first}p" else "Original" }.toTypedArray()) { _, i ->
                    val v = list[i]
                    thread {
                        val mp4 = v.third != null || runCatching { "#EXT-X-MAP" in String(get(v.second, q.h)) }.getOrDefault(false)
                        a.runOnUiThread { Engine.download(a, "$title-${v.first}.${if (mp4) "mp4" else "ts"}", v.second + "#hls", q.h, v.third) }
                    }
                }.show()
            }
        } catch (e: Exception) { a.runOnUiThread { android.widget.Toast.makeText(a, "Stream error: ${e.message}", android.widget.Toast.LENGTH_LONG).show() } }
    }

    fun fetch(t: Task, url: String, out: File) {
        val lines = String(get(url, t.h)).lines().map { it.trim() }
        variants(url, lines).firstOrNull()?.let { return fetch(t, it.second, out) }
        check("#EXT-X-ENDLIST" in lines) { "Live stream download nahi hoti" }
        var seq = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }?.substringAfter(':')?.toLong() ?: 0L
        var key: String? = null
        var iv: String? = null
        var init: String? = null
        val segs = mutableListOf<Seg>()
        for (l in lines) when {
            l.startsWith("#EXT-X-BYTERANGE") -> error("Byte-range stream abhi support nahi")
            l.startsWith("#EXT-X-KEY") -> {
                val m = attr(l, "METHOD")
                check(m == "NONE" || (m == "AES-128" && attr(l, "KEYFORMAT").let { it == null || it == "identity" })) { "Protected (DRM) stream" }
                key = if (m == "NONE") null else abs(url, attr(l, "URI")!!); iv = attr(l, "IV")
            }
            l.startsWith("#EXT-X-MAP") -> init = abs(url, attr(l, "URI")!!)
            l.isNotEmpty() && !l.startsWith("#") -> {
                val hex = iv?.drop(2)?.padStart(32, '0') ?: "%032x".format(seq)
                segs.add(Seg(abs(url, l), key, ByteArray(16) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() })); seq++
            }
        }
        check(segs.isNotEmpty()) { "Stream khali hai" }
        val dir = File(out.path + ".d").apply { mkdirs() }
        val keys = ConcurrentHashMap<String, ByteArray>()
        val have = dir.listFiles()?.filter { !it.name.endsWith("t") } ?: emptyList()
        t.done.set(have.sumOf { it.length() })
        val count = java.util.concurrent.atomic.AtomicInteger(have.size)
        val pool = Executors.newFixedThreadPool(8)
        try {
            segs.mapIndexed { i, s -> pool.submit {
                val f = File(dir, "$i")
                if (f.exists() || t.stop) return@submit
                var tries = 0
                while (true) try {
                    var b = get(s.url, t.h)
                    s.key?.let { k ->
                        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
                        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(keys.getOrPut(k) { get(k, t.h) }, "AES"), IvParameterSpec(s.iv))
                        b = c.doFinal(b)
                    }
                    File(dir, "$i.t").apply { writeBytes(b); renameTo(f) }
                    val all = t.done.addAndGet(b.size.toLong())
                    t.total = all * segs.size / count.incrementAndGet()
                    break
                } catch (e: Exception) { if (++tries > 4 || t.stop) throw e; Thread.sleep(1000L * tries) }
            } }.forEach { it.get() }
        } finally { pool.shutdownNow(); pool.awaitTermination(1, TimeUnit.MINUTES) }
        check(!t.stop) { "Paused" }
        out.outputStream().use { o ->
            init?.let { o.write(get(it, t.h)) }
            segs.indices.forEach { i -> File(dir, "$i").inputStream().use { it.copyTo(o) } }
        }
        dir.deleteRecursively()
    }
}
