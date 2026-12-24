package app.dl
import android.app.*
import android.content.*
import android.os.Bundle
import android.widget.*
import org.json.JSONObject
import kotlin.concurrent.thread

class MainActivity : Activity() {
    override fun onCreate(s: Bundle?) {
        setTheme(android.R.style.Theme_Material_NoActionBar)
        super.onCreate(s)
        requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS", "android.permission.WRITE_EXTERNAL_STORAGE"), 1)
        Fetch.warm(applicationContext)
        val link = input("Video / file ka link yahan paste karo")
        val page = column().apply {
            addView(column().apply {
                background = box("HERO"); setPadding(dp(22), dp(30), dp(22), dp(30))
                addView(text("FastDL", 34f, true)); addView(text("Koi bhi link do, baaki hum sambhal lenge", 14f))
            })
            addView(link)
            addView(LinearLayout(context).apply {
                addView(pill("Paste", "#FFFDF7") {
                    link.setText(getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context) ?: "")
                }, cell(1f))
                addView(pill("Fetch video", "#FFD6A5") {
                    val u = Regex("https?://\\S+").find(link.text)?.value
                    if (u == null) link.error = "Sahi link daalo" else Fetch.run(this@MainActivity, u)
                }, cell(2f))
            }, gap())
            addView(LinearLayout(context).apply {
                addView(tile("Browser", "Ad block ke saath", R.drawable.ic_web, "#BDE0FE") { startActivity(Intent(context, BrowserActivity::class.java)) }, cell())
                addView(tile("Downloads", "Progress aur history", R.drawable.ic_down, "#CAFFBF") { startActivity(Intent(context, DownloadsActivity::class.java)) }, cell())
            }, gap())
        }
        page.addView(pill("Watch party join karo", "#FFFDF7") {
            val code = input("8 letter ka room code")
            AlertDialog.Builder(this).setView(code).setPositiveButton("Join") { _, _ ->
                PlayerActivity.list = emptyList(); PlayerActivity.page = ""
                Party.start(code.text.toString().trim().uppercase(), false) { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
                startActivity(Intent(this, PlayerActivity::class.java))
            }.show()
        }, gap())
        page.addView(pill("Phone ki video chalao", "#FFFDF7") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"), 7)
        }, gap())
        page.addView(pill("Update check karo  ·  v${BuildConfig.VERSION_CODE}", "#FFFDF7") { checkUpdate(true) }, gap())
        for (i in 0 until page.childCount) page.getChildAt(i).rise(i)
        setContentView(ScrollView(this).apply { addView(page); setBackgroundColor(PAPER); fitsSystemWindows = true })
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { t -> Regex("https?://\\S+").find(t)?.let { link.setText(it.value); Fetch.run(this, it.value) } }
        checkUpdate(false)
    }

    private fun playLocal(uri: android.net.Uri) {
        if (Party.active && !Party.owner) Party.leave()
        PlayerActivity.list = listOf(Q("File", uri.toString(), null, "mp4", emptyMap(), false))
        PlayerActivity.page = uri.toString()
        startActivity(Intent(this, PlayerActivity::class.java))
    }

    @Deprecated("") override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (request == 7 && result == RESULT_OK) data?.data?.let { playLocal(it) }
    }

    private fun tile(title: String, sub: String, icon: Int, color: String, go: () -> Unit) = card(title, sub, color, go).apply {
        setPadding(dp(16), dp(22), dp(16), dp(22))
        addView(android.widget.ImageView(context).apply { setImageResource(icon) }, 0, LinearLayout.LayoutParams(dp(34), dp(34)).apply { bottomMargin = dp(18) })
    }

    private fun checkUpdate(manual: Boolean) = thread {
        fun say(t: String) { if (manual) runOnUiThread { Toast.makeText(this, t, Toast.LENGTH_LONG).show() } }
        runCatching {
            val j = JSONObject(Engine.open("https://api.github.com/repos/${BuildConfig.REPO}/releases/latest", mapOf("User-Agent" to "FastDL")).inputStream.bufferedReader().readText())
            val v = j.getString("tag_name").removePrefix("v").toInt()
            val apk = j.getJSONArray("assets").getJSONObject(0).getString("browser_download_url")
            if (v <= BuildConfig.VERSION_CODE) say("App latest hai (v${BuildConfig.VERSION_CODE})")
            else runOnUiThread {
                AlertDialog.Builder(this).setTitle("Naya update v$v").setPositiveButton("Download") { _, _ ->
                    Engine.download(this, "FastDL-$v.apk", apk, emptyMap()) { uri -> runOnUiThread {
                        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    } }
                }.setNegativeButton("Baad mein", null).show()
            }
        }.onFailure { say("Update check nahi hua: ${it.message}") }
    }
}
