package com.example.temupikmin.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(indices = [Index(value = ["participant", "timestamp"])])
data class GpsCheckIn(
    @PrimaryKey val id: String,
    val participant: String,
    val timestamp: Long,
    val latitude: Double,
    val longitude: Double
)

@Dao
interface GpsCheckInDao {
    @Insert
    suspend fun insert(checkIn: GpsCheckIn)

    @Query("SELECT * FROM GpsCheckIn WHERE participant = :participant ORDER BY timestamp, id LIMIT 100")
    suspend fun pending(participant: String): List<GpsCheckIn>

    @Query("DELETE FROM GpsCheckIn WHERE id IN (:ids)")
    suspend fun acknowledge(ids: List<String>)
}
