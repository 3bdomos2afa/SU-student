# UnicodeSIS Mobile 📱

> [Illustrated case study](https://github.com/3bdomos2afa/3bdomos2afa/blob/main/work/su-student.md): what the project does, implementation choices and links into the source.

![Expo](https://img.shields.io/badge/Expo-000020?style=flat) ![React Native](https://img.shields.io/badge/React_Native-61DAFB?style=flat) ![TypeScript](https://img.shields.io/badge/TypeScript-3178C6?style=flat) [![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

An Expo (React Native) mobile app for the UnicodeSIS student portal: glass UI, Arabic and English, dark and light themes, offline-first caching, optional biometric lock, 18 student services, an IT study-plan tracker and GPA tools. Web preview: https://su-student-ivory.vercel.app

![UnicodeSIS web sign-in screen](docs/preview.svg)

## Project overview

SU Student is an **unofficial** mobile companion for the university portal. It groups academic services, study planning, and GPA tools in a bilingual interface. The Expo web preview is for exploring the UI; it is not evidence that a live university sign-in succeeds.

| Layer | Technology | What it handles |
| :--- | :--- | :--- |
| App | TypeScript, React Native, Expo | Shared mobile UI and device features |
| Navigation | Expo Router | Tabs and dedicated service/course screens |
| Local experience | AsyncStorage, NetInfo, Expo SecureStore | Cached results, connectivity signals and protected session storage |
| Optional device lock | Expo LocalAuthentication | Device biometric prompt where supported |
| Distribution | EAS Build | Internal Android preview builds and signed platform builds |

**Source map:** [routes and tabs](src/app) · [curriculum and planning helpers](src/data) · [shared UI](src/components) · [application state](src/context) · [build profiles](eas.json).

This README describes the default branch. For the separate V7 development line, use its [own setup instructions](https://github.com/3bdomos2afa/SU-student/tree/V7#readme).

> التفاصيل وخطوات التشغيل بالعربي تحت.

---

تطبيق Expo (React Native) لأندرويد وآيفون لبوابة طلاب **UnicodeSIS** — تصميم Glass / Liquid Glass، عربي وإنجليزي، دارك ولايت.

## المميزات

- **تسجيل دخول مرة واحدة**: الجلسة بتتحفظ مشفّرة (Keychain / Keystore عن طريق `expo-secure-store`) — الطالب مش بيسجّل كل مرة.
- **قفل بالبصمة / Face ID** اختياري.
- **أوفلاين بالكامل**: كل نتيجة خدمة بتتحفظ على الجهاز. لما النت يقطع يظهر بانر «أنت أوفلاين»، ولما يرجع يظهر «النت رجع ✅» مع زرار تحديث. اسحب لتحت (pull-to-refresh) في أي صفحة.
- **18 خدمة** من UnicodeSIS (الملف، المعدل، السجل، الجدول، الحضور، الإنذارات، Moodle، التسجيل، التحليل الذكي…).
- **الخطة الدراسية IT**: 49 مادة، المتطلبات السابقة، المواد اللي كل مادة بتفتحها، تعليم المواد اللي خلصتها، نسبة التقدم من 144 ساعة.
- **مخطط تسجيل ذكي**: يقترح مسودة 12/18/21 ساعة ويقدّم المواد اللي بتفتح مواد أكتر، مع تحذير لو فيه متطلب ناقص ومشاركة المسودة.
- **حاسبة معدل**: المعدل المتوقع للترم والتراكمي، والمتوسط المطلوب عشان توصل لهدفك.
- **Liquid Glass أصلي على iOS 26+** (`expo-glass-effect`) و Blur زجاجي على باقي الأجهزة، خلفية متحركة، Haptics.

## التشغيل

```bash
npm install
npx expo start
```

افتح **Expo Go** على موبايلك وامسح الـ QR.

## الربط بـ expo.dev وعمل APK / IPA

```bash
npm i -g eas-cli
eas login
eas init            # يربط المشروع بحسابك على expo.dev
eas build -p android --profile preview   # APK للتجربة
eas build -p ios --profile production    # محتاج حساب Apple Developer
```

أو من expo.dev: **Projects → Link GitHub repository** واختار الريبو ده عشان الـ builds تشتغل تلقائي.

## ربط n8n Workflow

من **الإعدادات → ربط n8n Workflow** حط رابط الـ Webhook (أو `EXPO_PUBLIC_WORKFLOW_URL` في `.env`).
التطبيق بيبعت نفس شكل Telegram اللي الـ Router في V19/V20 بيفهمه:

- الأوامر: `callback_query.data = "SEC_PROFILE|AR"`
- النص (زي الإيميل وقت LOGIN): `message.text`
- `from.id` / `chat.id` = `app:<random>` (مش رقم طالب)
- الرد المتوقع: `{ "reply_text": "...", "route": "...", "state": "...", "authenticated": false }`

في n8n: ضيف **Webhook Trigger** → `Normalize Input` → … → **Respond to Webhook** بدل عقد Telegram Send.

> ⚠️ أي قيمة `EXPO_PUBLIC_*` بتتضمّن جوه التطبيق. متحطش مفاتيح سرية فيها — استخدم backend/proxy يحمي المفتاح ويتحقق من هوية الطالب.

من غير رابط، التطبيق بيشتغل **Demo mode** ومش بيعرض بيانات طالب مزيفة.

## الهيكل

```
src/app/            الشاشات (expo-router)
  login.tsx         تسجيل الدخول
  (tabs)/           الرئيسية · الخدمات · الخطة · الأدوات · الإعدادات
  service/[action]  تفاصيل خدمة (مع الكاش)
  course/[code]     تفاصيل مادة
src/context/        الحالة: الجلسة، الأوفلاين، الكاش، الإعدادات
src/components/     مكونات Glass
src/data/           الخطة الدراسية والخدمات
src/lib/            الـ workflow client، التخزين، الثيم
```
