import app.singprompter.Lyrics

/**
 * Banc de chansons chantées : coupe chaque ligne lue comme l'appli le fait pour la largeur d'un téléphone.
 * Les morceaux d'une ligne sont rendus séparés par une tabulation. Usage : CoupeKt <lettres par ligne>
 */
fun main(args: Array<String>) {
    val max = args[0].toInt()
    generateSequence(::readLine).forEach { println(Lyrics.splitLine(it, max).joinToString("\t")) }
}
