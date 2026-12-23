package app.singprompter

import android.icu.util.ULocale
import com.google.mlkit.nl.languageid.LanguageIdentification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** La langue d'une chanson, reconnue par le détecteur de langue embarqué dans l'appli (ML Kit) : rien ne sort du téléphone. */
object Lang {
    private val client by lazy { LanguageIdentification.getClient() }

    /** Le début des paroles suffit à reconnaître leur langue. */
    private const val ENOUGH = 3000
    private const val PATIENCE = 2000L

    /**
     * Dans quelle langue écouter ces paroles, sous la forme attendue par la reconnaissance vocale (« it-IT »).
     * [mine] : les langues du téléphone, la principale d'abord. La règle est celle de [Lyrics.listenLang].
     * Rend null quand le détecteur ne peut pas répondre ou que rien ne ressort nettement.
     */
    suspend fun detect(text: String, mine: List<String>): String? {
        val answer = try {
            // le détecteur répond en quelques millièmes de seconde ; s'il ne répond pas, on n'attend pas après lui
            withTimeoutOrNull(PATIENCE) { client.identifyPossibleLanguages(text.take(ENOUGH)).await() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null
        val lang = Lyrics.listenLang(answer.map { it.languageTag to it.confidence }, mine) ?: return null
        if (lang in mine) return lang
        // une langue qui n'est pas celle du téléphone : on lui donne son pays le plus courant (« pt » devient « pt-BR »)
        val full = ULocale.addLikelySubtags(ULocale.forLanguageTag(lang))
        return if (full.country.isEmpty()) lang else full.language + "-" + full.country
    }

    /** Pour une nouvelle chanson : la langue reconnue, sinon la langue principale du téléphone. */
    suspend fun listen(text: String, mine: List<String>): String = detect(text, mine) ?: mine.first()
}
