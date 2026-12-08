# -*- coding: utf-8 -*-
"""گورگگ: بازی نقش مخفی گروهی برای VYRO.
دستور گروه: /gorgag
فرمان‌های پیوی: /start join_CODE ، /act NUMBER ، /vote NUMBER ، /status
"""
import os, json, time, random, urllib.request

# VYRO custom-code entry point: exact one-argument signature.
def handle_message(text):
    try:
        return _handle_message(text)
    except Exception as exc:
        return "TEXT:خطای گورگگ: " + str(exc)[:250]

STATE_FILE = os.path.join(DOWNLOAD_DIR, "gorgag_rooms.json")
MIN_PLAYERS, MAX_PLAYERS = 5, 11
ROOM_SECONDS, PHASE_SECONDS, API_TIMEOUT = 90, 45, 12

def _load():
    try:
        with open(STATE_FILE, "r", encoding="utf-8") as f:
            value = json.load(f)
            return value if isinstance(value, dict) else {"rooms": {}}
    except Exception:
        return {"rooms": {}}

def _save(state):
    os.makedirs(os.path.dirname(STATE_FILE), exist_ok=True)
    temp = STATE_FILE + ".tmp"
    with open(temp, "w", encoding="utf-8") as f:
        json.dump(state, f, ensure_ascii=False)
    os.replace(temp, STATE_FILE)

def _api(method, payload):
    if BOT_PLATFORM == "telegram":
        url = "https://api.telegram.org/bot" + BOT_TOKEN + "/" + method
    else:
        url = "https://botapi.rubika.ir/v3/" + BOT_TOKEN + "/" + method
    request = urllib.request.Request(url, data=json.dumps(payload).encode("utf-8"),
        headers={"Content-Type": "application/json", "Accept": "application/json"})
    with urllib.request.urlopen(request, timeout=API_TIMEOUT) as response:
        data = json.loads(response.read().decode("utf-8"))
    if BOT_PLATFORM == "telegram":
        if not data.get("ok"):
            raise RuntimeError(data.get("description", "خطای API"))
        return data.get("result", {})
    if str(data.get("status", "")).upper() != "OK":
        raise RuntimeError(data.get("status_det") or data.get("message") or "خطای API روبیکا")
    return data.get("data") or data

def _send(chat, message, markup=None):
    payload = {"chat_id": str(chat), "text": message}
    if markup:
        if BOT_PLATFORM == "telegram":
            payload["reply_markup"] = markup
        else:
            payload.update(markup)
    return _api("sendMessage", payload)

def _bot_username():
    try:
        info = _api("getMe", {})
        return (info.get("username") or info.get("user_name") or "").lstrip("@")
    except Exception:
        return ""

def _display_name(chat):
    # Telegram's getChat returns the real private-chat display name.
    # Keep a safe fallback for platforms/accounts that do not expose it.
    try:
        info = _api("getChat", {"chat_id": str(chat)})
        if isinstance(info, dict):
            info = info.get("chat") or info.get("user") or info
            first = str(info.get("first_name") or info.get("name") or "").strip()
            last = str(info.get("last_name") or "").strip()
            username = str(info.get("username") or info.get("user_name") or "").strip().lstrip("@")
            full = (first + " " + last).strip()
            if full:
                return full[:48]
            if username:
                return "@" + username[:40]
    except Exception:
        pass
    return "بازیکن"

def _is_group(chat):
    value = str(chat)
    return value.startswith("-") if BOT_PLATFORM == "telegram" else value.startswith("g")

