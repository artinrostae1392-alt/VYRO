# VYRO Voice Studio — independent state and history for each bot.
# Commands: /voice <text>, /voice en <text>, /voice set female|male|bright|calm|robot
# /voice rate +15%, /voice pitch -10Hz, /voice history
# Multi-speaker: send /dialogue, then a message with 2–5 lines: female|text
# Voice presets are provider voices plus rate/pitch. No unsupported child voice is claimed.

import os, re, json, asyncio, time, hashlib

STATE_PATH = os.path.join(DOWNLOAD_DIR, "voice_studio_state.json")
MAX_TEXT = 3000
VOICES = {
    "female": ("fa-IR-DilaraNeural", "en-US-JennyNeural"),
    "male": ("fa-IR-FaridNeural", "en-US-GuyNeural"),
    "bright": ("fa-IR-DilaraNeural", "en-US-AriaNeural"),
    "calm": ("fa-IR-FaridNeural", "en-US-ChristopherNeural"),
    "robot": ("fa-IR-FaridNeural", "en-US-GuyNeural"),
}
DEFAULTS = {"voice": "female", "rate": "+0%", "pitch": "+0Hz", "language": "fa"}

def _state():
    try:
        with open(STATE_PATH, "r", encoding="utf-8") as f: data = json.load(f)
    except Exception: data = {}
    data.setdefault("settings", dict(DEFAULTS))
    data.setdefault("history", [])
    data.setdefault("awaiting_dialogue", False)
    data.setdefault("awaiting_voice_text", False)
    return data

def _save(data):
    os.makedirs(DOWNLOAD_DIR, exist_ok=True)
    tmp = STATE_PATH + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f: json.dump(data, f, ensure_ascii=False)
    os.replace(tmp, STATE_PATH)

def _voice(language, preset):
    pair = VOICES.get(preset, VOICES["female"])
    return pair[0] if language == "fa" else pair[1]

async def _save_speech(text, voice, rate, pitch, path):
    import edge_tts
    await edge_tts.Communicate(text, voice, rate=rate, pitch=pitch).save(path)

def _remember(data, output, text, voice):
    data["history"].insert(0, {"file": os.path.basename(output), "text": text[:100],
                               "voice": voice, "time": int(time.time())})
    data["history"] = data["history"][:20]
    _save(data)

def _generate(text, language, data, prefix="voice"):
    if not text.strip(): return "TEXT:متنی برای تبدیل به صدا وارد نشده است."
    if len(text) > MAX_TEXT: return "TEXT:متن بیش از ۳۰۰۰ نویسه است."
    settings = data["settings"]
    voice = _voice(language, settings.get("voice", "female"))
    rate, pitch = settings.get("rate", "+0%"), settings.get("pitch", "+0Hz")
    os.makedirs(DOWNLOAD_DIR, exist_ok=True)
    digest = hashlib.sha256((text + voice + rate + pitch + str(time.time_ns())).encode()).hexdigest()[:12]
    output = os.path.join(DOWNLOAD_DIR, prefix + "_" + digest + ".mp3")
    try:
        asyncio.run(_save_speech(text, voice, rate, pitch, output))
        if not os.path.isfile(output) or os.path.getsize(output) < 500:
            raise RuntimeError("فایل صوتی خروجی خالی یا ناقص است.")
        if os.path.getsize(output) > 45 * 1024 * 1024:
            os.remove(output)
            return "TEXT:حجم فایل صوتی بیش از حد مجاز است."
        _remember(data, output, text, voice)
        return "FILE:" + output
    except Exception as exc:
        try:
            if os.path.exists(output): os.remove(output)
        except Exception: pass
        return "TEXT:ساخت ویس ناموفق بود؛ اتصال اینترنت و دسترسی سرویس تبدیل متن به گفتار را بررسی کن.\n" + str(exc)[:180]

