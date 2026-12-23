package app.singprompter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** La mise en forme des paroles, vérifiée sur des cas réels. Chanson d'essai : « Hangman », traditionnel. */
class LyricsTest {
    private val official = """
        Hangman, hangman, slack your rope
        Slack it for a while
        I think I see my father coming
        Riding many a mile

        Father, have you brought me hope
        Or have you paid my fee
        Or have you come to see me hanging
        From the gallows tree

        Hangman, hangman, slack your rope
        Slack it for a while
        I think I see my mother coming
        Riding many a mile
    """.trimIndent()

    private fun text(secs: List<List<String>>) = secs.joinToString("\n\n") { it.joinToString("\n") }
    private fun typed(s: String) = Lyrics.typedLines(s.trimIndent())

    // ---------------------------------------------------------------- comparaison de textes

    @Test fun `norm ignore accents, majuscules et ponctuation`() {
        assertEquals("j ai le coeur leger", Lyrics.norm("J'ai le cœur léger !"))
        assertEquals(listOf("ou", "es", "tu"), Lyrics.words("Où es-tu ?"))
    }

    @Test fun `norm garde les autres alphabets`() {
        assertEquals(listOf("очи", "черные"), Lyrics.words("Очи чёрные,"))
        assertEquals(listOf("σαγαπω"), Lyrics.words("Σ'αγαπώ").let { listOf(it.joinToString("")) })
    }

    // ---------------------------------------------------------------- texte tapé ou collé : on n'y touche pas

    @Test fun `un texte tapé garde ses lignes, même celles qui commencent en minuscule`() {
        val secs = Lyrics.layout(typed("""
            Il est 5h30 ce matin
            et je pense à toi
            dans les années 80
            On dansait le MIA
        """))
        assertEquals(listOf(listOf("Il est 5h30 ce matin", "et je pense à toi", "dans les années 80", "On dansait le MIA")), secs)
    }

    @Test fun `un texte tapé garde ses couplets`() {
        val secs = Lyrics.layout(typed("""
            Un
            Deux
            Trois

            Quatre
            Cinq
        """), official)
        assertEquals(listOf(listOf("Un", "Deux", "Trois"), listOf("Quatre", "Cinq")), secs)
    }

    @Test fun `collé d'un seul bloc, une chanson connue reçoit les couplets officiels, sans une ligne de plus`() {
        val mine = typed("""
            Hangman, hangman, slack your rope
            Slack it for a while
            I think I see my father coming
            Riding many a mile
            Father, have you brought me hope
            Or have you paid my fee
            Or have you come to see me hanging
            From the gallows tree
            I think I see my mother coming
        """)
        val secs = Lyrics.layout(mine, official)
        assertEquals(listOf(4, 4, 1), secs.map { it.size })
        assertEquals(mine, secs.flatten())
    }

    @Test fun `l'arrangement personnel d'un chanteur n'est jamais remis dans l'ordre officiel`() {
        val mine = typed("""
            Father, have you brought me hope
            Or have you paid my fee
            Or have you come to see me hanging
            From the gallows tree
            Hangman, hangman, slack your rope
            Slack it for a while
        """)
        assertEquals(listOf(mine.take(4), mine.drop(4)), Lyrics.layout(mine, official))
    }

    @Test fun `une reprise de plus que la version officielle reste`() {
        val mine = typed(official.replace("\n\n", "\n") + "\nRiding many a mile")
        assertEquals(mine, Lyrics.layout(mine, official).flatten())
    }

    @Test fun `une ligne inconnue de la version officielle reste à sa place`() {
        val secs = Lyrics.layout(typed("""
            Hangman, hangman, slack your rope
            Slack it for a while
            (parlé) Attends encore un peu
            I think I see my father coming
            Riding many a mile
        """), official)
        assertEquals(listOf("Hangman, hangman, slack your rope", "Slack it for a while", "(parlé) Attends encore un peu", "I think I see my father coming", "Riding many a mile"),
            secs.flatten().take(5))
    }

    @Test fun `aucune ligne tapée n'est perdue, quelle que soit la version officielle`() {
        val mine = typed("""
            Hangman, hangman, slack your rope
            ma ligne à moi
            Slack it for a while
            x2
            Une fin que personne ne connaît
        """)
        for (o in listOf(official, "", "Slack it for a while\nHangman, hangman, slack your rope")) {
            val out = Lyrics.layout(mine, o).flatten()
            for (l in mine) assertTrue("perdue : $l", l in out)
        }
    }

