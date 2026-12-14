# AI WORKER
Personal AI automation assistant for Android (Hindi / English / Hinglish).

**v4.1** adds FREE web search: for news, today's prices, weather, scores and other fresh questions the chat answers with Google Search (Gemini grounding on `gemini-2.5-flash-lite`, free tier) and shows tappable source links; a 🌐 button forces search. If the free daily search limit is hit, it says so and gives a normal answer.

**v4.0** made Chat the home screen: multiple chats with history, photo/PDF/Word/Excel/video/audio/location attachments sent to Gemini, live voice conversation, 20 languages, and website tasks handed from chat to the autonomous browser agent (from v3). Normal actions run without asking; anything involving money waits for your final approval. OTP / CAPTCHA / password are always entered by you.

## Features
- FREE web search (Gemini + Google Search grounding) with source chips, 🌐 force-search button, Settings on/off
- Chat home with history (new / rename / delete / search / pin), attachments, markdown replies, copy / share / speak
- Live voice mode, 20 languages (auto-detect replies), TTS voice choice
- AI agent with live progress, step log, screenshots, retry / resume / stop
- In-app browser shared with the agent
- Safety gate: approval only for money actions (and permanent account deletion); OTP / CAPTCHA / password always by the user
- Voice commands in Hindi & English, "ruko" / "stop" to halt
- Chat assistant, reminders (once / daily / weekly), Instagram caption assistant, government form auto-fill
- Memory (opt-in), backup / restore, dark / light theme

## Install
Download `AI-Worker-release.apk` from the latest **Release** (`build-N`) of this repo and install it. Add a free Gemini API key in **Settings**.

Full guide in simple Hindi: [docs/USER_GUIDE.md](docs/USER_GUIDE.md) · Changes: [CHANGELOG.md](CHANGELOG.md)

## Build
No local build needed: GitHub Actions (`.github/workflows/build-apk.yml`) builds debug + release APKs, runs unit tests (`testDebugUnitTest`) and, on `main`, publishes Release `build-N`.

Package: `com.aiworker.app` · minSdk 26 · targetSdk 34 · Kotlin + Jetpack Compose + Room + WorkManager.

## Honest limits
Automation runs only while the app process is alive (kept alive by a foreground service during a task). If the app is swiped away or killed, the task pauses and can be resumed when you reopen the app. Running continuously after the app is killed would need a server / cloud browser, which is not part of this app.
