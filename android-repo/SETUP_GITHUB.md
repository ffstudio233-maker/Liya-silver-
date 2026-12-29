# GitHub Actions থেকে Liya Baby APK বানানোর সহজ নিয়ম

এই প্রজেক্টটি (`com.sayem.ai.my`) সরাসরি তোমার Firebase (`assistant-8975e`) ও `app/google-services.json`-এর সাথে রেডি করা আছে।

## ধাপ ১: GitHub-এ ফাইলগুলো পুশ/আপলোড করো
- এই ফোল্ডারের সব ফাইল (`.github/`, `app/` সহ `app/google-services.json`, `gradle/`, `build.gradle.kts`, `settings.gradle.kts`, `gradlew`, `gradle.properties`) তোমার GitHub repo (`ffstudio233-maker/Android`)-এর `main` ব্রাঞ্চে পুশ/আপলোড করো।

## ধাপ ২: Signed Release APK-এর জন্য GitHub Secrets বসাও (Google Sign-In চালু রাখতে)
তোমার GitHub Repo → **Settings → Secrets and variables → Actions → New repository secret**:
1. `KEYSTORE_BASE64`: তোমার `my_release_key.jks` ফাইলটির Base64 কোড:
   ```bash
   base64 -w 0 my_release_key.jks
   ```
   *(Termux/PC-তে এই কমান্ড চালালেই পুরো কোড কপি করতে পারবে।)*
2. `STORE_PASSWORD`: keystore তৈরির সময় দেওয়া পাসওয়ার্ড।
3. `KEY_ALIAS`: key alias নাম (মনে না থাকলে এই কমান্ড দিয়ে দেখে নাও):
   ```bash
   keytool -list -v -keystore my_release_key.jks
   ```
   ওখানে `Alias name:` এর পাশে যে নামটি আছে সেটাই বসাবে।
4. `KEY_PASSWORD`: key পাসওয়ার্ড (সাধারণত `STORE_PASSWORD`-এর মতোই হয়)।

> **সতর্কতা:** কখনোই `.jks` ফাইল বা পাসওয়ার্ড সরাসরি GitHub-এর কোড ফোল্ডারে আপলোড করবে না—শুধু GitHub Secrets-এ রাখবে!

## ধাপ ৩: APK তৈরি ও ডাউনলোড
- GitHub Repo → **Actions → Build Liya Baby APK → Run workflow** চাপো।
- `build_type` হিসেবে **`auto`** অথবা **`debug`** রাখো (Secrets এখনো না বসালেও `Liya-Baby-Debug-APK` তৈরি হবে; `release` শুধু ৪টি Secret বসানোর পর দেবে)।
- ২–৪ মিনিট পর বিল্ড শেষ হলে নিচে **Artifacts** থেকে APK ডাউনলোড করে ফোনে ইনস্টল করো।
- *(Android 11+ ডিভাইসে ইনস্টলের পর Settings → Accessibility → `Liya Baby Full Control` এবং `All Files Access` অন করে নিও।)*
