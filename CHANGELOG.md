# Changelog

## v3.0 (versionCode 3)
### New: autonomous AI agent
- Agent engine: Planner (Gemini JSON) → SafetyGate → ActionExecutor → ResultAnalyzer → Verifier on finish.
- Actions: open_url, google_search, read_page, click, type, select, scroll, back, extract, screenshot, ask_user, finish.
- In-app browser (single persistent WebView shared by the Browser tab and the agent), `assets/agent.js` page snapshot with numbered elements.
- `BrowserBackend` interface so a cloud/Playwright backend can be added later without touching the engine.
- Hard limits: max steps (default 25, 5–40 in Settings), 10 min active time, 3 consecutive failures, loop detection, limited action retries.
- Safety gate independent of the AI: approval required for payment/order/booking, send/post, form submit, account settings/delete; OTP/CAPTCHA/password/card/PIN handed to the user; dangerous goals blocked; non-http links blocked.
- Prompt-injection guard: page content wrapped as untrusted data.
- Every step saved in Room (DB v2, migration 1→2): tasks, steps, screenshots, saved results, memory preferences (opt-in).
- Foreground service (dataSync) with live progress notification + Stop action; tapping a notification opens that task.
- Network pause/resume (NetworkMonitor + NetworkResumeWorker). Tasks interrupted by an app kill become "Paused" and can be resumed.
- Voice: in-app speech recognition (hi-IN / en-IN); "ruko"/"stop"/"रुको" stops the task; optional continuous stop-listening while a task runs; spoken progress (TTS, app-level speaker).

### UI
- New bottom navigation: Home / Browser / Tasks / Settings. Chat, Forms, Meri jankari (opens directly), Reminders, Instagram and Memory open from Home.
- New screens: Home, Browser, Agent Tasks + Task detail, Memory. Refreshed theme and components.

### Build / CI
- Unit tests (JUnit + org.json + coroutines-test, Robolectric available): PlannerParser, SafetyGate, SnapshotParser, VoiceCommands, TaskRecovery, AgentRunner with fakes.
- Workflow runs `testDebugUnitTest`, uploads test reports, builds on `main` and `v3-dev`, publishes a GitHub Release only from `main`.

### Known limits
- Automation runs only while the app process is alive. Removing the app from Recents or an aggressive battery saver stops it; reopen and press Resume. Continuous work after the app is killed needs a server/cloud browser (not included).
- Not tested on physical devices in this release cycle; complex sites (heavy JS, iframes, canvas) may defeat the snapshot.

## v2.0
- Gemini retry + fallback models, Hindi error messages, smarter form auto-fill (Hindi + English labels), backup/restore.

## v1.0
- Compose app: Gemini chat, voice, reminders, Instagram assistant, form assistant, APK workflow.
