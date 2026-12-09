package com.andrex.expensetracker

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class ReleaseInfo(val tagName: String, val apkUrl: String)

object UpdateManager {
    private const val GITHUB_API_URL =
        "https://api.github.com/repos/drexkie/Expenses-Tracker/releases/latest"
    private const val MAX_APK_BYTES = 100L * 1024L * 1024L

    private val ALLOWED_HOSTS = setOf(
        "api.github.com",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )

    private val hostValidationInterceptor = Interceptor { chain ->
        val req = chain.request()
        if (!isTrustedHttpsUrl(req.url.toString())) {
            throw SecurityException("Blocked untrusted redirect or URL host: ${req.url.host}")
        }
        chain.proceed(req)
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addNetworkInterceptor(hostValidationInterceptor)
        .build()

    fun isTrustedHttpsUrl(rawUrl: String): Boolean {
        val parsed = rawUrl.toHttpUrlOrNull() ?: return false
        if (!parsed.isHttps) return false
        val host = parsed.host.lowercase()
        return host in ALLOWED_HOSTS
    }

    fun canInstallPackages(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        runCatching { context.startActivity(intent) }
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
                            val asset = assets.optJSONObject(i) ?: continue
                            val name = asset.optString("name", "")
                            val downloadUrl = asset.optString("browser_download_url", "")
                            if (name.endsWith(".apk", ignoreCase = true) && isTrustedHttpsUrl(downloadUrl)) {
                                return@withContext Result.success(
                                    ReleaseInfo(
                                        tagName = if (rawTag.startsWith("v")) rawTag else "v$cleanLatest",
                                        apkUrl = downloadUrl
                                    )
                                )
                            }
                        }
                    }
                    return@withContext Result.failure(Exception("Release $rawTag has no valid APK asset yet"))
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
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val tmpFile = File(updatesDir, "Moxie-Ledger-Update.apk.tmp")
        val apkFile = File(updatesDir, "Moxie-Ledger-Update.apk")
        try {
            if (!isTrustedHttpsUrl(apkUrl)) {
                return@withContext Result.failure(SecurityException("Untrusted update download URL"))
            }

            val request = Request.Builder()
                .url(apkUrl)
                .header("User-Agent", "Expense-Tracker-Android")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("Download failed: HTTP ${response.code}"))
                }
                val body = response.body ?: return@withContext Result.failure(Exception("Empty APK stream"))
                val totalBytes = body.contentLength()
                if (totalBytes > MAX_APK_BYTES) {
                    return@withContext Result.failure(SecurityException("APK exceeds maximum allowed size"))
                }

                if (tmpFile.exists()) tmpFile.delete()
                if (totalBytes <= 0L) withContext(Dispatchers.Main) { onProgress(-1f) }

                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var bytesRead: Int
                        var downloaded = 0L
                        var lastReportedPercent = -1
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            downloaded += bytesRead
                            if (downloaded > MAX_APK_BYTES) {
                                error("APK download exceeded maximum allowed size")
                            }
                            output.write(buffer, 0, bytesRead)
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

                if (!verifyApkMatchesInstalledSigner(context, tmpFile)) {
                    tmpFile.delete()
                    return@withContext Result.failure(
                        SecurityException("APK signature or package ID does not match Moxie Ledger.")
                    )
                }

                if (apkFile.exists()) apkFile.delete()
                if (!tmpFile.renameTo(apkFile)) {
                    tmpFile.copyTo(apkFile, overwrite = true)
                    tmpFile.delete()
                }

                val missingPerm = withContext(Dispatchers.Main) {
                    if (!canInstallPackages(context)) {
                        openInstallPermissionSettings(context)
                        true
                    } else {
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
                        val installIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "application/vnd.android.package-archive")
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                        }
                        context.startActivity(installIntent)
                        false
                    }
                }
                if (missingPerm) {
                    Result.failure(SecurityException("Allow 'Install unknown apps' for Moxie Ledger, then tap Download & Install again."))
                } else {
                    Result.success(Unit)
                }
            }
        } catch (e: Exception) {
            if (tmpFile.exists()) tmpFile.delete()
            Result.failure(e)
        }
    }

    private fun verifyApkMatchesInstalledSigner(context: Context, apkFile: File): Boolean = runCatching {
        val pm = context.packageManager
        val installedInfo = getPackageInfoCompat(pm, context.packageName) ?: return false
        val archiveInfo = getArchiveInfoCompat(pm, apkFile.absolutePath) ?: return false
        if (archiveInfo.packageName != context.packageName) return false

        val installedDigests = extractSignerDigests(installedInfo)
        val archiveDigests = extractSignerDigests(archiveInfo)
        installedDigests.isNotEmpty() && installedDigests.any { it in archiveDigests }
    }.getOrDefault(false)

    private fun getPackageInfoCompat(pm: PackageManager, pkgName: String): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkgName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkgName, PackageManager.GET_SIGNATURES)
        }

    private fun getArchiveInfoCompat(pm: PackageManager, apkPath: String): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkPath, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNATURES)
        }

    private fun extractSignerDigests(info: PackageInfo): Set<String> {
        val md = MessageDigest.getInstance("SHA-256")
        val rawSignatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        } ?: return emptySet()

        return rawSignatures.map { sig ->
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }
}
