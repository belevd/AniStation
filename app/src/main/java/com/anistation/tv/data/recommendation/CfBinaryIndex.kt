package com.anistation.tv.data.recommendation

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.roundToInt

data class CfNeighbor(
    val malId: Int,
    val score: Float,
)

data class CfIndexHeader(
    val version: Int,
    val flags: Int,
    val itemCount: Int,
    val totalEdges: Int,
    val builtAtEpochSec: Long,
)

/**
 * Compact, zero-GC binary item-to-item Collaborative Filtering index (`ANCF v1`, ADR-0012).
 *
 * Binary layout (Big-Endian):
 * - Header (24 bytes):
 *     magic[4] = "ANCF"
 *     version: u16 (= 1)
 *     flags: u16 (= 0)
 *     itemCount: u32 (N)
 *     totalEdges: u32 (E)
 *     builtAtEpochSec: i64
 * - Index table (N * 12 bytes, sorted by malId ASC):
 *     malId: i32
 *     edgeOffset: u32
 *     edgeCount: u16
 *     franchiseHash: u16
 * - Edge table (E * 6 bytes):
 *     neighborMalId: i32
 *     scoreU16: u16 (quantized 0..65535 -> 0.0..1.0)
 *
 * Backed by [RandomAccessFile] so querying 10–20 seed titles takes < 1 ms and < 1 MB RAM on TV.
 */
