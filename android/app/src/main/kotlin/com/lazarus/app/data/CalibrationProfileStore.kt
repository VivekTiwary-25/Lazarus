package com.lazarus.app.data

import com.lazarus.contracts.GazeCalibrationProfile
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Persists per-user [GazeCalibrationProfile] as UTF-8 JSON at `<baseDir>/calibration_<userId>.json`.
 *
 * Pure JVM (kotlinx.serialization + java.io), so it works in host unit tests with a temp folder.
 * Writes are atomic (temp file + rename) and [load] returns null for missing, corrupt, or
 * semantically invalid profiles instead of throwing.
 */
class CalibrationProfileStore(private val baseDir: File) {

    @Serializable
    private data class ProfileDto(
        val centerBaseline: Float,
        val leftThreshold: Float,
        val rightThreshold: Float,
        val upThreshold: Float,
        val dwellDurationMs: Long,
        val centerSettleGraceMs: Long,
    )

    /** @throws IllegalArgumentException if [profile] is invalid or [userId] sanitizes to empty. */
    fun save(userId: String, profile: GazeCalibrationProfile) {
        require(isValid(profile)) { "Invalid GazeCalibrationProfile: $profile" }
        val target = fileFor(userId)
        baseDir.mkdirs()
        val tmp = File(baseDir, target.name + ".tmp")
        val text = JSON.encodeToString(ProfileDto.serializer(), profile.toDto())
        try {
            tmp.writeText(text, StandardCharsets.UTF_8)
            try {
                Files.move(
                    tmp.toPath(), target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    /** Returns the stored profile, or null if absent, unreadable, corrupt, or invalid. */
    fun load(userId: String): GazeCalibrationProfile? {
        val file = fileOrNull(userId) ?: return null
        if (!file.isFile) return null
        return try {
            val dto = JSON.decodeFromString(ProfileDto.serializer(), file.readText(StandardCharsets.UTF_8))
            dto.toProfile().takeIf(::isValid)
        } catch (_: Exception) {
            // SerializationException, IllegalArgumentException, IOException, ...
            null
        }
    }

    /** Deletes the stored profile. Returns true if a file was removed. */
    fun clear(userId: String): Boolean {
        val file = fileOrNull(userId) ?: return false
        return try {
            Files.deleteIfExists(file.toPath())
        } catch (_: IOException) {
            false
        }
    }

    private fun fileOrNull(userId: String): File? =
        try {
            fileFor(userId)
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun fileFor(userId: String): File {
        val safe = sanitizeUserId(userId)
        require(safe.isNotEmpty()) { "userId has no safe characters" }
        return File(baseDir, "calibration_$safe.json")
    }

    private fun GazeCalibrationProfile.toDto() = ProfileDto(
        centerBaseline, leftThreshold, rightThreshold, upThreshold, dwellDurationMs, centerSettleGraceMs,
    )

    private fun ProfileDto.toProfile() = GazeCalibrationProfile(
        centerBaseline = centerBaseline,
        leftThreshold = leftThreshold,
        rightThreshold = rightThreshold,
        upThreshold = upThreshold,
        dwellDurationMs = dwellDurationMs,
        centerSettleGraceMs = centerSettleGraceMs,
    )

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true; prettyPrint = false }

        /** Keeps only `[A-Za-z0-9_-]`; every other character (including `.`, `/`, `\`) is dropped. */
        fun sanitizeUserId(userId: String): String =
            userId.filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '-' }

        fun isValid(p: GazeCalibrationProfile): Boolean =
            p.centerBaseline.isFinite() && p.leftThreshold.isFinite() &&
                p.rightThreshold.isFinite() && p.upThreshold.isFinite() &&
                p.leftThreshold < p.centerBaseline && p.centerBaseline < p.rightThreshold &&
                p.dwellDurationMs > 0L && p.centerSettleGraceMs >= 0L
    }
}
