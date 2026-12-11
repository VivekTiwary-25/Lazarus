package com.lazarus.vsr

import androidx.room.withTransaction
import com.lazarus.contracts.LearningMeterStats
import com.lazarus.vsr.db.ConfirmationLogEntity
import com.lazarus.vsr.db.LazarusDatabase
import com.lazarus.vsr.db.NgramCountEntity
import com.lazarus.vsr.db.UserExemplarEntity
import com.lazarus.vsr.db.UserProfileEntity
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class PersistedExemplar(
    val id: Long,
    val userId: String,
    val wordId: String,
    val isSeed: Boolean,
    val embedding768: FloatArray?,
    val articulatory30x128: FloatArray,
    val createdAtMs: Long,
)

data class UndoResult(
    val undoneTxId: Long,
    val removedExemplarId: Long,
    val wordId: String,
    val prevWords: List<String>,
)

data class PersistedNgramCount(
    val contextKey: String,
    val nextWordId: String,
    val count: Int,
)

object FloatArrayCodec {
    fun encode(values: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(values.size * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach { buffer.putInt(it.toRawBits()) }
        return buffer.array()
    }

    fun decode(bytes: ByteArray): FloatArray {
        require(bytes.size % Float.SIZE_BYTES == 0) { "Float data length must be divisible by 4" }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / Float.SIZE_BYTES) { Float.fromBits(buffer.int) }
    }
}

interface PersonalizationRepository {
    suspend fun saveProfile(userId: String, displayName: String, calibrationJson: String, preferredLocale: String)
    suspend fun loadProfile(userId: String): UserProfileEntity?
    suspend fun loadExemplars(userId: String): List<PersistedExemplar>
    suspend fun clearSeedExemplars(userId: String)
    suspend fun insertSeedExemplar(
        userId: String,
        wordId: String,
        embedding768: FloatArray?,
        articulatory30x128: FloatArray,
        createdAtMs: Long,
    ): Long
    suspend fun recordConfirmation(
        userId: String,
        wordId: String,
        prevWords: List<String>,
        embedding768: FloatArray?,
        articulatory30x128: FloatArray,
        wasTop1: Boolean,
        createdAtMs: Long,
    ): Pair<Long, Long>
    suspend fun popLastConfirmation(userId: String): UndoResult?
    suspend fun upsertNgramCounts(userId: String, counts: List<PersistedNgramCount>)
    suspend fun loadNgramCounts(userId: String): List<PersistedNgramCount>
    suspend fun getLearningStats(userId: String): LearningMeterStats
}

class RoomPersonalizationRepository(private val db: LazarusDatabase) : PersonalizationRepository {
    private val dao get() = db.lazarusDao()

    override suspend fun saveProfile(
        userId: String,
        displayName: String,
        calibrationJson: String,
        preferredLocale: String,
    ) {
        val createdAtMs = dao.getProfile(userId)?.createdAtMs ?: System.currentTimeMillis()
        dao.upsertProfile(UserProfileEntity(userId, displayName, calibrationJson, preferredLocale, createdAtMs))
    }

    override suspend fun loadProfile(userId: String): UserProfileEntity? = dao.getProfile(userId)

    override suspend fun loadExemplars(userId: String): List<PersistedExemplar> =
        dao.getExemplarsForUser(userId).map(UserExemplarEntity::toPersisted)

    override suspend fun clearSeedExemplars(userId: String) = dao.deleteAllSeedExemplarsForUser(userId)

    override suspend fun insertSeedExemplar(
        userId: String,
        wordId: String,
        embedding768: FloatArray?,
        articulatory30x128: FloatArray,
        createdAtMs: Long,
    ): Long = dao.insertExemplar(
        UserExemplarEntity(
            userId = userId,
            wordId = wordId,
            isSeed = true,
            embedding768 = embedding768?.let(FloatArrayCodec::encode),
            articulatory30x128 = FloatArrayCodec.encode(articulatory30x128),
            createdAtMs = createdAtMs,
        ),
    )

