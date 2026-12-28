# WallMaster for Android

تطبيق Android أصلي (Java، واجهات نظام فقط — بدون AndroidX) يغيّر خلفية
الشاشة الرئيسية وشاشة القفل تلقائيًا — **بمجموعتي صور ومجالي تدوير مستقلين تمامًا**.

Native Android app (Java, framework APIs only — no AndroidX) that automatically
changes the home screen and lock screen wallpapers, with **fully separate
image sets and schedules per screen**.

## ⭐ جديد في 1.2.0

- **📁 مجلد كامل لكل شاشة** — اربط مجلد صور (ألبوم) لكل شاشة عبر منتقي مجلدات
  النظام (SAF) مع إذن دائم؛ الصور الجديدة في المجلد تظهر تلقائيًا عند فتح
  التطبيق (تُنسخ داخليًا فتعمل حتى لو نُقلت الأصول)، مع زر مزامنة فورية وإلغاء ربط.
- **🔄 فاصل زمني مستقل لكل شاشة** — منبّهان منفصلان: مثلًا الرئيسية يوميًا
  والقفل كل ساعة، كلٌّ بمفتاح تفعيل خاص.
- **🔔 إشعار دائم + ودجت شاشة رئيسية** — أثناء عمل التدوير يظهر إشعار بأزرار
  «الخلفية التالية» و«تراجع»، وودجت على الشاشة الرئيسية بعدّاد الصور وزر التالية.
- **↩ تراجع** — زر لإعادة الصورة السابقة لأي شاشة (وأيضًا من الإشعار).
- **⛶ معاينة ملء الشاشة** — لمس الصورة المصغّرة يفتحها كبيرة مع اختيار ملاءمة
  الشاشة: قصّ ذكي (fill) / احتواء كامل (fit) / تمديد (stretch) — تُحفظ لكل شاشة.
- **🌐 مكتبة إنترنت (Picsum)** — تصفّح صورًا جاهزة ونزّل أيًّا منها لمجموعة
  الرئيسية أو القفل بلمسة.
- **💾 نسخة احتياطية** — تصدير/استيراد كل شيء (الصور + الإعدادات + الفواصل +
  الملاءمة) كملف zip واحد عبر منتقي ملفات النظام.

## الميزات (1.1.0 وما قبلها)

- **🏠 / 🔒 مجموعتا صور مستقلتان**: صور محددة للرئيسية وأخرى مختلفة للقفل؛
  كل شاشة تُدوَّر وتُطبَّق من مجموعتها فقط وبعلامة "آخر مطبقة" خاصة بها.
- شرائط مصغّرات: لمس صورة = معاينة وتطبيق، ✕ = حذف، إطار أخضر = الحالية الآن،
  ومسح كامل لكل مجموعة.
- تدوير تلقائي عبر `AlarmManager.setRepeating` (غير دقيق — بلا إذن منبّهات
  دقيقة، موفّر للبطارية)، يستأنف بعد إعادة التشغيل (`BootReceiver`).
- لا تكرار لنفس الصورة مرتين متتاليتين على نفس الشاشة عند وجود بديل.
- فك ترميز مصغّر (≤240px) للمعاينة و≤2560px للخلفية لتوفير الذاكرة.
- أيقونة تكيفية + واجهة عربية داكنة متدرجة ببطاقات.
- الترقية من 1.0.0/1.1.0 آمنة: الإعدادات والصور القديمة تُرحَّل تلقائيًا.

## ☁️ الحصول على التطبيق

