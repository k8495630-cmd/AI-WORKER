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

@Dao
interface AgentDao {
    @Insert
    suspend fun insertTask(t: AgentTaskEntity): Long

    @Update
    suspend fun updateTask(t: AgentTaskEntity)

    @Query("SELECT * FROM agent_tasks WHERE id = :id")
    suspend fun task(id: Long): AgentTaskEntity?

    @Query("SELECT * FROM agent_tasks WHERE id = :id")
    fun taskFlow(id: Long): Flow<AgentTaskEntity?>

    @Query("SELECT * FROM agent_tasks ORDER BY createdAt DESC")
    fun allTasks(): Flow<List<AgentTaskEntity>>

    @Query("SELECT * FROM agent_tasks WHERE status IN (:statuses) ORDER BY createdAt ASC")
    suspend fun tasksWithStatus(statuses: List<String>): List<AgentTaskEntity>

    @Query("DELETE FROM agent_tasks WHERE id = :id")
    suspend fun deleteTask(id: Long)

    @Query("DELETE FROM agent_tasks")
    suspend fun clearTasks()

    @Insert
    suspend fun insertStep(s: AgentStepEntity): Long

    @Query("SELECT * FROM agent_steps WHERE taskId = :taskId ORDER BY stepIndex ASC, id ASC")
    suspend fun steps(taskId: Long): List<AgentStepEntity>

    @Query("SELECT * FROM agent_steps WHERE taskId = :taskId ORDER BY stepIndex ASC, id ASC")
    fun stepsFlow(taskId: Long): Flow<List<AgentStepEntity>>

    @Query("DELETE FROM agent_steps WHERE taskId = :taskId")
    suspend fun deleteSteps(taskId: Long)

    @Query("DELETE FROM agent_steps")
    suspend fun clearSteps()

    @Insert
    suspend fun insertResult(r: SavedResultEntity): Long

    @Query("SELECT * FROM saved_results ORDER BY time DESC")
    fun results(): Flow<List<SavedResultEntity>>

    @Query("DELETE FROM saved_results WHERE id = :id")
    suspend fun deleteResult(id: Long)

    @Query("DELETE FROM saved_results WHERE taskId = :taskId")
    suspend fun deleteResultsForTask(taskId: Long)

    @Query("DELETE FROM saved_results")
    suspend fun clearResults()

    @Insert
    suspend fun insertPref(p: MemoryPrefEntity): Long

    @Query("SELECT * FROM memory_prefs ORDER BY time DESC")
    fun prefs(): Flow<List<MemoryPrefEntity>>

    @Query("SELECT * FROM memory_prefs ORDER BY time DESC")
    suspend fun prefList(): List<MemoryPrefEntity>

    @Query("DELETE FROM memory_prefs WHERE id = :id")
    suspend fun deletePref(id: Long)

    @Query("DELETE FROM memory_prefs")
    suspend fun clearPrefs()
}
