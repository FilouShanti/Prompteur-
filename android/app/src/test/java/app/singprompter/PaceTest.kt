package app.singprompter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Des paroles écrites pour ces essais : une histoire de village, avec un refrain de deux lignes chanté deux fois, et
 * pas la même suite après chacune.
 */
private val BALLADE = listOf(
    "le facteur roule sous la pluie",          // 0
    "il dépose trois lettres au moulin",       // 1
    "tourne tourne la grande roue de bois",    // 2, refrain
    "elle grince fort mais elle tient bon",    // 3
    "la meunière compte ses sacs blancs",      // 4
    "un chat gris dort sur le coussin",        // 5
    "dehors le vent secoue les tuiles",        // 6
    "la rivière grossit près du lavoir",       // 7
    "un enfant lance des cailloux plats",      // 8
    "sa sœur ramasse des noisettes mûres",     // 9
    "tourne tourne la grande roue de bois",    // 10, refrain
    "elle grince fort mais elle tient bon",    // 11
    "demain matin nous irons au marché",       // 12
    "vendre nos paniers et nos fromages")      // 13

/** Le rythme du chanteur : la ligne allumée avance à sa vitesse entre deux mots reconnus. */
class PaceTest {
    /** Dix lignes de quatre mots : le mot n est à la ligne n / 4. */
    private val lines = List(10) { "un deux trois quatre" }
    private var now = 0L

    /** Le chanteur chante pendant [ms] sans qu'un mot soit reconnu. */
    private fun Pace.sing(ms: Long, voice: Boolean = true) { repeat((ms / 100).toInt()) { now += 100; tick(now, voice) } }

    /** Un chanteur à deux mots par seconde, dont un mot est reconnu toutes les deux secondes : on en est au mot 12, ligne 3. */
    private fun steady(): Pace = Pace(lines).apply {
        now = 0L
        mark(now, 0)
        for (k in 1..3) { sing(2000); mark(now, 4 * k) }
    }

    @Test fun `tant que le rythme n'est pas mesuré, rien n'avance seul`() {
        val p = Pace(lines)
        assertNull(p.rate); assertNull(p.expected())
        p.mark(0, 0); p.sing(2000); p.mark(now, 4); p.sing(2000); p.mark(now, 8)
        assertNull("deux mesures ne suffisent pas", p.rate)
        p.sing(10_000)
        assertNull(p.expected())
        assertEquals("la ligne du suivi reste allumée", 2, p.line(2))
    }

    @Test fun `le rythme se mesure d'un mot reconnu au suivant`() {
        val p = steady()
        assertEquals(2.0, p.rate!!, 0.001)
        assertEquals("juste après un mot reconnu, le chanteur en est là", 12, p.expected())
        assertEquals(3, p.line(3))
    }

    @Test fun `sans mot reconnu, la ligne allumée avance à la vitesse du chanteur`() {
        val p = steady()
        p.sing(1000)
        assertEquals(14, p.expected())
        assertEquals("une seconde plus tard, toujours la ligne 3", 3, p.line(3))
        p.sing(1000)
        // deux secondes à deux mots par seconde, plus le retard du téléphone : le mot 16 ouvre la ligne 4
        assertEquals(4, p.line(3))
        p.sing(2000)
        assertEquals(20, p.expected())
        assertEquals(5, p.line(3))
    }

    @Test fun `jamais plus de trois lignes au-delà de ce qui est sûr`() {
        val p = steady()
        p.sing(30_000)
        assertEquals(3 + Pace.AHEAD, p.line(3))
        // le suivi a allumé plus loin sur un mot incertain : on part de sa ligne, mais pas au-delà de la limite
        assertEquals(6, p.line(5))
        assertEquals("la ligne du suivi n'est jamais reculée", 8, p.line(8))
    }

    @Test fun `un silence ne fait pas avancer`() {
        val p = steady()
        p.sing(8000, voice = false)
        assertEquals(12, p.expected())
        assertEquals(3, p.line(3))
        p.sing(2000)
        assertEquals("le chant reprend, la ligne aussi", 4, p.line(3))
    }

    @Test fun `un mot reconnu recale la ligne allumée`() {
        val p = steady()
        p.sing(6000)
        assertEquals(6, p.line(3))
        // le téléphone reconnaît enfin un mot : le chanteur n'en était qu'à la ligne 5
        p.mark(now, 20)
        assertEquals(5, p.line(5))
    }

    @Test fun `après un toucher sur une ligne, on attend un mot reconnu pour avancer de nouveau`() {
        val p = steady()
        p.reset()
        p.sing(10_000)
        assertNull(p.expected())
        assertEquals(7, p.line(7))
        // le rythme mesuré avant reste bon : dès le premier mot reconnu, la ligne avance de nouveau
        p.mark(now, 28)
        p.sing(2000)
        assertEquals(2.0, p.rate!!, 0.001)
        assertEquals(8, p.line(7))
    }

