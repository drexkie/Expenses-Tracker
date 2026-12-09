package com.andrex.expensetracker

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val KEY_BACKUP_JSON_COUNTER = "backup_json_counter"
internal const val KEY_EXPORT_CSV_COUNTER = "export_csv_counter"
private const val KEY_SAVED_BACKUP_URIS = "saved_backup_uris"
private const val MAX_TRACKED_BACKUPS = 30
private const val MAX_AUTO_SNAPSHOTS = 5
private const val SNAPSHOT_DIR_NAME = "auto_snapshots"
internal const val BACKUP_FOLDER_LABEL = "Downloads/MoxieLedger"
private val BACKUP_RELATIVE_PATH = "${Environment.DIRECTORY_DOWNLOADS}/MoxieLedger"
private val SNAPSHOT_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS", Locale.US)
private val SNAPSHOT_LABEL_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM dd, hh:mm a", Locale.getDefault())

internal data class SavedBackupEntry(val uri: Uri, val displayName: String, val sizeBytes: Long)
internal data class AutoSnapshotEntry(val fileName: String, val label: String, val sizeBytes: Long)

internal object BackupRepository {

    suspend fun writeToUri(context: Context, uri: Uri, content: String): String = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(content) }
            ?: error("Unable to open destination file.")
        queryDisplayName(context, uri) ?: "backup"
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    suspend fun saveToBackupsFolder(context: Context, fileName: String, mimeType: String, content: String): String =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, BACKUP_RELATIVE_PATH)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Unable to create file in $BACKUP_FOLDER_LABEL.")
            try {
                resolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(content) }
                    ?: error("Unable to write file.")
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
            queryDisplayName(context, uri) ?: fileName
        }

    suspend fun readAndParseBackup(context: Context, uri: Uri): Result<BackupPayload> = withContext(Dispatchers.IO) {
        runCatching {
            val (fileName, size) = queryDisplayAndSize(context, uri)
            if (!fileName.isNullOrBlank() && !fileName.lowercase(Locale.US).endsWith(".json")) {
                error("Not a Moxie Ledger backup. Select a .json backup file.")
            }
            if (size > MAX_BACKUP_BYTES) error("Backup file exceeds the 10 MB safety limit.")
            val raw = readBoundedUtf8(context, uri, MAX_BACKUP_BYTES)
            val payload = parseBackupJson(raw).getOrThrow()
            if (!fileName.isNullOrBlank() && isMoxieBackupFileName(fileName)) rememberBackupUri(context, uri)
            payload
        }
    }

    suspend fun readAndParseCsv(context: Context, uri: Uri): Result<CsvImportPayload> = withContext(Dispatchers.IO) {
        runCatching {
            val (fileName, size) = queryDisplayAndSize(context, uri)
            if (!fileName.isNullOrBlank() && !fileName.lowercase(Locale.US).endsWith(".csv")) {
                error("Please select a .csv file.")
            }
            if (size > MAX_BACKUP_BYTES) error("CSV file exceeds the 10 MB safety limit.")
            val raw = readBoundedUtf8(context, uri, MAX_BACKUP_BYTES)
            parseExpensesCsv(fileName ?: "import.csv", raw).getOrThrow()
        }
    }

    fun saveAutoSnapshot(context: Context, reason: String, jsonContent: String) {
        runCatching {
            val dir = File(context.filesDir, SNAPSHOT_DIR_NAME).apply { mkdirs() }
            val stamp = LocalDateTime.now().format(SNAPSHOT_FMT)
            File(dir, "snapshot-$reason-$stamp.json").writeText(jsonContent)
            val files = dir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
            files.drop(MAX_AUTO_SNAPSHOTS).forEach { it.delete() }
        }
    }

    suspend fun loadAutoSnapshots(context: Context): List<AutoSnapshotEntry> = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, SNAPSHOT_DIR_NAME)
        if (!dir.exists()) return@withContext emptyList()
        dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?.map { AutoSnapshotEntry(it.name, formatSnapshotLabel(it.name, it.lastModified()), it.length()) }
            .orEmpty()
    }

    suspend fun readAutoSnapshot(context: Context, fileName: String): Result<BackupPayload> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.filesDir, SNAPSHOT_DIR_NAME).canonicalFile
            val target = File(dir, fileName).canonicalFile
            require(target.parentFile == dir && target.exists()) { "Snapshot not found." }
            parseBackupJson(target.readText()).getOrThrow()
        }
    }

    private fun readBoundedUtf8(context: Context, uri: Uri, maxBytes: Long): String {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                total += read
                if (total > maxBytes) error("Selected file exceeds the 10 MB safety limit.")
                out.write(buf, 0, read)
            }
            return out.toString(Charsets.UTF_8.name())
        } ?: error("Unable to read selected file.")
    }

    suspend fun loadAllBackups(context: Context): List<SavedBackupEntry> = withContext(Dispatchers.IO) {
        val combined = mutableListOf<SavedBackupEntry>()
        val seenNames = mutableSetOf<String>()
        val seenUris = mutableSetOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryMediaStoreBackups(context).forEach { entry ->
                if (seenUris.add(entry.uri.toString()) && seenNames.add(entry.displayName.lowercase(Locale.US))) {
                    combined.add(entry)
                }
            }
        }
        loadTrackedUriBackups(context).forEach { entry ->
            if (seenUris.add(entry.uri.toString()) && seenNames.add(entry.displayName.lowercase(Locale.US))) {
                combined.add(entry)
            }
        }
        combined
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun queryMediaStoreBackups(context: Context): List<SavedBackupEntry> = runCatching {
        val results = mutableListOf<SavedBackupEntry>()
        val projection = arrayOf(MediaStore.Downloads._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE)
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
            arrayOf("$BACKUP_RELATIVE_PATH%"),
            "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
            val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIdx).orEmpty()
                if (!isMoxieBackupFileName(name)) continue
                val id = cursor.getLong(idIdx)
                val size = if (!cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                results.add(SavedBackupEntry(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id), name, size))
            }
        }
        results
    }.getOrDefault(emptyList())

    fun nextExportNumber(context: Context, key: String): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(key, 0) + 1

    fun incrementExportCounter(context: Context, key: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(key, prefs.getInt(key, 0) + 1).apply()
    }

    fun formatExportNumber(num: Int): String = String.format(Locale.US, "%02d", num)

    fun rememberBackupUri(context: Context, uri: Uri) {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_SAVED_BACKUP_URIS, "").orEmpty().lineSequence().filter { it.isNotBlank() }.toList()
        val updated = (listOf(uri.toString()) + existing).distinct().take(MAX_TRACKED_BACKUPS).joinToString("\n")
        prefs.edit().putString(KEY_SAVED_BACKUP_URIS, updated).apply()
    }

    private fun loadTrackedUriBackups(context: Context): List<SavedBackupEntry> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawUris = prefs.getString(KEY_SAVED_BACKUP_URIS, "").orEmpty().lineSequence().filter { it.isNotBlank() }.toList()
        val valid = rawUris.mapNotNull { queryBackupEntry(context, Uri.parse(it)) }
        if (valid.size != rawUris.size) {
            prefs.edit().putString(KEY_SAVED_BACKUP_URIS, valid.joinToString("\n") { it.uri.toString() }).apply()
        }
        return valid
    }

    private fun queryBackupEntry(context: Context, uri: Uri): SavedBackupEntry? = runCatching {
        val (name, size) = queryDisplayAndSize(context, uri)
        if (!name.isNullOrBlank() && isMoxieBackupFileName(name)) SavedBackupEntry(uri, name, size) else null
    }.getOrNull()

    private fun queryDisplayName(context: Context, uri: Uri): String? = queryDisplayAndSize(context, uri).first

    private fun queryDisplayAndSize(context: Context, uri: Uri): Pair<String?, Long> = runCatching {
        context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null to -1L
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
            val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
            val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
            name to size
        } ?: (null to -1L)
    }.getOrDefault(null to -1L)

    private fun formatSnapshotLabel(fileName: String, modifiedMillis: Long): String {
        val kind = when {
            fileName.contains("pre-restore") -> "Before Restore"
            fileName.contains("pre-reset") -> "Before Reset"
            else -> "Auto-Snapshot"
        }
        val stamp = java.time.Instant.ofEpochMilli(modifiedMillis)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDateTime()
            .format(SNAPSHOT_LABEL_FMT)
        return "$kind • $stamp"
    }

    private fun isMoxieBackupFileName(name: String): Boolean {
        val lower = name.trim().lowercase(Locale.US)
        if (!lower.endsWith(".json")) return false
        return lower.contains("moxie-ledger") || lower.contains("moxie_ledger") ||
            lower.contains("moxie ledger") || lower.contains("expense-tracker")
    }
}
