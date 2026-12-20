package com.example.remote

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class RemoteControlRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            resolveFirestoreDatabaseId(context.applicationContext)
                ?: error("Firestore database ID is not configured.")
        )
    )

    private fun requireAdminUid(): String {
        val user = auth.currentUser
            ?: throw IllegalStateException("Admin must sign in with Google before saving changes.")
        check(user.isEmailVerified) { "Google account email is not verified." }
        return user.uid
    }

    private fun normalizeHttpUrl(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
        ) {
            trimmed
        } else if (!trimmed.contains("://") && trimmed.contains(".")) {
            "https://$trimmed"
        } else {
            trimmed
        }
    }

    private fun validateHttpUrlOrEmpty(url: String, fieldName: String) {
        val trimmed = url.trim()
        require(trimmed.length <= 500) { "$fieldName must be 500 characters or fewer." }
        if (trimmed.isNotEmpty()) {
            require(trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
                "$fieldName must start with https:// or http://"
            }
        }
    }

    private fun validateHttpUrlRequired(url: String, fieldName: String) {
        val trimmed = url.trim()
        require(trimmed.length in 8..500) { "$fieldName must be 8 to 500 characters." }
        require(trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
            "$fieldName must start with https:// or http://"
        }
    }

    fun observeGlobalConfig(): Flow<RemoteAppConfig?> =
        db.collection(COLLECTION_APP_CONFIG)
            .document(DOC_GLOBAL_CONFIG)
            .snapshots()
            .map { snapshot ->
                if (snapshot.exists()) {
                    snapshot.toObject(
                        RemoteAppConfig::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                } else {
                    null
                }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                handleFirestoreError(firestoreError ?: error, OperationType.GET, "$COLLECTION_APP_CONFIG/$DOC_GLOBAL_CONFIG")
                throw error
            }

    fun observePublishedNotices(): Flow<List<BroadcastNotice>> =
        db.collection(COLLECTION_BROADCAST_NOTICES)
            .whereEqualTo("published", true)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    BroadcastNotice::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                handleFirestoreError(firestoreError ?: error, OperationType.LIST, COLLECTION_BROADCAST_NOTICES)
                throw error
            }

    fun observeAllNoticesForAdmin(): Flow<List<BroadcastNotice>> = flow {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            emitAll(emptyFlow())
            return@flow
        }
        emitAll(
            db.collection(COLLECTION_BROADCAST_NOTICES)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        BroadcastNotice::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(
                            firestoreError ?: error,
                            OperationType.LIST,
                            COLLECTION_BROADCAST_NOTICES
                        )
                    }
                    throw error
                }
        )
    }

    fun observeEnabledSocialLinks(): Flow<List<SocialLinkItem>> =
        db.collection(COLLECTION_SOCIAL_LINKS)
            .whereEqualTo("enabled", true)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    SocialLinkItem::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).sortedBy { it.sortOrder }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                handleFirestoreError(firestoreError ?: error, OperationType.LIST, COLLECTION_SOCIAL_LINKS)
                throw error
            }

    fun observeAllSocialLinksForAdmin(): Flow<List<SocialLinkItem>> = flow {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            emitAll(emptyFlow())
            return@flow
        }
        emitAll(
            db.collection(COLLECTION_SOCIAL_LINKS)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SocialLinkItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.sortOrder }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(
                            firestoreError ?: error,
                            OperationType.LIST,
                            COLLECTION_SOCIAL_LINKS
                        )
                    }
                    throw error
                }
        )
    }

    fun observeAllUpdateReleasesForAdmin(): Flow<List<AppUpdateRelease>> = flow {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            emitAll(emptyFlow())
            return@flow
        }
        emitAll(
            db.collection(COLLECTION_APP_UPDATES)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AppUpdateRelease::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(
                            firestoreError ?: error,
                            OperationType.LIST,
                            COLLECTION_APP_UPDATES
                        )
                    }
                    throw error
                }
        )
    }

    suspend fun saveGlobalConfig(
        latestVersionCode: Long,
        latestVersionName: String,
        forceUpdate: Boolean,
        updateTitle: String,
        updateMessage: String,
        updateUrl: String,
        announcementEnabled: Boolean,
        announcementTitle: String,
        announcementBody: String,
        announcementUrl: String,
        announcementActionLabel: String,
        maintenanceEnabled: Boolean,
        maintenanceMessage: String,
        portalUrl: String,
        balanceCheckerVisible: Boolean,
        voiceChangerVisible: Boolean = true,
        developerSectionVisible: Boolean,
        developerSectionTitle: String,
        useCustomSocialLinks: Boolean,
        paidModeEnabled: Boolean = false,
        paidLockFullApp: Boolean = false,
        paidLockSipCalls: Boolean = false,
        paidLockVideoCalls: Boolean = true,
        paidLockRecording: Boolean = true,
        paidLockBalancePortal: Boolean = false,
        paidTitle: String = RemoteAppConfig.DEFAULT_PAID_TITLE,
        paidMessage: String = RemoteAppConfig.DEFAULT_PAID_MESSAGE,
        paidPriceLabel: String = "",
        paidContactUrl: String = ""
    ): Result<Unit> {
        val docPath = "$COLLECTION_APP_CONFIG/$DOC_GLOBAL_CONFIG"
        return try {
            val uid = requireAdminUid()
            val cleanVerName = latestVersionName.trim().ifBlank { "1.0" }
            val cleanUpdateTitle = updateTitle.trim()
            val cleanUpdateMessage = updateMessage.trim()
            val cleanUpdateUrl = normalizeHttpUrl(updateUrl)
            val cleanAnnouncementTitle = announcementTitle.trim()
            val cleanAnnouncementBody = announcementBody.trim()
            val cleanAnnouncementUrl = normalizeHttpUrl(announcementUrl)
            val cleanAnnouncementActionLabel = announcementActionLabel.trim()
            val cleanMaintenanceMessage = maintenanceMessage.trim()
            val cleanPortalUrl = normalizeHttpUrl(portalUrl)
            val cleanDeveloperTitle = developerSectionTitle.trim().ifBlank { "Developer" }
            val cleanPaidTitle = paidTitle.trim().ifBlank { RemoteAppConfig.DEFAULT_PAID_TITLE }
            val cleanPaidMessage = paidMessage.trim().ifBlank { RemoteAppConfig.DEFAULT_PAID_MESSAGE }
            val cleanPaidPriceLabel = paidPriceLabel.trim()
            val cleanPaidContactUrl = normalizeHttpUrl(paidContactUrl)

            require(latestVersionCode in 1L..1_000_000L) { "Version code must be between 1 and 1,000,000." }
            require(cleanVerName.length in 1..32) { "Version name must be 1 to 32 characters." }
            require(cleanUpdateTitle.length <= 120) { "Update title must be 120 characters or fewer." }
            require(cleanUpdateMessage.length <= 1000) { "Update message must be 1000 characters or fewer." }
            validateHttpUrlOrEmpty(cleanUpdateUrl, "Update URL")
            require(cleanAnnouncementTitle.length <= 120) { "Announcement title must be 120 characters or fewer." }
            require(cleanAnnouncementBody.length <= 1000) { "Announcement body must be 1000 characters or fewer." }
            validateHttpUrlOrEmpty(cleanAnnouncementUrl, "Announcement URL")
            require(cleanAnnouncementActionLabel.length <= 40) { "Action label must be 40 characters or fewer." }
            require(cleanMaintenanceMessage.length <= 1000) { "Maintenance message must be 1000 characters or fewer." }
            validateHttpUrlOrEmpty(cleanPortalUrl, "Portal URL")
            require(cleanDeveloperTitle.length <= 60) { "Section title must be 60 characters or fewer." }
            require(cleanPaidTitle.length <= 80) { "Paid title must be 80 characters or fewer." }
            require(cleanPaidMessage.length <= 1000) { "Paid message must be 1000 characters or fewer." }
            require(cleanPaidPriceLabel.length <= 40) { "Price label must be 40 characters or fewer." }
            validateHttpUrlOrEmpty(cleanPaidContactUrl, "Payment / Contact URL")

            val payload = mapOf(
                "latestVersionCode" to latestVersionCode,
                "latestVersionName" to cleanVerName,
                "forceUpdate" to forceUpdate,
                "updateTitle" to cleanUpdateTitle,
                "updateMessage" to cleanUpdateMessage,
                "updateUrl" to cleanUpdateUrl,
                "announcementEnabled" to announcementEnabled,
                "announcementTitle" to cleanAnnouncementTitle,
                "announcementBody" to cleanAnnouncementBody,
                "announcementUrl" to cleanAnnouncementUrl,
                "announcementActionLabel" to cleanAnnouncementActionLabel,
                "maintenanceEnabled" to maintenanceEnabled,
                "maintenanceMessage" to cleanMaintenanceMessage,
                "portalUrl" to cleanPortalUrl,
                "balanceCheckerVisible" to balanceCheckerVisible,
                "voiceChangerVisible" to voiceChangerVisible,
                "developerSectionVisible" to developerSectionVisible,
                "developerSectionTitle" to cleanDeveloperTitle,
                "useCustomSocialLinks" to useCustomSocialLinks,
                "paidModeEnabled" to paidModeEnabled,
                "paidLockFullApp" to paidLockFullApp,
                "paidLockSipCalls" to paidLockSipCalls,
                "paidLockVideoCalls" to paidLockVideoCalls,
                "paidLockRecording" to paidLockRecording,
                "paidLockBalancePortal" to paidLockBalancePortal,
                "paidTitle" to cleanPaidTitle,
                "paidMessage" to cleanPaidMessage,
                "paidPriceLabel" to cleanPaidPriceLabel,
                "paidContactUrl" to cleanPaidContactUrl,
                "updatedByUid" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection(COLLECTION_APP_CONFIG)
                .document(DOC_GLOBAL_CONFIG)
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveGlobalConfigModel(config: RemoteAppConfig): Result<Unit> =
        saveGlobalConfig(
            latestVersionCode = config.latestVersionCode.coerceIn(1L, 1_000_000L),
            latestVersionName = config.latestVersionName,
            forceUpdate = config.forceUpdate,
            updateTitle = config.updateTitle,
            updateMessage = config.updateMessage,
            updateUrl = config.updateUrl,
            announcementEnabled = config.announcementEnabled,
            announcementTitle = config.announcementTitle,
            announcementBody = config.announcementBody,
            announcementUrl = config.announcementUrl,
            announcementActionLabel = config.announcementActionLabel,
            maintenanceEnabled = config.maintenanceEnabled,
            maintenanceMessage = config.maintenanceMessage,
            portalUrl = config.portalUrl,
            balanceCheckerVisible = config.balanceCheckerVisible,
            voiceChangerVisible = config.voiceChangerVisible,
            developerSectionVisible = config.developerSectionVisible,
            developerSectionTitle = config.developerSectionTitle,
            useCustomSocialLinks = config.useCustomSocialLinks,
            paidModeEnabled = config.paidModeEnabled,
            paidLockFullApp = config.paidLockFullApp,
            paidLockSipCalls = config.paidLockSipCalls,
            paidLockVideoCalls = config.paidLockVideoCalls,
            paidLockRecording = config.paidLockRecording,
            paidLockBalancePortal = config.paidLockBalancePortal,
            paidTitle = config.paidTitle,
            paidMessage = config.paidMessage,
            paidPriceLabel = config.paidPriceLabel,
            paidContactUrl = config.paidContactUrl
        )

    suspend fun publishNotice(
        title: String,
        body: String,
        actionUrl: String,
        actionLabel: String = "Open",
        urgent: Boolean
    ): Result<Unit> {
        var docPath = COLLECTION_BROADCAST_NOTICES
        return try {
            val uid = requireAdminUid()
            val cleanTitle = title.trim()
            val cleanBody = body.trim()
            val cleanUrl = normalizeHttpUrl(actionUrl)
            val cleanLabel = sanitizeNoticeActionLabel(actionLabel)

            require(cleanTitle.length in 1..120) { "Notice title must be 1 to 120 characters." }
            require(cleanBody.length in 1..1000) { "Notice message must be 1 to 1000 characters." }
            validateHttpUrlOrEmpty(cleanUrl, "Action URL")

            val docRef = db.collection(COLLECTION_BROADCAST_NOTICES).document()
            docPath = docRef.path
            val payload = mapOf(
                "title" to cleanTitle,
                "body" to cleanBody,
                "actionUrl" to cleanUrl,
                "actionLabel" to cleanLabel,
                "priority" to if (urgent) "urgent" else "normal",
                "published" to true,
                "authorUid" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateNotice(
        noticeId: String,
        title: String,
        body: String,
        actionUrl: String,
        actionLabel: String = "Open",
        urgent: Boolean
    ): Result<Unit> {
        val docPath = "$COLLECTION_BROADCAST_NOTICES/$noticeId"
        return try {
            requireAdminUid()
            require(noticeId.isNotBlank()) { "Notice ID must not be blank." }
            val cleanTitle = title.trim()
            val cleanBody = body.trim()
            val cleanUrl = normalizeHttpUrl(actionUrl)
            val cleanLabel = sanitizeNoticeActionLabel(actionLabel)

            require(cleanTitle.length in 1..120) { "Notice title must be 1 to 120 characters." }
            require(cleanBody.length in 1..1000) { "Notice message must be 1 to 1000 characters." }
            validateHttpUrlOrEmpty(cleanUrl, "Action URL")

            db.collection(COLLECTION_BROADCAST_NOTICES)
                .document(noticeId)
                .update(
                    mapOf(
                        "title" to cleanTitle,
                        "body" to cleanBody,
                        "actionUrl" to cleanUrl,
                        "actionLabel" to cleanLabel,
                        "priority" to if (urgent) "urgent" else "normal",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    private fun sanitizeNoticeActionLabel(raw: String): String = when (raw.trim().lowercase()) {
        "update" -> "Update"
        "learn more", "learn_more" -> "Learn More"
        else -> "Open"
    }

    suspend fun setNoticePublished(noticeId: String, published: Boolean): Result<Unit> {
        val docPath = "$COLLECTION_BROADCAST_NOTICES/$noticeId"
        return try {
            requireAdminUid()
            require(noticeId.isNotBlank()) { "Notice ID must not be blank." }
            db.collection(COLLECTION_BROADCAST_NOTICES)
                .document(noticeId)
                .update(
                    mapOf(
                        "published" to published,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteNotice(noticeId: String): Result<Unit> {
        val docPath = "$COLLECTION_BROADCAST_NOTICES/$noticeId"
        return try {
            requireAdminUid()
            require(noticeId.isNotBlank()) { "Notice ID must not be blank." }
            db.collection(COLLECTION_BROADCAST_NOTICES)
                .document(noticeId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveSocialLink(
        linkId: String?,
        title: String,
        url: String,
        platform: String,
        enabled: Boolean,
        sortOrder: Long
    ): Result<Unit> {
        var docPath = COLLECTION_SOCIAL_LINKS
        return try {
            val uid = requireAdminUid()
            val cleanTitle = title.trim()
            val cleanUrl = normalizeHttpUrl(url)
            val cleanPlatform = platform.lowercase().takeIf { it in ALLOWED_PLATFORMS } ?: "custom"
            val boundedOrder = sortOrder.coerceIn(0L, 1000L)

            require(cleanTitle.length in 1..60) { "Link title must be 1 to 60 characters." }
            validateHttpUrlRequired(cleanUrl, "Social / Website URL")

            if (linkId.isNullOrBlank()) {
                val docRef = db.collection(COLLECTION_SOCIAL_LINKS).document()
                docPath = docRef.path
                docRef.set(
                    mapOf(
                        "title" to cleanTitle,
                        "url" to cleanUrl,
                        "platform" to cleanPlatform,
                        "enabled" to enabled,
                        "sortOrder" to boundedOrder,
                        "authorUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docPath = "$COLLECTION_SOCIAL_LINKS/$linkId"
                db.collection(COLLECTION_SOCIAL_LINKS)
                    .document(linkId)
                    .update(
                        mapOf(
                            "title" to cleanTitle,
                            "url" to cleanUrl,
                            "platform" to cleanPlatform,
                            "enabled" to enabled,
                            "sortOrder" to boundedOrder,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    .await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (linkId.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setSocialLinkEnabled(linkId: String, enabled: Boolean): Result<Unit> {
        val docPath = "$COLLECTION_SOCIAL_LINKS/$linkId"
        return try {
            requireAdminUid()
            require(linkId.isNotBlank()) { "Link ID must not be blank." }
            db.collection(COLLECTION_SOCIAL_LINKS)
                .document(linkId)
                .update(
                    mapOf(
                        "enabled" to enabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteSocialLink(linkId: String): Result<Unit> {
        val docPath = "$COLLECTION_SOCIAL_LINKS/$linkId"
        return try {
            requireAdminUid()
            require(linkId.isNotBlank()) { "Link ID must not be blank." }
            db.collection(COLLECTION_SOCIAL_LINKS)
                .document(linkId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private suspend fun readCurrentGlobalConfigOrDefault(): RemoteAppConfig {
        val snap = db.collection(COLLECTION_APP_CONFIG).document(DOC_GLOBAL_CONFIG).get().await()
        return if (snap.exists()) {
            snap.toObject(
                RemoteAppConfig::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: RemoteAppConfig()
        } else {
            RemoteAppConfig()
        }
    }

    private suspend fun pauseOtherActiveUpdateReleases(exceptId: String? = null) {
        val activeDocs = db.collection(COLLECTION_APP_UPDATES)
            .whereEqualTo("active", true)
            .get()
            .await()
        if (activeDocs.isEmpty) return
        val batch = db.batch()
        var hasUpdates = false
        for (doc in activeDocs.documents) {
            if (doc.id != exceptId) {
                batch.update(
                    doc.reference,
                    mapOf(
                        "active" to false,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                hasUpdates = true
            }
        }
        if (hasUpdates) {
            batch.commit().await()
        }
    }

    suspend fun publishUpdateRelease(
        versionCode: Long,
        versionName: String,
        forceUpdate: Boolean,
        title: String,
        message: String,
        downloadUrl: String
    ): Result<Unit> {
        var docPath = COLLECTION_APP_UPDATES
        return try {
            val uid = requireAdminUid()
            val cleanVerName = versionName.trim().ifBlank { "1.0" }
            val cleanTitle = title.trim().ifBlank { "Pi Phone v$cleanVerName Update" }
            val cleanMessage = message.trim()
            val cleanUrl = normalizeHttpUrl(downloadUrl)

            require(versionCode in 1L..1_000_000L) { "Version code must be between 1 and 1,000,000." }
            require(cleanVerName.length in 1..32) { "Version name must be 1 to 32 characters." }
            require(cleanTitle.length in 1..120) { "Update title must be 1 to 120 characters." }
            require(cleanMessage.length <= 1000) { "Update message must be 1000 characters or fewer." }
            validateHttpUrlOrEmpty(cleanUrl, "Update URL")

            pauseOtherActiveUpdateReleases()

            val docRef = db.collection(COLLECTION_APP_UPDATES).document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "versionCode" to versionCode,
                    "versionName" to cleanVerName,
                    "forceUpdate" to forceUpdate,
                    "title" to cleanTitle,
                    "message" to cleanMessage,
                    "downloadUrl" to cleanUrl,
                    "active" to true,
                    "authorUid" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            val baseCfg = readCurrentGlobalConfigOrDefault()
            saveGlobalConfigModel(
                baseCfg.copy(
                    latestVersionCode = versionCode,
                    latestVersionName = cleanVerName,
                    forceUpdate = forceUpdate,
                    updateTitle = cleanTitle,
                    updateMessage = cleanMessage,
                    updateUrl = cleanUrl
                )
            ).getOrThrow()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateUpdateRelease(
        releaseId: String,
        versionCode: Long,
        versionName: String,
        forceUpdate: Boolean,
        title: String,
        message: String,
        downloadUrl: String,
        active: Boolean
    ): Result<Unit> {
        val docPath = "$COLLECTION_APP_UPDATES/$releaseId"
        return try {
            requireAdminUid()
            require(releaseId.isNotBlank()) { "Update ID must not be blank." }
            val cleanVerName = versionName.trim().ifBlank { "1.0" }
            val cleanTitle = title.trim().ifBlank { "Pi Phone v$cleanVerName Update" }
            val cleanMessage = message.trim()
            val cleanUrl = normalizeHttpUrl(downloadUrl)

            require(versionCode in 1L..1_000_000L) { "Version code must be between 1 and 1,000,000." }
            require(cleanVerName.length in 1..32) { "Version name must be 1 to 32 characters." }
            require(cleanTitle.length in 1..120) { "Update title must be 1 to 120 characters." }
            require(cleanMessage.length <= 1000) { "Update message must be 1000 characters or fewer." }
            validateHttpUrlOrEmpty(cleanUrl, "Update URL")

            db.collection(COLLECTION_APP_UPDATES)
                .document(releaseId)
                .update(
                    mapOf(
                        "versionCode" to versionCode,
                        "versionName" to cleanVerName,
                        "forceUpdate" to forceUpdate,
                        "title" to cleanTitle,
                        "message" to cleanMessage,
                        "downloadUrl" to cleanUrl,
                        "active" to active,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()

            if (active) {
                val baseCfg = readCurrentGlobalConfigOrDefault()
                saveGlobalConfigModel(
                    baseCfg.copy(
                        latestVersionCode = versionCode,
                        latestVersionName = cleanVerName,
                        forceUpdate = forceUpdate,
                        updateTitle = cleanTitle,
                        updateMessage = cleanMessage,
                        updateUrl = cleanUrl
                    )
                ).getOrThrow()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setUpdateReleaseActive(release: AppUpdateRelease, active: Boolean): Result<Unit> {
        val docPath = "$COLLECTION_APP_UPDATES/${release.id}"
        return try {
            requireAdminUid()
            require(release.id.isNotBlank()) { "Update ID must not be blank." }

            if (active) {
                pauseOtherActiveUpdateReleases(exceptId = release.id)
            }

            db.collection(COLLECTION_APP_UPDATES)
                .document(release.id)
                .update(
                    mapOf(
                        "active" to active,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()

            val baseCfg = readCurrentGlobalConfigOrDefault()
            val nextCfg = if (active) {
                baseCfg.copy(
                    latestVersionCode = release.versionCode.coerceIn(1L, 1_000_000L),
                    latestVersionName = release.versionName.ifBlank { "1.0" },
                    forceUpdate = release.forceUpdate,
                    updateTitle = release.title,
                    updateMessage = release.message,
                    updateUrl = release.downloadUrl
                )
            } else {
                baseCfg.copy(
                    latestVersionCode = 1L,
                    latestVersionName = "1.0",
                    forceUpdate = false,
                    updateTitle = "",
                    updateMessage = "",
                    updateUrl = ""
                )
            }
            saveGlobalConfigModel(nextCfg).getOrThrow()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteUpdateRelease(release: AppUpdateRelease): Result<Unit> {
        val docPath = "$COLLECTION_APP_UPDATES/${release.id}"
        return try {
            requireAdminUid()
            require(release.id.isNotBlank()) { "Update ID must not be blank." }
            db.collection(COLLECTION_APP_UPDATES)
                .document(release.id)
                .delete()
                .await()

            val baseCfg = readCurrentGlobalConfigOrDefault()
            val matchesGlobal = release.active ||
                (baseCfg.latestVersionCode == release.versionCode && baseCfg.updateTitle == release.title)
            if (matchesGlobal) {
                saveGlobalConfigModel(
                    baseCfg.copy(
                        latestVersionCode = 1L,
                        latestVersionName = "1.0",
                        forceUpdate = false,
                        updateTitle = "",
                        updateMessage = "",
                        updateUrl = ""
                    )
                ).getOrThrow()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    fun observeAllLicensesForAdmin(): Flow<List<ProLicense>> = flow {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            emitAll(emptyFlow())
            return@flow
        }
        emitAll(
            db.collection(COLLECTION_PRO_LICENSES)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ProLicense::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(
                            firestoreError ?: error,
                            OperationType.LIST,
                            COLLECTION_PRO_LICENSES
                        )
                    }
                    throw error
                }
        )
    }

    fun observeLicenseByKey(rawKey: String): Flow<ProLicense?> {
        val cleanKey = rawKey.trim().uppercase()
        if (!LICENSE_KEY_REGEX.matches(cleanKey)) {
            return emptyFlow()
        }
        return db.collection(COLLECTION_PRO_LICENSES)
            .document(cleanKey)
            .snapshots()
            .map { snapshot ->
                if (snapshot.exists()) {
                    snapshot.toObject(
                        ProLicense::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                } else {
                    null
                }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                handleFirestoreError(firestoreError ?: error, OperationType.GET, "$COLLECTION_PRO_LICENSES/$cleanKey")
                throw error
            }
    }

    suspend fun createLicense(rawKey: String, label: String): Result<String> {
        val cleanKey = rawKey.trim().uppercase()
        val docPath = "$COLLECTION_PRO_LICENSES/$cleanKey"
        return try {
            val uid = requireAdminUid()
            require(LICENSE_KEY_REGEX.matches(cleanKey)) {
                "License key must be 6-64 characters using A-Z, 0-9, '-' or '_'."
            }
            val cleanLabel = label.trim()
            require(cleanLabel.length <= 80) { "Customer label must be 80 characters or fewer." }

            val existingSnap = db.collection(COLLECTION_PRO_LICENSES).document(cleanKey).get().await()
            require(!existingSnap.exists()) { "License key '$cleanKey' already exists." }

            db.collection(COLLECTION_PRO_LICENSES)
                .document(cleanKey)
                .set(
                    mapOf(
                        "label" to cleanLabel,
                        "active" to true,
                        "boundDeviceId" to "",
                        "authorUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(cleanKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setLicenseActive(licenseKey: String, active: Boolean): Result<Unit> {
        val cleanKey = licenseKey.trim().uppercase()
        val docPath = "$COLLECTION_PRO_LICENSES/$cleanKey"
        return try {
            requireAdminUid()
            require(LICENSE_KEY_REGEX.matches(cleanKey)) { "Invalid license key." }
            db.collection(COLLECTION_PRO_LICENSES)
                .document(cleanKey)
                .update(
                    mapOf(
                        "active" to active,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun resetLicenseDeviceBinding(licenseKey: String): Result<Unit> {
        val cleanKey = licenseKey.trim().uppercase()
        val docPath = "$COLLECTION_PRO_LICENSES/$cleanKey"
        return try {
            requireAdminUid()
            require(LICENSE_KEY_REGEX.matches(cleanKey)) { "Invalid license key." }
            db.collection(COLLECTION_PRO_LICENSES)
                .document(cleanKey)
                .update(
                    mapOf(
                        "boundDeviceId" to "",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteLicense(licenseKey: String): Result<Unit> {
        val cleanKey = licenseKey.trim().uppercase()
        val docPath = "$COLLECTION_PRO_LICENSES/$cleanKey"
        return try {
            requireAdminUid()
            require(LICENSE_KEY_REGEX.matches(cleanKey)) { "Invalid license key." }
            db.collection(COLLECTION_PRO_LICENSES)
                .document(cleanKey)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun claimAndVerifyLicense(rawKey: String, deviceId: String): Result<ProLicense> {
        val cleanKey = rawKey.trim().uppercase()
        val cleanDevice = deviceId.trim()
        val docPath = "$COLLECTION_PRO_LICENSES/$cleanKey"
        return try {
            require(LICENSE_KEY_REGEX.matches(cleanKey)) {
                "Invalid license key format. Expected 6-64 letters, numbers, or '-'."
            }
            require(cleanDevice.length in 8..128) { "Device identifier unavailable." }

            val docRef = db.collection(COLLECTION_PRO_LICENSES).document(cleanKey)
            val snap = docRef.get().await()
            require(snap.exists()) { "License key not found. Please check and try again." }

            val license = snap.toObject(
                ProLicense::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: error("Unable to read license details.")

            require(license.active) { "This license key is currently paused or revoked." }

            if (license.boundDeviceId.isBlank()) {
                docRef.update(
                    mapOf(
                        "boundDeviceId" to cleanDevice,
                        "claimedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success(license.copy(boundDeviceId = cleanDevice))
            } else if (license.boundDeviceId == cleanDevice) {
                Result.success(license)
            } else {
                Result.failure(IllegalStateException("This license key is already activated on another device."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        const val COLLECTION_APP_CONFIG = "app_config"
        const val DOC_GLOBAL_CONFIG = "global"
        const val COLLECTION_PRO_LICENSES = "pro_licenses"
        const val COLLECTION_BROADCAST_NOTICES = "broadcast_notices"
        const val COLLECTION_SOCIAL_LINKS = "social_links"
        const val COLLECTION_APP_UPDATES = "app_updates"

        val LICENSE_KEY_REGEX = Regex("^[A-Za-z0-9_\\-]{6,64}$")

        val ALLOWED_PLATFORMS = setOf(
            "facebook", "whatsapp", "telegram", "youtube", "instagram", "tiktok", "website", "custom"
        )

        val DEFAULT_SOCIAL_LINKS: List<SocialLinkItem> = emptyList()
    }
}
