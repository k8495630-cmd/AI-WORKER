# AI Worker – User Guide (Hindi)

## ✨ Kya naya hai (v2.0)
- **AI ab kam atakta hai**: Google busy ho (503/429) ya net toot jaye, to app khud 3 baar dobara koshish karta hai (1, 3, 6 second ruk kar). Phir bhi na chale to apne aap doosra model try karta hai. Neeche "Soch raha hoon… / Dobara koshish…" dikhta hai.
- **Naya default model**: `gemini-flash-lite-latest` (zyada free limit, kam busy). Settings → Model mein apna model daal sakte ho, wahi pehle chalega.
- **Saaf Hindi galti-sandesh**: ab English error nahi, seedhi baat – jaise "Google abhi busy hai, thodi der baad try karo", "Internet ya VPN check karo", "API key galat hai…", "Aaj ki free limit khatam, kal try karo".
- **Behtar Form Auto-fill**: Ujjwala (PMUY), SSO Rajasthan jaise sarkari form ke khaane Hindi + English dono naam se pehchaanta hai, dropdown (Rajya, Zila, Ling) bhi chunta hai. Bharne ke baad batata hai "X khaane bhare, Y khaali". Bhare khaane **hare**, khaali khaane **naarangi (orange)** dikhte hain.
- **Nayi jankari ke khaane**: Pati/Patni ka naam, Aadhaar, Gaon, Bank khata number, IFSC.
- **Backup / Restore**: Settings → "Backup banao" aur "Backup se wapas laao".

## 1. APK install karna
1. GitHub repo kholo → **Releases** → sabse naya "AI Worker build" → `AI-Worker-release.apk` download karo.
2. File kholo. "Unknown apps" ki anumati maange to Chrome/Files ko **Allow** karo.
3. Install dabao.

## 2. Pehli baar setup
1. App kholte hi **Notifications Allow** karo.
2. **Settings** tab → "Key banao" → Google se login → "Create API key" → copy → app mein paste → Save.
   Model khaane mein `gemini-flash-lite-latest` rehne do (ya apna pasand ka model likho).
3. **Form → Meri jankari** mein apni details bharo aur Save karo (password/OTP kabhi nahi).
4. Realme: Settings → Battery → App battery management → AI Worker → background activity + auto launch ON.

## 3. Kya kya kar sakta hai
- **Chat**: Hindi/English/Hinglish mein likho ya mic dabakar bolo. Jaise "Instagram kholo", "kal subah 7 baje paani peene ki yaad dilana", "Jaipur ka mausam search karo".
  Har kaam se pehle app "Haan, karo" poochta hai. "Roko" se beech mein band kar sakte ho.
- **Kaam (Tasks)**: ek baar / roz / har hafte reminder, history, safal/fail ginti.
- **Instagram**: photo/video chuno → caption + hashtag banao → Instagram mein bhejo. Aakhri Share aap khud dabate ho.
- **Form**: koi bhi website (jaise SSO Rajasthan, PMUY Ujjwala) app ke andar kholo → "Auto-fill karo" → check karo → Submit/OTP/CAPTCHA khud.
  - Naam, pita/pati ka naam, mobile, Aadhaar, janm tithi, ling, pincode, gaon, zila, rajya, pata, email, bank khata/IFSC – jo "Meri jankari" mein save hai wahi bharta hai.
  - Upar likha aata hai: "**X khaane bhare, Y khaali**". Hare khaane bhar gaye, **naarangi** khaane aapko khud bharne hain.
  - Zila/tehsil ki list Rajya chunne ke baad khulti ho to "Auto-fill karo" **dobara** dabao.
  - App kabhi Submit nahi dabata, aur OTP / CAPTCHA / password ko kabhi nahi chhoota.
- **Settings**: Hindi/English, Dark/Light, jawab bol kar sunana, Backup/Restore, saara data mitana.

## 4. Backup aur Restore
- **Backup banao**: Settings → "Backup banao" → jagah chuno (jaise **Downloads**) → Save. File ka naam `ai-worker-backup-TAAREEKH.json` hota hai.
  Isme kaam/reminders, history aur "Meri jankari" hoti hai. **API key backup mein nahi jaati** – naye phone mein key dobara daalni hogi.
- **Backup se wapas laao**: Settings → "Backup se wapas laao" → wo `.json` file chuno. Reminders apne aap dobara set ho jaate hain.
- Dhyan do: backup file mein Aadhaar/bank jaisi jankari ho sakti hai – ise kisi ko na bhejo.

## 5. Galti aaye to kya karein
| Sandesh | Matlab / kya karein |
|---|---|
| Google abhi busy hai, thodi der baad try karo | Google ke server bhare hain. 1-2 minute baad bhejo. |
| Internet ya VPN check karo | Net chalu karo, VPN band karke dekho. |
| API key galat hai, Settings mein nayi key daalo | aistudio.google.com se nayi key banao aur Settings mein Save karo. |
| Aaj ki free limit khatam, kal try karo | Free limit poori ho gayi, kal fir chalega. |
| Model ka naam galat hai | Settings → Model mein `gemini-flash-lite-latest` likho. |

## 6. Abhi kya nahi hai (agla version)
- Doosre apps ke andar khud button dabana (Accessibility service) – abhi app sirf kholta hai.
- Instagram par bina aapke tap ke post – Instagram ki policy isko allow nahi karti.
