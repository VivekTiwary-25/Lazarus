package com.lazarus.app

import com.lazarus.app.data.VocabRepository
import com.lazarus.contracts.SupportedLocale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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
    fun parsesCanonicalIcuVocabAsset() {
        val data = VocabRepository.parse(loadVocabAsset())
        assertEquals(40, data.core40Words.size)
        assertEquals(60, data.extended60Words.size)
        assertEquals(100, data.all100Words.size)
        assertEquals(8, data.emergencyPhrases.size)
        assertTrue(data.ngramSeedSentences.size >= 40)

        for (phrase in data.emergencyPhrases) {
            assertTrue("Missing EN for ${phrase.id}", phrase.enIn.isNotBlank())
            assertTrue("Missing HI for ${phrase.id}", phrase.hiIn.isNotBlank())
            assertTrue("Missing KN for ${phrase.id}", phrase.knIn.isNotBlank())
        }
    }

    @Test
    fun formatsBuiltSentencesOfflineInEnglishHindiAndKannada() {
        val words = listOf("i", "need", "blanket")
        assertEquals("I need blanket", VocabRepository.formatSentenceForLocale(words, SupportedLocale.EN_IN))
        assertEquals("मुझे कंबल चाहिए।", VocabRepository.formatSentenceForLocale(words, SupportedLocale.HI_IN))
        assertEquals("ನನಗೆ ಕಂಬಳಿ ಬೇಕು.", VocabRepository.formatSentenceForLocale(words, SupportedLocale.KN_IN))
    }
}
