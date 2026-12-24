package app.dl
import java.io.*
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

/** Tiny MQTT client on a public broker: "s" is the owner's retained state, "c" carries guest commands. */
class Room(code: String, private val listen: String, private val got: (String) -> Unit) {
    private val base = "fastdl/party/$code/"
    @Volatile private var closed = false
    @Volatile private var out: OutputStream? = null
    private val queue = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun str(s: String) = s.toByteArray().let { byteArrayOf((it.size shr 8).toByte(), it.size.toByte()) + it }
    private fun write(type: Int, body: ByteArray) {
        val o = out ?: return
        val p = ByteArrayOutputStream(); p.write(type)
        var n = body.size
        do { val b = n % 128; n /= 128; p.write(if (n > 0) b or 128 else b) } while (n > 0)
        p.write(body); o.write(p.toByteArray()); o.flush()
    }
    private fun post(type: Int, body: ByteArray) { if (!queue.isShutdown) queue.execute { runCatching { write(type, body) } } }
    fun send(topic: String, msg: String, keep: Boolean = false) = post(if (keep) 0x31 else 0x30, str(base + topic) + msg.toByteArray())

    init {
        thread {
            while (!closed) {
                runCatching {
                    (SSLSocketFactory.getDefault().createSocket("broker.hivemq.com", 8883) as SSLSocket).use { s ->
                        s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                        s.soTimeout = 45000
                        out = s.outputStream
                        post(0x10, str("MQTT") + byteArrayOf(4, 2, 0, 30) + str("fd" + System.nanoTime().toString(36)))
                        post(0x82, byteArrayOf(0, 1) + str(base + listen) + byteArrayOf(0))
                        val i = DataInputStream(s.inputStream)
                        while (!closed) {
                            val type = i.readUnsignedByte()
                            var len = 0; var shift = 0
                            do { val b = i.readUnsignedByte(); len += (b and 127) shl shift; shift += 7 } while (b and 128 != 0)
                            check(len < 65536)
                            val body = ByteArray(len).also { i.readFully(it) }
                            if (type shr 4 == 3) {
                                val skip = 2 + ((body[0].toInt() and 255) shl 8) + (body[1].toInt() and 255)
                                got(String(body, skip, len - skip))
                            }
                        }
                    }
                }
                out = null
                if (!closed) Thread.sleep(2000)
            }
        }
        thread { while (!closed) { Thread.sleep(20000); post(0xC0, ByteArray(0)) } }
    }
    fun close() { closed = true; post(0xE0, ByteArray(0)); queue.shutdown() }
}
