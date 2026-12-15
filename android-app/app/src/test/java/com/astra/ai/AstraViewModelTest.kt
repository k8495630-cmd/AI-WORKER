package com.astra.ai

import com.astra.ai.config.AppConfig
import com.astra.ai.viewmodel.AstraViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AstraViewModelTest {
    @Test
    fun initialChatScreenIsCompletelyEmpty() {
        val vm = AstraViewModel(setupProblemProvider = { null })
        assertTrue(vm.messages.value.isEmpty())
        assertEquals("auto", vm.selectedLanguage.value)
        assertTrue(vm.voiceResponseEnabled.value)
    }

    @Test
    fun setupPendingShowsHonestNoticeAndNoFakeReply() {
        val vm = AstraViewModel(setupProblemProvider = { AppConfig.SETUP_PENDING_MESSAGE })
        vm.sendUserMessage("Hello Astra") { _, _ -> error("TTS must not speak a fake reply") }
        val msgs = vm.messages.value
        assertEquals(2, msgs.size)
        assertTrue(msgs[0].isUser)
        assertFalse(msgs[1].isUser)
        assertTrue(msgs[1].text.startsWith("Backend/Firebase setup pending"))
        assertFalse(vm.isSending.value)
    }

    @Test
    fun placeholderBackendUrlIsNotConfigured() {
        val ph = "https://astra-backend-not-configured.invalid/"
        assertFalse(AppConfig.isBackendUrlConfigured(ph, ph))
        assertFalse(AppConfig.isBackendUrlConfigured("", ph))
        assertFalse(AppConfig.isBackendUrlConfigured("https://astra-backend-xxxxx-el.a.run.app/", ph))
        assertTrue(AppConfig.isBackendUrlConfigured("https://astra-backend-abc123-uc.a.run.app/", ph))
    }
}
