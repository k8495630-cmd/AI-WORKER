> ⚠️ **OUTDATED (15 Dec 2026):** Ye purana Google Cloud (card wala) tarika hai. Ab backend Render Free par chalta hai — dekho [RENDER_FREE_SETUP_HI.md](RENDER_FREE_SETUP_HI.md).

# Astra AI — Free Tier Setup Guide (Hinglish)

Ye guide aapko step-by-step batati hai ki Astra AI ko **free** mein kaise chalana hai.
Abhi bina setup ke bhi APK build hota hai aur install hota hai, lekin chat mein
**"Backend/Firebase setup pending"** message aayega. Neeche ke steps ke baad app poora kaam karega.

---

## Step 0 — APK abhi kaise milega
1. GitHub repo → **Releases** → latest `astra-build-N` release kholo.
2. `AstraAI-debug-build-N.apk` download karo → phone pe install karo ("Unknown sources" allow karna padega).

---

## Step 1 — Google Cloud Free Trial lo
1. https://cloud.google.com/free pe jao → **Get started for free**.
2. Google account se login karo, country India, aur **card verify** karo.
   - Card pe ek chhota sa temporary **hold/verification charge** lagta hai jo wapas aa jata hai.
   - Aapko **$300 credit, 90 din** ke liye milta hai. Trial khatam hone par automatically paise nahi katte jab tak aap khud "Upgrade" na karo.
3. Ek naya **Project** banao (jaise `astra-ai-123`). Project ID note kar lo.

---

## Step 2 — Firebase project + google-services.json
1. https://console.firebase.google.com → **Add project** → wahi Google Cloud project choose karo.
2. **Add app → Android**:
   - Package name: **`com.astra.ai`** (bilkul yahi likhna)
   - Register app → **google-services.json download** karo.
3. Firebase console mein **Authentication → Sign-in method → Anonymous → Enable** karo.
4. Firestore: **Build → Firestore Database** (deploy script bhi bana deta hai).
5. GitHub pe json ko secret banao:
   - Repo → **Settings → Secrets and variables → Actions → Secrets → New repository secret**
   - Name: **`GOOGLE_SERVICES_JSON`**
   - Value: google-services.json ka **poora content** copy-paste karo.
   - ⚠️ Ye file repo mein commit mat karna.

---

## Step 3 — Free Gemini API key
1. https://aistudio.google.com/apikey pe jao → **Create API key**.
2. Key copy karo (kisi ko share mat karna). Ye free tier pe kaam karti hai (rate limits ke saath).

---

## Step 4 — Backend deploy (Cloud Shell se)
1. https://console.cloud.google.com pe top-right mein **Cloud Shell (>_ icon)** kholo.
2. Ye commands chalao:
   ```bash
   git clone -b astra https://github.com/k8495630-cmd/AI-WORKER.git
   cd AI-WORKER/deploy
   chmod +x deploy_gcp.sh
   GCP_PROJECT_ID=apna-project-id GEMINI_API_KEY=apni-gemini-key ./deploy_gcp.sh
   ```
3. Script ye sab karta hai:
   - APIs enable (Cloud Run, Firestore, Secret Manager, Cloud Tasks, Storage, Cloud Build)
   - Firestore (default) DB, Storage bucket, Cloud Tasks queue
   - Secrets: `GEMINI_API_KEY` (aapki key) + `OTP_ENCRYPTION_KEY` (auto-generate)
   - Cloud Run deploy with **`--min-instances 0`** (idle pe zero cost), `--max-instances 2`
   - Region default **`us-central1`** (Tier-1, sabse sasta; Cloud Storage always-free bhi yahin milta hai). Change karna ho to `GCP_REGION=...` do.
4. End mein script **Backend URL** print karega, jaise `https://astra-backend-abc123-uc.a.run.app`.
5. Check: `curl https://...run.app/health` → `{"status":"ok", "ai_configured": true}` aana chahiye.

---

## Step 5 — GitHub mein backend URL daalo
1. Repo → **Settings → Secrets and variables → Actions → Variables → New repository variable**
2. Name: **`ASTRA_BACKEND_URL`**, Value: Step 4 wala URL.

---

## Step 6 — Workflow dobara chalao
1. Repo → **Actions → "Astra AI - Build APK" → Run workflow** (branch: `astra`).
2. Green hone ke baad naya release `astra-build-N` banega → naya debug APK install karo.
3. Ab chat mein asli Gemini replies aayenge; setup-pending message nahi aayega.

---

## ⚠️ Free limits ka dhyan rakho
- **Playwright (cloud browser)** heavy hai: har task 2 GiB RAM + CPU kha jata hai. Bahut zyada tasks chalaoge to Cloud Run ka free quota (approx 180k vCPU-sec / 360k GiB-sec per month) jaldi khatam ho sakta hai — phir $300 credit se kategaa.
- **Cloud Tasks, Firestore reads/writes, Storage** ke bhi free limits hain; heavy use pe charge ho sakta hai.
- Gemini free tier pe per-minute/per-day request limits hain.
- **Budget alert** zaroor lagao: Billing → Budgets & alerts → ₹500 jaisa budget.
- Kaam na ho to Cloud Run service delete kar sakte ho: `gcloud run services delete astra-backend --region us-central1`.

## Security notes
- App CAPTCHA ya OTP **bypass nahi karta** — OTP aap khud app mein daalte ho, payment/final submit se pehle aapka **Approve** zaroori hai.
- Release APK abhi **unsigned** hai; install ke liye **debug APK** use karo.
