package com.lazarus.app.data

import android.content.Context
import com.lazarus.contracts.SupportedLocale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class EmergencyPhrase(
    val id: String,
    @SerialName("trigger_word") val triggerWord: String,
    @SerialName("en-IN") val enIn: String,
    @SerialName("hi-IN") val hiIn: String,
    @SerialName("kn-IN") val knIn: String,
) {
    fun textFor(locale: SupportedLocale): String = when (locale) {
        SupportedLocale.EN_IN -> enIn
        SupportedLocale.HI_IN -> hiIn
        SupportedLocale.KN_IN -> knIn
    }
}

@Serializable
private data class RawIcuVocab(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    @SerialName("core_40_words") val core40Words: List<String> = emptyList(),
    @SerialName("extended_60_words") val extended60Words: List<String> = emptyList(),
    @SerialName("viseme_collision_pairs_core_40") val visemeCollisionPairsCore40: List<List<String>> = emptyList(),
    @SerialName("emergency_phrases") val emergencyPhrases: List<EmergencyPhrase> = emptyList(),
    @SerialName("ngram_seed_sentences") val ngramSeedSentences: List<String> = emptyList(),
)

data class IcuVocabData(
    val schemaVersion: String,
    val core40Words: List<String>,
    val extended60Words: List<String>,
    val visemeCollisionPairsCore40: List<Pair<String, String>>,
    val emergencyPhrases: List<EmergencyPhrase>,
    val ngramSeedSentences: List<String>,
) {
    val all100Words: List<String> get() = core40Words + extended60Words
}

object VocabRepository {
    private const val ASSET_PATH = "icu_vocab_v1.json"
    private val json = Json { ignoreUnknownKeys = true }

    fun loadFromAssets(context: Context): IcuVocabData {
        val raw = context.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parse(raw)
    }

    fun parse(jsonText: String): IcuVocabData {
        val raw = json.decodeFromString<RawIcuVocab>(jsonText)
        val collisions = raw.visemeCollisionPairsCore40
            .filter { it.size >= 2 }
            .map { it[0] to it[1] }

        return IcuVocabData(
            schemaVersion = raw.schemaVersion,
            core40Words = raw.core40Words,
            extended60Words = raw.extended60Words,
            visemeCollisionPairsCore40 = collisions,
            emergencyPhrases = raw.emergencyPhrases,
            ngramSeedSentences = raw.ngramSeedSentences,
        )
    }

    /**
     * Converts a built Word Mode sentence into the target language completely offline using
     * curated ICU phrase templates + a bilingual word lookup for Core 40 words.
     */
    fun formatSentenceForLocale(words: List<String>, locale: SupportedLocale): String {
        val cleaned = words.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return ""
        if (locale == SupportedLocale.EN_IN) {
            return cleaned.joinToString(" ").replaceFirstChar { it.uppercase() }
        }

        val joined = cleaned.joinToString(" ")
        val exactTemplate = when (locale) {
            SupportedLocale.HI_IN -> EXACT_HI[joined]
            SupportedLocale.KN_IN -> EXACT_KN[joined]
            SupportedLocale.EN_IN -> null
        }
        if (exactTemplate != null) return exactTemplate

        if (cleaned.size == 3 && cleaned[0] == "i" && (cleaned[1] == "need" || cleaned[1] == "want")) {
            val noun = cleaned[2]
            return when (locale) {
                SupportedLocale.HI_IN -> "मुझे ${WORD_HI[noun] ?: noun} चाहिए।"
                SupportedLocale.KN_IN -> "ನನಗೆ ${WORD_KN[noun] ?: noun} ಬೇಕು."
                SupportedLocale.EN_IN -> joined
            }
        }

        if (cleaned.size == 3 && cleaned[0] == "i" && cleaned[1] == "feel") {
            val state = cleaned[2]
            return when (locale) {
                SupportedLocale.HI_IN -> "मुझे ${WORD_HI[state] ?: state} लग रहा है।"
                SupportedLocale.KN_IN -> "ನನಗೆ ${WORD_KN[state] ?: state} ಅನಿಸುತ್ತಿದೆ."
                SupportedLocale.EN_IN -> joined
            }
        }

        if (cleaned.size in 2..3 && cleaned[0] == "call") {
            val target = cleaned[1]
            return when (locale) {
                SupportedLocale.HI_IN -> "कृपया ${WORD_HI[target] ?: target} को बुलाइए।"
                SupportedLocale.KN_IN -> "ದಯವಿಟ್ಟು ${WORD_KN[target] ?: target} ಅವರನ್ನು ಕರೆಯಿರಿ."
                SupportedLocale.EN_IN -> joined
            }
        }

        val dict = if (locale == SupportedLocale.HI_IN) WORD_HI else WORD_KN
        return cleaned.joinToString(" ") { dict[it] ?: it }
    }

