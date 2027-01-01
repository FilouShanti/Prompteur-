package app.singprompter

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La ligne allumée, comme l'écran de chant la demande à [Follow] : le suivi des mots reconnus, et, à l'essai, le rythme
 * du chanteur. Les paroles sont celles, inventées, de [BALLADE].
 */
class FollowTest {
    private val w = BALLADE.map { Lyrics.words(it) }
    /** Le numéro du premier mot de chaque ligne. */
    private val first = w.runningFold(0) { n, l -> n + l.size }

    /** Un chanteur devant son téléphone : le temps passe par pas d'un dixième de seconde, comme dans l'appli. */
    private inner class Stage(val f: Follow) {
        var now = 0L
        private val said = ArrayList<String>()   // ce que l'écoute garde des mots entendus
        private var total = 0                    // les mots entendus depuis le début de l'écoute
        private val due = ArrayDeque<Pair<Long, String>>()    // mots en route vers l'appli : heure d'arrivée, mot
        private val samples = ArrayDeque<Pair<Long, Int>>()   // le milieu d'une ligne chantée : heure, ligne
        val notes = ArrayList<String>()          // ce qui est allé au journal
        val lit = arrayListOf(f.line)            // les lignes allumées, l'une après l'autre
        val times = arrayListOf(0L)              // l'heure où chacune s'est allumée
        /** La ligne allumée au milieu de chaque ligne chantée. */
        val mid = HashMap<Int, Int>()

        init { f.tick(now, true) }

        private fun seen(note: String?) {
            note?.let { notes.add(it) }
            if (f.line != lit.last()) { lit.add(f.line); times.add(now) }
        }

        /** Le téléphone rend un mot. */
        fun hear(word: String) { said.add(word); total++; seen(f.heard(Heard(said.takeLast(Listener.MEMORY), 0, total), now)) }

        /** Le téléphone redit les mêmes mots, comme à la fin d'une phrase : rien de nouveau n'a été entendu. */
        fun again() = seen(f.heard(Heard(said.takeLast(Listener.MEMORY), 0, total), now))

        /** On chante, le téléphone entend de travers : un mot qui n'est pas dans les paroles toutes les [per] millisecondes. */
        fun mumble(ms: Long, per: Long = 500) { repeat((ms / per).toInt()) { hear("zz${total}"); pass(per) } }

        /** Le temps passe. [voice] : on entend chanter, ou jouer. */
        fun pass(ms: Long, voice: Boolean = true) {
            repeat((ms / 100).toInt()) {
                now += 100
                while (due.isNotEmpty() && due.first().first <= now) hear(due.removeFirst().second)
                seen(f.tick(now, voice))
                while (samples.isNotEmpty() && samples.first().first <= now) mid[samples.removeFirst().second] = f.line
            }
        }

        /**
         * Le chanteur chante ces lignes, un mot toutes les [per] millisecondes. Le téléphone rend chaque mot trois
         * dixièmes de seconde après son début. Il n'entend rien des lignes de [deaf], et il entend de travers celles de
         * [garbled] : des mots arrivent, mais aucun n'est dans les paroles.
         */
        fun sing(lines: IntRange, deaf: IntRange = IntRange.EMPTY, per: Long = 500, garbled: IntRange = IntRange.EMPTY) {
            for (i in lines) {
                samples.addLast((now + w[i].size * per / 2) / 100 * 100 to i)
                for ((k, word) in w[i].withIndex()) {
                    if (i !in deaf) due.addLast(now + 300 to if (i in garbled) "zz$i$k" else word)
                    pass(per)
                }
            }
        }

        /** Ce que fait l'écoute quand une ligne est touchée : les mots d'avant sont oubliés, le compte continue. */
        fun forget() { said.clear() }

        /** Pause, puis lecture : l'écoute repart de zéro. */
        fun restart() { said.clear(); total = 0 }
    }

    // ------------------------------------------------------------------ hors essai

