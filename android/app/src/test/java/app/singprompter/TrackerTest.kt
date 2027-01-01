package app.singprompter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Des paroles écrites pour ces essais : des lignes qui partagent leurs petits mots, deux lignes pareilles, des lignes courtes. */
private val SONG = listOf(
    "Le matin se lève sur la colline bleue",     // 0
    "Je prends mon vieux sac et mes souliers",   // 1
    "La route est longue jusqu'au village",      // 2
    "Et le vent me pousse dans le dos",          // 3
    "Demain je chanterai pour les oiseaux",      // 4
    "Ils me répondront sans me connaître",       // 5
    "La rivière coule sous le pont de bois",     // 6
    "Et je m'arrête pour boire un peu")          // 7

private val CHORUS = listOf("Oh la la la", "Oh la la la", "Viens danser avec moi", "Viens danser")

private val ENGLISH = listOf(
    "The kettle sings before the sun is up",
    "I lace my boots beside the kitchen door",
    "The road is long and no one knows my name",
    "But every mile is one I never walked before",
    "Tomorrow I will sing for the sparrows",
    "And they will answer from the wires",
    "The river runs beneath the wooden bridge",
    "And I will stop to drink a while")

/** Le suivi de la voix : la ligne allumée est celle qu'on chante. */
class TrackerTest {
    private val w = SONG.map { Lyrics.words(it) }

    @Test fun `la ligne suivante ne s'allume qu'une fois la ligne finie`() {
        val t = Tracker(SONG)
        assertNull("un seul mot ne suffit pas à s'y retrouver", t.track(w[0].take(1)))
        for (n in 2 until w[0].size) assertEquals("après $n mots de la première ligne", 0, t.track(w[0].take(n)))
        assertEquals("le dernier mot est chanté", 1, t.track(w[0]))
    }

    @Test fun `un dernier mot dont le téléphone doute encore ne fait pas passer à la ligne suivante`() {
        val t = Tracker(SONG)
        assertEquals(0, t.track(w[0], tail = 1))
        assertEquals(0, t.track(w[0], tail = 2))
        assertEquals("il est confirmé", 1, t.track(w[0]))
    }

    @Test fun `le premier mot de la ligne suivante l'allume, même incertain`() {
        val t = Tracker(SONG)
        assertEquals(0, t.track(w[0].dropLast(1)))
        assertEquals(1, t.track(w[0] + w[1].take(1), tail = 2))
    }

    @Test fun `un petit mot incertain ne suffit pas quand un mot a échappé au téléphone`() {
        val t = Tracker(SONG)
        // la fin de la ligne n'a pas été entendue, et le téléphone croit entendre « je », qui ouvre la ligne suivante
        val heard = w[0].dropLast(1) + "je"
        assertEquals(0, t.track(heard, tail = 1))
        assertEquals("il le confirme", 1, t.track(heard))
    }

    @Test fun `un mot long, lui, suffit`() {
        val t = Tracker(SONG)
        t.jumpToLine(3)
        assertEquals(4, t.track(w[3].dropLast(1) + "demain", tail = 1))
    }

    @Test fun `quand le téléphone corrige son dernier mot, la ligne allumée ne fait pas d'aller-retour`() {
        val t = Tracker(SONG)
        assertEquals(1, t.track(w[0]))
        assertEquals("il retire le dernier mot", 1, t.track(w[0].dropLast(1)))
        assertEquals("il en met un autre", 1, t.track(w[0].dropLast(1) + "zzz"))
        assertEquals("il le remet", 1, t.track(w[0]))
    }

    @Test fun `un mot de la ligne suivante entendu deux mots trop tôt ne suffit pas`() {
        val t = Tracker(SONG)
        t.jumpToLine(3)
        assertEquals(3, t.track(w[3].take(5)))
        // le téléphone croit un instant entendre le début de la ligne suivante, alors qu'il reste deux mots à chanter
        assertEquals(3, t.track(w[3].take(6) + "demain", tail = 2))
        // puis se reprend
        assertEquals(3, t.track(w[3].take(7), tail = 1))
        assertEquals(4, t.track(w[3]))
    }

