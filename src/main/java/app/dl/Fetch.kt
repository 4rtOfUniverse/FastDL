package app.dl
import android.app.*
import android.content.*
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.webkit.*
import android.widget.*
import com.yausername.youtubedl_android.*
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

class Q(val label: String, val url: String, val audio: String?, val ext: String, val h: Map<String, String>, val save: Boolean = true)

val PAPER = Color.parseColor("#F1EBDD")
fun Context.box(c: String) = GradientDrawable().apply { setColor(Color.parseColor(c)); cornerRadius = 20 * resources.displayMetrics.density; setStroke(3, Color.WHITE) }
fun Context.dp(n: Int) = (n * resources.displayMetrics.density).toInt()
fun Context.text(t: String, size: Float, bold: Boolean = false) = TextView(this).apply { text = t; textSize = size; setTextColor(Color.parseColor("#2B2B2B")); if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD }
fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(16)) }
fun Context.gap() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
fun Context.input(h: String) = EditText(this).apply { hint = h; setSingleLine(); background = box("#FFFDF7"); setTextColor(Color.BLACK); setHintTextColor(Color.GRAY); setPadding(dp(16), dp(16), dp(16), dp(16)); layoutParams = gap() }
fun Context.card(title: String, sub: String, color: String, go: () -> Unit) = column().apply {
    background = box(color); elevation = dp(4).toFloat(); layoutParams = gap()
    addView(text(title, 19f, true)); if (sub.isNotEmpty()) addView(text(sub, 13f))
    setOnClickListener { go() }
}

object Fetch {
    private var ready = false
    private var updated = false
    private val cache = HashMap<String, Pair<String, List<Q>>>()

    @Synchronized private fun init(c: Context) { if (!ready) { YoutubeDL.getInstance().init(c); ready = true } }
    @Synchronized private fun update(c: Context) {
        if (updated) return
        runCatching { YoutubeDL.getInstance().updateYoutubeDL(c, YoutubeDL.UpdateChannel.NIGHTLY); updated = true }.onFailure { Log.e("FastDL", "update", it) }
    }
    fun warm(c: Context) = thread { runCatching { init(c); update(c) } }

    private fun extract(c: Context, u: String): Pair<String, List<Q>> {
        val r = YoutubeDLRequest(u).addOption("-J").addOption("--no-playlist").addOption("--socket-timeout", "15")
        val js = File(c.applicationInfo.nativeLibraryDir, "libqjs.so")
        if (js.exists()) r.addOption("--js-runtimes", "quickjs:${js.path}")
        return parse(JSONObject(YoutubeDL.getInstance().execute(r).out)).also { check(it.second.isNotEmpty()) { "Koi downloadable format nahi mila" } }
    }

