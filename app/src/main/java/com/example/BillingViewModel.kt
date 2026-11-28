package com.example

import android.content.SharedPreferences
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cloud.BillingSyncClient
import com.example.data.Billing
import com.example.data.BillingRepository
import com.example.data.clampedReadingDay
import com.example.ui.theme.ThemeManager
import com.example.ui.theme.ThemeProfile
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface SyncState {
    data object LocalOnly : SyncState
    data class Syncing(val email: String?) : SyncState
    data class Synced(
        val email: String?,
        val cloudCount: Int,
        val lastSyncedMillis: Long? = null
    ) : SyncState
    data class Partial(
        val email: String?,
        val cloudCount: Int,
        val pendingCount: Int,
        val failedCount: Int,
        val lastError: String? = null
    ) : SyncState
    data class Error(val message: String) : SyncState
}

private data class UploadBatchResult(
    val attempted: Int,
    val succeeded: Int,
    val failed: Int,
    val lastError: String?
)

class BillingViewModel(
    private val repository: BillingRepository,
    private val syncRepository: BillingSyncClient,
    private val sharedPrefs: SharedPreferences
) : ViewModel() {

    private val activeUserIdFlow = MutableStateFlow<String?>(null)
    private var activeUserEmail: String? = null
    private var syncJob: Job? = null
    private var latestCloudCount: Int = 0
    private var hasObservedCloud: Boolean = false
    private var lastUploadFailures: Int = 0
    private var lastUploadError: String? = null

    val allBillings: StateFlow<List<Billing>> = combine(
        repository.allBillings,
        activeUserIdFlow
    ) { billings, uid ->
        if (uid == null) {
            billings
        } else {
            billings.filter { it.syncOwnerUid == null || it.syncOwnerUid == uid }
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    private val _syncState = MutableStateFlow<SyncState>(SyncState.LocalOnly)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    private suspend fun flushPendingUploads(uid: String): UploadBatchResult {
        val pendingLocal = repository.getPendingSyncForUser(uid)
        var succeeded = 0
        var failed = 0
        var lastErr: String? = null

        for (localBill in pendingLocal) {
            val pushResult = syncRepository.pushBilling(uid, localBill)
            if (pushResult.isSuccess) {
                repository.markSynced(localBill.remoteId, uid)
                succeeded++
            } else {
                failed++
                lastErr = pushResult.exceptionOrNull()?.localizedMessage ?: "Upload failed"
            }
        }
        lastUploadFailures = failed
        lastUploadError = lastErr
        return UploadBatchResult(
            attempted = pendingLocal.size,
            succeeded = succeeded,
            failed = failed,
            lastError = lastErr
        )
    }

    private suspend fun updateResolvedSyncState(uid: String) {
        if (activeUserIdFlow.value != uid) return
        val remainingPending = repository.getPendingSyncForUser(uid).size
        _syncState.value = if (remainingPending > 0) {
            SyncState.Partial(
                email = activeUserEmail,
                cloudCount = latestCloudCount,
                pendingCount = remainingPending,
                failedCount = maxOf(lastUploadFailures, remainingPending),
                lastError = lastUploadError
            )
        } else if (hasObservedCloud) {
            SyncState.Synced(
                email = activeUserEmail,
                cloudCount = latestCloudCount,
                lastSyncedMillis = System.currentTimeMillis()
            )
        } else {
            SyncState.Syncing(activeUserEmail)
        }
    }

    fun startCloudSync(uid: String, email: String?) {
        if (uid.isBlank()) return
        if (activeUserIdFlow.value == uid && syncJob?.isActive == true) return

        val previousJob = syncJob
        activeUserIdFlow.value = uid
        activeUserEmail = email
        latestCloudCount = 0
        hasObservedCloud = false
        lastUploadFailures = 0
        lastUploadError = null
        _syncState.value = SyncState.Syncing(email)

        syncJob = viewModelScope.launch {
            previousJob?.cancelAndJoin()
            try {
                // 1. Upload existing un-synced local Room records & initial preferences to user's Firestore
                flushPendingUploads(uid)
                syncRepository.pushPreferences(
                    userId = uid,
                    readingCycleDate = 1,
                    themeProfile = ThemeManager.currentTheme.value,
                    createOnlyIfMissing = true
                )

                // 2. Observe Firestore preferences in parallel
                launch {
                    syncRepository.observePreferences(uid)
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            Log.w(TAG, "Error observing cloud preferences", firestoreError ?: error)
                        }
                        .collect { remotePrefs ->
                            if (remotePrefs != null) {
                                ThemeManager.applyFromCloud(remotePrefs.themeProfile, sharedPrefs)
                            }
                        }
                }

                // 3. Observe Firestore billings stream (two-tier CancellationException unwrapping)
                syncRepository.observeBillings(uid)
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing cloud billings", rootError)
                        _syncState.value = SyncState.Error(rootError.message ?: "Cloud sync unavailable")
                    }
                    .collect { remoteBillings ->
                        repository.upsertFromCloud(uid, remoteBillings)
                        latestCloudCount = remoteBillings.size
                        hasObservedCloud = true
                        updateResolvedSyncState(uid)
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Cloud sync failed", e)
                _syncState.value = SyncState.Error(e.localizedMessage ?: "Cloud sync failed")
            }
        }
    }

    fun retryPendingSync() {
        val uid = activeUserIdFlow.value ?: return
        val email = activeUserEmail
        if (syncJob == null || syncJob?.isCancelled == true || _syncState.value is SyncState.Error) {
            syncJob = null
            startCloudSync(uid, email)
            return
        }
        viewModelScope.launch {
            _syncState.value = SyncState.Syncing(email)
            try {
                flushPendingUploads(uid)
                updateResolvedSyncState(uid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Retry pending sync failed", e)
                lastUploadError = e.localizedMessage ?: "Retry failed"
                updateResolvedSyncState(uid)
            }
        }
    }

    suspend fun stopCloudSync() {
        syncJob?.cancelAndJoin()
        syncJob = null
        activeUserIdFlow.value = null
        activeUserEmail = null
        latestCloudCount = 0
        hasObservedCloud = false
        lastUploadFailures = 0
        lastUploadError = null
        _syncState.value = SyncState.LocalOnly
    }

    fun updateBilling(billing: Billing) {
        if (billing.isVoided || billing.isReversal) return
        viewModelScope.launch {
            val uid = activeUserIdFlow.value
            repository.insertAndReturn(
                billing.copy(
                    readingDay = clampedReadingDay(billing.year, billing.month, billing.readingDay),
                    syncOwnerUid = uid ?: billing.syncOwnerUid,
                    syncedToCloud = false
                )
            )
            if (uid != null) {
                flushPendingUploads(uid)
                updateResolvedSyncState(uid)
            }
        }
    }

    fun addBilling(
        month: String,
        year: Int,
        readingDay: Int,
        prevKwh: Double,
        currentKwh: Double,
        totalAmount: Double
    ) {
        viewModelScope.launch {
            val uid = activeUserIdFlow.value
            repository.insertAndReturn(
                Billing(
                    month = month,
                    year = year,
                    readingDay = clampedReadingDay(year, month, readingDay),
                    prevKwh = prevKwh,
                    currentKwh = currentKwh,
                    totalAmount = totalAmount,
                    syncOwnerUid = uid,
                    syncedToCloud = false
                )
            )
            if (uid != null) {
                flushPendingUploads(uid)
                updateResolvedSyncState(uid)
            }
        }
    }

    fun voidBilling(billing: Billing) {
        viewModelScope.launch {
            val uid = activeUserIdFlow.value
            repository.voidBilling(billing, uid) ?: return@launch
            if (uid != null) {
                flushPendingUploads(uid)
                updateResolvedSyncState(uid)
            }
        }
    }

    fun onThemeChanged(profile: ThemeProfile) {
        val uid = activeUserIdFlow.value
        if (uid != null) {
            viewModelScope.launch {
                syncRepository.pushPreferences(uid, 1, profile)
            }
        }
    }

    private companion object {
        const val TAG = "BillingVM"
    }
}
