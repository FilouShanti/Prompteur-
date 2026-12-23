package app.singprompter

import android.icu.util.ULocale
import com.google.mlkit.nl.languageid.LanguageIdentification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/** La langue d'une chanson, reconnue par le détecteur de langue embarqué dans l'appli (ML Kit) : rien ne sort du téléphone. */
object Lang {
    private val client by lazy { LanguageIdentification.getClient() }

    /** Le début des paroles suffit à reconnaître leur langue. */
    private const val ENOUGH = 3000

    /**
     * Dans quelle langue écouter ces paroles, sous la forme attendue par la reconnaissance vocale (« it-IT »).
     * [mine] : les langues du téléphone, la principale d'abord. La règle est celle de [Lyrics.listenLang].
     */
    suspend fun listen(text: String, mine: List<String>): String {
        val found = try {
            client.identifyPossibleLanguages(text.take(ENOUGH)).await().map { it.languageTag to it.confidence }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList<Pair<String, Float>>()
        }
        val lang = Lyrics.listenLang(found, mine)
        if (lang in mine) return lang
        // une langue qui n'est pas celle du téléphone : on lui donne son pays le plus courant (« pt » devient « pt-BR »)
        val full = ULocale.addLikelySubtags(ULocale.forLanguageTag(lang))
        return if (full.country.isEmpty()) lang else full.language + "-" + full.country
    }
}
