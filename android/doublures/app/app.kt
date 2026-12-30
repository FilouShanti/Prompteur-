package app.singprompter
import android.content.Context
import android.net.Uri
class Billing(ctx: Context) {
    var unlocked = false
    var price: String? = null
    val locked get() = false
    fun addTrial(ms: Long) {}
    fun connect() {}
    fun refresh() {}
    fun buy(a: android.app.Activity) {}
    companion object { const val TRIAL_MS = 30 * 60_000L }
}
object Ocr {
    class Shot(val head: List<String>, val tabbed: Boolean, val lines: List<String>)
    suspend fun read(ctx: Context, uri: Uri): Shot = TODO("doublure")
}
object Lang {
    suspend fun candidates(text: String): List<Pair<String, Float>>? = null
    suspend fun detect(text: String, mine: List<String>): String? = null
    suspend fun listen(text: String, mine: List<String>): String = detect(text, mine) ?: mine.first()
}
object Nano { suspend fun stanzas(lines: List<String>): List<Int>? = null }
