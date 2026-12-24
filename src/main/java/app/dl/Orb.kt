package app.dl
import android.content.Context
import android.graphics.*
import android.view.View

/** Spinning neon reactor. */
class Orb(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    override fun onDraw(cv: Canvas) {
        val x = width / 2f; val y = height / 2f; val r = minOf(x, y) * .85f
        val a = (System.currentTimeMillis() % 3600) / 10f
        for (i in 0..2) {
            val k = r * (1 - i * .24f)
            p.color = Color.parseColor(if (i == 1) "#FF3DF2" else "#22E6FF"); p.strokeWidth = r * .07f
            val from = if (i == 1) -a * 2 else a * (i + 1)
            cv.drawArc(x - k, y - k, x + k, y + k, from, 100f, false, p)
            cv.drawArc(x - k, y - k, x + k, y + k, from + 180, 60f, false, p)
        }
        postInvalidateDelayed(16)
    }
}
