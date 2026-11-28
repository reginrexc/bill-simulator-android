package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Dao
interface BillingDao {
    @Query("SELECT * FROM billing ORDER BY year DESC, timestamp DESC")
    fun getAllBillings(): Flow<List<Billing>>

    @Query("SELECT * FROM billing")
    suspend fun getAllBillingsOnce(): List<Billing>

    @Query("SELECT * FROM billing WHERE id = :id LIMIT 1")
    suspend fun getById(id: Int): Billing?

    @Query("SELECT * FROM billing WHERE remoteId = :remoteId LIMIT 1")
    suspend fun getByRemoteId(remoteId: String): Billing?

    @Query("SELECT * FROM billing WHERE syncedToCloud = 0 AND (syncOwnerUid IS NULL OR syncOwnerUid = :uid)")
    suspend fun getPendingSyncForUser(uid: String): List<Billing>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBilling(billing: Billing): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(billings: List<Billing>)

    @Query("UPDATE billing SET isVoided = 1, syncedToCloud = 0, updatedAtMillis = :updatedAt WHERE id = :id")
    suspend fun markVoided(id: Int, updatedAt: Long)

    @Query("UPDATE billing SET syncedToCloud = 1, syncOwnerUid = :uid WHERE remoteId = :remoteId")
    suspend fun markSynced(remoteId: String, uid: String)

    @Transaction
    suspend fun voidBillingWithReversal(id: Int, syncOwnerUid: String?): Pair<Billing, Billing>? {
        val original = getById(id) ?: return null
        if (original.isVoided || original.isReversal) return null
        val now = System.currentTimeMillis()
        val resolvedRemoteId = original.remoteId.ifBlank { "bill_${original.id}_${original.timestamp}" }
        if (original.remoteId.isBlank()) {
            insertBilling(original.copy(remoteId = resolvedRemoteId))
        }
        markVoided(original.id, now)
        val voidedOriginal = original.copy(
            remoteId = resolvedRemoteId,
            isVoided = true,
            syncedToCloud = false,
            updatedAtMillis = now
        )
        val reversal = Billing(
            month = original.month,
            year = original.year,
            readingDay = original.readingDay,
            prevKwh = original.prevKwh,
            currentKwh = original.currentKwh,
            totalAmount = -original.totalAmount,
            timestamp = now,
            isVoided = false,
            isReversal = true,
            reversedBillingRemoteId = resolvedRemoteId,
            remoteId = UUID.randomUUID().toString(),
            syncOwnerUid = syncOwnerUid,
            syncedToCloud = false,
            updatedAtMillis = now
        )
        val revRowId = insertBilling(reversal).toInt()
        return voidedOriginal to reversal.copy(id = revRowId)
    }
}