    private val EXACT_HI = mapOf(
        "i need water" to "मुझे पानी चाहिए।",
        "i need water please" to "कृपया मुझे पानी दीजिए।",
        "i need blanket" to "मुझे कंबल चाहिए।",
        "i need pillow" to "मुझे तकिया चाहिए।",
        "i need medicine" to "मुझे दवाई चाहिए।",
        "i need help" to "मुझे मदद चाहिए।",
        "i need help now" to "मुझे अभी मदद चाहिए।",
        "i need nurse" to "कृपया नर्स को बुलाइए।",
        "i need doctor" to "कृपया डॉक्टर को बुलाइए।",
        "i need toilet" to "मुझे शौचालय जाना है।",
        "i feel pain" to "मुझे दर्द हो रहा है।",
        "i feel cold" to "मुझे ठंड लग रही है।",
        "i feel hot" to "मुझे गर्मी लग रही है।",
        "i need suction" to "मुझे सक्शन चाहिए।",
        "i need food" to "मुझे खाना चाहिए।",
        "i need sleep" to "मुझे सोना है।",
        "i want water" to "मुझे पानी चाहिए।",
        "i want blanket" to "मुझे कंबल चाहिए।",
        "i want sleep" to "मुझे सोना है।",
        "i want music" to "मुझे संगीत सुनना है।",
        "i want family" to "मुझे अपने परिवार की ज़रूरत है।",
        "i feel tired" to "मुझे थकान हो रही है।",
        "i feel better" to "मुझे अब बेहतर लग रहा है।",
        "i feel worse" to "मुझे अब ज़्यादा खराब लग रहा है।",
        "call nurse please" to "कृपया नर्स को बुलाइए।",
        "call doctor please" to "कृपया डॉक्टर को बुलाइए।",
        "call family please" to "कृपया मेरे परिवार को बुलाइए।",
        "help me please" to "कृपया मेरी मदद कीजिए।",
        "stop please" to "कृपया रुकिए।",
        "wait please" to "कृपया इंतज़ार कीजिए।",
        "pain in chest" to "मेरी छाती में दर्द है।",
        "pain in head" to "मेरे सिर में दर्द है।",
        "pain in throat" to "मेरे गले में दर्द है।",
        "pain in stomach" to "मेरे पेट में दर्द है।",
        "more water please" to "कृपया मुझे और पानी दीजिए।",
        "less light please" to "कृपया रोशनी कम कीजिए।",
        "yes please" to "हाँ, कृपया।",
        "no thank you" to "नहीं, धन्यवाद।",
        "i need oxygen" to "मुझे ऑक्सीजन चाहिए।",
        "my mouth dry" to "मेरा मुँह सूख रहा है।",
    )

