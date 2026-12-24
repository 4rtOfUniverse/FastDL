package app.dl
import android.app.*
import android.content.Intent
import android.os.*
import android.view.View
import android.webkit.*
import android.widget.*
import java.io.ByteArrayInputStream
import kotlin.concurrent.thread

class BrowserActivity : Activity() {
    private lateinit var web: WebView
    private var full: View? = null
    private var page = ""
    private val found = java.util.concurrent.CopyOnWriteArrayList<Q>()
    private lateinit var label: TextView
    private val later = Handler(Looper.getMainLooper())

    private fun onPage(u: String) {
        if (u == page) return
        page = u; found.clear(); later.removeCallbacksAndMessages(null)
        label.text = "⬇  Is page ka video download karo"
        if (Fetch.isVideo(u)) later.postDelayed({
            label.text = "⏳  Qualities la rahe hain…"
            val job = Fetch.load(applicationContext, u)
            thread {
                val ok = runCatching { job.get() }.isSuccess
                runOnUiThread { if (page == u) label.text = if (ok) "✅  Qualities ready, tap karo" else "⚠  Fetch nahi hua, tap karke error dekho" }
            }
        }, 800)
    }

    private fun sniff(r: WebResourceRequest) {
        val ext = r.url.path?.substringAfterLast('.', "")?.lowercase() ?: return
        if (ext !in listOf("mp4", "webm", "m4a", "mp3", "m3u8", "mpd") || r.url.scheme?.startsWith("http") != true) return
        val u = r.url.toString().replace(Regex("&(bytestart|byteend)=\\d+"), "")
        if (found.size >= 30 || found.any { it.url == u }) return
        val h = HashMap(r.requestHeaders).apply { remove("Range"); CookieManager.getInstance().getCookie(u)?.let { put("Cookie", it) } }
        found.add(Q("${if (ext == "m4a" || ext == "mp3") "🎵" else "🎬"}  Media ${found.size + 1}  $ext", u, null, ext, h, ext != "m3u8" && ext != "mpd"))
        runOnUiThread { if (!Fetch.isVideo(page)) label.text = "⬇  ${found.size} media mile, tap karo" }
    }

    private var chrome: WebChromeClient? = null
    @Volatile private var ads = emptySet<String>()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        thread { runCatching { ads = assets.open("hosts").bufferedReader().readLines().filter { it.startsWith("0.0.0.0 ") }.map { it.split(' ')[1] }.toHashSet() } }
        val bar = input("Search ya website")
        web = WebView(this).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                    var host = r.url.host ?: return null
                    while ('.' in host) {
                        if (host in ads) return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        host = host.substringAfter('.')
                    }
                    sniff(r)
                    return null
                }
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme?.startsWith("http") != true
                override fun doUpdateVisitedHistory(v: WebView, u: String, reload: Boolean) { bar.setText(u); onPage(u) }
            }
            setDownloadListener { u, ua, cd, mime, _ ->
                if (!u.startsWith("http")) return@setDownloadListener
                val name = URLUtil.guessFileName(u, cd, mime)
                val h = buildMap { put("User-Agent", ua); CookieManager.getInstance().getCookie(u)?.let { put("Cookie", it) } }
                AlertDialog.Builder(context).setTitle(name).setPositiveButton("Download") { _, _ -> Engine.download(context, name, u, h) }.setNegativeButton("Cancel", null).show()
            }
        }
        val load = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        val client = object : WebChromeClient() {
            private var done: CustomViewCallback? = null
            override fun onProgressChanged(v: WebView, p: Int) { load.progress = p; load.visibility = if (p < 100) View.VISIBLE else View.GONE }
            override fun onShowCustomView(view: View, cb: CustomViewCallback) {
                full = view; done = cb; view.setBackgroundColor(android.graphics.Color.BLACK)
                (window.decorView as FrameLayout).addView(view, FrameLayout.LayoutParams(-1, -1))
            }
            override fun onHideCustomView() {
                full?.let { (window.decorView as FrameLayout).removeView(it) }
                full = null; done?.onCustomViewHidden(); done = null
            }
        }
        chrome = client; web.webChromeClient = client
        bar.setOnEditorActionListener { _, _, _ ->
            val t = bar.text.toString().trim()
            web.loadUrl(if (t.startsWith("http")) t else if ('.' in t && ' ' !in t) "https://$t" else "https://duckduckgo.com/?q=" + android.net.Uri.encode(t))
            true
        }
        bar.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_GO
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; fitsSystemWindows = true; setBackgroundColor(PAPER)
            addView(LinearLayout(context).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                addView(Button(context).apply { text = "✕"; setOnClickListener { finish() } }, LinearLayout.LayoutParams(dp(56), -2))
                addView(bar, LinearLayout.LayoutParams(0, -2, 1f))
            })
            addView(load, LinearLayout.LayoutParams(-1, dp(4)))
            addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(card("⬇  Is page ka video download karo", "", "#FFD6A5") {
                val u = web.url ?: return@card
                if (found.isEmpty() || "youtu" in u || Fetch.ready(u) != null) Fetch.run(this@BrowserActivity, u)
                else Fetch.choose(this@BrowserActivity, Info((web.title ?: "video").replace(Regex("[\\\\/:*?\"<>|\\n]"), "_").take(80), found.toList(), "", ""))
            }.also { label = it.getChildAt(0) as TextView })
        })
        web.loadUrl(intent.getStringExtra("u") ?: "https://duckduckgo.com")
    }
    @Deprecated("") override fun onBackPressed() { if (full != null) chrome?.onHideCustomView() else if (web.canGoBack()) web.goBack() else super.onBackPressed() }
    override fun onDestroy() { later.removeCallbacksAndMessages(null); web.destroy(); super.onDestroy() }
}

class DownloadsActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var tick: Runnable? = null

    override fun onResume() {
        super.onResume()
        val list = column()
        setContentView(ScrollView(this).apply { addView(list); setBackgroundColor(PAPER); fitsSystemWindows = true })
        val rows = HashMap<Task, () -> Unit>()
        var shown: List<Task>? = null
        tick = object : Runnable {
            override fun run() {
                val current = Engine.tasks.toList()
                if (shown != current) {
                    shown = current; list.removeAllViews(); rows.clear()
                    list.addView(text(if (current.isEmpty()) "Abhi koi download nahi" else "Downloads", 24f, true))
                    current.forEach { t -> rows[t] = row(list, t) }
                    history(list, current)
                }
                rows.values.forEach { it() }
                main.postDelayed(this, 700)
            }
        }.also { it.run() }
    }
    override fun onPause() { tick?.let { main.removeCallbacks(it) }; super.onPause() }

    private fun history(list: LinearLayout, current: List<Task>) {
        val skip = current.mapNotNull { it.uri?.toString() }.toSet()
        val old = getSharedPreferences("history", MODE_PRIVATE).getString("list", "")!!.lines().map { it.split('\t') }.filter { it.size == 3 && it[1] !in skip }
        if (old.isEmpty()) return
        list.addView(text("Pehle ke downloads", 18f, true), gap())
        old.forEach { (name, uri, mime) -> list.addView(card(name, "Kholne ke liye tap karo", "#FFFDF7") {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse(uri), mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                .onFailure { Toast.makeText(this, "File nahi khul payi", Toast.LENGTH_SHORT).show() }
        }) }
    }

    private fun row(list: LinearLayout, t: Task): () -> Unit {
        val info = text("", 13f)
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        val act = Button(this)
        val cancel = Button(this).apply { text = "Hatao"; setOnClickListener {
            t.cancelled = true; t.stop = true
            if (!t.running) Engine.tmp(applicationContext, t).forEach { it.delete() }
            Engine.tasks.remove(t); Engine.store(applicationContext)
        } }
        list.addView(column().apply {
            background = box("#FFFDF7"); layoutParams = gap()
            addView(text(t.name, 15f, true)); addView(bar); addView(info)
            addView(LinearLayout(context).apply { addView(act); addView(cancel) })
        })
        var last = t.done.get()
        return {
            val now = t.done.get()
            bar.progress = if (t.state == "Complete") 100 else if (t.total > 0) (now * 100 / t.total).toInt() else 0
            val speed = if (t.state == "Downloading") "  •  %.1f MB/s".format((now - last).coerceAtLeast(0) / 0.7 / 1048576) else ""
            last = now
            info.text = "${t.state}  •  ${now shr 20} / ${t.total.coerceAtLeast(0) shr 20} MB$speed"
            act.text = if (t.state == "Complete") "Open" else if (t.running) "Pause" else "Resume"
            act.setOnClickListener {
                if (t.state == "Complete") runCatching { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(t.uri, t.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                else if (t.running) t.stop = true else Engine.run(applicationContext, t)
            }
        }
    }
}
