package com.example.cloud

import android.content.Context
import com.example.R
import com.example.data.Billing
import com.example.ui.theme.ThemeProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class FirestoreSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) : BillingSyncClient {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun sanitizeDocId(rawId: String): String {
        val cleaned = rawId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        return if (cleaned.isBlank()) UUID.randomUUID().toString() else cleaned.take(128)
    }

    override fun observeBillings(userId: String): Flow<List<FirestoreBilling>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed; refusing cross-user query." }
        val path = "users/$uid/billings"
        emitAll(
            db.collection("users").document(uid).collection("billings")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FirestoreBilling::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override fun observePreferences(userId: String): Flow<FirestoreUserPreferences?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed; refusing cross-user query." }
        val path = "users/$uid/settings/preferences"
        emitAll(
            db.collection("users").document(uid)
                .collection("settings").document("preferences")
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            FirestoreUserPreferences::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    override suspend fun pushBilling(userId: String, billing: Billing): Result<Unit> {
        val docId = sanitizeDocId(billing.remoteId)
        val docPath = "users/$userId/billings/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }

            if (!billing.isReversal && (billing.currentKwh <= billing.prevKwh || billing.totalAmount < 0.0)) {
                return Result.failure(IllegalArgumentException("Invalid meter readings or negative amount"))
            }

            val docRef = db.collection("users").document(uid).collection("billings").document(docId)
            val snapshot = docRef.get().await()

            if (!snapshot.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "month" to billing.month,
                    "year" to billing.year.coerceIn(1970, 2100),
                    "readingDay" to billing.readingDay.coerceIn(1, 31),
                    "prevKwh" to billing.prevKwh.coerceAtLeast(0.0),
                    "currentKwh" to billing.currentKwh.coerceAtLeast(0.0),
                    "totalAmount" to billing.totalAmount,
                    "clientTimestamp" to billing.timestamp.coerceAtLeast(0L),
                    "voided" to billing.isVoided,
                    "reversal" to billing.isReversal,
                    "reversedBillingId" to billing.reversedBillingRemoteId?.let { sanitizeDocId(it) },
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            } else {
                val remoteVoided = snapshot.getBoolean("voided") ?: false
                val remoteReversal = snapshot.getBoolean("reversal") ?: false
                if (!remoteVoided && !remoteReversal) {
                    if (billing.isVoided) {
                        docRef.update(
                            mapOf(
                                "voided" to true,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    } else {
                        docRef.update(
                            mapOf(
                                "month" to billing.month,
                                "year" to billing.year.coerceIn(1970, 2100),
                                "readingDay" to billing.readingDay.coerceIn(1, 31),
                                "prevKwh" to billing.prevKwh.coerceAtLeast(0.0),
                                "currentKwh" to billing.currentKwh.coerceAtLeast(0.0),
                                "totalAmount" to billing.totalAmount,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun pushPreferences(
        userId: String,
        readingCycleDate: Int,
        themeProfile: ThemeProfile,
        createOnlyIfMissing: Boolean
    ): Result<Unit> {
        val docPath = "users/$userId/settings/preferences"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            val safeDay = readingCycleDate.coerceIn(1, 31)
            val docRef = db.collection("users").document(uid)
                .collection("settings").document("preferences")
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "readingCycleDate" to safeDay,
                        "themeProfile" to themeProfile.name,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else if (!createOnlyIfMissing) {
                docRef.update(
                    mapOf(
                        "readingCycleDate" to safeDay,
                        "themeProfile" to themeProfile.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }
}
