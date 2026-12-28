# WallMaster

**Automatically change home screen and lock screen wallpapers.**
Private, dependency-free (Python standard library) wallpaper rotator for
Windows, macOS and Linux, a web control panel, and a native Android app.

**تغيير خلفية الشاشة الرئيسية وشاشة القفل تلقائيًا** — اختر مجلد صورك، وسيقوم
WallMaster بتدوير الخلفيات تلقائيًا على الشاشة الرئيسية (سطح المكتب) وشاشة
القفل، بدون تكرار، ووفق الفاصل الزمني الذي تختاره.

## ✨ الميزات

- 🔄 **تدوير تلقائي** كل دقيقة (تجريبي) حتى أسبوعيًا — عبر `wallmaster daemon`
  على الحاسوب، أو من داخل التطبيق على Android.
- 🎯 **الشاشات المستهدفة**: الرئيسية فقط، القفل فقط، أو الشاشتان معًا.
- 🎲 **عشوائي بدون تكرار** (Shuffle Bag): كل صورة تظهر مرة قبل أي تكرار،
  وحالة التوزيع تُحفظ عبر إغلاق البرنامج وإعادة تشغيله.
- 🖼️ **ملاءمة ذكية للشاشة**: قصّ من المنتصف (fill) أو احتواء (fit) أو تمديد
  (stretch) — عند تثبيت Pillow اختياريًا.
- 🧩 **بدون أي مكتبات خارجية إلزامية**: النواة Python stdlib فقط.
- 🌐 **لوحة تحكم ويب** عربية: معاينة الصور، رفع بالسحب والإفلات، إعدادات
  مستقلة لكل شاشة، تطبيق فوري، وسجلّ.
- 🤖 **تطبيق Android أصلي** في [`android/`](android/README.md) (1.2.0):
  **مجموعتا صور ومجالا تدوير مستقلان** للشاشة الرئيسية والقفل — مجلد كامل
  مرتبط لكل شاشة، معاينة ملء الشاشة بملاءمة (قصّ/احتواء/تمديد)، إشعار وودجت
  بأزرار سريعة وتراجع، مكتبة إنترنت، ونسخ احتياطي zip.

## 🖥️ المنصات المدعومة

| المنصة | الشاشة الرئيسية / سطح المكتب | شاشة القفل | كيف؟ |
|---|---|---|---|
| Windows | ✅ | ✅ (WinRT عبر PowerShell) | `SystemParametersInfoW` + `LockScreen.SetImageFileAsync` |
| macOS | ✅ | تتبع سطح المكتب | Finder عبر AppleScript |
| Linux (GNOME/KDE/XFCE) | ✅ | تتبع سطح المكتب* | `gsettings` / `plasma-apply-wallpaperimage` / `xfconf-query` |
| Android | ✅ | ✅ | التطبيق الأصلي في `android/` عبر `WallpaperManager` |
| iOS | ❌ برمجيًا | ❌ برمجيًا | Apple تمنع تغيير الخلفية برمجيًا؛ استخدم Shortcuts |

\* على GNOME تُضبط صورة سطح المكتب الداكنة (`picture-uri-dark`) لشاشة القفل،
وعلى KDE يُضبط الاثنان معًا، وعلى XFCE تتبع شاشة القفل صورة سطح المكتب.

## 🚀 البدء السريع (الحاسوب)

يتطلب Python 3.9 أو أحدث — ولا شيء آخر إلزاميًا:

```bash
git clone https://github.com/Ambafadel/WallMaster.git
cd WallMaster

# (اختياري) لقصّ الصور تلقائيًا على مقاس الشاشة:
pip install -e ".[pillow]"

# لوحة التحكم في المتصفح (وضع معاينة آمن لا يغيّر النظام):
python -m wallmaster serve --port 8000
# ثم افتح http://127.0.0.1:8000

# تطبيق الخلفية التالية الآن (معاينة فقط):
python -m wallmaster apply --dry-run

# التشغيل الحقيقي على جهازك:
python -m wallmaster apply                       # خلفية تالية الآن
python -m wallmaster set ~/Pictures/me.jpg --both   # صورة محددة للشاشتين
python -m wallmaster daemon                      # تدوير تلقائي مستمر (Ctrl-C للإيقاف)
```

