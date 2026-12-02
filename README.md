# VYRO 2.0.0

VYRO is an Android Telegram/Rubika bot manager rebuilt around the working bot engine from the earlier InstaDL-Manager project.

Build target: Android debug APK (GitHub Actions).

## Restored capabilities

- Multiple Telegram and Rubika bot accounts
- Real foreground bot services with incoming update polling and start/stop controls
- Two independent bot execution slots
- Per-account Python scripts with `handle_message(text)`
- Python dependency scanning and installation for supported pure-Python wheels
- Reply keyboards, text replies, file replies, channel text/file publishing
- Scheduled publishing hooks checked by the bot service
- Downloaded-file library per account and across accounts
- Python library inventory, activity logs, notifications, statistics dashboard
- Backup and restore for settings and scripts
- Minecraft Java Modrinth auto-poster script with loader/version filters, scheduling, duplicate detection and file integrity checks
- Bot tokens stored using Android Keystore AES-GCM encryption

## Important notes

- The bot service runs on the phone as a foreground service. Android power management, network loss, and foreground-service time limits can interrupt it; this is not a guaranteed 24/7 hosting service.
- Custom Python scripts execute locally inside the app. Only run code from sources you trust.
- Python dependency installation supports universal pure-Python wheels; native-extension packages may not install.
- Credentials are not exported in backups. After restoring a backup, reconnect each bot by entering its token again.
- The Minecraft auto-poster script is for Java mods from Modrinth. Its license filter currently allows only CC0-1.0 and Unlicense. Bedrock discovery and video publishing are not implemented.
- FFmpeg/FFprobe are bundled for the supported arm64 build.

## Build

Requires JDK 17, Android SDK 35, Gradle 8.9, and Android NDK compatible with the Chaquopy/FFmpeg dependencies.

```bash
gradle :app:assembleDebug
```