class CfBinaryIndex private constructor(
    val header: CfIndexHeader,
    private val raf: RandomAccessFile,
) : Closeable {

    private val indexTableStart: Long = HEADER_SIZE.toLong()
    private val edgeTableStart: Long = HEADER_SIZE.toLong() + header.itemCount.toLong() * INDEX_ENTRY_SIZE

    @Synchronized
    fun lookupNeighbors(malId: Int): List<CfNeighbor> {
        val entry = findIndexEntry(malId) ?: return emptyList()
        if (entry.edgeCount <= 0) return emptyList()

        val byteOffset = edgeTableStart + entry.edgeOffset.toLong() * EDGE_ENTRY_SIZE
        val bytesToRead = entry.edgeCount * EDGE_ENTRY_SIZE
        val buf = ByteArray(bytesToRead)
        raf.seek(byteOffset)
        raf.readFully(buf)

        val bb = ByteBuffer.wrap(buf).order(ByteOrder.BIG_ENDIAN)
        val result = ArrayList<CfNeighbor>(entry.edgeCount)
        repeat(entry.edgeCount) {
            val neighborId = bb.int
            val scoreRaw = bb.short.toInt() and 0xFFFF
            result.add(CfNeighbor(malId = neighborId, score = scoreRaw / 65535f))
        }
        return result
    }

    @Synchronized
    fun getFranchiseHash(malId: Int): Int = findIndexEntry(malId)?.franchiseHash ?: 0

    /**
     * Aggregates item-to-item CF scores across all positive & negative user seeds.
     * Returns top [maxCandidates] positive candidate MAL IDs with normalized scores in `(0f..1f]`.
     */
    fun scoreCandidates(
        positiveSeeds: List<Pair<Int, Float>>,
        negativeSeeds: List<Pair<Int, Float>> = emptyList(),
        excludedMalIds: Set<Int> = emptySet(),
        maxCandidates: Int = 60,
    ): Map<Int, Float> {
        if (positiveSeeds.isEmpty()) return emptyMap()

        val scores = HashMap<Int, Float>()
        val allExcluded = HashSet<Int>(excludedMalIds)
        for ((id, _) in positiveSeeds) allExcluded.add(id)
        for ((id, _) in negativeSeeds) allExcluded.add(id)

        for ((seedId, weight) in positiveSeeds) {
            if (seedId <= 0 || weight <= 0f) continue
            for (neighbor in lookupNeighbors(seedId)) {
                if (neighbor.malId in allExcluded) continue
                scores[neighbor.malId] = (scores[neighbor.malId] ?: 0f) + weight * neighbor.score
            }
        }

        // Gently penalize titles closely associated with dropped / dismissed items
        for ((negId, negWeight) in negativeSeeds) {
            if (negId <= 0) continue
            val penaltyFactor = kotlin.math.abs(negWeight) * 0.35f
            for (neighbor in lookupNeighbors(negId)) {
                val cur = scores[neighbor.malId] ?: continue
                scores[neighbor.malId] = cur - penaltyFactor * neighbor.score
            }
        }

        val positiveEntries = scores.entries
            .filter { it.value > 0f }
            .sortedByDescending { it.value }
            .take(maxCandidates)
        if (positiveEntries.isEmpty()) return emptyMap()

        val maxScore = positiveEntries.first().value.coerceAtLeast(0.0001f)
        return linkedMapOf<Int, Float>().apply {
            for ((malId, rawScore) in positiveEntries) {
                put(malId, (rawScore / maxScore).coerceIn(0f, 1f))
            }
        }
    }

    override fun close() {
        runCatching { raf.close() }
    }

    private data class IndexEntry(
        val malId: Int,
        val edgeOffset: Int,
        val edgeCount: Int,
        val franchiseHash: Int,
    )

    private fun findIndexEntry(targetMalId: Int): IndexEntry? {
        if (header.itemCount <= 0) return null
        var low = 0
        var high = header.itemCount - 1
        val entryBuf = ByteArray(INDEX_ENTRY_SIZE)

        while (low <= high) {
            val mid = (low + high) ushr 1
            raf.seek(indexTableStart + mid.toLong() * INDEX_ENTRY_SIZE)
            raf.readFully(entryBuf)
            val bb = ByteBuffer.wrap(entryBuf).order(ByteOrder.BIG_ENDIAN)
            val midMalId = bb.int
            when {
                midMalId < targetMalId -> low = mid + 1
                midMalId > targetMalId -> high = mid - 1
                else -> {
                    val edgeOffset = bb.int
                    val edgeCount = bb.short.toInt() and 0xFFFF
                    val franchiseHash = bb.short.toInt() and 0xFFFF
                    if (edgeOffset < 0 || edgeOffset.toLong() + edgeCount > header.totalEdges.toLong()) {
                        return null
                    }
                    return IndexEntry(midMalId, edgeOffset, edgeCount, franchiseHash)
                }
            }
        }
        return null
    }

    companion object {
        const val MAGIC = "ANCF"
        const val FORMAT_VERSION = 1
        const val HEADER_SIZE = 24
        const val INDEX_ENTRY_SIZE = 12
        const val EDGE_ENTRY_SIZE = 6

        fun open(file: File): CfBinaryIndex {
            if (!file.exists() || !file.isFile) {
                throw IOException("CF index file not found: ${file.absolutePath}")
            }
            val raf = RandomAccessFile(file, "r")
            try {
                val header = readAndValidateHeader(raf, file.length())
                return CfBinaryIndex(header, raf)
            } catch (t: Throwable) {
                runCatching { raf.close() }
                throw t
            }
        }

        fun validateFile(file: File): Result<CfIndexHeader> = runCatching {
            open(file).use { it.header }
        }

        /**
         * Unpacks a `.bin.gz` (or copies a plain `.bin`) payload into [destBinFile] and validates its header.
         */
        fun unpackAndValidate(sourceFile: File, destBinFile: File): Result<CfIndexHeader> = runCatching {
            val isGzip = FileInputStream(sourceFile).use { fis ->
                val b0 = fis.read()
                val b1 = fis.read()
                b0 == 0x1F && b1 == 0x8B
            }
            destBinFile.parentFile?.mkdirs()
            val tempFile = File(destBinFile.parentFile, "${destBinFile.name}.tmp")
            try {
                BufferedInputStream(FileInputStream(sourceFile)).use { rawIn ->
                    val input = if (isGzip) GZIPInputStream(rawIn) else rawIn
                    FileOutputStream(tempFile).use { out ->
                        input.copyTo(out)
                    }
                }
                val header = validateFile(tempFile).getOrThrow()
                if (destBinFile.exists()) destBinFile.delete()
                if (!tempFile.renameTo(destBinFile)) {
                    tempFile.copyTo(destBinFile, overwrite = true)
                    tempFile.delete()
                }
                header
            } catch (t: Throwable) {
                tempFile.delete()
                throw t
            }
        }

        /**
         * Writes an `ANCF v1` binary index (used in tests and tooling parity verification).
         */
        fun writeIndex(
            destFile: File,
            neighborsByMalId: Map<Int, List<CfNeighbor>>,
            franchiseHashByMalId: Map<Int, Int> = emptyMap(),
            builtAtEpochSec: Long = System.currentTimeMillis() / 1000L,
            gzip: Boolean = false,
        ) {
            val sortedIds = neighborsByMalId.keys.sorted()
            val totalEdges = sortedIds.sumOf { neighborsByMalId[it]?.size ?: 0 }

            destFile.parentFile?.mkdirs()
            val rawOut = FileOutputStream(destFile)
            val stream = if (gzip) GZIPOutputStream(rawOut) else rawOut
            DataOutputStream(stream).use { out ->
                // Header (24 bytes)
                out.writeBytes(MAGIC)
                out.writeShort(FORMAT_VERSION)
                out.writeShort(0) // flags
                out.writeInt(sortedIds.size)
                out.writeInt(totalEdges)
                out.writeLong(builtAtEpochSec)

                // Index table
                var edgeOffset = 0
                for (malId in sortedIds) {
                    val neighbors = neighborsByMalId[malId].orEmpty()
                    val count = neighbors.size.coerceAtMost(0xFFFF)
                    val franchiseHash = (franchiseHashByMalId[malId] ?: 0) and 0xFFFF
                    out.writeInt(malId)
                    out.writeInt(edgeOffset)
                    out.writeShort(count)
                    out.writeShort(franchiseHash)
                    edgeOffset += count
                }

                // Edge table
                for (malId in sortedIds) {
                    val neighbors = neighborsByMalId[malId].orEmpty().take(0xFFFF)
                    for (n in neighbors) {
                        val quantized = (n.score.coerceIn(0f, 1f) * 65535f).roundToInt().coerceIn(0, 65535)
                        out.writeInt(n.malId)
                        out.writeShort(quantized)
                    }
                }
            }
        }

        private fun readAndValidateHeader(raf: RandomAccessFile, fileSize: Long): CfIndexHeader {
            if (fileSize < HEADER_SIZE) {
                throw IOException("CF index file too small: $fileSize bytes")
            }
            val headerBytes = ByteArray(HEADER_SIZE)
            raf.seek(0L)
            raf.readFully(headerBytes)
            val bb = ByteBuffer.wrap(headerBytes).order(ByteOrder.BIG_ENDIAN)

            val magic = ByteArray(4)
            bb.get(magic)
            val magicStr = String(magic, Charsets.US_ASCII)
            if (magicStr != MAGIC) {
                throw IOException("Invalid CF index magic: $magicStr")
            }
            val version = bb.short.toInt() and 0xFFFF
            if (version != FORMAT_VERSION) {
                throw IOException("Unsupported CF index version: $version")
            }
            val flags = bb.short.toInt() and 0xFFFF
            val itemCount = bb.int
            val totalEdges = bb.int
            val builtAtEpochSec = bb.long

            if (itemCount < 0 || totalEdges < 0) {
                throw IOException("Corrupt CF index counts: items=$itemCount edges=$totalEdges")
            }
            val expectedSize = HEADER_SIZE.toLong() +
                itemCount.toLong() * INDEX_ENTRY_SIZE +
                totalEdges.toLong() * EDGE_ENTRY_SIZE
            if (fileSize != expectedSize) {
                throw IOException("CF index size mismatch: actual=$fileSize expected=$expectedSize")
            }
            return CfIndexHeader(
                version = version,
                flags = flags,
                itemCount = itemCount,
                totalEdges = totalEdges,
                builtAtEpochSec = builtAtEpochSec,
            )
        }
    }
}
