package com.xtremeagapps.hyperdrop.engine

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

object Sha256Helper {

    private const val BUFFER_SIZE = 64 * 1024

    fun hashFile(file: File): String {
        return file.inputStream().use { hashStream(it) }
    }

    fun hashUri(context: Context, uri: Uri): String {
        val stream = context.contentResolver.openInputStream(uri) ?: return ""
        return stream.use { hashStream(it) }
    }

    private fun hashStream(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