    @Test fun `un repère au-dessus de son couplet devient un blanc, seul il reste affiché`() {
        val l = typed("""
            [Couplet 1]
            Un
            Deux
            [Refrain]
            La la

            Trois
            [Refrain]
        """)
        assertEquals(listOf("", "Un", "Deux", "", "La la", "", "Trois", "[Refrain]"), l)
        assertEquals(listOf("Un", "Deux"), Lyrics.typedLines("[00:12.50]Un\n[00:15.00] Deux"))
    }

    @Test fun `le texte corrigé à la main est repris tel quel`() {
        assertEquals(listOf(listOf("a", "b"), listOf("c")), Lyrics.fromEdited("a\nb\n\n\n  c  \n"))
    }

    // ---------------------------------------------------------------- captures d'écran

    private val shot1 = listOf("Hangman", "Tia Blake", "Hangman, hangman, slack your rope", "Slack it for a while", "I think I see my father", "coming", "Riding many a mile", "",
        "Father, have you brought me hope", "Or have you paid my fee", "Or, hRVANOU corge to.See", "hanginc")
    private val shot2 = listOf("Hangman", "Tia Blake", "Or have you paid my fee", "Or have you come to see me", "hanging", "From the gallows tree", "Nl80 12:13 l")

    @Test fun `captures YouTube Music, vers recollés, déchets et en-tête retirés, recouvrement fusionné`() {
        val lines = Lyrics.fromShots(listOf(Lyrics.cleanOcr(shot1), Lyrics.cleanOcr(shot2)))
        assertEquals(listOf("Hangman, hangman, slack your rope", "Slack it for a while", "I think I see my father coming", "Riding many a mile", "",
            "Father, have you brought me hope", "Or have you paid my fee", "Or have you come to see me hanging", "From the gallows tree"), lines)
        assertEquals(2, Lyrics.layout(lines, typed = false).size)
    }

    @Test fun `captures d'une chanson connue, ses lignes dans son ordre avec les couplets officiels`() {
        val lines = Lyrics.fromShots(listOf(Lyrics.cleanOcr(shot1), Lyrics.cleanOcr(shot2)), "Hangman", "Tia Blake")
        val secs = Lyrics.layout(lines, official, typed = false)
        assertEquals(listOf(4, 4), secs.map { it.size })
        assertEquals(lines.filter { it.isNotBlank() }, secs.flatten())
    }

    @Test fun `captures qui se recouvrent mal, les doublons disparaissent et rien d'autre`() {
        val a = listOf("Hangman, hangman, slack your rope", "Slack it for a while", "I think I see my father coming", "Riding many a mile", "Father, have you brought me hope")
        val b = listOf("Riding many", "Father, have you brought me hope", "Or have you paid my fee", "Une ligne que la base ne connaît pas", "Or have you come to see me hanging", "From the gallows tree")
        val lines = Lyrics.fromShots(listOf(a, b))
        assertEquals(2, lines.count { it == "Father, have you brought me hope" })
        val secs = Lyrics.layout(lines, official, typed = false)
        assertEquals(listOf(a.take(4), listOf("Father, have you brought me hope", "Riding many", "Or have you paid my fee", "Une ligne que la base ne connaît pas", "Or have you come to see me hanging", "From the gallows tree")), secs)
    }

    @Test fun `captures dans le désordre, l'ordre officiel l'emporte`() {
        val a = listOf("Father, have you brought me hope", "Or have you paid my fee", "Or have you come to see me hanging", "From the gallows tree")
        val b = listOf("Hangman, hangman, slack your rope", "Slack it for a while", "I think I see my father coming", "Riding many a mile")
        val secs = Lyrics.layout(Lyrics.fromShots(listOf(a, b)), official, typed = false)
        assertEquals(b, secs[0]); assertEquals(a, secs[1])
    }

    @Test fun `une seule capture, on ne retire pas ses deux premières lignes dans le doute`() {
        val lines = Lyrics.fromShots(listOf(listOf("Oh Mary", "Sweet Mary", "Come back to me")))
        assertEquals(listOf("Oh Mary", "Sweet Mary", "Come back to me"), lines)
    }

    @Test fun `deux lectures un peu différentes de la même ligne se recouvrent`() {
        val a = listOf("Un premier vers", "Le deuxième vers de la chanson")
        val b = listOf("Le deuxieme vers de la chanscn", "Et le troisième")
        assertEquals(listOf("Un premier vers", "Le deuxième vers de la chanson", "Et le troisième"), Lyrics.mergeLines(a, b))
    }

