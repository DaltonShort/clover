package com.clover.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MilestoneDao {
    @Query("SELECT * FROM milestones WHERE deleted = 0 ORDER BY targetDate ASC")
    fun observeActive(): Flow<List<MilestoneEntity>>

    @Query("SELECT * FROM milestones")
    suspend fun getAll(): List<MilestoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: MilestoneEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MilestoneEntity>)
}

@Dao
interface CalendarEventDao {
    @Query("SELECT * FROM calendar_events WHERE deleted = 0 ORDER BY eventDate ASC, eventTime ASC")
    fun observeActive(): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_events")
    suspend fun getAll(): List<CalendarEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: CalendarEventEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<CalendarEventEntity>)
}

@Dao
interface ListItemDao {
    @Query("SELECT * FROM list_items WHERE deleted = 0 ORDER BY checked ASC, updatedAt DESC")
    fun observeActive(): Flow<List<ListItemEntity>>

    @Query("SELECT * FROM list_items")
    suspend fun getAll(): List<ListItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ListItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ListItemEntity>)
}

@Dao
interface DateIdeaDao {
    @Query("SELECT * FROM date_ideas WHERE deleted = 0 ORDER BY updatedAt DESC")
    fun observeActive(): Flow<List<DateIdeaEntity>>

    @Query("SELECT * FROM date_ideas")
    suspend fun getAll(): List<DateIdeaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: DateIdeaEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<DateIdeaEntity>)
}

@Dao
interface ActivityNotificationDao {
    @Query("SELECT * FROM activity_notifications WHERE deleted = 0 ORDER BY createdAt DESC LIMIT 50")
    fun observeActive(): Flow<List<ActivityNotificationEntity>>

    @Query("SELECT * FROM activity_notifications")
    suspend fun getAll(): List<ActivityNotificationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ActivityNotificationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ActivityNotificationEntity>)
}
