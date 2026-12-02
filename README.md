# VYRO

VYRO is a native Android bot-management app for Telegram and Rubika.

## Implemented foundation

- Kotlin + Jetpack Compose + Material 3 interface
- Persian-first UI, English toggle, light/dark themes
- Separate Telegram and Rubika platform selection
- Ready-made template catalogue; a selected template is attached to a bot profile
- Local bot profiles with tokens encrypted using an AES-GCM key held by Android Keystore
- Telegram Bot API token validation via `getMe`
- Rubika Bot API token validation via `getMe`
- Test text message sending to a supplied chat ID for either platform
- Add/remove bot profiles and retain them across app restarts
- Developer library catalogue with official source links

## Platform API references

- Telegram Bot API: https://core.telegram.org/bots/api
- Rubika Bot API: https://rubika.ir/botapi
- Rubika client documentation: https://docs.parsrubika.ir/en/bot/index.php

Telegram and Rubika use different API request and response formats. VYRO uses separate request handling for each platform.

## Current limitations

- The template catalogue is currently a set of starter profiles. The templates do not yet install or run custom update handlers.
- VYRO can validate tokens and send test text messages. Continuous incoming-update processing, command builder, media workflows, scheduling, and server deployment are future work.
- Android may restrict or stop background execution. Reliable 24/7 automation should run on a backend/server.
- The library section opens official sources; it does not dynamically install dependencies into an already-built APK.
- Bot tokens are encrypted on-device. Anyone with access to an unlocked device and app may still operate the saved bots; remove bots and revoke their tokens if the device is lost.

## Build

Requires JDK 17 and Gradle 8.9.

```bash
gradle :app:assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