def _new_room(group):
    state = _load()
    rooms = state.setdefault("rooms", {})
    for old in rooms.values():
        if old.get("group") == str(group) and old.get("status") in ("open", "started"):
            return None, "این گروه همین حالا یک اتاق فعال دارد."
    code = "GG-" + str(random.randint(1000, 9999))
    while code in rooms:
        code = "GG-" + str(random.randint(1000, 9999))
    room = {"code": code, "group": str(group), "players": [],
        "created": time.time(), "deadline": time.time() + ROOM_SECONDS,
        "status": "open", "countdown_started": False}
    rooms[code] = room
    _save(state)
    username = _bot_username()
    markup = None
    if username and BOT_PLATFORM == "telegram":
        markup = {"inline_keyboard": [[{"text": "🎮 ورود به اتاق بازی",
            "url": "https://t.me/" + username + "?start=join_" + code}]]}
    elif username and BOT_PLATFORM == "rubika":
        markup = {"chat_keypad_type": "Inline", "chat_keypad": {"rows": [
            {"buttons": [{"id": "gorgag_join", "type": "Link", "button_text": "🎮 ورود به اتاق بازی",
                "button_link": "https://rubika.ir/" + username + "?start=join_" + code}]}
        ]}}
    message = ("🐺 گورگگ | اتاق جدید\n\nکد اتاق: " + code +
        "\nبازیکنان: 0 از 11\nحداقل شروع: 5 نفر\nمهلت ثبت‌نام: 90 ثانیه\n\n"
        "برای ورود، دکمه را بزن و کد را در پیوی ربات بفرست.")
    try:
        _send(group, message, markup)
    except Exception as exc:
        room["status"] = "error"
        _save(state)
        return None, "ارسال پیام اتاق ناموفق بود: " + str(exc)[:160]
    return code, None

def _make_roles(count):
    # For 5-6 players: one wolf. From 7 players: two wolves.
    roles = [
        ("گورگ", "شب‌ها با فرمان /act شماره، یک بازیکن را برای حذف انتخاب کن."),
        ("ردیاب بره", "شب‌ها با /act شماره، نقش یک بازیکن را بررسی کن."),
        ("دکتر بره", "شب‌ها با /act شماره، از یک بازیکن محافظت کن."),
        ("نگهبان بره", "یک‌بار در بازی با /act self از خودت محافظت کن.")
    ]
    if count >= 7:
        roles.append(("گورگ همراه", "هم‌تیمی گورگ هستی؛ شب‌ها با /act شماره هدف گورگ‌ها را ثبت کن."))
    roles.extend([("بره", "قدرت شبانه نداری؛ روزها با /vote شماره رأی بده.")
        for _ in range(max(0, count - len(roles)))])
    return roles[:count]

def _alive(room):
    return [p for p in room.get("players", []) if p.get("alive", True)]

def _player_list(room):
    return "\n".join(str(i) + ". " + p.get("name", "بازیکن")
        for i, p in enumerate(room.get("players", []), 1) if p.get("alive", True))

def _choice_markup(options):
    rows = []
    for start in range(0, len(options), 2):
        chunk = options[start:start + 2]
        if BOT_PLATFORM == "telegram":
            rows.append([{"text": item} for item in chunk])
        else:
            rows.append({"buttons": [{"id": "gg_" + str(start + index), "type": "Simple", "button_text": item} for index, item in enumerate(chunk)]})
    if BOT_PLATFORM == "telegram":
        return {"keyboard": rows, "resize_keyboard": True, "one_time_keyboard": False}
    return {"chat_keypad_type": "New", "chat_keypad": {"rows": rows}}

def _send_choices(room, player, action):
    role = player.get("role", "")
    options = []
    for index, target in enumerate(room.get("players", []), 1):
        if not target.get("alive", True):
            continue
        if target["chat"] == player["chat"] and not (action == "act" and role == "دکتر بره"):
            continue
        if action == "act" and role in ("گورگ", "گورگ همراه") and target.get("team") == "wolves":
            continue
        prefix = "🎯 " if action == "act" else "🗳 "
        options.append(prefix + str(index) + " | " + target.get("name", "بازیکن"))
    if not options:
        return
    title = "🌙 چه کسی را انتخاب می‌کنی؟" if action == "act" else "☀️ به چه کسی رأی می‌دهی؟"
    if action == "act" and role == "دکتر بره":
        title = "🩺 از کدام بازیکن محافظت می‌کنی؟"
    elif action == "act" and role == "ردیاب بره":
        title = "🔎 نقش کدام بازیکن را بررسی می‌کنی؟"
    try:
        _send(player["chat"], title + "\nروی نام بازیکن بزن:", _choice_markup(options))
    except Exception:
        pass

