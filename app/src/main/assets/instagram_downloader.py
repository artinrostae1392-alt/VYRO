# VYRO Instagram Studio
# Telegram and Rubika text-keyboard workflow:
# /start -> choose download mode -> send a public Instagram post/reel URL.
# Public content only. Private/login-protected content is not bypassed.

import os, re, json, time, urllib.request, urllib.parse
import yt_dlp

URL_RE = re.compile(r"https?://(?:(?:www|m)\.)?(?:instagram\.com|instagr\.am)/[^\s]+", re.I)
STATE_PATH = os.path.join(DOWNLOAD_DIR, "instagram_studio_state.json")
BOT_TOKEN = globals().get("BOT_TOKEN", "")
BOT_PLATFORM = globals().get("BOT_PLATFORM", "telegram")
CHAT_ID = str(globals().get("CHAT_ID", ""))
PROGRESS_MESSAGE_ID = str(globals().get("PROGRESS_MESSAGE_ID", "") or "")
_last_progress = -1
_last_rubika_bucket = -1
_rubika_progress_created = False

def _state():
    try:
        with open(STATE_PATH, "r", encoding="utf-8") as f: data = json.load(f)
    except Exception: data = {}
    data.setdefault("mode", "")
    return data

def _save(data):
    os.makedirs(DOWNLOAD_DIR, exist_ok=True)
    tmp = STATE_PATH + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f: json.dump(data, f, ensure_ascii=False)
    os.replace(tmp, STATE_PATH)

def _keyboard(message):
    rows = [
        ["📥 دانلود از اینستاگرام"],
        ["🔴 دانلود آهنگ از ویدئو"],
        ["❔ راهنما"]
    ]
    return "KEYBOARD:" + json.dumps({"text": message, "buttons": rows}, ensure_ascii=False)

def _api_post(url, payload):
    raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    request = urllib.request.Request(url, data=raw, headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=8) as response:
        return json.loads(response.read(512_000).decode("utf-8", "replace"))

