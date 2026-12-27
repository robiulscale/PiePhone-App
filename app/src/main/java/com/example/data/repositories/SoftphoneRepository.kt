package com.example.data.repositories

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.example.core.model.CallDirection
import com.example.core.model.CallHistoryItem
import com.example.core.model.CallOutcome
import com.example.core.model.DeviceContact
import com.example.core.model.RecordingItem
import com.example.core.model.SipAccount
import com.example.core.model.SipTransport
import com.example.core.model.SoftphoneSettings
import com.example.core.model.stripPhoneFormatting
import com.example.core.security.KeystoreSecretStore
import com.example.data.database.CallHistoryEntity
import com.example.data.database.FavoriteContactEntity
import com.example.data.database.SettingsDataStore
import com.example.data.database.SipAccountEntity
import com.example.data.database.SoftphoneDao
import com.example.telecom.SimCallManager
import com.example.telecom.SimSlotOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

class SoftphoneRepository(
    private val context: Context,
    private val dao: SoftphoneDao,
    val secretStore: KeystoreSecretStore,
    val settingsDataStore: SettingsDataStore
) {
    val accountsFlow: Flow<List<SipAccount>> = dao.observeAccounts().map { list ->
        list.map { it.toDomain() }
    }

    val callHistoryFlow: Flow<List<CallHistoryItem>> = dao.observeCallHistory().map { list ->
        list.map { it.toDomain() }
    }

    val favoritesFlow: Flow<List<FavoriteContactEntity>> = dao.observeFavorites()

    val settingsFlow: Flow<SoftphoneSettings> = settingsDataStore.settingsFlow

    val savedBalancesFlow: Flow<Map<Long, String>> = settingsDataStore.savedBalancesFlow

    suspend fun saveAccountBalance(accountId: Long, balanceText: String) {
        settingsDataStore.saveAccountBalance(accountId, balanceText)
    }

    suspend fun getAccountsOnce(): List<SipAccount> = withContext(Dispatchers.IO) {
        dao.getAccountsOnce().map { it.toDomain() }
    }

    suspend fun saveAccount(
        account: SipAccount,
        newPassword: String?,
        newTurnCredential: String?
    ): Long = withContext(Dispatchers.IO) {
        val existingCount = dao.getAccountsOnce().size
        val makeDefault = account.isDefaultOutgoing || existingCount == 0
        val hasPwd = when {
            newPassword != null -> newPassword.isNotEmpty()
            else -> account.hasPassword
        }
        val hasTurnPwd = when {
            newTurnCredential != null -> newTurnCredential.isNotEmpty()
            else -> account.hasTurnCredential
        }

        val entity = account.copy(
            isDefaultOutgoing = makeDefault,
            hasPassword = hasPwd,
            hasTurnCredential = hasTurnPwd
        ).toEntity()

        val id = if (account.id == 0L) {
            dao.insertAccount(entity)
        } else {
            dao.updateAccount(entity)
            account.id
        }

        if (makeDefault) {
            dao.setDefaultAccount(id)
        }

        if (newPassword != null) {
            secretStore.saveSipPassword(id, newPassword)
        }
        if (newTurnCredential != null) {
            secretStore.saveTurnCredential(id, newTurnCredential)
        }
        id
    }

    suspend fun setDefaultAccount(accountId: Long) = withContext(Dispatchers.IO) {
        dao.setDefaultAccount(accountId)
    }

    suspend fun setAccountEnabled(accountId: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        val existing = dao.getAccountById(accountId) ?: return@withContext
        dao.updateAccount(existing.copy(isEnabled = enabled))
    }

    suspend fun deleteAccount(accountId: Long) = withContext(Dispatchers.IO) {
        dao.deleteAccountById(accountId)
        secretStore.deleteSecrets(accountId)
        val remaining = dao.getAccountsOnce()
        if (remaining.isNotEmpty() && remaining.none { it.isDefaultOutgoing }) {
            dao.setDefaultAccount(remaining.first().id)
        }
    }

    fun getSipPassword(accountId: Long): String = secretStore.getSipPassword(accountId)

    fun getTurnCredential(accountId: Long): String = secretStore.getTurnCredential(accountId)

    suspend fun recordCallHistory(item: CallHistoryItem) = withContext(Dispatchers.IO) {
        dao.insertCallHistory(
            CallHistoryEntity(
                accountId = item.accountId,
                accountName = item.accountName,
                remoteNumberOrUri = item.remoteNumberOrUri,
                remoteDisplayName = item.remoteDisplayName,
                direction = item.direction.name,
                outcome = item.outcome.name,
                isVideoCall = item.isVideoCall,
                timestampMs = item.timestampMs,
                durationSec = item.durationSec
            )
        )
    }

    suspend fun deleteCallHistoryItem(id: Long) = withContext(Dispatchers.IO) {
        dao.deleteCallHistoryById(id)
    }

    suspend fun clearCallHistory() = withContext(Dispatchers.IO) {
        dao.clearCallHistory()
    }

    @SuppressLint("MissingPermission")
    suspend fun loadDeviceCallLog(
        simSlots: List<SimSlotOption> = emptyList(),
        limit: Int = 250
    ): List<CallHistoryItem> = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext emptyList()
        }
        val items = mutableListOf<CallHistoryItem>()
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.PHONE_ACCOUNT_ID
        )
        runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CallLog.Calls._ID)
                val numIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                val nameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                val typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE)
                val durIdx = cursor.getColumnIndex(CallLog.Calls.DURATION)
                val acctIdx = cursor.getColumnIndex(CallLog.Calls.PHONE_ACCOUNT_ID)

                while (cursor.moveToNext() && items.size < limit) {
                    val rawId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val number = if (numIdx >= 0) cursor.getString(numIdx).orEmpty().trim() else ""
                    val cachedName = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    val callType = if (typeIdx >= 0) cursor.getInt(typeIdx) else CallLog.Calls.OUTGOING_TYPE
                    val timestampMs = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    val durationSec = if (durIdx >= 0) cursor.getInt(durIdx).coerceAtLeast(0) else 0
                    val phoneAccountId = if (acctIdx >= 0) cursor.getString(acctIdx).orEmpty().trim() else ""

                    val (direction, outcome) = when (callType) {
                        CallLog.Calls.INCOMING_TYPE -> CallDirection.INCOMING to CallOutcome.ANSWERED
                        CallLog.Calls.OUTGOING_TYPE -> CallDirection.OUTGOING to CallOutcome.ANSWERED
                        CallLog.Calls.MISSED_TYPE -> CallDirection.INCOMING to CallOutcome.MISSED
                        CallLog.Calls.REJECTED_TYPE,
                        CallLog.Calls.BLOCKED_TYPE -> CallDirection.INCOMING to CallOutcome.DECLINED
                        else -> CallDirection.INCOMING to CallOutcome.ANSWERED
                    }

                    val matchedSlot = if (phoneAccountId.isNotBlank()) {
                        simSlots.firstOrNull { slot ->
                            slot.handle.id == phoneAccountId ||
                                slot.handle.id.contains(phoneAccountId, ignoreCase = true) ||
                                phoneAccountId.contains(slot.handle.id, ignoreCase = true)
                        }
                    } else null
                    val simLabel = matchedSlot?.label ?: when {
                        phoneAccountId.endsWith("2") -> "SIM 2"
                        else -> "SIM 1"
                    }

                    val cleanNum = if (number.isBlank()) "Private Number" else stripPhoneFormatting(number)
                    val displayName = cachedName.ifBlank { cleanNum }

                    items.add(
                        CallHistoryItem(
                            id = -(rawId + DEVICE_CALL_LOG_ID_OFFSET),
                            accountId = SimCallManager.SIM_ACCOUNT_ID,
                            accountName = simLabel,
                            remoteNumberOrUri = if (number.isBlank()) cleanNum else "tel:$cleanNum",
                            remoteDisplayName = displayName,
                            direction = direction,
                            outcome = outcome,
                            isVideoCall = false,
                            timestampMs = timestampMs,
                            durationSec = durationSec
                        )
                    )
                }
            }
        }
        items
    }

    @SuppressLint("MissingPermission")
    suspend fun insertSipCallToDeviceCallLog(item: CallHistoryItem): Boolean = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext false
        }
        val cleanNumber = stripPhoneFormatting(
            item.remoteNumberOrUri
                .removePrefix("tel:")
                .removePrefix("sip:")
                .removePrefix("sips:")
                .substringBefore("@")
                .substringBefore(";")
                .trim()
                .ifBlank { item.remoteDisplayName.trim() }
        )
        if (cleanNumber.isBlank()) return@withContext false

        val callType = when (item.direction) {
            CallDirection.OUTGOING -> CallLog.Calls.OUTGOING_TYPE
            CallDirection.INCOMING -> when (item.outcome) {
                CallOutcome.ANSWERED -> CallLog.Calls.INCOMING_TYPE
                CallOutcome.MISSED, CallOutcome.FAILED -> CallLog.Calls.MISSED_TYPE
                CallOutcome.DECLINED -> CallLog.Calls.REJECTED_TYPE
            }
        }
        val values = android.content.ContentValues().apply {
            put(CallLog.Calls.NUMBER, cleanNumber)
            put(CallLog.Calls.TYPE, callType)
            put(CallLog.Calls.DATE, item.timestampMs)
            put(CallLog.Calls.DURATION, item.durationSec.toLong().coerceAtLeast(0L))
            put(
                CallLog.Calls.NEW,
                if (item.direction == CallDirection.INCOMING && item.outcome == CallOutcome.MISSED) 1 else 0
            )
            if (item.remoteDisplayName.isNotBlank() && item.remoteDisplayName != cleanNumber) {
                put(CallLog.Calls.CACHED_NAME, item.remoteDisplayName)
            }
        }
        runCatching {
            context.contentResolver.insert(CallLog.Calls.CONTENT_URI, values) != null
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    suspend fun markDeviceMissedCallsAsRead() = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext
        }
        val values = android.content.ContentValues().apply {
            put(CallLog.Calls.NEW, 0)
            put(CallLog.Calls.IS_READ, 1)
        }
        runCatching {
            context.contentResolver.update(
                CallLog.Calls.CONTENT_URI,
                values,
                "${CallLog.Calls.TYPE} = ? AND (${CallLog.Calls.NEW} = 1 OR ${CallLog.Calls.IS_READ} = 0)",
                arrayOf(CallLog.Calls.MISSED_TYPE.toString())
            )
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun deleteDeviceCallLogItem(syntheticId: Long): Boolean = withContext(Dispatchers.IO) {
        if (syntheticId > -DEVICE_CALL_LOG_ID_OFFSET) return@withContext false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext false
        }
        val rawId = -syntheticId - DEVICE_CALL_LOG_ID_OFFSET
        runCatching {
            val rows = context.contentResolver.delete(
                CallLog.Calls.CONTENT_URI,
                "${CallLog.Calls._ID} = ?",
                arrayOf(rawId.toString())
            )
            rows > 0
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    suspend fun deleteDeviceCallLogByTimestamp(timestampMs: Long): Boolean = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext false
        }
        runCatching {
            val rows = context.contentResolver.delete(
                CallLog.Calls.CONTENT_URI,
                "${CallLog.Calls.DATE} = ?",
                arrayOf(timestampMs.toString())
            )
            rows > 0
        }.getOrDefault(false)
    }

    companion object {
        const val DEVICE_CALL_LOG_ID_OFFSET = 1_000_000L
    }

    suspend fun toggleFavorite(contact: DeviceContact) = withContext(Dispatchers.IO) {
        if (contact.isFavorite) {
            dao.deleteFavorite(contact.id)
        } else {
            dao.upsertFavorite(
                FavoriteContactEntity(
                    contactKey = contact.id,
                    displayName = contact.displayName,
                    primaryNumber = contact.phoneNumbers.firstOrNull().orEmpty()
                )
            )
        }
    }

    suspend fun loadDeviceContacts(favoriteKeys: Set<String>): List<DeviceContact> =
        withContext(Dispatchers.IO) {
            val contactMap = linkedMapOf<String, Pair<String, MutableList<String>>>()
            val seenNormalizedNumbers = hashSetOf<String>()
            val resolver = context.contentResolver
            val cursor = resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC"
            )
            cursor?.use { c ->
                val idIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (c.moveToNext()) {
                    val id = if (idIdx >= 0) c.getString(idIdx).orEmpty() else continue
                    val name = if (nameIdx >= 0) c.getString(nameIdx).orEmpty().trim() else ""
                    val rawNum = if (numIdx >= 0) c.getString(numIdx).orEmpty().trim() else ""
                    if (id.isBlank() || rawNum.isBlank()) continue
                    val num = stripPhoneFormatting(rawNum)
                    val normalizedNum = num.replace(Regex("[\\s\\-()]+"), "")
                    val entry = contactMap.getOrPut(id) { name to mutableListOf() }
                    if (entry.second.none { it.replace(Regex("[\\s\\-()]+"), "") == normalizedNum }) {
                        entry.second.add(num)
                    }
                    seenNormalizedNumbers.add("$id:$normalizedNum")
                }
            }
            // Deduplicate identical nameless phone entries across duplicate contact IDs
            val uniqueContacts = linkedMapOf<String, DeviceContact>()
            for ((id, pair) in contactMap) {
                val display = pair.first.ifBlank { pair.second.firstOrNull().orEmpty() }
                val primaryNorm = pair.second.firstOrNull()?.replace(Regex("[\\s\\-()]+"), "").orEmpty()
                val dedupKey = if (pair.first.isBlank()) "num:$primaryNorm" else "id:$id"
                if (!uniqueContacts.containsKey(dedupKey)) {
                    uniqueContacts[dedupKey] = DeviceContact(
                        id = id,
                        displayName = display,
                        phoneNumbers = pair.second,
                        isFavorite = favoriteKeys.contains(id)
                    )
                }
            }
            uniqueContacts.values.sortedWith(
                compareBy<DeviceContact>(
                    { !it.displayName.firstOrNull().let { ch -> ch != null && ch.isLetter() } },
                    { it.displayName.lowercase() }
                )
            )
        }

    fun recordingsDir(): File = com.example.audio.CallRecordingStorage.tempRecordingsDir(context)

    fun recordingsPublicFolderLabel(): String =
        com.example.audio.CallRecordingStorage.publicFolderDisplayLabel()

    suspend fun exportRecordingToPublicStorage(sourceFile: File): String? {
        return com.example.audio.CallRecordingStorage.exportToPublicRecordings(context, sourceFile)
    }

    suspend fun listRecordings(activeRecordingPaths: Set<String> = emptySet()): List<RecordingItem> {
        return com.example.audio.CallRecordingStorage.listRecordings(context, activeRecordingPaths)
    }

    suspend fun deleteRecording(filePath: String) {
        com.example.audio.CallRecordingStorage.deleteRecording(context, filePath)
    }

    private fun SipAccountEntity.toDomain(): SipAccount {
        return SipAccount(
            id = id,
            accountName = accountName,
            displayName = displayName,
            username = username,
            authUsername = authUsername,
            domain = domain,
            port = port,
            transport = runCatching { SipTransport.valueOf(transport) }.getOrDefault(SipTransport.UDP),
            outboundProxy = outboundProxy,
            registrationExpirySec = registrationExpirySec,
            stunServer = stunServer,
            turnServer = turnServer,
            turnUsername = turnUsername,
            audioCodecs = audioCodecsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
            videoCodecs = videoCodecsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
            balanceApiUrl = balanceApiUrl,
            balanceCurrency = balanceCurrency,
            isEnabled = isEnabled,
            isDefaultOutgoing = isDefaultOutgoing,
            hasPassword = hasPassword,
            hasTurnCredential = hasTurnCredential,
            createdAtMs = createdAtMs
        )
    }

    private fun SipAccount.toEntity(): SipAccountEntity {
        return SipAccountEntity(
            id = id,
            accountName = accountName,
            displayName = displayName,
            username = username,
            authUsername = authUsername,
            domain = domain,
            port = port,
            transport = transport.name,
            outboundProxy = outboundProxy,
            registrationExpirySec = registrationExpirySec,
            stunServer = stunServer,
            turnServer = turnServer,
            turnUsername = turnUsername,
            audioCodecsCsv = audioCodecs.joinToString(","),
            videoCodecsCsv = videoCodecs.joinToString(","),
            balanceApiUrl = balanceApiUrl,
            balanceCurrency = balanceCurrency,
            isEnabled = isEnabled,
            isDefaultOutgoing = isDefaultOutgoing,
            hasPassword = hasPassword,
            hasTurnCredential = hasTurnCredential,
            createdAtMs = createdAtMs
        )
    }

    private fun CallHistoryEntity.toDomain(): CallHistoryItem {
        return CallHistoryItem(
            id = id,
            accountId = accountId,
            accountName = accountName,
            remoteNumberOrUri = remoteNumberOrUri,
            remoteDisplayName = remoteDisplayName,
            direction = runCatching { CallDirection.valueOf(direction) }.getOrDefault(CallDirection.OUTGOING),
            outcome = runCatching { CallOutcome.valueOf(outcome) }.getOrDefault(CallOutcome.ANSWERED),
            isVideoCall = isVideoCall,
            timestampMs = timestampMs,
            durationSec = durationSec
        )
    }
}