def _finish(room, winner):
    room["status"] = "finished"
    room["winner"] = winner
    room["finished"] = time.time()
    try:
        _send(room["group"], "🏁 بازی گورگگ تمام شد!\nبرنده: " + winner +
            "\n\n" + _player_list(room) + "\n\nبرای بازی تازه دوباره /gorgag را بزنید.")
    except Exception:
        pass

def _check_winner(room):
    alive = _alive(room)
    wolves = [p for p in alive if p.get("team") == "wolves"]
    towns = [p for p in alive if p.get("team") != "wolves"]
    if not wolves:
        _finish(room, "بره‌ها 🎉")
        return True
    if len(wolves) >= len(towns):
        _finish(room, "گورگ‌ها 🐺")
        return True
    return False

def _begin_night(room):
    room["phase"] = "night"
    room["phase_deadline"] = time.time() + PHASE_SECONDS
    room["actions"] = {}
    _send(room["group"], "🌙 شب آغاز شد. انتخاب نقش‌ها با دکمه‌های پیوی انجام می‌شود. مهلت: ۴۵ ثانیه.")
    for player in _alive(room):
        role = player.get("role", "")
        if role in ("گورگ", "گورگ همراه", "ردیاب بره", "دکتر بره"):
            _send_choices(room, player, "act")
        elif role == "نگهبان بره" and not player.get("shield_used"):
            try:
                _send(player["chat"], "🌙 شب شروع شد؛ برای محافظت از خودت دکمه را بزن.", _choice_markup(["🛡 استفاده از سپر"]))
            except Exception:
                pass
        else:
            try:
                _send(player["chat"], "🌙 شب شروع شد. این نقش توانایی شبانه ندارد.")
            except Exception:
                pass

def _begin_day(room, announcement):
    room["phase"] = "day"
    room["phase_deadline"] = time.time() + PHASE_SECONDS
    room["votes"] = {}
    _send(room["group"], announcement + "\n\n☀️ روز آغاز شد؛ رأی‌گیری در پیوی انجام می‌شود. مهلت: ۴۵ ثانیه.\n\nبازیکنان زنده:\n" + _player_list(room))
    for player in _alive(room):
        _send_choices(room, player, "vote")

def _resolve_night(room):
    alive = _alive(room)
    actions = room.get("actions", {})
    wolf_votes = {}
    for p in alive:
        if p.get("team") == "wolves":
            target = actions.get(p["chat"])
            if target and target != p["chat"]:
                wolf_votes[target] = wolf_votes.get(target, 0) + 1
    victim_chat = None
    if wolf_votes:
        high = max(wolf_votes.values())
        choices = [key for key, value in wolf_votes.items() if value == high]
        victim_chat = random.choice(choices)
    protected = set()
    tracker_results = []
    for p in alive:
        target = actions.get(p["chat"])
        if p.get("role") == "دکتر بره" and target:
            protected.add(target)
        elif p.get("role") == "نگهبان بره" and target == p["chat"]:
            protected.add(p["chat"])
            p["shield_used"] = True
        elif p.get("role") == "ردیاب بره" and target:
            found = next((x for x in alive if x["chat"] == target), None)
            if found:
                tracker_results.append((p["chat"], found.get("name", "بازیکن"),
                    "گورگ" if found.get("team") == "wolves" else "بره"))
    for chat, name, result in tracker_results:
        try:
            _send(chat, "🔎 نتیجه ردیاب بره: " + name + " در تیم " + result + " است.")
        except Exception:
            pass
    if victim_chat and victim_chat not in protected:
        victim = next((p for p in alive if p["chat"] == victim_chat), None)
        if victim:
            victim["alive"] = False
            announcement = "🐺 صبح شد؛ " + victim.get("name", "یک بازیکن") + " از بازی حذف شد."
    elif victim_chat and victim_chat in protected:
        announcement = "☀️ صبح شد؛ حمله گورگ‌ها با موفقیت خنثی شد و کسی حذف نشد."
    else:
        announcement = "☀️ صبح شد؛ دیشب کسی حذف نشد."
    if _check_winner(room):
        return
    _begin_day(room, announcement)