    @Test fun `le dernier mot d'une ligne, même incertain, la finit dès qu'autre chose est entendu après lui`() {
        val t = Tracker(SONG)
        assertEquals(0, t.track(w[0], tail = 1))
        // le téléphone entend la suite sans la reconnaître : la voix n'en est plus à la première ligne
        assertEquals(1, t.track(w[0] + "zzz", tail = 2))
    }

    @Test fun `après des mots avalés par le téléphone, trois mots d'affilée de la ligne suivante suffisent`() {
        val t = Tracker(SONG)
        assertEquals(0, t.track(w[0].take(5)))
        // la fin de la ligne et le début de la suivante n'ont pas été entendus
        assertEquals(1, t.track(w[0].take(5) + w[1].subList(2, 5), tail = 3))
    }

    @Test fun `un seul mot, lui, ne suffit pas à sauter cinq mots`() {
        val t = Tracker(SONG)
        assertEquals(0, t.track(w[0].take(5)))
        assertEquals(0, t.track(w[0].take(5) + w[1].subList(4, 5), tail = 1))
    }

    @Test fun `un mot incertain ne fait pas sauter à une ligne qui commence pareil`() {
        val c = CHORUS.map { Lyrics.words(it) }
        val t = Tracker(CHORUS)
        t.jumpToLine(2)
        assertEquals(2, t.track(c[2].take(2)))
        // « avec » a échappé au téléphone ; « viens danser » ouvre aussi la ligne d'après, mais rien ne dit qu'on y est
        assertEquals(2, t.track(c[2].take(2) + c[2].takeLast(1), tail = 1))
        assertEquals("le dernier mot est confirmé", 3, t.track(c[2].take(2) + c[2].takeLast(1)))
    }

    @Test fun `une ligne touchée par erreur est quittée dès que les mots confirmés avancent dans la ligne d'avant`() {
        val t = Tracker(SONG)
        t.jumpToLine(4)
        assertEquals("un premier mot retrouvé plus haut ne suffit pas", 4, t.track(w[3].take(3)))
        assertEquals(3, t.track(w[3].take(4)))
        assertEquals(4, t.track(w[3]))
    }

    @Test fun `des mots étrangers à la chanson ne font pas bouger`() {
        val t = Tracker(SONG)
        assertNull(t.track(listOf("zzz", "yyy")))
        assertEquals(0, t.track(w[0].take(4)))
        assertEquals(0, t.track(w[0].take(4) + listOf("zzz", "yyy", "xxx")))
        assertEquals("et la suite est retrouvée", 0, t.track(w[0].take(4) + listOf("zzz", "yyy", "xxx") + w[0].subList(6, 7)))
    }

    @Test fun `deux petits mots qui se retrouvent plus loin ne font pas sauter, quatre mots d'affilée si`() {
        val t = Tracker(SONG)
        assertEquals(0, t.track(w[0].take(3)))
        assertEquals("« et le » ouvre aussi la ligne 3", 0, t.track(w[0].take(3) + w[3].take(2)))
        assertEquals("le chanteur a vraiment sauté", 3, t.track(w[0].take(3) + w[3].take(4)))
    }

    @Test fun `toucher une ligne fait repartir de là`() {
        val t = Tracker(SONG)
        t.jumpToLine(4)
        assertEquals(4, t.track(w[4].take(3)))
        assertEquals(5, t.track(w[4]))
        assertNull(Tracker(emptyList()).track(listOf("demain")))
        assertNull(t.track(emptyList()))
    }

    @Test fun `reprendre plus haut, il faut plus que deux mots pour revenir en arrière`() {
        val t = Tracker(SONG)
        val heard = ArrayList<String>()
        for (l in 0..5) for (x in w[l]) { heard.add(x); t.track(heard.takeLast(Listener.MEMORY)) }
        assertEquals(6, t.track(heard.takeLast(Listener.MEMORY)))
        heard.addAll(w[2].take(2))
        assertEquals(6, t.track(heard.takeLast(Listener.MEMORY)))
        heard.addAll(w[2].drop(2))
        assertEquals("la ligne 2 rechantée en entier", 3, t.track(heard.takeLast(Listener.MEMORY)))
    }

