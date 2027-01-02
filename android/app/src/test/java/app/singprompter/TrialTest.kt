package app.singprompter

import app.singprompter.Ear.Way.EMBEDDED
import app.singprompter.Ear.Way.OFFLINE
import app.singprompter.Ear.Way.ONLINE
import app.singprompter.Ear.Way.PHONE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La version d'essai : cinq réglages d'écoute numérotés, à comparer sur un vrai téléphone. Chacun impose une façon
 * d'écouter tant qu'elle marche, et rien de ce qu'on y apprend ne doit changer ce que fait l'appli hors essai.
 * Les paroles sont inventées pour ces essais.
 */
class TrialTest {
    private var got = Heard()
    private fun listener(ear: FakeEar) = Listener(ear, { got = it }, {})
    private val lines = listOf("Le matin se lève", "sur la colline bleue", "Le matin se lève")

    @Test fun `les numéros du menu`() {
        assertEquals(listOf(0, 1, 2, 3, 4, 5), Trial.entries.map { it.number })
        for (t in Trial.entries) assertEquals(t, Trial.of(t.number))
        assertEquals("un numéro inconnu : pas d'essai", Trial.AUTO, Trial.of(9)); assertEquals(Trial.AUTO, Trial.of(-1))
        // chaque essai ne change qu'une chose par rapport au premier
        assertEquals(OFFLINE, Trial.OFFLINE.only); assertFalse(Trial.OFFLINE.hints || Trial.OFFLINE.old || Trial.OFFLINE.fetch)
        assertEquals(OFFLINE, Trial.HINTS.only); assertTrue(Trial.HINTS.hints)
        assertEquals(ONLINE, Trial.ONLINE.only); assertFalse(Trial.ONLINE.hints)
        assertEquals(EMBEDDED, Trial.EMBEDDED.only); assertTrue(Trial.EMBEDDED.fetch)
        assertEquals(PHONE, Trial.DEFAULT.only); assertTrue(Trial.DEFAULT.old)
    }

    @Test fun `chaque essai commence par sa façon d'écouter, et le journal dit lequel`() {
        for ((t, way) in listOf(Trial.OFFLINE to OFFLINE, Trial.HINTS to OFFLINE, Trial.ONLINE to ONLINE, Trial.EMBEDDED to EMBEDDED, Trial.DEFAULT to PHONE)) {
            val ear = FakeEar(phone = true); val l = listener(ear)
            l.start("fr-FR", t, lines)
            assertEquals("essai n°${t.number}", way, ear.last.way)
            assertTrue(ear.notes.toString(), ear.notes.any { it == "chanson en fr-FR, essai n°${t.number}" })
            // et il s'y tient d'une écoute à l'autre
            ear.pass(300); ear.last.to.alive(); ear.pass(2000); ear.last.to.words("le matin", true)
            ear.pass(60)
            assertEquals(way, ear.last.way); assertEquals(1, ear.opened.size); assertEquals(2, ear.last.listens)
        }
    }