    fun run(a: Activity, u: String) {
        cache[u]?.let { return choose(a, it.first, it.second) }
        val msg = a.text("Link check ho raha hai…", 16f).apply { setPadding(a.dp(24), a.dp(24), a.dp(24), a.dp(24)) }
        var cancelled = false
        val wait = AlertDialog.Builder(a).setView(msg).setNegativeButton("Cancel") { _, _ -> cancelled = true }.setCancelable(false).show()
        val h = buildMap { put("User-Agent", WebSettings.getDefaultUserAgent(a)); CookieManager.getInstance().getCookie(u)?.let { put("Cookie", it) } }
        fun ui(f: () -> Unit) = a.runOnUiThread { if (!cancelled && !a.isDestroyed) f() }
        thread {
            try {
                val site = listOf("youtu", "instagram.", "facebook.", "fb.watch").any { it in (android.net.Uri.parse(u).host ?: "") }
                if (!site) {
                    val c = Engine.open(u, h, "bytes=0-0")
                    val type = (c.contentType ?: "").lowercase(); val code = c.responseCode
                    val name = URLUtil.guessFileName(c.url.toString(), c.getHeaderField("Content-Disposition"), type.substringBefore(';'))
                    c.disconnect()
                    if (code in 200..299 && listOf("text/html", "mpegurl", "dash+xml").none { it in type }) {
                        ui { wait.dismiss(); choose(a, name.substringBeforeLast('.'), listOf(Q("File: $name", u, null, name.substringAfterLast('.'), h))) }
                        return@thread
                    }
                }
                ui { msg.text = "Video ki qualities nikal rahe hain…\nPehli baar thoda time lagta hai" }
                val app = a.applicationContext
                init(app)
                val res = try { extract(app, u) } catch (e: Exception) { ui { msg.text = "Engine update karke dobara try…" }; update(app); extract(app, u) }
                ui { cache[u] = res; wait.dismiss(); choose(a, res.first, res.second) }
            } catch (e: Exception) {
                Log.e("FastDL", u, e)
                val why = e.message?.substringAfter("ERROR:")?.take(600) ?: e.toString()
                ui {
                    wait.dismiss()
                    AlertDialog.Builder(a).setTitle("Fetch nahi hua").setMessage(why)
                        .setPositiveButton("Error copy karo") { _, _ -> a.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("error", why)) }
                        .setNeutralButton("Browser me kholo") { _, _ -> a.startActivity(Intent(a, BrowserActivity::class.java).putExtra("u", u)) }.show()
                }
            }
        }
    }

    private fun parse(j: JSONObject): Pair<String, List<Q>> {
        val title = j.optString("title", "video").replace(Regex("[\\\\/:*?\"<>|\\n]"), "_").take(80)
        fun JSONObject.s(k: String) = if (isNull(k)) "" else optString(k)
        fun JSONObject.h() = optJSONObject("http_headers")?.let { o -> o.keys().asSequence().associateWith { o.getString(it) } } ?: emptyMap()
        fun JSONObject.mb() = optLong("filesize", optLong("filesize_approx")).let { if (it > 0) "  •  ${it shr 20} MB" else "" }
        val a = j.optJSONArray("formats")
        val all = if (a == null) listOf(j) else (0 until a.length()).map { a.getJSONObject(it) }
        val ok = all.filter { it.s("url").startsWith("http") && it.s("protocol") in listOf("", "http", "https") && it.s("ext") != "mhtml" }
        val audios = ok.filter { it.s("vcodec") == "none" && it.s("acodec") != "none" }.sortedByDescending { it.optDouble("abr", 0.0) }
        val out = mutableListOf<Q>()
        val seen = mutableSetOf<Int>()
        ok.filter { it.s("vcodec") != "none" }.sortedByDescending { it.optInt("height") * 10 + if (it.s("acodec") != "none") 1 else 0 }.forEach { f ->
            val height = f.optInt("height"); val ext = f.s("ext"); val v = f.s("vcodec")
            var audio: String? = null
            if (f.s("acodec") == "none") {
                if (!(ext == "mp4" && v.startsWith("avc")) && !(ext == "webm" && v.startsWith("vp"))) return@forEach
                audio = audios.firstOrNull { it.s("ext") == if (ext == "mp4") "m4a" else "webm" }?.s("url") ?: return@forEach
            }
            if (seen.add(height)) out += Q("🎬  ${if (height > 0) "${height}p" else "Video"}  $ext${f.mb()}", f.s("url"), audio, ext, f.h())
        }
        audios.distinctBy { it.s("ext") }.forEach { out += Q("🎵  Audio ${it.s("ext")}${it.mb()}", it.s("url"), null, it.s("ext"), it.h()) }
        all.firstOrNull { it.s("protocol").startsWith("m3u8") && it.s("manifest_url").isNotEmpty() }
            ?.let { out += Q("▶  Auto quality (sirf play)", it.s("manifest_url"), null, "m3u8", it.h(), false) }
        return title to out
    }

    private fun choose(a: Activity, title: String, list: List<Q>) {
        AlertDialog.Builder(a).setTitle(title).setItems(list.map { it.label }.toTypedArray()) { _, i ->
            val q = list[i]
            AlertDialog.Builder(a).setTitle(q.label)
                .setNeutralButton("▶ Play") { _, _ -> PlayerActivity.list = list; a.startActivity(Intent(a, PlayerActivity::class.java).putExtra("i", i)) }
                .apply { if (q.save) setPositiveButton("⬇ Download") { _, _ -> Engine.download(a, "$title.${q.ext}", q.url, q.h, q.audio) } }
                .show()
        }.show()
    }
}
