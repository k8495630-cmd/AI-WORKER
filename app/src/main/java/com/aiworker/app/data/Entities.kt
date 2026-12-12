package com.aiworker.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val fromUser: Boolean,
    val time: Long = System.currentTimeMillis()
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
