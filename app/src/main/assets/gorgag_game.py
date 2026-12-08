# -*- coding: utf-8 -*-
# GORGAG - Rubika only
# VYRO custom-script entry point. Keep this function at module level.

import os
import json
import time
import random
import re
import urllib.request

MIN_PLAYERS = 5
MAX_PLAYERS = 11
JOIN_SECONDS = 90
PHASE_SECONDS = 45

def handle_message(text):
    """Required VYRO entry point: handle_message(text)."""
    try:
        return _route(str(text or "").strip())
    except Exception as exc:
        return "TEXT:خطای گورگگ: " + str(exc)[:180]


def _env(name, default=""):
    return str(globals().get(name, default) or default)


def _state_file():
    folder = _env("DOWNLOAD_DIR", ".")
    os.makedirs(folder, exist_ok=True)
    return os.path.join(folder, "gorgag_rubika_state.json")


def _load():
    try:
        with open(_state_file(), "r", encoding="utf-8") as f:
            value = json.load(f)
        if isinstance(value, dict) and isinstance(value.get("rooms"), dict):
            return value
    except Exception:
        pass
    return {"rooms": {}}


def _save(state):
    target = _state_file()
    temp = target + ".tmp"
    with open(temp, "w", encoding="utf-8") as f:
        json.dump(state, f, ensure_ascii=False)
    os.replace(temp, target)


def _api(method, payload):
    token = _env("BOT_TOKEN")
    if not token:
        raise RuntimeError("توکن ربات در VYRO تنظیم نشده است.")
    url = "https://botapi.rubika.ir/v3/" + token + "/" + method
    body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    request = urllib.request.Request(
        url, data=body, headers={"Content-Type": "application/json"},
        method="POST"
    )
    with urllib.request.urlopen(request, timeout=20) as response:
        result = json.loads(response.read().decode("utf-8"))
    status = str(result.get("status", "")).upper()
    if status and status != "OK":
        raise RuntimeError(str(result.get("status_det") or result.get("message") or status))
    return result.get("data") or result


def _send(chat_id, message):
    return _api("sendMessage", {"chat_id": str(chat_id), "text": str(message)})


def _group(chat_id):
    return str(chat_id).startswith("g")


def _room_by_player(state, chat_id):
    wanted = str(chat_id)
    for room in state["rooms"].values():
        if room.get("status") in ("open", "playing"):
            if any(str(p.get("chat")) == wanted for p in room.get("players", [])):
                return room
    return None


def _create(group_id):
    state = _load()
    for room in state["rooms"].values():
        if room.get("group") == str(group_id) and room.get("status") in ("open", "playing"):
            return "این گروه از قبل یک اتاق فعال دارد."
    code = "GG-" + str(random.randint(1000, 9999))
    while code in state["rooms"]:
        code = "GG-" + str(random.randint(1000, 9999))
    state["rooms"][code] = {
        "code": code, "group": str(group_id), "players": [],
        "status": "open", "join_until": time.time() + JOIN_SECONDS
    }
    _save(state)
    _send(group_id,
          "🐺 اتاق گورگگ ساخته شد!\n"
          "کد ورود: " + code + "\n"
          "هر بازیکن کد را در پیوی ربات بفرستد.\n"
          "حداقل ۵ و حداکثر ۱۱ بازیکن؛ مهلت ۹۰ ثانیه.")
    return "اتاق ساخته شد. کد: " + code


def _join(code, private_id):
    state = _load()
    room = state["rooms"].get(code)
    if not room or room.get("status") != "open":
        return "کد اتاق معتبر نیست یا ثبت‌نام تمام شده است."
    if time.time() > room.get("join_until", 0):
        return "مهلت ثبت‌نام تمام شده است."
    players = room["players"]
    if any(str(p["chat"]) == str(private_id) for p in players):
        return "قبلاً وارد این اتاق شده‌ای."
    if len(players) >= MAX_PLAYERS:
        return "ظرفیت اتاق تکمیل است."
    players.append({
        "chat": str(private_id), "name": "بازیکن " + str(len(players) + 1),
        "alive": True
    })
    _save(state)
    _send(room["group"], "✅ بازیکن جدید وارد شد: " + str(len(players)) + "/11")
    if len(players) >= MAX_PLAYERS:
        _start(state, room)
        _save(state)
    return "✅ وارد اتاق شدی. تعداد بازیکنان: " + str(len(players)) + "/11"


