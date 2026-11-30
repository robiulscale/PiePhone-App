package com.example.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SoftphoneDao {
    @Query("SELECT * FROM sip_accounts ORDER BY isDefaultOutgoing DESC, createdAtMs ASC")
    fun observeAccounts(): Flow<List<SipAccountEntity>>

    @Query("SELECT * FROM sip_accounts ORDER BY isDefaultOutgoing DESC, createdAtMs ASC")
    suspend fun getAccountsOnce(): List<SipAccountEntity>

    @Query("SELECT * FROM sip_accounts WHERE id = :id LIMIT 1")
    suspend fun getAccountById(id: Long): SipAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAccount(account: SipAccountEntity): Long

    @Update
    suspend fun updateAccount(account: SipAccountEntity)

    @Query("UPDATE sip_accounts SET isDefaultOutgoing = (id = :accountId)")
    suspend fun setDefaultAccount(accountId: Long)

    @Query("DELETE FROM sip_accounts WHERE id = :id")
    suspend fun deleteAccountById(id: Long)

    @Query("SELECT * FROM call_history ORDER BY timestampMs DESC")
    fun observeCallHistory(): Flow<List<CallHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCallHistory(entry: CallHistoryEntity): Long

    @Query("DELETE FROM call_history WHERE id = :id")
    suspend fun deleteCallHistoryById(id: Long)

    @Query("DELETE FROM call_history")
    suspend fun clearCallHistory()

    @Query("SELECT * FROM favorite_contacts ORDER BY displayName ASC")
    fun observeFavorites(): Flow<List<FavoriteContactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavorite(favorite: FavoriteContactEntity)

    @Query("DELETE FROM favorite_contacts WHERE contactKey = :contactKey")
    suspend fun deleteFavorite(contactKey: String)
}
