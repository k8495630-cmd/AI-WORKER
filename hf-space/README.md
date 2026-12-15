---
title: Astra AI Backend
emoji: 🤖
colorFrom: indigo
colorTo: purple
sdk: docker
app_port: 7860
pinned: false
---

# Astra AI Backend (free Hugging Face Space)

FastAPI + Playwright backend for the Astra AI Android app. Runs at zero cost:
Hugging Face Space (Docker, free CPU) + Firebase Spark (Firestore, Auth, FCM).
No Cloud Tasks, Secret Manager or Cloud Storage.

## Space secrets (Settings → Variables and secrets → New secret)

| Name | Value |
|---|---|
| `GEMINI_API_KEY` | Gemini API key (Google AI Studio, free tier) |
| `OTP_ENCRYPTION_KEY` | Fernet key: `python -c "from cryptography.fernet import Fernet;print(Fernet.generate_key().decode())"` |
| `FIREBASE_SERVICE_ACCOUNT_JSON` | Whole service-account JSON text from Firebase Console → Project settings → Service accounts |
| `FIREBASE_PROJECT_ID` | `astra-ai-6842a` |

Optional variables: `ALLOWED_AUTOMATION_DOMAINS` (comma list, e.g. `gov.in,nic.in`), `MAX_CONCURRENT_TASKS` (default 2),
`OTP_TTL_SECONDS` (180), `MAX_REQUESTS_PER_MINUTE` (60), `UPLOAD_MAX_AGE_HOURS` (24).

Health check: `https://<user>-astra-ai-backend.hf.space/health`

Notes: free Spaces sleep after ~48h without traffic and `/tmp` is wiped on restart.
QUEUED/RUNNING tasks are re-queued from Firestore on startup; temp attachments are not kept.
