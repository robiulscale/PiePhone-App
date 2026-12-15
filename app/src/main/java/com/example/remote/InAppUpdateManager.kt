package com.example.remote

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

sealed interface InAppUpdateState {
    data object Idle : InAppUpdateState
    data class Resolving(val versionName: String) : InAppUpdateState
    data class Downloading(
        val versionName: String,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val progressPercent: Int?
    ) : InAppUpdateState
    data class ReadyToInstall(
        val versionName: String,
        val apkFile: File,
        val needsInstallPermission: Boolean = false
    ) : InAppUpdateState
    data class Error(
        val versionName: String,
        val message: String
    ) : InAppUpdateState
}

class InAppUpdateManager(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val httpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow<InAppUpdateState>(InAppUpdateState.Idle)
    val state: StateFlow<InAppUpdateState> = _state.asStateFlow()

    private var downloadJob: Job? = null
    private var activeDownloadUrl: String? = null
    private var pendingInstallAfterPermission: Boolean = false

    fun startUpdate(rawUrl: String, versionName: String) {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            _state.value = InAppUpdateState.Error(
                versionName = versionName,
                message = "Invalid update link configured."
            )
            return
        }

        val current = _state.value
        if (current is InAppUpdateState.Resolving || current is InAppUpdateState.Downloading) {
            if (activeDownloadUrl == trimmed) return
        }
        if (current is InAppUpdateState.ReadyToInstall &&
            current.versionName == versionName &&
            current.apkFile.exists() &&
            current.apkFile.length() > 100_000L
        ) {
            launchInstaller(current.apkFile, versionName)
            return
        }

        downloadJob?.cancel()
        activeDownloadUrl = trimmed
        pendingInstallAfterPermission = false

        downloadJob = scope.launch {
            runCatching {
                _state.value = InAppUpdateState.Resolving(versionName)
                val resolvedUrl = resolveDirectApkUrl(trimmed)

                val updatesDir = File(appContext.cacheDir, "apk_updates").apply { mkdirs() }
                updatesDir.listFiles()?.forEach { existing ->
                    runCatching { existing.delete() }
                }

                val partFile = File(updatesDir, "PiPhone-update.apk.part")
                val finalFile = File(updatesDir, "PiPhone-update.apk")

                val request = Request.Builder()
                    .url(resolvedUrl)
                    .header("User-Agent", "PiPhone-Updater/1.0 (Android)")
                    .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
                    .build()

                val initialResp = httpClient.newCall(request).execute()
                val downloadResp = followGoogleDriveConfirmIfNeeded(initialResp, resolvedUrl)

                downloadResp.use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("Download failed (HTTP ${response.code}).")
                    }
                    val contentType = response.header("Content-Type").orEmpty().lowercase()
                    if (contentType.startsWith("text/html")) {
                        val isDrive = resolvedUrl.contains("drive.google.com", ignoreCase = true) ||
                            resolvedUrl.contains("drive.usercontent.google.com", ignoreCase = true)
                        throw IllegalStateException(
                            if (isDrive) {
                                "Google Drive did not return an APK. Make sure sharing is 'Anyone with the link' (or use a GitHub Release link)."
                            } else {
                                "The link points to a web page instead of a direct .apk file. Use a GitHub Release, Google Drive, or direct .apk link."
                            }
                        )
                    }
                    val body = response.body
                        ?: throw IllegalStateException("Empty download response from server.")
                    val totalBytes = body.contentLength()

                    _state.value = InAppUpdateState.Downloading(
                        versionName = versionName,
                        downloadedBytes = 0L,
                        totalBytes = totalBytes,
                        progressPercent = if (totalBytes > 0L) 0 else null
                    )

                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var lastEmitTimeMs = 0L
                    var lastEmitPercent = -1

                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                if (downloaded == 0L && read >= 2) {
                                    // Valid APK files are ZIP archives starting with 'PK' (0x50 0x4B)
                                    val isZipMagic = buffer[0] == 0x50.toByte() && buffer[1] == 0x4B.toByte()
                                    if (!isZipMagic) {
                                        throw IllegalStateException(
                                            "Downloaded file is not a valid APK package."
                                        )
                                    }
                                }
                                output.write(buffer, 0, read)
                                downloaded += read

                                val now = System.currentTimeMillis()
                                val pct = if (totalBytes > 0L) {
                                    ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                } else {
                                    null
                                }
                                val shouldEmit = (pct != null && pct != lastEmitPercent) ||
                                    (now - lastEmitTimeMs >= 160L)
                                if (shouldEmit) {
                                    lastEmitTimeMs = now
                                    if (pct != null) lastEmitPercent = pct
                                    _state.value = InAppUpdateState.Downloading(
                                        versionName = versionName,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        progressPercent = pct
                                    )
                                }
                            }
                            output.flush()
                        }
                    }

                    if (!partFile.exists() || partFile.length() < 10_000L) {
                        throw IllegalStateException("Downloaded APK file appears incomplete.")
                    }
                    if (finalFile.exists()) finalFile.delete()
                    if (!partFile.renameTo(finalFile)) {
                        partFile.copyTo(finalFile, overwrite = true)
                        partFile.delete()
                    }

                    launchInstaller(finalFile, versionName)
                }
            }.onFailure { err ->
                if (err is CancellationException) {
                    _state.value = InAppUpdateState.Idle
                    throw err
                }
                _state.value = InAppUpdateState.Error(
                    versionName = versionName,
                    message = err.message?.takeIf { it.isNotBlank() }
                        ?: "Could not download the update."
                )
            }
        }
    }

    fun installReadyUpdate() {
        val current = _state.value as? InAppUpdateState.ReadyToInstall ?: return
        if (!current.apkFile.exists()) {
            _state.value = InAppUpdateState.Error(
                current.versionName,
                "Downloaded APK file is missing. Please download again."
            )
            return
        }
        launchInstaller(current.apkFile, current.versionName)
    }

    fun onAppResumed() {
        val current = _state.value as? InAppUpdateState.ReadyToInstall ?: return
        if (pendingInstallAfterPermission && canRequestPackageInstalls()) {
            pendingInstallAfterPermission = false
            launchInstaller(current.apkFile, current.versionName)
        } else if (current.needsInstallPermission && canRequestPackageInstalls()) {
            pendingInstallAfterPermission = false
            _state.value = current.copy(needsInstallPermission = false)
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        pendingInstallAfterPermission = false
        _state.value = InAppUpdateState.Idle
    }

    fun retryLastUpdate() {
        val url = activeDownloadUrl ?: return
        val ver = (_state.value as? InAppUpdateState.Error)?.versionName ?: "Update"
        startUpdate(url, ver)
    }

    fun resetError() {
        if (_state.value is InAppUpdateState.Error) {
            _state.value = InAppUpdateState.Idle
        }
    }

    private fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appContext.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    private fun launchInstaller(apkFile: File, versionName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !appContext.packageManager.canRequestPackageInstalls()
        ) {
            pendingInstallAfterPermission = true
            _state.value = InAppUpdateState.ReadyToInstall(
                versionName = versionName,
                apkFile = apkFile,
                needsInstallPermission = true
            )
            runCatching {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${appContext.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                appContext.startActivity(permIntent)
            }
            return
        }

        _state.value = InAppUpdateState.ReadyToInstall(
            versionName = versionName,
            apkFile = apkFile,
            needsInstallPermission = false
        )

        val contentUri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            appContext.startActivity(installIntent)
        }.onFailure { err ->
            _state.value = InAppUpdateState.Error(
                versionName = versionName,
                message = err.message ?: "Unable to open Android package installer."
            )
        }
    }

    /**
     * Resolves GitHub Release page URLs (e.g. .../releases/latest or .../releases/tag/v1.0.3)
     * and Google Drive share URLs (/file/d/<ID>/view, ?id=<ID>) into direct APK download URLs.
     */
    private fun resolveDirectApkUrl(rawUrl: String): String {
        val uri = Uri.parse(rawUrl)
        val host = uri.host.orEmpty().lowercase()
        val path = uri.path.orEmpty()

        val isDirectApk = path.endsWith(".apk", ignoreCase = true) ||
            path.contains("/releases/download/", ignoreCase = true)
        if (isDirectApk) return rawUrl

        extractGoogleDriveFileId(uri)?.let { fileId ->
            return "https://drive.usercontent.google.com/download?id=${Uri.encode(fileId)}&export=download&confirm=t"
        }

        if (host == "github.com" || host == "www.github.com") {
            val segments = uri.pathSegments.orEmpty()
            // Expected patterns:
            // /owner/repo/releases
            // /owner/repo/releases/latest
            // /owner/repo/releases/tag/<tagName>
            if (segments.size >= 3 && segments[2].equals("releases", ignoreCase = true)) {
                val owner = segments[0]
                val repo = segments[1]
                val apiUrl = when {
                    segments.size >= 5 && segments[3].equals("tag", ignoreCase = true) -> {
                        val tag = Uri.encode(segments[4])
                        "https://api.github.com/repos/$owner/$repo/releases/tags/$tag"
                    }
                    else -> "https://api.github.com/repos/$owner/$repo/releases/latest"
                }

                val apiReq = Request.Builder()
                    .url(apiUrl)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "PiPhone-Updater/1.0 (Android)")
                    .build()

                httpClient.newCall(apiReq).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException(
                            "Could not find GitHub Release APK (HTTP ${resp.code}). Ensure a Release with .apk is published."
                        )
                    }
                    val jsonStr = resp.body?.string().orEmpty()
                    val json = JSONObject(jsonStr)
                    val assets = json.optJSONArray("assets")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.optJSONObject(i) ?: continue
                            val name = asset.optString("name")
                            val downloadUrl = asset.optString("browser_download_url")
                            if (name.endsWith(".apk", ignoreCase = true) &&
                                downloadUrl.startsWith("http")
                            ) {
                                return downloadUrl
                            }
                        }
                    }
                    throw IllegalStateException(
                        "No .apk file found in that GitHub Release. Attach PiPhone.apk to the Release first."
                    )
                }
            }
        }

        return rawUrl
    }

    private fun extractGoogleDriveFileId(uri: Uri): String? {
        val host = uri.host.orEmpty().lowercase()
        if (host != "drive.google.com" && host != "drive.usercontent.google.com") return null
        val segments = uri.pathSegments.orEmpty()
        val dIndex = segments.indexOf("d")
        if (dIndex >= 0 && dIndex + 1 < segments.size) {
            return segments[dIndex + 1].takeIf { it.isNotBlank() }
        }
        return uri.getQueryParameter("id")?.takeIf { it.isNotBlank() }
    }

    private fun followGoogleDriveConfirmIfNeeded(
        initialResponse: okhttp3.Response,
        resolvedUrl: String
    ): okhttp3.Response {
        val contentType = initialResponse.header("Content-Type").orEmpty().lowercase()
        val isDrive = resolvedUrl.contains("drive.google.com", ignoreCase = true) ||
            resolvedUrl.contains("drive.usercontent.google.com", ignoreCase = true)
        if (!isDrive || !initialResponse.isSuccessful || !contentType.startsWith("text/html")) {
            return initialResponse
        }

        val html = initialResponse.use { it.body?.string().orEmpty() }
        val actionMatch = Regex("""action=["']([^"']*drive[^"']*download[^"']*)["']""", RegexOption.IGNORE_CASE)
            .find(html)
        val baseAction = actionMatch?.groupValues?.getOrNull(1)
            ?.replace("&amp;", "&")
            ?: "https://drive.usercontent.google.com/download"

        val builder = Uri.parse(baseAction).buildUpon()
        val hiddenInputs = Regex("""<input[^>]*type=["']hidden["'][^>]*>""", RegexOption.IGNORE_CASE)
            .findAll(html)
        var foundInputs = false
        for (tag in hiddenInputs) {
            val rawTag = tag.value
            val name = Regex("""name=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(rawTag)?.groupValues?.getOrNull(1) ?: continue
            val value = Regex("""value=["']([^"']*)["']""", RegexOption.IGNORE_CASE)
                .find(rawTag)?.groupValues?.getOrNull(1).orEmpty()
            builder.appendQueryParameter(name, value)
            foundInputs = true
        }
        if (!foundInputs) {
            val fileId = extractGoogleDriveFileId(Uri.parse(resolvedUrl))
            if (fileId != null) {
                builder.appendQueryParameter("id", fileId)
                builder.appendQueryParameter("export", "download")
                builder.appendQueryParameter("confirm", "t")
            }
        }

        val confirmedReq = Request.Builder()
            .url(builder.build().toString())
            .header("User-Agent", "PiPhone-Updater/1.0 (Android)")
            .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
            .build()
        return httpClient.newCall(confirmedReq).execute()
    }

    companion object {
        fun isDirectInAppUpdateUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return false
            }
            val uri = Uri.parse(trimmed)
            val host = uri.host.orEmpty().lowercase()
            val path = uri.path.orEmpty()
            if (path.endsWith(".apk", ignoreCase = true) ||
                path.contains("/releases/download/", ignoreCase = true)
            ) {
                return true
            }
            if (host == "drive.google.com" || host == "drive.usercontent.google.com") {
                val segments = uri.pathSegments.orEmpty()
                val dIndex = segments.indexOf("d")
                val hasDId = dIndex >= 0 && dIndex + 1 < segments.size && segments[dIndex + 1].isNotBlank()
                val hasQueryId = !uri.getQueryParameter("id").isNullOrBlank()
                if (hasDId || hasQueryId) return true
            }
            if (host == "github.com" || host == "www.github.com") {
                val segments = uri.pathSegments.orEmpty()
                if (segments.size >= 3 && segments[2].equals("releases", ignoreCase = true)) {
                    return true
                }
            }
            return false
        }
    }
}
