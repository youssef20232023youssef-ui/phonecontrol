# Phone Control — النسخة العربية أولًا | English below

تطبيق Android (Kotlin + Jetpack Compose) يجعل مساعدًا ذكيًا (Claude / ChatGPT / DeepSeek عبر عميل يدعم MCP) يتحكم في هاتفك عبر **MCP Server حقيقي** مكشوف برابط HTTPS من **Cloudflare Quick Tunnel**، مع **روبوت وماوس مرئيين** فوق الشاشة يوضّحان كل خطوة. الروبوت والفقاعات والمؤشرات والأيقونة كلها من الـ Assets التي أرسلتها (لا تصميمات بديلة).

## ⚠️ اقرأ هذا أولًا (صراحة)
- **هذا الكود كُتب كاملًا لكنه لم يُبنَ ولم يُشغَّل** في بيئة الكتابة (لا يوجد Gradle ولا Android SDK ولا إنترنت هناك). أي خطأ ترجمة صغير ممكن في أول Build؛ إصلاحه سريع لأن الـ CI يعرض الخطأ بالسطر. **لا أدّعي أن شيئًا مُختبَر على جهاز حقيقي.**
- ما تم التحقق منه فعلًا: معالجة الأصول (`tools/import_assets.py` اشتغل وولّد المؤشرات/الأيقونات/الإعدادات)، سلامة XML، توازن الأقواس في كل ملفات Kotlin، وأن كل نصوص `R.string.*` المستخدمة معرّفة بالعربية والإنجليزية.
- ما **لم** يُختبر: الترجمة، كل شيء على الجهاز (الشفافية، الإقران، النفق، الأدوات).

## الطريقة الأسرع للحصول على APK
1. ارفع مجلد المشروع كله إلى مستودع GitHub جديد (فرع `main`).
2. تبويب **Actions** ← يعمل `Build APK` تلقائيًا (أو شغّله يدويًا).
3. نزّل الـ APK من **Artifacts** (`PhoneControl-<version>-universal.apk` أو حسب المعمارية، arm64-v8a لمعظم الهواتف).
4. **توقيع Release (اختياري لكن موصى به):**
   ```bash
   keytool -genkeypair -v -keystore release.jks -alias phonecontrol -keyalg RSA -keysize 2048 -validity 10000
   base64 -w0 release.jks   # انسخ الناتج
   ```
   أضف في Settings ← Secrets and variables ← Actions: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. بدونها يُوقَّع بمفتاح debug وتُذكر هذه الملاحظة في `NOTES.txt`.
5. لإصدار رسمي: `git tag v1.0.0 && git push --tags` ينشئ GitHub Release مع ملفات `sha256`.

> بناء محلي: افتح المجلد في Android Studio (Ladybug أو أحدث) — لكن شغّل أولًا `python3 tools/import_assets.py` ثم `third_party/cloudflared/build.sh app/src/main/jniLibs` (يحتاج Go وإنترنت). بدون الثاني لن يعمل النفق (`libcloudflared.so` ناقص). لا يوجد `gradle-wrapper.jar` في الحزمة لأنه ملف ثنائي لا يمكن توليده هنا: Android Studio يتولى ذلك، أو نفّذ `gradle wrapper --gradle-version 8.9`.

## الاستخدام
1. افتح التطبيق ← **ابدأ** ← اختر اللغة (العربية / English / افتراضي).
2. **معالج الصلاحيات:** اختر طريقة واحدة:
   - **Shizuku:** ثبّت Shizuku وشغّله ثم «طلب الإذن».
   - **التصحيح اللاسلكي (ADB مدمج):** فعّل خيارات المطوّر ← Wireless debugging ← «بدء الإقران» ← من إعدادات النظام اختر «إقران برمز» ← اكتب الرمز في **الإشعار** (RemoteInput). يوجد إدخال يدوي بديل.
   - **إمكانية الوصول فقط:** بلا إعداد خارجي، إمكانيات أقل (لقطة الشاشة تحتاج Android 11+، لا `close_app` ولا `shell_exec`).
   ثم امنح: الظهور فوق التطبيقات، الإشعارات، خدمة إمكانية الوصول، استثناء البطارية (موصى بها)، وقراءة الإشعارات (اختياري).
3. الرئيسية ← زر **إنشاء رابط MCP** (يشغّل الخادم + النفق + الروبوت). انسخ الرابط.
4. **Claude:** Settings ← Connectors ← Add custom connector ← الصق الرابط. (ChatGPT يحتاج خطة/وضع مطوّر يدعم MCP عن بُعد؛ تطبيق DeepSeek الرسمي لا يدعم MCP عن بُعد — استخدم عميلًا يدعمه.)
5. عند أول اتصال يظهر حوار فوق الشاشة: **اسمح / اسمح دائمًا / ارفض / ارفض دائمًا**. لكل عميل سياسة لكل فئة (قراءة/إدخال/ملفات) من شاشة **الاتصالات**.
6. زر **إيقاف الكل** (أو إشعار الخدمة، أو ضغطة مطوّلة على الروبوت) يقطع كل شيء فورًا.
7. اختبار بدون ذكاء اصطناعي: `python3 tools/mcp_smoke_test.py <الرابط> --shot`.

