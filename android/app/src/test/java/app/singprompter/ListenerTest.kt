package app.singprompter

import app.singprompter.Ear.Way.EMBEDDED
import app.singprompter.Ear.Way.OFFLINE
import app.singprompter.Ear.Way.ONLINE
import app.singprompter.Ear.Way.PHONE
import app.singprompter.Listener.State.OFF
import app.singprompter.Listener.State.ON
import app.singprompter.Listener.State.STARTING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Un faux téléphone : on y rejoue, à la milliseconde, ce qu'un vrai service de reconnaissance fait de travers. */
internal class FakeEar(val embedded: Boolean = true, val standard: Boolean = true, loud: Boolean = false, val phone: Boolean = false) : Ear {
    class Opened(val way: Ear.Way, val to: Ear.Events) { var listens = 0; var closed = false; val onDevice get() = way == EMBEDDED }
    private class Job(val at: Long, val what: () -> Unit) { var off = false }

    val opened = mutableListOf<Opened>()
    val last get() = opened.last()
    private val jobs = mutableListOf<Job>()
    private var clock = 0L
    /** Le son du téléphone est-il coupé ? [alreadyQuiet] : il l'était déjà avant l'appli (mode silencieux), qui n'y touche donc pas. */
    var muted = false
    var alreadyQuiet = !loud
    var refuseToOpen = false

    /** [phone] : le téléphone a, en plus du service de Google, un service de reconnaissance qu'il a choisi lui-même. */
    override fun has(way: Ear.Way) = when (way) { EMBEDDED -> embedded; PHONE -> phone; else -> standard }
    override fun open(way: Ear.Way, to: Ear.Events): Ear.Engine {
        if (refuseToOpen) throw IllegalStateException("service absent")
        val o = Opened(way, to); opened.add(o)
        return object : Ear.Engine {
            override fun listen(lang: String) { o.listens++ }
            override fun close() { o.closed = true }
        }
    }
    override fun later(ms: Long, what: () -> Unit): () -> Unit { val j = Job(clock + ms, what); jobs.add(j); return { j.off = true } }
    override fun now() = clock
    /** Le journal de l'écoute, tel que le téléphone le garderait. */
    val notes = mutableListOf<String>()
    override fun note(what: String) { notes.add(what) }
    /** Version d'essai : ce que l'écoute a demandé pour la chanson en cours. */
    var hints = listOf<String>()
    var old: Ear.Way? = null
    override fun setup(hints: List<String>, old: Ear.Way?) { this.hints = hints; this.old = old }
    /** Les langues que l'écoute a signalées comme manquantes à la reconnaissance embarquée, et de quoi lui dire qu'elles sont arrivées. */
    class Missing(val lang: String, val fetch: Boolean, val then: () -> Unit)
    val missing = mutableListOf<Missing>()
    /** Le téléphone sait quelles langues il peut télécharger : la demande part, et il le dit. Faux : il ne le sait pas encore. */
    var sends = true
    override fun missing(lang: String, fetch: Boolean, sent: () -> Unit, then: () -> Unit) { missing.add(Missing(lang, fetch, then)); if (fetch && sends) sent() }
    /** Ce que le téléphone garde d'un lancement de l'appli à l'autre. */
    val memory = HashMap<String, String>()
    override fun recall(key: String) = memory[key]
    override fun remember(key: String, value: String?) { if (value == null) memory.remove(key) else memory[key] = value }
    override fun quiet(on: Boolean): Boolean {
        val fresh = on && !muted && !alreadyQuiet
        if (!alreadyQuiet) muted = on
        return fresh
    }

    /** Le temps passe : les minuteurs échus se déclenchent dans l'ordre. */
    fun pass(ms: Long) {
        val until = clock + ms
        while (true) {
            val j = jobs.filter { !it.off && it.at <= until }.minByOrNull { it.at } ?: break
            jobs.remove(j); clock = maxOf(clock, j.at); j.what()
        }
        clock = until
    }
}

class ListenerTest {
    private val states = mutableListOf<Listener.State>()
    private var heard = listOf<String>()
    private var tail = 0
    private fun listener(ear: FakeEar) = Listener(ear, { heard = it.words; tail = it.tail }, { states.add(it) })

