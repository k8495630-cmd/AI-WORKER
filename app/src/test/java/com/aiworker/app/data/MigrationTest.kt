package com.aiworker.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v2.0 (DB v1) ka data v3.0 (DB v2) aur v4.0 (DB v3) migration ke baad bacha rehna chahiye. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class MigrationTest {

    @Test fun migrate1To2KeepsOldDataAndAddsAgentTables() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-test.db"
        ctx.deleteDatabase(name)
        val file = ctx.getDatabasePath(name).apply { parentFile?.mkdirs() }

        // v1 schema exactly as Room generated it for v2.0
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `chat_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `text` TEXT NOT NULL, `fromUser` INTEGER NOT NULL, `time` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `task_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `detail` TEXT NOT NULL, `status` TEXT NOT NULL, `time` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `scheduled_tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `message` TEXT NOT NULL, `firstRunAt` INTEGER NOT NULL, `repeat` TEXT NOT NULL, `workName` TEXT NOT NULL, `active` INTEGER NOT NULL)")
            db.execSQL("INSERT INTO chat_messages (text, fromUser, time) VALUES ('namaste', 1, 1000)")
            db.execSQL("INSERT INTO scheduled_tasks (title, message, firstRunAt, repeat, workName, active) VALUES ('Paani', 'paani piyo', 2000, 'DAILY', 'w1', 1)")
            db.version = 1
        }

        val room = Room.databaseBuilder(ctx, AppDatabase::class.java, name)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        val sdb = room.openHelper.writableDatabase // migration + Room schema validation here
        assertEquals(3, sdb.version)
        sdb.query("SELECT text FROM chat_messages").use { c -> c.moveToFirst(); assertEquals("namaste", c.getString(0)) }
        sdb.query("SELECT conversationId FROM chat_messages").use { c -> c.moveToFirst(); assertEquals(1L, c.getLong(0)) }
        sdb.query("SELECT COUNT(*) FROM scheduled_tasks").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        sdb.execSQL("INSERT INTO agent_tasks (goal, status, createdAt, updatedAt, stepCount, activeMillis, currentUrl, currentActivity, resultText, errorText, pendingJson, pendingReason, memorySuggestion, consecutiveFailures) VALUES ('g', 'QUEUED', 0, 0, 0, 0, '', '', '', '', '', '', '', 0)")
        sdb.query("SELECT COUNT(*) FROM agent_tasks").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        room.close()
    }
}
