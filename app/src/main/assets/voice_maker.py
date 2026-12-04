# VYRO Voice Maker (Text to Speech)
# Install the "gTTS" package for this bot from the Python libraries section.
# Usage: /voice متن موردنظر
# Optional language: /voice en متن or /voice fa متن

import os
import re
from gtts import gTTS

def handle_message(text):
    raw = (text or "").strip()
    if raw.startswith("/voice"):
        raw = raw[len("/voice"):].strip()
    elif raw.lower().startswith("voice:"):
        raw = raw.split(":", 1)[1].strip()
    elif raw.startswith("صدا:"):
        raw = raw.split(":", 1)[1].strip()
    else:
        return "TEXT:برای ساخت ویس بنویس:\n/voice متن موردنظر\nبرای زبان انگلیسی: /voice en متن"

    language = "fa"
    first, separator, rest = raw.partition(" ")
    if separator and re.fullmatch(r"[a-z]{2}", first.lower()):
        language = first.lower()
        raw = rest.strip()
    if not raw:
        return "TEXT:متنی برای تبدیل به صدا وارد نشده است."
    if len(raw) > 2500:
        return "TEXT:متن هر ویس حداکثر ۲۵۰۰ نویسه باشد."

    os.makedirs(DOWNLOAD_DIR, exist_ok=True)
    output = os.path.join(DOWNLOAD_DIR, "voice_" + str(abs(hash(raw))) + ".mp3")
    try:
        gTTS(text=raw, lang=language, slow=False).save(output)
        if not os.path.isfile(output) or os.path.getsize(output) == 0:
            return "TEXT:ساخت فایل صوتی ناموفق بود."
        if os.path.getsize(output) > 45 * 1024 * 1024:
            os.remove(output)
            return "TEXT:حجم فایل صوتی بیش از حد مجاز است."
        return "FILE:" + output
    except Exception as exc:
        return "TEXT:ساخت ویس ناموفق بود. اتصال اینترنت و کد زبان را بررسی کن.\n" + str(exc)[:180]
