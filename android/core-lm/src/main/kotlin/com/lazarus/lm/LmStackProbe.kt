package com.lazarus.lm

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class VocabEntryStub(
    val id: String,
    val en: String
)

/**
 * Compile & serialization probe for :core-lm.
 */
object LmStackProbe {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseSampleEntry(rawJson: String): VocabEntryStub =
        json.decodeFromString(rawJson)
}