    @Test fun `un saut du suivi ne fausse pas le rythme`() {
        val p = steady()
        // le suivi saute de vingt mots en une seconde, puis tout reprend comme avant
        p.sing(1000); p.mark(now, 32)
        p.sing(2000); p.mark(now, 36)
        assertEquals(2.0, p.rate!!, 0.001)
    }

    @Test fun `deux mots reconnus coup sur coup, ou à un quart de minute l'un de l'autre, ne mesurent rien`() {
        val p = Pace(lines)
        now = 0L
        p.mark(0, 0)
        repeat(5) { p.sing(200); p.mark(now, it + 1) }
        assertNull("trop proches", p.rate)
        repeat(5) { p.sing(13_000); p.mark(now, 6 + it) }
        assertNull("trop éloignés", p.rate)
        // et un retour en arrière du suivi non plus
        repeat(5) { p.sing(2000); p.mark(now, 5 - it) }
        assertNull("en arrière", p.rate)
    }

    @Test fun `le temps où l'appli dormait ne compte pas`() {
        val p = steady()
        now += 60_000; p.tick(now, true)
        assertEquals("une seconde au plus", 14, p.expected())
    }

    @Test fun `après le dernier mot, c'est la dernière ligne`() {
        val p = Pace(lines)
        now = 0L
        p.mark(0, 24)
        for (k in 1..3) { p.sing(2000); p.mark(now, 24 + 4 * k) }
        p.sing(20_000)
        assertEquals(9, p.line(9))
        assertEquals(9, p.line(8))
        assertEquals("des paroles vides", 0, Pace(emptyList()).line(0))
    }

    @Test fun `le silence et le chant, sur l'échelle de Google`() {
        val l = Loud()
        assertTrue("tant qu'on n'a rien pour comparer, on suppose qu'on chante", l.add(-2f))
        assertTrue(l.add(-1.5f))
        assertTrue(l.add(8f))
        assertFalse("le silence", l.add(-2f))
        assertFalse("un souffle", l.add(0.5f))
        assertTrue(l.add(3f))
        assertTrue(l.add(10f))
        assertFalse(l.add(-2f))
    }

    @Test fun `et sur une autre échelle`() {
        val l = Loud()
        l.add(-70f); l.add(-20f)
        assertFalse(l.add(-65f))
        assertTrue(l.add(-40f))
    }
}

/** Le suivi au rythme : l'endroit où le chanteur est attendu, les refrains répétés, la reprise après une pause. */
class PacedTrackerTest {
    private val w = BALLADE.map { Lyrics.words(it) }
    /** Le numéro du premier mot de chaque ligne. */
    private val first = w.runningFold(0) { n, l -> n + l.size }

    @Test fun `deux mots suffisent là où le rythme attend le chanteur`() {
        // La première ligne est reconnue. Puis le téléphone croit entendre cinq mots qui ne sont pas dans la chanson,
        // et enfin deux mots de la ligne 5, trente mots plus loin.
        val heard = w[0] + listOf("brouillard", "pendule", "cerise", "wagon", "tambour") + listOf("chat", "gris")
        /** La ligne allumée ensuite ; quand rien n'est sûr, elle ne change pas. */
        fun after(paced: Boolean, expected: Int?): Int {
            val t = Tracker(BALLADE, paced)
            assertEquals(1, t.track(w[0]))
            return t.track(heard, 0, heard.size, expected) ?: 1
        }
        assertEquals("sans rythme, deux mots aussi loin ne prouvent rien", 1, after(paced = true, expected = null))
        assertEquals("le rythme attend le chanteur vers la ligne 5 : deux mots suffisent", 5, after(paced = true, expected = first[5]))
        assertEquals("et même un peu avant", 5, after(paced = true, expected = first[4]))
        assertEquals("hors essai, rien ne change", 1, after(paced = false, expected = first[5]))
    }

    @Test fun `l'endroit attendu ne fait pas accepter n'importe quoi`() {
        // deux mots du refrain final, alors que le rythme attend le chanteur au début
        val heard = w[0] + listOf("nos", "paniers")
        val t = Tracker(BALLADE, paced = true)
        assertEquals(1, t.track(w[0]))
        assertEquals(1, t.track(heard, 0, heard.size, first[1] + 2))
        // et un rythme qui s'emballe est borné : deux mots de la dernière ligne ne suffisent toujours pas
        assertEquals(1, t.track(heard, 0, heard.size, 100_000))
    }

    @Test fun `un refrain chanté, puis deux mots mal entendus, ne font plus sauter à sa répétition`() {
        fun sung(paced: Boolean): Int? {
            val t = Tracker(BALLADE, paced).apply { jumpToLine(2) }
            val refrain = w[2] + w[3]
            // le refrain est reconnu mot après mot
            for (n in 1..refrain.size) t.track(refrain.take(n), 0, n)
            // puis le téléphone croit entendre le début de la ligne qui suit le second refrain
            val heard = refrain + listOf("demain", "matin")
            return t.track(heard, 0, heard.size)
        }
        assertEquals("jusqu'ici, le suivi sautait au second refrain", 12, sung(paced = false))
        assertEquals("au rythme, il reste après le premier", 4, sung(paced = true))
    }