def _resolve_day(room):
    votes = room.get("votes", {})
    counts = {}
    for voter, target in votes.items():
        if any(p["chat"] == voter and p.get("alive", True) for p in room["players"]) and any(
            p["chat"] == target and p.get("alive", True) for p in room["players"]):
            counts[target] = counts.get(target, 0) + 1
    announcement = "🗳 رأی‌گیری تمام شد؛ کسی حذف نشد."
    if counts:
        high = max(counts.values())
        winners = [chat for chat, value in counts.items() if value == high]
        if len(winners) == 1:
            target = winners[0]
            player = next(p for p in room["players"] if p["chat"] == target)
            player["alive"] = False
            announcement = "⚖️ " + player.get("name", "بازیکن") + " با رأی گروه از بازی خارج شد."
        else:
            announcement = "⚖️ رأی‌ها مساوی شد؛ هیچ‌کس حذف نشد."
    if _check_winner(room):
        return
    _send(room["group"], announcement)
    room["round"] = int(room.get("round", 1)) + 1
    _begin_night(room)

def _start_room(state, room):
    players = room["players"]
    roles = _make_roles(len(players))
    random.shuffle(roles)
    for player, role in zip(players, roles):
        player["role"], player["alive"] = role[0], True
        player["team"] = "wolves" if role[0] in ("گورگ", "گورگ همراه") else "town"
        player["shield_used"] = False
    room["status"] = "started"
    room["started"] = time.time()
    room["round"] = 1
    room["phase"] = "night"
    room["phase_deadline"] = time.time() + PHASE_SECONDS
    room["actions"] = {}
    failed = []
    for player, role in zip(players, roles):
        try:
            _send(player["chat"], "🐑 بازی گورگگ شروع شد!\n\n🎭 نقش تو: " + role[0] + "\n📜 وظیفه: " + role[1] + "\n\nنقشت را محرمانه نگه دار.")
            player["role_sent"] = True
        except Exception as exc:
            player["role_sent"] = False
            player["delivery_error"] = str(exc)[:100]
            failed.append(player)
    if failed:
        room["status"] = "cancelled"
        room["phase"] = "cancelled"
        try:
            _send(room["group"], "⚠️ بازی شروع نشد؛ ارسال نقش برای همه بازیکنان موفق نبود. همه باید ابتدا پیوی ربات را باز کرده و /start را بزنند، سپس اتاق تازه بسازید.")
        except Exception:
            pass
        for player in players:
            try:
                _send(player["chat"], "⚠️ این بازی به دلیل نرسیدن پیام نقش به همه بازیکنان لغو شد. لطفاً برای بازی بعدی پیوی ربات را باز نگه دار.")
            except Exception:
                pass
        return
    try:
        _send(room["group"], "🐑 بازی گورگگ آغاز شد! نقش‌ها در پیوی ارسال شدند.\n\nفهرست بازیکنان:\n" + _player_list(room) + "\n\n🌙 شب اول شروع شد؛ انتخاب‌ها را با دکمه‌های پیوی انجام دهید.")
    except Exception:
        room["status"] = "cancelled"
        room["phase"] = "cancelled"
        for player in players:
            try:
                _send(player["chat"], "⚠️ بازی به دلیل خطای ارسال پیام گروه لغو شد.")
            except Exception:
                pass
        return
    for player in players:
        role = player["role"]
        if role in ("گورگ", "گورگ همراه", "ردیاب بره", "دکتر بره"):
            _send_choices(room, player, "act")
        elif role == "نگهبان بره":
            try:
                _send(player["chat"], "🌙 شب اول؛ برای محافظت از خودت دکمه را بزن.", _choice_markup(["🛡 استفاده از سپر"]))
            except Exception:
                pass
        else:
            try:
                _send(player["chat"], "🌙 شب اول شروع شد؛ در روز دکمه‌های رأی‌گیری را می‌بینی.")
            except Exception:
                pass

