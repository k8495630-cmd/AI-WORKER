# Astra AI — Autonomous Android AI Assistant

## Architecture Overview
1. **Android Client (Kotlin + Jetpack Compose + Material 3):** Opens directly to a clean dark navy/black chat screen with zero clutter, welcome cards, or robot avatars. Supports multilingual Voice STT/TTS, PDF/Photo/Camera/File uploads, in-app encrypted OTP entry, and mandatory approval gates before payments or irreversible actions.
2. **Backend & Orchestrator (Python FastAPI on Google Cloud Run):** Authenticates Firebase ID tokens, enforces rate limits and log redaction, detects user language automatically, and plans multi-step browser tasks using Gemini (`google-genai`).
3. **Isolated Cloud Browser Worker (Playwright Chromium):** Launches an isolated ephemeral browser context per task. Remains hidden during normal execution and streams live screenshots to Task Details only when OTP, CAPTCHA, or final user approval is required.
4. **Persistent State & Recovery (Firestore + Cloud Tasks + Secret Manager):** Persists task states (`QUEUED`, `RUNNING`, `WAITING_FOR_USER`, `WAITING_FOR_OTP`, `WAITING_FOR_APPROVAL`, `COMPLETED`, `FAILED`, `CANCELLED`) so interrupted tasks automatically recover after server restarts.

## Free backend (current)
Backend runs on **Render's free web service** (no card) via `render.yaml` + Firebase Spark project `astra-ai-6842a`. Step-by-step (Hinglish): **[docs/RENDER_FREE_SETUP_HI.md](docs/RENDER_FREE_SETUP_HI.md)**. Progress notes: [docs/PROGRESS_STATUS_HI.md](docs/PROGRESS_STATUS_HI.md), [docs/FREE_HOSTING_HI.md](docs/FREE_HOSTING_HI.md). `hf-space/` = Hugging Face variant (Docker Spaces now paid, not used).

## Quick Setup (OUTDATED — old Google Cloud path)
1. **Firebase & GCP:** Enable Authentication, Firestore, Cloud Storage, Cloud Run, Cloud Tasks, and Secret Manager. Place `google-services.json` inside `android-app/app/`.
2. **Secrets:** Store `GEMINI_API_KEY` and `OTP_ENCRYPTION_KEY` in Google Cloud Secret Manager.
3. **Deploy Backend:** Run `cd deploy && GCP_PROJECT_ID=your-id ./deploy_gcp.sh`.
4. **Build APK:** Push to branch `astra` (or run the workflow manually) — `.github/workflows/build-apk.yml` builds debug + release APKs and publishes release `astra-build-N`.

_Old GCP guide (outdated): [docs/SETUP_FREE_TIER.md](docs/SETUP_FREE_TIER.md)._
