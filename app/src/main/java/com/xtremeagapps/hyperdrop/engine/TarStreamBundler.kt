package com.xtremeagapps.hyperdrop.engine

import android.content.Context
import android.net.Uri
import com.xtremeagapps.hyperdrop.model.BatchEntryHeader
import com.xtremeagapps.hyperdrop.model.SharedFileItem
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * Zero-compression TAR-style continuous stream bundler.
 * Solves Quick Share & AirDrop's small-file speed collapse by sending hundreds of small
 * photos/files over ONE persistent TCP/HTTP stream without per-file handshake overhead.
 *
 * Frame format (repeated until headerLen == 0):
 *   [4-byte Int: headerJsonByteLength]
 *   [headerJson UTF-8 bytes: BatchEntryHeader]
 *   [exact sizeBytes raw file payload]
 * Terminator:
 *   [4-byte Int: 0]
 */
object TarStreamBundler {

    private const val IO_BUFFER = 128 * 1024
    private val json = Json { ignoreUnknownKeys = true }

    fun writeBatch(
        context: Context,
        files: List<SharedFileItem>,
        output: OutputStream,
        onBytesSent: (Long) -> Unit = {}
    ) {
        val dos = DataOutputStream(output)
        val buffer = ByteArray(IO_BUFFER)

        for (item in files) {
            val header = BatchEntryHeader(
                name = item.name,
                sizeBytes = item.sizeBytes,
                lastModifiedMs = item.lastModifiedMs,
                sha256 = item.sha256
            )
            val headerBytes = json.encodeToString(header).toByteArray(Charsets.UTF_8)
            dos.writeInt(headerBytes.size)
            dos.write(headerBytes)

            val uri = Uri.parse(item.uriString)
            var writtenForFile = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                while (writtenForFile < item.sizeBytes) {
                    val maxRead = minOf(buffer.size.toLong(), item.sizeBytes - writtenForFile).toInt()
                    val read = input.read(buffer, 0, maxRead)
                    if (read <= 0) break
                    dos.write(buffer, 0, read)
                    writtenForFile += read
                    onBytesSent(read.toLong())
                }
            }
            // Pad remaining bytes if contentResolver reported slightly larger size
            if (writtenForFile < item.sizeBytes) {
                var remaining = item.sizeBytes - writtenForFile
                val zeros = ByteArray(minOf(IO_BUFFER.toLong(), remaining).toInt())
                while (remaining > 0) {
                    val step = minOf(zeros.size.toLong(), remaining).toInt()
                    dos.write(zeros, 0, step)
                    remaining -= step
                }
            }
        }
        dos.writeInt(0) // End-of-stream marker
        dos.flush()
    }

    fun readBatch(
        input: InputStream,
        destDir: File,
        onProgress: (filesDone: Int, bytesRead: Long) -> Unit = { _, _ -> }
    ): List<File> {
        destDir.mkdirs()
        val dis = DataInputStream(input)
        val buffer = ByteArray(IO_BUFFER)
        val savedFiles = mutableListOf<File>()
        var totalBytes = 0L

        while (true) {
            val headerLen = dis.readInt()
            if (headerLen <= 0) break
            val headerBytes = ByteArray(headerLen)
            dis.readFully(headerBytes)
            val header = json.decodeFromString<BatchEntryHeader>(String(headerBytes, Charsets.UTF_8))

            val safeName = header.name.replace(Regex("[^a-zA-Z0-9._\- ]"), "_")
            val outFile = uniqueFile(destDir, safeName)
            var remaining = header.sizeBytes

            outFile.outputStream().buffered(IO_BUFFER).use { fos ->
                while (remaining > 0) {
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = dis.read(buffer, 0, toRead)
                    if (read <= 0) break
                    fos.write(buffer, 0, read)
                    remaining -= read
                    totalBytes += read
                    onProgress(savedFiles.size, totalBytes)
                }
            }
            if (header.lastModifiedMs > 0) {
                outFile.setLastModified(header.lastModifiedMs)
            }
            savedFiles += outFile
            onProgress(savedFiles.size, totalBytes)
        }
        return savedFiles
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$counter$ext")
            counter++
        }
        return candidate
    }
}
