package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "billing")
data class Billing(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val month: String,
    val year: Int,
    val readingDay: Int = 1,
    val prevKwh: Double,
    val currentKwh: Double,
    val totalAmount: Double,
    val timestamp: Long = System.currentTimeMillis(),
    val isVoided: Boolean = false,
    val isReversal: Boolean = false,
    val reversedBillingRemoteId: String? = null,
    val remoteId: String = UUID.randomUUID().toString(),
    val syncOwnerUid: String? = null,
    val syncedToCloud: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis()
)
