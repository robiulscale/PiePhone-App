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
            context.applicationContext.getString(R.string.firestore_database_id)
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
        developerSectionVisible: Boolean,
        developerSectionTitle: String,
        useCustomSocialLinks: Boolean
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
                "developerSectionVisible" to developerSectionVisible,
                "developerSectionTitle" to cleanDeveloperTitle,
                "useCustomSocialLinks" to useCustomSocialLinks,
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
            developerSectionVisible = config.developerSectionVisible,
            developerSectionTitle = config.developerSectionTitle,
            useCustomSocialLinks = config.useCustomSocialLinks
        )

    suspend fun publishNotice(
        title: String,
        body: String,
        actionUrl: String,
        urgent: Boolean
    ): Result<Unit> {
        var docPath = COLLECTION_BROADCAST_NOTICES
        return try {
            val uid = requireAdminUid()
            val cleanTitle = title.trim()
            val cleanBody = body.trim()
            val cleanUrl = normalizeHttpUrl(actionUrl)

            require(cleanTitle.length in 1..120) { "Notice title must be 1 to 120 characters." }
            require(cleanBody.length in 1..1000) { "Notice message must be 1 to 1000 characters." }
            validateHttpUrlOrEmpty(cleanUrl, "Action URL")

            val docRef = db.collection(COLLECTION_BROADCAST_NOTICES).document()
            docPath = docRef.path
            val payload = mapOf(
                "title" to cleanTitle,
                "body" to cleanBody,
                "actionUrl" to cleanUrl,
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
        urgent: Boolean
    ): Result<Unit> {
        val docPath = "$COLLECTION_BROADCAST_NOTICES/$noticeId"
        return try {
            requireAdminUid()
            require(noticeId.isNotBlank()) { "Notice ID must not be blank." }
            val cleanTitle = title.trim()
            val cleanBody = body.trim()
            val cleanUrl = normalizeHttpUrl(actionUrl)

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

    companion object {
        const val COLLECTION_APP_CONFIG = "app_config"
        const val DOC_GLOBAL_CONFIG = "global"
        const val COLLECTION_BROADCAST_NOTICES = "broadcast_notices"
        const val COLLECTION_SOCIAL_LINKS = "social_links"

        val ALLOWED_PLATFORMS = setOf(
            "facebook", "whatsapp", "telegram", "youtube", "instagram", "tiktok", "website", "custom"
        )

        val DEFAULT_SOCIAL_LINKS = listOf(
            SocialLinkItem(
                id = "default_fb",
                title = "Facebook",
                url = "https://www.facebook.com/robiul.scale",
                platform = "facebook",
                enabled = true,
                sortOrder = 0L
            ),
            SocialLinkItem(
                id = "default_wa",
                title = "WhatsApp",
                url = "http://wa.me/@robiul.scale",
                platform = "whatsapp",
                enabled = true,
                sortOrder = 1L
            )
        )
    }
}
