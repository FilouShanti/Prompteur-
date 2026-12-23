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

    @Test fun `on ne coupe ni après un guillemet ouvrant ni avant une ponctuation`() {
        val lines = listOf("Le vent me dit « reviens, reviens »", "Mais où es-tu donc passée ce soir ?", "Il m'a dit ( tout bas ) de partir")
        for (max in listOf(14, 19, 22, 23, 30)) for (l in lines) {
            val parts = Lyrics.splitLine(l, max)
            assertTrue("$max : $parts", parts.none { it.endsWith("«") || it.endsWith("(") || it.startsWith("»") || it.startsWith("?") || it.startsWith(")") })
            assertEquals(Lyrics.words(l), parts.flatMap { Lyrics.words(it) })
        }
        assertEquals(listOf("Le vent me dit", "« reviens,", "reviens »"), Lyrics.splitLine("Le vent me dit « reviens, reviens »", 23))
    }

    @Test fun `une ligne ordinaire est coupée comme avant`() {
        assertEquals(listOf("I row against", "the current", "and I sing to", "keep the time"), Lyrics.splitLine("I row against the current and I sing to keep the time", 23))
        assertEquals(listOf("The valley wakes", "up slowly"), Lyrics.splitLine("The valley wakes up slowly", 23))
        assertEquals(listOf("The river knows the way"), Lyrics.splitLine("The river knows the way", 23))
    }

    @Test fun `les signes larges et les capitales comptent pour la place qu'ils prennent`() {
        assertEquals(26, Lyrics.width("The valley wakes up slowly"))
        // douze signes japonais prennent plus de place que vingt-trois lettres
        val japanese = "あおい そらの したで うたう"
        assertTrue(Lyrics.width(japanese) > 23)
        val parts = Lyrics.splitLine(japanese, 23)
        assertEquals(2, parts.size)
        assertTrue(parts.all { Lyrics.width(it) <= 23 })
        assertEquals(japanese.split(' '), parts.flatMap { it.split(' ') })
        assertEquals(listOf("오늘 밤 우리는 노래해요"), Lyrics.splitLine("오늘 밤 우리는 노래해요", 23))
        // tout en capitales : un quart de place en plus
        assertEquals(listOf("LE FLEUVE CONNAIT", "LE CHEMIN"), Lyrics.splitLine("LE FLEUVE CONNAIT LE CHEMIN", 23))
        assertEquals(listOf("Le Chemin Du Fleuve"), Lyrics.splitLine("Le Chemin Du Fleuve", 23))
    }

    @Test fun `la rangée d'onglets d'une appli de musique est reconnue, pas une parole`() {
        assertTrue(Lyrics.tabBar("UP NEXT LYRICS RELATED"))
        assertTrue(Lyrics.tabBar("À SUIVRE  PAROLES  SIMILAIRES"))
        assertTrue(Lyrics.tabBar("A SUIVRE | PAROLES"))
        for (l in listOf("Lyrics", "Lyrics lyrics", "Paroles", "These lyrics are related to you", "Morning on the river")) assertFalse(l, Lyrics.tabBar(l))
    }

    @Test fun `la rangée d'onglets est reconnue même quand ses accents sont mal lus`() {
        for (l in listOf("A SUIVRE PAROLES SIMILAIRES", "Á SUIVRE  PAROLES  SIMILAIRES", "À SUIVRE · PAROLES", "Up next - Lyrics - Related")) assertTrue(l, Lyrics.tabBar(l))
        // les mêmes libellés, seuls sur une ligne, ne sont pas des paroles
        assertEquals(listOf("Morning on the river"), Lyrics.cleanOcr(listOf("A SUIVRE", "SIMILAIRES", "Morning on the river")))
    }

    @Test fun `au-dessus des onglets, le titre et l'artiste sont les deux dernières lignes`() {
        // même si l'artiste s'écrit sans majuscules, ou si autre chose est écrit plus haut
        assertEquals(listOf("Carry Me Home", "the river band"), Lyrics.titleArtist(listOf("Carry Me Home", "the river band"), true))
        assertEquals(listOf("Morning Song", "The River Band"), Lyrics.titleArtist(listOf("Live", "Morning Song", "The River Band"), true))
        // un titre où figure un mot d'onglet reste un titre, puisque les onglets sont plus bas
        assertEquals(listOf("Lyrics for the river", "The River Band"), Lyrics.titleArtist(listOf("Lyrics for the river", "The River Band"), true))
        // une seule ligne lisible : pas d'en-tête sûr, mais de quoi chercher la chanson
        assertEquals(emptyList<String>(), Lyrics.titleArtist(listOf("12:13 80 %", "Carry Me Home"), true))
        assertEquals(listOf("Carry Me Home"), Lyrics.titleHints(listOf("12:13 80 %", "Carry Me Home"), true))
        assertEquals(listOf("Carry Me Home The River Band", "Carry Me Home", "The River Band"), Lyrics.titleHints(listOf("Live", "Carry Me Home", "The River Band"), true))
    }

    @Test fun `sans onglets reconnus, l'en-tête doit avoir l'air d'un titre et d'un nom`() {
        assertEquals(listOf("Carry Me Home", "The River Band"),
            Lyrics.titleArtist(listOf("12:13", "Carry Me Home", "The River Band", "UP NEXT", "Morning on the river"), false))
        // deux lignes de paroles ordinaires ne font pas un titre et un artiste
        assertEquals(emptyList<String>(), Lyrics.titleArtist(listOf("Morning on the river", "Light across the water", "I row against the current"), false))
        // un libellé de l'appli n'est pas un titre, « la suivre » n'est pas un libellé
        assertEquals(emptyList<String>(), Lyrics.titleArtist(listOf("A suivre", "The River Band"), false))
        assertEquals(listOf("Je veux la suivre", "The River Band"), Lyrics.titleArtist(listOf("Je veux la suivre", "The River Band"), false))
        assertEquals(listOf("Carry Me Home The River Band", "Carry Me Home", "The River Band"), Lyrics.titleHints(listOf("Carry Me Home", "The River Band", "Morning on the river"), false))
    }

    @Test fun `une capture aux onglets reconnus n'a plus d'en-tête, ses premières lignes sont des paroles`() {
        val a = listOf("Carry me home", "Tonight", "The river knows the way")
        val b = listOf("Carry me home", "Tonight", "The valley falls asleep")
        val up = listOf("Carry Me Home", "The River Band")
        // deux captures qui commencent par les deux mêmes lignes : ce n'est pas un en-tête répété
        assertEquals(a + "" + b, Lyrics.fromShots(listOf(a, b), above = listOf(up, up)))
        // ni quand la chanson est reconnue et que son premier vers est aussi son titre
        assertEquals(a + "" + b, Lyrics.fromShots(listOf(a, b), "Carry Me Home", "The River Band", listOf(up, up)))
    }

    @Test fun `l'en-tête lu au-dessus des onglets d'une capture est retiré du haut d'une autre`() {
        val a = listOf("Morning on the river", "Light across the water", "The valley wakes up slowly")
        val b = listOf("Carry Me Home", "the river band", "Evening on the river", "Stars across the water")
        assertEquals(a + "" + b.drop(2), Lyrics.fromShots(listOf(a, b), above = listOf(listOf("Carry Me Home", "the river band"), null)))
        // sans cette lecture, rien ne dit que ces deux lignes ne sont pas des paroles : on les garde
        assertTrue(Lyrics.fromShots(listOf(a, b)).any { "river band" in it })
    }

    @Test fun `la langue des paroles l'emporte sur celle du téléphone quand elle est nette`() {
        assertEquals("it", Lyrics.listenLang(listOf("it" to .98f, "fr" to .01f), listOf("fr-FR")))
        assertEquals("id", Lyrics.listenLang(listOf("id" to .7f, "ms" to .3f), listOf("en-US")))
        // quelques mots d'anglais dans une chanson française ne font pas une chanson anglaise
        assertEquals("fr", Lyrics.listenLang(listOf("fr" to .8f, "en" to .15f), listOf("en-US")))
    }

    @Test fun `des paroles dans une langue du téléphone sont écoutées dans cette langue, avec son pays`() {
        assertEquals("en-GB", Lyrics.listenLang(listOf("en" to .99f), listOf("en-GB")))
        assertEquals("fr-CA", Lyrics.listenLang(listOf("fr" to .97f), listOf("fr-CA")))
        // la deuxième langue du téléphone compte aussi
        assertEquals("es-US", Lyrics.listenLang(listOf("es" to .99f), listOf("en-US", "es-US")))
        // le norvégien du téléphone s'écrit « nb », celui du détecteur « no »
        assertEquals("nb-NO", Lyrics.listenLang(listOf("no" to .9f), listOf("nb-NO")))
        // une langue voisine arrivée un peu devant ne chasse pas celle du téléphone
        assertEquals("hr-HR", Lyrics.listenLang(listOf("bs" to .5f, "hr" to .45f), listOf("hr-HR")))
        assertEquals("hr-HR", Lyrics.listenLang(listOf("bs" to .5f, "hr" to .45f), listOf("de-DE", "hr-HR")))
    }

    @Test fun `quand la langue des paroles ne ressort pas, on ne tranche pas`() {
        // l'appelant garde alors la langue qu'avait la chanson, ou prend la langue principale du téléphone
        assertNull(Lyrics.listenLang(emptyList(), listOf("ja-JP", "en-US")))
        assertNull(Lyrics.listenLang(listOf("und" to 1f), listOf("ja-JP")))
        assertNull(Lyrics.listenLang(listOf("es" to .4f, "pt" to .35f), listOf("de-DE")))
        // un texte où le détecteur ne fait que deviner ne devient pas « dans la langue du téléphone » pour autant
        assertNull(Lyrics.listenLang(listOf("en" to .08f, "de" to .05f), listOf("en-US")))
        assertNull(Lyrics.listenLang(listOf("fr" to .15f), listOf("fr-FR")))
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

/**
 * Le suivi dans d'autres langues, sans téléphone ni chanteur : on rejoue ce qu'envoie la reconnaissance vocale
 * (les mots un par un, sans ponctuation, un mot sur cinq mal entendu, un sur neuf avalé) et on vérifie qu'à la fin
 * de chaque vers la page est bien sur ce vers ou sur le suivant. Chansons traditionnelles ou vers écrits pour l'essai.
 */
class LanguagesTest {
    /** Ligne affichée à la fin de chaque vers chanté. */
    private fun sing(lines: List<String>, heardAs: (String) -> String = { it }): List<Int?> {
        val t = Tracker(lines)
        val heard = ArrayList<String>()
        var n = 0
        return lines.map { line ->
            var shown: Int? = null
            for (w in Lyrics.words(heardAs(line))) {
                n++
                if (n % 9 == 0) continue                               // mot avalé
                heard.add(if (n % 5 == 0) "zzz" + w.reversed() else w) // mot mal entendu
                t.track(heard.takeLast(Listener.MEMORY))?.let { shown = it }
            }
            shown
        }
    }

    private fun follows(vararg lines: String, heardAs: (String) -> String = { it }) {
        val l = lines.toList()
        val shown = sing(l, heardAs)
        // le premier vers peut ne pas suffire à s'y retrouver ; ensuite, jamais en retard, jamais plus d'un vers d'avance
        for (i in 1 until l.size) assertTrue("vers $i : page sur ${shown[i]} — $shown", shown[i] == i || shown[i] == minOf(i + 1, l.lastIndex))
    }

    @Test fun `espagnol`() = follows(
        "De la Sierra Morena, cielito lindo, vienen bajando", "Un par de ojitos negros, cielito lindo, de contrabando",
        "Ay, ay, ay, ay, canta y no llores", "Porque cantando se alegran, cielito lindo, los corazones",
        "Ese lunar que tienes, cielito lindo, junto a la boca", "No se lo des a nadie, cielito lindo, que a mí me toca")

    @Test fun `allemand`() = follows(
        "Die Gedanken sind frei, wer kann sie erraten", "Sie fliehen vorbei wie nächtliche Schatten",
        "Kein Mensch kann sie wissen, kein Jäger erschießen", "Es bleibet dabei: die Gedanken sind frei",
        "Ich denke, was ich will und was mich beglücket", "Doch alles in der Still und wie es sich schicket")

    @Test fun `italien`() = follows(
        "La luna sopra il fiume questa sera", "Io canto piano per non svegliarti", "Il vento porta via la mia canzone",
        "E la riporta a casa domattina", "Dormi, amore mio, che il giorno è lontano", "Io resto qui a guardare le stelle")

    @Test fun `portugais`() = follows(
        "Eu vou cantar para o mar esta noite", "A lua cheia ilumina o caminho", "Não há estrada sem pedra nem saudade",
        "O meu coração conhece a canção", "Vem comigo até ao fim da madrugada", "Que o rio sabe sempre onde vai")

    @Test fun `russe`() = follows(
        "Калинка, калинка, калинка моя", "В саду ягода малинка, малинка моя", "Под сосною, под зелёною",
        "Спать положите вы меня", "Ай-люли, люли, ай-люли", "Спать положите вы меня")

    @Test fun `grec`() = follows(
        "Το φεγγάρι πάνω από τη θάλασσα", "Τραγουδώ για σένα απόψε", "Ο άνεμος φέρνει τη φωνή σου",
        "Και η νύχτα γίνεται φως", "Μείνε κοντά μου ως το πρωί", "Να δούμε μαζί την αυγή")

    @Test fun `turc`() = follows(
        "Üsküdar'a gider iken aldı da bir yağmur", "Kâtibimin setresi uzun, eteği çamur",
        "Kâtip uykudan uyanmış, gözleri mahmur", "Kâtip benim, ben kâtibin, el ne karışır",
        "Kâtibime kolalı da gömlek ne güzel yaraşır", "Üsküdar'a gider iken bir mendil buldum")

    @Test fun `coréen`() = follows(
        "아리랑 아리랑 아라리요", "아리랑 고개로 넘어간다", "나를 버리고 가시는 님은", "십리도 못가서 발병난다",
        "청천 하늘엔 잔별도 많고", "우리네 가슴엔 희망도 많다")

    @Test fun `vietnamien`() = follows(
        "Trăng lên trên dòng sông đêm nay", "Em hát cho anh nghe một bài", "Gió mang lời ca bay về xa",
        "Qua bao cánh đồng và núi cao", "Mai này ta về thăm quê cũ", "Nghe tiếng mẹ ru bên hiên nhà")

    @Test fun `arabe, paroles écrites avec les voyelles, reconnues sans`() = follows(
        "القَمَرُ فَوْقَ النَّهْرِ هذِهِ اللَّيْلَة", "أُغَنِّي لِلْبَحْرِ أُغْنِيَةً قَدِيمَة", "وَالرِّيحُ تَحْمِلُ صَوْتِي إِلَى البَعِيد",
        "إِلَى بَيْتِنَا الصَّغِيرِ عَلَى التَّلّ", "يَا لَيْلُ طُلْ وَيَا نَجْمُ اسْهَرْ", "حَتَّى يَعُودَ الحَبِيبُ مِنَ السَّفَر",
        heardAs = { it.replace(Regex("[\\u064B-\\u0652]"), "") })

    @Test fun `hébreu, paroles écrites avec les points-voyelles, reconnues sans`() = follows(
        "הִנֵּה מַה טּוֹב וּמַה נָּעִים", "שֶׁבֶת אַחִים גַּם יָחַד", "הַלַּיְלָה יוֹרֵד עַל הָעִיר", "וְהָרוּחַ שָׁרָה בָּעֵצִים",
        "אֲנִי שָׁר לָךְ שִׁיר יָשָׁן", "עַד שֶׁיַּעֲלֶה הַבֹּקֶר",
        heardAs = { it.replace(Regex("[\\u0591-\\u05C7]"), "") })

    @Test fun `hindi, les signes voyelles ne coupent pas les mots`() {
        assertEquals(listOf("रघपति", "राघव", "राजा", "राम"), Lyrics.words("रघुपति राघव राजा राम"))
        follows("रघुपति राघव राजा राम", "पतित पावन सीता राम", "ईश्वर अल्लाह तेरो नाम", "सब को सन्मति दे भगवान",
            "चाँद नदी के ऊपर आज की रात", "मैं गाता हूँ सागर के लिए पुराना गीत")
    }

    @Test fun `japonais, chinois, thaï, limite connue, des langues sans espaces ne sont pas suivies`() {
        // toute la ligne ne fait qu'un « mot » : la page ne bouge pas toute seule, on avance en touchant les lignes
        assertEquals(1, Lyrics.words("さくらさくら弥生の空は").size)
        assertEquals(listOf(null, null), sing(listOf("さくらさくら弥生の空は", "見渡すかぎり"), heardAs = { it.take(4) }))
    }
}
