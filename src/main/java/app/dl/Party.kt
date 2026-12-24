package app.dl
import android.os.*
import org.eclipse.paho.client.mqttv3.*
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONObject
import java.util.concurrent.Executors

/** Watch party over a public MQTT relay. Only the link and timeline travel; every phone streams for itself. */
object Party {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var client: MqttClient? = null
    var code = ""; var owner = false; var name = "Dost"
    var onMessage: ((JSONObject) -> Unit)? = null
    var last: JSONObject? = null
    val active get() = code.isNotEmpty()

    fun start(room: String, isOwner: Boolean, fail: (String) -> Unit) {
        leave(); code = room; owner = isOwner
        io.execute {
            try {
                val c = MqttClient("ssl://broker.hivemq.com:8883", MqttClient.generateClientId(), MemoryPersistence())
                val listen = "fastdl/$room/" + if (isOwner) "cmd" else "state"
                c.setCallback(object : MqttCallbackExtended {
                    override fun connectComplete(again: Boolean, uri: String) { if (again) io.execute { runCatching { c.subscribe(listen) } } }
                    override fun connectionLost(e: Throwable?) {}
                    override fun deliveryComplete(t: IMqttDeliveryToken?) {}
                    override fun messageArrived(topic: String, m: MqttMessage) {
                        val j = runCatching { JSONObject(String(m.payload)) }.getOrNull() ?: return
                        main.post { if (code == room) { last = j; onMessage?.invoke(j) } }
                    }
                })
                c.connect(MqttConnectOptions().apply { isAutomaticReconnect = true; connectionTimeout = 10 })
                c.subscribe(listen); client = c
                if (!isOwner) main.post { send(JSONObject().put("hello", true)) }
            } catch (e: Exception) { main.post { leave(); fail(e.message ?: "Connect nahi hua") } }
        }
    }

    fun send(j: JSONObject) {
        val topic = "fastdl/$code/" + if (owner) "state" else "cmd"
        val keep = owner
        j.put("by", name)
        io.execute { runCatching { client?.publish(topic, j.toString().toByteArray(), 0, keep) } }
    }

    fun leave() {
        val c = client; val topic = "fastdl/$code/state"; val wasOwner = owner
        client = null; code = ""; owner = false; last = null
        io.execute { runCatching { if (wasOwner) c?.publish(topic, ByteArray(0), 0, true); c?.disconnect() } }
    }
}