    @Test fun `mais la suite du second refrain est bien suivie quand on y est`() {
        val t = Tracker(BALLADE, paced = true).apply { jumpToLine(10) }
        val refrain = w[10] + w[11]
        for (n in 1..refrain.size) t.track(refrain.take(n), 0, n)
        val heard = refrain + w[12].take(2)
        assertEquals(12, t.track(heard, 0, heard.size))
    }

    @Test fun `après une pause, le compte des mots entendus repart de zéro et le suivi reprend aussitôt`() {
        for (paced in listOf(false, true)) {
            val t = Tracker(BALLADE, paced)
            // une longue écoute : quatre cents mots entendus, dont la première ligne pour finir
            assertEquals(1, t.track(w[0], 0, 400))
            assertEquals(first[1], t.pos)
            // pause, puis lecture : l'écoute recompte à partir de zéro, et deux mots de la ligne 1 sont reconnus
            t.track(w[1].take(2), 0, 2)
            assertEquals("les deux premiers mots après la pause sont retrouvés", first[1] + 2, t.pos)
            assertEquals(2, t.track(w[1], 0, w[1].size))
        }
    }

    @Test fun `quelques mots retirés par le téléphone ne remettent pas le compte à zéro`() {
        val t = Tracker(BALLADE)
        val heard = w[0] + w[1]
        assertEquals(2, t.track(heard, 0, heard.size))
        // le téléphone retire les trois derniers mots : ce n'est pas une nouvelle écoute, on ne recule pas d'une ligne finie
        assertEquals(2, t.track(heard.dropLast(3), 0, heard.size - 3))
    }

    /**
     * Le suivi et le rythme ensemble, comme l'écran de chant les fait travailler. Le chanteur chante deux mots par
     * seconde ; le téléphone rend chaque mot trois dixièmes de seconde plus tard, sauf ceux de [deaf], qu'il n'entend
     * pas. Renvoie, pour chaque ligne chantée, la ligne allumée au milieu de cette ligne.
     */
    private fun lit(paced: Boolean, deaf: IntRange): List<Int> {
        val tracker = Tracker(BALLADE, paced)
        val pace = Pace(BALLADE)
        val all = w.flatten()
        val heard = ArrayList<String>()
        var base = 0; var cur = 0
        val mid = ArrayList<Int>()
        var given = 0
        for (now in 0L..(all.size * 500L) step 100L) {
            // les mots chantés depuis assez longtemps arrivent
            while (given < all.size && given * 500L + 300L <= now) {
                val line = w.indices.last { first[it] <= given }
                if (line !in deaf) {
                    heard.add(all[given])
                    val was = tracker.pos
                    val l = tracker.track(heard.takeLast(Listener.MEMORY), 0, heard.size, if (paced) pace.expected() else null)
                    if (paced && tracker.pos != was) pace.mark(now, tracker.pos)
                    if (l != null) base = l
                    cur = if (paced) pace.line(base) else base
                }
                given++
            }
            if (paced) { pace.tick(now, true); cur = maxOf(cur, pace.line(base)) }
            // le milieu de chaque ligne chantée
            for (i in w.indices) if (now == (first[i] * 500L + w[i].size * 250L) / 100 * 100) mid.add(cur)
        }
        return mid
    }

    @Test fun `le téléphone n'entend plus rien pendant trois lignes, la ligne allumée continue d'avancer`() {
        val before = lit(paced = false, deaf = 6..8)
        val after = lit(paced = true, deaf = 6..8)
        // jusqu'ici : la ligne allumée attendait à la ligne 6 tout le long du trou
        assertEquals(listOf(6, 6, 6), before.subList(6, 9))
        // au rythme : elle suit, à une ligne près
        for (i in 6..8) assertTrue("ligne $i chantée, ligne ${after[i]} allumée", after[i] in i - 1..i + 1)
        // et hors du trou, rien n'est en avance de plus d'une ligne
        for (i in BALLADE.indices) assertTrue("ligne $i chantée, ligne ${after[i]} allumée", after[i] in i - 1..i + 1)
    }

    @Test fun `quand le téléphone entend tout, le rythme ne met pas la ligne en avance`() {
        val after = lit(paced = true, deaf = IntRange.EMPTY)
        for (i in BALLADE.indices) assertEquals("au milieu de la ligne $i", i, after[i])
    }
}

/** Le niveau du son, que l'écoute passe à l'écran de chant pour le suivi au rythme. */
class LevelTest {
    @Test fun `le niveau du son arrive tant que l'appli écoute, plus après`() {
        val ear = FakeEar()
        val levels = ArrayList<Float>()
        val l = Listener(ear, {}, {}, { levels.add(it) })
        l.start("fr-FR")
        val engine = ear.last.to
        engine.level(4f); engine.level(-2f)
        assertEquals(listOf(4f, -2f), levels)
        l.stop()
        engine.level(9f)
        assertEquals("un moteur arrêté n'a plus rien à dire", 2, levels.size)
    }
}
