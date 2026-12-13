package com.aiworker.app.agent

import org.junit.Assert.*
import org.junit.Test

class TaskRecoveryTest {
    @Test fun activeTasksBecomePausedAfterRestart() {
        for (s in listOf(TaskStatus.RUNNING, TaskStatus.WAITING_APPROVAL, TaskStatus.WAITING_USER, TaskStatus.PAUSED_NETWORK, TaskStatus.QUEUED)) {
            assertEquals(TaskStatus.PAUSED, TaskRecovery.recoverStatus(s))
            assertTrue(TaskRecovery.needsRecovery(s))
        }
        for (s in listOf(TaskStatus.COMPLETED, TaskStatus.FAILED, TaskStatus.CANCELLED, TaskStatus.PAUSED)) {
            assertEquals(s, TaskRecovery.recoverStatus(s))
        }
    }

    @Test fun statusParseIsSafe() {
        assertEquals(TaskStatus.COMPLETED, TaskStatus.parse("COMPLETED"))
        assertEquals(TaskStatus.PAUSED, TaskStatus.parse("garbage"))
        assertEquals(TaskStatus.PAUSED, TaskStatus.parse(null))
    }
}
