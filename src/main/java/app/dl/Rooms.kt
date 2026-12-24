package app.dl
import android.app.*
import android.content.*
import android.widget.Toast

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
            AlertDialog.Builder(this).setTitle("Online link").setView(link).setPositiveButton("Chalao") { _, _ ->
                val u = Regex("https?://\\S+").find(link.text)?.value
                if (u == null) Toast.makeText(this, "Sahi link daalo", Toast.LENGTH_SHORT).show() else Fetch.run(this, u)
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
    AlertDialog.Builder(this).setTitle("Watch party").setView(name)
        .setPositiveButton("Room banao") { _, _ -> remember(); openRoom(newRoomCode(), true); chooseSource() }
        .setNegativeButton("Join karo") { _, _ ->
            remember()
            val code = input("8 letter ka room code")
            AlertDialog.Builder(this).setTitle("Room join").setView(code).setPositiveButton("Join") { _, _ ->
                PlayerActivity.list = emptyList(); PlayerActivity.page = ""
                openRoom(code.text.toString().trim().uppercase(), false)
                startActivity(Intent(this, PlayerActivity::class.java))
            }.show()
        }.show()
}