    @Test fun `démarrage normal, puis une phrase après l'autre sur le même moteur`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR")
        assertEquals(listOf(STARTING), states)
        assertTrue(ear.last.onDevice); assertEquals(1, ear.last.listens)
        ear.pass(300); ear.last.to.alive()
        assertEquals(listOf(STARTING, ON), states)
        ear.pass(2000); ear.last.to.words("au clair de", false)
        assertEquals(listOf("au", "clair", "de"), heard)
        ear.last.to.words("Au clair de la lune", true)
        assertEquals(listOf("au", "clair", "de", "la", "lune"), heard)
        ear.pass(60)
        assertEquals(1, ear.opened.size); assertEquals(2, ear.last.listens)
        ear.pass(200); ear.last.to.alive(); ear.last.to.words("mon ami Pierrot", false)
        assertEquals(listOf("au", "clair", "de", "la", "lune", "mon", "ami", "pierrot"), heard)
        assertEquals(listOf(STARTING, ON), states)
    }

    @Test fun `le moteur ne démarre pas sans rien dire, on repart d'un moteur neuf tout seul`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR")
        ear.pass(3999); assertEquals(1, ear.opened.size)
        ear.pass(1)
        assertTrue(ear.opened[0].closed)
        assertEquals(2, ear.opened.size); assertTrue("le même moteur, à neuf", ear.last.onDevice); assertEquals(1, ear.last.listens)
        ear.pass(200); ear.last.to.alive()
        assertEquals(listOf(STARTING, ON), states)
        // et l'ancien moteur, s'il se réveille, n'est plus écouté
        ear.opened[0].to.words("fantôme", true)
        assertEquals(emptyList<String>(), heard)
        ear.pass(10_000); assertEquals(2, ear.opened.size)
    }

    @Test fun `deux démarrages ratés, on passe à l'autre moteur et on s'en souvient`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("en-US")
        ear.pass(4000); ear.pass(6000 + 250)
        assertEquals(listOf(EMBEDDED, EMBEDDED, OFFLINE), ear.opened.map { it.way })
        ear.pass(300); ear.last.to.alive(); ear.pass(3000); ear.last.to.words("the river knows", true)
        ear.pass(60); assertEquals(3, ear.opened.size); assertEquals(2, ear.last.listens)
        // chanson suivante dans la même langue : directement le moteur qui marche
        l.stop(); l.start("en-US")
        assertFalse(ear.last.onDevice)
        // une autre langue retente l'embarqué
        l.stop(); l.start("fr-FR")
        assertTrue(ear.last.onDevice)
    }

    @Test fun `langue absente de la mémoire du téléphone, il refuse aussitôt et on passe par internet`() {
        // un téléphone d'avant Android 13 : pas de reconnaissance embarquée, et son service n'a que l'anglais en mémoire
        val ear = FakeEar(embedded = false); val l = listener(ear)
        l.start("fr-FR")
        assertEquals(OFFLINE, ear.last.way)
        ear.pass(10); ear.last.to.error(Listener.NO_MATCH)
        ear.pass(120); assertEquals(OFFLINE, ear.last.way)
        ear.pass(10); ear.last.to.error(Listener.NO_MATCH)
        ear.pass(250)
        assertEquals(ONLINE, ear.last.way); assertEquals(1, ear.last.listens)
        ear.pass(300); ear.last.to.alive()
        assertEquals(ON, states.last())
        ear.pass(2000); ear.last.to.words("le fleuve connaît le chemin", true); ear.pass(60)
        assertEquals(ONLINE, ear.last.way); assertEquals(2, ear.last.listens)
        // la chanson suivante dans cette langue passe tout de suite par internet
        l.stop(); l.start("fr-FR")
        assertEquals(ONLINE, ear.last.way)
        // une autre langue retente d'abord sans internet
        l.stop(); l.start("en-US")
        assertEquals(OFFLINE, ear.last.way)
    }

    @Test fun `un téléphone récent sans la langue, ni embarquée ni en mémoire, finit par écouter par internet`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("it-IT")
        ear.pass(5); ear.last.to.error(Listener.LANG_UNAVAILABLE)
        ear.pass(120); assertEquals(OFFLINE, ear.last.way)
        ear.pass(5); ear.last.to.error(Listener.NO_MATCH)
        ear.pass(250)
        assertEquals(listOf(EMBEDDED, OFFLINE, ONLINE), ear.opened.map { it.way })
        ear.pass(300); ear.last.to.alive()
        assertEquals(ON, states.last())
    }

    @Test fun `sans réseau non plus, les façons d'écouter sont essayées tour à tour`() {
        val ear = FakeEar(embedded = false); val l = listener(ear)
        l.start("fr-FR")
        val ways = mutableListOf<Ear.Way>()
        repeat(8) {
            ways.add(ear.last.way)
            val n = ear.opened.sumOf { it.listens }
            ear.pass(5); ear.last.to.error(if (ear.last.way == ONLINE) Listener.NETWORK else Listener.NO_MATCH)
            while (ear.opened.sumOf { it.listens } == n) ear.pass(10)
        }
        assertEquals(listOf(OFFLINE, OFFLINE, ONLINE, ONLINE, OFFLINE, OFFLINE, ONLINE, ONLINE), ways)
        assertEquals(STARTING, states.last())
    }

    @Test fun `un moteur qui ne prévient jamais qu'il écoute finit par être laissé tranquille`() {
        val ear = FakeEar(standard = false); val l = listener(ear)
        l.start("fr-FR")
        ear.pass(60_000)
        assertEquals(4, ear.opened.size)
        assertEquals(STARTING, states.last())
        ear.last.to.words("il chante enfin", false)
        assertEquals(ON, states.last()); assertEquals(listOf("il", "chante", "enfin"), heard)
        ear.last.to.words("il chante enfin", true); ear.pass(60 + 30_000)
        assertEquals(4, ear.opened.size)
    }

    @Test fun `langue absente du moteur embarqué, on passe aussitôt à l'autre`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("en-US")
        ear.last.to.error(Listener.LANG_UNAVAILABLE)
        ear.pass(120)
        assertEquals(listOf(true, false), ear.opened.map { it.onDevice })
        ear.last.to.alive()
        l.stop(); l.start("en-US")
        assertFalse(ear.last.onDevice)
    }

    @Test fun `passage sans paroles, l'écoute est relancée sans délai et le micro reste prêt`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.pass(200); ear.last.to.alive()
        // on a déjà chanté : ce long silence est un passage sans paroles, pas une façon d'écouter qui n'entend rien
        ear.last.to.words("le matin se lève", false)
        repeat(10) {
            ear.pass(5000); ear.last.to.error(Listener.NO_MATCH)
            ear.pass(119); assertEquals(it + 1, ear.last.listens)
            ear.pass(1); assertEquals(it + 2, ear.last.listens)
            ear.pass(200); ear.last.to.alive()
        }
        assertEquals(1, ear.opened.size)
        assertEquals(listOf(STARTING, ON), states)
    }

    @Test fun `un moteur qui échoue en boucle n'est pas harcelé, et l'écran le dit`() {
        val ear = FakeEar(embedded = false); val l = listener(ear)
        l.start("fr-FR")
        val waits = mutableListOf<Long>()
        repeat(8) {
            val n = ear.opened.sumOf { it.listens }
            ear.last.to.error(Listener.NETWORK)
            var w = 0L
            while (ear.opened.sumOf { it.listens } == n) { ear.pass(10); w += 10 }
            waits.add(w)
        }
        assertEquals(listOf(120L, 250L, 500L, 1000L, 2000L, 4000L, 4000L, 4000L), waits)
        assertEquals(STARTING, states.last())
    }

    @Test fun `service occupé, on repart d'un moteur neuf un peu plus tard`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR")
        ear.last.to.error(Listener.BUSY)
        assertTrue(ear.opened[0].closed)
        ear.pass(399); assertEquals(1, ear.opened.size)
        ear.pass(1); assertEquals(2, ear.opened.size); assertTrue(ear.last.onDevice)
    }

    @Test fun `une erreur passagère ne fait pas changer de moteur`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.pass(200); ear.last.to.alive(); ear.pass(3000)
        ear.last.to.error(Listener.CLIENT); ear.pass(120)
        assertEquals(listOf(true, true), ear.opened.map { it.onDevice })
        ear.pass(200); ear.last.to.alive(); ear.last.to.words("ça repart", true); ear.pass(60)
        ear.last.to.error(Listener.SERVER); ear.pass(120)
        assertEquals(listOf(true, true, true), ear.opened.map { it.onDevice })
    }

    @Test fun `pause, tout s'arrête et rien ne repart`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.pass(200); ear.last.to.alive()
        l.stop()
        assertTrue(ear.last.closed)
        assertEquals(OFF, states.last())
        ear.last.to.words("trop tard", true); ear.pass(60_000)
        assertEquals(1, ear.opened.size); assertEquals(emptyList<String>(), heard)
    }

    @Test fun `micro refusé à un moteur, on essaie l'autre, et si les deux refusent on s'arrête`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.last.to.error(Listener.PERMISSION)
        ear.pass(120)
        assertEquals(listOf(true, false), ear.opened.map { it.onDevice }); assertTrue(ear.opened[0].closed)
        // l'autre moteur écoute : tout va bien, et on ne revient pas vers celui qui est refusé
        ear.last.to.alive(); assertEquals(ON, states.last())
        ear.pass(2000); ear.last.to.error(Listener.SERVER); ear.pass(120); ear.last.to.error(Listener.SERVER); ear.pass(250)
        assertTrue(ear.opened.drop(1).none { it.onDevice })
        // lui aussi refusé : on s'arrête, rien ne repart tout seul
        val n = ear.opened.size
        ear.last.to.error(Listener.PERMISSION)
        assertEquals(OFF, states.last()); ear.pass(60_000); assertEquals(n, ear.opened.size)
        // un nouvel appui sur lecture redonne leur chance aux deux
        l.start("fr-FR"); assertTrue(ear.last.onDevice)
    }

    @Test fun `micro refusé au service de Google, celui que le téléphone a choisi prend le relais`() {
        // pas de reconnaissance embarquée, et le service de Google n'a pas le droit de se servir du micro (un réglage du téléphone)
        val ear = FakeEar(embedded = false, phone = true); val l = listener(ear)
        l.start("fr-FR"); assertEquals(OFFLINE, ear.last.way)
        ear.last.to.error(Listener.PERMISSION)
        ear.pass(120)
        assertEquals(listOf(OFFLINE, PHONE), ear.opened.map { it.way }); assertTrue(ear.opened[0].closed)
        ear.last.to.alive(); assertEquals(ON, states.last())
        // on ne revient pas vers le service refusé, même si l'autre a des pannes
        ear.pass(2000); ear.last.to.error(Listener.SERVER); ear.pass(120); ear.last.to.error(Listener.SERVER); ear.pass(250)
        assertTrue(ear.opened.size > 2); assertTrue(ear.opened.drop(1).all { it.way == PHONE })
        // lui aussi refusé : on s'arrête, rien ne repart tout seul
        val n = ear.opened.size
        ear.last.to.error(Listener.PERMISSION)
        assertEquals(OFF, states.last()); ear.pass(60_000); assertEquals(n, ear.opened.size)
        // un nouvel appui sur lecture redonne sa chance au service de Google
        l.start("fr-FR"); assertEquals(OFFLINE, ear.last.way)
    }

    @Test fun `le service de Google ne marche d'aucune façon, on finit par celui que le téléphone a choisi`() {
        val ear = FakeEar(embedded = false, phone = true); val l = listener(ear)
        l.start("fr-FR")
        val ways = mutableListOf<Ear.Way>()
        repeat(4) {
            ways.add(ear.last.way)
            val n = ear.opened.sumOf { it.listens }
            ear.pass(5); ear.last.to.error(Listener.CLIENT)
            while (ear.opened.sumOf { it.listens } == n) ear.pass(10)
        }
        assertEquals(listOf(OFFLINE, OFFLINE, ONLINE, ONLINE), ways)
        assertEquals(PHONE, ear.last.way)
        ear.pass(300); ear.last.to.alive(); assertEquals(ON, states.last())
        ear.pass(2000); ear.last.to.words("le fleuve connaît le chemin", true); ear.pass(60)
        assertEquals(PHONE, ear.last.way); assertEquals(2, ear.last.listens)
        // la chanson suivante dans cette langue commence par lui
        l.stop(); l.start("fr-FR")
        assertEquals(PHONE, ear.last.way)
        // une autre langue redonne d'abord sa chance au service de Google
        l.stop(); l.start("en-US")
        assertEquals(OFFLINE, ear.last.way)
    }

    @Test fun `téléphone sans le service de Google, le dernier recours n'existe pas et rien ne change`() {
        // les façons habituelles passent déjà par le service que le téléphone a choisi
        val ear = FakeEar(embedded = false); val l = listener(ear)
        l.start("fr-FR")
        val ways = mutableListOf<Ear.Way>()
        repeat(6) {
            ways.add(ear.last.way)
            val n = ear.opened.sumOf { it.listens }
            ear.pass(5); ear.last.to.error(Listener.CLIENT)
            while (ear.opened.sumOf { it.listens } == n) ear.pass(10)
        }
        assertEquals(listOf(OFFLINE, OFFLINE, ONLINE, ONLINE, OFFLINE, OFFLINE), ways)
    }

    @Test fun `micro refusé au seul moteur du téléphone, on s'arrête`() {
        val ear = FakeEar(embedded = false); val l = listener(ear)
        l.start("fr-FR"); ear.last.to.error(Listener.PERMISSION)
        assertEquals(OFF, states.last()); ear.pass(60_000); assertEquals(1, ear.opened.size)
    }

    @Test fun `deux essais pour rien d'affilée, on repart d'un moteur neuf quelle que soit la raison`() {
        val ear = FakeEar(embedded = false); val l = listener(ear)
        l.start("fr-FR")
        // le micro est pris par une autre appli
        ear.last.to.error(Listener.AUDIO); ear.pass(120)
        assertEquals(1, ear.opened.size); assertEquals(2, ear.last.listens)
        ear.last.to.error(Listener.AUDIO)
        assertTrue(ear.opened[0].closed); assertEquals(STARTING, states.last())
        ear.pass(250); assertEquals(2, ear.opened.size)
        // dès que ça remarche, on garde le moteur
        ear.last.to.alive(); ear.pass(3000); ear.last.to.words("ça marche", true); ear.pass(60)
        assertEquals(2, ear.opened.size); assertEquals(2, ear.last.listens); assertEquals(ON, states.last())
    }

    @Test fun `le son du téléphone est coupé tant que l'appli écoute, et un instant avant la première écoute`() {
        val ear = FakeEar(loud = true); val l = listener(ear)
        l.start("fr-FR")
        // le son vient d'être coupé : on lui laisse le temps de se taire avant de demander l'écoute
        assertTrue(ear.muted); assertEquals(0, ear.opened.size); assertEquals(listOf(STARTING), states)
        ear.pass(Listener.LEAD - 1); assertEquals(0, ear.opened.size)
        ear.pass(1); assertEquals(1, ear.opened.size); assertEquals(1, ear.last.listens)
        // ensuite, les relances ne perdent plus ce temps-là
        ear.pass(200); ear.last.to.alive(); ear.pass(2000); ear.last.to.words("la rivière sait le chemin", true)
        ear.pass(60); assertEquals(2, ear.last.listens); assertTrue(ear.muted)
        // rien entendu pendant longtemps : toujours muet
        repeat(6) { ear.pass(200); ear.last.to.alive(); ear.pass(5000); ear.last.to.error(Listener.NO_MATCH); ear.pass(120); assertTrue(ear.muted) }
    }

    @Test fun `une touche de volume a remis le son pendant l'écoute, il est recoupé avant l'écoute suivante`() {
        val ear = FakeEar(loud = true); val l = listener(ear)
        l.start("fr-FR"); ear.pass(Listener.LEAD); ear.pass(200); ear.last.to.alive()
        ear.muted = false
        ear.pass(3000); ear.last.to.words("un deux trois", true)
        ear.pass(60); assertTrue(ear.muted); assertEquals("pas d'écoute avant que le son se soit tu", 1, ear.last.listens)
        ear.pass(Listener.LEAD); assertEquals(2, ear.last.listens)
    }

    @Test fun `à la pause, le son revient un instant plus tard, et pas du tout si on reprend avant`() {
        val ear = FakeEar(loud = true); val l = listener(ear)
        l.start("fr-FR"); ear.pass(Listener.LEAD); ear.pass(200); ear.last.to.alive()
        l.stop()
        // le service vocal peut encore jouer son bip de fin
        assertTrue(ear.muted); ear.pass(Listener.LINGER - 1); assertTrue(ear.muted)
        ear.pass(1); assertFalse(ear.muted)
        // lecture, pause, puis lecture aussitôt : le son reste coupé, et l'écoute repart sans attendre
        l.start("fr-FR"); ear.pass(Listener.LEAD); ear.pass(200); ear.last.to.alive()
        l.stop(); ear.pass(400)
        val n = ear.opened.size
        l.start("fr-FR")
        assertTrue(ear.muted); assertEquals(n + 1, ear.opened.size); assertEquals(1, ear.last.listens)
        ear.pass(5000); assertTrue("le retour du son prévu à la pause est annulé", ear.muted)
    }

    @Test fun `quand l'appli quitte l'écran, le son revient tout de suite`() {
        val ear = FakeEar(loud = true); val l = listener(ear)
        l.start("fr-FR"); ear.pass(Listener.LEAD); ear.pass(200); ear.last.to.alive()
        l.stop(now = true)
        assertFalse(ear.muted)
        // même si une pause venait d'être demandée
        l.start("fr-FR"); ear.pass(Listener.LEAD); ear.pass(200); ear.last.to.alive()
        l.stop(); assertTrue(ear.muted)
        l.stop(now = true); assertFalse(ear.muted)
    }

    @Test fun `micro refusé, l'écoute s'arrête et le son revient`() {
        val ear = FakeEar(embedded = false, loud = true); val l = listener(ear)
        l.start("fr-FR"); ear.pass(Listener.LEAD); ear.last.to.error(Listener.PERMISSION)
        assertEquals(OFF, states.last()); ear.pass(Listener.LINGER); assertFalse(ear.muted)
    }

    @Test fun `téléphone déjà en silencieux, l'appli n'y touche pas et n'attend pas`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR")
        assertEquals(1, ear.opened.size); assertEquals(1, ear.last.listens); assertFalse(ear.muted)
        l.stop(); ear.pass(Listener.LINGER); assertFalse(ear.muted)
    }

    @Test fun `un moteur qui a fini son écoute ne dérange plus la relance`() {
        val ear = FakeEar(embedded = false); val l = listener(ear)
        l.start("fr-FR")
        // il refuse aussitôt, puis donne quand même un signe de vie tardif : la relance prévue a bien lieu
        ear.pass(10); ear.last.to.error(Listener.SERVER)
        ear.pass(50); ear.last.to.alive(); ear.last.to.words("fantôme", false)
        assertEquals(emptyList<String>(), heard); assertEquals(STARTING, states.last())
        ear.pass(70); assertEquals(2, ear.opened.size); assertEquals(1, ear.last.listens)
    }

    @Test fun `les mots d'une phrase interrompue par une erreur ne sont pas perdus`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.last.to.alive(); ear.pass(2000)
        ear.last.to.words("au clair de la", false)
        ear.last.to.error(Listener.SERVER); ear.pass(120)
        ear.last.to.alive(); ear.last.to.words("lune", false)
        assertEquals(listOf("au", "clair", "de", "la", "lune"), heard)
    }

    @Test fun `toucher une ligne, les mots chantés avant ne reviennent pas`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.last.to.alive()
        ear.last.to.words("premier couplet", true); ear.pass(60)
        ear.last.to.words("encore le premier", false)
        l.resetHeard()
        ear.last.to.words("encore le premier puis le refrain", false)
        assertEquals(listOf("puis", "le", "refrain"), heard)
        ear.last.to.words("encore le premier puis le refrain", true); ear.pass(60)
        ear.last.to.words("la suite", false)
        assertEquals(listOf("puis", "le", "refrain", "la", "suite"), heard)
    }

    @Test fun `fin de phrase sans résultat, ou long silence du moteur, l'écoute repart`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.last.to.alive(); ear.last.to.words("le matin se lève", false); ear.pass(3000)
        ear.last.to.endOfSpeech()
        ear.pass(4999); assertEquals(1, ear.opened.size)
        ear.pass(1); assertEquals(2, ear.opened.size)
        // des signes de vie réguliers : on ne touche à rien
        ear.last.to.alive()
        repeat(40) { ear.pass(1000); ear.last.to.alive() }
        assertEquals(2, ear.opened.size)
        // plus aucun signe pendant 20 secondes
        ear.pass(19_999); assertEquals(2, ear.opened.size)
        ear.pass(1); assertEquals(3, ear.opened.size)
        assertEquals(listOf(STARTING, ON), states)
    }

    @Test fun `téléphone sans reconnaissance vocale, ou service introuvable`() {
        val none = FakeEar(embedded = false, standard = false); val l = listener(none)
        assertFalse(l.available)
        l.start("fr-FR")
        assertEquals(0, none.opened.size); assertEquals(emptyList<Listener.State>(), states)
        val ear = FakeEar(); ear.refuseToOpen = true
        val l2 = listener(ear)
        l2.start("fr-FR"); ear.pass(500 + 250)
        ear.refuseToOpen = false; ear.pass(1000)
        assertEquals(1, ear.opened.size)
    }

    @Test fun `changer de langue en cours d'écoute repart avec la nouvelle`() {
        val ear = FakeEar(); val l = listener(ear)
        l.start("fr-FR"); ear.last.to.alive()
        l.start("fr-FR"); assertEquals(1, ear.opened.size)
        l.start("en-US")
        assertTrue(ear.opened[0].closed); assertEquals(2, ear.opened.size)
    }
}
