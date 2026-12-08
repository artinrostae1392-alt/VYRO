# -*- coding: utf-8 -*-
"""
گورگگ — بازی گروهی نقش مخفی برای VYRO
دستور گروه: /gorgag
ورود خصوصی: /start join_CODE یا ارسال کد اتاق
"""
import os, json, time, random, urllib.request, urllib.error

STATE_FILE = os.path.join(DOWNLOAD_DIR, "gorgag_rooms.json")
MIN_PLAYERS = 5
MAX_PLAYERS = 11
ROOM_SECONDS = 90
API_TIMEOUT = 12

def _load():
    try:
        with open(STATE_FILE, "r", encoding="utf-8") as f:
            data = json.load(f)
            return data if isinstance(data, dict) else {"rooms": {}}
    except Exception:
        return {"rooms": {}}

def _save(state):
    tmp = STATE_FILE + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(state, f, ensure_ascii=False)
    os.replace(tmp, STATE_FILE)

def _api(method, payload):
    if BOT_PLATFORM == "telegram":
        url = "https://api.telegram.org/bot" + BOT_TOKEN + "/" + method
    else:
        url = "https://botapi.rubika.ir/v3/" + BOT_TOKEN + "/" + method
    req = urllib.request.Request(url, data=json.dumps(payload).encode("utf-8"),
        headers={"Content-Type": "application/json", "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=API_TIMEOUT) as res:
        data = json.loads(res.read().decode("utf-8"))
    if BOT_PLATFORM == "telegram":
        if not data.get("ok"):
            raise RuntimeError(data.get("description", "خطای API"))
        return data.get("result", {})
    if str(data.get("status", "")).upper() != "OK":
        raise RuntimeError(data.get("status_det") or data.get("message") or "خطای API روبیکا")
    return data.get("data") or data

def _send(chat, text, markup=None):
    payload = {"chat_id": str(chat), "text": text}
    if markup:
        if BOT_PLATFORM == "telegram":
            payload["reply_markup"] = markup
        else:
            payload.update(markup)
    return _api("sendMessage", payload)

def _edit(chat, message_id, text):
    if not message_id:
        return
    if BOT_PLATFORM == "telegram":
        _api("editMessageText", {"chat_id": str(chat), "message_id": message_id, "text": text})
    else:
        _api("editMessageText", {"chat_id": str(chat), "message_id": str(message_id), "text": text})

def _bot_username():
    try:
        info = _api("getMe", {})
        return (info.get("username") or info.get("user_name") or "").lstrip("@")
    except Exception:
        return ""

def _is_group(chat):
    value = str(chat)
    if BOT_PLATFORM == "telegram":
        return value.startswith("-")
    return value.startswith("g") or value.startswith("g0")

def _new_room(group):
    state = _load()
    rooms = state.setdefault("rooms", {})
    # One open registration room per group; old rooms remain isolated.
    for room in rooms.values():
        if room.get("group") == str(group) and room.get("status") == "open":
            return None, "برای این گروه از قبل یک اتاق در حال ثبت‌نام وجود دارد."
    code = "GG-" + str(random.randint(1000, 9999))
    while code in rooms:
        code = "GG-" + str(random.randint(1000, 9999))
    room = {"code": code, "group": str(group), "players": [],
        "created": time.time(), "deadline": time.time() + ROOM_SECONDS,
        "status": "open", "countdown_started": False}
    rooms[code] = room
    _save(state)
    username = _bot_username()
    if BOT_PLATFORM == "telegram" and username:
        url = "https://t.me/" + username + "?start=join_" + code
        markup = {"inline_keyboard": [[{"text": "🎮 ورود به اتاق بازی", "url": url}]]}
    elif BOT_PLATFORM == "rubika" and username:
        url = "https://rubika.ir/" + username + "?start=join_" + code
        markup = {"chat_keypad_type": "Inline", "chat_keypad": {"rows": [
            {"buttons": [{"id": "gorgag_join", "type": "Link", "button_text": "🎮 ورود به اتاق بازی", "button_link": url}]}
        ]}}
    else:
        markup = None
    text = ("🐺 گورگگ | اتاق جدید ساخته شد\n\n"
        "کد اتاق: " + code + "\n"
        "بازیکنان: 0 از 11\n"
        "حداقل برای شروع: 5 نفر\n"
        "زمان ثبت‌نام: 90 ثانیه\n\n"
        "برای ورود، دکمه را بزن و در پیوی ربات کد اتاق را ارسال کن.\n"
        "با رسیدن به 11 بازیکن، شمارش معکوس 3 ثانیه‌ای شروع می‌شود.")
    try:
        _send(group, text, markup)
    except Exception as exc:
        rooms[code]["status"] = "error"
        _save(state)
        return None, "ساخت پیام اتاق ناموفق بود: " + str(exc)[:180]
    return code, None

def _role_set(count):
    # Role names and duties are original to Gorgag.
    roles = [
        ("گرگ‌سالار", "عضو گروه گرگ‌ها هستی. شب‌ها با گرگ‌ها یک نفر را انتخاب کنید."),
        ("ردگیر", "هر شب نام یک بازیکن را برای بررسی انتخاب کن؛ نتیجه فقط برای تو ارسال می‌شود."),
        ("درمانگر", "هر شب می‌توانی از یک بازیکن در برابر حذف محافظت کنی."),
        ("سپربان", "یک‌بار در بازی می‌توانی از خودت محافظت کنی."),
    ]
    if count >= 7:
        roles.append(("سایه‌رو", "هم‌تیمی گرگ‌سالار هستی؛ شب‌ها در انتخاب هدف همراهی کن."))
    roles += [("آبادی‌نشین", "قدرت ویژه نداری؛ با گفت‌وگو و رأی‌دادن هویت گرگ‌ها را پیدا کن.")
        for _ in range(max(0, count - len(roles)))]
    return roles[:count]

def _start_room(state, room):
    room["status"] = "started"
    room["started"] = time.time()
    players = room["players"]
    roles = _role_set(len(players))
    random.shuffle(roles)
    for player, role in zip(players, roles):
        private_chat = player.get("chat")
        if not private_chat:
            continue
        msg = ("🐺 گورگگ شروع شد!\n\n"
            "🎭 نقش تو: " + role[0] + "\n\n"
            "📜 وظیفه: " + role[1] + "\n\n"
            "نقشت را محرمانه نگه دار؛ در گروه درباره آن چیزی نگو.")
        try:
            _send(private_chat, msg)
            player["role_sent"] = True
        except Exception as exc:
            player["role_sent"] = False
            player["delivery_error"] = str(exc)[:120]
    _send(room["group"], "🐺 بازی گورگگ آغاز شد!\nثبت‌نام بسته شد. نقش‌ها در پیوی ارسال شدند.\nبازیکنان: " + str(len(players)))
    room["roles_assigned"] = True

def _join(code, private_chat, user_id, display):
    state = _load()
    room = state.get("rooms", {}).get(code)
    if not room or room.get("status") != "open":
        return "این کد اتاق معتبر نیست یا ثبت‌نام آن تمام شده است."
    if time.time() >= room.get("deadline", 0):
        return "زمان ثبت‌نام این اتاق تمام شده است."
    players = room["players"]
    if any(p.get("user") == str(user_id) or p.get("chat") == str(private_chat) for p in players):
        return "تو قبلاً در این اتاق ثبت‌نام کرده‌ای."
    if len(players) >= MAX_PLAYERS:
        return "ظرفیت این اتاق تکمیل شده است."
    players.append({"user": str(user_id), "chat": str(private_chat), "name": display[:50]})
    _save(state)
    _send(room["group"], "✅ یک بازیکن به اتاق " + code + " پیوست.\n👥 ظرفیت: " + str(len(players)) + " از 11")
    if len(players) == MAX_PLAYERS:
        room["countdown_started"] = True
        _save(state)
        for n in (3, 2, 1):
            _send(room["group"], "⏳ شروع بازی گورگگ: " + str(n))
            time.sleep(1)
        latest = _load()
        current = latest.get("rooms", {}).get(code)
        if current and current.get("status") == "open" and len(current.get("players", [])) >= MIN_PLAYERS:
            _start_room(latest, current)
            _save(latest)
    return "ثبت‌نامت با موفقیت انجام شد!\nاتاق: " + code + "\nبازیکنان: " + str(len(players)) + " از 11"

def _tick():
    state = _load()
    changed = False
    now = time.time()
    for room in list(state.get("rooms", {}).values()):
        if room.get("status") != "open":
            continue
        if room.get("countdown_started"):
            continue
        if now >= room.get("deadline", 0):
            count = len(room.get("players", []))
            if count >= MIN_PLAYERS:
                _start_room(state, room)
            else:
                room["status"] = "cancelled"
                _send(room["group"], "⏰ زمان ثبت‌نام گورگگ تمام شد؛ چون کمتر از 5 بازیکن ثبت‌نام کردند، اتاق لغو شد.")
            changed = True
    if changed:
        _save(state)

def handle_message(text):
    msg = (text or "").strip()
    if msg == "__VYRO_SCHEDULE_TICK__":
        try:
            _tick()
        except Exception:
            pass
        return "SILENT:"
    if msg.startswith("/start"):
        payload = msg.partition(" ")[2].strip()
        if payload.startswith("join_"):
            code = payload[5:].upper()
            return "TEXT:" + _join(code, CHAT_ID, CHAT_ID, "بازیکن")
        return "TEXT:به گورگگ خوش آمدی! برای ورود، کد اتاق را از گروه دریافت کن و همین‌جا بفرست."
    if msg.lower().startswith("/gorgag") or msg.lower().startswith("/gorgag@") or msg.startswith("!گورگگ") or msg.startswith("/گورگگ"):
        if not _is_group(CHAT_ID):
            return "TEXT:ساخت اتاق فقط داخل گروه امکان‌پذیر است."
        code, error = _new_room(CHAT_ID)
        return "TEXT:" + error if error else "SILENT:"
    if msg.upper().startswith("GG-"):
        return "TEXT:" + _join(msg.upper(), CHAT_ID, CHAT_ID, "بازیکن")
    return "SILENT:"
