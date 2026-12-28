package ai.sourcereader.app.speech

import ai.sourcereader.app.model.BlockKind
import ai.sourcereader.app.model.CharacterMapping
import ai.sourcereader.app.model.DocumentContent
import ai.sourcereader.app.model.Register
import ai.sourcereader.app.model.Role

/** Text spoken by one voice role. Gaps between turns belong to the narrator. */
data class SpeakerTurn(val start: Int, val end: Int, val speaker: String)

data class Attribution(val turns: List<SpeakerTurn>, val characters: List<CharacterMapping>)

/**
 * Finds who is speaking from script labels (`Mira: …`), quotation marks with speech tags, turn
 * taking, footnote blocks, and chapters named after their point-of-view character.
 */
object DialogueAttributor {
    private const val NAME = "(?:(?:Mr|Mrs|Ms|Miss|Dr|Sir|Lady|Lord|Captain|Professor|Aunt|Uncle|Father|Mother|Sister|Brother|King|Queen|Prince|Princess)\\.?\\s+)?\\p{Lu}[\\p{L}'’-]+(?:\\s+\\p{Lu}[\\p{L}'’-]+)?"
    private const val VERB = "(?:said|says|asked|asks|replied|replies|answered|whispered|shouted|cried|called|murmured|muttered|exclaimed|continued|added|agreed|insisted|demanded|laughed|sighed|snapped|growled|gasped|breathed|yelled|screamed|declared|announced|remarked|observed|suggested|admitted|repeated|warned|begged|pleaded|told|began|went on|interrupted|protested|echoed|returned|offered|wondered|responded|mumbled|hissed|joked|grinned|smiled|nodded|shrugged)"
    private const val PRONOUN = "(?:he|she|they|I)"

    private val scriptLine = Regex("^\\s*($NAME|\\p{Lu}{2,}(?:\\s+\\p{Lu}{2,})?)(?:\\s*\\([^)]{1,40}\\))?:\\s+(?=\\S)")
    private val verbThenName = Regex("^[\\s,]*(?:(?:$VERB)(?:\\s+\\w+ly)?\\s+(?:the\\s+)?($NAME|(?:old|young)?\\s*\\w+(?=[,.;]|\\s+$)))")
    private val nameThenVerb = Regex("^[\\s,]*($NAME)\\s+(?:\\w+ly\\s+)?$VERB\\b")
    private val pronounTag = Regex("^[\\s,]*(?:($PRONOUN)\\s+(?:\\w+ly\\s+)?$VERB|$VERB\\s+($PRONOUN))\\b", RegexOption.IGNORE_CASE)
    private val leadIn = Regex("($NAME)\\s+(?:[^.!?\"“”]{0,40}\\s)?$VERB\\b[^.!?\"“”]{0,60}[,:]\\s*$")
    private val leadInPronoun = Regex("\\b($PRONOUN)\\s+(?:\\w+ly\\s+)?$VERB\\b[^.!?\"“”]{0,60}[,:]\\s*$", RegexOption.IGNORE_CASE)
    private val beat = Regex("(?:^|[.!?]\\s+)($NAME)\\s+\\p{Ll}+")
    private val anyName = Regex(NAME)
    private val notNames = setOf(
        "the", "a", "an", "and", "but", "then", "when", "it", "he", "she", "they", "i", "we", "you", "this", "that", "there", "what", "who", "why", "how", "yes", "no",
        "note", "abstract", "figure", "table", "keywords", "introduction", "chapter", "summary", "example", "warning", "tip", "source", "author", "title", "date", "url", "doi",
        "part", "section", "step", "answer", "question", "background", "methods", "results", "conclusion", "conclusions", "definition", "update", "editor", "contents",
        "after", "before", "now", "nobody", "everyone", "someone", "his", "her", "their", "my", "your", "our", "if", "as", "at", "in", "on", "for", "with", "from", "so", "not", "still", "only",
    )
    private val feminineEnding = Regex("(?:[^aeo]a|elle|ette|ina|lyn|leigh)$")
    private val feminineTitles = setOf("mrs", "ms", "miss", "lady", "aunt", "mother", "sister", "queen", "princess")
    private val masculineTitles = setOf("mr", "sir", "lord", "uncle", "father", "brother", "king", "prince")
    private val feminineNames = setOf(
        "mira", "anna", "emma", "elizabeth", "jane", "mary", "alice", "sarah", "sofia", "sophia", "lucy", "kate", "laura", "julia", "clara", "rosa", "eva", "nina", "ada", "grace",
        "hannah", "rachel", "maria", "lily", "ella", "chloe", "amelia", "charlotte", "olivia", "isabel", "margaret", "helen", "ruth", "leah", "lydia", "kitty", "catherine", "dorothy", "wendy", "maya", "ines",
    )
    private val masculineNames = setOf(
        "jon", "john", "james", "tom", "thomas", "william", "henry", "george", "charles", "david", "daniel", "michael", "peter", "paul", "mark", "luke", "adam", "jack", "sam", "samuel",
        "arthur", "edward", "robert", "richard", "simon", "theo", "leo", "max", "oliver", "noah", "ethan", "elias", "marcus", "victor", "fitzwilliam", "joseph", "frank", "harry", "oscar", "holmes", "watson",
        "jonah", "noah", "joshua", "elijah", "isaiah", "ezra", "luca", "nikita", "benjamin", "ben", "alex", "andrew", "anthony", "matthew", "nathan", "nicholas", "patrick", "philip", "ralph", "stephen", "walter", "will", "hugo", "felix", "omar", "ivan", "carlos", "diego", "ahmed", "ravi", "kenji",
    )