def _start(state, room):
    players = room["players"]
    if len(players) < MIN_PLAYERS:
        return
    roles = ["گورگ", "دکتر بره"] + ["بره"] * (len(players) - 2)
    random.shuffle(roles)
    for player, role in zip(players, roles):
        player.update({"role": role, "alive": True, "action": "", "vote": ""})
        instruction = (
            "شب: /act شماره بازیکن برای انتخاب هدف."
            if role == "گورگ" else
            "شب: /act شماره بازیکن برای نجات."
            if role == "دکتر بره" else
            "روز: /vote شماره بازیکن برای رأی دادن."
        )
        try:
            _send(player["chat"], "🎭 نقش تو: " + role + "\n" + instruction +
                  "\nکد اتاق: " + room["code"])
        except Exception:
            room["status"] = "cancelled"
            _send(room["group"], "بازی لغو شد؛ همه بازیکنان باید قبلاً پیوی ربات را باز کرده باشند.")
            return
    room.update({
        "status": "playing", "phase": "night",
        "phase_until": time.time() + PHASE_SECONDS
    })
    _send(room["group"], "🎮 بازی شروع شد! نقش‌ها در پیوی ارسال شدند. شب اول آغاز شد؛ ۴۵ ثانیه.")


def _alive(room):
    return [p for p in room["players"] if p.get("alive")]


def _winner(room):
    alive = _alive(room)
    wolves = [p for p in alive if p.get("role") == "گورگ"]
    sheep = [p for p in alive if p.get("role") != "گورگ"]
    if not wolves:
        return "بره‌ها 🐑"
    if len(wolves) >= len(sheep):
        return "گورگ 🐺"
    return ""


def _finish(room, winner):
    room["status"] = "finished"
    _send(room["group"], "🏁 بازی تمام شد! برنده: " + winner)


def _advance(room):
    alive = _alive(room)
    if room.get("phase") == "night":
        wolf = next((p for p in alive if p.get("role") == "گورگ"), None)
        doctor = next((p for p in alive if p.get("role") == "دکتر بره"), None)
        target_id = wolf.get("action") if wolf else ""
        saved_id = doctor.get("action") if doctor else ""
        target = next((p for p in alive if str(p["chat"]) == str(target_id)), None)
        if target and target_id != saved_id:
            target["alive"] = False
            message = "🌅 صبح شد؛ " + target["name"] + " از بازی خارج شد."
        else:
            message = "🌅 صبح شد؛ کسی از بازی خارج نشد."
        winner = _winner(room)
        if winner:
            _send(room["group"], message)
            _finish(room, winner)
            return
        room["phase"] = "day"
        for p in room["players"]:
            p["vote"] = ""
        _send(room["group"], message + "\n☀️ روز شروع شد. رأی: /vote شماره")
    else:
        counts = {}
        for p in alive:
            target_id = p.get("vote", "")
            if target_id:
                counts[target_id] = counts.get(target_id, 0) + 1
        if counts:
            highest = max(counts.values())
            chosen = [key for key, count in counts.items() if count == highest]
            if len(chosen) == 1:
                out = next((p for p in alive if str(p["chat"]) == str(chosen[0])), None)
                if out:
                    out["alive"] = False
                    _send(room["group"], "🗳 " + out["name"] + " با رأی از بازی خارج شد.")
        winner = _winner(room)
        if winner:
            _finish(room, winner)
            return
        for p in room["players"]:
            p["action"] = ""
            p["vote"] = ""
        room["phase"] = "night"
        _send(room["group"], "🌙 شب شد؛ گورگ و دکتر در پیوی انتخاب کنند.")
    room["phase_until"] = time.time() + PHASE_SECONDS


