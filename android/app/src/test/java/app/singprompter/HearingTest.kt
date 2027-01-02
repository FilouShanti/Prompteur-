package app.singprompter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ce que le téléphone entend du chant : le suivi compte, d'un mot confirmé au suivant, combien de mots des paroles ont
 * été chantés et combien le téléphone en a retrouvé. Les paroles sont celles, inventées, de [BALLADE].
 */
class HearingTest {
    private val w = BALLADE.map { Lyrics.words(it) }

    /** Un téléphone qui rend les mots un par un, tous sûrs. */
    private class Phone(val t: Tracker) {
        private val said = ArrayList<String>()
        private var total = 0
        fun hear(words: List<String>) { for (x in words) { said.add(x); total++; t.track(said.takeLast(Listener.MEMORY), 0, total) } }
        /** Une ligne est touchée : l'écoute oublie les mots déjà chantés ([Listener.resetHeard]). */
        fun touch(line: Int) { t.jumpToLine(line); said.clear() }
    }

    @Test fun `un téléphone qui entend tout retrouve tous les mots chantés`() {
        val t = Tracker(BALLADE); val p = Phone(t)
        for (l in 0..5) p.hear(w[l])
        // le tout premier mot confirmé n'a pas de précédent : ce qui le précède n'est pas compté
        assertTrue("assez de mots comptés : ${t.sung}", t.sung >= w.subList(0, 6).sumOf { it.size } - 4)
        assertEquals(t.sung, t.got)
    }

    @Test fun `des lignes que le téléphone n'entend pas comptent comme chantées, pas comme retrouvées`() {
        val t = Tracker(BALLADE); val p = Phone(t)
        p.hear(w[0]); p.hear(w[1])
        // les lignes 2 et 3 sont chantées, le téléphone n'en rend rien
        p.hear(w[4]); p.hear(w[5])
        val missed = w[2].size + w[3].size
        assertEquals("tout ce qui a été rendu est retrouvé, sauf les deux lignes", t.sung - missed, t.got)
        assertTrue("une part nette des mots manque : ${t.got} sur ${t.sung}", t.got * 100 / t.sung in 50..70)
    }

    @Test fun `des mots que le téléphone invente ne comptent pas comme retrouvés`() {
        val clean = Tracker(BALLADE).also { t -> val p = Phone(t); for (l in 0..5) p.hear(w[l]) }
        val t = Tracker(BALLADE); val p = Phone(t)
        for (l in 0..5) { p.hear(w[l]); p.hear(listOf("parapluie", "orange")) }
        assertEquals(clean.sung, t.sung)
        assertEquals(clean.got, t.got)
    }

    @Test fun `la moitié des mots entendus, la moitié des mots retrouvés`() {
        val t = Tracker(BALLADE); val p = Phone(t)
        // de chaque ligne, le téléphone ne rend que la première moitié
        for (l in 0..9) p.hear(w[l].take((w[l].size + 1) / 2))
        assertTrue("des mots comptés : ${t.sung}", t.sung >= 30)
        assertTrue("à peu près la moitié : ${t.got} sur ${t.sung}", t.got * 100 / t.sung in 40..65)
    }

    @Test fun `une ligne touchée ne compte pas comme du chant mal entendu`() {
        val t = Tracker(BALLADE); val p = Phone(t)
        p.hear(w[0]); p.hear(w[1])
        val sung = t.sung; val got = t.got
        p.touch(7)
        p.hear(w[7])
        // rien n'a été chanté entre la ligne 1 et la ligne 7 : le chanteur a choisi sa ligne
        assertTrue("au plus la ligne 7 en plus : ${t.sung - sung}", t.sung - sung <= w[7].size)
        assertEquals(t.sung - sung, t.got - got)
    }

    @Test fun `un couplet sauté par le chanteur ne compte pas`() {
        val t = Tracker(BALLADE); val p = Phone(t)
        p.hear(w[0])
        val sung = t.sung
        // il reprend tout à la fin de la chanson, plus de soixante mots plus loin
        p.hear(w[12]); p.hear(w[13])
        assertTrue("le saut n'est pas compté : ${t.sung - sung} mots de plus", t.sung - sung <= w[12].size + w[13].size)
        assertEquals(t.sung, t.got)
    }

    @Test fun `l'écran de chant rend ce qui est nouveau depuis la dernière fois`() {
        val f = Follow(BALLADE)
        val said = ArrayList<String>(); var total = 0; var now = 0L
        fun hear(words: List<String>) { for (x in words) { said.add(x); total++; now += 300; f.heard(Heard(said.takeLast(Listener.MEMORY), 0, total), now) } }
        assertEquals(0 to 0, f.score())
        hear(w[0]); hear(w[1])
        val (got, sung) = f.score()
        assertTrue("des mots comptés : $sung", sung >= w[1].size)
        assertEquals(sung, got)
        assertEquals("rien de nouveau", 0 to 0, f.score())
        hear(w[4])
        val (got2, sung2) = f.score()
        assertEquals(w[2].size + w[3].size, sung2 - got2)
    }
}
