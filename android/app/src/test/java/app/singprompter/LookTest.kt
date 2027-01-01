package app.singprompter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Les modes d'affichage : le bon mode est choisi, et chaque couleur reste lisible sur son fond. */
class LookTest {
    private val all = listOf("nuit" to Look.night, "jour" to Look.day, "bleu" to Look.blue)

    private fun atLeast(min: Double, what: String, a: Long, b: Long) {
        val c = Look.contrast(a, b)
        assertTrue("$what : contraste de %.1f, il en faut au moins %.1f".format(c, min), c >= min)
    }

    @Test fun le_mode_automatique_suit_le_telephone() {
        assertSame(Look.night, Look.palette(Mode.AUTO, phoneDark = true))
        assertSame(Look.day, Look.palette(Mode.AUTO, phoneDark = false))
    }

    @Test fun un_mode_choisi_a_la_main_ne_depend_pas_du_telephone() {
        for (dark in listOf(true, false)) {
            assertSame(Look.day, Look.palette(Mode.DAY, dark))
            assertSame(Look.night, Look.palette(Mode.NIGHT, dark))
            assertSame(Look.blue, Look.palette(Mode.BLUE, dark))
        }
    }

    @Test fun sans_choix_enregistre_le_mode_est_automatique() {
        assertEquals(Mode.AUTO, Look.mode(null))
        assertEquals(Mode.AUTO, Look.mode("UN_MODE_DISPARU"))
        for (m in Mode.entries) assertEquals(m, Look.mode(m.name))
    }

    @Test fun le_contraste_se_mesure_comme_la_norme() {
        assertEquals(21.0, Look.contrast(0xFF000000, 0xFFFFFFFF), 0.01)
        assertEquals(1.0, Look.contrast(0xFF808080, 0xFF808080), 0.0001)
        assertEquals(Look.contrast(0xFF123456, 0xFFFEDCBA), Look.contrast(0xFFFEDCBA, 0xFF123456), 0.0001)
        // une couleur estompée à moitié sur son fond est à mi-chemin des deux
        assertEquals(0xFF808080, Look.over(0xFFFFFFFF, .5, 0xFF000000))
        assertEquals(0xFF102030, Look.over(0xFF102030, 1.0, 0xFFFFFFFF))
    }

    @Test fun les_textes_se_lisent_dans_tous_les_modes() {
        for ((n, p) in all) {
            atLeast(7.0, "$n, paroles et titres", p.ink, p.bg)
            atLeast(7.0, "$n, texte dans un champ", p.ink, p.card)
            atLeast(Look.contrast(p.ink, p.bg), "$n, le vers chanté ressort au moins autant que les autres", p.now, p.bg)
            atLeast(3.0, "$n, nom de l'artiste", p.dim, p.bg)
        }
    }

    @Test fun les_icones_se_voient_dans_tous_les_modes() {
        for ((n, p) in all) {
            atLeast(3.0, "$n, icônes", p.mute, p.bg)
            atLeast(3.0, "$n, pause et lecture", p.mic, p.bg)
            atLeast(3.0, "$n, logo et titre", p.acc, p.bg)
            atLeast(3.0, "$n, corbeille", p.danger, p.card)
            atLeast(7.0, "$n, signe sur un bouton plein", p.onFill, p.fill)
            // le crayon reste discret, mais on doit le trouver
            atLeast(2.0, "$n, crayon", p.pen, p.bg)
        }
    }

    @Test fun les_vers_en_attente_restent_lisibles_et_dans_le_bon_ordre() {
        for ((n, p) in all) {
            fun faded(alpha: Float) = Look.contrast(Look.over(p.ink, alpha.toDouble(), p.bg), p.bg)
            val now = Look.contrast(p.now, p.bg)
            assertTrue("$n : le vers suivant se lit (contraste de %.1f)".format(faded(p.next)), faded(p.next) >= 4.5)
            assertTrue("$n : les vers à venir se devinent (contraste de %.1f)".format(faded(p.ahead)), faded(p.ahead) >= 2.0)
            assertTrue("$n : les vers chantés s'effacent sans disparaître (contraste de %.1f)".format(faded(p.past)), faded(p.past) >= 1.5)
            assertTrue("$n : le vers chanté ressort nettement du suivant", now >= 2 * faded(p.next))
            assertTrue("$n : chanté > suivant > à venir > passés", faded(p.next) > faded(p.ahead) && faded(p.ahead) > faded(p.past))
        }
    }

    @Test fun l_or_reste_a_la_nuit_et_les_modes_clairs_n_ont_plus_de_jaune() {
        assertEquals(0xFFFFD23F, Look.night.acc); assertEquals(0xFFFFD23F, Look.night.fill)
        // jaune ou doré : beaucoup de rouge et de vert, peu de bleu
        fun yellow(c: Long) = ((c shr 16) and 0xFF) > 150 && ((c shr 8) and 0xFF) > 110 && (c and 0xFF) < 100
        assertTrue(yellow(Look.night.acc) && yellow(0xFFA07C1C))
        for ((n, p) in all.drop(1)) for ((what, c) in listOf("logo et titre" to p.acc, "bouton plein" to p.fill, "pause et lecture" to p.mic))
            assertTrue("$n, $what : encore du jaune", !yellow(c))
        // le jour en bordeaux, le mode bleu tout en bleus
        assertEquals(0xFF8C1C23, Look.day.acc); assertEquals(Look.day.acc, Look.day.fill); assertEquals(Look.day.acc, Look.day.mic)
        for (c in listOf(Look.blue.acc, Look.blue.fill, Look.blue.mic, Look.blue.ink)) assertTrue("le bleu domine", (c and 0xFF) > ((c shr 16) and 0xFF) && (c and 0xFF) > ((c shr 8) and 0xFF))
    }

    @Test fun les_deux_modes_clairs_ont_le_meme_fond_et_des_icones_de_telephone_sombres() {
        assertEquals(Look.day.bg, Look.blue.bg)
        assertTrue(Look.night.dark && !Look.day.dark && !Look.blue.dark)
    }
}
