package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [Billing::class], version = 3, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun billingDao(): BillingDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun createMigration1To2(context: Context): Migration {
            val appContext = context.applicationContext
            return object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    val prefs = appContext.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                    val fallbackCycleDay = prefs.getInt("reading_cycle", 1).coerceIn(1, 31)
                    db.execSQL("ALTER TABLE billing ADD COLUMN readingDay INTEGER NOT NULL DEFAULT 1")
                    db.query("SELECT id, month, year FROM billing").use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getInt(0)
                            val month = cursor.getString(1) ?: "Jan"
                            val year = cursor.getInt(2)
                            val clampedDay = clampedReadingDay(year, month, fallbackCycleDay)
                            db.execSQL(
                                "UPDATE billing SET readingDay = ? WHERE id = ?",
                                arrayOf<Any>(clampedDay, id)
                            )
                        }
                    }
                }
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE billing ADD COLUMN isVoided INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE billing ADD COLUMN isReversal INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE billing ADD COLUMN reversedBillingRemoteId TEXT")
                db.execSQL("ALTER TABLE billing ADD COLUMN remoteId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE billing ADD COLUMN syncOwnerUid TEXT")
                db.execSQL("ALTER TABLE billing ADD COLUMN syncedToCloud INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE billing ADD COLUMN updatedAtMillis INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE billing SET remoteId = 'bill_' || id || '_' || timestamp WHERE remoteId = ''")
                db.execSQL("UPDATE billing SET updatedAtMillis = timestamp WHERE updatedAtMillis = 0")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "app_database"
                )
                    .addMigrations(createMigration1To2(context), MIGRATION_2_3)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