    @Test fun `deux lignes pareilles de suite sont suivies l'une après l'autre`() {
        val c = CHORUS.map { Lyrics.words(it) }
        val t = Tracker(CHORUS)
        val heard = ArrayList<String>()
        val shown = ArrayList<Int?>()
        for (l in c.indices) for (x in c[l]) { heard.add(x); shown.add(t.track(heard)) }
        //                  oh    la la la  oh la la la  viens danser avec moi  viens danser
        assertEquals(listOf(null, 0, 0, 1,  1, 1, 1, 2,  2, 2, 2, 3,            3, 3), shown)
    }

    @Test fun `des mots incertains qui se suivent peuvent faire avancer de plus d'une ligne`() {
        val t = Tracker(SONG)
        assertEquals(1, t.track(w[0]))
        assertEquals(1, t.track(w[0] + w[1].take(5), tail = 5))
        assertEquals(2, t.track(w[0] + w[1] + w[2].take(2), tail = 10))
    }
}

/**
 * Un chanteur et son téléphone, rejoués mot à mot. Le téléphone donne chaque mot dès qu'il croit l'entendre, sans en
 * être sûr, puis le confirme quelques mots plus tard ; il se trompe, avale des mots, et finit sa phrase aux silences.
 * À chaque mot chanté on regarde la ligne allumée : jamais en avance sur la voix, jamais d'aller-retour, jamais loin derrière.
 */
class SingerTest {
    private class Tok(val word: String, val line: Int, val last: Boolean)
    /** Ce que le suivi reçoit après le mot n° [sung] de la chanson : les derniers mots, ceux dont le téléphone doute, et leur compte depuis le début. */
    private class Step(val heard: List<String>, val tail: Int, val total: Int, val sung: Int)

    private fun toks(lines: List<String>): List<Tok> = lines.flatMapIndexed { i, l -> Lyrics.words(l).let { ws -> ws.mapIndexed { k, x -> Tok(x, i, k == ws.lastIndex) } } }

    /**
     * [loose] : nombre de mots dont le téléphone doute encore. [pause] : le chanteur respire à chaque fin de ligne, et le
     * téléphone finit sa phrase. [wrong] : mots mal entendus pour de bon. [deaf] : mots avalés. [first] : ce que le
     * téléphone croit d'abord entendre avant de se corriger. [takesBack] : il retire un instant le mot qu'il venait de donner.
     */
    private fun phone(toks: List<Tok>, loose: Int, pause: Boolean, wrong: (Int) -> Boolean = { false }, deaf: (Int) -> Boolean = { false },
                      first: (Int) -> String? = { null }, takesBack: (Int) -> Boolean = { false }): List<Step> {
        val steps = ArrayList<Step>()
        var finals = listOf<String>()
        var done = 0
        val phrase = ArrayList<String>()
        fun say(sung: Int, extra: String? = null) {
            val all = phrase + listOfNotNull(extra)
            steps.add(Step((finals + all).takeLast(Listener.MEMORY), minOf(loose, all.size), done + all.size, sung))
        }
        for ((k, t) in toks.withIndex()) {
            if (!deaf(k)) {
                first(k)?.let { say(k, it) }
                phrase.add(if (wrong(k)) "zzz" + t.word.reversed() else t.word)
                say(k)
                if (takesBack(k)) { val x = phrase.removeAt(phrase.lastIndex); say(k); phrase.add(x); say(k) }
            }
            if (pause && t.last) { finals = (finals + phrase).takeLast(Listener.MEMORY); done += phrase.size; phrase.clear(); steps.add(Step(finals, 0, done, k)) }
        }
        return steps
    }

    private class Run(val shown: List<Int?>, val early: Int, val back: Int, val late: Int)

    /** Rejoue la chanson et compte : les fois où la ligne allumée devance la voix, celles où elle recule, et son plus grand retard en mots. */
    private fun follow(lines: List<String>, steps: List<Step>): Run {
        val toks = toks(lines)
        // comme dans l'appli : la chanson s'ouvre sur sa première ligne
        val t = Tracker(lines).apply { jumpToLine(0) }
        var shown: Int? = 0
        var early = 0; var back = 0; var late = 0
        val all = ArrayList<Int?>()
        for (s in steps) {
            val now = t.track(s.heard, s.tail, s.total) ?: shown
            val tok = toks[s.sung]
            // la ligne suivante n'a le droit de s'allumer qu'une fois le dernier mot de la ligne chanté
            if (now != null && now > tok.line + (if (tok.last) 1 else 0)) early++
            if (now != null && shown != null && now < shown) back++
            // retard : nombre de mots déjà chantés dans la ligne de la voix alors que la ligne allumée est encore derrière
            if (now == null || now < tok.line) late = maxOf(late, s.sung - toks.indexOfFirst { it.line == tok.line } + 1)
            shown = now
            all.add(now)
        }
        return Run(all, early, back, late)
    }

