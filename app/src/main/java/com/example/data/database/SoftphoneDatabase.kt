package com.example.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SipAccountEntity::class,
        CallHistoryEntity::class,
        FavoriteContactEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class SoftphoneDatabase : RoomDatabase() {
    abstract fun softphoneDao(): SoftphoneDao

    companion object {
        @Volatile
        private var INSTANCE: SoftphoneDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE sip_accounts ADD COLUMN balanceApiUrl TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE sip_accounts ADD COLUMN balanceCurrency TEXT NOT NULL DEFAULT 'BDT'"
                )
            }
        }

        fun getInstance(context: Context): SoftphoneDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SoftphoneDatabase::class.java,
                    "mysoftphone.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
