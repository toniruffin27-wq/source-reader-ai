package ai.sourcereader.app.speech

import ai.sourcereader.app.clean.DocumentAssembler
import ai.sourcereader.app.clean.TextCleaner
import ai.sourcereader.app.model.BlockKind
import ai.sourcereader.app.model.CharacterMapping
import ai.sourcereader.app.model.DocumentRecord
import ai.sourcereader.app.model.MarkKind
import ai.sourcereader.app.model.PronunciationRule
import ai.sourcereader.app.model.ReaderSettings
import ai.sourcereader.app.model.Register
import ai.sourcereader.app.model.Role
import ai.sourcereader.app.model.RuleKind
import ai.sourcereader.app.model.SourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTest {
    private fun speak(text: String, vararg rules: PronunciationRule, kind: BlockKind = BlockKind.PARAGRAPH) =
        SpeechNormalizer(rules.toList()).normalize(MappedText.of(text, 0, text.length), kind)

    @Test
    fun rulesCoverWordsNamesAcronymsAndPatterns() {
        assertEquals("I read archive, not arXiv2.", speak("I read ARXIV, not arXiv2.", PronunciationRule(pattern = "arXiv", replacement = "archive")).text)
        assertEquals("Seer-sha saw saoirse.", speak("Saoirse saw saoirse.", PronunciationRule(pattern = "Saoirse", replacement = "Seer-sha", kind = RuleKind.PROPER_NOUN)).text)
        assertEquals("The A P I works.", speak("The API works.", PronunciationRule(pattern = "API", replacement = "", kind = RuleKind.ACRONYM)).text)
        assertEquals("Winds of 42 kilometres an hour.", speak("Winds of 42 km/h.", PronunciationRule(pattern = "(\\d+) km/h", replacement = "\$1 kilometres an hour", kind = RuleKind.REGEX)).text)
    }

    @Test
    fun everySpokenCharacterStillKnowsItsPlaceOnThePage() {
        val source = "The API is on arXiv today."
        val spoken = speak(source, PronunciationRule(pattern = "arXiv", replacement = "the archive site"), PronunciationRule(pattern = "API", replacement = "", kind = RuleKind.ACRONYM))
        assertEquals("The A P I is on the archive site today.", spoken.text)
        val today = spoken.text.indexOf("today")
        assertEquals(source.indexOf("today"), spoken.origin[today])
        val archive = spoken.text.indexOf("archive")
        assertTrue(spoken.origin[archive] in source.indexOf("arXiv") until source.indexOf("arXiv") + 5)
        assertTrue(spoken.origin.toList().zipWithNext().all { (a, b) -> b >= a })
    }

    @Test
    fun citationsAndLinksAreSkippedOnlyInSpeech() {
        assertEquals("Lamps matter. See link to example.org.", speak("Lamps matter [12, 14] (Harker et al., 2019). See https://www.example.org/a/b?c=d.").text.replace("matter .", "matter."))
        val kept = SpeechNormalizer(emptyList(), skipCitations = false).normalize(MappedText.of("A claim [3].", 0, 12))
        assertEquals("A claim [3].", kept.text)
    }

    @Test
    fun aRunawayPatternIsAbandonedNotFatal() {
        val text = "a".repeat(40) + "!"
        val started = System.nanoTime()
        assertEquals(text, speak(text, PronunciationRule(pattern = "(a+)+\$", replacement = "b", kind = RuleKind.REGEX)).text)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1_500)
    }

    private val novel = """
        Chapter 1

        “You stubborn thing,” Mira said, and knocked the brass.

        “It isn’t stubborn,” said Jonah. “It’s waiting.”

        “Waiting for what?” she asked.

        “To be asked.”

        “That is ridiculous.”

        The old lamplighter shrugged. The word “lamp” meant something else to him.
    """.trimIndent()

    private fun document(text: String) = DocumentAssembler.assemble(TextCleaner.cleanPlain(text).blocks)

    private fun spoken(text: String): List<Pair<String, String>> {
        val content = document(text)
        return DialogueAttributor.attribute(content).turns.filter { it.speaker !in Role.reserved }.map { it.speaker to content.text.substring(it.start, it.end).trim('“', '”', ' ') }
    }

    @Test
    fun novelDialogueIsAttributedByTagPronounAndTurn() {
        assertEquals(
            listOf(
                "Mira" to "You stubborn thing,", "Jonah" to "It isn’t stubborn,", "Jonah" to "It’s waiting.", "Mira" to "Waiting for what?", "Jonah" to "To be asked.", "Mira" to "That is ridiculous.",
            ),
            spoken(novel),
        )
    }

    @Test
    fun aPronounReachesBackToSomeoneNamedInTheNarration() {
        val text = "“Hello,” said Mira.\n\n“Hello,” said Jonah.\n\nChapter 2\n\nMira looked at the lamp and took off her cap.\n\n“Please,” she whispered. “It is getting late.”"
        assertEquals(listOf("Mira", "Jonah", "Mira", "Mira"), spoken(text).map { it.first })
    }

    @Test
    fun charactersCarryLineCountsAndRegister() {
        val cast = DialogueAttributor.attribute(document(novel)).characters.associateBy { it.name }
        assertEquals(3, cast.getValue("Mira").lines)
        assertEquals(Register.FEMININE, cast.getValue("Mira").register)
        assertEquals(3, cast.getValue("Jonah").lines)
    }

    @Test
    fun scriptsUseTheirLabelsAndTitlesMergeWithNames() {
        assertEquals(listOf("Mira" to "Who is there?", "Jonah" to "Only me.", "Mira" to "Come up, then."), spoken("MIRA: Who is there?\n\nJONAH: Only me.\n\nMIRA (sighing): Come up, then."))
        assertEquals(listOf("Mr. Darcy", "Mr. Darcy"), spoken("“I have been a selfish being,” said Mr. Darcy.\n\n“All my life,” Darcy added.").map { it.first })
    }

    @Test
    fun definitionsAreNotAScript() {
        val body = "is composed of a stack of six identical layers, each of which has two parts that are described in more detail in the sections which follow this one, along with everything else worth knowing about them."
        assertEquals(emptyList<Pair<String, String>>(), spoken("Encoder: The encoder $body\n\nDecoder: The decoder $body"))
    }

    @Test
    fun aTitleInTheNarrationSettlesRegister() {
        val cast = DialogueAttributor.attribute(document("“Delighted,” said Wickham.\n\nMr. Wickham bowed.\n\n“Good day,” said Wickham.")).characters.single()
        assertEquals(Register.MASCULINE, cast.register)
    }

    @Test
    fun ordinaryColonsAreNotCharacters() {
        assertEquals(emptyList<Pair<String, String>>(), spoken("Note: this is important.\n\nSource: the harbour office.\n\nResults: forty-two lamps."))
    }

    @Test
    fun chaptersNamedForTheirNarratorUseThatVoice() {
        val content = DocumentAssembler.assemble(
            listOf("Mira" to "I climbed the ladder. “Jonah,” I said, “hold it still.”", "Jonah" to "I held it. “It is still,” said Jonah. “Listen,” said Mira.").flatMap { (name, body) ->
                listOf(ai.sourcereader.app.clean.RawBlock(BlockKind.HEADING, name, 1), ai.sourcereader.app.clean.RawBlock(BlockKind.PARAGRAPH, body))
            },
        )
        val turns = DialogueAttributor.attribute(content).turns
        assertEquals("Mira", turns.first { content.text.substring(it.start, it.end).contains("I climbed") }.speaker)
        assertEquals("Jonah", turns.first { content.text.substring(it.start, it.end).contains("I held it") }.speaker)
    }

    private fun plan(text: String, record: DocumentRecord.() -> DocumentRecord = { this }, settings: ReaderSettings = ReaderSettings(narratorId = "n:narrator")): NarrationPlan {
        val content = document(text)
        return NarrationPlan(content, DocumentRecord(title = "t", source = SourceKind.TEXT).record(), settings, DialogueAttributor.attribute(content))
    }

    @Test
    fun oneSentenceCanHoldSeveralVoices() {
        val plan = plan(novel, { copy(characters = listOf(CharacterMapping("Mira", "n:mira"), CharacterMapping("Jonah", "n:jonah"))) })
        val spans = plan.utterance(plan.units.indexOfFirst { plan.content.text.substring(it.sentence.start, it.sentence.end).startsWith("“You") }).spans
        assertEquals(listOf("n:mira", "n:narrator"), spans.map { it.voiceId })
        assertEquals("Mira said, and knocked the brass.", spans[1].text.text)
        val single = plan(novel, { copy(multiVoice = false, characters = listOf(CharacterMapping("Mira", "n:mira"))) })
        assertTrue(single.units.indices.all { i -> single.utterance(i).spans.all { it.voiceId == "n:narrator" } })
    }

    @Test
    fun manualSpeakerWinsOverDetection() {
        val base = plan(novel)
        val target = base.units.first { base.content.text.substring(it.sentence.start, it.sentence.end) == "“To be asked.”" }.sentence
        val corrected = plan(novel, { copy(speakerOverrides = mapOf(target.id to "Mira"), characters = listOf(CharacterMapping("Mira", "n:mira"))) })
        assertEquals("n:mira", corrected.utterance(corrected.indexOfSentence(target.id)).spans.single().voiceId)
    }

    @Test
    fun footnotesAreReadOnlyWhenAsked() {
        val text = "The lamp glowed.\n\n[1] It was brass."
        assertEquals(1, plan(text).units.size)
        assertEquals(2, plan(text, { copy(readFootnotes = true) }).units.size)
    }

    @Test
    fun ssmlSubsetIsUnderstood() {
        val parsed = ProsodyMarkup.parse("<speak>Say <emphasis level=\"strong\">now</emphasis><break time=\"1.5s\"/> <prosody pitch=\"+2st\" volume=\"-6dB\">quietly</prosody> <say-as interpret-as=\"characters\">NASA</say-as> <sub alias=\"kilograms\">kg</sub></speak>")
        assertEquals("Say now quietly NASA kg", parsed.text)
        val marks = parsed.marks.associateBy { it.kind }
        assertEquals(1f, marks.getValue(MarkKind.EMPHASIS).value)
        assertEquals(1500f, marks.getValue(MarkKind.PAUSE).value)
        assertEquals(2f, marks.getValue(MarkKind.PITCH).value)
        assertEquals(-6f, marks.getValue(MarkKind.VOLUME).value)
        assertEquals("kilograms", marks.getValue(MarkKind.SUBSTITUTE).text)
        val spoken = SpeechNormalizer(emptyList()).normalize(MappedText.of(parsed.text, 0, parsed.text.length), marks = parsed.marks)
        assertEquals("Say now quietly N A S A kilograms", spoken.text)
    }

    @Test
    fun ordinaryAnglesAsterisksAndBracketsAreLeftAlone() {
        val text = "If a < b and b > c, then 2 * 3 * 4 [see note]."
        assertEquals(text, ProsodyMarkup.parse(text).text)
    }
}
