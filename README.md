# VYRO

VYRO is a native Android bot-management studio being developed for Telegram and Rubika.

## Current foundation

- Kotlin + Jetpack Compose + Material 3
- Persian-first interface with English language toggle
- Dark and light themes
- Home, templates, libraries, bots and settings sections
- Platform selector for Telegram and Rubika in template and bot screens
- Starter templates for media download workflows, voice generation, music recognition, multi-purpose bots and scheduled posting
- Developer library catalogue with official source links
- GitHub Actions debug APK build

## Platform integration plan

Telegram and Rubika are separate platforms and use different Bot APIs. VYRO must use separate platform adapters rather than assuming one API works for both.

Rubika's Bot API documentation: https://rubika.ir/botapi
Rubika developer documentation reference: https://docs.parsrubika.ir/en/bot/index.php

## Important implementation status

The platform selector and UI are present. Bot token validation, encrypted token storage, API adapters, bot polling/webhook lifecycle, persistent bot records and actual template execution are not yet implemented. Template selection is currently a UI selection only.

Android libraries listed in the app are developer dependencies. Their source links do not install them into an already-built APK.

A phone app alone cannot guarantee 24/7 bot uptime because Android background execution is restricted. Reliable always-on operation requires a backend/server or an explicitly user-managed foreground service with its limitations.

## Build

Requires JDK 17 and Gradle 8.9.

```bash
gradle :app:assembleDebug
```

The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
