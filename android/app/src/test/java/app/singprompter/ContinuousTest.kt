package app.singprompter

import app.singprompter.Ear.Way.EMBEDDED
import app.singprompter.Ear.Way.OFFLINE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L'écoute continue : le service vocal garde le micro ouvert plusieurs minutes et rend chaque phrase finie sans
 * s'arrêter, et il donne à part les derniers mots dont il doute encore. Les paroles sont inventées pour ces essais.
 */
class ContinuousTest {
    private var got = Heard()
    private fun listener(ear: FakeEar) = Listener(ear, { got = it }, {})
    private fun started(ear: FakeEar, lang: String = "fr-FR"): Listener = listener(ear).also { it.start(lang); ear.pass(300); ear.last.to.alive() }

    @Test fun `une phrase finie ne relance pas l'écoute, et la suite s'ajoute`() {
        val ear = FakeEar(); started(ear)
        ear.pass(1000); ear.last.to.words("le matin se", false)
        ear.pass(800); ear.last.to.phrase("le matin se lève")
        assertEquals(listOf("le", "matin", "se", "leve"), got.words); assertEquals(0, got.tail); assertEquals(4, got.total)
        // un long silence, où le service donne seulement signe de vie : le micro reste ouvert, sur le même moteur
        repeat(40) { ear.pass(1000); ear.last.to.alive() }
        assertEquals(1, ear.opened.size); assertEquals(1, ear.last.listens)
        // la phrase suivante ne redonne que ses propres mots
        ear.last.to.words("sur la", false)
        assertEquals(listOf("le", "matin", "se", "leve", "sur", "la"), got.words); assertEquals(6, got.total)
        ear.last.to.phrase("sur la colline")
        assertEquals(listOf("le", "matin", "se", "leve", "sur", "la", "colline"), got.words); assertEquals(7, got.total)
        assertEquals(1, ear.last.listens)
    }

    @Test fun `une fois une phrase rendue, la fin d'une parole n'annonce plus la fin de l'écoute`() {
        val ear = FakeEar(); started(ear)
        ear.pass(1000); ear.last.to.words("le matin", false); ear.last.to.endOfSpeech()
        ear.pass(400); ear.last.to.phrase("le matin")
        // phrase suivante : le service annonce encore la fin de la parole, mais ne rendra pas de résultat de fin d'écoute
        ear.pass(2000); ear.last.to.words("se lève", false); ear.last.to.endOfSpeech()
        ear.pass(Listener.NO_RESULT + 1000); ear.last.to.alive()
        assertEquals("pas de relance", 1, ear.last.listens); assertEquals(1, ear.opened.size)
        assertEquals(listOf("le", "matin", "se", "leve"), got.words)
    }

    @Test fun `avant toute phrase rendue, un résultat qui ne vient pas relance toujours l'écoute`() {
        val ear = FakeEar(); started(ear)
        ear.pass(1000); ear.last.to.words("le matin", false); ear.last.to.endOfSpeech()
        ear.pass(Listener.NO_RESULT + 100)
        assertTrue("l'écoute est relancée", ear.opened.size > 1 || ear.last.listens > 1)
        assertEquals("les mots arrivés sont gardés", listOf("le", "matin"), got.words.ifEmpty { listOf("le", "matin") })
    }

    @Test fun `les mots dont le téléphone doute encore sont comptés à part`() {
        val ear = FakeEar(); started(ear)
        ear.pass(1000); ear.last.to.words("le matin", false, " se lève")
        assertEquals(listOf("le", "matin", "se", "leve"), got.words); assertEquals(2, got.tail); assertEquals(4, got.total)
        ear.last.to.words("le matin se", false, " lève")
        assertEquals(1, got.tail)
        ear.last.to.words("le matin se lève", false, "")
        assertEquals(0, got.tail)
        ear.last.to.words("", false, "sur")
        assertEquals("que des mots incertains", emptyList<String>() + "sur", got.words.takeLast(1)); assertEquals(1, got.tail)
    }

    @Test fun `la coupure entre mots sûrs et incertains peut tomber au milieu d'un mot`() {
        val ear = FakeEar(); started(ear)
        ear.pass(1000); ear.last.to.words("le mat", false, "in se")
        assertEquals(listOf("le", "matin", "se"), got.words)
        assertEquals("« matin » n'est pas encore sûr", 2, got.tail)
    }

    @Test fun `un moteur qui ne dit pas ses doutes, ses mots nouveaux ou changés sont incertains`() {
        val ear = FakeEar(); started(ear)
        ear.pass(1000); ear.last.to.words("le matin", false)
        assertEquals(2, got.tail)
        ear.last.to.words("le matin se", false)
        assertEquals("seul le nouveau mot", 1, got.tail)
        ear.last.to.words("le matin ce", false)
        assertEquals("le mot changé", 1, got.tail)
        ear.last.to.words("le matin ce", false)
        assertEquals("redonné tel quel : sûr", 0, got.tail)
        ear.last.to.words("le satin ce", false)
        assertEquals("un mot changé plus haut remet le doute sur la suite", 2, got.tail)
    }

