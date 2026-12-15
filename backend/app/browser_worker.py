import asyncio
import base64
import logging
from urllib.parse import urlparse
from playwright.async_api import async_playwright, Page
from app.config import get_settings
from app.database import FirestoreRepository
from app.models import ActionType, PlannedStep, TaskRecord, TaskState
from app.notifications import send_push_notification
from app.security import otp_vault

logger = logging.getLogger(__name__)


def chromium_launch_args(low_memory: bool = True) -> list:
    """Chromium flags. low_memory adds --single-process/--no-zygote for Render free (512 MB)."""
    args = ["--no-sandbox", "--disable-dev-shm-usage", "--disable-gpu"]
    if low_memory:
        args += ["--single-process", "--no-zygote", "--disable-extensions", "--js-flags=--max-old-space-size=256"]
    return args


class IsolatedBrowserExecutor:
    """
    Runs each user task inside an isolated Playwright Chromium BrowserContext.
    Pauses automatically for OTP, CAPTCHA (user handoff), or Payment/Final Approval.
    """

    def __init__(self, repo: FirestoreRepository) -> None:
        self.repo = repo
        self.settings = get_settings()

    def _is_url_permitted(self, url: str) -> bool:
        parsed = urlparse(url)
        if parsed.scheme not in ("http", "https"):
            return False
        allowed = self.settings.allowed_domains_list
        if not allowed:
            return True
        host = (parsed.hostname or "").lower()
        return any(host == domain or host.endswith(f".{domain}") for domain in allowed)

    async def _capture_live_view(self, page: Page, task: TaskRecord) -> dict:
        # Free mode: no Cloud Storage. The latest JPEG is kept inline (base64) on the
        # Firestore task doc (well under the 1 MiB doc limit at this size/quality).
        jpg_bytes = await page.screenshot(type="jpeg", quality=60, full_page=False)
        b64_img = base64.b64encode(jpg_bytes).decode("utf-8")
        return {"latest_screenshot_base64": b64_img, "latest_screenshot_url": None}

    async def _detect_captcha(self, page: Page) -> bool:
        captcha_selectors = [
            "iframe[src*='recaptcha']",
            "iframe[src*='hcaptcha']",
            "iframe[src*='turnstile']",
            "#captcha",
            "input[name*='captcha' i]",
        ]
        for sel in captcha_selectors:
            if await page.locator(sel).count() > 0:
                return True
        return False

    async def execute_task(self, task_id: str, user_id: str) -> None:
        task = self.repo.get_task(task_id, user_id)
        if not task or task.state in (TaskState.CANCELLED, TaskState.COMPLETED):
            return

        user_profile = self.repo.get_user_profile(user_id)
        fcm_token = user_profile.get("fcm_token")

        self.repo.update_task(
            task_id,
            {"state": TaskState.RUNNING.value, "status_message": "Starting isolated cloud browser..."},
        )

        async with async_playwright() as pw:
            browser = await pw.chromium.launch(
                headless=True,
                args=chromium_launch_args(self.settings.chromium_low_memory),
            )
            # Strict per-task isolated incognito browser context
            context = await browser.new_context(
                viewport={"width": 1280, "height": 800},
                user_agent="Mozilla/5.0 (X11; Linux x86_64) AstraCloudAgent/1.0",
            )
            page = await context.new_page()

            try:
                # Re-navigate to saved URL if resuming after OTP/Approval
                if task.current_step_index > 0:
                    for prev_step in task.steps[: task.current_step_index]:
                        if prev_step.action == ActionType.NAVIGATE and prev_step.url:
                            if self._is_url_permitted(prev_step.url):
                                await page.goto(prev_step.url, wait_until="domcontentloaded", timeout=30000)

                for idx in range(task.current_step_index, len(task.steps)):
                    latest_task = self.repo.get_task(task_id, user_id)
                    if not latest_task or latest_task.state == TaskState.CANCELLED:
                        logger.info("Task %s cancelled by user.", task_id)
                        return

                    step: PlannedStep = task.steps[idx]
                    self.repo.update_task(
                        task_id,
                        {
                            "current_step_index": idx,
                            "status_message": f"Step {idx + 1}/{len(task.steps)}: {step.description}",
                        },
                    )

                    # Mandatory Human Approval Gate before Payment or Irreversible Submission.
                    # The gate holds at this step until the user explicitly approves THIS step index;
                    # only then is the step (e.g. the final submit/pay click) executed.
                    needs_approval = step.action == ActionType.REQUEST_APPROVAL or step.is_irreversible_or_payment
                    if needs_approval and latest_task.approved_step_index != idx:
                        visuals = await self._capture_live_view(page, task)
                        self.repo.update_task(
                            task_id,
                            {
                                "state": TaskState.WAITING_FOR_APPROVAL.value,
                                "current_step_index": idx,
                                "approved_step_index": None,
                                "pending_prompt_reason": step.description,
                                "approval_summary": {
                                    "action_description": step.description,
                                    "target_url": page.url,
                                    "requires_explicit_consent": True,
                                },
                                **visuals,
                            },
                        )
                        send_push_notification(
                            fcm_token,
                            "Astra AI: Approval Required",
                            f"Confirm before proceeding: {step.description}",
                            {"task_id": task_id, "state": TaskState.WAITING_FOR_APPROVAL.value},
                        )
                        return
                    if needs_approval:
                        # Approval is single-use: consume it before acting.
                        self.repo.update_task(task_id, {"approved_step_index": None})

                    if step.action == ActionType.NAVIGATE:
                        if not step.url or not self._is_url_permitted(step.url):
                            raise ValueError("Target URL is missing or blocked by domain allowlist policy.")
                        await page.goto(step.url, wait_until="domcontentloaded", timeout=30000)

                    elif step.action == ActionType.FILL:
                        if step.selector and step.value is not None:
                            await page.locator(step.selector).first.fill(step.value, timeout=15000)

                    elif step.action == ActionType.FILL_SAVED_PHONE:
                        phone = user_profile.get("phone_number")
                        if not phone or not user_profile.get("phone_consent_granted"):
                            visuals = await self._capture_live_view(page, task)
                            self.repo.update_task(
                                task_id,
                                {
                                    "state": TaskState.WAITING_FOR_USER.value,
                                    "pending_prompt_reason": "Verified mobile number required in Security/Settings.",
                                    **visuals,
                                },
                            )
                            return
                        if step.selector:
                            await page.locator(step.selector).first.fill(phone, timeout=15000)

                    elif step.action == ActionType.CLICK:
                        if step.selector:
                            await page.locator(step.selector).first.click(timeout=15000)
                            await page.wait_for_timeout(1500)

                    elif step.action == ActionType.REQUEST_OTP:
                        # Check if user already submitted OTP for resumption
                        otp_code = otp_vault.consume_otp(task_id, user_id)
                        if not otp_code:
                            visuals = await self._capture_live_view(page, task)
                            self.repo.update_task(
                                task_id,
                                {
                                    "state": TaskState.WAITING_FOR_OTP.value,
                                    "current_step_index": idx,
                                    "pending_prompt_reason": step.description,
                                    **visuals,
                                },
                            )
                            send_push_notification(
                                fcm_token,
                                "Astra AI: OTP Required",
                                "Enter the verification OTP inside Astra AI to continue your task.",
                                {"task_id": task_id, "state": TaskState.WAITING_FOR_OTP.value},
                            )
                            return
                        if step.selector:
                            await page.locator(step.selector).first.fill(otp_code, timeout=15000)
                        del otp_code  # Immediately clear local reference

                    elif step.action == ActionType.CHECK_CAPTCHA:
                        if await self._detect_captcha(page):
                            visuals = await self._capture_live_view(page, task)
                            self.repo.update_task(
                                task_id,
                                {
                                    "state": TaskState.WAITING_FOR_USER.value,
                                    "current_step_index": idx + 1,
                                    "pending_prompt_reason": "Website security/CAPTCHA verification required.",
                                    **visuals,
                                },
                            )
                            send_push_notification(
                                fcm_token,
                                "Astra AI: Security Check",
                                "Website verification required in Task Details.",
                                {"task_id": task_id, "state": TaskState.WAITING_FOR_USER.value},
                            )
                            return

                    elif step.action == ActionType.EXTRACT_RESULT:
                        body_text = (await page.inner_text("body"))[:1500].strip()
                        visuals = await self._capture_live_view(page, task)
                        self.repo.update_task(
                            task_id,
                            {
                                "state": TaskState.COMPLETED.value,
                                "current_step_index": len(task.steps),
                                "status_message": "Task completed successfully.",
                                "result_summary": body_text,
                                **visuals,
                            },
                        )
                        send_push_notification(
                            fcm_token,
                            "Astra AI: Task Completed",
                            f"Completed: {task.goal}",
                            {"task_id": task_id, "state": TaskState.COMPLETED.value},
                        )
                        return

                # Finalize if all steps executed without explicit EXTRACT_RESULT
                visuals = await self._capture_live_view(page, task)
                self.repo.update_task(
                    task_id,
                    {
                        "state": TaskState.COMPLETED.value,
                        "current_step_index": len(task.steps),
                        "status_message": "All steps completed.",
                        "result_summary": f"Completed workflow on {page.url}",
                        **visuals,
                    },
                )
                send_push_notification(
                    fcm_token,
                    "Astra AI: Task Completed",
                    f"Completed: {task.goal}",
                    {"task_id": task_id, "state": TaskState.COMPLETED.value},
                )

            except Exception as exc:
                logger.error("Browser worker error on task %s: %s", task_id, str(exc))
                self.repo.update_task(
                    task_id,
                    {
                        "state": TaskState.FAILED.value,
                        "error_message": str(exc),
                        "status_message": "Task failed during execution.",
                    },
                )
            finally:
                await context.close()
                await browser.close()
