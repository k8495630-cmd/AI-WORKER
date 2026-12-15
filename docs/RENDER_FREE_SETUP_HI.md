# Astra AI backend — Render FREE par chalao (₹0, card nahi chahiye)

Backend (`backend/` folder) ab **Render ke Free Web Service** par chalta hai. Firebase project `astra-ai-6842a` (Spark, free) wahi rahega.
Hugging Face wala folder `hf-space/` bhi repo me hai, par Docker Spaces ab paid hain, isliye abhi Render use karo.

---

## Step 1 — Render account (GitHub se, bina card)
1. https://render.com kholo → **Get Started** → **GitHub** se sign up karo (card nahi maangta free plan ke liye).
2. Render GitHub access maangega → **Only select repositories** → `k8495630-cmd/AI-WORKER` chuno → **Install/Authorize**.
   (Baad me badalna ho to: GitHub → Settings → Applications → Render → Configure.)

## Step 2 — Service banao (2 tarike, koi ek)

### Tarika A — Blueprint (aasaan, `render.yaml` se)
1. Render dashboard → **New +** → **Blueprint**.
2. Repo `AI-WORKER` chuno, **Branch: `astra`** chuno (render.yaml isi branch ke root me hai).
3. Render 3 secrets maangega (neeche Step 3 dekho) — teeno paste karo → **Apply / Deploy Blueprint**.

### Tarika B — Manual Web Service
1. **New +** → **Web Service** → repo `AI-WORKER`.
2. Settings:
   - **Branch:** `astra`
   - **Root Directory:** `backend`
   - **Language/Runtime:** `Docker` (Dockerfile path `./Dockerfile`)
   - **Region:** Singapore (India ke paas)
   - **Instance Type:** **Free**
   - **Health Check Path:** `/health` (Advanced me)
3. **Environment Variables** me Step 3 wale sab daalo → **Create Web Service**.

## Step 3 — Secrets / Environment variables (exact naam)
| Naam | Value |
|---|---|
| `GEMINI_API_KEY` | Google AI Studio (https://aistudio.google.com/apikey) ki free key |
| `OTP_ENCRYPTION_KEY` | Fernet key (neeche dekho kaise banaye) |
| `FIREBASE_SERVICE_ACCOUNT_JSON` | Service account JSON file ka **pura text** (neeche) |
| `FIREBASE_PROJECT_ID` | `astra-ai-6842a` (Blueprint me pehle se set) |
| `MAX_CONCURRENT_TASKS` | `1` (Blueprint me pehle se set — 512 MB RAM me ek hi browser) |

Optional: `ALLOWED_AUTOMATION_DOMAINS` (jaise `gov.in,nic.in`), `OTP_TTL_SECONDS` (default 180), `CHROMIUM_LOW_MEMORY` (default `1`).

**Fernet key kaise banaye** (kisi bhi computer par Python ho to):
```
pip install cryptography
python -c "from cryptography.fernet import Fernet; print(Fernet.generate_key().decode())"
```
Jo line print ho (lagbhag 44 characters, `=` par khatam), wahi `OTP_ENCRYPTION_KEY` hai. Ise sambhal ke rakho, kisi ko mat bhejo.

**Service account JSON kaise milega:**
Firebase Console → project `astra-ai-6842a` → ⚙️ **Project settings** → **Service accounts** tab → **Generate new private key** → JSON file download hogi. Us file ko Notepad me kholo, **pura text copy** karke `FIREBASE_SERVICE_ACCOUNT_JSON` me paste karo. Ye file GitHub par kabhi commit mat karna.

## Step 4 — Deploy ka wait + check
1. Pehli build me 5–10 minute lagte hain (Playwright image badi hai). **Logs** me `Application startup complete` dikhe to ready.
2. Browser me kholo: `https://<service-name>.onrender.com/health` (Blueprint ka naam `astra-ai-backend` hai, URL dashboard ke upar dikhega).
3. Aisa aana chahiye: `"status":"ok"`, `"gemini_configured":true`, `"firebase_configured":true`. Agar `false` hai to us secret ko dobara check karo (Environment tab → edit → **Save, rebuild and deploy**).

## Step 5 — GitHub me URL aur Firebase file daalo, APK dobara banao
GitHub → repo `AI-WORKER` → **Settings** → **Secrets and variables** → **Actions**:
1. **Variables** tab → **New repository variable**
   - Name: `ASTRA_BACKEND_URL`
   - Value: `https://<service-name>.onrender.com/` (aakhir me `/` ho to best; na ho to build khud laga deta hai)
2. **Secrets** tab → **New repository secret**
   - Name: **`GOOGLE_SERVICES_JSON`** (yahi naam workflow padhta hai — `_B64` wala NAHI)
   - Value: Firebase Console → Project settings → General → Android app `com.astra.ai` → **google-services.json** download → file ka **pura text** (plain JSON, base64 nahi) paste.
3. **Actions** tab → **Astra AI - Build APK** → **Run workflow** → branch `astra`. Naya release `astra-build-N` banega, usme APK.

## Step 6 — Firestore index (ek baar)
Tasks list ke liye composite index chahiye: collection **`tasks`**, fields **`user_id` (Ascending)** + **`created_at` (Descending)**.
Firebase Console → Firestore → **Indexes** → **Composite** → **Create index**. (Ya pehli baar tasks list fail ho to Render logs me jo link aata hai use khol ke "Create" dabao.)

## Dhyan rakhein (Free plan ki limits)
- **15 minute koi request na aaye to service so jaati hai.** Agli request par jaagne me ~1 minute lagta hai — app ka pehla message slow lagega, phir normal.
- **512 MB RAM, 0.1 CPU.** Isliye ek waqt me sirf 1 browser task (`MAX_CONCURRENT_TASKS=1`) aur Chromium low-memory mode (`--single-process`). Bhaari websites slow ya kabhi crash ho sakti hain.
- Restart/sleep par `/tmp` ke attachments aur RAM wale OTP mit jaate hain — OTP dobara dena pad sakta hai. QUEUED/RUNNING tasks Firestore se wapas queue me aa jaate hain.
- Free plan me har mahine 750 free instance-hours milte hain (ek service 24x7 ke liye kaafi).
- Purani Google Cloud wali guides (`docs/SETUP_FREE_TIER.md`, `deploy/deploy_gcp.sh`) ab **outdated** hain.
