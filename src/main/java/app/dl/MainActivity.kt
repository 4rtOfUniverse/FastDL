package app.dl
import android.app.*
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.webkit.*
import android.widget.*
import com.yausername.youtubedl_android.*
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.concurrent.thread

class Q(val label: String, val url: String, val audio: String?, val ext: String, val h: Map<String, String>, val save: Boolean = true)

class MainActivity : Activity() {
    private lateinit var box: EditText
    private lateinit var web: WebView
    private var ready = false
    @Volatile private var ads = emptySet<String>()

    @Synchronized private fun prepare() {
        if (ready) return
        YoutubeDL.getInstance().init(applicationContext)
        runCatching { YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE) }
        ready = true
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        if (android.os.Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("dl", "Downloads", NotificationManager.IMPORTANCE_LOW))
        requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS", "android.permission.WRITE_EXTERNAL_STORAGE"), 1)
        thread { runCatching { ads = assets.open("hosts").bufferedReader().readLines().filter { it.startsWith("0.0.0.0 ") }.map { it.split(' ')[1] }.toHashSet() } }
        thread { runCatching { prepare() } }
        web = WebView(this).apply {
            visibility = View.GONE
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                    var host = r.url.host ?: return null
                    while ('.' in host) {
                        if (host in ads) return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        host = host.substringAfter('.')
                    }
                    return null
                }
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme?.startsWith("http") != true
                override fun doUpdateVisitedHistory(v: WebView, u: String, reload: Boolean) { box.setText(u) }
            }
            setDownloadListener { u, ua, cd, mime, _ ->
                if (u.startsWith("http")) confirm(URLUtil.guessFileName(u, cd, mime), u, headers(u, ua))
            }
        }
        box = EditText(this).apply { hint = "Link paste karo ya website likho"; setSingleLine(); background = card("#FFFDF7"); setPadding(36, 36, 36, 36) }
        val row = LinearLayout(this).apply {
            addView(tile("⚡ Direct Link", "#FFD6A5") { analyze(address()) }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(8, 16, 8, 16) })
            addView(tile("🌐 Browser", "#BDE0FE") { browse(address()) }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(8, 16, 8, 16) })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#F1EBDD")); setPadding(24, 24, 24, 24); fitsSystemWindows = true
            addView(box); addView(row); addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { t -> Regex("https?://\\S+").find(t)?.let { box.setText(it.value); analyze(it.value) } }
        checkUpdate()
    }

    private fun card(c: String) = GradientDrawable().apply { setColor(Color.parseColor(c)); cornerRadius = 48f; setStroke(3, Color.WHITE) }
    private fun tile(t: String, c: String, go: () -> Unit) = Button(this).apply { text = t; isAllCaps = false; background = card(c); elevation = 12f; setPadding(24, 48, 24, 48); setOnClickListener { go() } }
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
    private fun address(): String {
        val t = box.text.toString().trim()
        return when {
            t.startsWith("http") -> t
            '.' in t && ' ' !in t -> "https://$t"
            else -> "https://duckduckgo.com/?q=" + android.net.Uri.encode(t)
        }
    }
    private fun headers(u: String, ua: String) = buildMap { put("User-Agent", ua); CookieManager.getInstance().getCookie(u)?.let { put("Cookie", it) } }
    private fun browse(u: String) { web.visibility = View.VISIBLE; if (web.url != u) web.loadUrl(u) }
    @Deprecated("") override fun onBackPressed() { if (web.canGoBack()) web.goBack() else if (web.visibility == View.VISIBLE) web.visibility = View.GONE else super.onBackPressed() }

    private fun confirm(name: String, u: String, h: Map<String, String>) {
        AlertDialog.Builder(this).setTitle(name).setPositiveButton("Download") { _, _ -> Engine.download(this, name, u, h) }.setNegativeButton("Cancel", null).show()
    }

    private fun analyze(u: String) {
        toast("Fetch ho raha hai…")
        val h = headers(u, WebSettings.getDefaultUserAgent(this))
        thread {
            try {
                val c = Engine.open(u, h, "bytes=0-0")
                val type = c.contentType ?: ""; val code = c.responseCode
                val name = URLUtil.guessFileName(c.url.toString(), c.getHeaderField("Content-Disposition"), type.substringBefore(';'))
                c.disconnect()
                if (code in 200..299 && "text/html" !in type && "mpegurl" !in type.lowercase() && "dash+xml" !in type) runOnUiThread {
                    if (type.startsWith("video") || type.startsWith("audio"))
                        choose(name.substringBeforeLast('.'), listOf(Q("File", u, null, name.substringAfterLast('.'), h)))
                    else confirm(name, u, h)
                } else {
                    prepare()
                    val r = YoutubeDLRequest(u).addOption("-J").addOption("--no-playlist")
                    val (title, list) = parse(JSONObject(YoutubeDL.getInstance().execute(r).out))
                    check(list.isNotEmpty())
                    runOnUiThread { choose(title, list) }
                }
            } catch (e: Exception) { runOnUiThread { toast("Video nahi mila, browser khol raha hoon"); browse(u) } }
        }
    }

    private fun parse(j: JSONObject): Pair<String, List<Q>> {
        val title = j.optString("title", "video").replace(Regex("[\\\\/:*?\"<>|\\n]"), "_").take(80)
        fun JSONObject.s(k: String) = if (isNull(k)) "" else optString(k)
        fun JSONObject.h() = optJSONObject("http_headers")?.let { o -> o.keys().asSequence().associateWith { o.getString(it) } } ?: emptyMap()
        val a = j.optJSONArray("formats")
        val all = if (a == null) listOf(j) else (0 until a.length()).map { a.getJSONObject(it) }
        val ok = all.filter { it.s("url").startsWith("http") && it.s("protocol") in listOf("", "http", "https") && it.s("ext") != "mhtml" }
        val audios = ok.filter { it.s("vcodec") == "none" && it.s("acodec") != "none" }.sortedByDescending { it.optDouble("abr", 0.0) }
        val out = mutableListOf<Q>()
        all.firstOrNull { it.s("protocol").startsWith("m3u8") && it.s("manifest_url").isNotEmpty() }
            ?.let { out += Q("Auto (sirf play)", it.s("manifest_url"), null, "m3u8", it.h(), false) }
        val seen = mutableSetOf<Int>()
        ok.filter { it.s("vcodec") != "none" }.sortedByDescending { it.optInt("height") * 10 + if (it.s("acodec") != "none") 1 else 0 }.forEach { f ->
            val height = f.optInt("height"); val ext = f.s("ext"); val v = f.s("vcodec")
            var audio: String? = null
            if (f.s("acodec") == "none") {
                if (!(ext == "mp4" && v.startsWith("avc")) && !(ext == "webm" && v.startsWith("vp"))) return@forEach
                audio = audios.firstOrNull { it.s("ext") == if (ext == "mp4") "m4a" else "webm" }?.s("url") ?: return@forEach
            }
            if (seen.add(height)) out += Q(if (height > 0) "${height}p $ext" else "Video $ext", f.s("url"), audio, ext, f.h())
        }
        audios.distinctBy { it.s("ext") }.forEach { out += Q("Sirf Audio ${it.s("ext")}", it.s("url"), null, it.s("ext"), it.h()) }
        return title to out
    }

    private fun choose(title: String, list: List<Q>) {
        AlertDialog.Builder(this).setTitle(title).setItems(list.map { it.label }.toTypedArray()) { _, i ->
            val q = list[i]
            AlertDialog.Builder(this).setTitle(q.label)
                .setNeutralButton("▶ Play") { _, _ -> PlayerActivity.list = list; startActivity(Intent(this, PlayerActivity::class.java).putExtra("i", i)) }
                .apply { if (q.save) setPositiveButton("⬇ Download") { _, _ -> Engine.download(this@MainActivity, "$title.${q.ext}", q.url, q.h, q.audio) } }
                .show()
        }.show()
    }

    private fun checkUpdate() = thread {
        runCatching {
            val j = JSONObject(Engine.open("https://api.github.com/repos/${BuildConfig.REPO}/releases/latest", mapOf("User-Agent" to "FastDL")).inputStream.bufferedReader().readText())
            val v = j.getString("tag_name").removePrefix("v").toInt()
            val apk = j.getJSONArray("assets").getJSONObject(0).getString("browser_download_url")
            if (v > BuildConfig.VERSION_CODE) runOnUiThread {
                AlertDialog.Builder(this).setTitle("Naya update v$v").setPositiveButton("Download") { _, _ ->
                    Engine.download(this, "FastDL-$v.apk", apk, emptyMap()) { uri -> runOnUiThread {
                        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    } }
                }.setNegativeButton("Baad mein", null).show()
            }
        }
    }
}