def _dialogue(raw, data):
    lines = [line.strip() for line in raw.splitlines() if line.strip()]
    if not 2 <= len(lines) <= 5:
        return "TEXT:گفت‌وگو باید ۲ تا ۵ خط داشته باشد؛ هر خط speaker|text باشد.\nنمونه:\nfemale|سلام!\nmale|خوبی؟"
    segments = []
    for line in lines:
        if "|" not in line: return "TEXT:فرمت هر خط باید speaker|text باشد."
        speaker, text = line.split("|", 1)
        speaker, text = speaker.strip().lower(), text.strip()
        if speaker not in VOICES: return "TEXT:گوینده معتبر: female، male، bright، calm یا robot"
        if not text: return "TEXT:متن یکی از گوینده‌ها خالی است."
        segments.append((speaker, text))
    if sum(len(t) for _, t in segments) > MAX_TEXT:
        return "TEXT:مجموع متن گفت‌وگو بیش از ۳۰۰۰ نویسه است."
    os.makedirs(DOWNLOAD_DIR, exist_ok=True)
    output = os.path.join(DOWNLOAD_DIR, "dialogue_" + hashlib.sha256((raw + str(time.time_ns())).encode()).hexdigest()[:12] + ".mp3")
    parts = []
    try:
        for index, (speaker, text) in enumerate(segments):
            part = output + "." + str(index) + ".part.mp3"
            asyncio.run(_save_speech(text, _voice(data["settings"].get("language", "fa"), speaker),
                                      data["settings"].get("rate", "+0%"),
                                      data["settings"].get("pitch", "+0Hz"), part))
            parts.append(part)
        # Join the MP3 streams in order; strip optional ID3 headers between segments.
        with open(output, "wb") as target:
            for part in parts:
                with open(part, "rb") as source: chunk = source.read()
                if chunk.startswith(b"ID3") and len(chunk) >= 10:
                    size = ((chunk[6]&127)<<21) | ((chunk[7]&127)<<14) | ((chunk[8]&127)<<7) | (chunk[9]&127)
                    chunk = chunk[10 + size:]
                target.write(chunk)
        if os.path.getsize(output) < 1000: raise RuntimeError("فایل گفت‌وگو ساخته نشد.")
        _remember(data, output, "گفت‌وگوی چندگوینده", "multi-speaker")
        return "FILE:" + output
    except Exception as exc:
        try:
            if os.path.exists(output): os.remove(output)
        except Exception: pass
        return "TEXT:ساخت گفت‌وگوی چندگوینده ناموفق بود: " + str(exc)[:180]
    finally:
        for part in parts:
            try: os.remove(part)
            except Exception: pass

def _keyboard(message, rows):
    return "KEYBOARD:" + json.dumps({"text": message, "buttons": rows}, ensure_ascii=False)

def _help():
    return ("🎙 <b>VYRO Voice Studio</b>\n\n"
            "/voice متن — ساخت ویس فارسی\n/voice en متن — ساخت ویس انگلیسی\n"
            "/voice set female|male|bright|calm|robot — انتخاب صدا\n"
            "/voice rate +15% — تنظیم سرعت\n/voice pitch -10Hz — تنظیم زیر و بمی\n"
            "/voice history — تاریخچه ویس‌ها\n/dialogue — سپس ۲ تا ۵ خط speaker|text برای گفت‌وگوی چندگوینده")

