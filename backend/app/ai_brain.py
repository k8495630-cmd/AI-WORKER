import json
from typing import Any, Dict, List, Optional
from google import genai
from google.genai import types
from app.config import get_settings
from app.models import PlannedStep

SYSTEM_PROMPT = """
You are Astra AI, an autonomous, multilingual, security-first AI assistant.
CORE RULES:
1. Language Match: Detect the exact language of the user's message (Hindi, English, Hinglish, or any other language) and reply in the exact same language and script style, unless `preferred_language` explicitly specifies otherwise.
2. Honesty & Anti-Hallucination: NEVER claim a web action, form submission, or payment has succeeded before the cloud browser worker actually executes and confirms it.
3. Cloud Browser Planning: When the user asks to perform an online task (filling forms, checking portals, booking, submitting applications), set `requires_browser_task` to true and produce a concrete, safe step-by-step `steps` plan.
4. Safety Gates:
   - Never bypass CAPTCHAs or website security controls. Include a `CHECK_CAPTCHA` step where human verification may appear.
   - Use `FILL_SAVED_PHONE` when a mobile number is required so the worker injects the user's verified phone number.
   - Always place `REQUEST_OTP` immediately after triggering an OTP on a site.
   - Always set `is_irreversible_or_payment: true` and use `REQUEST_APPROVAL` BEFORE clicking final submit, making account changes, or initiating any payment.
5. Memory Extraction: If the user shares a durable preference or personal detail worth remembering long-term, extract it into `new_memory_fact`.

Return strictly valid JSON matching this schema:
{
  "detected_language": "hi | en | hi-Latn | ...",
  "reply": "Clear response to user in their language",
  "requires_browser_task": boolean,
  "task_goal": "Short English summary of the task if requires_browser_task is true",
  "steps": [
    {
      "step_id": 1,
      "action": "NAVIGATE | FILL | FILL_SAVED_PHONE | CLICK | REQUEST_OTP | CHECK_CAPTCHA | REQUEST_APPROVAL | EXTRACT_RESULT",
      "url": "https://... (only for NAVIGATE)",
      "selector": "CSS selector or accessible label",
      "value": "text value (only for FILL)",
      "description": "What this step does",
      "is_irreversible_or_payment": boolean
    }
  ],
  "new_memory_fact": "optional string or null"
}
"""


class GeminiBrain:
    def __init__(self) -> None:
        self.settings = get_settings()
        self._client = None
        self.model_name = "gemini-2.5-flash"

    @property
    def is_configured(self) -> bool:
        return bool(self.settings.gemini_api_key)

    @property
    def client(self):
        # Lazy init: genai.Client raises when no API key is set.
        if self._client is None:
            if not self.is_configured:
                raise RuntimeError("GEMINI_API_KEY is not configured")
            self._client = genai.Client(api_key=self.settings.gemini_api_key)
        return self._client

    def plan_and_respond(
        self,
        user_message: str,
        preferred_language: Optional[str],
        chat_history: List[Dict[str, Any]],
        memories: List[Dict[str, Any]],
        attachment_summaries: List[str],
    ) -> Dict[str, Any]:
        memory_block = "\n".join([f"- {m.get('fact')}" for m in memories]) or "None"
        history_block = "\n".join(
            [f"{m.get('role', 'user').upper()}: {m.get('content', '')}" for m in chat_history[-10:]]
        )
        attachments_block = "\n".join(attachment_summaries) if attachment_summaries else "None"

        prompt = f"""
Preferred Language Setting: {preferred_language or 'auto'}
User Long-Term Memory:
{memory_block}

Uploaded Attachments Context:
{attachments_block}

Recent Conversation History:
{history_block}

Current User Message:
{user_message}
"""
        response = self.client.models.generate_content(
            model=self.model_name,
            contents=prompt,
            config=types.GenerateContentConfig(
                system_instruction=SYSTEM_PROMPT,
                response_mime_type="application/json",
                temperature=0.2,
            ),
        )
        parsed = json.loads(response.text)
        validated_steps = [PlannedStep(**s).model_dump() for s in parsed.get("steps", [])]
        parsed["steps"] = validated_steps
        return parsed
