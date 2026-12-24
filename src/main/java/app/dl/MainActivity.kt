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
        val box = input("Video / file ka link yahan paste karo")
        val page = column().apply {
            addView(Orb(context), LinearLayout.LayoutParams(-1, dp(150)))
            addView(text("F A S T D L", 32f, true).apply { gravity = android.view.Gravity.CENTER; setShadowLayer(24f, 0f, 0f, android.graphics.Color.parseColor("#22E6FF")) })
            addView(text("Link download karo, ya browser me video dhundho", 14f))
            addView(box)
            addView(card("📋  Paste karo", "Clipboard se link", "#FFFDF7") {
                val c = getSystemService(ClipboardManager::class.java).primaryClip
                box.setText(c?.getItemAt(0)?.coerceToText(context) ?: "")
            })
            addView(card("⚡  Direct Download", "Link se quality chuno aur download ya play karo", "#FFD6A5") {
                val u = Regex("https?://\\S+").find(box.text)?.value
                if (u == null) box.error = "Sahi link daalo" else Fetch.run(this@MainActivity, u)
            })
            addView(card("🌐  Browser", "Full screen, ad block ke saath", "#BDE0FE") { startActivity(Intent(context, BrowserActivity::class.java)) })
            addView(card("📥  Downloads", "Progress, pause, resume, open", "#CAFFBF") { startActivity(Intent(context, DownloadsActivity::class.java)) })
        }
        for (i in 0 until page.childCount) page.getChildAt(i).apply { alpha = 0f; translationY = 80f; animate().alpha(1f).translationY(0f).setStartDelay(i * 70L).setDuration(350).start() }
        setContentView(ScrollView(this).apply { addView(page); setBackgroundColor(PAPER); fitsSystemWindows = true })
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { t -> Regex("https?://\\S+").find(t)?.let { box.setText(it.value); Fetch.run(this, it.value) } }
        checkUpdate()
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
