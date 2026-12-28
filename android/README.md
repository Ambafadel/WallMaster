# WallMaster for Android

تطبيق Android أصلي (Java، واجهات نظام فقط — بدون AndroidX) يغيّر خلفية
الشاشة الرئيسية وشاشة القفل تلقائيًا.

Native Android app (Java, framework APIs only — no AndroidX) that automatically
changes the home screen and lock screen wallpapers.

## Features / الميزات

- Pick one or many images; they are copied into the app's internal storage so
  rotation keeps working even if the originals move.
- Apply now to home only, lock only, or both
  (`WallpaperManager.FLAG_SYSTEM` / `FLAG_LOCK`).
- Automatic rotation every hour / 6 hours / daily / weekly via
  `AlarmManager.setRepeating` (inexact — no exact-alarm permission needed,
  battery friendly).
- Rotation resumes after reboot (`BootReceiver`).
- Never repeats the same image twice in a row when an alternative exists.
- Images are decoded downscaled (longest side ≤ 2560px) to bound memory.

## Build / البناء

This sandbox has no Java/Android SDK, so the APK was **not** built here.
Build it on your machine:

1. Install **Android Studio** (Ladybug or newer) with SDK 34.
2. Open the `android/` folder in Android Studio and let it sync
   (it generates the Gradle wrapper if needed), **or** from a terminal with
   Gradle 8.9 installed: `cd android && gradle wrapper && ./gradlew assembleDebug`.
3. The debug APK lands at `android/app/build/outputs/apk/debug/app-debug.apk`.
4. Install on a device/emulator running **Android 8.0 (API 26) or newer**,
   open WallMaster, pick images, then use the apply / auto-rotate buttons.

Permissions used: `SET_WALLPAPER` (change wallpapers) and
`RECEIVE_BOOT_COMPLETED` (resume rotation after reboot) — both are normal
permissions; no runtime prompt is required for the wallpaper permission to
*set* a user-chosen image.

## Notes / ملاحظات

- Source layout: `app/src/main/java/com/wallmaster/app/`
  - `MainActivity` — UI (built programmatically, no layout XML)
  - `WallpaperApplier` — image choice + `WallpaperManager.setBitmap`
  - `RotationScheduler` / `RotationReceiver` — periodic rotation alarm
  - `BootReceiver` — re-arm after reboot
- The Python core (`../wallmaster/`) cannot set Android wallpapers from a
  shell — that is why this native app exists. See `../wallmaster/backends/android.py`.