    @Test fun `hors essai, la ligne allumée est celle du suivi, mot pour mot`() {
        for (seed in 1L..20L) {
            val r = Random(seed)
            val f = Follow(BALLADE)
            val t = Tracker(BALLADE).apply { jumpToLine(0) }
            var cur = 0
            val said = ArrayList<String>()
            var now = 0L
            for ((k, word) in w.flatten().withIndex()) {
                now += 500
                assertNull("hors essai, le temps qui passe n'allume rien", f.tick(now, true))
                // le téléphone avale un mot sur quatre, en entend un de travers une fois sur sept
                val x = r.nextInt(100)
                if (x < 25) continue
                said.add(if (x < 40) "zzq$k" else word)
                // les derniers mots sont parfois encore incertains, et le téléphone en retire parfois un
                val words = if (r.nextInt(10) == 0) said.dropLast(1) else said
                val tail = minOf(r.nextInt(3), words.size)
                t.track(words.takeLast(Listener.MEMORY), tail, words.size)?.let { cur = it }
                f.heard(Heard(words.takeLast(Listener.MEMORY), tail, words.size), now)
                assertEquals("tirage $seed, mot $k", cur, f.line)
            }
            assertTrue("tirage $seed : la chanson a été suivie jusque vers la fin, ligne ${f.line}", f.line >= BALLADE.size - 3)
        }
    }

    @Test fun `le journal dit la ligne, les mots des paroles avant elle et les mots entendus, jamais les mots`() {
        val f = Follow(BALLADE)
        assertEquals("paroles : 14 lignes, ${first[14]} mots, on part de la 1", f.opening)
        assertNull("rien de sûr, rien à noter", f.heard(Heard(w[0].take(1), 0, 1), 0))
        assertEquals("ligne 2 après ${first[1]} mots, ${w[0].size} entendus", f.heard(Heard(w[0], 0, w[0].size), 100))
        assertNull("la même ligne n'est notée qu'une fois", f.heard(Heard(w[0], 0, w[0].size), 200))
        // la fin de la ligne 1 et le premier mot de la ligne 2 sont entendus, mais le téléphone n'en est pas encore sûr
        val next = w[0] + w[1] + w[2].take(1)
        assertEquals("ligne 3 après ${first[2]} mots, ${next.size} entendus, les 2 derniers incertains", f.heard(Heard(next, 2, next.size), 300))
        assertEquals("paroles : 14 lignes, ${first[14]} mots, on part de la 4, suivi au rythme", Follow(BALLADE, 3, paced = true).opening)
        assertEquals(3, Follow(BALLADE, 3).line)
    }

    @Test fun `hors essai, une ligne touchée s'allume, une ligne atteinte en défilant attend d'être chantée`() {
        val s = Stage(Follow(BALLADE))
        s.sing(0..2)
        assertEquals(3, s.f.line)
        s.f.choose(8); s.forget()
        assertEquals(8, s.f.line)
        s.sing(8..8)
        assertEquals(9, s.f.line)
        // la page défile à la main jusqu'à la ligne 4 : la ligne allumée ne change pas encore
        s.f.scrolled(4); s.forget()
        assertEquals(9, s.f.line)
        s.pass(3000)
        assertEquals("hors essai, rien n'avance seul", 9, s.f.line)
        // deux mots reconnus à la ligne 4 suffisent, puisque les mots d'avant sont oubliés
        s.hear(w[4][0]); assertEquals(9, s.f.line)
        s.hear(w[4][1]); assertEquals(4, s.f.line)
        s.f.paused()
        assertEquals("hors essai, une pause ne change rien à la ligne allumée", 4, s.f.line)
    }

    // ------------------------------------------------------------------ au rythme

    private fun mids(paced: Boolean, deaf: IntRange = IntRange.EMPTY, garbled: IntRange = IntRange.EMPTY): List<Int> {
        val s = Stage(Follow(BALLADE, 0, paced))
        s.sing(BALLADE.indices, deaf, garbled = garbled)
        return BALLADE.indices.map { s.mid.getValue(it) }
    }