    override suspend fun recordConfirmation(
        userId: String,
        wordId: String,
        prevWords: List<String>,
        embedding768: FloatArray?,
        articulatory30x128: FloatArray,
        wasTop1: Boolean,
        createdAtMs: Long,
    ): Pair<Long, Long> = db.withTransaction {
        val exemplarId = dao.insertExemplar(
            UserExemplarEntity(
                userId = userId,
                wordId = wordId,
                isSeed = false,
                embedding768 = embedding768?.let(FloatArrayCodec::encode),
                articulatory30x128 = FloatArrayCodec.encode(articulatory30x128),
                createdAtMs = createdAtMs,
            ),
        )
        val context = prevWords.takeLast(MAX_CONTEXT_WORDS)
        val txId = dao.insertConfirmation(
            ConfirmationLogEntity(
                userId = userId,
                exemplarId = exemplarId,
                wordId = wordId,
                prevWord1 = context.getOrNull(0),
                prevWord2 = context.getOrNull(1),
                wasTop1 = wasTop1,
                createdAtMs = createdAtMs,
            ),
        )
        txId to exemplarId
    }

    override suspend fun popLastConfirmation(userId: String): UndoResult? = db.withTransaction {
        val latest = dao.getLatestConfirmation(userId) ?: return@withTransaction null
        dao.deleteConfirmationById(latest.txId)
        dao.deleteExemplarById(latest.exemplarId)
        UndoResult(
            undoneTxId = latest.txId,
            removedExemplarId = latest.exemplarId,
            wordId = latest.wordId,
            prevWords = listOfNotNull(latest.prevWord1, latest.prevWord2),
        )
    }

    override suspend fun upsertNgramCounts(userId: String, counts: List<PersistedNgramCount>) {
        if (counts.isEmpty()) return
        dao.upsertNgramCounts(counts.map { NgramCountEntity(userId, it.contextKey, it.nextWordId, it.count) })
        dao.pruneZeroNgrams(userId)
    }

    override suspend fun loadNgramCounts(userId: String): List<PersistedNgramCount> =
        dao.getNgramCounts(userId).map { PersistedNgramCount(it.contextKey, it.nextWordId, it.count) }

    override suspend fun getLearningStats(userId: String): LearningMeterStats =
        dao.getAllConfirmations(userId).toLearningMeterStats()
}

class InMemoryPersonalizationRepository : PersonalizationRepository {
    private val mutex = Mutex()
    private val profiles = mutableMapOf<String, UserProfileEntity>()
    private val exemplars = mutableMapOf<Long, UserExemplarEntity>()
    private val confirmations = mutableMapOf<Long, ConfirmationLogEntity>()
    private val ngramCounts = mutableMapOf<Triple<String, String, String>, NgramCountEntity>()
    private var nextExemplarId = 1L
    private var nextTxId = 1L

    override suspend fun saveProfile(
        userId: String,
        displayName: String,
        calibrationJson: String,
        preferredLocale: String,
    ) = mutex.withLock {
        val createdAtMs = profiles[userId]?.createdAtMs ?: System.currentTimeMillis()
        profiles[userId] = UserProfileEntity(userId, displayName, calibrationJson, preferredLocale, createdAtMs)
    }

    override suspend fun loadProfile(userId: String): UserProfileEntity? = mutex.withLock { profiles[userId] }

    override suspend fun loadExemplars(userId: String): List<PersistedExemplar> = mutex.withLock {
        exemplars.values
            .asSequence()
            .filter { it.userId == userId }
            .sortedWith(compareBy<UserExemplarEntity> { it.createdAtMs }.thenBy { it.id })
            .map(UserExemplarEntity::toPersisted)
            .toList()
    }

    override suspend fun clearSeedExemplars(userId: String) {
        mutex.withLock {
            exemplars.values.removeAll { it.userId == userId && it.isSeed }
        }
    }