def _join(code, private_chat):
    state = _load()
    room = state.get("rooms", {}).get(code)
    if not room or room.get("status") != "open":
        return "کد اتاق معتبر نیست یا ثبت‌نام تمام شده است."
    if time.time() >= room.get("deadline", 0):
        return "مهلت ثبت‌نام تمام شده است."
    players = room["players"]
    if any(p.get("chat") == str(private_chat) for p in players):
        return "قبلاً در این اتاق ثبت‌نام کرده‌ای."
    if len(players) >= MAX_PLAYERS:
        return "ظرفیت اتاق تکمیل است."
    display_name = _display_name(private_chat)
    if display_name == "بازیکن":
        display_name = "بازیکن " + str(len(players) + 1)
    players.append({"user": str(private_chat), "chat": str(private_chat),
        "name": display_name})
    _save(state)
    _send(room["group"], "✅ یک بازیکن وارد اتاق " + code + " شد.\nظرفیت: " +
        str(len(players)) + " از 11")
    if len(players) == MAX_PLAYERS:
        room["countdown_started"] = True
        _save(state)
        for number in (3, 2, 1):
            _send(room["group"], "⏳ شروع بازی: " + str(number))
            time.sleep(1)
        latest = _load()
        current = latest.get("rooms", {}).get(code)
        if current and current.get("status") == "open" and len(current["players"]) >= MIN_PLAYERS:
            _start_room(latest, current)
            _save(latest)
    return "ثبت‌نام موفق بود!\nکد: " + code + "\nبازیکنان: " + str(len(players)) + " از 11"

def _find_private_room(chat):
    state = _load()
    for room in reversed(list(state.get("rooms", {}).values())):
        if room.get("status") == "started" and any(
            p.get("chat") == str(chat) for p in room.get("players", [])):
            return state, room
    return state, None

def _player_by_number(room, number):
    players = room.get("players", [])
    if number < 1 or number > len(players):
        return None
    player = players[number - 1]
    return player if player.get("alive", True) else None

def _private_command(msg, chat):
    state, room = _find_private_room(chat)
    if not room:
        return None
    player = next((p for p in room["players"] if p["chat"] == str(chat)), None)
    if not player or not player.get("alive", True):
        return "از بازی خارج شده‌ای."
    if msg == "🛡 استفاده از سپر":
        msg = "/act self"
    elif msg.startswith("🎯 "):
        msg = "/act " + msg[2:].split("|", 1)[0].strip()
    elif msg.startswith("🗳 "):
        msg = "/vote " + msg[2:].split("|", 1)[0].strip()
    if msg == "/status":
        return "وضعیت: " + room.get("phase", "نامشخص") + "\nدور: " + str(room.get("round", 1)) + \
            "\nبازیکنان زنده:\n" + _player_list(room)
    if msg.startswith("/act "):
        if room.get("phase") != "night":
            return "الان شب نیست؛ فرمان شبانه فقط در مرحله شب پذیرفته می‌شود."
        role = player.get("role")
        if role not in ("گورگ", "گورگ همراه", "ردیاب بره", "دکتر بره", "نگهبان بره"):
            return "نقش تو توانایی شبانه ندارد."
        raw = msg.split(None, 1)[1].strip().lower()
        if role == "نگهبان بره":
            if player.get("shield_used"):
                return "سپر یک‌بار مصرفت قبلاً استفاده شده است."
            if raw != "self":
                return "فرمان درست برای نگهبان بره: /act self"
            target = str(chat)
        else:
            try:
                number = int(raw)
            except Exception:
                return "شماره بازیکن را درست وارد کن؛ نمونه: /act 3"
            target_player = _player_by_number(room, number)
            if not target_player:
                return "شماره بازیکن معتبر نیست یا آن بازیکن حذف شده است."
            target = target_player["chat"]
            if target == str(chat) and role != "دکتر بره":
                return "نمی‌توانی خودت را انتخاب کنی."
            if role in ("گورگ", "گورگ همراه") and target_player.get("team") == "wolves":
                return "گورگ‌ها نمی‌توانند هم‌تیمی خود را هدف بگیرند."
        room.setdefault("actions", {})[str(chat)] = target
        _save(state)
        return "✅ انتخاب شبانه‌ات ثبت شد."
    if msg.startswith("/vote "):
        if room.get("phase") != "day":
            return "رأی‌گیری فقط در مرحله روز فعال است."
        try:
            number = int(msg.split(None, 1)[1].strip())
        except Exception:
            return "فرمان درست: /vote 3"
        target_player = _player_by_number(room, number)
        if not target_player or target_player["chat"] == str(chat):
            return "شماره بازیکن معتبر نیست؛ نمی‌توانی به خودت رأی بدهی."
        room.setdefault("votes", {})[str(chat)] = target_player["chat"]
        _save(state)
        return "🗳 رأی تو ثبت شد. تا پایان مهلت می‌توانی رأی را تغییر بدهی."
    return None