    @Test fun `hors essai, le journal ne parle pas d'essai et rien n'est soufflé`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR", Trial.AUTO, lines)
        assertEquals(EMBEDDED, ear.last.way)
        assertTrue(ear.notes.toString(), ear.notes.any { it == "chanson en fr-FR" })
        assertTrue(ear.hints.isEmpty()); assertNull(ear.old)
    }

    @Test fun `les paroles ne sont soufflées que par l'essai qui le demande, et l'ancienne écoute que par le sien`() {
        for (t in Trial.entries) {
            val ear = FakeEar(phone = true); val l = listener(ear)
            l.start("fr-FR", t, lines)
            assertEquals("essai n°${t.number}", if (t == Trial.HINTS) lines else emptyList(), ear.hints)
            // à l'ancienne : pour la façon d'écouter de l'essai seulement, pas pour celles qui la remplacent si elle manque
            assertEquals("essai n°${t.number}", if (t == Trial.DEFAULT) PHONE else null, ear.old)
        }
        // d'un essai au suivant, les réglages de l'essai d'avant ne restent pas
        val ear = FakeEar(phone = true); val l = listener(ear)
        l.start("fr-FR", Trial.HINTS, lines); l.stop()
        l.start("fr-FR", Trial.DEFAULT, lines)
        assertTrue(ear.hints.isEmpty()); assertEquals(PHONE, ear.old)
        l.stop(); l.start("fr-FR", Trial.AUTO, lines)
        assertTrue(ear.hints.isEmpty()); assertNull(ear.old)
    }

    @Test fun `changer d'essai repart d'un moteur neuf`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR", Trial.OFFLINE, lines)
        ear.pass(300); ear.last.to.alive()
        val first = ear.last
        l.stop(); l.start("fr-FR", Trial.HINTS, lines)
        assertTrue("le moteur d'avant est fermé", first.closed)
        assertEquals(2, ear.opened.size); assertEquals(OFFLINE, ear.last.way)
    }

    @Test fun `une façon d'écouter que le téléphone n'a pas, l'appli écoute comme d'habitude et le note`() {
        val ear = FakeEar(embedded = false); val l = listener(ear)
        l.start("fr-FR", Trial.EMBEDDED, lines)
        assertEquals(OFFLINE, ear.last.way)
        assertTrue(ear.notes.toString(), ear.notes.any { it == "essai n°4 : EMBEDDED impossible ici, écoute par OFFLINE" })
        // noté une fois, pas à chaque écoute
        ear.pass(300); ear.last.to.alive(); ear.pass(2000); ear.last.to.words("le matin", true); ear.pass(60)
        assertEquals(1, ear.notes.count { it.startsWith("essai n°4 : ") })
    }

    @Test fun `la façon de l'essai tombe en panne, la suivante prend le relais et on s'y tient pour la chanson`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("de-DE", Trial.OFFLINE, lines)
        // le service refuse net la langue sans internet, deux fois
        ear.pass(100); ear.last.to.error(Listener.LANG_UNAVAILABLE); ear.pass(200)
        assertEquals(OFFLINE, ear.last.way)
        ear.pass(100); ear.last.to.error(Listener.LANG_UNAVAILABLE); ear.pass(2000)
        assertEquals(ONLINE, ear.last.way)
        assertTrue(ear.notes.toString(), ear.notes.any { it == "essai n°1 : OFFLINE impossible ici, écoute par ONLINE" })
        // des mots arrivent par internet : aux écoutes suivantes, on ne retente pas à chaque fois la façon qui ne marche pas
        ear.last.to.alive(); ear.pass(1500); ear.last.to.words("der morgen", true); ear.pass(60)
        assertEquals(ONLINE, ear.last.way)
        ear.pass(300); ear.last.to.alive(); ear.pass(1500); ear.last.to.words("kommt", true); ear.pass(60)
        assertEquals(ONLINE, ear.last.way)
        assertEquals(2, ear.opened.count { it.way == OFFLINE })
        // à la chanson suivante, l'essai repart de sa façon à lui
        l.stop(); l.start("de-DE", Trial.OFFLINE, lines)
        assertEquals(OFFLINE, ear.last.way)
    }

    @Test fun `ce qui marche pendant un essai ne change pas ce que fait l'appli hors essai`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR", Trial.ONLINE, lines)
        ear.pass(300); ear.last.to.alive(); ear.pass(1500); ear.last.to.words("le matin se lève", true)
        l.stop(); l.start("fr-FR", Trial.AUTO, lines)
        assertEquals("hors essai : sans internet d'abord, comme toujours", EMBEDDED, ear.last.way)
        // et ce que l'appli a retenu hors essai ne déplace pas un essai
        ear.pass(300); ear.last.to.alive(); ear.pass(1500); ear.last.to.words("sur la colline", true)
        l.stop(); l.start("fr-FR", Trial.ONLINE, lines)
        assertEquals(ONLINE, ear.last.way)
    }

    @Test fun `langue absente de la reconnaissance embarquée, son téléchargement est demandé et on écoute autrement en attendant`() {
        for (t in listOf(Trial.AUTO, Trial.EMBEDDED)) {
            val ear = FakeEar(); val l = listener(ear)
            l.start("en-US", t, lines)
            assertEquals(EMBEDDED, ear.last.way)
            ear.pass(100); ear.last.to.error(Listener.LANG_UNAVAILABLE)
            assertEquals(1, ear.missing.size); assertEquals("en-US", ear.missing[0].lang)
            assertTrue("essai n°${t.number}", ear.missing[0].fetch)
            // en attendant, on écoute autrement
            ear.pass(200)
            assertEquals(OFFLINE, ear.last.way)
        }
        // un essai qui impose une autre façon d'écouter ne demande rien
        val ear = FakeEar(embedded = true, standard = false); val l = listener(ear)
        l.start("en-US", Trial.OFFLINE, lines)
        ear.pass(100); ear.last.to.error(Listener.LANG_UNAVAILABLE)
        assertFalse(ear.missing.single().fetch)
    }

    @Test fun `hors essai, le téléchargement d'une langue est demandé une fois par lancement de l'appli, deux fois en tout`() {
        val ear = FakeEar()
        // un lancement de l'appli : une écoute neuve, sur le même téléphone, et deux chansons dans cette langue
        fun launch(): Int {
            val before = ear.missing.size
            val l = listener(ear)
            repeat(2) {
                l.start("en-US", Trial.AUTO, lines); ear.pass(100)
                if (ear.last.way == EMBEDDED) ear.last.to.error(Listener.LANG_UNAVAILABLE)
                ear.pass(300); l.stop(now = true)
            }
            return ear.missing.drop(before).count { it.fetch }
        }
        assertEquals(1, launch()); assertEquals("1", ear.memory["asked-en-US"])
        assertEquals(1, launch()); assertEquals("2", ear.memory["asked-en-US"])
        assertEquals("le téléphone a déjà posé la question deux fois : on ne la repose plus", 0, launch())
        // un téléphone qui ne sait pas encore ce qu'il peut télécharger n'a rien demandé : ça ne compte pas
        val slow = FakeEar(); slow.sends = false
        val first = listener(slow); first.start("en-US", Trial.AUTO, lines); slow.pass(100); slow.last.to.error(Listener.LANG_UNAVAILABLE)
        assertTrue(slow.missing.single().fetch); assertNull(slow.memory["asked-en-US"])
        first.stop(now = true)
        slow.sends = true
        repeat(2) { n ->
            val l = listener(slow); l.start("en-US", Trial.AUTO, lines); slow.pass(100); slow.last.to.error(Listener.LANG_UNAVAILABLE)
            assertTrue(slow.missing.last().fetch); assertEquals("${n + 1}", slow.memory["asked-en-US"])
            l.stop(now = true)
        }
        // une autre langue a droit à sa propre demande
        val l = listener(ear); l.start("it-IT", Trial.AUTO, lines); ear.pass(100); ear.last.to.error(Listener.LANG_UNAVAILABLE)
        assertTrue(ear.missing.last().lang == "it-IT" && ear.missing.last().fetch)
    }

    @Test fun `la langue arrive pendant la chanson, son essai reprend aussitôt la reconnaissance embarquée`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("en-US", Trial.EMBEDDED, lines)
        ear.pass(100); ear.last.to.error(Listener.LANG_UNAVAILABLE); ear.pass(200)
        assertEquals(OFFLINE, ear.last.way)
        ear.pass(300); ear.last.to.alive(); ear.pass(1500); ear.last.to.words("the kettle", false)
        // le téléchargement est fini
        ear.missing[0].then()
        ear.pass(10)
        assertEquals(EMBEDDED, ear.last.way)
        assertTrue(ear.notes.toString(), ear.notes.any { it.startsWith("OFFLINE n°") && it.contains("langue arrivée") })
        assertEquals("les mots déjà entendus sont gardés", listOf("the", "kettle"), got.words)
        // et elle y reste
        ear.pass(300); ear.last.to.alive(); ear.pass(1500); ear.last.to.words("sings", true); ear.pass(60)
        assertEquals(EMBEDDED, ear.last.way)
    }

    @Test fun `hors essai, une langue trouvée sous le nom d'une autre région rend la main à la reconnaissance embarquée`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("en-US", Trial.AUTO, lines)
        ear.pass(100); ear.last.to.error(Listener.LANG_UNAVAILABLE); ear.pass(200)
        assertEquals(OFFLINE, ear.last.way)
        ear.pass(300); ear.last.to.alive(); ear.pass(1500); ear.last.to.words("the kettle", false)
        ear.missing[0].then()
        ear.pass(10)
        assertEquals(EMBEDDED, ear.last.way)
        // à la chanson suivante aussi, alors que l'autre façon avait donné des mots
        ear.pass(300); ear.last.to.alive(); ear.pass(1500); ear.last.to.words("sings", true)
        l.stop(); l.start("en-US", Trial.AUTO, lines)
        assertEquals(EMBEDDED, ear.last.way)
    }

    @Test fun `les essais qui imposent une autre façon d'écouter ne bougent pas quand la langue arrive`() {
        val ear = FakeEar(); val l = listener(ear)
        // la langue est signalée absente hors essai…
        l.start("en-US", Trial.AUTO, lines)
        ear.pass(100); ear.last.to.error(Listener.LANG_UNAVAILABLE); ear.pass(200)
        l.stop()
        // … puis on passe à l'essai n°1, et la réponse du téléphone arrive pendant cet essai
        l.start("en-US", Trial.OFFLINE, lines)
        ear.pass(300); ear.last.to.alive()
        val engines = ear.opened.size
        ear.missing[0].then()
        ear.pass(500)
        assertEquals(OFFLINE, ear.last.way); assertEquals("pas de relance", engines, ear.opened.size); assertEquals(1, ear.last.listens)
    }

    @Test fun `l'essai de la reconnaissance embarquée la retente à chaque chanson`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("en-US", Trial.EMBEDDED, lines)
        ear.pass(100); ear.last.to.error(Listener.LANG_UNAVAILABLE); ear.pass(200)
        assertEquals(OFFLINE, ear.last.way)
        l.stop(); l.start("en-US", Trial.EMBEDDED, lines)
        assertEquals("la langue a pu arriver entre-temps", EMBEDDED, ear.last.way)
        // hors essai, on ne la redemande pas à chaque chanson
        l.stop(); l.start("en-US", Trial.AUTO, lines)
        ear.pass(100); ear.last.to.error(Listener.LANG_UNAVAILABLE); ear.pass(200)
        l.stop(); l.start("en-US", Trial.AUTO, lines)
        assertEquals(OFFLINE, ear.last.way)
    }

    @Test fun `le journal date chaque phrase, compte ses mots et dit le niveau du son, sans un mot chanté`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR", Trial.OFFLINE, lines)
        ear.pass(300); ear.last.to.alive()
        ear.pass(1000); ear.last.to.level(4f); ear.last.to.level(8f); ear.last.to.words("girafe violette", false)
        ear.pass(700); ear.last.to.phrase("girafe violette danse")
        ear.pass(2500); ear.last.to.level(1f); ear.last.to.phrase("sous la pluie fine")
        // une phrase sans que le moteur ait rien dit du son
        ear.pass(1200); ear.last.to.phrase("lentement")
        l.stop()
        val notes = ear.notes.joinToString("\n")
        assertTrue(notes, ear.notes.contains("phrase 1 : 3 mots en 2.0 s, son 6, au plus 8"))
        assertTrue(notes, ear.notes.contains("phrase 2 : 4 mots en 2.5 s, son 1, au plus 1"))
        assertTrue(notes, ear.notes.contains("phrase 3 : 1 mots en 1.2 s"))
        val last = ear.notes.last { it.startsWith("OFFLINE n°1") }
        assertTrue(last, last.contains("3 phrases, son 4, au plus 8, 3 niveaux, arrêtée"))
        for (w in listOf("girafe", "violette", "danse", "pluie", "fine", "lentement")) assertFalse("« $w » est dans le journal : $notes", notes.contains(w))
    }

    @Test fun `le niveau du son vaut signe de vie`() {
        val ear = FakeEar(); val states = mutableListOf<Listener.State>()
        val l = Listener(ear, {}, { states.add(it) })
        l.start("fr-FR")
        ear.pass(300); ear.last.to.level(3f)
        assertEquals(listOf(Listener.State.STARTING, Listener.State.ON), states)
    }
}
