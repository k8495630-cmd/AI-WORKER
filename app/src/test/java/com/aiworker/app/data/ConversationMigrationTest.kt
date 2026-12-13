package com.aiworker.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v3.0 (DB v2) -> v4.0 (DB v3): purani saari chat ek conversation ("पुरानी चैट") ban jaati hai, kuch nahi mitta. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ConversationMigrationTest {

    private fun createV2(ctx: Context, name: String, withChat: Boolean) {
        ctx.deleteDatabase(name)
        val file = ctx.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `chat_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `text` TEXT NOT NULL, `fromUser` INTEGER NOT NULL, `time` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `task_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `detail` TEXT NOT NULL, `status` TEXT NOT NULL, `time` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `scheduled_tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `message` TEXT NOT NULL, `firstRunAt` INTEGER NOT NULL, `repeat` TEXT NOT NULL, `workName` TEXT NOT NULL, `active` INTEGER NOT NULL)")
            // v2 agent tables exactly as MIGRATION_1_2 creates them
            db.execSQL("CREATE TABLE IF NOT EXISTS `agent_tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`goal` TEXT NOT NULL, `status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "`stepCount` INTEGER NOT NULL, `activeMillis` INTEGER NOT NULL, `currentUrl` TEXT NOT NULL, " +
                "`currentActivity` TEXT NOT NULL, `resultText` TEXT NOT NULL, `errorText` TEXT NOT NULL, " +
                "`pendingJson` TEXT NOT NULL, `pendingReason` TEXT NOT NULL, `memorySuggestion` TEXT NOT NULL, " +
                "`consecutiveFailures` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `agent_steps` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`taskId` INTEGER NOT NULL, `stepIndex` INTEGER NOT NULL, `actionType` TEXT NOT NULL, " +
                "`actionJson` TEXT NOT NULL, `description` TEXT NOT NULL, `outcome` TEXT NOT NULL, " +
                "`observation` TEXT NOT NULL, `screenshotPath` TEXT NOT NULL, `url` TEXT NOT NULL, `time` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `saved_results` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`taskId` INTEGER NOT NULL, `title` TEXT NOT NULL, `content` TEXT NOT NULL, `data` TEXT NOT NULL, `time` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `memory_prefs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`text` TEXT NOT NULL, `time` INTEGER NOT NULL)")
            if (withChat) {
                db.execSQL("INSERT INTO chat_messages (text, fromUser, time) VALUES ('namaste', 1, 1000)")
                db.execSQL("INSERT INTO chat_messages (text, fromUser, time) VALUES ('Namaste! Kya kaam hai?', 0, 2000)")
            }
            db.execSQL("INSERT INTO agent_tasks (goal, status, createdAt, updatedAt, stepCount, activeMillis, currentUrl, currentActivity, resultText, errorText, pendingJson, pendingReason, memorySuggestion, consecutiveFailures) VALUES ('purana task', 'COMPLETED', 0, 0, 3, 0, '', '', 'ok', '', '', '', '', 0)")
            db.version = 2
        }
    }

    @Test fun migrate2To3MovesOldMessagesIntoOneConversation() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "conv-migration-test.db"
        createV2(ctx, name, withChat = true)
        val room = Room.databaseBuilder(ctx, AppDatabase::class.java, name)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        val sdb = room.openHelper.writableDatabase // migration + Room schema validation
        assertEquals(3, sdb.version)

        val convs = room.conversations().all().first()
        assertEquals(1, convs.size)
        assertEquals(AppDatabase.OLD_CHAT_TITLE, convs[0].title)
        assertEquals(1000L, convs[0].createdAt)
        assertEquals(2000L, convs[0].updatedAt)
        assertFalse(convs[0].pinned)

        val msgs = room.chat().forConversation(convs[0].id).first()
        assertEquals(listOf("namaste", "Namaste! Kya kaam hai?"), msgs.map { it.text })
        assertTrue(msgs.all { it.kind == "text" && it.attachments == "" && it.taskId == 0L })
        assertEquals(1, room.agent().tasksWithStatus(listOf("COMPLETED")).size)

        // Naye DAO kaam karte hain
        val newId = room.conversations().insert(ConversationEntity(title = "नई"))
        room.chat().insert(ChatMessageEntity(text = "hello", fromUser = true, conversationId = newId, attachments = "[]"))
        room.conversations().setPinned(newId, true)
        room.conversations().rename(newId, "Pinned chat")
        val after = room.conversations().all().first()
        assertEquals("Pinned chat", after.first().title) // pinned pehle
        assertEquals(1, room.conversations().search("hello").first().size)
        assertEquals(1, room.conversations().search("namaste").first().size)
        room.chat().deleteConversation(newId); room.conversations().delete(newId)
        assertEquals(1, room.conversations().count())
        room.close()
    }

    @Test fun migrate2To3WithEmptyChatCreatesNoConversation() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "conv-migration-empty.db"
        createV2(ctx, name, withChat = false)
        val room = Room.databaseBuilder(ctx, AppDatabase::class.java, name)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        assertEquals(3, room.openHelper.writableDatabase.version)
        assertEquals(0, room.conversations().count())
        room.close()
    }
}
