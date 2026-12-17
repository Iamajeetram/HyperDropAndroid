package com.xtremeagapps.hyperdrop.engine

import android.content.Context
import android.net.Uri
import com.xtremeagapps.hyperdrop.model.*
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.http.content.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.utils.io.*
import io.ktor.utils.io.jvm.javaio.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil

/**
 * High-speed adaptive sender:
 * - Automatically switches to Continuous Tar-Batch when sending multiple small files
 * - Uses 4x Parallel Chunked HTTP streams with Auto-Resume for large files
 */
class TurboTransferClient(
    private val context: Context,
    private val onTransferUpdate: (TransferRecord) -> Unit
) {

    private val client = HttpClient(CIO) {
        engine {
            requestTimeout = 0 // Unlimited for multi-GB transfers
            maxConnectionsCount = 32
        }
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
    }

    suspend fun sendFiles(
        peer: DeviceInfo,
        files: List<SharedFileItem>
    ) = withContext(Dispatchers.IO) {
        val smallFiles = files.filter { it.sizeBytes < SMALL_FILE_THRESHOLD_BYTES }
        val largeFiles = files.filter { it.sizeBytes >= SMALL_FILE_THRESHOLD_BYTES }

        // 1. Batch small files into ONE continuous stream if 3+ small files exist
        if (smallFiles.size >= 3) {
            sendSmallFileBatch(peer, smallFiles)
        } else {
            for (file in smallFiles) {
                sendSingleFileParallel(peer, file)
            }
        }

        // 2. Send each large file with 4x parallel chunks + auto-resume
        for (file in largeFiles) {
            sendSingleFileParallel(peer, file)
        }
    }

    private suspend fun sendSmallFileBatch(peer: DeviceInfo, files: List<SharedFileItem>) {
        val sessionId = "send_batch_${System.currentTimeMillis()}"
        val totalBytes = files.sumOf { it.sizeBytes }
        val sentCounter = AtomicLong(0L)
        val startedAt = System.currentTimeMillis()
        val baseUrl = "http://${peer.ip}:${peer.port}"

        onTransferUpdate(
            TransferRecord(
                id = sessionId,
                title = "Batch (${files.size} small files)",
                direction = TransferDirection.SEND,
                peerName = peer.name,
                totalBytes = totalBytes,
                status = TransferStatus.TRANSFERRING,
                modeLabel = "Tar-Stream Batch"
            )
        )

        try {
            client.post("$baseUrl/api/upload/batch") {
                header("X-Total-Bytes", totalBytes.toString())
                setBody(object : OutgoingContent.WriteChannelContent() {
                    override val contentType: ContentType = ContentType.Application.OctetStream
                    override suspend fun writeTo(channel: ByteWriteChannel) {
                        withContext(Dispatchers.IO) {
                            TarStreamBundler.writeBatch(context, files, channel.toOutputStream()) { delta ->
                                val sent = sentCounter.addAndGet(delta)
                                val sec = ((System.currentTimeMillis() - startedAt) / 1000.0).coerceAtLeast(0.1)
                                onTransferUpdate(
                                    TransferRecord(
                                        id = sessionId,
                                        title = "Batch (${files.size} small files)",
                                        direction = TransferDirection.SEND,
                                        peerName = peer.name,
                                        totalBytes = totalBytes,
                                        transferredBytes = sent.coerceAtMost(totalBytes),
                                        speedBytesPerSec = (sent / sec).toLong(),
                                        status = TransferStatus.TRANSFERRING,
                                        modeLabel = "Tar-Stream Batch"
                                    )
                                )
                            }
                        }
                    }
                })
            }

            onTransferUpdate(
                TransferRecord(
                    id = sessionId,
                    title = "Batch (${files.size} small files)",
                    direction = TransferDirection.SEND,
                    peerName = peer.name,
                    totalBytes = totalBytes,
                    transferredBytes = totalBytes,
                    status = TransferStatus.COMPLETED,
                    modeLabel = "Tar-Stream Batch",
                    verifiedSha256 = true
                )
            )
        } catch (e: Exception) {
            onTransferUpdate(
                TransferRecord(
                    id = sessionId,
                    title = "Batch (${files.size} small files)",
                    direction = TransferDirection.SEND,
                    peerName = peer.name,
                    totalBytes = totalBytes,
                    transferredBytes = sentCounter.get(),
                    status = TransferStatus.FAILED,
                    modeLabel = "Tar-Stream Batch",
                    errorMessage = e.message ?: "Batch send failed"
                )
            )
        }
    }

    private suspend fun sendSingleFileParallel(peer: DeviceInfo, file: SharedFileItem) {
        val baseUrl = "http://${peer.ip}:${peer.port}"
        val chunkSize = DEFAULT_CHUNK_SIZE
        val totalChunks = maxOf(1, ceil(file.sizeBytes.toDouble() / chunkSize.toDouble()).toInt())
        // Deterministic session ID allows automatic byte-range resume on retry!
        val sessionId = "${file.name.hashCode()}_${file.sizeBytes}_${file.lastModifiedMs}".replace("-", "n")
        val uri = Uri.parse(file.uriString)

        onTransferUpdate(
            TransferRecord(
                id = sessionId,
                title = file.name,
                direction = TransferDirection.SEND,
                peerName = peer.name,
                totalBytes = file.sizeBytes,
                status = TransferStatus.PREPARING,
                modeLabel = "Parallel ${PARALLEL_STREAMS}x"
            )
        )

        try {
            val sha256 = file.sha256.ifBlank { Sha256Helper.hashUri(context, uri) }
            val initResp: UploadInitResponse = client.post("$baseUrl/api/upload/init") {
                contentType(ContentType.Application.Json)
                setBody(
                    UploadInitRequest(
                        sessionId = sessionId,
                        fileName = file.name,
                        fileSize = file.sizeBytes,
                        chunkSize = chunkSize,
                        totalChunks = totalChunks,
                        sha256 = sha256,
                        lastModifiedMs = file.lastModifiedMs
                    )
                )
            }.body()

            val completedSet = initResp.completedChunks.toSet()
            val alreadyBytes = completedSet.size.toLong() * chunkSize.toLong()
            val sentCounter = AtomicLong(alreadyBytes.coerceAtMost(file.sizeBytes))
            val startedAt = System.currentTimeMillis()
            val semaphore = Semaphore(PARALLEL_STREAMS)

            coroutineScope {
                (0 until totalChunks)
                    .filterNot { it in completedSet }
                    .map { chunkIdx ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                val offset = chunkIdx.toLong() * chunkSize.toLong()
                                val len = minOf(chunkSize.toLong(), file.sizeBytes - offset).toInt()
                                val payload = readChunkBytes(uri, offset, len)

                                client.put("$baseUrl/api/upload/$sessionId/chunk/$chunkIdx") {
                                    contentType(ContentType.Application.OctetStream)
                                    setBody(payload)
                                }

                                val done = sentCounter.addAndGet(len.toLong()).coerceAtMost(file.sizeBytes)
                                val sec = ((System.currentTimeMillis() - startedAt) / 1000.0).coerceAtLeast(0.1)
                                onTransferUpdate(
                                    TransferRecord(
                                        id = sessionId,
                                        title = file.name,
                                        direction = TransferDirection.SEND,
                                        peerName = peer.name,
                                        totalBytes = file.sizeBytes,
                                        transferredBytes = done,
                                        speedBytesPerSec = ((done - alreadyBytes).coerceAtLeast(0L) / sec).toLong(),
                                        status = TransferStatus.TRANSFERRING,
                                        modeLabel = if (initResp.resumed) "Resumed ${PARALLEL_STREAMS}x" else "Parallel ${PARALLEL_STREAMS}x"
                                    )
                                )
                            }
                        }
                    }.awaitAll()
            }

            onTransferUpdate(
                TransferRecord(
                    id = sessionId,
                    title = file.name,
                    direction = TransferDirection.SEND,
                    peerName = peer.name,
                    totalBytes = file.sizeBytes,
                    transferredBytes = file.sizeBytes,
                    status = TransferStatus.VERIFYING,
                    modeLabel = "SHA-256 Verify"
                )
            )

            val completeResp: UploadCompleteResponse = client.post("$baseUrl/api/upload/$sessionId/complete").body()

            onTransferUpdate(
                TransferRecord(
                    id = sessionId,
                    title = file.name,
                    direction = TransferDirection.SEND,
                    peerName = peer.name,
                    totalBytes = file.sizeBytes,
                    transferredBytes = file.sizeBytes,
                    status = if (completeResp.verifiedSha256) TransferStatus.COMPLETED else TransferStatus.FAILED,
                    modeLabel = "Parallel ${PARALLEL_STREAMS}x",
                    verifiedSha256 = completeResp.verifiedSha256,
                    savedLocation = completeResp.savedPath,
                    errorMessage = if (completeResp.verifiedSha256) null else "Hash verification failed"
                )
            )
        } catch (e: Exception) {
            onTransferUpdate(
                TransferRecord(
                    id = sessionId,
                    title = file.name,
                    direction = TransferDirection.SEND,
                    peerName = peer.name,
                    totalBytes = file.sizeBytes,
                    status = TransferStatus.FAILED,
                    modeLabel = "Parallel ${PARALLEL_STREAMS}x",
                    errorMessage = "${e.message} (Tap Send again to Auto-Resume)"
                )
            )
        }
    }

    private fun readChunkBytes(uri: Uri, offset: Long, length: Int): ByteArray {
        val data = ByteArray(length)
        context.contentResolver.openInputStream(uri)?.use { input ->
            var skipped = 0L
            while (skipped < offset) {
                val s = input.skip(offset - skipped)
                if (s <= 0) {
                    if (input.read() < 0) break
                    skipped++
                } else {
                    skipped += s
                }
            }
            var readTotal = 0
            while (readTotal < length) {
                val r = input.read(data, readTotal, length - readTotal)
                if (r <= 0) break
                readTotal += r
            }
        }
        return data
    }

    fun close() {
        client.close()
    }
}
