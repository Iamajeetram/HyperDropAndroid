package com.xtremeagapps.hyperdrop.engine

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import com.xtremeagapps.hyperdrop.model.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.plugins.autohead.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.plugins.partialcontent.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.*
import io.ktor.utils.io.jvm.javaio.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap

/**
 * Embedded high-speed Ktor CIO server:
 * - Serves Zero-Install Web UI for iOS, macOS, Windows browsers
 * - Supports HTTP Range (206 Partial Content) for parallel downloads & auto-resume
 * - Supports parallel chunked uploads directly to RandomAccessFile with auto-resume
 * - Supports continuous Tar-Batch streaming for small files
 */
class TurboHttpServer(
    private val appContext: Context,
    private val getSharedFiles: () -> List<SharedFileItem>,
    private val getLocalIp: () -> String,
    private val is5Ghz: () -> Boolean,
    private val onTransferUpdate: (TransferRecord) -> Unit
) {

    private data class ActiveUploadSession(
        val meta: UploadInitRequest,
        val tempFile: File,
        val completedChunks: MutableSet<Int> = ConcurrentHashMap.newKeySet(),
        @Volatile var bytesReceived: Long = 0L,
        val startedAtMs: Long = System.currentTimeMillis()
    )

    private var server: ApplicationEngine? = null
    private val uploadSessions = ConcurrentHashMap<String, ActiveUploadSession>()

    val isRunning: Boolean
        get() = server != null

    private fun downloadDir(): File {
        val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = File(publicDownloads, "HyperDrop")
        if (!dir.exists() && !dir.mkdirs()) {
            return File(appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "HyperDrop").apply { mkdirs() }
        }
        return dir
    }

    fun start(port: Int = HYPERDROP_PORT) {
        if (server != null) return

        server = embeddedServer(CIO, port = port, host = "0.0.0.0") {
            install(ContentNegotiation) {
                json(Json {
                    ignoreUnknownKeys = true
                    prettyPrint = false
                })
            }
            install(CORS) {
                anyHost()
                allowMethod(HttpMethod.Get)
                allowMethod(HttpMethod.Post)
                allowMethod(HttpMethod.Put)
                allowMethod(HttpMethod.Options)
                allowHeader(HttpHeaders.ContentType)
                allowHeader(HttpHeaders.Range)
            }
            install(PartialContent)
            install(AutoHeadResponse)

            routing {
                // 1. Zero-Install Cross-Platform Web UI (Windows / macOS / iOS / Android browsers)
                get("/") {
                    val html = appContext.assets.open("web_ui/index.html").bufferedReader().use { it.readText() }
                    call.respondText(html, ContentType.Text.Html)
                }

                // 2. Device Capabilities & Diagnostics
                get("/api/info") {
                    call.respond(
                        DeviceInfo(
                            id = Build.MODEL,
                            name = "${Build.MANUFACTURER} ${Build.MODEL}",
                            platform = "Android ${Build.VERSION.RELEASE}",
                            ip = getLocalIp(),
                            port = port,
                            is5Ghz = is5Ghz()
                        )
                    )
                }

                // 3. Shared Files Listing
                get("/api/files") {
                    val list = getSharedFiles().map {
                        PublicFileDto(
                            id = it.id,
                            name = it.name,
                            sizeBytes = it.sizeBytes,
                            mimeType = it.mimeType,
                            sha256 = it.sha256,
                            lastModifiedMs = it.lastModifiedMs
                        )
                    }
                    call.respond(list)
                }

                // 4. High-Speed Byte-Range Streaming Download (Auto-Resume + Parallel Ready)
                get("/api/download/{fileId}") {
                    val fileId = call.parameters["fileId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
                    val item = getSharedFiles().firstOrNull { it.id == fileId }
                        ?: return@get call.respond(HttpStatusCode.NotFound, "File not found")

                    val uri = Uri.parse(item.uriString)
                    val totalSize = item.sizeBytes
                    val rangeHeader = call.request.headers[HttpHeaders.Range]

                    call.response.header(HttpHeaders.AcceptRanges, "bytes")
                    call.response.header(
                        HttpHeaders.ContentDisposition,
                        ContentDisposition.Attachment.withParameter(
                            ContentDisposition.Parameters.FileName, item.name
                        ).toString()
                    )

                    if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                        val parts = rangeHeader.removePrefix("bytes=").split("-")
                        val start = parts.getOrNull(0)?.toLongOrNull() ?: 0L
                        val end = parts.getOrNull(1)?.toLongOrNull()?.coerceAtMost(totalSize - 1) ?: (totalSize - 1)
                        val length = (end - start + 1).coerceAtLeast(0L)

                        call.response.header(HttpHeaders.ContentRange, "bytes $start-$end/$totalSize")
                        call.response.header(HttpHeaders.ContentLength, length.toString())
                        call.respondOutputStream(
                            contentType = runCatching { ContentType.parse(item.mimeType) }.getOrDefault(ContentType.Application.OctetStream),
                            status = HttpStatusCode.PartialContent
                        ) {
                            appContext.contentResolver.openInputStream(uri)?.use { input ->
                                skipFully(input, start)
                                copyExact(input, this, length)
                            }
                        }
                    } else {
                        call.response.header(HttpHeaders.ContentLength, totalSize.toString())
                        call.respondOutputStream(contentType = runCatching { ContentType.parse(item.mimeType) }.getOrDefault(ContentType.Application.OctetStream)) {
                            appContext.contentResolver.openInputStream(uri)?.use { input ->
                                input.copyTo(this, bufferSize = 128 * 1024)
                            }
                        }
                    }
                }

                // 5. Continuous Single-Stream Tar-Batch Download (for small files)
                get("/api/download-batch") {
                    val files = getSharedFiles()
                    if (files.isEmpty()) {
                        return@get call.respond(HttpStatusCode.NotFound, "No shared files")
                    }
                    call.response.header(
                        HttpHeaders.ContentDisposition,
                        "attachment; filename=\"hyperdrop_batch.hdtar\""
                    )
                    call.respondOutputStream(ContentType.Application.OctetStream) {
                        TarStreamBundler.writeBatch(appContext, files, this)
                    }
                }

                // 6. Parallel Chunked Upload Init (with Auto-Resume check!)
                post("/api/upload/init") {
                    val req = call.receive<UploadInitRequest>()
                    val existing = uploadSessions[req.sessionId]
                    if (existing != null && existing.tempFile.exists()) {
                        call.respond(
                            UploadInitResponse(
                                sessionId = req.sessionId,
                                completedChunks = existing.completedChunks.sorted(),
                                resumed = true
                            )
                        )
                        return@post
                    }

                    val safeName = req.fileName.replace(Regex("[^a-zA-Z0-9._ -]"), "_")
                    val tempFile = File(downloadDir(), ".${req.sessionId}_$safeName.part")
                    withContext(Dispatchers.IO) {
                        RandomAccessFile(tempFile, "rw").use { raf ->
                            raf.setLength(req.fileSize)
                        }
                    }
                    val session = ActiveUploadSession(meta = req, tempFile = tempFile)
                    uploadSessions[req.sessionId] = session

                    onTransferUpdate(
                        TransferRecord(
                            id = req.sessionId,
                            title = req.fileName,
                            direction = TransferDirection.RECEIVE,
                            peerName = call.request.local.remoteHost,
                            totalBytes = req.fileSize,
                            transferredBytes = 0L,
                            status = TransferStatus.TRANSFERRING,
                            modeLabel = "Parallel Chunked"
                        )
                    )

                    call.respond(
                        UploadInitResponse(
                            sessionId = req.sessionId,
                            completedChunks = emptyList(),
                            resumed = false
                        )
                    )
                }

                // 7. Receive Parallel Chunk directly at exact RandomAccessFile offset
                put("/api/upload/{sessionId}/chunk/{chunkIndex}") {
                    val sessionId = call.parameters["sessionId"] ?: return@put call.respond(HttpStatusCode.BadRequest)
                    val chunkIndex = call.parameters["chunkIndex"]?.toIntOrNull()
                        ?: return@put call.respond(HttpStatusCode.BadRequest)
                    val session = uploadSessions[sessionId]
                        ?: return@put call.respond(HttpStatusCode.NotFound, "Unknown session")

                    val offset = chunkIndex.toLong() * session.meta.chunkSize.toLong()
                    val channel = call.receiveChannel()

                    val written = withContext(Dispatchers.IO) {
                        var totalChunkBytes = 0L
                        RandomAccessFile(session.tempFile, "rw").use { raf ->
                            raf.seek(offset)
                            val input = channel.toInputStream()
                            val buf = ByteArray(128 * 1024)
                            while (true) {
                                val r = input.read(buf)
                                if (r <= 0) break
                                raf.write(buf, 0, r)
                                totalChunkBytes += r
                            }
                        }
                        totalChunkBytes
                    }

                    session.completedChunks.add(chunkIndex)
                    session.bytesReceived = (session.bytesReceived + written).coerceAtMost(session.meta.fileSize)
                    val elapsedSec = ((System.currentTimeMillis() - session.startedAtMs) / 1000.0).coerceAtLeast(0.1)
                    val speed = (session.bytesReceived / elapsedSec).toLong()

                    onTransferUpdate(
                        TransferRecord(
                            id = sessionId,
                            title = session.meta.fileName,
                            direction = TransferDirection.RECEIVE,
                            peerName = call.request.local.remoteHost,
                            totalBytes = session.meta.fileSize,
                            transferredBytes = session.bytesReceived,
                            speedBytesPerSec = speed,
                            status = TransferStatus.TRANSFERRING,
                            modeLabel = "Parallel Chunked"
                        )
                    )

                    call.respond(ChunkAckResponse(sessionId, chunkIndex, written))
                }

                // 8. Finalize Upload, Verify SHA-256 & Restore Original Timestamp
                post("/api/upload/{sessionId}/complete") {
                    val sessionId = call.parameters["sessionId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
                    val session = uploadSessions.remove(sessionId)
                        ?: return@post call.respond(HttpStatusCode.NotFound, "Unknown session")

                    onTransferUpdate(
                        TransferRecord(
                            id = sessionId,
                            title = session.meta.fileName,
                            direction = TransferDirection.RECEIVE,
                            peerName = call.request.local.remoteHost,
                            totalBytes = session.meta.fileSize,
                            transferredBytes = session.meta.fileSize,
                            status = TransferStatus.VERIFYING,
                            modeLabel = "SHA-256 Verify"
                        )
                    )

                    val (finalFile, computedHash, verified) = withContext(Dispatchers.IO) {
                        val safeName = session.meta.fileName.replace(Regex("[^a-zA-Z0-9._ -]"), "_")
                        val dest = uniqueDestFile(downloadDir(), safeName)
                        session.tempFile.renameTo(dest)
                        if (session.meta.lastModifiedMs > 0) {
                            dest.setLastModified(session.meta.lastModifiedMs)
                        }
                        val hash = Sha256Helper.hashFile(dest)
                        val ok = session.meta.sha256.isBlank() || session.meta.sha256.equals(hash, ignoreCase = true)
                        Triple(dest, hash, ok)
                    }

                    onTransferUpdate(
                        TransferRecord(
                            id = sessionId,
                            title = finalFile.name,
                            direction = TransferDirection.RECEIVE,
                            peerName = call.request.local.remoteHost,
                            totalBytes = session.meta.fileSize,
                            transferredBytes = session.meta.fileSize,
                            status = if (verified) TransferStatus.COMPLETED else TransferStatus.FAILED,
                            modeLabel = "Parallel Chunked",
                            verifiedSha256 = verified,
                            savedLocation = finalFile.absolutePath,
                            errorMessage = if (verified) null else "SHA-256 mismatch!"
                        )
                    )

                    call.respond(UploadCompleteResponse(sessionId, finalFile.absolutePath, verified, computedHash))
                }

                // 9. Receive Continuous Tar-Batch of Multiple Small Files
                post("/api/upload/batch") {
                    val batchId = "batch_${System.currentTimeMillis()}"
                    val totalDeclared = call.request.headers["X-Total-Bytes"]?.toLongOrNull() ?: 0L
                    val startedAt = System.currentTimeMillis()
                    val peerHost = call.request.local.remoteHost

                    val saved = withContext(Dispatchers.IO) {
                        val input = call.receiveChannel().toInputStream()
                        TarStreamBundler.readBatch(input, downloadDir()) { count, bytes ->
                            val sec = ((System.currentTimeMillis() - startedAt) / 1000.0).coerceAtLeast(0.1)
                            onTransferUpdate(
                                TransferRecord(
                                    id = batchId,
                                    title = "Small-File Batch ($count files)",
                                    direction = TransferDirection.RECEIVE,
                                    peerName = peerHost,
                                    totalBytes = maxOf(totalDeclared, bytes),
                                    transferredBytes = bytes,
                                    speedBytesPerSec = (bytes / sec).toLong(),
                                    status = TransferStatus.TRANSFERRING,
                                    modeLabel = "Tar-Stream Batch"
                                )
                            )
                        }
                    }

                    val totalBytes = saved.sumOf { it.length() }
                    onTransferUpdate(
                        TransferRecord(
                            id = batchId,
                            title = "Batch (${saved.size} files)",
                            direction = TransferDirection.RECEIVE,
                            peerName = peerHost,
                            totalBytes = totalBytes,
                            transferredBytes = totalBytes,
                            status = TransferStatus.COMPLETED,
                            modeLabel = "Tar-Stream Batch",
                            verifiedSha256 = true,
                            savedLocation = downloadDir().absolutePath
                        )
                    )

                    call.respond(BatchUploadResponse(receivedCount = saved.size, savedDir = downloadDir().absolutePath))
                }
            }
        }.start(wait = false)
    }

    fun stop() {
        try {
            server?.stop(gracePeriodMillis = 300, timeoutMillis = 1000)
        } catch (_: Exception) {
        }
        server = null
    }

    private fun uniqueDestFile(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (f.exists()) {
            f = File(dir, "${stem}_$i$ext")
            i++
        }
        return f
    }

    private fun skipFully(input: java.io.InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped <= 0) {
                if (input.read() < 0) break
                remaining--
            } else {
                remaining -= skipped
            }
        }
    }

    private fun copyExact(input: java.io.InputStream, output: java.io.OutputStream, length: Long) {
        val buf = ByteArray(128 * 1024)
        var remaining = length
        while (remaining > 0) {
            val r = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (r <= 0) break
            output.write(buf, 0, r)
            remaining -= r
        }
    }
}
