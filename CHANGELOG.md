# Changelog

## v4.1 (versionCode 6) — FREE web search
- Chat can search the web for free using Gemini API **Grounding with Google Search** (`tools: [{"google_search": {}}]`, REST `v1beta/models/gemini-2.5-flash-lite:generateContent`). Grounded calls always use `gemini-2.5-flash-lite` (free tier), whatever chat model is chosen.
- Router: Gemini's chat router has a new `"web"` mode for fresh/current questions (news, today's prices/rates, weather, scores, results, "aaj", "abhi", latest). Simple look-ups now go to web search instead of the browser agent; multi-step website work still goes to the agent.
- Composer globe 🌐 button: forces web search for every message while on (tap again to go back to automatic).
- Sources under the reply as tappable link chips (from `groundingMetadata.groundingChunks[].web` uri/title, de-duplicated, max 8). Google's `searchEntryPoint.renderedContent` is shown as "Google Search suggestions" in a small WebView (JavaScript off; taps open the browser), as the Gemini terms require.
- 429 / free-quota on web search: "Aaj ki free web search limit bhar gayi, normal jawab de raha hoon" and an automatic normal (ungrounded) answer from the chat model. Other web-search errors fall back silently; a wrong API key still shows the key error.
- Settings → चैट history: "🌐 वेब सर्च" on/off (default on). No paywall, no in-app caps.
- Sources are stored as a separate chat message (`kind = "sources"`), so no database migration; they are never sent back to Gemini as history.
- CI prints a unit-test count line (`UNIT TESTS: total=… passed=…`) in the job log and step summary.
- Tests: `WebSearchTest` (request JSON with google_search tool, endpoint/model, groundingMetadata parsing incl. de-dup, ungrounded/empty responses, sources JSON round-trip, success path, 429 → Hinglish message + plain fallback, daily-quota 429, other-error silent fallback, bad key rethrown, web disabled, router "web" mode).

## v4.0 (versionCode 5) — Phase 1 of 4
### Chat is the new home
- One main Chat screen opens first. Left drawer: New chat, search, chat history, and every tool (Browser, AI agent Tasks, Agent dashboard, Forms, Meri jankari, Reminders, Instagram, Memory, Settings). Only working entries are shown (no Studio placeholder yet).
- Chat history in Room (DB v3, migration 2→3): multiple conversations with new / open / rename / delete / search (title + message text) / pin. Old v3 chat messages are kept as one conversation "पुरानी चैट (v3)".
- New design: "+" attach menu, empty state "Hello! मैं AI WORKER हूँ" with Hindi suggestion chips, mic, rounded bubbles, "AI सोच रहा है..." with "रोकें", approval card.

### Attachments → Gemini multimodal
- Camera (TakePicture via FileProvider), gallery (one or many photos), PDF, Word .docx (text from word/document.xml), Excel .xlsx (shared strings + sheet cells → tab text), video (inline up to 14 MB, Hindi error above), audio recording (MediaRecorder m4a, playback) and audio files, other text files, location (LocationManager, permission asked; lat/long + Google Maps link).
- Photos are EXIF-rotated and downscaled to 1600 px JPEG. Files are copied into the app (files/attachments) — URIs are never sent as text. Images/PDF/video/audio go as `inline_data` parts, streamed as base64 (fixed-length request, no giant string in memory). Total inline cap 14 MB per message (Gemini 20 MB request limit incl. base64), no limit on number of files, Hindi errors.
- Attachment chips with remove; messages show photo thumbnails (tap to open), file names, audio play button, location link.

### Replies, voice, languages
- Reply actions: copy, share, speak. Markdown basics: bold, italic, inline code, code blocks, headings, bullet/numbered lists, clickable links and bare URLs, simple tables.
- Live voice mode (top-bar button): listen → reply → speak → listen loop; tap the circle to interrupt speaking or stop thinking; saying "रुको/ruko/stop" pauses.
- Voice reply on/off, TTS voice choice from installed voices, voice test.
- Languages: AI auto-detects and replies in the user's language (or a fixed reply language). Settings list of 20 languages (Hindi, English, Sanskrit, Gujarati, Marathi, Punjabi, Bengali, Tamil, Telugu, Kannada, Malayalam, Odia, Urdu, Nepali, French, German, Spanish, Arabic, Chinese, Japanese) used for the mic (STT) locale. TTS depends on the phone's engines.

### Agent from chat
- Gemini decides per message: chat answer, phone actions (open app/link, search, reminder, dialer), or a website task. Tasks run through the v3 AgentEngine; the chat shows one live status line (आपका आदेश समझ रहा हूँ → वेबसाइट खोल रहा हूँ → पेज / फॉर्म पढ़ रहा हूँ → जानकारी निकाल रहा हूँ → काम पूरा हो गया / समस्या आई है) and a final report message with "पूरी जानकारी".

### New approval policy (user's rule)
- Normal actions run WITHOUT confirmation: open websites/apps, search, fill and submit normal forms, post/send, drafts.
- Final approval REQUIRED for money: payment, UPI, bank transfer (IMPS/NEFT/RTGS), withdrawal, buying/selling investments, purchase/checkout/place order, paid booking, recharge, donation; any button on a payment/checkout page; AI-flagged money actions.
- Also kept: permanently deleting/closing an account asks first (irreversible).
- OTP / CAPTCHA / password / PIN / CVV / card numbers are always handed to the user and never typed by the AI; dangerous/illegal goals stay blocked; non-http links blocked.
- Same rule for chat phone actions (`ChatActionPolicy`): only payment links need approval.

### Free, no limits, new icon
- Every feature is free and unlocked: no premium tier, no paywall, no in-app purchases or billing library, no app-side caps on chats, messages, attachment count, history, tasks or languages. Only technical ceiling: one message's inline files ≤ 14 MB (Gemini's 20 MB request limit incl. base64); more files can go in the next message. Agent step limit is loop protection only (now up to 150, active time scales ~30 s/step).
- Gemini 429 / free-quota: friendly message "Google ki free limit abhi bhar gayi, thodi der baad try karein" and automatic retry with backoff (5 s → 15 s → 30 s, then fallback models); the agent treats it as retryable instead of failing the task.
- New launcher icon (glowing blue-purple orb on dark navy): mipmap PNGs mdpi–xxxhdpi, round icon, adaptive icon (foreground PNG + #030E28 background). Same logo in chat header, empty state, drawer and agent dashboard.

### Settings
- Language (reply + mic), voice (reply on/off, voice choice, test), Live voice auto-listen, model picker + custom model, storage (cache clear incl. WebView cache, delete unused attachment files, sizes), chat history (count, delete all, chat→agent routing toggle).

### Tests (unit, CI)
- OfficeExtractorTest (docx/xlsx), AttachmentRulesTest (size/mime/scaling/JSON), SafetyGateTest (new policy), ConversationMigrationTest (2→3, Robolectric) + MigrationTest now 1→3, ChatBrainTest (parse, routing, status lines, languages, base64 length), MarkdownParserTest.

### Not in this phase
- Photo/PDF Studio (Phase 2), accessibility phone control + floating dot (Phase 3), coding agent (Phase 4). Not device-tested.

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