## القيود المعروفة (بصدق)
- **رابط Quick Tunnel يتغير عند كل تشغيل** → حدّث الـ Connector كل مرة.
- **الشفافية:** الروبوت يعتمد على Chromium WebView لتشغيل VP9+Alpha. صفحة *الإعدادات ← اختبار الشفافية* تفحص ذلك. **المسار الاحتياطي (تحويل إلى WebP/PNG sequence) غير منفَّذ**؛ إن فشلت الشفافية على جهاز ما أخبرني بالجهاز/الإصدار.
- **cloudflared** يُبنى من المصدر في CI كملف static (`CGO_ENABLED=0 GOOS=linux`) مع ملف يضبط DNS (بدل NDK و`GOOS=android`)؛ لم يُجرَّب على جهاز. إن فشل التشغيل ستظهر رسالة واضحة في التطبيق.
- مكتبة **libadb-android** (إقران TLS): الإصدار/واجهة الـ API كُتبت من الذاكرة (`libs.versions.toml` → `libadb = 3.1.1` عبر JitPack). إن فشل الحل أو الترجمة عدّل الإصدار هناك. ترخيصها يتطلب مراجعة قبل أي توزيع عام (راجع `NOTICE`).
- لا يوجد IME مرافق: الكتابة العربية تعتمد على الحافظة + لصق (ثم SET_TEXT). الكتابة **تستبدل محتوى الحافظة**.
- أوامر `input` عبر shell تُنشئ عملية لكل أمر (≈100–300ms)، لا اتصال shell دائم.
- الخط Cairo لم يُضمَّن محليًا (لا إنترنت وقت الكتابة): يُنزَّل في CI إن أمكن، وإلا يُستخدم خط النظام.
- حدّ العرض 60fps/خفض تلقائي إلى 30fps وإيقاف الأنيميشن عند إطفاء الشاشة: **غير منفَّذ** (أُوثِّقه هنا بدل ادّعائه).
- Hilt وRoom استُبدلا بمُحدِّد خدمات يدوي وسجل JSON-lines (انظر `docs/DECISIONS.md`).
- `QUERY_ALL_PACKAGES` مطلوبة لسرد التطبيقات (مناسبة للتوزيع الجانبي وليس Google Play).

## الأمان باختصار
الخادم على `127.0.0.1` فقط؛ الرابط يحمل توكنًا عشوائيًا 32 بايت بمقارنة ثابتة الزمن وحد محاولات؛ تدوير التوكن؛ سياسة لكل عميل؛ تأكيد إلزامي للعمليات الحساسة (دفع، حذف، إرسال، صلاحيات، كلمات مرور، `power`، `shell_exec`) حتى مع «اسمح دائمًا»؛ إخفاء كلمات المرور/OTP من الفقاعة والسجل؛ `shell_exec` معطّلة افتراضيًا؛ ملفات ضمن مجلد العمل فقط افتراضيًا. التفاصيل في `docs/SECURITY.md`. **أنت تمنح ذكاءً اصطناعيًا بعيدًا تحكمًا بهاتفك: اربطه فقط بحسابات تثق بها ولا تنشر الرابط.**

---

# English

Phone Control is a Kotlin/Compose Android app exposing a real **MCP server** (Streamable HTTP, `POST /mcp/<token>`) through a **Cloudflare Quick Tunnel**, so an MCP-capable AI (Claude custom connector, etc.) can screenshot, read the UI tree, tap, swipe, type (Unicode), copy/paste, open apps, manage workspace files — while a robot + mouse pointer (the supplied transparent WebM assets and cursor PNGs only) show each step, with per-client Allow/Ask/Deny policies and mandatory confirmation for sensitive actions.

**Honest status:** the code is complete but was **not compiled or run** where it was written (no Gradle/SDK/network). Verified: asset pipeline output, XML validity, bracket balance, string-resource coverage (AR+EN). Everything on-device is untested. Build with the included GitHub Actions workflow (`.github/workflows/build.yml`): it processes assets, builds cloudflared from source for arm64/armv7/x86_64, runs unit tests + lint, builds a signed release (secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`; falls back to the debug key and says so), uploads APKs + sha256, and creates a Release on `v*` tags.

See *Known limits* above (Arabic section) — notably: tunnel URL changes per start; WebP/PNG-sequence alpha fallback not implemented; libadb-android API written from memory; no companion IME; 30fps auto-throttle not implemented.
