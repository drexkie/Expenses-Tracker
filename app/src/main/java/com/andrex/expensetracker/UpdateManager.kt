package com.andrex.expensetracker

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class ReleaseInfo(val tagName: String, val apkUrl: String)

object UpdateManager {
    private const val GITHUB_API_URL =
        "https://api.github.com/repos/drexkie/Expenses-Tracker/releases/latest"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun canInstallPackages(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    suspend fun checkForUpdate(currentVersion: String): Result<ReleaseInfo?> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(GITHUB_API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Expense-Tracker-Android")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("GitHub API HTTP ${response.code}"))
                }
                val bodyStr = response.body?.string()
                    ?: return@withContext Result.failure(Exception("Empty response"))
                val json = JSONObject(bodyStr)
                val rawTag = json.optString("tag_name", "")
                val cleanLatest = rawTag.removePrefix("v").trim()
                val cleanCurrent = currentVersion.removePrefix("v").trim()

                if (cleanLatest.isNotEmpty() && isNewerVersion(cleanLatest, cleanCurrent)) {
                    val assets = json.optJSONArray("assets")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.getJSONObject(i)
                            val name = asset.optString("name", "")
                            if (name.endsWith(".apk", ignoreCase = true)) {
                                return@withContext Result.success(
                                    ReleaseInfo(
                                        tagName = if (rawTag.startsWith("v")) rawTag else "v$cleanLatest",
                                        apkUrl = asset.getString("browser_download_url")
                                    )
                                )
                            }
                        }
                    }
                    return@withContext Result.failure(Exception("Release $rawTag has no APK asset yet"))
                }
                Result.success(null)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadAndInstallApk(
        context: Context,
        apkUrl: String,
        onProgress: (Float) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val tmpFile = File(context.cacheDir, "Expense-Tracker-Update.apk.tmp")
        val apkFile = File(context.cacheDir, "Expense-Tracker-Update.apk")
        try {
            if (!apkUrl.startsWith("https://")) {
                return@withContext Result.failure(Exception("Invalid download URL"))
            }

            val request = Request.Builder()
                .url(apkUrl)
                .header("User-Agent", "Expense-Tracker-Android")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("Download failed: HTTP ${response.code}"))
                }
                val body = response.body
                    ?: return@withContext Result.failure(Exception("Empty APK stream"))
                val totalBytes = body.contentLength()

                if (tmpFile.exists()) tmpFile.delete()
                if (totalBytes <= 0L) {
                    withContext(Dispatchers.Main) { onProgress(-1f) }
                }

                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var bytesRead: Int
                        var downloaded = 0L
                        var lastReportedPercent = -1
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            downloaded += bytesRead
                            if (totalBytes > 0L) {
                                val fraction = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                val percent = (fraction * 100f).toInt()
                                if (percent != lastReportedPercent) {
                                    lastReportedPercent = percent
                                    withContext(Dispatchers.Main) { onProgress(fraction) }
                                }
                            }
                        }
                    }
                }

                if (apkFile.exists()) apkFile.delete()
                if (!tmpFile.renameTo(apkFile)) {
                    tmpFile.copyTo(apkFile, overwrite = true)
                    tmpFile.delete()
                }

                withContext(Dispatchers.Main) {
                    if (!canInstallPackages(context)) {
                        openInstallPermissionSettings(context)
                        return@withContext
                    }
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        apkFile
                    )
                    val installIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                    }
                    context.startActivity(installIntent)
                }

                Result.success(Unit)
            }
        } catch (e: Exception) {
            if (tmpFile.exists()) tmpFile.delete()
            Result.failure(e)
        }
    }
}
