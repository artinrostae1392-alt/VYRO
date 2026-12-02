# VYRO

VYRO is a native Android workspace for connecting Telegram and Rubika bots.

## Version 1.3.0

- Simplified four-tab interface: Home, Code, Files, Settings
- Custom VYRO launcher icon
- Home screen contains bot creation, saved bot list, and enabled/disabled state controls
- Telegram and Rubika bot connection with separate platform selection
- Bot tokens encrypted with AES-GCM using a key held by Android Keystore
- Local code editor with separate saved drafts for Telegram and Rubika
- Files screen lists files in VYRO's app-specific Downloads folder and can download a direct HTTP/HTTPS file URL
- Persian-first interface, English toggle, light/dark themes

## Important implementation limits

- The Home switch currently saves the bot's enabled/disabled state in VYRO. It does **not** start a live update polling process or automatically answer incoming messages yet.
- The Code screen saves source text locally. It does **not** compile or execute user code yet.
- The Files screen lists downloads saved by VYRO in its app-specific Downloads directory. It does not yet extract media from chat messages or automatically save files received by a bot.
- The old sample-template catalogue was removed because those items were not functioning bot implementations. No fake ready-made bot capabilities are advertised.
- VYRO can currently validate bot tokens and send test messages using the API clients already present in the project.
- Reliable 24/7 bot execution requires a server/backend; Android background execution is restricted by the operating system.

## API references

- Telegram Bot API: https://core.telegram.org/bots/api
- Rubika Bot API: https://rubika.ir/botapi
- Rubika client documentation: https://docs.parsrubika.ir/en/bot/index.php

## Build

Requires JDK 17 and Gradle 8.9.

```bash
gradle :app:assembleDebug
```

Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`.
