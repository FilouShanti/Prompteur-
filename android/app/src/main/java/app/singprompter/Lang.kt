package app.singprompter

import android.icu.util.ULocale
import com.google.mlkit.nl.languageid.LanguageIdentification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * La langue d'une chanson, reconnue par le détecteur de langue embarqué dans l'appli (ML Kit). Les paroles ne sortent
 * pas du téléphone. La bibliothèque envoie en revanche à Google des mesures d'usage, dont la langue reconnue : c'est à
 * déclarer sur la fiche de l'appli (https://developers.google.com/ml-kit/android-data-disclosure).
 */
object Lang {
    private val client by lazy { LanguageIdentification.getClient() }

    /** Le début des paroles suffit à reconnaître leur langue. */
    private const val ENOUGH = 3000
    private const val PATIENCE = 2000L
    /** Nombre de lettres en dessous duquel un texte est trop court pour dire sa langue. */
    private const val LETTERS = 20

    /** Les langues possibles pour ce texte, chacune avec sa vraisemblance de 0 à 1 ; null si le détecteur ne répond pas. */
    suspend fun candidates(text: String): List<Pair<String, Float>>? {
        val answer = try {
            // le détecteur répond en quelques millièmes de seconde ; s'il ne répond pas, on n'attend pas après lui
            withTimeoutOrNull(PATIENCE) { client.identifyPossibleLanguages(text.take(ENOUGH)).await() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return answer?.map { it.languageTag to it.confidence }
    }

    /**
     * Dans quelle langue écouter ces paroles, sous la forme attendue par la reconnaissance vocale (« it-IT »).
     * [mine] : les langues du téléphone, la principale d'abord. La règle est celle de [Lyrics.listenLang].
     * Rend null quand le détecteur ne peut pas répondre ou que rien ne ressort nettement.
     */
    suspend fun detect(text: String, mine: List<String>): String? {
        // presque pas de lettres (des chiffres, des signes, deux mots) : le détecteur répondrait au hasard
        if (text.count { it.isLetter() } < LETTERS) return null
        val lang = Lyrics.listenLang(candidates(text) ?: return null, mine) ?: return null
        if (lang in mine) return lang
        // une langue qui n'est pas celle du téléphone : on lui donne son pays le plus courant (« pt » devient « pt-BR »)
        val full = ULocale.addLikelySubtags(ULocale.forLanguageTag(lang))
        return if (full.country.isEmpty()) lang else full.language + "-" + full.country
    }

    /** Pour une nouvelle chanson : la langue reconnue, sinon la langue principale du téléphone. */
    suspend fun listen(text: String, mine: List<String>): String = detect(text, mine) ?: mine.first()
}