    private val EXACT_KN = mapOf(
        "i need water" to "ನನಗೆ ನೀರು ಬೇಕು.",
        "i need water please" to "ದಯವಿಟ್ಟು ನನಗೆ ನೀರು ಕೊಡಿ.",
        "i need blanket" to "ನನಗೆ ಕಂಬಳಿ ಬೇಕು.",
        "i need pillow" to "ನನಗೆ ದಿಂಬು ಬೇಕು.",
        "i need medicine" to "ನನಗೆ ಔಷಧಿ ಬೇಕು.",
        "i need help" to "ನನಗೆ ಸಹಾಯ ಬೇಕು.",
        "i need help now" to "ನನಗೆ ಈಗಲೇ ಸಹಾಯ ಬೇಕು.",
        "i need nurse" to "ದಯವಿಟ್ಟು ನರ್ಸ್ ಅವರನ್ನು ಕರೆಯಿರಿ.",
        "i need doctor" to "ದಯವಿಟ್ಟು ಡಾಕ್ಟರ್ ಅವರನ್ನು ಕರೆಯಿರಿ.",
        "i need toilet" to "ನನಗೆ ಶೌಚಾಲಯಕ್ಕೆ ಹೋಗಬೇಕು.",
        "i feel pain" to "ನನಗೆ ನೋವಾಗುತ್ತಿದೆ.",
        "i feel cold" to "ನನಗೆ ಚಳಿಯಾಗುತ್ತಿದೆ.",
        "i feel hot" to "ನನಗೆ ಬಿಸಿಯಾಗುತ್ತಿದೆ.",
        "i need suction" to "ನನಗೆ ಸಕ್ಷನ್ ಬೇಕು.",
        "i need food" to "ನನಗೆ ಊಟ ಬೇಕು.",
        "i need sleep" to "ನನಗೆ ನಿದ್ರೆ ಮಾಡಬೇಕು.",
        "i want water" to "ನನಗೆ ನೀರು ಬೇಕು.",
        "i want blanket" to "ನನಗೆ ಕಂಬಳಿ ಬೇಕು.",
        "i want sleep" to "ನನಗೆ ನಿದ್ರೆ ಮಾಡಬೇಕು.",
        "i want music" to "ನನಗೆ ಸಂಗೀತ ಕೇಳಬೇಕು.",
        "i want family" to "ನನಗೆ ನನ್ನ ಕುಟುಂಬದವರು ಬೇಕು.",
        "i feel tired" to "ನನಗೆ ಸುಸ್ತಾಗಿದೆ.",
        "i feel better" to "ನನಗೆ ಈಗ ಉತ್ತಮ ಅನಿಸುತ್ತಿದೆ.",
        "i feel worse" to "ನನಗೆ ಈಗ ಇನ್ನಷ್ಟು ಕೆಟ್ಟದಾಗಿ ಅನಿಸುತ್ತಿದೆ.",
        "call nurse please" to "ದಯವಿಟ್ಟು ನರ್ಸ್ ಅವರನ್ನು ಕರೆಯಿರಿ.",
        "call doctor please" to "ದಯವಿಟ್ಟು ಡಾಕ್ಟರ್ ಅವರನ್ನು ಕರೆಯಿರಿ.",
        "call family please" to "ದಯವಿಟ್ಟು ನನ್ನ ಕುಟುಂಬದವರನ್ನು ಕರೆಯಿರಿ.",
        "help me please" to "ದಯವಿಟ್ಟು ನನಗೆ ಸಹಾಯ ಮಾಡಿ.",
        "stop please" to "ದಯವಿಟ್ಟು ನಿಲ್ಲಿಸಿ.",
        "wait please" to "ದಯವಿಟ್ಟು ಕಾಯಿರಿ.",
        "pain in chest" to "ನನ್ನ ಎದೆಯಲ್ಲಿ ನೋವಿದೆ.",
        "pain in head" to "ನನ್ನ ತಲೆಯಲ್ಲಿ ನೋವಿದೆ.",
        "pain in throat" to "ನನ್ನ ಗಂಟಲಿನಲ್ಲಿ ನೋವಿದೆ.",
        "pain in stomach" to "ನನ್ನ ಹೊಟ್ಟೆಯಲ್ಲಿ ನೋವಿದೆ.",
        "more water please" to "ದಯವಿಟ್ಟು ನನಗೆ ಇನ್ನಷ್ಟು ನೀರು ಕೊಡಿ.",
        "less light please" to "ದಯವಿಟ್ಟು ಬೆಳಕನ್ನು ಕಡಿಮೆ ಮಾಡಿ.",
        "yes please" to "ಹೌದು, ದಯವಿಟ್ಟು.",
        "no thank you" to "ಬೇಡ, ಧನ್ಯವಾದಗಳು.",
        "i need oxygen" to "ನನಗೆ ಆಮ್ಲಜನಕ ಬೇಕು.",
        "my mouth dry" to "ನನ್ನ ಬಾಯಿ ಒಣಗಿದೆ.",
    )

