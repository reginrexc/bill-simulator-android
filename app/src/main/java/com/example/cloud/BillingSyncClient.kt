package com.example.cloud

import com.example.data.Billing
import com.example.ui.theme.ThemeProfile
import kotlinx.coroutines.flow.Flow

interface BillingSyncClient {
    fun observeBillings(userId: String): Flow<List<FirestoreBilling>>
    fun observePreferences(userId: String): Flow<FirestoreUserPreferences?>
    suspend fun pushBilling(userId: String, billing: Billing): Result<Unit>
    suspend fun pushPreferences(
        userId: String,
        readingCycleDate: Int,
        themeProfile: ThemeProfile,
        createOnlyIfMissing: Boolean = false
    ): Result<Unit>
}
