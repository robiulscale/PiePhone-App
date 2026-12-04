package com.example.audio

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.core.model.RecordingItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

/**
 * Manages call recording persistence so completed recordings are automatically saved
 * into the device's public Audio Recordings folder (via zero-permission scoped MediaStore
 * on Android 10+) and remain playable from Settings -> Recordings Library.
 */
object CallRecordingStorage {

    private const val PUBLIC_SUBFOLDER = "Pi Phone"
    private const val AUDIO_RECORDINGS_SUBFOLDER = "Audio Recordings"
    private const val LEGACY_PUBLIC_SUBFOLDER = "MySoftphone"

    fun tempRecordingsDir(context: Context): File {
        return File(context.filesDir, "recordings").apply {
            if (!exists()) mkdirs()
        }
    }

    /**
     * Primary user-visible relative path for the current Android API level.
     * - Android 12+ (API 31+): Recordings/Pi Phone
     * - Android 10-11 (API 29-30): Music/Audio Recordings/Pi Phone (MediaStore Audio allows Music, not Recordings)
     */
    fun publicRelativePath(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            "${Environment.DIRECTORY_RECORDINGS}/$PUBLIC_SUBFOLDER"
        } else {
            "${Environment.DIRECTORY_MUSIC}/$AUDIO_RECORDINGS_SUBFOLDER/$PUBLIC_SUBFOLDER"
        }
    }

    fun publicFolderDisplayLabel(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            "Recordings/$PUBLIC_SUBFOLDER"
        } else {
            "Music/$AUDIO_RECORDINGS_SUBFOLDER/$PUBLIC_SUBFOLDER"
        }
    }

    private fun mediaStoreCandidatePaths(): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                "${Environment.DIRECTORY_RECORDINGS}/$PUBLIC_SUBFOLDER",
                "${Environment.DIRECTORY_MUSIC}/$AUDIO_RECORDINGS_SUBFOLDER/$PUBLIC_SUBFOLDER"
            )
        } else {
            listOf(
                "${Environment.DIRECTORY_MUSIC}/$AUDIO_RECORDINGS_SUBFOLDER/$PUBLIC_SUBFOLDER",
                "${Environment.DIRECTORY_MUSIC}/$PUBLIC_SUBFOLDER"
            )
        }
    }

    /**
     * Copies a finalized local audio recording into the device's public Audio Recordings
     * folder so users can find it in Phone Storage / My Files -> Audio / Recordings.
     * Returns the resulting MediaStore content URI string (or local fallback path).
     */
    suspend fun exportToPublicRecordings(
        context: Context,
        sourceFile: File,
        mimeType: String = "audio/wav"
    ): String? = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || sourceFile.length() <= 44L) return@withContext null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver

            // Avoid creating duplicate MediaStore entries if already exported earlier
            val existingUri = runCatching {
                findExistingMediaStoreUri(resolver, sourceFile.name, sourceFile.length())
            }.getOrNull()
            if (existingUri != null) {
                runCatching { sourceFile.delete() }
                return@withContext existingUri.toString()
            }

            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val nowSec = System.currentTimeMillis() / 1000L
            val cleanTitle = sourceFile.nameWithoutExtension
                .replace('_', ' ')
                .trim()
                .ifBlank { sourceFile.nameWithoutExtension }

            for (relativePath in mediaStoreCandidatePaths()) {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, sourceFile.name)
                    put(MediaStore.Audio.Media.TITLE, cleanTitle)
                    put(MediaStore.Audio.Media.ARTIST, PUBLIC_SUBFOLDER)
                    put(MediaStore.Audio.Media.ALBUM, "Call Recordings")
                    put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
                    put(MediaStore.Audio.Media.DATE_ADDED, nowSec)
                    put(MediaStore.Audio.Media.DATE_MODIFIED, nowSec)
                    put(MediaStore.Audio.Media.IS_MUSIC, 0)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        put(MediaStore.Audio.Media.IS_RECORDING, 1)
                    }
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }

                val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: continue
                var copiedBytes = 0L
                val copied = runCatching {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(sourceFile).use { input ->
                            copiedBytes = input.copyTo(out)
                        }
                    } ?: error("Null output stream")
                }.isSuccess && copiedBytes > 44L

                if (copied) {
                    val publishValues = ContentValues().apply {
                        put(MediaStore.Audio.Media.IS_PENDING, 0)
                        put(MediaStore.Audio.Media.DATE_MODIFIED, System.currentTimeMillis() / 1000L)
                    }
                    runCatching { resolver.update(uri, publishValues, null, null) }
                    // Remove private staging copy once safely stored in public MediaStore
                    runCatching { sourceFile.delete() }
                    return@withContext uri.toString()
                } else {
                    runCatching { resolver.delete(uri, null, null) }
                }
            }
        }

        // Legacy API < 29 fallback (or if MediaStore insert is unavailable e.g. Robolectric)
        @Suppress("DEPRECATION")
        val legacyPublicDir = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                ?.let { File(it, "$AUDIO_RECORDINGS_SUBFOLDER/$PUBLIC_SUBFOLDER") }
                ?.takeIf { dir -> runCatching { dir.mkdirs() || dir.exists() }.getOrDefault(false) && dir.canWrite() }
        } else {
            null
        }
        val fallbackDir = legacyPublicDir
            ?: context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let { File(it, PUBLIC_SUBFOLDER) }
            ?: tempRecordingsDir(context)
        if (!fallbackDir.exists()) fallbackDir.mkdirs()
        val destFile = if (sourceFile.parentFile?.canonicalPath == fallbackDir.canonicalPath) {
            sourceFile
        } else {
            File(fallbackDir, sourceFile.name).also { dest ->
                runCatching {
                    sourceFile.copyTo(dest, overwrite = true)
                    sourceFile.delete()
                }
            }
        }
        runCatching {
            MediaScannerConnection.scanFile(
                context,
                arrayOf(destFile.absolutePath),
                arrayOf(mimeType),
                null
            )
        }
        destFile.absolutePath
    }

    /**
     * Moves any completed recordings sitting in app-private staging folders into the
     * phone's public Audio Recordings folder automatically.
     */
    suspend fun migrateLocalRecordingsToPublicStorage(
        context: Context,
        activeRecordingPaths: Set<String> = emptySet()
    ) = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext

        val activeCanonicalPaths = activeRecordingPaths
            .mapNotNull { path -> runCatching { File(path).canonicalPath }.getOrNull() }
            .toSet()

        val stagingDirs = listOfNotNull(
            tempRecordingsDir(context),
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let { File(it, PUBLIC_SUBFOLDER) },
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let { File(it, LEGACY_PUBLIC_SUBFOLDER) }
        )

        for (dir in stagingDirs) {
            dir.listFiles()
                ?.filter { f ->
                    f.isFile &&
                        (f.extension.equals("wav", ignoreCase = true) ||
                            f.extension.equals("m4a", ignoreCase = true)) &&
                        f.length() > 44L
                }
                ?.forEach { file ->
                    val canonical = runCatching { file.canonicalPath }.getOrNull()
                    if (canonical != null && canonical !in activeCanonicalPaths) {
                        val mime = if (file.extension.equals("m4a", ignoreCase = true)) {
                            "audio/mp4"
                        } else {
                            "audio/wav"
                        }
                        exportToPublicRecordings(context, file, mime)
                    }
                }
        }
    }

    suspend fun listRecordings(
        context: Context,
        activeRecordingPaths: Set<String> = emptySet()
    ): List<RecordingItem> = withContext(Dispatchers.IO) {
        // Automatically migrate any unexported staging files to public Phone Storage
        runCatching {
            migrateLocalRecordingsToPublicStorage(context, activeRecordingPaths)
        }

        val items = linkedMapOf<String, RecordingItem>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                queryMediaStoreRecordings(context.contentResolver).forEach { item ->
                    items[item.fileName] = item
                }
            }
        }

        val scanDirs = listOfNotNull(
            tempRecordingsDir(context),
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let { File(it, PUBLIC_SUBFOLDER) },
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let { File(it, LEGACY_PUBLIC_SUBFOLDER) }
        )
        for (dir in scanDirs) {
            dir.listFiles()
                ?.filter {
                    it.isFile &&
                        (it.extension.equals("wav", ignoreCase = true) ||
                            it.extension.equals("m4a", ignoreCase = true)) &&
                        it.length() > 44L
                }
                ?.forEach { f ->
                    if (!items.containsKey(f.name)) {
                        items[f.name] = RecordingItem(
                            fileName = f.name,
                            filePath = f.absolutePath,
                            sizeBytes = f.length(),
                            createdAtMs = f.lastModified()
                        )
                    }
                }
        }

        items.values.sortedByDescending { it.createdAtMs }
    }

    private fun findExistingMediaStoreUri(
        resolver: ContentResolver,
        displayName: String,
        expectedSize: Long
    ): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.RELATIVE_PATH
        )
        val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND (" +
            "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?)"
        val args = arrayOf(displayName, "%$PUBLIC_SUBFOLDER%", "%$LEGACY_PUBLIC_SUBFOLDER%")

        resolver.query(collection, projection, selection, args, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            while (cursor.moveToNext()) {
                val size = cursor.getLong(sizeIdx)
                if (size >= expectedSize.coerceAtLeast(45L)) {
                    return ContentUris.withAppendedId(collection, cursor.getLong(idIdx))
                }
            }
        }
        return null
    }

    private fun queryMediaStoreRecordings(resolver: ContentResolver): List<RecordingItem> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val result = mutableListOf<RecordingItem>()
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.RELATIVE_PATH
        )
        val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("%$PUBLIC_SUBFOLDER%", "%$LEGACY_PUBLIC_SUBFOLDER%")
        val sortOrder = "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"

        resolver.query(collection, projection, selection, args, sortOrder)?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val dateIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                val name = cursor.getString(nameIdx).orEmpty()
                val size = cursor.getLong(sizeIdx)
                val modifiedSec = cursor.getLong(dateIdx)
                if (name.isBlank() || size <= 44L) continue
                val contentUri = ContentUris.withAppendedId(collection, id)
                result.add(
                    RecordingItem(
                        fileName = name,
                        filePath = contentUri.toString(),
                        sizeBytes = size,
                        createdAtMs = modifiedSec * 1000L
                    )
                )
            }
        }
        return result
    }

    suspend fun deleteRecording(context: Context, filePathOrUri: String) = withContext(Dispatchers.IO) {
        if (filePathOrUri.startsWith("content://")) {
            runCatching {
                context.contentResolver.delete(Uri.parse(filePathOrUri), null, null)
            }
            return@withContext
        }
        val target = File(filePathOrUri)
        val allowedRoots = listOfNotNull(
            tempRecordingsDir(context).canonicalPath,
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let { File(it, PUBLIC_SUBFOLDER).canonicalPath },
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let { File(it, LEGACY_PUBLIC_SUBFOLDER).canonicalPath }
        )
        val canonical = runCatching { target.canonicalPath }.getOrNull() ?: return@withContext
        if (allowedRoots.any { canonical.startsWith(it + File.separator) } && target.exists()) {
            target.delete()
        }
    }
}
