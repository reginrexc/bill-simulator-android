package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.cloud.BillingSyncClient
import com.example.cloud.FirestoreBilling
import com.example.cloud.FirestoreUserPreferences
import com.example.data.AppDatabase
import com.example.data.Billing
import com.example.data.BillingRepository
import com.example.ui.theme.ThemeProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BillingViewModelSyncTest {

    private class FakeBillingSyncClient : BillingSyncClient {
        val cloudBillings = MutableStateFlow<List<FirestoreBilling>>(emptyList())
        val cloudPrefs = MutableStateFlow<FirestoreUserPreferences?>(null)
        val failingRemoteIds = mutableSetOf<String>()
        var failAllPushes: Boolean = false

        override fun observeBillings(userId: String): Flow<List<FirestoreBilling>> = cloudBillings.asStateFlow()

        override fun observePreferences(userId: String): Flow<FirestoreUserPreferences?> = cloudPrefs.asStateFlow()

        override suspend fun pushBilling(userId: String, billing: Billing): Result<Unit> {
            return if (failAllPushes || billing.remoteId in failingRemoteIds) {
                Result.failure(IllegalStateException("Simulated network error for ${billing.remoteId}"))
            } else {
                Result.success(Unit)
            }
        }

        override suspend fun pushPreferences(
            userId: String,
            readingCycleDate: Int,
            themeProfile: ThemeProfile,
            createOnlyIfMissing: Boolean
        ): Result<Unit> = Result.success(Unit)
    }

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: BillingRepository
    private lateinit var fakeSyncClient: FakeBillingSyncClient
    private lateinit var viewModel: BillingViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = BillingRepository(db.billingDao())
        fakeSyncClient = FakeBillingSyncClient()
        val prefs = context.getSharedPreferences("sync_test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        viewModel = BillingViewModel(repository, fakeSyncClient, prefs)
    }

    @After
    fun tearDown() {
        runBlocking { viewModel.stopCloudSync() }
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun startCloudSync_whenPendingUploadFails_reportsPartialStateAndRetriesCleanly() = runBlocking {
        repository.insertAndReturn(
            Billing(
                month = "Oct",
                year = 2026,
                readingDay = 30,
                prevKwh = 100.0,
                currentKwh = 180.0,
                totalAmount = 1000.0,
                remoteId = "bill_ok",
                syncedToCloud = false
            )
        )
        repository.insertAndReturn(
            Billing(
                month = "Nov",
                year = 2026,
                readingDay = 26,
                prevKwh = 180.0,
                currentKwh = 230.0,
                totalAmount = 700.0,
                remoteId = "bill_fail",
                syncedToCloud = false
            )
        )

        fakeSyncClient.failingRemoteIds.add("bill_fail")
        fakeSyncClient.cloudBillings.value = listOf(
            FirestoreBilling(
                id = "bill_ok",
                userId = "user_1",
                month = "Oct",
                year = 2026L,
                readingDay = 30L,
                prevKwh = 100.0,
                currentKwh = 180.0,
                totalAmount = 1000.0
            )
        )

        viewModel.startCloudSync("user_1", "test@example.com")

        val stateAfterPartial = withTimeout(5_000) {
            viewModel.syncState.first { it is SyncState.Partial }
        }
        val partial = stateAfterPartial as SyncState.Partial
        assertEquals(1, partial.cloudCount)
        assertEquals(1, partial.pendingCount)
        assertEquals(1, partial.failedCount)

        // Recover network and retry pending uploads
        fakeSyncClient.failingRemoteIds.clear()
        viewModel.retryPendingSync()

        val stateAfterRetry = withTimeout(5_000) {
            viewModel.syncState.first { it is SyncState.Synced }
        }
        assertTrue(stateAfterRetry is SyncState.Synced)
        assertEquals(0, repository.getPendingSyncForUser("user_1").size)
    }

    @Test
    fun addBilling_whenUploadFailsMidSession_transitionsSyncStateToPartial() = runBlocking {
        fakeSyncClient.cloudBillings.value = emptyList()
        viewModel.startCloudSync("user_1", "test@example.com")
        val initialSynced = withTimeout(5_000) {
            viewModel.syncState.first { it is SyncState.Synced }
        }
        assertTrue(initialSynced is SyncState.Synced)

        fakeSyncClient.failAllPushes = true
        viewModel.addBilling(
            month = "Dec",
            year = 2026,
            readingDay = 28,
            prevKwh = 230.0,
            currentKwh = 300.0,
            totalAmount = 950.0
        )

        val state = withTimeout(5_000) {
            viewModel.syncState.first { it is SyncState.Partial }
        }
        assertEquals(1, (state as SyncState.Partial).pendingCount)
    }
}