    @Test fun `le téléphone entend de travers pendant trois lignes, la ligne allumée continue d'avancer`() {
        val before = mids(paced = false, garbled = 6..8)
        val after = mids(paced = true, garbled = 6..8)
        // jusqu'ici : la ligne allumée attendait à la ligne 6 tout le long du passage mal entendu
        assertEquals(listOf(6, 6, 6), before.subList(6, 9))
        // au rythme : elle suit, à une ligne près, là comme ailleurs
        for (i in BALLADE.indices) assertTrue("ligne $i chantée, ligne ${after[i]} allumée", after[i] in i - 1..i + 1)
        assertEquals("au milieu du passage, la bonne ligne", 7, after[7])
    }

    @Test fun `le téléphone n'entend plus un seul mot, la ligne allumée attend, puis retrouve le chanteur`() {
        // rien ne distingue ce trou d'un passage sans paroles où l'instrument joue : on ne devance pas le chanteur
        val after = mids(paced = true, deaf = 6..8)
        assertEquals(listOf(6, 6, 6), after.subList(6, 9))
        for (i in 10 until BALLADE.size) assertEquals("au milieu de la ligne $i", i, after[i])
    }

    @Test fun `quand le téléphone entend tout, le rythme ne met pas la ligne en avance`() {
        val after = mids(paced = true)
        for (i in BALLADE.indices) assertEquals("au milieu de la ligne $i", i, after[i])
    }

    @Test fun `quand le téléphone entend tout, chaque ligne s'allume au même instant avec ou sans le rythme, sur un mot reconnu`() {
        // le défaut signalé par Philippe : la ligne suivante allumée avant d'être venue. Le rythme ne devance pas les mots.
        for (per in listOf(400L, 500L, 700L)) {
            val plain = Stage(Follow(BALLADE, 0, paced = false)).apply { sing(BALLADE.indices, per = per) }
            val paced = Stage(Follow(BALLADE, 0, paced = true)).apply { sing(BALLADE.indices, per = per) }
            assertEquals("un mot toutes les $per ms", plain.lit.zip(plain.times), paced.lit.zip(paced.times))
            assertTrue("aucune ligne allumée par le rythme seul : ${paced.notes}", paced.notes.none { " au rythme" in it })
        }
    }