    @Test fun `une ligne touchée pendant une longue écoute, les mots d'avant ne reviennent pas`() {
        val ear = FakeEar(); val l = started(ear)
        ear.pass(1000); ear.last.to.words("le matin se", false)
        l.resetHeard()
        assertEquals(1, ear.last.listens)
        ear.last.to.words("le matin se lève", false)
        assertEquals(listOf("leve"), got.words)
        ear.last.to.phrase("le matin se lève sur")
        assertEquals(listOf("leve", "sur"), got.words)
        // la phrase d'après repart de zéro : plus rien à écarter
        ear.last.to.words("la colline", false)
        assertEquals(listOf("leve", "sur", "la", "colline"), got.words)
    }

    @Test fun `une écoute qui finit sans rien redonner garde les mots arrivés, et repart aussitôt`() {
        val ear = FakeEar(); started(ear)
        ear.pass(1000); ear.last.to.phrase("le matin se lève")
        ear.pass(1000); ear.last.to.words("sur la", false)
        // la longue écoute est finie : le service ne redonne rien
        ear.pass(500); ear.last.to.words(null, true)
        assertEquals(listOf("le", "matin", "se", "leve", "sur", "la"), got.words); assertEquals(0, got.tail); assertEquals(6, got.total)
        ear.pass(60)
        assertEquals("même moteur, nouvelle écoute", 1, ear.opened.size); assertEquals(2, ear.last.listens)
        ear.pass(200); ear.last.to.alive(); ear.last.to.words("colline", false)
        assertEquals(listOf("le", "matin", "se", "leve", "sur", "la", "colline"), got.words); assertEquals(7, got.total)
    }

    @Test fun `une phrase rendue vide ne fait pas perdre les mots déjà arrivés`() {
        val ear = FakeEar(); started(ear)
        ear.pass(1000); ear.last.to.words("le matin", false)
        ear.last.to.phrase(null)
        assertEquals(listOf("le", "matin"), got.words); assertEquals(2, got.total)
    }

    @Test fun `les premiers mots suffisent à retenir la façon d'écouter qui marche`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("en-US")
        ear.pass(4000); ear.pass(6000 + 250)
        assertEquals(OFFLINE, ear.last.way)
        // des mots arrivent, la phrase n'est pas finie : on change de chanson
        ear.pass(300); ear.last.to.alive(); ear.pass(2000); ear.last.to.words("the kettle", false)
        l.stop(); l.start("en-US")
        assertEquals(OFFLINE, ear.last.way)
        l.stop(); l.start("fr-FR")
        assertEquals("une autre langue retente l'embarqué", EMBEDDED, ear.last.way)
    }

    @Test fun `le journal raconte chaque écoute sans un seul mot chanté`() {
        val ear = FakeEar(); val l = started(ear)
        ear.pass(1000); ear.last.to.words("girafe violette", false, " danse")
        ear.pass(500); ear.last.to.phrase("girafe violette danse lentement")
        ear.pass(500); ear.last.to.words("sous la pluie", false)
        ear.pass(500); ear.last.to.words(null, true)
        ear.pass(60); ear.last.to.error(Listener.NO_MATCH)
        l.stop()
        val notes = ear.notes.joinToString("\n")
        assertTrue(notes, ear.notes.any { it.startsWith("chanson en fr-FR") })
        val first = ear.notes.first { it.startsWith("EMBEDDED n°1") }
        assertTrue(first, first.contains("micro à 300") && first.contains("mots à 1300") && first.contains("1 phrases"))
        assertTrue(notes, ear.notes.any { it.startsWith("EMBEDDED n°2") && it.contains("erreur 7") })
        for (w in listOf("girafe", "violette", "danse", "lentement", "sous", "pluie")) assertFalse("« $w » est dans le journal : $notes", notes.contains(w))
    }

    @Test fun `le journal garde ses faits en tête, ses dernières lignes, et l'heure de chacune`() {
        Journal.clear()
        Journal.fact("services vocaux : a, b"); Journal.fact("services vocaux : a, b")
        Journal.note(5000, "première"); Journal.note(6500, "deuxième"); Journal.note(65_040, "troisième")
        assertEquals("tête\nservices vocaux : a, b\n0.0 première\n1.5 deuxième\n60.0 troisième", Journal.text("tête"))
        assertEquals("trop long : les plus vieilles lignes sautent", "tête\nservices vocaux : a, b\n60.0 troisième", Journal.text("tête", max = 46))
        Journal.clear()
        assertEquals("tête", Journal.text("tête"))
    }
}
