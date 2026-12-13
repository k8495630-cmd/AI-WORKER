package com.aiworker.app.agent

import org.junit.Assert.*
import org.junit.Test

class VoiceCommandsTest {
    @Test fun recognisesStopWords() {
        for (s in listOf("ruko", "Ruko!", "ruk jao", "stop", "STOP.", "band karo", "bas", "रुको", "रोक दो", "ab ruko")) {
            assertTrue("should stop: $s", VoiceCommands.isStop(s))
        }
    }

    @Test fun ignoresNormalTasks() {
        for (s in listOf(null, "", "   ", "Amazon par phone dhoondo", "bus ka time table dekho Jaipur se Delhi",
            "Google par stop motion videos dhoondo aur batao")) {
            assertFalse("should not stop: $s", VoiceCommands.isStop(s))
        }
    }
}
