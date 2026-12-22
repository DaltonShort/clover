package com.clover.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        MilestoneEntity::class,
        CalendarEventEntity::class,
        ListItemEntity::class,
        DateIdeaEntity::class,
        ActivityNotificationEntity::class
    ],
    version = 2,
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

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE date_ideas ADD COLUMN imageUrl TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): CloverDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CloverDatabase::class.java,
                    "clover.db"
                ).addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
