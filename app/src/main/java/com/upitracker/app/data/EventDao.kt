package com.upitracker.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface EventDao {
    @Insert
    suspend fun insert(event: EventEntity): Long

    @Update
    suspend fun update(event: EventEntity)

    @Query("SELECT * FROM event WHERE id = :id")
    suspend fun get(id: Long): EventEntity?

    @Query("SELECT * FROM event WHERE id = :id")
    fun observe(id: Long): Flow<EventEntity?>

    @Query("SELECT * FROM event WHERE source = 'LIVE' AND endMillis IS NULL LIMIT 1")
    suspend fun live(): EventEntity?

    @Query("SELECT * FROM event WHERE source = 'LIVE' AND endMillis IS NULL LIMIT 1")
    fun observeLive(): Flow<EventEntity?>

    @Query("SELECT * FROM event WHERE hidden = 0 ORDER BY startMillis DESC")
    fun observeAll(): Flow<List<EventEntity>>

    @Query("SELECT * FROM event WHERE hidden = 0")
    suspend fun all(): List<EventEntity>

    @Query("SELECT * FROM event WHERE calendarKey = :key")
    suspend fun byKey(key: String): EventEntity?

    /** Calendar and yearly-date events (the ones a sync owns) overlapping [from, to). */
    @Query("SELECT * FROM event WHERE source IN ('CALENDAR', 'YEARLY') AND startMillis < :to AND endMillis > :from")
    suspend fun syncedBetween(from: Long, to: Long): List<EventEntity>

    @Query("DELETE FROM event WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT id FROM event WHERE countsTowardBudget = 0")
    fun observeOutOfBudget(): Flow<List<Long>>

    @Query("SELECT id FROM event WHERE countsTowardBudget = 0")
    suspend fun outOfBudget(): List<Long>

    @Insert
    suspend fun insertYearly(date: YearlyDateEntity): Long

    @Delete
    suspend fun deleteYearly(date: YearlyDateEntity)

    @Query("SELECT * FROM yearly_date ORDER BY month, day")
    fun observeYearly(): Flow<List<YearlyDateEntity>>

    @Query("SELECT * FROM yearly_date")
    suspend fun yearly(): List<YearlyDateEntity>

    @Query("SELECT * FROM event WHERE calendarKey LIKE :prefix || '%'")
    suspend fun byKeyPrefix(prefix: String): List<EventEntity>
}