def handle_message(text):
    msg = (text or "").strip()
    data = _state()
    if msg in ("/start", "/help"):
        return _keyboard("🎙 به استودیوی ویس‌ساز خوش آمدی. یک بخش را انتخاب کن:", [
            ["🎙 ساخت ویس", "⚙️ تنظیمات صدا"],
            ["🎭 گفت‌وگوی چندگوینده", "📚 تاریخچه ویس‌ها"],
            ["❔ راهنما"]
        ])
    if msg == "❔ راهنما": return "TEXT:" + _help()
    if msg == "🎙 ساخت ویس":
        data["awaiting_voice_text"] = True; _save(data)
        return "TEXT:متنت را بفرست تا به فایل MP3 تبدیلش کنم. برای انگلیسی ابتدای متن بنویس en:"
    if msg == "⚙️ تنظیمات صدا":
        return _keyboard("تنظیمات صدا را انتخاب کن:", [
            ["صدای زنانه", "صدای مردانه"],
            ["صدای شاد", "صدای آرام"],
            ["صدای رباتی", "تاریخچه ویس‌ها"],
            ["بازگشت به منو"]
        ])
    if msg == "صدای زنانه": msg = "/voice set female"
    elif msg == "صدای مردانه": msg = "/voice set male"
    elif msg == "صدای شاد": msg = "/voice set bright"
    elif msg == "صدای آرام": msg = "/voice set calm"
    elif msg == "صدای رباتی": msg = "/voice set robot"
    elif msg == "تاریخچه ویس‌ها": msg = "/voice history"
    elif msg == "بازگشت به منو":
        return _keyboard("منوی اصلی:", [["🎙 ساخت ویس", "⚙️ تنظیمات صدا"], ["🎭 گفت‌وگوی چندگوینده", "📚 تاریخچه ویس‌ها"], ["❔ راهنما"]])
    if msg == "🎭 گفت‌وگوی چندگوینده": msg = "/dialogue"
    if msg == "📚 تاریخچه ویس‌ها": msg = "/voice history"
    if msg == "/voice history":
        history = data.get("history", [])[:10]
        if not history: return "TEXT:هنوز ویسی ساخته نشده است."
        return "TEXT:🎧 تاریخچه اخیر:\n" + "\n".join(
            "• " + item.get("text", "")[:70] + " — " + item.get("file", "") for item in history)
    if msg.startswith("/voice set "):
        preset = msg.split(None, 2)[2].strip().lower()
        if preset not in VOICES: return "TEXT:گزینه معتبر: female، male، bright، calm یا robot"
        data["settings"]["voice"] = preset; _save(data)
        return "TEXT:صدای پیش‌فرض ذخیره شد: " + preset
    if msg.startswith("/voice language "):
        lang = msg.rsplit(" ", 1)[-1].lower()
        if lang not in ("fa", "en"): return "TEXT:زبان معتبر: fa یا en"
        data["settings"]["language"] = lang; _save(data)
        return "TEXT:زبان پیش‌فرض ذخیره شد."
    if msg.startswith("/voice rate "):
        value = msg.split(None, 2)[2].strip()
        match = re.fullmatch(r"([+-]?\d{1,3})%", value)
        if not match or not -50 <= int(match.group(1)) <= 100:
            return "TEXT:سرعت باید بین -50% تا +100% باشد؛ نمونه /voice rate +15%"
        data["settings"]["rate"] = value if value.startswith(("+", "-")) else "+" + value
        _save(data); return "TEXT:سرعت ذخیره شد: " + value
    if msg.startswith("/voice pitch "):
        value = msg.split(None, 2)[2].strip()
        match = re.fullmatch(r"([+-]?\d{1,2})Hz", value, re.I)
        if not match or not -50 <= int(match.group(1)) <= 50:
            return "TEXT:زیر و بمی باید بین -50Hz تا +50Hz باشد."
        data["settings"]["pitch"] = value; _save(data)
        return "TEXT:زیر و بمی ذخیره شد: " + value
    if msg == "/dialogue":
        data["awaiting_dialogue"] = True; _save(data)
        return "TEXT:حالا پیام بعدی را در ۲ تا ۵ خط بفرست؛ هر خط speaker|text باشد.\nمثال:\nfemale|سلام!\nmale|خوبی؟\nbright|ممنونم!"
    if data.get("awaiting_voice_text") and not msg.startswith("/"):
        data["awaiting_voice_text"] = False; _save(data)
        language = data["settings"].get("language", "fa")
        if msg.lower().startswith("en:"):
            language, msg = "en", msg[3:].strip()
        return _generate(msg, language, data)
    if data.get("awaiting_dialogue") and "|" in msg:
        data["awaiting_dialogue"] = False; _save(data)
        return _dialogue(msg, data)
    if msg.startswith("/voice "):
        raw = msg[len("/voice "):].strip()
        language = data["settings"].get("language", "fa")
        first, sep, rest = raw.partition(" ")
        if sep and first.lower() in ("fa", "en"): language, raw = first.lower(), rest.strip()
        data["settings"]["language"] = language; _save(data)
        return _generate(raw, language, data)
    if msg.startswith("صدا:"): return _generate(msg.split(":", 1)[1].strip(), "fa", data)
    return "TEXT:برای راهنما /help را بفرست یا متن را با /voice شروع کن."
