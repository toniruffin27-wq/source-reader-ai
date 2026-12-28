package ai.sourcereader.app.ingest

/** Enough to choose a voice language; counts common function words. */
object LanguageGuess {
    private val markers = mapOf(
        "en" to setOf("the", "and", "of", "to", "in", "is", "that", "was", "with", "for"),
        "de" to setOf("der", "die", "und", "das", "ist", "nicht", "ein", "zu", "mit", "den"),
        "fr" to setOf("le", "la", "les", "et", "des", "est", "une", "dans", "que", "pour"),
        "es" to setOf("el", "los", "las", "una", "y", "es", "por", "con", "del", "que"),
        "it" to setOf("il", "gli", "che", "di", "una", "è", "per", "non", "con", "della"),
        "pt" to setOf("o", "os", "uma", "não", "em", "com", "para", "do", "da", "que"),
        "nl" to setOf("de", "het", "een", "en", "van", "niet", "dat", "op", "zijn", "met"),
    )

    fun guess(text: String, declared: String = ""): String {
        declared.lowercase().take(2).takeIf { it.length == 2 && it.all(Char::isLetter) }?.let { return it }
        val sample = text.take(6_000)
        if (sample.count { it in '\u0900'..'\u097F' } > sample.length / 5) return "hi"
        val words = Regex("\\p{L}+").findAll(sample.lowercase()).map { it.value }.toList()
        return markers.maxBy { (_, set) -> words.count { it in set } }.key
    }
}
