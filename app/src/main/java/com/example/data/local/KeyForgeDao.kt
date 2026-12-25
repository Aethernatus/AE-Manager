package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface KeystoreDao {
    @Query("SELECT * FROM keystores ORDER BY createdAtMillis DESC")
    fun getAllKeystores(): Flow<List<KeystoreRecord>>

    @Query("SELECT * FROM keystores ORDER BY createdAtMillis DESC")
    suspend fun getAllKeystoresOnce(): List<KeystoreRecord>

    @Query("SELECT * FROM keystores WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): KeystoreRecord?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: KeystoreRecord): Long

    @Query("DELETE FROM keystores WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface OperationLogDao {
    @Query("SELECT * FROM operation_logs ORDER BY timestampMillis DESC")
    fun getAllLogs(): Flow<List<OperationLog>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: OperationLog): Long

    @Query("DELETE FROM operation_logs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM operation_logs")
    suspend fun clearAll()
}
