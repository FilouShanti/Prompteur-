package app.singprompter

/** Les réglages d'affichage du menu. AUTO suit le téléphone : jour quand il est en clair, nuit quand il est en sombre. */
enum class Mode { AUTO, DAY, NIGHT, BLUE }

/**
 * Les couleurs d'un mode, en 0xAARRGGBB.
 * [ink] : le texte ; [now] : le vers qu'on chante ; [dim] et [mute] : textes et icônes discrets ; [pen] : le crayon,
 * plus discret encore ; [line] : filets ; [card] : fond des champs et des boutons ronds ; [acc] : l'or des traits
 * (logo, titre, curseur) ; [gold] : l'or des boutons pleins, avec [onGold] dessus ; [mic] : pause et lecture ;
 * [danger] : la corbeille ; [dark] : fond sombre, donc heure et batterie du téléphone en clair.
 */
class Palette(
    val dark: Boolean, val bg: Long, val ink: Long, val now: Long, val dim: Long, val mute: Long, val pen: Long, val line: Long, val card: Long,
    val acc: Long, val gold: Long, val onGold: Long, val mic: Long, val logoGrey: Long, val danger: Long,
) {
    // L'écran de chant estompe les vers qu'on ne chante pas : le suivant, ceux à venir, ceux déjà chantés. Sur fond
    // clair une encre estompée pâlit plus vite que sur fond sombre : on l'estompe moins, pour qu'elle reste aussi lisible.
    val next = if (dark) .6f else .74f
    val ahead = if (dark) .32f else .42f
    val past = if (dark) .2f else .26f
    /** Le voile posé sur ce qu'on touche, le temps de l'appui : à peine visible sur fond clair, invisible sur fond sombre (comme avant les modes). */
    val press = if (dark) 0x4D000000L else 0x12000000L
}

object Look {
    private const val GOLD = 0xFFFFD23F
    /** L'or sur fond clair : le jaune vif n'y serait pas lisible. */
    private const val OLD_GOLD = 0xFFA07C1C
    private const val SOFT_WHITE = 0xFFF6F3EC

    val night = Palette(dark = true, bg = 0xFF0B0A09, ink = 0xFFF6F1E7, now = 0xFFFFFFFF, dim = 0xFF6D675E, mute = 0xFF8B847A, pen = 0xFF5E5850,
        line = 0xFF2A2723, card = 0xFF1C1A17, acc = GOLD, gold = GOLD, onGold = 0xFF111111, mic = 0xFFE9DBA7, logoGrey = 0xFF6D675E, danger = 0xFFFF6B5B)

    val day = Palette(dark = false, bg = SOFT_WHITE, ink = 0xFF1F1D19, now = 0xFF000000, dim = 0xFF8E887C, mute = 0xFF7A7468, pen = 0xFFA9A397,
        line = 0xFFE0DBCF, card = 0xFFECE8DE, acc = OLD_GOLD, gold = GOLD, onGold = 0xFF111111, mic = OLD_GOLD, logoGrey = 0xFFB9B3A6, danger = 0xFFC8402F)

    /** Encre bleu roi sur le même blanc doux. */
    val blue = Palette(dark = false, bg = SOFT_WHITE, ink = 0xFF1B3AA0, now = 0xFF12297F, dim = 0xFF7482B2, mute = 0xFF6C7AA8, pen = 0xFF99A2C1,
        line = 0xFFDDDDE3, card = 0xFFEBEAE8, acc = OLD_GOLD, gold = GOLD, onGold = 0xFF12297F, mic = OLD_GOLD, logoGrey = 0xFFB6BACB, danger = 0xFFC8402F)

    fun palette(mode: Mode, phoneDark: Boolean) = when (mode) {
        Mode.AUTO -> if (phoneDark) night else day
        Mode.DAY -> day
        Mode.NIGHT -> night
        Mode.BLUE -> blue
    }

    /** Le mode enregistré ; AUTO pour qui n'a jamais choisi, ou si le nom enregistré n'existe plus. */
    fun mode(saved: String?) = Mode.entries.firstOrNull { it.name == saved } ?: Mode.AUTO

    /** Contraste entre deux couleurs opaques, selon la norme d'accessibilité WCAG : de 1 (identiques) à 21 (noir sur blanc). */
    fun contrast(a: Long, b: Long): Double {
        fun lum(c: Long): Double {
            fun ch(v: Long): Double { val s = (v and 0xFF) / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
            return 0.2126 * ch(c shr 16) + 0.7152 * ch(c shr 8) + 0.0722 * ch(c)
        }
        val (hi, lo) = lum(a).let { la -> lum(b).let { lb -> if (la > lb) la to lb else lb to la } }
        return (hi + 0.05) / (lo + 0.05)
    }

    /** La couleur [c] vue à travers [alpha] sur le fond [bg] : c'est ainsi que l'écran de chant estompe les vers. */
    fun over(c: Long, alpha: Double, bg: Long): Long {
        fun mix(shift: Int) = Math.round(((c shr shift) and 0xFF) * alpha + ((bg shr shift) and 0xFF) * (1 - alpha)) and 0xFF
        return 0xFF000000 or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }
}
