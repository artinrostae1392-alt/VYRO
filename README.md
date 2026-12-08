# VYRO 2.3.2

VYRO is an Android Telegram/Rubika bot manager. The original VYRO Compose interface is retained while the earlier bot engine and automation features are integrated into it.

Build target: Android debug APK (GitHub Actions).

## Integrated capabilities

- Telegram and Rubika bot accounts with Android Keystore AES-GCM token storage
- Real foreground services for bot polling, currently limited to two bots running simultaneously
- Start/stop controls and live connection status in the VYRO home screen
- Per-account Python scripts; the bot service invokes each account's own handler
- Per-bot starter templates for Instagram public-link downloading, Persian/English text-to-speech voice messages, automatic replies/keyboards, scheduled publishing, and Minecraft Java Modrinth posting
- Per-account Python package installation for supported universal pure-Python wheels
- Python import/dependency scanning from the code editor, with one-tap automatic installation and a per-bot report of installed, already-present, and failed packages
- Activity logs and per-account counters for received messages, replies, downloads, and errors
- Download manager and local downloaded-file view
- Backup and restore for settings and scripts; bot tokens are excluded from backups

## Important limitations

- Bot services run on the phone. Android power management, network loss, and foreground-service time limits can interrupt them; this is not guaranteed 24/7 hosting.
- Custom Python scripts execute locally inside the app. Only run code from sources you trust.
- The package installer supports universal pure-Python wheels; packages requiring native extensions may not install.
- Instagram downloading works only for public links that yt-dlp can access; it does not bypass private accounts, login walls, or platform restrictions. Voice generation uses an internet TTS service and requires network access.
- Credentials are not exported in backups. Reconnect bots after restoring on another device.
- Minecraft automation currently targets Java mods from Modrinth. Bedrock discovery and video publishing are not included.
- This is an arm64 Android build.

## Build

Requires JDK 17, Android SDK 35, Gradle 8.9, and the Android NDK required by Chaquopy/FFmpeg dependencies.

```bash
gradle :app:assembleDebug
```


UI version label and starter-template selector are aligned with 2.2.0.


### Voice Studio 2.2.2
- Rebuilt the voice template around edge-tts with Persian/English voices, female/male presets, speed and pitch controls, robot/bright/calm presets, per-bot history, and 2–5 speaker dialogue mode.
- Added Persian reply-keyboard menus and bundled edge-tts in the Python runtime.


## VYRO 2.3.2 — usage trend analytics

- Dashboard redesigned around larger per-bot status cards and full-width start/stop controls.
- Code workshop now requires an explicit target bot selection, shows the bot name and platform above the editor, and supports importing a Python file into that selected bot.
- Instagram Studio now has menu-driven download modes, download progress updates, and an audio-extraction mode that sends the MP3 plus the source video.
- VoiceMaker now includes Persian/English TTS, female/male voices, natural/robotic styles, five speed presets, pitch controls, 2–5 speaker dialogue, eight audio effects, audio translation, PDF-to-speech, and searchable/renamable/deletable/resendable history.
- Incoming Telegram and Rubika media are routed to the selected bot's optional `handle_file(file_path)` handler. File processing is limited to 20 MB.
- Some operations depend on third-party network services (Instagram availability, Edge TTS, speech recognition and translation); those services may change or be unavailable. Private Instagram content is not bypassed.


## Per-bot isolation and usage analytics

- Each bot's Python source is stored in its own private app directory as `bot_accounts/<bot-id>/bot.py`; code is no longer saved as one shared editor document.
- Each bot keeps its own Python packages, working files, incoming media, logs and usage analytics directory. Selecting a bot in the editor is required before editing or saving its script.
- Removing one bot deletes only that bot's private workspace; other bots' scripts and packages remain untouched.
- The Home dashboard shows each bot's observed unique users, users active in the last 24 hours, and total incoming messages.
- User identifiers are hashed before being stored locally. Counts are based on incoming messages received while that bot is running; they cannot include people who opened a chat but never sent a message. For Rubika, if an update does not expose a sender ID, the conversation ID is used as a fallback.


## Usage trends

- Daily incoming-message history is tracked separately for each bot.
- The Home dashboard includes a combined 14-day chart for all connected bots and a separate chart for each bot.
- Each chart compares the latest 7 days with the previous 7 days and labels the direction/percentage change.
- Trend history begins when this version's daily analytics tracking is installed; earlier days are not reconstructed.


## Gorgag custom group game

- Kept the original `گورگگ` implementation as a standalone script; it is not included in the built-in templates list.
- Create a room in a group with `/gorgag`; the room accepts 5–11 players for 90 seconds.
- At 11 players, registration closes and a 3-second countdown begins. At timeout, rooms with fewer than 5 players are cancelled; rooms with 5 or more start.
- Players join from the bot's private chat using the room code; role and duty messages are sent privately.
- Room state is stored in the selected bot's isolated workspace. The bot must remain running for scheduled timeout checks.
- Telegram uses a deep-link join button. Rubika uses its inline link-keypad support; verify the button behavior with a real Rubika bot before public use.
- This first implementation assigns roles and sends private instructions; full day/night voting and elimination rounds are not yet implemented.