    fun attribute(content: DocumentContent): Attribution {
        // The first pass learns who exists, so the second can resolve a "she" that comes before her name is tagged.
        val draft = pass(content, emptyList())
        val people = draft.characters.filter { it.lines > 0 }
        return if (people.isEmpty()) draft else pass(content, people)
    }

    private fun pass(content: DocumentContent, people: List<CharacterMapping>): Attribution {
        val text = content.text
        val turns = mutableListOf<SpeakerTurn>()
        val lines = linkedMapOf<String, Int>()
        people.forEach { lines[it.name] = 0 }
        val pronouns = mutableMapOf<String, IntArray>()
        people.forEach { person ->
            if (person.register != Register.NEUTRAL) pronouns[person.name] = if (person.register == Register.FEMININE) intArrayOf(1, 0) else intArrayOf(0, 1)
        }
        val scriptSpeakers = scriptSpeakers(content)
        val cast = Cast(lines)

        for (chapter in content.chapters) {
            var lastSpeaker: String? = null
            var otherSpeaker: String? = null
            // Known people named in recent narration, latest first.
            val mentioned = ArrayDeque<String>()
            for (index in chapter.firstBlock..chapter.lastBlock) {
                val block = content.blocks[index]
                if (block.kind == BlockKind.FOOTNOTE) {
                    turns += SpeakerTurn(block.start, block.end, Role.FOOTNOTE)
                    continue
                }
                if (block.kind == BlockKind.HEADING || block.kind == BlockKind.TITLE) {
                    turns += SpeakerTurn(block.start, block.end, Role.HEADING)
                    continue
                }
                if (block.kind == BlockKind.CODE) continue
                val body = text.substring(block.start, block.end)

                val label = scriptLine.find(body)
                if (label != null && label.groupValues[1] in scriptSpeakers) {
                    val name = cast.resolve(display(label.groupValues[1]))
                    turns += SpeakerTurn(block.start + label.range.last + 1, block.end, name)
                    lines.merge(name, 1, Int::plus)
                    continue
                }

                val quotes = quotes(body)
                var paragraphSpeaker: String? = null
                quotes.forEachIndexed { q, quote ->
                    val after = body.substring(quote.last + 1, quotes.getOrNull(q + 1)?.first ?: body.length)
                    val before = body.substring(if (q == 0) 0 else quotes[q - 1].last + 1, quote.first)
                    val endsMidSentence = body[quote.last - 1] in ",?!—-" || after.trimStart().firstOrNull()?.isLowerCase() == true
                    var tagPronoun: String? = null
                    var name = if (endsMidSentence || body[quote.last - 1] == '.') {
                        (verbThenName.find(after)?.groupValues?.get(1) ?: nameThenVerb.find(after)?.groupValues?.get(1))?.let(::validName)
                    } else {
                        null
                    }
                    if (name == null) name = leadIn.find(before)?.groupValues?.get(1)?.let(::validName)
                    if (name == null) {
                        tagPronoun = pronounTag.find(after)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } } ?: leadInPronoun.find(before)?.groupValues?.get(1)
                    }
                    val resolved = name?.let(cast::resolve)
                        ?: tagPronoun?.let { pronounSpeaker(it.lowercase(), lastSpeaker, otherSpeaker, mentioned, before, cast, pronouns, chapter.title) }
                        ?: paragraphSpeaker
                        ?: beat.findAll(before + " " + after).mapNotNull { validName(it.groupValues[1]) }.firstOrNull { cast.knows(it) }?.let(cast::resolve)
                        // Untagged lines in a running exchange alternate between the last two speakers.
                        ?: otherSpeaker.takeIf { q == 0 && lastSpeaker != null }
                    if (resolved != null) {
                        if (tagPronoun != null) tallyPronoun(resolved, tagPronoun, pronouns)
                        turns += SpeakerTurn(block.start + quote.first, block.start + quote.last + 1, resolved)
                        lines.merge(resolved, 1, Int::plus)
                        if (resolved != lastSpeaker) {
                            otherSpeaker = lastSpeaker ?: otherSpeaker
                            lastSpeaker = resolved
                        }
                        paragraphSpeaker = resolved
                    }
                }
                val narration = quotes.foldRight(body) { range, rest -> rest.replaceRange(range, " ") }
                anyName.findAll(narration).map { it.value }.filter(cast::knows).forEach { mention ->
                    val name = cast.resolve(mention)
                    // "Mr. Wickham" in passing settles what a nearby "her" cannot.
                    when (mention.substringBefore(' ').trimEnd('.').lowercase()) {
                        in feminineTitles -> pronouns.getOrPut(name) { IntArray(2) }[0] += 3
                        in masculineTitles -> pronouns.getOrPut(name) { IntArray(2) }[1] += 3
                    }
                    mentioned.remove(name)
                    mentioned.addFirst(name)
                }
                if (quotes.isEmpty() && body.length > 600) {
                    // A long stretch of narration ends the exchange, so stop alternating.
                    lastSpeaker = null
                    otherSpeaker = null
                }
            }
        }

        val pov = pointOfViewTurns(content, cast, turns)
        val characters = lines.entries.filter { it.value > 0 }.sortedByDescending { it.value }.map { (name, count) ->
            CharacterMapping(name = name, register = register(name, pronouns[name]), lines = count)
        } + pov.map { it.speaker }.distinct().filter { (lines[it] ?: 0) == 0 }.map { CharacterMapping(it, register = register(it, null)) }
        return Attribution((turns + pov).sortedBy { it.start }, characters)
    }

    /** In multi-POV fiction, chapters titled with a character's name are narrated by that character. */
    private fun pointOfViewTurns(content: DocumentContent, cast: Cast, turns: List<SpeakerTurn>): List<SpeakerTurn> {
        val named = content.chapters.filter { chapter ->
            val name = chapter.title.substringAfterLast('·').trim()
            name.split(' ').size <= 2 && validName(name) != null && cast.knows(name)
        }
        if (named.isEmpty()) return emptyList()
        return named.flatMap { chapter ->
            val speaker = cast.resolve(chapter.title.substringAfterLast('·').trim())
            val inside = turns.filter { it.start >= chapter.start && it.end <= chapter.end }.sortedBy { it.start }
            val gaps = mutableListOf<SpeakerTurn>()
            var cursor = chapter.start
            for (turn in inside) {
                if (turn.start > cursor) gaps += SpeakerTurn(cursor, turn.start, speaker)
                cursor = maxOf(cursor, turn.end)
            }
            if (cursor < chapter.end) gaps += SpeakerTurn(cursor, chapter.end, speaker)
            gaps
        }
    }

    private fun scriptSpeakers(content: DocumentContent): Set<String> {
        val counts = mutableMapOf<String, Int>()
        var length = 0
        for (block in content.blocks) {
            if (block.kind == BlockKind.FOOTNOTE || block.kind == BlockKind.CODE) continue
            val label = scriptLine.find(content.text.substring(block.start, block.end))?.groupValues?.get(1) ?: continue
            if (validName(display(label)) != null) {
                counts.merge(label, 1, Int::plus)
                length += block.end - block.start
            }
        }
        // "Encoder: …" opening two long paragraphs is a definition list. Scripts have short lines or returning speakers.
        val total = counts.values.sum()
        val conversational = total >= 2 && length / total < 160 || total >= 4 && counts.values.any { it > 1 }
        return if (conversational) counts.keys else emptySet()
    }

    private fun quotes(text: String): List<IntRange> {
        val result = mutableListOf<IntRange>()
        var open = -1
        val curlySingles = text.none { it == '“' || it == '"' } && text.contains('‘')
        text.forEachIndexed { i, c ->
            when {
                c == '“' || c == '«' || curlySingles && c == '‘' -> open = i
                c == '”' || c == '»' || curlySingles && c == '’' && text.getOrNull(i + 1)?.isLetter() != true -> if (open >= 0) {
                    result += open..i
                    open = -1
                }
                c == '"' -> if (open < 0) open = i else {
                    result += open..i
                    open = -1
                }
            }
        }
        // Speech that carries on into the next paragraph is left open by convention.
        if (open >= 0 && text.length - open > 2) result += open..text.lastIndex
        // Short quoted fragments inside a sentence are usually terms or titles, not speech.
        return result.filter { range ->
            val inner = text.substring(range.first + 1, range.last)
            inner.any(Char::isLetter) && (inner.last() in ",.?!…—-" || range.last == text.lastIndex || range.first == 0)
        }
    }

    private fun validName(candidate: String): String? {
        val name = candidate.trim().trimEnd('.', ',', ';')
        if (name.length < 2) return null
        val words = name.split(Regex("\\s+"))
        if (words.first().lowercase().trimEnd('.') in notNames || words.last().lowercase() in notNames) return null
        if (!words.first().first().isUpperCase()) return "The ${words.last().replaceFirstChar(Char::uppercase)}".takeIf { words.last().length > 3 && !words.last().endsWith("ly") }
        return name.removeSuffix("’s").removeSuffix("'s")
    }

    private fun display(label: String): String = if (label.length > 2 && label == label.uppercase()) {
        label.lowercase().split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
    } else {
        label
    }

    private fun pronounSpeaker(
        pronoun: String, last: String?, other: String?, mentioned: List<String>, before: String, cast: Cast, tallies: Map<String, IntArray>, chapterTitle: String,
    ): String? {
        if (pronoun == "i") return chapterTitle.substringAfterLast('·').trim().takeIf { cast.knows(it) }?.let(cast::resolve) ?: "I (first person)"
        val wanted = when (pronoun) { "she" -> Register.FEMININE; "he" -> Register.MASCULINE; else -> Register.NEUTRAL }
        fun fits(name: String?) = name != null && register(name, tallies[name]).let { it == wanted || it == Register.NEUTRAL || wanted == Register.NEUTRAL }
        beat.findAll(before).mapNotNull { validName(it.groupValues[1]) }.lastOrNull { cast.knows(it) && fits(cast.resolve(it)) }?.let { return cast.resolve(it) }
        val candidates = listOf(last, other) + mentioned
        return candidates.firstOrNull { it != null && register(it, tallies[it]) == wanted } ?: candidates.firstOrNull(::fits)
    }

    private fun tallyPronoun(name: String, pronoun: String, tallies: MutableMap<String, IntArray>) {
        val slot = when (pronoun.lowercase()) { "she" -> 0; "he" -> 1; else -> return }
        tallies.getOrPut(name) { IntArray(2) }[slot]++
    }

    private fun register(name: String, tally: IntArray?): Register {
        val words = name.lowercase().split(' ').map { it.trimEnd('.') }
        if (words.any { it in feminineTitles || it in feminineNames }) return Register.FEMININE
        if (words.any { it in masculineTitles || it in masculineNames }) return Register.MASCULINE
        if (tally == null || tally[0] == tally[1]) return if (feminineEnding.containsMatchIn(words.first())) Register.FEMININE else Register.NEUTRAL
        return if (tally[0] > tally[1]) Register.FEMININE else Register.MASCULINE
    }

    /** Merges "Elizabeth" with "Elizabeth Bennet" and "Mr. Darcy" with "Darcy". */
    private class Cast(private val known: Map<String, Int>) {
        private val aliases = mutableMapOf<String, String>()
        private fun core(name: String) = name.split(' ').map { it.trimEnd('.') }.filter { it.isNotEmpty() && it.lowercase() !in feminineTitles && it.lowercase() !in masculineTitles && it != "The" }

        fun knows(name: String) = find(name) != null

        private fun find(name: String): String? {
            aliases[name]?.let { return it }
            val parts = core(name).toSet()
            if (parts.isEmpty()) return known.keys.firstOrNull { it == name }
            return known.keys.firstOrNull { other -> core(other).toSet().let { it.isNotEmpty() && (it.containsAll(parts) || parts.containsAll(it)) } }
        }

        fun resolve(name: String): String = find(name) ?: name.also { aliases[name] = name }
    }
}
