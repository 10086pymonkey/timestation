package com.personal.timestation.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        TagEntity::class,
        TaskEntity::class,
        TaskVersionEntity::class,
        RecurrenceRuleEntity::class,
        TaskOccurrenceEntity::class,
        CompletionRecordEntity::class,
        FocusSessionEntity::class,
        FocusSegmentEntity::class,
        TimerCheckpointEntity::class,
        ReminderEntity::class,
        HolidayDayEntity::class,
        AppSettingEntity::class,
        OccurrenceOverrideEntity::class,
        CheckInEntity::class,
        ListPositionEntity::class,
    ],
    version = 7,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun completionDao(): CompletionDao
    abstract fun tagDao(): TagDao
    abstract fun focusDao(): FocusDao
    abstract fun timerCheckpointDao(): TimerCheckpointDao
    abstract fun reminderDao(): ReminderDao
    abstract fun holidayDao(): HolidayDao
    abstract fun settingsDao(): SettingsDao
    abstract fun checkInDao(): CheckInDao
    abstract fun listOrderDao(): ListOrderDao

    companion object {
        const val NAME = "timestation-v7.db"

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .build()
    }
}
