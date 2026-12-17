package com.xtremeagapps.hyperdrop.model

import kotlinx.serialization.Serializable

const val HYPERDROP_PORT = 53317
const val HYPERDROP_NSD_TYPE = "_hyperdrop._tcp."
const val DEFAULT_CHUNK_SIZE = 4 * 1024 * 1024 // 4 MB chunks for parallel HTTP streams
const val PARALLEL_STREAMS = 4
const val SMALL_FILE_THRESHOLD_BYTES = 4L * 1024L * 1024L // < 4 MB eligible for Tar-Batch

@Serializable
data class DeviceInfo(
    val id: String,
    val name: String,
    val platform: String = "Android",
    val ip: String,
    val port: Int = HYPERDROP_PORT,
    val protocolVersion: Int = 1,
    val is5Ghz: Boolean = false,
    val supportsParallelChunks: Boolean = true,
    val supportsTarBatch: Boolean = true
)

@Serializable
data class SharedFileItem(
    val id: String,
    val uriString: String = "",
    val name: String,
    val sizeBytes: Long,
    val mimeType: String = "application/octet-stream",
    val sha256: String = "",
    val lastModifiedMs: Long = System.currentTimeMillis()
)

@Serializable
data class PublicFileDto(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val sha256: String,
    val lastModifiedMs: Long
)

@Serializable
data class UploadInitRequest(
    val sessionId: String,
    val fileName: String,
    val fileSize: Long,
    val chunkSize: Int = DEFAULT_CHUNK_SIZE,
    val totalChunks: Int,
    val sha256: String = "",
    val lastModifiedMs: Long = System.currentTimeMillis()
)

@Serializable
data class UploadInitResponse(
    val sessionId: String,
    val completedChunks: List<Int>,
    val resumed: Boolean
)

@Serializable
data class ChunkAckResponse(
    val sessionId: String,
    val chunkIndex: Int,
    val receivedBytes: Long
)

@Serializable
data class UploadCompleteResponse(
    val sessionId: String,
    val savedPath: String,
    val verifiedSha256: Boolean,
    val computedSha256: String
)

@Serializable
data class BatchUploadResponse(
    val receivedCount: Int,
    val savedDir: String
)

@Serializable
data class BatchEntryHeader(
    val name: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val sha256: String = ""
)

enum class TransferDirection { SEND, RECEIVE }

enum class TransferStatus {
    PREPARING,
    TRANSFERRING,
    PAUSED,
    VERIFYING,
    COMPLETED,
    FAILED
}

data class TransferRecord(
    val id: String,
    val title: String,
    val direction: TransferDirection,
    val peerName: String,
    val totalBytes: Long,
    val transferredBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val status: TransferStatus = TransferStatus.PREPARING,
    val modeLabel: String = "Parallel 4x",
    val verifiedSha256: Boolean = false,
    val savedLocation: String = "",
    val errorMessage: String? = null
) {
    val progress: Float
        get() = if (totalBytes > 0L) (transferredBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class NetworkDiagnostics(
    val localIp: String = "0.0.0.0",
    val wifiFrequencyMhz: Int = 0,
    val is5Ghz: Boolean = false,
    val isVpnActive: Boolean = false,
    val isHotspotActive: Boolean = false,
    val hotspotSsid: String = "",
    val hotspotPassword: String = "",
    val warnings: List<String> = emptyList()
) {
    val serverUrl: String
        get() = "http://$localIp:$HYPERDROP_PORT"

    val wifiBandLabel: String
        get() = when {
            isHotspotActive -> "Offline Hotspot"
            wifiFrequencyMhz >= 5000 -> "5 GHz (${wifiFrequencyMhz} MHz)"
            wifiFrequencyMhz in 2400..2500 -> "2.4 GHz (${wifiFrequencyMhz} MHz)"
            localIp != "0.0.0.0" -> "Local LAN"
            else -> "No Wi-Fi"
        }
}
