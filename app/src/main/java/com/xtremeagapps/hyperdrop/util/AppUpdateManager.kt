package com.xtremeagapps.hyperdrop.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.xtremeagapps.hyperdrop.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseUpdateInfo(
    val latestVersion: String,
    val currentVersion: String,
    val isUpdateAvailable: Boolean,
    val releaseNotes: String,
    val apkDownloadUrl: String?,
    val releasePageUrl: String
)

sealed class UpdateUiState {
    data object Hidden : UpdateUiState()
    data object Checking : UpdateUiState()
    data class Result(val info: ReleaseUpdateInfo) : UpdateUiState()
    data class Downloading(val version: String, val progress: Float) : UpdateUiState()
    data class Error(val message: String, val fallbackUrl: String) : UpdateUiState()
}

object AppUpdateManager {

    const val GITHUB_OWNER = "Iamajeetram"
    const val GITHUB_REPO = "HyperDropAndroid"
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
    const val RELEASES_WEB_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases"
    const val ACTIONS_WEB_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/actions"

    suspend fun checkLatestRelease(): Result<ReleaseUpdateInfo> = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "HyperDrop-Android")
            }
            val code = conn.responseCode
            if (code == 404) {
                return@withContext Result.failure(
                    IllegalStateException("GitHub par abhi koi Release publish nahi hui hai. GitHub Releases ya Actions se latest APK download karein.")
                )
            }
            if (code !in 200..299) {
                return@withContext Result.failure(IllegalStateException("Update check failed (HTTP $code)"))
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name", BuildConfig.VERSION_NAME)
            val notes = json.optString("body", "").ifBlank { "Bug fixes & speed improvements." }
            val htmlUrl = json.optString("html_url", RELEASES_WEB_URL)

            var apkUrl: String? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", null)
                        break
                    }
                }
            }

            val current = BuildConfig.VERSION_NAME
            val hasUpdate = isNewerVersion(latest = tag, current = current)

            Result.success(
                ReleaseUpdateInfo(
                    latestVersion = tag,
                    currentVersion = current,
                    isUpdateAvailable = hasUpdate,
                    releaseNotes = notes,
                    apkDownloadUrl = apkUrl,
                    releasePageUrl = htmlUrl
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadAndInstallApk(
        context: Context,
        apkUrl: String,
        onProgress: (Float) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(updateDir, "hyperdrop_latest.apk")

            val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "HyperDrop-Android")
            }
            val total = conn.contentLengthLong
            var downloaded = 0L

            conn.inputStream.use { input ->
                outFile.outputStream().buffered(64 * 1024).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        if (total > 0L) {
                            onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }

            withContext(Dispatchers.Main) {
                launchApkInstaller(context, outFile)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(settingsIntent)
            return
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(installIntent)
    }

    fun openUrl(context: Context, url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun isNewerVersion(latest: String, current: String): Boolean {
        val lParts = latest.trimStart('v', 'V').split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val cParts = current.trimStart('v', 'V').split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(lParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val lv = lParts.getOrElse(i) { 0 }
            val cv = cParts.getOrElse(i) { 0 }
            if (lv > cv) return true
            if (lv < cv) return false
        }
        return false
    }
}
