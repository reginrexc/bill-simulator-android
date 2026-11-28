package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.cloud.FirestoreBilling
import com.example.data.AppDatabase
import com.example.data.Billing
import com.example.data.BillingRepository
import com.google.firebase.Timestamp
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppDatabaseMigrationAndDaoTest {

    private lateinit var context: Context
    private val openedDbs = mutableListOf<AppDatabase>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        openedDbs.forEach { it.close() }
        openedDbs.clear()
    }

    private fun createRawSqliteDb(name: String, version: Int, onCreateSql: (SupportSQLiteDatabase) -> Unit) {
        context.deleteDatabase(name)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(version) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        onCreateSql(db)
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        helper.writableDatabase.close()
        helper.close()
    }

    @Test
    fun migration1To2And2To3_preservesRowsAndClampsReadingDays() = runBlocking {
        val dbName = "migration_1_to_3_test.db"
        context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            .edit()
            .putInt("reading_cycle", 31)
            .commit()

        createRawSqliteDb(dbName, 1) { db ->
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS billing (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    month TEXT NOT NULL,
                    year INTEGER NOT NULL,
                    prevKwh REAL NOT NULL,
                    currentKwh REAL NOT NULL,
                    totalAmount REAL NOT NULL,
                    timestamp INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("INSERT INTO billing (id, month, year, prevKwh, currentKwh, totalAmount, timestamp) VALUES (1, 'Feb', 2024, 100.0, 200.0, 1200.0, 1000)")
            db.execSQL("INSERT INTO billing (id, month, year, prevKwh, currentKwh, totalAmount, timestamp) VALUES (2, 'Feb', 2026, 200.0, 300.0, 1300.0, 2000)")
            db.execSQL("INSERT INTO billing (id, month, year, prevKwh, currentKwh, totalAmount, timestamp) VALUES (3, 'Apr', 2026, 300.0, 400.0, 1400.0, 3000)")
        }

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.createMigration1To2(context), AppDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        openedDbs.add(migratedDb)

        val rows = migratedDb.billingDao().getAllBillingsOnce().sortedBy { it.id }
        assertEquals(3, rows.size)

        assertEquals(29, rows[0].readingDay)
        assertEquals(28, rows[1].readingDay)
        assertEquals(30, rows[2].readingDay)

        rows.forEach { row ->
            assertFalse(row.isVoided)
            assertFalse(row.isReversal)
            assertFalse(row.syncedToCloud)
            assertEquals("bill_${row.id}_${row.timestamp}", row.remoteId)
            assertEquals(row.timestamp, row.updatedAtMillis)
        }
    }

    @Test
    fun voidBillingWithReversal_marksOriginalVoidedAndInsertsNegativeReversalAtomically() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        openedDbs.add(db)
        val dao = db.billingDao()

        val id = dao.insertBilling(
            Billing(
                month = "Oct",
                year = 2026,
                readingDay = 30,
                prevKwh = 100.0,
                currentKwh = 189.0,
                totalAmount = 1244.65,
                remoteId = "bill_oct_2026",
                syncedToCloud = true
            )
        ).toInt()

        val result = dao.voidBillingWithReversal(id, syncOwnerUid = "user_1")
        assertNotNull(result)
        val (voidedOriginal, reversal) = result!!

        assertTrue(voidedOriginal.isVoided)
        assertFalse(voidedOriginal.syncedToCloud)
        assertEquals("bill_oct_2026", voidedOriginal.remoteId)

        assertTrue(reversal.isReversal)
        assertFalse(reversal.isVoided)
        assertEquals(-1244.65, reversal.totalAmount, 0.001)
        assertEquals("bill_oct_2026", reversal.reversedBillingRemoteId)
        assertEquals("user_1", reversal.syncOwnerUid)
        assertFalse(reversal.syncedToCloud)

        // Second void attempt on an already-voided bill must safely no-op
        assertNull(dao.voidBillingWithReversal(id, syncOwnerUid = "user_1"))
        assertEquals(2, dao.getAllBillingsOnce().size)
    }

    @Test
    fun upsertFromCloud_preservesUnsyncedLocalEditsAndImportsNewCloudBills() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        openedDbs.add(db)
        val dao = db.billingDao()
        val repository = BillingRepository(dao)

        // Unsynced local edit must NOT be overwritten by remote snapshot
        dao.insertBilling(
            Billing(
                month = "Nov",
                year = 2026,
                readingDay = 26,
                prevKwh = 200.0,
                currentKwh = 260.0,
                totalAmount = 900.0,
                remoteId = "remote_unsynced",
                syncOwnerUid = "uid_1",
                syncedToCloud = false
            )
        )
        // Already-synced local record SHOULD receive cloud updates
        dao.insertBilling(
            Billing(
                month = "Oct",
                year = 2026,
                readingDay = 30,
                prevKwh = 100.0,
                currentKwh = 200.0,
                totalAmount = 1000.0,
                remoteId = "remote_synced",
                syncOwnerUid = "uid_1",
                syncedToCloud = true
            )
        )

        val remoteRecords = listOf(
            FirestoreBilling(
                id = "remote_unsynced",
                userId = "uid_1",
                month = "Nov",
                year = 2026L,
                readingDay = 26L,
                prevKwh = 200.0,
                currentKwh = 250.0,
                totalAmount = 700.0,
                clientTimestamp = 1000L,
                updatedAt = Timestamp(Date(2000L))
            ),
            FirestoreBilling(
                id = "remote_synced",
                userId = "uid_1",
                month = "Oct",
                year = 2026L,
                readingDay = 30L,
                prevKwh = 100.0,
                currentKwh = 200.0,
                totalAmount = 1150.0,
                clientTimestamp = 1000L,
                updatedAt = Timestamp(Date(3000L))
            ),
            FirestoreBilling(
                id = "remote_new",
                userId = "uid_1",
                month = "Sep",
                year = 2026L,
                readingDay = 30L,
                prevKwh = 50.0,
                currentKwh = 100.0,
                totalAmount = 650.0,
                clientTimestamp = 500L,
                updatedAt = Timestamp(Date(4000L))
            )
        )

        repository.upsertFromCloud("uid_1", remoteRecords)

        val unsyncedLocal = dao.getByRemoteId("remote_unsynced")!!
        assertEquals(900.0, unsyncedLocal.totalAmount, 0.001)
        assertFalse(unsyncedLocal.syncedToCloud)

        val updatedSynced = dao.getByRemoteId("remote_synced")!!
        assertEquals(1150.0, updatedSynced.totalAmount, 0.001)
        assertTrue(updatedSynced.syncedToCloud)

        val importedNew = dao.getByRemoteId("remote_new")!!
        assertEquals("Sep", importedNew.month)
        assertEquals(650.0, importedNew.totalAmount, 0.001)
        assertTrue(importedNew.syncedToCloud)
    }
}
