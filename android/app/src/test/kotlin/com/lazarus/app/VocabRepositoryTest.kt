package com.lazarus.app

import com.lazarus.app.data.VocabRepository
import com.lazarus.contracts.SupportedLocale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

class VocabRepositoryTest {
    private fun loadVocabAsset(): String {
        val candidates = listOf(
            File("src/main/assets/icu_vocab_v1.json"),
            File("app/src/main/assets/icu_vocab_v1.json"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Could not locate icu_vocab_v1.json from ${File(".").absolutePath}")
        return file.readText(Charsets.UTF_8)
    }

    @Test
    fun parsesCanonicalCore40AndExtended60WordsUniquelyAndDisjointly() {
        val data = VocabRepository.parse(loadVocabAsset())

        assertEquals("1.0", data.schemaVersion)
        assertEquals(40, data.core40Words.size)
        assertEquals(60, data.extended60Words.size)
        assertEquals(100, data.all100Words.size)
        assertEquals(data.core40Words + data.extended60Words, data.all100Words)

        val coreSet = data.core40Words.toSet()
        val extendedSet = data.extended60Words.toSet()
        assertEquals("core40Words must be unique", 40, coreSet.size)
        assertEquals("extended60Words must be unique", 60, extendedSet.size)
        assertTrue(
            "core40Words and extended60Words must be disjoint, overlap=${coreSet intersect extendedSet}",
            (coreSet intersect extendedSet).isEmpty(),
        )

        for (word in data.core40Words) {
            assertTrue("core40 word must be non-blank", word.isNotBlank())
            assertEquals("core40 word must be trimmed", word.trim(), word)
            assertEquals("core40 word must be lowercase", word.lowercase(Locale.ROOT), word)
        }
        for (word in data.extended60Words) {
            assertTrue("extended60 word must be non-blank", word.isNotBlank())
            assertEquals("extended60 word must be trimmed", word.trim(), word)
            assertEquals("extended60 word must be lowercase", word.lowercase(Locale.ROOT), word)
        }

        assertTrue("Expected viseme collision pairs for core40", data.visemeCollisionPairsCore40.isNotEmpty())
        for ((first, second) in data.visemeCollisionPairsCore40) {
            assertTrue("Collision word '$first' must be in core40", first in coreSet)
            assertTrue("Collision word '$second' must be in core40", second in coreSet)
            assertNotEquals("Collision pair must contain distinct words", first, second)
        }
    }

    @Test
    fun parsesCanonicalEmergencyPhrasesAndNgramSeedSentences() {
        val data = VocabRepository.parse(loadVocabAsset())

        assertEquals(8, data.emergencyPhrases.size)
        val expectedIds = (1..8).map { "P0$it" }
        assertEquals(expectedIds, data.emergencyPhrases.map { it.id })

        val coreSet = data.core40Words.toSet()
        for (phrase in data.emergencyPhrases) {
            assertTrue("Missing trigger_word for ${phrase.id}", phrase.triggerWord.isNotBlank())
            assertTrue("Trigger word '${phrase.triggerWord}' for ${phrase.id} should be in core40", phrase.triggerWord in coreSet)
            assertTrue("Missing EN for ${phrase.id}", phrase.enIn.isNotBlank())
            assertTrue("Missing HI for ${phrase.id}", phrase.hiIn.isNotBlank())
            assertTrue("Missing KN for ${phrase.id}", phrase.knIn.isNotBlank())
            assertEquals(phrase.enIn, phrase.textFor(SupportedLocale.EN_IN))
            assertEquals(phrase.hiIn, phrase.textFor(SupportedLocale.HI_IN))
            assertEquals(phrase.knIn, phrase.textFor(SupportedLocale.KN_IN))
        }

        assertTrue("Expected at least 40 ngram seed sentences", data.ngramSeedSentences.size >= 40)
        for (sentence in data.ngramSeedSentences) {
            assertTrue("ngram seed sentence must be non-blank", sentence.isNotBlank())
        }
    }

    @Test
    fun parseIgnoresUnknownFieldsAndMalformedCollisionEntries() {
        val rawJson = """
            {
              "schema_version": "1.0",
              "extra_ignored_key": 123,
              "core_40_words": ["water", "pain"],
              "extended_60_words": ["oxygen"],
              "viseme_collision_pairs_core_40": [["water"], ["water", "pain"]],
              "emergency_phrases": [],
              "ngram_seed_sentences": ["i need water"]
            }
        """.trimIndent()

        val parsed = VocabRepository.parse(rawJson)
        assertEquals(listOf("water", "pain"), parsed.core40Words)
        assertEquals(listOf("oxygen"), parsed.extended60Words)
        assertEquals(listOf("water" to "pain"), parsed.visemeCollisionPairsCore40)
        assertEquals(listOf("i need water"), parsed.ngramSeedSentences)
    }

    @Test
    fun formatSentenceForLocaleReturnsEmptyStringForEmptyOrBlankInputs() {
        for (locale in SupportedLocale.entries) {
            assertEquals("", VocabRepository.formatSentenceForLocale(emptyList(), locale))
            assertEquals("", VocabRepository.formatSentenceForLocale(listOf("", "   ", "\t"), locale))
        }
    }

    @Test
    fun formatSentenceForEnglishNormalizesWhitespaceAndCapitalizesFirstChar() {
        assertEquals(
            "I need blanket",
            VocabRepository.formatSentenceForLocale(listOf("i", "need", "blanket"), SupportedLocale.EN_IN),
        )
        assertEquals(
            "I need water",
            VocabRepository.formatSentenceForLocale(listOf("  I ", " ", "NEED", " Water "), SupportedLocale.EN_IN),
        )
        assertEquals(
            "I have pain",
            VocabRepository.formatSentenceForLocale(listOf("i", "have", "pain"), SupportedLocale.EN_IN),
        )
        assertEquals(
            "Call nurse",
            VocabRepository.formatSentenceForLocale(listOf("call", "nurse"), SupportedLocale.EN_IN),
        )
        assertEquals(
            "Water",
            VocabRepository.formatSentenceForLocale(listOf("water"), SupportedLocale.EN_IN),
        )
    }

    @Test
    fun formatSentenceForHindiAndKannadaCoversCommonIcuDemoPhrases() {
        // Exact templates: "i need water", "i need blanket", "i feel pain"
        assertEquals(
            "मुझे पानी चाहिए।",
            VocabRepository.formatSentenceForLocale(listOf("i", "need", "water"), SupportedLocale.HI_IN),
        )
        assertEquals(
            "ನನಗೆ ನೀರು ಬೇಕು.",
            VocabRepository.formatSentenceForLocale(listOf("i", "need", "water"), SupportedLocale.KN_IN),
        )

        assertEquals(
            "मुझे कंबल चाहिए।",
            VocabRepository.formatSentenceForLocale(listOf("i", "need", "blanket"), SupportedLocale.HI_IN),
        )
        assertEquals(
            "ನನಗೆ ಕಂಬಳಿ ಬೇಕು.",
            VocabRepository.formatSentenceForLocale(listOf("i", "need", "blanket"), SupportedLocale.KN_IN),
        )

        // Input casing & extra whitespace still hit the exact template
        assertEquals(
            "मुझे कंबल चाहिए।",
            VocabRepository.formatSentenceForLocale(listOf("  I", " NEED ", "", "BLANKET "), SupportedLocale.HI_IN),
        )
        assertEquals(
            "ನನಗೆ ಕಂಬಳಿ ಬೇಕು.",
            VocabRepository.formatSentenceForLocale(listOf("  I", " NEED ", "", "BLANKET "), SupportedLocale.KN_IN),
        )

        assertEquals(
            "मुझे दर्द हो रहा है।",
            VocabRepository.formatSentenceForLocale(listOf("i", "feel", "pain"), SupportedLocale.HI_IN),
        )
        assertEquals(
            "ನನಗೆ ನೋವಾಗುತ್ತಿದೆ.",
            VocabRepository.formatSentenceForLocale(listOf("i", "feel", "pain"), SupportedLocale.KN_IN),
        )

        // "i have pain": falls back gracefully to word-by-word lookup with unknown word preserved
        assertEquals(
            "मैं have दर्द",
            VocabRepository.formatSentenceForLocale(listOf("i", "have", "pain"), SupportedLocale.HI_IN),
        )
        assertEquals(
            "ನಾನು have ನೋವು",
            VocabRepository.formatSentenceForLocale(listOf("i", "have", "pain"), SupportedLocale.KN_IN),
        )

        // "call nurse" (2-word and 3-word call template)
        assertEquals(
            "कृपया नर्स को बुलाइए।",
            VocabRepository.formatSentenceForLocale(listOf("call", "nurse"), SupportedLocale.HI_IN),
        )
        assertEquals(
            "ದಯವಿಟ್ಟು ನರ್ಸ್ ಅವರನ್ನು ಕರೆಯಿರಿ.",
            VocabRepository.formatSentenceForLocale(listOf("call", "nurse"), SupportedLocale.KN_IN),
        )
        assertEquals(
            "कृपया नर्स को बुलाइए।",
            VocabRepository.formatSentenceForLocale(listOf("call", "nurse", "please"), SupportedLocale.HI_IN),
        )
        assertEquals(
            "ದಯವಿಟ್ಟು ನರ್ಸ್ ಅವರನ್ನು ಕರೆಯಿರಿ.",
            VocabRepository.formatSentenceForLocale(listOf("call", "nurse", "please"), SupportedLocale.KN_IN),
        )
    }

    @Test
    fun formatSentenceForHindiAndKannadaCoversDynamicTemplates() {
        // Dynamic "i want <core40>" and canonical oxygen templates
        assertEquals(
            "मुझे खाना चाहिए।",
            VocabRepository.formatSentenceForLocale(listOf("i", "want", "food"), SupportedLocale.HI_IN),
        )
        assertEquals(
            "ನನಗೆ ಊಟ ಬೇಕು.",
            VocabRepository.formatSentenceForLocale(listOf("i", "want", "food"), SupportedLocale.KN_IN),
        )
        assertEquals(
            "मुझे ऑक्सीजन चाहिए।",
            VocabRepository.formatSentenceForLocale(listOf("i", "need", "oxygen"), SupportedLocale.HI_IN),
        )
        assertEquals(
            "ನನಗೆ ಆಮ್ಲಜನಕ ಬೇಕು.",
            VocabRepository.formatSentenceForLocale(listOf("i", "need", "oxygen"), SupportedLocale.KN_IN),
        )

        // Canonical tiredness and dynamic "i feel <unseen>" templates
        assertEquals(
            "मुझे थकान हो रही है।",
            VocabRepository.formatSentenceForLocale(listOf("i", "feel", "tired"), SupportedLocale.HI_IN),
        )
        assertEquals(
            "ನನಗೆ ಸುಸ್ತಾಗಿದೆ.",
            VocabRepository.formatSentenceForLocale(listOf("i", "feel", "tired"), SupportedLocale.KN_IN),
        )
        assertEquals(
            "मुझे dizzy लग रहा है।",
            VocabRepository.formatSentenceForLocale(listOf("i", "feel", "dizzy"), SupportedLocale.HI_IN),
        )
        assertEquals(
            "ನನಗೆ dizzy ಅನಿಸುತ್ತಿದೆ.",
            VocabRepository.formatSentenceForLocale(listOf("i", "feel", "dizzy"), SupportedLocale.KN_IN),
        )

        // "call <unseen>"
        assertEquals(
            "कृपया mother को बुलाइए।",
            VocabRepository.formatSentenceForLocale(listOf("call", "mother"), SupportedLocale.HI_IN),
        )
        assertEquals(
            "ದಯವಿಟ್ಟು mother ಅವರನ್ನು ಕರೆಯಿರಿ.",
            VocabRepository.formatSentenceForLocale(listOf("call", "mother"), SupportedLocale.KN_IN),
        )
    }

    @Test
    fun formatSentenceLocalizesEveryCore40WordAndFallsBackGracefullyForUnseenCombinations() {
        val data = VocabRepository.parse(loadVocabAsset())
        for (word in data.core40Words) {
            val hi = VocabRepository.formatSentenceForLocale(listOf(word), SupportedLocale.HI_IN)
            val kn = VocabRepository.formatSentenceForLocale(listOf(word), SupportedLocale.KN_IN)
            assertTrue("Expected non-blank HI word for '$word'", hi.isNotBlank())
            assertTrue("Expected non-blank KN word for '$word'", kn.isNotBlank())
            assertNotEquals("Expected localized HI word for '$word'", word, hi)
            assertNotEquals("Expected localized KN word for '$word'", word, kn)
        }

        // Canonical polite request uses a complete sentence rather than word-by-word lookup
        assertEquals(
            "कृपया मुझे और पानी दीजिए।",
            VocabRepository.formatSentenceForLocale(listOf("more", "water", "please"), SupportedLocale.HI_IN),
        )
        assertEquals(
            "ದಯವಿಟ್ಟು ನನಗೆ ಇನ್ನಷ್ಟು ನೀರು ಕೊಡಿ.",
            VocabRepository.formatSentenceForLocale(listOf("more", "water", "please"), SupportedLocale.KN_IN),
        )

        // Arbitrary completely unseen word combination
        val unseen = listOf("zebra", "umbrella", "quantum")
        assertEquals("Zebra umbrella quantum", VocabRepository.formatSentenceForLocale(unseen, SupportedLocale.EN_IN))
        assertEquals("zebra umbrella quantum", VocabRepository.formatSentenceForLocale(unseen, SupportedLocale.HI_IN))
        assertEquals("zebra umbrella quantum", VocabRepository.formatSentenceForLocale(unseen, SupportedLocale.KN_IN))

        // Mixed unseen + known core words in a 4-word sequence
        val mixed = listOf("oxygen", "mask", "tight", "now")
        assertEquals("Oxygen mask tight now", VocabRepository.formatSentenceForLocale(mixed, SupportedLocale.EN_IN))
        assertEquals("oxygen mask tight अभी", VocabRepository.formatSentenceForLocale(mixed, SupportedLocale.HI_IN))
        assertEquals("oxygen mask tight ಈಗ", VocabRepository.formatSentenceForLocale(mixed, SupportedLocale.KN_IN))
    }
}