    private val WORD_HI = mapOf(
        "i" to "मैं", "you" to "आप", "need" to "चाहिए", "want" to "चाहिए",
        "feel" to "महसूस", "call" to "बुलाइए", "help" to "मदद", "stop" to "रुकिए",
        "wait" to "रुकिए", "please" to "कृपया", "water" to "पानी", "pain" to "दर्द",
        "nurse" to "नर्स", "doctor" to "डॉक्टर", "family" to "परिवार", "medicine" to "दवाई",
        "breath" to "सांस", "blanket" to "कंबल", "pillow" to "तकिया", "toilet" to "शौचालय",
        "food" to "खाना", "sleep" to "नींद", "cough" to "खांसी", "suction" to "सक्शन",
        "yes" to "हाँ", "no" to "नहीं", "hot" to "गर्मी", "cold" to "ठंड",
        "tired" to "थकान", "better" to "बेहतर", "worse" to "खराब", "more" to "और",
        "less" to "कम", "now" to "अभी", "head" to "सिर", "chest" to "छाती",
        "throat" to "गला", "stomach" to "पेट", "light" to "रोशनी", "music" to "संगीत",
    )

    private val WORD_KN = mapOf(
        "i" to "ನಾನು", "you" to "ನೀವು", "need" to "ಬೇಕು", "want" to "ಬೇಕು",
        "feel" to "ಅನಿಸುತ್ತಿದೆ", "call" to "ಕರೆಯಿರಿ", "help" to "ಸಹಾಯ", "stop" to "ನಿಲ್ಲಿಸಿ",
        "wait" to "ನಿಲ್ಲಿಸಿ", "please" to "ದಯವಿಟ್ಟು", "water" to "ನೀರು", "pain" to "ನೋವು",
        "nurse" to "ನರ್ಸ್", "doctor" to "ಡಾಕ್ಟರ್", "family" to "ಕುಟುಂಬ", "medicine" to "ಔಷಧಿ",
        "breath" to "ಉಸಿರು", "blanket" to "ಕಂಬಳಿ", "pillow" to "ದಿಂಬು", "toilet" to "ಶೌಚಾಲಯ",
        "food" to "ಊಟ", "sleep" to "ನಿದ್ರೆ", "cough" to "ಕೆಮ್ಮು", "suction" to "ಸಕ್ಷನ್",
        "yes" to "ಹೌದು", "no" to "ಇಲ್ಲ", "hot" to "ಬಿಸಿ", "cold" to "ಚಳಿ",
        "tired" to "ಸುಸ್ತು", "better" to "ಪರವಾಗಿಲ್ಲ", "worse" to "ಹೆಚ್ಚಾಗಿದೆ", "more" to "ಇನ್ನೂ",
        "less" to "ಕಡಿಮೆ", "now" to "ಈಗ", "head" to "ತಲೆ", "chest" to "ಎದೆ",
        "throat" to "ಗಂಟಲು", "stomach" to "ಹೊಟ್ಟೆ", "light" to "ಬೆಳಕು", "music" to "ಸಂಗೀತ",
    )
}
