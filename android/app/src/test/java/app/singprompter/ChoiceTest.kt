package app.singprompter

import app.singprompter.Ear.Way.EMBEDDED
import app.singprompter.Ear.Way.OFFLINE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L'appli choisit seule sa façon d'écouter : elle compte les mots chantés que le téléphone retrouve ([Listener.judge])
 * et garde, des deux façons d'écouter sans internet, celle qui entend le mieux. Personne n'a rien à régler.
 * Les paroles sont inventées pour ces essais.
 */
class ChoiceTest {
    private var heard = Heard()
    private fun listener(ear: FakeEar) = Listener(ear, { heard = it }, {})

    /** L'écoute qui vient de s'ouvrir entend : son micro est ouvert et des mots arrivent. */
    private fun FakeEar.sings(words: String = "le matin se lève") { pass(300); last.to.alive(); pass(700); last.to.words(words, false) }

    /** Le suivi rend ses comptes : [got] mots retrouvés sur [sung] chantés, en [times] fois, après un premier compte qui sera écarté. */
    private fun Listener.counts(ear: FakeEar, got: Int, sung: Int, times: Int = 4) {
        judge(1, 2)
        repeat(times) { judge(got, sung) }
        ear.pass(1)
    }

    @Test fun `une façon d'écouter qui entend bien n'est pas dérangée, et on le retient`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.sings()
        l.counts(ear, 8, 10)
        assertEquals(1, ear.opened.size); assertEquals(EMBEDDED, ear.last.way)
        assertEquals("EMBEDDED", ear.memory["best-fr-FR"])
        // la suite de la chanson, même mal entendue, n'y change plus rien
        l.counts(ear, 0, 10, times = 8)
        assertEquals(1, ear.opened.size)
    }

    @Test fun `avant d'avoir assez de mots, rien n'est jugé`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.sings()
        l.counts(ear, 0, 13, times = 3)
        assertEquals(1, ear.opened.size); assertNull(ear.memory["best-fr-FR"])
    }

    @Test fun `elle entend mal, l'autre est essayée pendant la chanson et celle qui entend le mieux est gardée`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.sings()
        l.counts(ear, 3, 10)
        assertEquals(OFFLINE, ear.last.way); assertTrue(ear.opened[0].closed)
        assertTrue(ear.notes.toString(), ear.notes.any { it.startsWith("EMBEDDED n°1") && it.contains("12 mots retrouvés sur 40 chantés") && it.contains("EMBEDDED 12/40, on essaie OFFLINE") })
        ear.sings("sur la colline bleue")
        assertEquals("les mots d'avant sont gardés", listOf("le", "matin", "se", "leve", "sur", "la", "colline", "bleue"), heard.words)
        l.counts(ear, 7, 10)
        assertEquals(OFFLINE, ear.last.way); assertEquals(2, ear.opened.size)
        assertEquals("OFFLINE", ear.memory["best-fr-FR"])
        assertTrue(ear.notes.toString(), ear.notes.contains("comparaison en fr-FR : OFFLINE 28/40, EMBEDDED 12/40, on garde OFFLINE"))
        // la chanson suivante commence par elle, et l'appli relancée aussi
        l.stop(now = true); l.start("fr-FR"); assertEquals(OFFLINE, ear.last.way)
        l.stop(now = true)
        listener(ear).start("fr-FR"); assertEquals(OFFLINE, ear.last.way)
        // une autre langue n'en sait rien
        listener(ear).start("it-IT"); assertEquals(EMBEDDED, ear.last.way)
    }

    @Test fun `l'autre entend moins bien, on revient à la première et on n'essaie plus pendant cette chanson`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.sings()
        l.counts(ear, 3, 10)
        assertEquals(OFFLINE, ear.last.way)
        ear.sings()
        l.counts(ear, 1, 10)
        assertEquals(EMBEDDED, ear.last.way); assertEquals(3, ear.opened.size)
        assertEquals("EMBEDDED", ear.memory["best-fr-FR"])
        assertTrue(ear.notes.toString(), ear.notes.any { it.startsWith("OFFLINE n°2") && it.contains("on revient à EMBEDDED") })
        ear.sings()
        l.counts(ear, 1, 10, times = 12)
        assertEquals(3, ear.opened.size)
    }

    @Test fun `à peu près pareil, la reconnaissance embarquée est gardée`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.sings()
        l.counts(ear, 4, 10)      // 16/40
        ear.sings()
        l.counts(ear, 5, 10)      // 20/40 : un peu mieux, mais quatre mots sur quarante ne prouvent rien
        assertEquals(EMBEDDED, ear.last.way); assertEquals(3, ear.opened.size)
        assertEquals("EMBEDDED", ear.memory["best-fr-FR"])
        assertTrue(ear.notes.toString(), ear.notes.contains("comparaison en fr-FR : OFFLINE 20/40, EMBEDDED 16/40, on garde EMBEDDED"))

        // dans l'autre sens : le service de Google était retenu et entend très mal, la reconnaissance embarquée à peine mieux
        val other = FakeEar(); other.memory["best-fr-FR"] = "OFFLINE"
        val m = listener(other)
        m.start("fr-FR"); other.sings()
        m.counts(other, 3, 10)    // 12/40
        assertEquals(EMBEDDED, other.last.way)
        other.sings()
        m.counts(other, 2, 10)    // 8/40 : un peu moins, mais c'est elle qu'on garde
        assertEquals(EMBEDDED, other.last.way); assertEquals(2, other.opened.size)
        assertEquals("EMBEDDED", other.memory["best-fr-FR"])
    }

    @Test fun `une fois la comparaison faite, on n'y revient que si la façon retenue entend très mal une chanson`() {
        val ear = FakeEar(); ear.memory["best-fr-FR"] = "OFFLINE"
        val l = listener(ear)
        l.start("fr-FR"); assertEquals(OFFLINE, ear.last.way)
        ear.sings(); l.counts(ear, 5, 10)
        assertEquals("ni bien ni très mal : on ne touche à rien", 1, ear.opened.size)
        l.stop(now = true); l.start("fr-FR"); ear.sings()
        l.counts(ear, 2, 10)
        assertEquals("très mal : l'autre est réessayée", EMBEDDED, ear.last.way)
        ear.sings(); l.counts(ear, 6, 10)
        assertEquals(EMBEDDED, ear.last.way); assertEquals("EMBEDDED", ear.memory["best-fr-FR"])
    }

    @Test fun `la façon essayée tombe en panne, on revient tout de suite à la première sans passer par internet`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.sings()
        l.counts(ear, 3, 10)
        assertEquals(OFFLINE, ear.last.way)
        // ce service n'a pas la langue en mémoire
        ear.pass(50); ear.last.to.error(Listener.LANG_UNAVAILABLE)
        ear.pass(200)
        assertEquals(EMBEDDED, ear.last.way)
        assertTrue(ear.notes.toString(), ear.notes.contains("OFFLINE ne marche pas, retour à EMBEDDED"))
        assertNull("rien n'a été comparé", ear.memory["best-fr-FR"])
        ear.sings(); l.counts(ear, 3, 10, times = 8)
        assertEquals("pas d'autre essai pendant cette chanson", EMBEDDED, ear.last.way)
    }

    @Test fun `le téléphone n'a qu'une façon d'écouter sans internet, rien n'est essayé`() {
        val ear = FakeEar(embedded = false); val l = listener(ear)
        l.start("fr-FR"); ear.sings()
        l.counts(ear, 1, 10, times = 8)
        assertEquals(1, ear.opened.size); assertEquals(OFFLINE, ear.last.way)
        assertNull(ear.memory["best-fr-FR"])
    }

    @Test fun `pendant un essai numéroté rien n'est décidé, mais le journal dit ce qui a été entendu`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR", Trial.OFFLINE); ear.sings()
        l.counts(ear, 1, 10, times = 5)
        assertEquals(1, ear.opened.size); assertEquals(OFFLINE, ear.last.way); assertNull(ear.memory["best-fr-FR"])
        l.stop(now = true)
        assertTrue(ear.notes.toString(), ear.notes.any { it.startsWith("OFFLINE n°1") && it.contains("5 mots retrouvés sur 50 chantés") })
    }

    @Test fun `pas un mot en 25 secondes alors que le micro est ouvert, l'autre façon est essayée une fois`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.pass(300); ear.last.to.alive()
        repeat(24) { ear.pass(1000); ear.last.to.alive() }
        assertEquals(1, ear.opened.size)
        ear.pass(1000)
        assertEquals(OFFLINE, ear.last.way); assertEquals(2, ear.opened.size)
        assertTrue(ear.notes.toString(), ear.notes.any { it.startsWith("EMBEDDED n°1") && it.contains("pas un mot en 25 s, on essaie OFFLINE") })
        // elle n'entend rien non plus : c'était une longue introduction, on ne change plus
        ear.pass(300); ear.last.to.alive()
        repeat(60) { ear.pass(1000); ear.last.to.alive() }
        assertEquals(2, ear.opened.size)
        // le chant commence, mal entendu : la première façon a droit à sa comparaison
        ear.last.to.words("le matin se lève", false)
        l.counts(ear, 3, 10)
        assertEquals(EMBEDDED, ear.last.way)
        ear.sings(); l.counts(ear, 5, 10)
        assertEquals(EMBEDDED, ear.last.way); assertEquals("EMBEDDED", ear.memory["best-fr-FR"])
    }

    @Test fun `une façon d'écouter dont on sait qu'elle entend n'est pas prise pour sourde pendant une introduction`() {
        val ear = FakeEar(); ear.memory["best-fr-FR"] = "EMBEDDED"
        val l = listener(ear)
        l.start("fr-FR"); ear.pass(300); ear.last.to.alive()
        repeat(90) { ear.pass(1000); ear.last.to.alive() }
        assertEquals(1, ear.opened.size)
    }

    @Test fun `la langue arrive dans la reconnaissance embarquée, ce qu'on avait retenu est oublié et la comparaison se fait`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("en-US"); ear.pass(100); ear.last.to.error(Listener.LANG_UNAVAILABLE); ear.pass(200)
        assertEquals(OFFLINE, ear.last.way)
        ear.sings(); l.counts(ear, 7, 10)
        assertEquals("faute de mieux, et elle entend bien", "OFFLINE", ear.memory["best-en-US"])
        // le téléchargement est fini : la reconnaissance embarquée prend la main
        ear.missing[0].then(); ear.pass(10)
        assertEquals(EMBEDDED, ear.last.way); assertNull(ear.memory["best-en-US"])
        // elle entend nettement moins bien que l'autre sur cette chanson : on y revient, et on le retient
        ear.sings(); l.counts(ear, 3, 10)
        assertEquals(OFFLINE, ear.last.way); assertEquals("OFFLINE", ear.memory["best-en-US"])
        assertTrue(ear.notes.toString(), ear.notes.contains("comparaison en en-US : EMBEDDED 12/40, OFFLINE 28/40, on garde OFFLINE"))
    }

    @Test fun `à l'arrêt, un changement décidé ne se fait pas`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.sings()
        l.judge(1, 2); repeat(4) { l.judge(3, 10) }
        l.stop(now = true); ear.pass(5000)
        assertEquals(1, ear.opened.size); assertFalse(ear.notes.any { it.contains("comparaison") })
    }
}
