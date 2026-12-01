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
 * Manages call recording persistence so completed recordings are saved into the
 * device's public Recordings/MySoftphone folder (via zero-permission scoped MediaStore
 * on Android 10+) and remain playable from Settings -> Recordings Library.
 */
object CallRecordingStorage {

    private const val PUBLIC_SUBFOLDER = "PI Phone"
    private const val LEGACY_PUBLIC_SUBFOLDER = "MySoftphone"

    fun tempRecordingsDir(context: Context): File {
        return File(context.filesDir, "recordings").apply {
            if (!exists()) mkdirs()
        }
    }

    fun publicRelativePath(): String {
        val root = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Environment.DIRECTORY_RECORDINGS
        } else {
            "Recordings"
        }
        return "$root/$PUBLIC_SUBFOLDER"
    }

    /**
     * Copies a finalized local audio recording into the device's public Recordings/MySoftphone
     * folder so users can find it in their File Manager / Samsung My Files -> Recordings.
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
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, sourceFile.name)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, publicRelativePath())
                put(MediaStore.Audio.Media.IS_PENDING, 1)
                put(MediaStore.Audio.Media.DATE_ADDED, System.currentTimeMillis() / 1000L)
            }
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = runCatching { resolver.insert(collection, values) }.getOrNull()
            if (uri != null) {
                val copied = runCatching {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(sourceFile).use { input ->
                            input.copyTo(out)
                        }
                    } ?: error("Null output stream")
                }.isSuccess

                if (copied) {
                    val publishValues = ContentValues().apply {
                        put(MediaStore.Audio.Media.IS_PENDING, 0)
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

        // Legacy API < 29 fallback (or if MediaStore insert unavailable e.g. Robolectric)
        val fallbackDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
            ?.let { File(it, PUBLIC_SUBFOLDER) }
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

    suspend fun listRecordings(context: Context): List<RecordingItem> = withContext(Dispatchers.IO) {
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
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let { File(it, PUBLIC_SUBFOLDER) }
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
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let { File(it, PUBLIC_SUBFOLDER).canonicalPath }
        )
        val canonical = runCatching { target.canonicalPath }.getOrNull() ?: return@withContext
        if (allowedRoots.any { canonical.startsWith(it + File.separator) } && target.exists()) {
            target.delete()
        }
    }
}
