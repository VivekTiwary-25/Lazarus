package com.lazarus.app

import com.lazarus.app.data.VocabRepository
import com.lazarus.contracts.SupportedLocale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

class VocabTemplateTest {
    private fun seedSentences(): List<String> {
        val file = listOf(
            File("src/main/assets/icu_vocab_v1.json"),
            File("app/src/main/assets/icu_vocab_v1.json"),
        ).firstOrNull { it.isFile }
            ?: error("Could not locate icu_vocab_v1.json from ${File(".").absolutePath}")
        return VocabRepository.parse(file.readText(Charsets.UTF_8)).ngramSeedSentences
    }

    @Test
    fun everyCanonicalSeedProducesCompleteTextInEveryLocale() {
        val placeholders = Regex("[{}\\[\\]<>$%/]")
        val latin = Regex("[A-Za-z]")
        val seeds = seedSentences()
        assertTrue("Canonical seeds must not be empty", seeds.isNotEmpty())
        for (seed in seeds) {
            val words = seed.split(" ")
            for (locale in SupportedLocale.entries) {
                val label = "$locale: $seed"
                val output = VocabRepository.formatSentenceForLocale(words, locale)
                assertTrue("Blank output for $label", output.isNotBlank())
                assertFalse("Leftover placeholder for $label: $output", placeholders.containsMatchIn(output))
                when (locale) {
                    SupportedLocale.EN_IN -> assertEquals(seed.replaceFirstChar { it.uppercase() }, output)
                    SupportedLocale.HI_IN -> {
                        assertFalse("English fallback for $label: $output", latin.containsMatchIn(output))
                        assertTrue("Missing Hindi text for $label", output.any { it in '\u0900'..'\u097F' })
                        assertTrue("Incomplete Hindi sentence for $label", output.endsWith("।"))
                    }
                    SupportedLocale.KN_IN -> {
                        assertFalse("English fallback for $label: $output", latin.containsMatchIn(output))
                        assertTrue("Missing Kannada text for $label", output.any { it in '\u0C80'..'\u0CFF' })
                        assertTrue("Incomplete Kannada sentence for $label", output.endsWith("."))
                    }
                }
                val paddedWords = listOf(" ") + words.map { "  ${it.uppercase(Locale.ROOT)}  " } + ""
                assertEquals(
                    "Casing/whitespace changed template for $label",
                    output,
                    VocabRepository.formatSentenceForLocale(paddedWords, locale),
                )
            }
        }
    }

    @Test
    fun hindiTirednessAndSleepDoNotRequireSpeakerGender() {
        assertEquals(
            "मुझे थकान हो रही है।",
            VocabRepository.formatSentenceForLocale(listOf("i", "feel", "tired"), SupportedLocale.HI_IN),
        )
        for (verb in listOf("need", "want")) {
            assertEquals(
                "मुझे सोना है।",
                VocabRepository.formatSentenceForLocale(listOf("i", verb, "sleep"), SupportedLocale.HI_IN),
            )
        }
    }
}