> لوحة الويب تعمل افتراضيًا في **وضع المعاينة (Dry-Run)** حتى لا تغيّر خلفيتك
> دون قصد. للتطبيق الحقيقي من اللوحة أضف `--real`:
> `python -m wallmaster serve --port 8000 --real`

### أوامر CLI

```
wallmaster apply [--home|--lock|--both]     تطبيق الخلفية التالية الآن
wallmaster set IMAGE [--home|--lock|--both] تطبيق صورة محددة
wallmaster daemon                            التدوير التلقائي المستمر
wallmaster list                              سرد صور المجلد
wallmaster status [--json]                   الإعدادات والحالة والموعد التالي
wallmaster serve [--port 8000] [--real]      لوحة التحكم في المتصفح
```

خيارات مشتركة: `--folder DIR`، `--interval MINUTES`، `--dry-run`،
`--backend windows|macos|linux|android|dry-run`، `--config-dir DIR`.

### الإعدادات

تُحفظ في `config.json` داخل مجلد إعدادات WallMaster (يمكنك تغييرها من اللوحة
أو تعديل الملف مباشرة):

| الإعداد | الافتراضي | المعنى |
|---|---|---|
| `folder` | `samples` | المجلد المشترك للصور (6 صور عيّنة جاهزة) |
| `home_folder` | *(فارغ)* | مجلد الشاشة الرئيسية الخاص — فارغ يعني المشترك |
| `lock_folder` | *(فارغ)* | مجلد شاشة القفل الخاص — فارغ يعني المشترك |
| `interval_minutes` | `60` | الفاصل الزمني بين كل تغيير |
| `targets` | `both` | `home` أو `lock` أو `both` |
| `shuffle` | `true` | عشوائي بدون تكرار (بدلًا منه تتابع مرتب) |
| `recursive` | `false` | تضمين المجلدات الفرعية |
| `fit` | `fill` | `fill` قصّ من المنتصف · `fit` احتواء · `stretch` تمديد |

## 🤖 Android

التطبيق الأصلي موجود في مجلد [`android/`](android/README.md) (Java بواجهات
نظام فقط). افتح مجلد `android/` في Android Studio وابنِ المشروع — التفاصيل
وخطوات التثبيت في ملف [`android/README.md`](android/README.md).

## 🗂️ هيكل المشروع

```
wallmaster/            النواة (Python stdlib فقط)
  engine.py            المحرك: اختيار وتطبيق وحفظ الحالة
  config.py            الإعدادات   discovery.py   اكتشاف الصور
  scheduler.py         الجدولة + Shuffle Bag   state.py  الحالة والسجل
  fit.py               حسابات قصّ/ملاءمة الصور
  backends/            واجهات الأنظمة: windows · macos · linux · android · dry-run
  cli.py               واجهة سطر الأوامر   server.py + web/   لوحة التحكم
android/               تطبيق Android الأصلي (Java)
samples/               6 خلفيات عيّنة (ولّدها: python tools/generate_samples.py)
tests/                 اختبارات وحدة (69 اختبارًا)
```

## ✅ الاختبارات

```bash
python -m unittest discover -s tests -v
```

تعمل الاختبارات على أي نظام (تستخدم الوضع التجريبي Dry-Run ولا تلمس خلفيتك)،
وتعمل تلقائيًا في GitHub Actions عند كل دفع أو Pull Request.

## 🔒 الخصوصية والأمان

- صورك لا تغادر جهازك أبدًا — لا رفع ولا تتبّع ولا حسابات.
- لوحة الويب تربط محليًا (`127.0.0.1`) افتراضيًا؛ راجع [`SECURITY.md`](SECURITY.md).

## 🤝 المساهمة والترخيص

- المساهمة: [`CONTRIBUTING.md`](CONTRIBUTING.md) · التغييرات: [`CHANGELOG.md`](CHANGELOG.md)
- الترخيص: [MIT](LICENSE)
