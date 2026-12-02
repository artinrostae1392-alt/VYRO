# VYRO

A fresh Android application project built from an empty repository.

## Project direction

VYRO is being developed as a polished Android control center for Telegram bots and creative utilities.

## Current foundation

- Native Android app using Kotlin and Jetpack Compose
- Modern violet/cyan visual identity
- Dark and light appearance switch
- Persian-first interface with an English UI toggle
- Bottom navigation for Home, Bots, Tools and Settings
- GitHub Actions workflow to build a debug APK

## Build

Requires JDK 17 and Gradle 8.9.

```bash
gradle :app:assembleDebug
```

The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

## Status

This is the initial UI foundation. Bot connection, secure token storage, backend communication and the utility workflows are not implemented yet.
