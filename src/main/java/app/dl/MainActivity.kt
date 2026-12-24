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
        page.addView(card("Watch party", "Dosto ke saath movie, synced", "#CAFFBF") {
            val code = input("Room code (join ke liye)")
            fun open(room: String, host: Boolean, url: String) = startActivity(Intent(this, PlayerActivity::class.java).putExtra("room", room).putExtra("host", host).putExtra("link", url))
            AlertDialog.Builder(this).setTitle("Watch party").setView(code)
                .setPositiveButton("Join") { _, _ -> code.text.toString().trim().uppercase().let { if (it.length == 8) open(it, false, "") else Toast.makeText(this, "8 letter ka code daalo", Toast.LENGTH_SHORT).show() } }
                .setNeutralButton("Room banao") { _, _ ->
                    val u = Regex("https?://\\S+").find(link.text)?.value
                    if (u == null) link.error = "Pehle movie ka link yahan daalo"
                    else open((1..8).map { "ABCDEFGHJKMNPQRSTUVWXYZ23456789".random() }.joinToString(""), true, u)
                }.show()
        })
        for (i in 0 until page.childCount) page.getChildAt(i).rise(i)
        setContentView(ScrollView(this).apply { addView(page); setBackgroundColor(PAPER); fitsSystemWindows = true })
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { t -> Regex("https?://\\S+").find(t)?.let { link.setText(it.value); Fetch.run(this, it.value) } }
        checkUpdate()
    }

    private fun tile(title: String, sub: String, icon: Int, color: String, go: () -> Unit) = card(title, sub, color, go).apply {
        setPadding(dp(16), dp(22), dp(16), dp(22))
        addView(android.widget.ImageView(context).apply { setImageResource(icon) }, 0, LinearLayout.LayoutParams(dp(34), dp(34)).apply { bottomMargin = dp(18) })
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
