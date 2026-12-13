package com.aiworker.app.agent

import com.aiworker.app.data.AgentDao
import com.aiworker.app.data.AgentStepEntity
import com.aiworker.app.data.AgentTaskEntity
import com.aiworker.app.data.SavedResultEntity

/** Task state ka bhandaar. Room wala asli app mein, memory wala unit tests mein. */
interface TaskRepository {
    suspend fun createTask(goal: String): Long
    suspend fun getTask(id: Long): AgentTaskEntity?
    suspend fun updateTask(task: AgentTaskEntity)
    suspend fun addStep(step: AgentStepEntity): Long
    suspend fun steps(taskId: Long): List<AgentStepEntity>
    suspend fun saveResult(result: SavedResultEntity): Long
    suspend fun tasksWithStatus(statuses: List<TaskStatus>): List<AgentTaskEntity>
    suspend fun memoryPrefs(): List<String>
}

class RoomTaskRepository(private val dao: AgentDao) : TaskRepository {
    override suspend fun createTask(goal: String): Long =
        dao.insertTask(AgentTaskEntity(goal = goal.trim(), status = TaskStatus.QUEUED.name))
    override suspend fun getTask(id: Long) = dao.task(id)
    override suspend fun updateTask(task: AgentTaskEntity) = dao.updateTask(task.copy(updatedAt = System.currentTimeMillis()))
    override suspend fun addStep(step: AgentStepEntity) = dao.insertStep(step)
    override suspend fun steps(taskId: Long) = dao.steps(taskId)
    override suspend fun saveResult(result: SavedResultEntity) = dao.insertResult(result)
    override suspend fun tasksWithStatus(statuses: List<TaskStatus>) = dao.tasksWithStatus(statuses.map { it.name })
    override suspend fun memoryPrefs(): List<String> = dao.prefList().map { it.text }
}

/** Step entity -> prompt ka saar (resume ke baad history wapas banane ke liye). */
fun AgentStepEntity.toSummary(): StepSummary = StepSummary(stepIndex, description, outcome, observation)
