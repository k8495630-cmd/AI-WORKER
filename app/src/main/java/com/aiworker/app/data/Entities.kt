package com.aiworker.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Chat ka ek sandesh. v4: har sandesh kisi conversation ka hissa hai.
 * attachments = JSON list (naam, mime, kind, local file path) — kabhi URI text nahi.
 * kind = "text" | "status" (agent ki live line) | "report" (agent ka final natija)
 */
@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val fromUser: Boolean,
    val time: Long = System.currentTimeMillis(),
    val conversationId: Long = 0,
    val attachments: String = "",
    val kind: String = "text",
    val taskId: Long = 0
)

/** v4: chat history — kai alag baatcheet. */
@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/** Har kaam ka record: kya hua, kab hua, safal ya fail. */
@Entity(tableName = "task_history")
data class TaskHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val detail: String,
    val status: String, // SUCCESS, FAILED, CANCELLED, PENDING
    val time: Long = System.currentTimeMillis()
)

/** Scheduled kaam / reminder. repeat: ONCE, DAILY, WEEKLY */
@Entity(tableName = "scheduled_tasks")
data class ScheduledTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val message: String,
    val firstRunAt: Long,
    val repeat: String,
    val workName: String,
    val active: Boolean = true
)

/** v3: Autonomous agent ka ek task. status = TaskStatus ka naam. Har step ke baad update hota hai. */
@Entity(tableName = "agent_tasks")
data class AgentTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goal: String,
    val status: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val stepCount: Int = 0,
    val activeMillis: Long = 0,
    val currentUrl: String = "",
    val currentActivity: String = "",
    val resultText: String = "",
    val errorText: String = "",
    val pendingJson: String = "",
    val pendingReason: String = "",
    val memorySuggestion: String = "",
    val consecutiveFailures: Int = 0
)

/** Task ka har step (log). outcome = StepOutcome ka naam. */
@Entity(tableName = "agent_steps")
data class AgentStepEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val stepIndex: Int,
    val actionType: String,
    val actionJson: String,
    val description: String,
    val outcome: String,
    val observation: String,
    val screenshotPath: String = "",
    val url: String = "",
    val time: Long = System.currentTimeMillis()
)

/** Poore hue task ka natija (Memory mein dikhta hai). */
@Entity(tableName = "saved_results")
data class SavedResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val title: String,
    val content: String,
    val data: String = "",
    val time: Long = System.currentTimeMillis()
)

/** User ki pasand, sirf user ki anumati se save hoti hai. */
@Entity(tableName = "memory_prefs")
data class MemoryPrefEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val time: Long = System.currentTimeMillis()
)
