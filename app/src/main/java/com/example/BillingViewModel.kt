package com.example

import android.content.SharedPreferences
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cloud.FirestoreSyncRepository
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
    data class Synced(val email: String?, val cloudCount: Int) : SyncState
    data class Error(val message: String) : SyncState
}

class BillingViewModel(
    private val repository: BillingRepository,
    private val syncRepository: FirestoreSyncRepository,
    private val sharedPrefs: SharedPreferences
) : ViewModel() {

    private val activeUserIdFlow = MutableStateFlow<String?>(null)
    private var activeUserEmail: String? = null
    private var syncJob: Job? = null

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

    fun startCloudSync(uid: String, email: String?) {
        if (uid.isBlank()) return
        if (activeUserIdFlow.value == uid && syncJob?.isActive == true) return

        val previousJob = syncJob
        activeUserIdFlow.value = uid
        activeUserEmail = email
        _syncState.value = SyncState.Syncing(email)

        syncJob = viewModelScope.launch {
            previousJob?.cancelAndJoin()
            try {
                // 1. Upload existing un-synced local Room records & initial preferences to user's Firestore
                val pendingLocal = repository.getPendingSyncForUser(uid)
                for (localBill in pendingLocal) {
                    val pushResult = syncRepository.pushBilling(uid, localBill)
                    if (pushResult.isSuccess) {
                        repository.markSynced(localBill.remoteId, uid)
                    }
                }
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
                        _syncState.value = SyncState.Synced(activeUserEmail, remoteBillings.size)
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Cloud sync failed", e)
                _syncState.value = SyncState.Error(e.localizedMessage ?: "Cloud sync failed")
            }
        }
    }

    suspend fun stopCloudSync() {
        syncJob?.cancelAndJoin()
        syncJob = null
        activeUserIdFlow.value = null
        activeUserEmail = null
        _syncState.value = SyncState.LocalOnly
    }

    fun updateBilling(billing: Billing) {
        if (billing.isVoided || billing.isReversal) return
        viewModelScope.launch {
            val uid = activeUserIdFlow.value
            val saved = repository.insertAndReturn(
                billing.copy(
                    readingDay = clampedReadingDay(billing.year, billing.month, billing.readingDay),
                    syncOwnerUid = uid ?: billing.syncOwnerUid,
                    syncedToCloud = false
                )
            )
            if (uid != null) {
                val res = syncRepository.pushBilling(uid, saved)
                if (res.isSuccess) {
                    repository.markSynced(saved.remoteId, uid)
                }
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
            val saved = repository.insertAndReturn(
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
                val res = syncRepository.pushBilling(uid, saved)
                if (res.isSuccess) {
                    repository.markSynced(saved.remoteId, uid)
                }
            }
        }
    }

    fun voidBilling(billing: Billing) {
        viewModelScope.launch {
            val uid = activeUserIdFlow.value
            val pair = repository.voidBilling(billing, uid) ?: return@launch
            val (voidedOriginal, reversal) = pair
            if (uid != null) {
                val origRes = syncRepository.pushBilling(uid, voidedOriginal)
                if (origRes.isSuccess) {
                    repository.markSynced(voidedOriginal.remoteId, uid)
                }
                val revRes = syncRepository.pushBilling(uid, reversal)
                if (revRes.isSuccess) {
                    repository.markSynced(reversal.remoteId, uid)
                }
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
