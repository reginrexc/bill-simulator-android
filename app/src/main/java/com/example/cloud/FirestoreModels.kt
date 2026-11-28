package com.example.cloud

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class FirestoreBilling(
    @DocumentId val id: String = "",
    val userId: String = "",
    val month: String = "Jan",
    val year: Long = 2026L,
    val readingDay: Long = 1L,
    val prevKwh: Double = 0.0,
    val currentKwh: Double = 0.0,
    val totalAmount: Double = 0.0,
    val clientTimestamp: Long = 0L,
    val voided: Boolean = false,
    val reversal: Boolean = false,
    val reversedBillingId: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FirestoreUserPreferences(
    @DocumentId val id: String = "",
    val userId: String = "",
    val readingCycleDate: Long = 1L,
    val themeProfile: String = "PROFESSIONAL",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