def _tick():
    state = _load()
    changed = False
    now = time.time()
    for room in list(state.get("rooms", {}).values()):
        if room.get("status") == "open" and not room.get("countdown_started") and now >= room.get("deadline", 0):
            if len(room.get("players", [])) >= MIN_PLAYERS:
                _start_room(state, room)
            else:
                room["status"] = "cancelled"
                _send(room["group"], "⏰ مهلت تمام شد؛ چون کمتر از ۵ نفر ثبت‌نام کردند، اتاق لغو شد.")
            changed = True
        elif room.get("status") == "started" and now >= room.get("phase_deadline", now + 1):
            if room.get("phase") == "night":
                _resolve_night(room)
            elif room.get("phase") == "day":
                _resolve_day(room)
            changed = True
    if changed:
        _save(state)

def _handle_message(text):
    msg = (text or "").strip()
    if msg in ("/help", "/راهنما"):
        return "TEXT:🐺 راهنمای گورگگ\n\nدر گروه: /gorgag برای ساخت اتاق\nدر پیوی: کد GG- را بفرست تا وارد شوی.\nدر بازی: دکمه‌های انتخاب را بزن.\n/status وضعیت بازی را نشان می‌دهد."
    if msg == "__VYRO_SCHEDULE_TICK__":
        try:
            _tick()
        except Exception:
            pass
        return "SILENT:"
    if msg.startswith("/start"):
        payload = msg.partition(" ")[2].strip()
        if payload.startswith("join_"):
            if _is_group(CHAT_ID):
                return "TEXT:برای ورود به بازی، دکمه ورود را بزن و ربات را در پیوی باز کن."
            return "TEXT:" + _join(payload[5:].upper(), CHAT_ID)
        return "TEXT:به گورگگ خوش آمدی! کد اتاق را از گروه دریافت کن و همین‌جا بفرست."
    if msg.lower().startswith("/gorgag") or msg.startswith("!گورگگ") or msg.startswith("/گورگگ"):
        if not _is_group(CHAT_ID):
            return "TEXT:ساخت اتاق فقط داخل گروه امکان‌پذیر است."
        code, error = _new_room(CHAT_ID)
        return "TEXT:" + error if error else "SILENT:"
    if msg.upper().startswith("GG-"):
        if _is_group(CHAT_ID):
            return "TEXT:کد اتاق را در پیوی ربات بفرست، نه داخل گروه."
        return "TEXT:" + _join(msg.upper(), CHAT_ID)
    if msg.startswith("🎯 ") or msg.startswith("🗳 ") or msg == "🛡 استفاده از سپر":
        result = _private_command(msg, CHAT_ID)
        if result is not None:
            return "TEXT:" + result
    if msg in ("/status",) or msg.startswith("/act ") or msg.startswith("/vote "):
        result = _private_command(msg, CHAT_ID)
        if result is not None:
            return "TEXT:" + result
    return "SILENT:"