    @Test fun `au rythme, la ligne allumée ne recule pas d'une seule ligne`() {
        val s = Stage(Follow(BALLADE, 0, paced = true))
        s.sing(0..5)
        assertEquals(6, s.f.line)
        // le chanteur ralentit beaucoup : le rythme mesuré jusque-là allume la ligne 7 alors qu'il chante encore la 6
        s.sing(6..6, per = 2500)
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, 7), s.lit)
        // les mots de la ligne 6, reconnus ensuite, n'ont pas ramené la ligne allumée en arrière ; le journal le dit une fois
        val kept = s.notes.filter { it.endsWith(", la 8 reste allumée") }
        assertEquals(s.notes.toString(), 1, kept.size)
        assertTrue(kept[0], kept[0].startsWith("ligne 7 après ${first[6]} mots, "))
        // et la suite est suivie normalement
        s.sing(7..8)
        assertEquals(9, s.f.line)
        assertEquals("la ligne allumée n'a jamais reculé", s.lit.sorted(), s.lit)
    }

    @Test fun `au rythme, pendant un passage sans paroles où l'instrument joue, la ligne allumée attend, et le chant reprend sans saut`() {
        for (per in listOf(300L, 500L)) {
            val s = Stage(Follow(BALLADE, 0, paced = true))
            s.sing(0..5, per = per)
            // la guitare joue seule pendant douze secondes : pour l'appli c'est encore du son, mais plus aucun mot n'arrive
            s.pass(2000)
            s.again()   // le téléphone clôt sa phrase en redisant les mêmes mots : ce n'est pas du chant
            s.pass(10_000)
            assertEquals("la ligne à chanter à la reprise est restée allumée", 6, s.f.line)
            // le chant reprend à la ligne 6, puis continue
            s.sing(6..7, per = per)
            assertEquals("un mot toutes les $per ms", listOf(0, 1, 2, 3, 4, 5, 6, 7, 8), s.lit)
        }
    }

    @Test fun `au rythme, un court silence de mots compte comme du chant, un long non`() {
        fun after(gap: Long): Int {
            val s = Stage(Follow(BALLADE, 0, paced = true))
            s.sing(0..5)
            // la ligne 6 est chantée : ses deux premiers mots sont reconnus, puis plus rien pendant [gap]
            s.hear(w[6][0]); s.hear(w[6][1])
            s.pass(gap)
            assertEquals("sans un mot, la ligne allumée attend", 6, s.f.line)
            // un mot arrive, qui n'est pas dans les paroles
            s.hear("zz")
            return s.f.line
        }
        // 2,5 s à deux mots par seconde : les quatre mots qui restaient à la ligne 6 sont passés, on en est à la 7
        assertEquals(7, after(2500))
        // 6 s sans un mot : c'était un passage sans paroles, le chanteur n'a pas avancé
        assertEquals(6, after(6000))
    }

    @Test fun `au rythme, après une pause on reprend à la ligne allumée, et rien n'avance seul`() {
        val s = Stage(Follow(BALLADE, 0, paced = true))
        s.sing(0..5)
        s.sing(6..7, garbled = 6..7)
        val at = s.f.line
        assertTrue("le rythme a fait avancer la ligne allumée pendant que le téléphone entendait de travers : $at", at in 7..8)
        s.f.paused(); s.restart()
        s.pass(5000)
        assertEquals("en pause, rien n'avance", at, s.f.line)
        // à la reprise, la ligne allumée est chantée : elle reste allumée, puis la suivante s'allume
        s.sing(at..at)
        assertEquals(at + 1, s.f.line)
        assertEquals("la ligne allumée n'a jamais reculé", s.lit.sorted(), s.lit)
    }

    @Test fun `au rythme, une ligne touchée arrête l'avance jusqu'au prochain mot reconnu, et le rythme mesuré est gardé`() {
        val s = Stage(Follow(BALLADE, 0, paced = true))
        s.sing(0..5)
        s.f.choose(10); s.forget()
        assertEquals(10, s.f.line)
        s.pass(3000)
        assertEquals("rien n'avance seul tant qu'aucun mot n'est reconnu", 10, s.f.line)
        // deux mots de la ligne 10 sont reconnus, la suite est entendue de travers : la ligne 11 s'allume quand même,
        // à deux mots par seconde
        s.hear(w[10][0]); s.hear(w[10][1])
        assertEquals(10, s.f.line)
        s.mumble(1500)
        assertEquals("il reste cinq mots à chanter, deux secondes et demie", 10, s.f.line)
        s.mumble(1000)
        assertEquals(11, s.f.line)
        assertEquals("ligne 12 au rythme, la 11 est sûre", s.notes.last())
        // le rythme se lit sur les lignes allumées par un mot reconnu
        assertTrue(s.notes.toString(), s.notes.any { it.endsWith(" entendus, 2.0 mots/s") })
    }

    @Test fun `au rythme, une ligne atteinte en défilant s'allume tout de suite, et la page qui glisse avec la voix ne change rien`() {
        val s = Stage(Follow(BALLADE, 0, paced = true))
        s.sing(0..5)
        s.sing(6..6, garbled = 6..6)
        val at = s.f.line
        // la page vient de glisser jusqu'à la ligne allumée : ce n'est pas un choix, le rythme continue
        s.f.scrolled(at)
        s.sing(7..7, garbled = 7..7)
        assertTrue("le rythme avance encore : ${s.f.line}", s.f.line > at)
        // le chanteur fait défiler jusqu'à la ligne 2
        s.f.scrolled(2); s.forget()
        assertEquals(2, s.f.line)
        s.pass(3000)
        assertEquals("rien n'avance seul avant le prochain mot reconnu", 2, s.f.line)
        s.sing(2..2)
        assertEquals(3, s.f.line)
    }
}
