package app.dl
import android.app.*
import android.content.*
import android.widget.Toast

fun Context.padded(v: android.view.View) = column().apply { addView(v) }
fun newRoomCode() = java.security.SecureRandom().let { r -> (1..8).map { "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"[r.nextInt(32)] }.joinToString("") }
fun Context.userName() = getSharedPreferences("party", 0).getString("name", "")!!
fun Context.copy(t: String) { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("text", t)); Toast.makeText(this, "Copy ho gaya", Toast.LENGTH_SHORT).show() }

private fun Activity.openRoom(code: String, owner: Boolean) {
    val app = applicationContext
    Party.start(code, owner) { Toast.makeText(app, it, Toast.LENGTH_LONG).show() }
}

/** Owner picks what the room watches: a phone video or an online link. */
private fun Activity.chooseSource() {
    AlertDialog.Builder(this).setTitle("Kya chalana hai?  ·  Room ${Party.code}").setItems(arrayOf("Phone ki video", "Online link")) { _, i ->
        if (i == 0) startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"), 7)
        else {
            val link = input("YouTube ya video ka link")
            AlertDialog.Builder(this).setTitle("Online link").setView(padded(link)).setPositiveButton("Chalao") { _, _ ->
                val u = Regex("https?://\\S+").find(link.text)?.value
                if (u == null) Toast.makeText(this, "Sahi link daalo", Toast.LENGTH_SHORT).show() else streamLink(u)
            }.show()
        }
    }.show()
}

fun Activity.partyMenu() {
    if (Party.active && Party.owner) {
        AlertDialog.Builder(this).setTitle("Room ${Party.code}")
            .setPositiveButton("Video chuno") { _, _ -> chooseSource() }
            .setNeutralButton("Code copy") { _, _ -> copy(Party.code) }
            .setNegativeButton("Room band karo") { _, _ -> Party.leave(); Share.stop() }.show()
        return
    }
    val name = input("Tumhara naam").apply { setText(userName()) }
    fun remember() {
        Party.name = name.text.toString().trim().take(20).ifEmpty { "Dost" }
        getSharedPreferences("party", 0).edit().putString("name", Party.name).apply()
    }
    AlertDialog.Builder(this).setTitle("Watch party").setView(padded(name))
        .setNeutralButton("Phone ki video") { _, _ ->
            remember(); openRoom(newRoomCode(), true)
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"), 7)
        }
        .setPositiveButton("Join karo") { _, _ ->
            remember()
            val code = input("8 letter ka room code")
            AlertDialog.Builder(this).setTitle("Room join").setView(padded(code)).setPositiveButton("Join") { _, _ ->
                PlayerActivity.list = emptyList(); PlayerActivity.page = ""
                openRoom(code.text.toString().trim().uppercase(), false)
                startActivity(Intent(this, PlayerActivity::class.java))
            }.show()
        }.show()
}

/** A link that is itself a media file or stream (whatever its name looks like), or null for a web page. Network call. */
fun directQ(u: String, h: Map<String, String>): Q? = runCatching {
    val c = Engine.open(u, h, "bytes=0-0")
    val code = c.responseCode
    val type = c.contentType.orEmpty().lowercase()
    val name = android.webkit.URLUtil.guessFileName(c.url.toString(), c.getHeaderField("Content-Disposition"), type.substringBefore(';'))
    c.disconnect()
    val ext = when { "mpegurl" in type -> "m3u8"; "dash+xml" in type -> "mpd"; else -> name.substringAfterLast('.', "").lowercase() }
    val media = type.startsWith("video") || type.startsWith("audio") || ext in listOf("mp4", "mkv", "webm", "m4v", "mov", "ts", "avi", "mp3", "m4a", "m3u8", "mpd")
    if (code in 200..299 && "text/html" !in type && media) Q("File: $name", u, null, ext, h, ext != "mpd") else null
}.getOrNull()

/** Play a link right away without downloading; web pages go through the quality list instead. */
fun Activity.streamLink(u: String, extra: Map<String, String> = emptyMap()) {
    if (Party.active && !Party.owner) Party.leave()
    Toast.makeText(this, "Stream khul rahi hai…", Toast.LENGTH_SHORT).show()
    val h = mapOf("User-Agent" to android.webkit.WebSettings.getDefaultUserAgent(this)) + extra
    Thread {
        val q = directQ(u, h)
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            if (q == null) Fetch.run(this, u)
            else { PlayerActivity.list = listOf(q); PlayerActivity.page = u; startActivity(Intent(this, PlayerActivity::class.java)) }
        }
    }.start()
}
