package com.aiworker.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ChatMessageEntity::class, TaskHistoryEntity::class, ScheduledTaskEntity::class,
        AgentTaskEntity::class, AgentStepEntity::class, SavedResultEntity::class, MemoryPrefEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun chat(): ChatDao
    abstract fun history(): HistoryDao
    abstract fun schedule(): ScheduleDao
    abstract fun agent(): AgentDao

    companion object {
        const val NAME = "aiworker.db"

        /** v2.0 -> v3.0: purana data (chat, history, reminders) bachta hai, naye agent tables judte hain. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `agent_tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`goal` TEXT NOT NULL, `status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "`stepCount` INTEGER NOT NULL, `activeMillis` INTEGER NOT NULL, `currentUrl` TEXT NOT NULL, " +
                        "`currentActivity` TEXT NOT NULL, `resultText` TEXT NOT NULL, `errorText` TEXT NOT NULL, " +
                        "`pendingJson` TEXT NOT NULL, `pendingReason` TEXT NOT NULL, `memorySuggestion` TEXT NOT NULL, " +
                        "`consecutiveFailures` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `agent_steps` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`taskId` INTEGER NOT NULL, `stepIndex` INTEGER NOT NULL, `actionType` TEXT NOT NULL, " +
                        "`actionJson` TEXT NOT NULL, `description` TEXT NOT NULL, `outcome` TEXT NOT NULL, " +
                        "`observation` TEXT NOT NULL, `screenshotPath` TEXT NOT NULL, `url` TEXT NOT NULL, `time` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `saved_results` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`taskId` INTEGER NOT NULL, `title` TEXT NOT NULL, `content` TEXT NOT NULL, `data` TEXT NOT NULL, " +
                        "`time` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `memory_prefs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`text` TEXT NOT NULL, `time` INTEGER NOT NULL)"
                )
            }
        }

        @Volatile private var INSTANCE: AppDatabase? = null
        fun get(ctx: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(ctx.applicationContext, AppDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration()
                .build().also { INSTANCE = it }
        }
    }
}
