package com.example.temupikmin.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [LocationPoint::class, MoodEntry::class, GpsCheckIn::class],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun locationPointDao(): LocationPointDao
    abstract fun moodEntryDao(): MoodEntryDao
    abstract fun gpsCheckInDao(): GpsCheckInDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        private val ADD_GPS_CHECK_INS = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE GpsCheckIn (
                        id TEXT NOT NULL PRIMARY KEY,
                        participant TEXT NOT NULL,
                        timestamp INTEGER NOT NULL,
                        latitude REAL NOT NULL,
                        longitude REAL NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX index_GpsCheckIn_participant_timestamp ON GpsCheckIn (participant, timestamp)")
            }
        }

        private val ADD_MOOD_ANSWERED_AT = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE MoodEntry ADD COLUMN answeredAt INTEGER")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "temupikmin_db"
                ).addMigrations(ADD_GPS_CHECK_INS, ADD_MOOD_ANSWERED_AT).build().also { INSTANCE = it }
            }
        }
    }
}
