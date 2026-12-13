package com.aiworker.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_messages ORDER BY time ASC")
    fun all(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages ORDER BY time DESC LIMIT :n")
    suspend fun last(n: Int): List<ChatMessageEntity>

    @Insert
    suspend fun insert(m: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages")
    suspend fun clear()
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM task_history ORDER BY time DESC")
    fun all(): Flow<List<TaskHistoryEntity>>

    @Insert
    suspend fun insert(h: TaskHistoryEntity): Long

    @Query("SELECT * FROM task_history ORDER BY time ASC")
    suspend fun list(): List<TaskHistoryEntity>

    @Query("DELETE FROM task_history")
    suspend fun clear()
}

@Dao
interface ScheduleDao {
    @Query("SELECT * FROM scheduled_tasks ORDER BY firstRunAt ASC")
    fun all(): Flow<List<ScheduledTaskEntity>>

    @Query("SELECT * FROM scheduled_tasks WHERE id = :id")
    suspend fun byId(id: Long): ScheduledTaskEntity?

    @Insert
    suspend fun insert(t: ScheduledTaskEntity): Long

    @Query("SELECT * FROM scheduled_tasks ORDER BY firstRunAt ASC")
    suspend fun list(): List<ScheduledTaskEntity>

    @Update
    suspend fun update(t: ScheduledTaskEntity)

    @Query("DELETE FROM scheduled_tasks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM scheduled_tasks")
    suspend fun clear()
}
