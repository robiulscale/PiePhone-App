package com.example.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "sip_accounts")
data class SipAccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val accountName: String,
    val displayName: String,
    val username: String,
    val authUsername: String,
    val domain: String,
    val port: Int,
    val transport: String,
    val outboundProxy: String,
    val registrationExpirySec: Int,
    val stunServer: String,
    val turnServer: String,
    val turnUsername: String,
    val audioCodecsCsv: String,
    val videoCodecsCsv: String,
    val balanceApiUrl: String = "",
    val balanceCurrency: String = "BDT",
    val isEnabled: Boolean,
    val isDefaultOutgoing: Boolean,
    val hasPassword: Boolean,
    val hasTurnCredential: Boolean,
    val createdAtMs: Long
)

@Entity(tableName = "call_history")
data class CallHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val accountId: Long,
    val accountName: String,
    val remoteNumberOrUri: String,
    val remoteDisplayName: String,
    val direction: String,
    val outcome: String,
    val isVideoCall: Boolean,
    val timestampMs: Long,
    val durationSec: Int
)

@Entity(tableName = "favorite_contacts")
data class FavoriteContactEntity(
    @PrimaryKey val contactKey: String,
    val displayName: String,
    val primaryNumber: String
)