    private fun check(name: String, lines: List<String>, steps: List<Step>, lateMax: Int) {
        val r = follow(lines, steps)
        assertEquals("$name : la ligne allumée a devancé la voix", 0, r.early)
        assertEquals("$name : la ligne allumée a reculé", 0, r.back)
        assertTrue("$name : la ligne allumée a eu ${r.late} mots de retard", r.late <= lateMax)
        assertEquals("$name : la chanson n'est pas suivie jusqu'au bout", lines.lastIndex, r.shown.last())
    }

    @Test fun `un téléphone qui entend tout, la ligne s'allume à son premier mot`() {
        for (lines in listOf(SONG, ENGLISH, CHORUS)) for (loose in 0..3) for (pause in listOf(true, false)) {
            val r = follow(lines, phone(toks(lines), loose, pause))
            assertEquals("doute sur $loose mots, pause $pause : en avance", 0, r.early)
            assertEquals("doute sur $loose mots, pause $pause : recule", 0, r.back)
            assertEquals("doute sur $loose mots, pause $pause : la fin", lines.lastIndex, r.shown.last())
            assertEquals("doute sur $loose mots, pause $pause : mots de retard", 0, r.late)
        }
    }

    @Test fun `un mot sur cinq mal entendu, un sur neuf avalé`() {
        for (lines in listOf(SONG, ENGLISH)) for (loose in 0..3) for (pause in listOf(true, false))
            check("doute sur $loose mots, pause $pause", lines, phone(toks(lines), loose, pause, wrong = { it % 5 == 4 }, deaf = { it % 9 == 8 }), lateMax = 3)
    }

    @Test fun `le téléphone se trompe d'abord sur un mot sur trois, puis se corrige`() {
        for (lines in listOf(SONG, ENGLISH)) for (loose in 1..3) for (pause in listOf(true, false))
            check("doute sur $loose mots, pause $pause", lines, phone(toks(lines), loose, pause, first = { if (it % 3 == 1) "zzz$it" else null }), lateMax = 1)
    }

    @Test fun `le téléphone retire puis remet le dernier mot de chaque ligne`() {
        for (lines in listOf(SONG, ENGLISH, CHORUS)) for (loose in 0..3) {
            val toks = toks(lines)
            check("doute sur $loose mots", lines, phone(toks, loose, pause = false, takesBack = { toks[it].last }), lateMax = 1)
        }
    }

    @Test fun `le début de chaque ligne échappe au téléphone, comme quand l'écoute redémarrait`() {
        for (lines in listOf(SONG, ENGLISH)) for (loose in 0..2) {
            val toks = toks(lines)
            check("doute sur $loose mots", lines, phone(toks, loose, pause = true, deaf = { it > 0 && toks[it - 1].last }), lateMax = 3)
        }
    }

    @Test fun `un chanteur qui tient sa dernière note, la ligne suivante attend que le mot soit confirmé`() {
        val toks = toks(SONG)
        val t = Tracker(SONG).apply { jumpToLine(0) }
        val heard = ArrayList<String>()
        var shown = 0
        for (tok in toks) {
            heard.add(tok.word)
            // le mot arrive, le téléphone en doute encore : la ligne du chanteur reste allumée, même sur son dernier mot
            shown = t.track(heard.takeLast(Listener.MEMORY), 1, heard.size) ?: shown
            assertEquals("« ${tok.word} » encore incertain", tok.line, shown)
            // il le confirme : la ligne suivante ne s'allume que si c'était le dernier de la ligne
            shown = t.track(heard.takeLast(Listener.MEMORY), 0, heard.size) ?: shown
            assertEquals("« ${tok.word} » confirmé", minOf(tok.line + (if (tok.last) 1 else 0), SONG.lastIndex), shown)
        }
    }
}