    override suspend fun insertSeedExemplar(
        userId: String,
        wordId: String,
        embedding768: FloatArray?,
        articulatory30x128: FloatArray,
        createdAtMs: Long,
    ): Long = mutex.withLock {
        val id = nextExemplarId++
        exemplars[id] = UserExemplarEntity(
            id = id,
            userId = userId,
            wordId = wordId,
            isSeed = true,
            embedding768 = embedding768?.let(FloatArrayCodec::encode),
            articulatory30x128 = FloatArrayCodec.encode(articulatory30x128),
            createdAtMs = createdAtMs,
        )
        id
    }

    override suspend fun recordConfirmation(
        userId: String,
        wordId: String,
        prevWords: List<String>,
        embedding768: FloatArray?,
        articulatory30x128: FloatArray,
        wasTop1: Boolean,
        createdAtMs: Long,
    ): Pair<Long, Long> = mutex.withLock {
        val exemplarId = nextExemplarId++
        exemplars[exemplarId] = UserExemplarEntity(
            id = exemplarId,
            userId = userId,
            wordId = wordId,
            isSeed = false,
            embedding768 = embedding768?.let(FloatArrayCodec::encode),
            articulatory30x128 = FloatArrayCodec.encode(articulatory30x128),
            createdAtMs = createdAtMs,
        )
        val context = prevWords.takeLast(MAX_CONTEXT_WORDS)
        val txId = nextTxId++
        confirmations[txId] = ConfirmationLogEntity(
            txId = txId,
            userId = userId,
            exemplarId = exemplarId,
            wordId = wordId,
            prevWord1 = context.getOrNull(0),
            prevWord2 = context.getOrNull(1),
            wasTop1 = wasTop1,
            createdAtMs = createdAtMs,
        )
        txId to exemplarId
    }

    override suspend fun popLastConfirmation(userId: String): UndoResult? = mutex.withLock {
        val latest = confirmations.values
            .asSequence()
            .filter { it.userId == userId }
            .maxByOrNull { it.txId }
            ?: return@withLock null
        confirmations.remove(latest.txId)
        exemplars.remove(latest.exemplarId)
        UndoResult(
            undoneTxId = latest.txId,
            removedExemplarId = latest.exemplarId,
            wordId = latest.wordId,
            prevWords = listOfNotNull(latest.prevWord1, latest.prevWord2),
        )
    }

    override suspend fun upsertNgramCounts(userId: String, counts: List<PersistedNgramCount>) = mutex.withLock {
        for (count in counts) {
            val key = Triple(userId, count.contextKey, count.nextWordId)
            if (count.count <= 0) ngramCounts.remove(key)
            else ngramCounts[key] = NgramCountEntity(userId, count.contextKey, count.nextWordId, count.count)
        }
    }

    override suspend fun loadNgramCounts(userId: String): List<PersistedNgramCount> = mutex.withLock {
        ngramCounts.values
            .asSequence()
            .filter { it.userId == userId }
            .map { PersistedNgramCount(it.contextKey, it.nextWordId, it.count) }
            .toList()
    }

    override suspend fun getLearningStats(userId: String): LearningMeterStats = mutex.withLock {
        confirmations.values.filter { it.userId == userId }.toLearningMeterStats()
    }
}

private const val MAX_CONTEXT_WORDS = 2

private fun UserExemplarEntity.toPersisted() = PersistedExemplar(
    id = id,
    userId = userId,
    wordId = wordId,
    isSeed = isSeed,
    embedding768 = embedding768?.let(FloatArrayCodec::decode),
    articulatory30x128 = FloatArrayCodec.decode(articulatory30x128),
    createdAtMs = createdAtMs,
)

private fun List<ConfirmationLogEntity>.toLearningMeterStats(): LearningMeterStats {
    val ordered = sortedBy { it.txId }
    val history = ordered.indices.map { index ->
        val start = (index - TOP1_WINDOW_SIZE + 1).coerceAtLeast(0)
        ordered.subList(start, index + 1).count { it.wasTop1 }.toFloat() / (index - start + 1)
    }.takeLast(MAX_HISTORY_POINTS)
    return LearningMeterStats(ordered.size, history)
}

private const val TOP1_WINDOW_SIZE = 5
private const val MAX_HISTORY_POINTS = 10