**الأسهل — إصدار رسمي برابط ثابت:** صفحة
[Releases](https://github.com/Ambafadel/WallMaster/releases) فيها أحدث APK
موقّع جاهز للتثبيت المباشر.

**أو بناء تلقائي لكل دفعة:** كل push لكود الأندرويد يُبنى عبر GitHub Actions
(`.github/workflows/android.yml`): افتح آخر تشغيل ناجح ←
**Artifacts ← `WallMaster-debug-apk`** ← استخرج `app-debug.apk` وثبّته
(قد تحتاج السماح بالتثبيت من المتصفح/مدير الملفات مرة واحدة).
الـAPK التجريبي موقّع بمفتاح مؤقت يتغير كل بناء — للتحديث فوق نسخة سابقة
احذفها أولًا، أو استخدم إصدار Releases الموقّع بثبات (بالأسفل).

## 🔏 الإصدارات الرسمية الموقّعة (للمالك)

`.github/workflows/release.yml` يبني APK موقّعًا وينشره على GitHub Release
برابط تنزيل ثابت. لتوقيع **ثابت** عبر الإصدارات (فيعمل التحديث المباشر):

1. أنشئ مفتاح توقيعك مرة واحدة على حاسوبك (يبقى عندك فقط):
   ```bash
   keytool -genkeypair -keystore wallmaster-release.keystore -alias wallmaster \
     -keyalg RSA -keysize 2048 -validity 10000 \
     -dname "CN=WallMaster, O=WallMaster, C=YE"
   ```
   (أو من Android Studio: Build ← Generate Signed App Bundle/APK)
2. أضف إلى **Settings ← Secrets and variables ← Actions** في GitHub:
   - `WALLMASTER_KEYSTORE_B64` = ناتج `base64 -w0 wallmaster-release.keystore`
   - `WALLMASTER_KEY_ALIAS` / `WALLMASTER_KEY_PASSWORD` / `WALLMASTER_STORE_PASSWORD`
3. شغّل Workflow ‏«Android Release» يدويًا بإعطائه رقم الإصدار (مثل `v1.3.0`)،
   أو ادفع وسمًا `v*` — سيُنشأ Release ويُرفق به الـAPK.

⚠️ بدون الأسرار يولّد الـWorkflow مفتاحًا مؤقتًا لهذا التشغيل فقط (مع تحذير
واضح في السجل) — الـAPK يعمل، لكن توقيعه لن يطابق إصدارات لاحقة.
ملفا `release.keystore` و`keystore.properties` مُدرَجان في `.gitignore` —
**لا تضعهما في المستودع أبدًا**.

## 🛠️ البناء محليًا (اختياري)

هذه البيئة بلا Java/Android SDK، لذا البناء يتم عبر GitHub Actions (أعلاه).
للبناء على جهازك:

1. ثبّت **Android Studio** (Ladybug+) مع SDK 34.
2. افتح مجلد `android/` واتركه يزامن (يولّد Gradle wrapper عند الحاجة)، أو
   من الطرفية مع Gradle 8.9: `cd android && gradle wrapper && ./gradlew assembleDebug`.
3. الـAPK في `android/app/build/outputs/apk/debug/app-debug.apk` — Android 8.0+ (API 26).

الأذونات: `SET_WALLPAPER` (تغيير الخلفية)، `RECEIVE_BOOT_COMPLETED` (استئناف
بعد إعادة التشغيل)، `INTERNET` (مكتبة Picsum)، `POST_NOTIFICATIONS` (إشعار
التدوير — يُطلب عند التشغيل على Android 13+). إذن مجلد الصور عبر SAF يُطلب
من منتقي النظام نفسه.

## Source layout / بنية الكود

`app/src/main/java/com/wallmaster/app/`

- `MainActivity` — الواجهة الكاملة: بطاقتا الشاشتين (اختيار فردي/مجلد/مزامنة)،
  بطاقة التدوير بفاصلين مستقلين، مكتبة الإنترنت، النسخ الاحتياطي، الحالة
- `WallpaperApplier` — مجموعتا الصور لكل شاشة، مزامنة مجلدات SAF،
  تجهيز الملاءمة (fill/fit/stretch)، تطبيق/تراجع، ترحيل v1.0
- `RotationScheduler` / `RotationReceiver` — منبّهان مستقلان لكل شاشة
- `NotificationHelper` / `QuickActionReceiver` — الإشعار الدائم وأزراره السريعة
- `WallpaperWidgetProvider` — ودجت الشاشة الرئيسية
- `PreviewActivity` — معاينة ملء الشاشة مع منتقي الملاءمة
- `BootReceiver` — إعادة تشغيل المنبّهين بعد الإقلاع

نواة Python (في `../wallmaster/`) لا تستطيع ضبط خلفيات Android من الشل —
لهذا يوجد هذا التطبيق الأصلي (انظر `../wallmaster/backends/android.py`).
