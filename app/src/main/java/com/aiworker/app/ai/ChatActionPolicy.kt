package com.aiworker.app.ai

import com.aiworker.app.agent.SafetyGate

/**
 * Chat se aaye seedhe phone actions (app kholna, link, search, reminder, dialer) ke liye v4 niyam:
 * normal kaam bina poochhe chalte hain; sirf paise wale kaam par aakhri manzoori.
 */
object ChatActionPolicy {
    fun needsApproval(a: AgentAction): Boolean = when (a) {
        is AgentAction.OpenUrl -> SafetyGate.isPaymentUrl(a.url) || SafetyGate.isFinancialText(a.url)
        is AgentAction.WebSearch -> false
        is AgentAction.OpenApp -> false // app kholna normal hai; paisa app ke andar user khud bhejta hai
        is AgentAction.Reminder -> false
        is AgentAction.Dial -> false // sirf dialer khulta hai, call user khud karta hai
    }

    fun split(actions: List<AgentAction>): Pair<List<AgentAction>, List<AgentAction>> =
        actions.partition { !needsApproval(it) }
}