    @Test fun `libellés et barre d'état retirés, vraies paroles gardées`() {
        val clean = Lyrics.cleanOcr(listOf("12:13", "À SUIVRE  PAROLES  CONNEXE", "Source : Musixmatch", "87 %", "Suivant le vent", "Source de ma joie", "Paroles en l'air", "100% pur amour fou"))
        assertEquals(listOf("Suivant le vent", "Source de ma joie", "Paroles en l'air", "100% pur amour fou"), clean)
    }

    @Test fun `une ligne illisible est reconnue, pas une vraie parole`() {
        for (g in listOf("Or, hRVANOU corge to.See", "Nl80 12:13 l", "Or, artageti corA Taduiree")) assertTrue(g, Lyrics.garbage(g))
        for (ok in listOf("Il est 5h30 ce matin", "Rendez-vous à 12:30 sous l'horloge", "Les années 80", "J'ai 20 ans", "McDonald et iPhone", "L'Amour à la plage", "NEW YORK, New York", "24K magic in the air"))
            assertFalse(ok, Lyrics.garbage(ok))
    }

    @Test fun `des paroles tout en minuscules ne sont pas recollées`() {
        val l = listOf("je marche seul", "dans les rues", "sans témoin", "sans personne")
        assertEquals(l, Lyrics.joinWraps(l))
    }

    // ---------------------------------------------------------------- version officielle

    @Test fun `lignes coupées plus fin ou plus gros que la version officielle`() {
        val fine = listOf("Hangman, hangman,", "slack your rope a little", "Slack it for a while", "Hangman, hangman,", "slack your rope a little")
        val o = "Hangman, hangman, slack your rope a little\nSlack it for a while\n\nHangman, hangman, slack your rope a little"
        assertEquals(listOf(fine.take(3), fine.drop(3)), Lyrics.follow(fine, o, false))
        val wide = listOf("Hangman, hangman, slack your rope, slack it for a while", "I think I see my father coming", "Hangman, hangman, slack your rope, slack it for a while")
        val o2 = "Hangman, hangman, slack your rope\nSlack it for a while\nI think I see my father coming\n\nHangman, hangman, slack your rope\nSlack it for a while"
        assertEquals(listOf(wide.take(2), wide.drop(2)), Lyrics.follow(wide, o2, false))
    }

    @Test fun `une version officielle sans couplets ne change rien aux blancs des captures`() {
        val lines = listOf("Hangman, hangman, slack your rope", "Slack it for a while", "", "I think I see my father coming", "Riding many a mile")
        assertEquals(listOf(lines.take(2), lines.drop(3)), Lyrics.layout(lines, official.replace("\n\n", "\n"), typed = false))
        assertNull(Lyrics.follow(lines, "Rien à voir\nAvec cette chanson", true))
    }

    // ---------------------------------------------------------------- découpage automatique

    @Test fun `sans blancs, des couplets de quatre lignes et le refrain repéré`() {
        val l = listOf("a1", "a2", "a3", "a4", "R1", "R2", "b1", "b2", "b3", "R1", "R2", "c1", "c2")
        assertEquals(listOf(listOf("a1", "a2", "a3", "a4"), listOf("R1", "R2", "b1", "b2"), listOf("b3"), listOf("R1", "R2", "c1", "c2")).flatten(), Lyrics.autoSections(l).flatten())
        assertTrue(Lyrics.autoSections(l).any { it.first() == "R1" })
        assertEquals(listOf(listOf("un", "deux", "trois")), Lyrics.sectionize(listOf("un", "deux", "trois")))
    }

    @Test fun `une ligne trop longue est coupée à une pause, sans perdre un mot`() {
        val line = "Or have you come to see me hanging, hanging from the gallows tree"
        val parts = Lyrics.splitLine(line, 30)
        assertTrue(parts.size >= 2)
        assertTrue(parts.all { it.length <= 34 })
        assertEquals(Lyrics.words(line), parts.flatMap { Lyrics.words(it) })
        assertEquals(listOf("Court"), Lyrics.splitLine("Court", 30))
    }

    @Test fun `la langue d'écoute est devinée, sinon c'est celle du téléphone`() {
        assertEquals("en-US", Lyrics.guessLang("I think I see my father coming, riding many a mile", "fr-FR"))
        assertEquals("fr-FR", Lyrics.guessLang("Je pense à toi dans les rues de la ville", "en-US"))
        assertEquals("ja-JP", Lyrics.guessLang("さくら さくら", "ja-JP"))
    }

    @Test fun `la variante régionale du téléphone est gardée quand c'est la même langue`() {
        assertEquals("en-GB", Lyrics.guessLang("I think I see my father coming, riding many a mile", "en-GB"))
        assertEquals("fr-CA", Lyrics.guessLang("Je pense à toi dans les rues de la ville", "fr-CA"))
    }

