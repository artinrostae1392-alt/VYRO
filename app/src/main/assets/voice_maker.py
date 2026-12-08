# VYRO VoiceMaker — simple, quick Persian/English text-to-speech.
import os, re, json, asyncio, time, hashlib

CHAT_KEY = re.sub(r'[^A-Za-z0-9_-]+', '_', str(globals().get('CHAT_ID', 'private')))[:40] or 'private'
STATE_PATH = os.path.join(DOWNLOAD_DIR, 'voice_maker_' + CHAT_KEY + '.json')
MAX_TEXT = 2500
VOICES = {
    'female': {'fa': 'fa-IR-DilaraNeural', 'en': 'en-US-JennyNeural'},
    'male': {'fa': 'fa-IR-FaridNeural', 'en': 'en-US-GuyNeural'},
}
DEFAULTS = {'language': 'fa', 'voice': 'female', 'rate': 0}

def _state():
    try:
        with open(STATE_PATH, 'r', encoding='utf-8') as f:
            data = json.load(f)
    except Exception:
        data = {}
    data.setdefault('settings', dict(DEFAULTS))
    for key, value in DEFAULTS.items():
        data['settings'].setdefault(key, value)
    data.setdefault('history', [])
    data.setdefault('pending', False)
    return data

def _save(data):
    os.makedirs(DOWNLOAD_DIR, exist_ok=True)
    tmp = STATE_PATH + '.tmp'
    with open(tmp, 'w', encoding='utf-8') as f:
        json.dump(data, f, ensure_ascii=False)
    os.replace(tmp, STATE_PATH)

def _keyboard(message, rows):
    return 'KEYBOARD:' + json.dumps({'text': message, 'buttons': rows}, ensure_ascii=False)

def _menu(data, message='🎙 ویس‌ساز آماده است!'):
    s = data['settings']
    voice = 'زن' if s['voice'] == 'female' else 'مرد'
    language = 'فارسی' if s['language'] == 'fa' else 'English'
    speed = int(s['rate'])
    rate = 'عادی' if speed == 0 else ('+' if speed > 0 else '') + str(speed) + '%'
    caption = message + '\n\n🎧 صدا: ' + voice + '  •  🌐 زبان: ' + language + '  •  ⚡ سرعت: ' + rate
    return _keyboard(caption, [
        ['🎙 ساخت ویس'],
        ['👩 صدای زن', '👨 صدای مرد'],
        ['🇮🇷 فارسی', '🇬🇧 English'],
        ['🐢 آرام', '⚡ تند', '⏺ عادی'],
        ['📚 آخرین ویس‌ها']
    ])

async def _make_mp3(text, voice, rate, path):
    import edge_tts
    await edge_tts.Communicate(text, voice, rate=rate, pitch='+0Hz').save(path)

def _create_voice(text, data):
    text = (text or '').strip()
    if not text:
        return 'TEXT:متن خالی است؛ دوباره متن را بفرست.'
    if len(text) > MAX_TEXT:
        return 'TEXT:متن خیلی طولانی است؛ حداکثر ۲۵۰۰ نویسه.'
    s = data['settings']
    lang = s['language'] if s['language'] in ('fa', 'en') else 'fa'
    voice = VOICES[s['voice']][lang]
    speed = int(s['rate'])
    rate = ('+' if speed >= 0 else '') + str(speed) + '%'
    digest = hashlib.sha256((text + voice + rate + str(time.time_ns())).encode()).hexdigest()[:14]
    path = os.path.join(DOWNLOAD_DIR, 'vyro_voice_' + digest + '.mp3')
    try:
        os.makedirs(DOWNLOAD_DIR, exist_ok=True)
        asyncio.run(_make_mp3(text, voice, rate, path))
        if not os.path.isfile(path) or os.path.getsize(path) < 500:
            raise RuntimeError('فایل صوتی ساخته نشد.')
        data['history'].insert(0, {'path': path, 'text': text[:80], 'voice': voice, 'time': int(time.time())})
        data['history'] = data['history'][:10]
        data['pending'] = False
        _save(data)
        return 'FILE:' + path
    except Exception as exc:
        data['pending'] = False
        _save(data)
        try:
            if os.path.exists(path):
                os.remove(path)
        except Exception:
            pass
        return 'TEXT:ساخت ویس انجام نشد: ' + str(exc)[:160]

def _history(data):
    items = data.get('history', [])
    if not items:
        return 'TEXT:هنوز ویسی نساختی. روی «ساخت ویس» بزن.'
    lines = ['📚 آخرین ویس‌های ساخته‌شده:']
    for i, item in enumerate(items[:5], 1):
        lines.append(str(i) + '. ' + item.get('text', 'ویس')[:45])
    lines.extend(['', 'برای ارسال دوباره بنویس: ارسال ۱'])
    return 'TEXT:' + '\n'.join(lines)

def handle_message(text):
    msg = (text or '').strip()
    data = _state()
    s = data['settings']
    if msg in ('/start', '/help', 'بازگشت به منو'):
        data['pending'] = False
        _save(data)
        return _menu(data)
    if msg == '🎙 ساخت ویس':
        data['pending'] = True
        _save(data)
        return 'TEXT:متنت رو همین‌جا بفرست تا به MP3 تبدیلش کنم. 🎧'
    if msg in ('👩 صدای زن', 'صدای زن'):
        s['voice'] = 'female'; _save(data); return _menu(data, 'صدای زن انتخاب شد. 👩')
    if msg in ('👨 صدای مرد', 'صدای مرد'):
        s['voice'] = 'male'; _save(data); return _menu(data, 'صدای مرد انتخاب شد. 👨')
    if msg in ('🇮🇷 فارسی', 'فارسی'):
        s['language'] = 'fa'; _save(data); return _menu(data, 'زبان فارسی انتخاب شد.')
    if msg in ('🇬🇧 English', 'English'):
        s['language'] = 'en'; _save(data); return _menu(data, 'English voice selected.')
    speeds = {'🐢 آرام': -15, 'آرام': -15, '⚡ تند': 15, 'تند': 15, '⏺ عادی': 0, 'عادی': 0}
    if msg in speeds:
        s['rate'] = speeds[msg]; _save(data); return _menu(data, 'سرعت گفتار تغییر کرد.')
    if msg == '📚 آخرین ویس‌ها':
        return _history(data)
    if msg.startswith('ارسال '):
        try:
            index = int(msg.split()[1]) - 1
            path = data['history'][index]['path']
            if os.path.isfile(path):
                return 'FILE:' + path
        except Exception:
            pass
        return 'TEXT:این شماره در تاریخچه وجود ندارد یا فایلش پاک شده است.'
    if msg.startswith('/voice '):
        return _create_voice(msg[7:], data)
    if data.get('pending') and msg:
        return _create_voice(msg, data)
    return _menu(data, 'از دکمه‌ها استفاده کن یا /start را بفرست.')

def handle_file(file_path):
    return 'TEXT:این نسخه ساده فقط متن را به ویس تبدیل می‌کند. برای ساخت MP3 از دکمه «ساخت ویس» استفاده کن.'
