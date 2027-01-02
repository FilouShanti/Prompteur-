import app.singprompter.Follow
import app.singprompter.Heard
import java.io.File

/**
 * Banc de chansons chantées : rejoue ce qu'un téléphone simulé a entendu d'une chanson (BancTest) avec la classe de
 * l'appli qui décide de la ligne allumée (Follow), telle quelle. PACED=1 : avec le suivi au rythme.
 *
 * Entrée, un fichier par chanson : « L<tab>une ligne des paroles », « H<tab>temps en ms<tab>mots entendus en tout<tab>
 * mots incertains<tab>les derniers mots, séparés par des espaces » (ce que l'écoute a donné au suivi, à cet instant de
 * la chanson), « E<tab>temps en ms » (fin de l'écoute).
 * Sortie, <fichier>.<SUFFIX> : « temps en s<tab>ligne allumée », une ligne par changement. Et <fichier>.<SUFFIX>.compte :
 * « mots retrouvés<tab>mots chantés », ce que l'appli compte elle-même de ce que le téléphone entend.
 */
fun main(args: Array<String>) {
    val paced = System.getenv("PACED") == "1"
    val suffix = System.getenv("SUFFIX") ?: "lit"
    for (path in args) {
        val lines = ArrayList<String>()
        val heard = ArrayList<Pair<Long, Heard>>()
        var end = 0L
        for (l in File(path).readLines()) {
            val p = l.split('\t')
            when (p[0]) {
                "L" -> lines.add(p.getOrElse(1) { "" })
                "H" -> heard.add(p[1].toLong() to Heard(p.getOrElse(4) { "" }.split(' ').filter { it.isNotEmpty() }, p[3].toInt(), p[2].toInt()))
                "E" -> end = p[1].toLong()
            }
        }
        heard.sortBy { it.first }
        val follow = Follow(lines, 0, paced)
        var shown = 0
        val out = StringBuilder("0.0\t0\n")
        fun see(now: Long) { if (follow.line != shown) { shown = follow.line; out.append("${now / 1000.0}\t$shown\n") } }
        val last = maxOf(end, heard.lastOrNull()?.first ?: 0L)
        var t = 0L
        var k = 0
        var got = 0; var sung = 0
        // comme dans l'appli : les mots arrivent quand ils arrivent, et la ligne allumée est recalculée tous les dixièmes de seconde
        while (t <= last + 100) {
            while (k < heard.size && heard[k].first <= t) {
                follow.heard(heard[k].second, heard[k].first); see(heard[k].first); k++
                follow.score().let { got += it.first; sung += it.second }
            }
            follow.tick(t); see(t)
            t += 100
        }
        File("$path.$suffix").writeText(out.toString())
        File("$path.$suffix.compte").writeText("$got\t$sung\n")
    }
}
