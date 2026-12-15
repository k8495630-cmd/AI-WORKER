# Astra AI — Free Hosting (₹0) Notes

Backend ab **Hugging Face Space (Docker, free CPU)** + **Firebase Spark (free)** par chalega. Google Cloud billing ki zarurat nahi.

## Kya badla
- **Cloud Tasks hata diya** → ab app ke andar hi ek asyncio queue hai (`app/task_queue.py`). Ek saath default 2 browser tasks chalte hain (`MAX_CONCURRENT_TASKS`). Space restart hone par Firestore se QUEUED/RUNNING tasks dobara queue me daal diye jaate hain.
- **Secret Manager hata diya** → saare secrets sirf environment variables (HF Space Secrets) se aate hain.
- **Cloud/Firebase Storage hata diya** → attachments `/tmp/astra_uploads` me temporary file ban kar rehte hain. Task khatam (complete/fail/cancel) hote hi delete, warna 24 ghante me auto-delete. Screenshot sirf Firestore task doc me (base64) rehta hai.
- **Firebase Admin** ab `FIREBASE_SERVICE_ACCOUNT_JSON` se start hota hai (`app/firebase_init.py`). Firestore, Login token check aur FCM notification — teeno Spark plan par free hain.
- **Dockerfile**: user uid 1000, port 7860, HOME=/home/user (HF ke rules).
- **Security same hai**: CAPTCHA bypass nahi, OTP sirf RAM me Fernet encrypt + 180 sec, payment/final submit se pehle WAITING_FOR_APPROVAL, sirf ALLOWED_AUTOMATION_DOMAINS, logs me OTP/token redact.
- Chhota fix: approval wala step (jaise final "Pay/Submit" click) pehle approve hone ke baad **skip** ho jaata tha; ab approve ke baad wahi step chalta hai, aur approval ek hi baar use hota hai.
- `requirements.txt` se google-cloud-tasks / secret-manager / storage aur pytest hata diye (pytest ab `requirements-dev.txt` me).

## Space ke Secrets (Settings → Variables and secrets)
| Naam | Kya daalna hai |
|---|---|
| `GEMINI_API_KEY` | Google AI Studio ki free API key |
| `OTP_ENCRYPTION_KEY` | Fernet key — `python -c "from cryptography.fernet import Fernet;print(Fernet.generate_key().decode())"` |
| `FIREBASE_SERVICE_ACCOUNT_JSON` | Firebase Console → Project settings → Service accounts → "Generate new private key" wali **puri JSON file ka text** |
| `FIREBASE_PROJECT_ID` | `astra-ai-6842a` |

Optional: `ALLOWED_AUTOMATION_DOMAINS` (jaise `gov.in,nic.in`), `MAX_CONCURRENT_TASKS`, `OTP_TTL_SECONDS`.

## Deploy kaise
1. huggingface.co par new Space → SDK **Docker** → naam `astra-ai-backend`.
2. `hf-space/` folder ki saari files (Dockerfile, requirements.txt, app/, README.md) us Space repo me push karein.
3. Upar wale Secrets daalein. Check: `https://<user>-astra-ai-backend.hf.space/health`
4. GitHub repo me `ASTRA_BACKEND_URL` = `https://<user>-astra-ai-backend.hf.space/` set karke APK build karein.

## Dhyan rakhein
- Free Space ~48 ghante bina use ke so jaata hai; pehli request par jaagne me 1–2 minute lag sakte hain.
- Space restart par `/tmp` (attachments) aur RAM ke OTP mit jaate hain — user ko OTP dobara dena pad sakta hai.
- OTP/approval ke baad task naye browser me resume hota hai (pehle ke NAVIGATE URLs dobara khulte hain); jo site OTP ko usi browser session se jodti hai wahan flow fail ho sakta hai.
- Firestore free limit: 50k reads / 20k writes per din — personal use ke liye kaafi.