def _tick():
    state = _load()
    changed = False
    now = time.time()
    for room in state["rooms"].values():
        if room.get("status") == "open" and now >= room.get("join_until", 0):
            if len(room["players"]) >= MIN_PLAYERS:
                _start(state, room)
            else:
                room["status"] = "cancelled"
                _send(room["group"], "⏰ اتاق لغو شد؛ تعداد بازیکنان به ۵ نفر نرسید.")
            changed = True
        elif room.get("status") == "playing" and now >= room.get("phase_until", now + 1):
            _advance(room)
            changed = True
    if changed:
        _save(state)


def _route(message):
    chat_id = _env("CHAT_ID")
    if message == "__VYRO_SCHEDULE_TICK__":
        _tick()
        return "SILENT:"
    if message in ("/start", "شروع"):
        return "TEXT:🐺 به گورگگ روبیکا خوش آمدی! برای راهنما /help را بفرست."
    if message in ("/help", "/راهنما"):
        return ("TEXT:راهنمای گورگگ\n"
                "در گروه: /gorgag برای ساخت اتاق\n"
                "در پیوی: کد GG-1234 برای ورود\n"
                "شب: /act شماره\nروز: /vote شماره\n"
                "وضعیت: /status")
    if message.lower() in ("/gorgag", "ساخت اتاق"):
        return "TEXT:" + _create(chat_id)

    # Accept a room code alone or embedded in a shared link/text.
    code_match = re.search(r"GG-\d{4}", message.upper())
    if code_match:
        return "TEXT:" + _join(code_match.group(0), chat_id)
    if message.lower().startswith("/join"):
        return "TEXT:کد اتاق را هم بفرست؛ نمونه: /join GG-1234"

    state = _load()
    room = _room_by_player(state, chat_id)
    if not room:
        return "SILENT:"
    player = next(p for p in room["players"] if str(p["chat"]) == chat_id)
    if not player.get("alive", True):
        return "TEXT:تو از بازی خارج شده‌ای."
    if message == "/status":
        rows = []
        for i, p in enumerate(room["players"], 1):
            rows.append(str(i) + ". " + p["name"] + (" (زنده)" if p.get("alive") else " (خارج‌شده)"))
        return "TEXT:مرحله: " + str(room.get("phase", "ثبت‌نام")) + "\n" + "\n".join(rows)
    if message.startswith("/act "):
        if room.get("phase") != "night":
            return "TEXT:الان شب نیست."
        if player.get("role") not in ("گورگ", "دکتر بره"):
            return "TEXT:نقش تو انتخاب شبانه ندارد."
        try:
            number = int(message.split()[1])
            target = room["players"][number - 1]
        except (ValueError, IndexError):
            return "TEXT:شماره بازیکن معتبر نیست."
        if not target.get("alive") or (player["role"] == "گورگ" and target.get("role") == "گورگ"):
            return "TEXT:این بازیکن هدف معتبری نیست."
        player["action"] = str(target["chat"])
        _save(state)
        return "TEXT:✅ انتخاب شب ثبت شد."
    if message.startswith("/vote "):
        if room.get("phase") != "day":
            return "TEXT:رأی‌گیری هنوز شروع نشده است."
        try:
            number = int(message.split()[1])
            target = room["players"][number - 1]
        except (ValueError, IndexError):
            return "TEXT:شماره بازیکن معتبر نیست."
        if not target.get("alive") or str(target["chat"]) == chat_id:
            return "TEXT:این بازیکن برای رأی معتبر نیست."
        player["vote"] = str(target["chat"])
        _save(state)
        return "TEXT:✅ رأی تو ثبت شد."
    return "SILENT:"
