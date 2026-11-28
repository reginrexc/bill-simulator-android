package com.example.data

import com.example.cloud.FirestoreBilling
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class BillingRepository(private val billingDao: BillingDao) {
    val allBillings: Flow<List<Billing>> = billingDao.getAllBillings()

    suspend fun insertAndReturn(billing: Billing): Billing {
        val safeRemoteId = billing.remoteId.ifBlank { UUID.randomUUID().toString() }
        val normalized = billing.copy(
            remoteId = safeRemoteId,
            updatedAtMillis = System.currentTimeMillis()
        )
        val rowId = billingDao.insertBilling(normalized).toInt()
        return if (normalized.id == 0) normalized.copy(id = rowId) else normalized
    }

    suspend fun voidBilling(billing: Billing, syncOwnerUid: String?): Pair<Billing, Billing>? {
        return billingDao.voidBillingWithReversal(billing.id, syncOwnerUid)
    }

    suspend fun getPendingSyncForUser(uid: String): List<Billing> {
        return billingDao.getPendingSyncForUser(uid)
    }

    suspend fun markSynced(remoteId: String, uid: String) {
        billingDao.markSynced(remoteId, uid)
    }

    suspend fun upsertFromCloud(uid: String, remoteBillings: List<FirestoreBilling>) {
        val toSave = mutableListOf<Billing>()
        for (remote in remoteBillings) {
            if (remote.id.isBlank()) continue
            val existing = billingDao.getByRemoteId(remote.id)
            if (existing == null) {
                toSave.add(
                    Billing(
                        month = remote.month,
                        year = remote.year.toInt(),
                        readingDay = clampedReadingDay(remote.year.toInt(), remote.month, remote.readingDay.toInt()),
                        prevKwh = remote.prevKwh,
                        currentKwh = remote.currentKwh,
                        totalAmount = remote.totalAmount,
                        timestamp = remote.clientTimestamp,
                        isVoided = remote.voided,
                        isReversal = remote.reversal,
                        reversedBillingRemoteId = remote.reversedBillingId,
                        remoteId = remote.id,
                        syncOwnerUid = uid,
                        syncedToCloud = true,
                        updatedAtMillis = remote.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                    )
                )
            } else if (existing.syncedToCloud) {
                toSave.add(
                    existing.copy(
                        month = remote.month,
                        year = remote.year.toInt(),
                        readingDay = clampedReadingDay(remote.year.toInt(), remote.month, remote.readingDay.toInt()),
                        prevKwh = remote.prevKwh,
                        currentKwh = remote.currentKwh,
                        totalAmount = remote.totalAmount,
                        isVoided = remote.voided,
                        isReversal = remote.reversal,
                        reversedBillingRemoteId = remote.reversedBillingId,
                        syncOwnerUid = uid,
                        syncedToCloud = true,
                        updatedAtMillis = remote.updatedAt?.toDate()?.time ?: existing.updatedAtMillis
                    )
                )
            }
        }
        if (toSave.isNotEmpty()) {
            billingDao.insertAll(toSave)
        }
    }
}
