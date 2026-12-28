# WallMaster for Android

تطبيق Android أصلي (Java، واجهات نظام فقط — بدون AndroidX) يغيّر خلفية
الشاشة الرئيسية وشاشة القفل تلقائيًا — **بمجموعتي صور مستقلتين تمامًا**.

Native Android app (Java, framework APIs only — no AndroidX) that automatically
changes the home screen and lock screen wallpapers, with **fully separate
image sets per screen**.

## ⭐ الجديد في 1.1.0: صور مختلفة لكل شاشة

- **🏠 الشاشة الرئيسية لها صورها** — اختر لها صورًا محددة من بطاقتها الخاصة.
- **🔒 شاشة القفل لها صورها** — اختر لها صورًا أخرى مختلفة تمامًا.
- التدوير لكل شاشة يأخذ من **مجموعتها هي فقط**، و"آخر صورة مطبقة" تُحفظ لكل
  شاشة على حدة، فلا تختلط المجموعتان أبدًا.
- الترقية من 1.0.0 تلقائية: صور الإصدار القديم تُنقل إلى مجموعة الشاشة الرئيسية.

## Features / الميزات

- Per-screen cards with **thumbnail strips**: tap any thumbnail to apply that
  exact image to its screen right now; the ✕ badge deletes it; a green ring
  marks the currently applied image; per-set "clear all" action.
- Apply the next image to home only, lock only, or both
  (`WallpaperManager.FLAG_SYSTEM` / `FLAG_LOCK`).
- Automatic rotation every hour / 6 hours / daily / weekly via
  `AlarmManager.setRepeating` (inexact — no exact-alarm permission needed,
  battery friendly), with **independent on/off switches per screen**.
- Rotation resumes after reboot (`BootReceiver`).
- Never repeats the same image twice in a row on the same screen when an
  alternative exists.
- Images are decoded downscaled (longest side ≤ 2560px) to bound memory;
  thumbnails are decoded at 240px for the gallery strips.
- Adaptive launcher icon + dark gradient card UI, fully in Arabic (RTL-friendly).

## ☁️ أسهل طريقة للحصول على التطبيق (بدون حاسوب)

كل دفعة (push) إلى كود الأندرويد تُبنى تلقائيًا عبر GitHub Actions
(`.github/workflows/android.yml`):

1. افتح صفحة آخر تشغيل ناجح في تبويب **Actions** في المستودع.
2. انزل إلى **Artifacts** واضغط **`WallMaster-debug-apk`** لتنزيل ملف zip.
3. استخرج **`app-debug.apk`** وثبّته على الجوال (قد تحتاج السماح بالتثبيت
   من المتصفح/مدير الملفات مرة واحدة).
4. افتح WallMaster، أضف صور الشاشة الرئيسية من بطاقتها، وصور شاشة القفل من
   بطاقتها، فعّل التدوير واختر الفاصل الزمني.

## 🛠️ البناء محليًا (اختياري)

This sandbox has no Java/Android SDK, so the APK is built by GitHub Actions
(see above). To build on your own machine instead:

1. Install **Android Studio** (Ladybug or newer) with SDK 34.
2. Open the `android/` folder in Android Studio and let it sync
   (it generates the Gradle wrapper if needed), **or** from a terminal with
   Gradle 8.9 installed: `cd android && gradle wrapper && ./gradlew assembleDebug`.
3. The debug APK lands at `android/app/build/outputs/apk/debug/app-debug.apk`.
4. Install on a device/emulator running **Android 8.0 (API 26) or newer**,
   open WallMaster, add home images in the home card and lock images in the
   lock card, then use the apply / auto-rotate controls.

Permissions used: `SET_WALLPAPER` (change wallpapers) and
`RECEIVE_BOOT_COMPLETED` (resume rotation after reboot) — both are normal
permissions; no runtime prompt is required for the wallpaper permission to
*set* a user-chosen image.

## Source layout / بنية الكود

`app/src/main/java/com/wallmaster/app/`

- `MainActivity` — UI (built programmatically, no layout XML): per-screen
  cards + thumbnail strips, rotation card, status card
- `WallpaperApplier` — per-target image sets/folders, next-pick logic,
  `WallpaperManager.setBitmap`, thumbnails, v1.0 migration
- `RotationScheduler` / `RotationReceiver` — periodic per-screen rotation alarm
- `BootReceiver` — re-arm after reboot

The Python core (`../wallmaster/`) cannot set Android wallpapers from a
shell — that is why this native app exists. See `../wallmaster/backends/android.py`.
Debug APKs are signed with the debug key (personal use / direct install).