    @Test fun `une langue qu'on ne sait pas reconnaître reste celle du téléphone`() {
        // du néerlandais : « de » et « in » existent aussi en espagnol et en anglais, ça ne suffit pas
        assertEquals("nl-NL", Lyrics.guessLang("Ik hou van jou, de zon schijnt in mijn hart vandaag en morgen weer opnieuw voor altijd samen", "nl-NL"))
    }

    @Test fun `un texte tapé garde ses blancs, même autour de très gros blocs`() {
        val a = (1..12).map { "Premier bloc ligne $it" }
        val b = (1..11).map { "Second bloc ligne $it" }
        val secs = Lyrics.layout(a + "" + b)
        assertEquals(a + b, secs.flatten())
        // le blanc de l'utilisateur est toujours là : aucun couplet ne mélange les deux blocs
        assertTrue(secs.none { sec -> sec.any { it in a } && sec.any { it in b } })
        assertTrue(secs.all { it.size <= 10 })
    }

    @Test fun `l'IA du téléphone ne peut que poser des blancs`() {
        val lines = (0..11).map { "Ligne $it" }
        assertEquals(listOf(lines.subList(0, 4), lines.subList(4, 8), lines.subList(8, 12)), Lyrics.cut(lines, listOf(0, 4, 8)))
        // réponse en désordre, avec des numéros qui n'existent pas ou répétés : rien n'est perdu ni déplacé
        val odd = Lyrics.cut(lines, listOf(8, 4, 4, 99, -3, 12))
        assertEquals(lines, odd!!.flatten())
        assertEquals(3, odd.size)
    }

    @Test fun `une réponse de l'IA qui ne découpe rien ou qui émiette est refusée`() {
        val lines = (0..11).map { "Ligne $it" }
        assertNull(Lyrics.cut(lines, emptyList()))
        assertNull(Lyrics.cut(lines, listOf(0)))
        assertNull(Lyrics.cut(lines, (0..11).toList()))
        assertNull(Lyrics.cut(emptyList(), listOf(1, 2)))
    }

    @Test fun `un couplet trop long proposé par l'IA est recoupé`() {
        val lines = (0..15).map { "Ligne $it" }
        val secs = Lyrics.cut(lines, listOf(12))!!
        assertEquals(lines, secs.flatten())
        assertTrue(secs.all { it.size <= 10 })
    }

    @Test fun `une chanson d'avant la version 3 est remise en forme sans rien inventer`() {
        val old = listOf(listOf("Hangman", "Tia Blake", "Hangman, hangman, slack your rope", "Slack it for a while"), listOf("I think I see my father", "coming", "Riding many a mile", "Or, hRVANOU corge to.See"),
            listOf("hanginc", "Hangman", "Tia Blake", "From the gallows tree"))
        assertEquals(listOf("Hangman, hangman, slack your rope", "Slack it for a while", "I think I see my father coming", "Riding many a mile", "From the gallows tree"),
            Lyrics.relayout(old, "Hangman", "Tia Blake").flatten())
    }
}

/** Le suivi de la voix : la ligne allumée avance avec les mots entendus. */
class TrackerTest {
    private val lines = listOf("Hangman, hangman, slack your rope", "Slack it for a while", "I think I see my father coming", "Riding many a mile",
        "Father, have you brought me hope", "Or have you paid my fee", "Or have you come to see me hanging", "From the gallows tree")

    @Test fun `la ligne suit les mots chantés et s'allume un peu avant la fin`() {
        val t = Tracker(lines)
        assertNull(t.track(listOf("hangman")))
        assertEquals(0, t.track(listOf("hangman", "hangman", "slack")))
        assertEquals(1, t.track(listOf("hangman", "hangman", "slack", "your", "rope")))
        assertEquals(2, t.track(listOf("slack", "it", "for", "a", "while")))
        assertEquals(2, t.track(listOf("i", "think", "i", "see", "my")))
    }

    @Test fun `des mots mal entendus ou étrangers à la chanson ne font pas sauter`() {
        val t = Tracker(lines)
        t.track(listOf("hangman", "hangman", "slack"))
        assertNull(t.track(listOf("bonjour", "tout", "le", "monde")))
        assertEquals(2, t.track(listOf("i", "sink", "i", "see", "my")))
        assertEquals(3, t.track(listOf("i", "sink", "i", "see", "my", "fathers")))
    }

    @Test fun `toucher une ligne fait repartir de là`() {
        val t = Tracker(lines)
        t.jumpToLine(4)
        assertEquals(5, t.track(listOf("father", "have", "you", "brought", "me", "hope")))
        assertNull(Tracker(emptyList()).track(listOf("rien")))
    }
}
