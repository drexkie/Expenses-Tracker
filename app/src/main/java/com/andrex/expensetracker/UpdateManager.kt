package com.andrex.expensetracker

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class ReleaseInfo(val tagName: String, val apkUrl: String)

object UpdateManager {
    private const val GITHUB_API_URL =
        "https://api.github.com/repos/drexkie/Expenses-Tracker/releases/latest"

    private val client = OkHttpClient()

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
        try {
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
                val apkFile = File(context.cacheDir, "Expense-Tracker-Update.apk")

                body.byteStream().use { input ->
                    FileOutputStream(apkFile).use { output ->
                        val buffer = ByteArray(8 * 1024)
                        var bytesRead: Int
                        var downloaded = 0L
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            downloaded += bytesRead
                            if (totalBytes > 0) {
                                withContext(Dispatchers.Main) {
                                    onProgress(downloaded.toFloat() / totalBytes.toFloat())
                                }
                            }
                        }
                    }
                }

                withContext(Dispatchers.Main) {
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
            Result.failure(e)
        }
    }
}
