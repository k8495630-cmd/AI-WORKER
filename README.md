# AI WORKER
Personal AI automation assistant for Android (Hindi / English / Hinglish).

**v3.0** turns AI Worker into an autonomous browser agent: give a task by text or voice and it opens websites, reads them, clicks, types and reports back, asking for your approval before anything that spends money, submits, posts or changes an account.

## Features
- AI agent with live progress, step log, screenshots, retry / resume / stop
- In-app browser shared with the agent
- Safety gate (approvals; OTP / CAPTCHA / password always by the user)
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
