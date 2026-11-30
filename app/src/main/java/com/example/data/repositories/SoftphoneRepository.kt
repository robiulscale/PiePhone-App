package com.example.data.repositories

import android.content.Context
import android.provider.ContactsContract
import com.example.core.model.CallDirection
import com.example.core.model.CallHistoryItem
import com.example.core.model.CallOutcome
import com.example.core.model.DeviceContact
import com.example.core.model.RecordingItem
import com.example.core.model.SipAccount
import com.example.core.model.SipTransport
import com.example.core.model.SoftphoneSettings
import com.example.core.security.KeystoreSecretStore
import com.example.data.database.CallHistoryEntity
import com.example.data.database.FavoriteContactEntity
import com.example.data.database.SettingsDataStore
import com.example.data.database.SipAccountEntity
import com.example.data.database.SoftphoneDao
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
                    val num = if (numIdx >= 0) c.getString(numIdx).orEmpty().trim() else ""
                    if (id.isBlank() || num.isBlank()) continue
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

    suspend fun exportRecordingToPublicStorage(sourceFile: File): String? {
        return com.example.audio.CallRecordingStorage.exportToPublicRecordings(context, sourceFile)
    }

    suspend fun listRecordings(): List<RecordingItem> {
        return com.example.audio.CallRecordingStorage.listRecordings(context)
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
