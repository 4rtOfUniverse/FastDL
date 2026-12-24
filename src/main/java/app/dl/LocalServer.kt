package app.dl
import android.content.Context
import android.net.Uri
import java.io.FileInputStream
import java.net.*
import kotlin.concurrent.thread

/** Serves one picked video, with Range support, to phones on the same Wi-Fi / hotspot. */
class LocalServer(private val app: Context, private val uri: Uri) {
    private val server = ServerSocket(0)
    private val token = java.util.UUID.randomUUID().toString()

    fun url(): String? {
        val nets = NetworkInterface.getNetworkInterfaces().toList().filter { n ->
            n.isUp && !n.isLoopback && listOf("wlan", "ap", "swlan", "softap", "eth").any { n.name.startsWith(it) }
        }
        val ip = nets.flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress } ?: return null
        return "http://${ip.hostAddress}:${server.localPort}/local/$token/video"
    }

    init {
        thread { while (!server.isClosed) runCatching { val s = server.accept(); thread { runCatching { serve(s) } } } }
    }

    private fun serve(s: Socket) = s.use {
        s.soTimeout = 30000
        val input = s.getInputStream().bufferedReader()
        val first = input.readLine() ?: return@use
        var range: String? = null
        while (true) {
            val line = input.readLine()
            if (line.isNullOrEmpty()) break
            if (line.startsWith("Range:", true)) range = line.substringAfter('=').trim()
        }
        val out = s.getOutputStream()
        fun head(x: String) = out.write("HTTP/1.1 $x\r\nConnection: close\r\n\r\n".toByteArray())
        if (token !in first) return@use head("404 Not Found")
        app.contentResolver.openFileDescriptor(uri, "r")!!.use { fd ->
            val size = fd.statSize
            val start = range?.substringBefore('-')?.toLongOrNull() ?: 0L
            val end = minOf(range?.substringAfter('-')?.toLongOrNull() ?: (size - 1), size - 1)
            if (start < 0 || start > end) return@use head("416 Range Not Satisfiable")
            val status = if (range == null) "200 OK" else "206 Partial Content\r\nContent-Range: bytes $start-$end/$size"
            head("$status\r\nContent-Type: application/octet-stream\r\nAccept-Ranges: bytes\r\nContent-Length: ${end - start + 1}")
            if (first.startsWith("HEAD")) return@use
            FileInputStream(fd.fileDescriptor).use { file ->
                file.channel.position(start)
                val buf = ByteArray(1 shl 16)
                var left = end - start + 1
                while (left > 0) {
                    val n = file.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n); left -= n
                }
            }
        }
    }

    fun close() = server.close()
}