def _progress(percent, label="در حال دانلود"):
    global _last_progress, _last_rubika_bucket, PROGRESS_MESSAGE_ID, _rubika_progress_created
    percent = max(1, min(99, int(percent)))
    if percent == _last_progress: return
    _last_progress = percent
    text = "⏳ " + label + "\n" + str(percent) + "%  " + ("▰" * (percent // 10)) + ("▱" * (10 - percent // 10))
    try:
        if BOT_PLATFORM == "telegram" and BOT_TOKEN and CHAT_ID and PROGRESS_MESSAGE_ID:
            _api_post("https://api.telegram.org/bot" + BOT_TOKEN + "/editMessageText", {
                "chat_id": int(CHAT_ID), "message_id": int(PROGRESS_MESSAGE_ID), "text": text
            })
        elif BOT_PLATFORM == "rubika" and BOT_TOKEN and CHAT_ID:
            bucket = percent // 10
            if bucket > _last_rubika_bucket:
                payload = {"chat_id": CHAT_ID, "text": text}
                if PROGRESS_MESSAGE_ID:
                    payload["message_id"] = PROGRESS_MESSAGE_ID
                    _api_post("https://botapi.rubika.ir/v3/" + BOT_TOKEN + "/editMessageText", payload)
                    _last_rubika_bucket = bucket
                elif not _rubika_progress_created:
                    response = _api_post("https://botapi.rubika.ir/v3/" + BOT_TOKEN + "/sendMessage", payload)
                    if not str(response.get("status", "OK")).lower() == "ok":
                        raise RuntimeError("Rubika did not create a progress message")
                    data = response.get("data") or {}
                    message_id = data.get("message_id") or response.get("message_id")
                    if message_id:
                        PROGRESS_MESSAGE_ID = str(message_id)
                    _rubika_progress_created = True
                    _last_rubika_bucket = bucket
    except Exception:
        # A progress update must never cancel the actual download.
        pass

def _download(url, audio_mode):
    os.makedirs(DOWNLOAD_DIR, exist_ok=True)
    _progress(1, "در حال بررسی لینک")
    template = os.path.join(DOWNLOAD_DIR, "instagram_%(id)s.%(ext)s")
    options = {
        "outtmpl": template,
        "format": "best[ext=mp4]/best",
        "noplaylist": True,
        "quiet": True,
        "no_warnings": True,
        "max_filesize": 45 * 1024 * 1024,
        "socket_timeout": 30,
        "retries": 2,
        "progress_hooks": [lambda data: _download_hook(data)],
    }
    _progress(3, "در حال دریافت رسانه")
    try:
        with yt_dlp.YoutubeDL(options) as ydl:
            info = ydl.extract_info(url, download=True)
            path = ydl.prepare_filename(info)
        if not os.path.isfile(path):
            media_id = str(info.get("id", ""))
            candidates = [os.path.join(DOWNLOAD_DIR, n) for n in os.listdir(DOWNLOAD_DIR)
                          if n.startswith("instagram_" + media_id)]
            path = candidates[0] if candidates else ""
        if not path or not os.path.isfile(path):
            raise RuntimeError("فایل خروجی پس از دانلود پیدا نشد.")
        if os.path.getsize(path) > 48 * 1024 * 1024:
            os.remove(path)
            raise RuntimeError("حجم فایل بیشتر از سقف ارسال ۴۸ مگابایت است.")
        _progress(99, "دانلود تمام شد؛ در حال آماده‌سازی ارسال")
        if audio_mode:
            return "AUDIO_FROM:" + path
        return "FILE:" + path
    except Exception:
        raise

def _download_hook(data):
    if data.get("status") == "downloading":
        total = data.get("total_bytes") or data.get("total_bytes_estimate") or 0
        done = data.get("downloaded_bytes") or 0
        if total:
            _progress(5 + int(90 * done / total), "در حال دانلود رسانه")
    elif data.get("status") == "finished":
        _progress(97, "پردازش فایل دانلودشده")

def _help():
    return ("📥 <b>VYRO Instagram Studio</b>\n\n"
            "• دانلود از اینستاگرام: لینک عمومی پست یا ریلز را بفرست.\n"
            "• دانلود آهنگ از ویدئو: ویدئو دریافت می‌شود، صدای آن به MP3 تبدیل می‌شود و همراه ویدئوی اصلی ارسال خواهد شد.\n"
            "محتوای خصوصی یا محتوایی که نیازمند ورود به حساب باشد دور زده نمی‌شود.")

def handle_message(text):
    msg = (text or "").strip()
    state = _state()
    if msg in ("/start", "/help"):
        state["mode"] = ""; _save(state)
        return _keyboard("📸 به دانلودر اینستاگرام خوش آمدی. نوع دانلود را انتخاب کن:")
    if msg == "❔ راهنما":
        return "TEXT:" + _help()
    if msg == "📥 دانلود از اینستاگرام":
        state["mode"] = "media"; _save(state)
        return "TEXT:لینک عمومی پست یا ریلز اینستاگرام را بفرست."
    if msg == "🔴 دانلود آهنگ از ویدئو":
        state["mode"] = "audio"; _save(state)
        return "TEXT:لینک ویدئوی اینستاگرام را بفرست. صدای آن را به MP3 تبدیل می‌کنم و ویدئوی اصلی را هم ارسال می‌کنم."
    match = URL_RE.search(msg)
    if not match:
        return "TEXT:لینک معتبر اینستاگرام پیدا نشد. از دکمه‌های منو استفاده کن یا /start را بفرست."
    url = match.group(0).rstrip(".,،)")
    mode = state.get("mode") or "media"
    state["mode"] = ""; _save(state)
    global _last_progress, _last_rubika_bucket, _rubika_progress_created
    _last_progress = -1; _last_rubika_bucket = -1; _rubika_progress_created = False
    try:
        return _download(url, mode == "audio")
    except Exception as exc:
        return "TEXT:دانلود ناموفق بود. ممکن است لینک خصوصی، حذف‌شده یا نیازمند ورود باشد.\n" + str(exc)[:220]
