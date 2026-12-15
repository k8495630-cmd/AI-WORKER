# Astra AI - Kaam kahan tak hua (15 Dec 2026, 8:40 PM IST)

## Ho gaya (done)
1. Android app code (Kotlin, package com.astra.ai) - folder android-app/. Build fixes kiye (AndroidX, proguard, Firebase guard). Device par test NAHI hua.
2. Backend (Python FastAPI) - free hosting ke liye badla: Cloud Tasks/Secret Manager/Cloud Storage hata diye. Ab Hugging Face Space (free) par chalega. Tests: 10 pass, 0 fail.
3. Hugging Face Space ke liye ready folder: hf-space/ (Dockerfile port 7860, README front matter).
4. Firebase project: astra-ai-6842a (Spark free plan). Android app com.astra.ai registered. Anonymous sign-in ON.
5. Firestore database bana: asia-south1 (Mumbai), production mode.
6. Gemini API key bani (project astra-ai-6842a, Generative Language API) - Hark Vault mein safe.
7. Firebase Admin service account key (JSON) download hui - Hark ke sandbox mein, is zip mein NAHI (secret hai).
8. GitHub Actions workflow: .github/workflows/build-apk.yml (tests + debug APK).

## Baaki hai (pending)
1. Hugging Face account + Space banana, hf-space/ push karna, 4 secrets dalna:
   GEMINI_API_KEY, OTP_ENCRYPTION_KEY (Fernet key), FIREBASE_SERVICE_ACCOUNT_JSON, FIREBASE_PROJECT_ID=astra-ai-6842a
2. Space URL ko app mein ASTRA_BACKEND_URL ke roop mein dalna.
3. GitHub repo banana aur push karna (abhi git repo nahi hai), secret GOOGLE_SERVICES_JSON_B64 dalna, APK build.
4. Firestore composite index: tasks par user_id + created_at.
5. Phone par APK test.
6. Purane files (deploy/deploy_gcp.sh, SETUP_GUIDE_HI.md) abhi Google Cloud wala tarika batate hain - ignore karein, FREE_HOSTING_HI.md dekhein.

## Secrets is zip mein nahi hain
- google-services.json: Firebase console > Project settings > Android app > download.
- Service account JSON: Firebase console > Project settings > Service accounts > Generate new private key.
- Gemini key: console.cloud.google.com > APIs & Services > Credentials (project astra-ai-6842a).

## Dhyan dein
- Free Hugging Face Space idle hone par so jata hai; restart par temporary files aur OTP mit jate hain.
- Kuch bhi deploy ya phone par test nahi hua hai.
