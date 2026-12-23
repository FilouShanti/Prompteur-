package app.singprompter

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Song(
    val id: String, val title: String, val artist: String,
    val sections: List<List<String>>, val folder: String?, val added: Long, val lang: String,
    /** Mise en forme : [AUTO] faite par l'appli, [EDITED] corrigée à la main. En dessous de 3 : chanson d'avant la version 3. */
    val fmt: Int = AUTO,
) {
    companion object { const val AUTO = 4; const val EDITED = 9 }
}

data class Folder(val id: String, val name: String, val parent: String?) {
    val added: Long get() = id.drop(1).toLongOrNull() ?: 0L
}

/** La bibliothèque : chansons et dossiers, gardés dans un fichier du téléphone. */
class Store(ctx: Context) {
    private val file = File(ctx.filesDir, "library.json")
    val songs = mutableStateListOf<Song>()
    val folders = mutableStateListOf<Folder>()

    init {
        load()
        // chansons enregistrées avant la version 3 : on les remet en forme une fois
        var changed = false
        for (i in songs.indices) if (songs[i].fmt < 3) { val s = songs[i]; songs[i] = s.copy(sections = Lyrics.relayout(s.sections, s.title, s.artist), fmt = Song.AUTO); changed = true }
        if (changed) save()
    }

    private fun load() {
        if (!file.exists()) return
        val o = try { JSONObject(file.readText()) } catch (_: Exception) {
            // fichier illisible : on le met de côté plutôt que de l'écraser à la prochaine sauvegarde
            file.renameTo(File(file.parentFile, "library.broken.json"))
            return
        }
        // une entrée abîmée ne fait pas perdre les autres
        o.optJSONArray("songs")?.let { a -> for (i in 0 until a.length()) try { songs.add(song(a.getJSONObject(i))) } catch (_: Exception) {} }
        o.optJSONArray("folders")?.let { a ->
            for (i in 0 until a.length()) try {
                val f = a.getJSONObject(i)
                folders.add(Folder(f.getString("id"), f.getString("name"), if (f.isNull("parent")) null else f.optString("parent")))
            } catch (_: Exception) {}
        }
    }

    private fun song(s: JSONObject): Song {
        val secs = s.getJSONArray("sections").let { sa -> List(sa.length()) { k -> sa.getJSONArray(k).let { la -> List(la.length()) { la.getString(it) } } } }
        return Song(s.getString("id"), s.optString("title"), s.optString("artist"), secs,
            if (s.isNull("folder")) null else s.optString("folder"), s.optLong("added"), s.optString("lang", "fr-FR"), s.optInt("fmt", 0))
    }

    private fun save() {
        val o = JSONObject()
        o.put("songs", JSONArray().apply {
            songs.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id); put("title", s.title); put("artist", s.artist)
                    put("folder", s.folder ?: JSONObject.NULL); put("added", s.added); put("lang", s.lang); put("fmt", s.fmt)
                    put("sections", JSONArray().apply { s.sections.forEach { sec -> put(JSONArray(sec)) } })
                })
            }
        })
        o.put("folders", JSONArray().apply {
            folders.forEach { f -> put(JSONObject().apply { put("id", f.id); put("name", f.name); put("parent", f.parent ?: JSONObject.NULL) }) }
        })
        // on écrit à côté puis on remplace : une coupure en pleine écriture ne détruit pas la bibliothèque.
        // Si l'écriture échoue (téléphone plein), l'appli continue et la prochaine sauvegarde reprend tout.
        try {
            val tmp = File(file.parentFile, "library.tmp")
            tmp.writeText(o.toString())
            tmp.renameTo(file)
        } catch (_: Exception) {}
    }

    fun addSong(s: Song) { songs.add(s); save() }
    fun update(s: Song) { val i = songs.indexOfFirst { it.id == s.id }; if (i >= 0) { songs[i] = s; save() } }
    /** Change la langue d'écoute de plusieurs chansons ([langs] : langue par identifiant de chanson), en une seule écriture. */
    fun setLangs(langs: Map<String, String>) {
        var changed = false
        for (i in songs.indices) { val l = langs[songs[i].id]; if (l != null && l != songs[i].lang) { songs[i] = songs[i].copy(lang = l); changed = true } }
        if (changed) save()
    }
    fun deleteSong(id: String) { songs.removeAll { it.id == id }; save() }
    fun moveSong(id: String, folder: String?) { val i = songs.indexOfFirst { it.id == id }; if (i >= 0) { songs[i] = songs[i].copy(folder = folder); save() } }
    fun renameSong(id: String, title: String) { val i = songs.indexOfFirst { it.id == id }; if (i >= 0) { songs[i] = songs[i].copy(title = title); save() } }
    fun addFolder(name: String, parent: String?) { folders.add(Folder("f" + System.currentTimeMillis(), name, parent)); save() }
    fun renameFolder(id: String, name: String) { val i = folders.indexOfFirst { it.id == id }; if (i >= 0) { folders[i] = folders[i].copy(name = name); save() } }
    /** Supprime un dossier ; son contenu remonte d'un cran, rien n'est perdu. */
    fun deleteFolder(id: String) {
        val f = folders.firstOrNull { it.id == id } ?: return
        for (i in songs.indices) if (songs[i].folder == id) songs[i] = songs[i].copy(folder = f.parent)
        for (i in folders.indices) if (folders[i].parent == id) folders[i] = folders[i].copy(parent = f.parent)
        folders.removeAll { it.id == id }
        save()
    }
}
