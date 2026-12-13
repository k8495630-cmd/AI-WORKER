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
        AgentTaskEntity::class, AgentStepEntity::class, SavedResultEntity::class, MemoryPrefEntity::class,
        ConversationEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun chat(): ChatDao
    abstract fun history(): HistoryDao
    abstract fun schedule(): ScheduleDao
    abstract fun agent(): AgentDao
    abstract fun conversations(): ConversationDao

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

        /** Purani chat (v3) ka naam jab wo ek conversation ban jaati hai. */
        const val OLD_CHAT_TITLE = "पुरानी चैट (v3)"

        /**
         * v3.0 -> v4.0: chat history. Naya `conversations` table; purane saare sandesh
         * ek conversation (id 1, "पुरानी चैट") mein chale jaate hain. Kuch delete nahi hota.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `conversations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`title` TEXT NOT NULL, `pinned` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `conversationId` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `attachments` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'text'")
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `taskId` INTEGER NOT NULL DEFAULT 0")
                var count = 0L
                var minT = 0L
                var maxT = 0L
                db.query("SELECT COUNT(*), MIN(time), MAX(time) FROM chat_messages").use { c ->
                    if (c.moveToFirst()) { count = c.getLong(0); minT = c.getLong(1); maxT = c.getLong(2) }
                }
                if (count > 0) {
                    db.execSQL(
                        "INSERT INTO conversations (id, title, pinned, createdAt, updatedAt) VALUES (1, ?, 0, ?, ?)",
                        arrayOf<Any>(OLD_CHAT_TITLE, minT, maxT)
                    )
                    db.execSQL("UPDATE chat_messages SET conversationId = 1")
                }
            }
        }

        @Volatile private var INSTANCE: AppDatabase? = null
        fun get(ctx: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(ctx.applicationContext, AppDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .fallbackToDestructiveMigration()
                .build().also { INSTANCE = it }
        }
    }
}
