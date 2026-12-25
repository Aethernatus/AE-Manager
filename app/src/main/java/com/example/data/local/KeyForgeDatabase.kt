package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [KeystoreRecord::class, OperationLog::class],
    version = 1,
    exportSchema = false
)
abstract class KeyForgeDatabase : RoomDatabase() {
    abstract fun keystoreDao(): KeystoreDao
    abstract fun operationLogDao(): OperationLogDao

    companion object {
        @Volatile
        private var INSTANCE: KeyForgeDatabase? = null

        fun getInstance(context: Context): KeyForgeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    KeyForgeDatabase::class.java,
                    "keyforge_studio.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
