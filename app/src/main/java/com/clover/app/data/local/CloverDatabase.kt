package com.clover.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        MilestoneEntity::class,
        CalendarEventEntity::class,
        ListItemEntity::class,
        DateIdeaEntity::class,
        ActivityNotificationEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class CloverDatabase : RoomDatabase() {
    abstract fun milestoneDao(): MilestoneDao
    abstract fun calendarEventDao(): CalendarEventDao
    abstract fun listItemDao(): ListItemDao
    abstract fun dateIdeaDao(): DateIdeaDao
    abstract fun activityNotificationDao(): ActivityNotificationDao

    companion object {
        @Volatile
        private var INSTANCE: CloverDatabase? = null

        fun getInstance(context: Context): CloverDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CloverDatabase::class.java,
                    "clover.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
