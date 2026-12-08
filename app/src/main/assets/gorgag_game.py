# -*- coding: utf-8 -*-
"""گورگگ ساده - مخصوص ربات روبیکا در VYRO"""

import os
import json
import time
import random
import urllib.request

MIN_PLAYERS = 5
MAX_PLAYERS = 11
JOIN_SECONDS = 90
PHASE_SECONDS = 45


def _state_path():
    return os.path.join(DOWNLOAD_DIR, "gorgag_rubika.json")


def _load():
    try:
        with open(_state_path(), "r", encoding="utf-8") as f:
            data = json.load(f)
        if isinstance(data, dict):
            return data
    except Exception:
        pass
    return {"rooms": {}}


def _save(data):
    os.makedirs(DOWNLOAD_DIR, exist_ok=True)
    with open(_state_path(), "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False)


def _api(method, data):
    url = "https://botapi.rubika.ir/v3/" + BOT_TOKEN + "/" + method
    body = json.dumps(data, ensure_ascii=False).encode("utf-8")
    request = urllib.request.Request(
        url, data=body,
        headers={"Content-Type": "application/json"}
    )
    with urllib.request.urlopen(request, timeout=15) as response:
        result = json.loads(response.read().decode("utf-8"))
    if str(result.get("status", "")).upper() != "OK":
        raise RuntimeError(
            result.get("status_det") or result.get("message") or "خطای ارتباط با روبیکا"
        )
    return result.get("data") or result


def _send(chat_id, message):
    return _api("sendMessage", {
        "chat_id": str(chat_id),
        "text": str(message)
    })


def _is_group(chat_id):
    return str(chat_id).startswith("g")


def _room_for_player(data, chat_id):
    for room in data["rooms"].values():
        if room.get("status") in ("open", "playing"):
            for player in room.get("players", []):
                if player["chat"] == str(chat_id):
                    return room
    return None


def _players_text(room):
    lines = []
    for i, player in enumerate(room["players"], 1):
        if player.get("alive", True):
            lines.append(str(i) + ". " + player.get("name", "بازیکن"))
    return "\n".join(lines) or "هنوز بازیکنی نیست."


def _create_room(group_id):
    data = _load()
    for room in data["rooms"].values():
        if room.get("group") == str(group_id) and room.get("status") in ("open", "playing"):
            return "این گروه از قبل اتاق فعال دارد."
    code = "GG-" + str(random.randint(1000, 9999))
    while code in data["rooms"]:
        code = "GG-" + str(random.randint(1000, 9999))
    data["rooms"][code] = {
        "code": code,
        "group": str(group_id),
        "players": [],
        "status": "open",
        "deadline": time.time() + JOIN_SECONDS
    }
    _save(data)
    _send(group_id,
        "🐺 اتاق گورگگ ساخته شد!\n"
        "کد ورود: " + code + "\n"
        "برای ورود، همین کد را در پیوی ربات بفرست.\n"
        "حداقل: ۵ نفر | حداکثر: ۱۱ نفر\n"
        "مهلت ثبت‌نام: ۹۰ ثانیه"
    )
    return "اتاق ساخته شد. کد: " + code


def _join_room(code, private_chat):
    data = _load()
    room = data["rooms"].get(code)
    if not room or room.get("status") != "open":
        return "این کد اتاق معتبر نیست یا ثبت‌نام تمام شده است."
    if time.time() > room.get("deadline", 0):
        return "مهلت ثبت‌نام تمام شده است."
    players = room["players"]
    if any(p["chat"] == str(private_chat) for p in players):
        return "قبلاً وارد این اتاق شده‌ای."
    if len(players) >= MAX_PLAYERS:
        return "ظرفیت اتاق تکمیل است."

    number = len(players) + 1
    players.append({
        "chat": str(private_chat),
        "name": "بازیکن " + str(number),
        "alive": True
    })
    _save(data)
    _send(room["group"],
        "✅ یک بازیکن وارد شد. تعداد: " + str(len(players)) + "/11"
    )
    if len(players) == MAX_PLAYERS:
        _start_game(data, room)
        _save(data)
    return "✅ وارد اتاق شدی. بازیکنان: " + str(len(players)) + "/11"


def _start_game(data, room):
    players = room["players"]
    roles = ["گورگ", "دکتر بره"] + ["بره"] * (len(players) - 2)
    random.shuffle(roles)
    for player, role in zip(players, roles):
        player["role"] = role
        player["alive"] = True
        player["action"] = ""
        try:
            if role == "گورگ":
                task = "شب با /act شماره بازیکن را برای حذف انتخاب کن."
            elif role == "دکتر بره":
                task = "شب با /act شماره بازیکن را برای نجات انتخاب کن."
            else:
                task = "روز با /vote شماره بازیکن رأی بده."
            _send(player["chat"],
                "🎭 نقش تو: " + role + "\n" + task +
                "\nکد اتاق: " + room["code"]
            )
        except Exception:
            room["status"] = "cancelled"
            _send(room["group"],
                "بازی لغو شد؛ همه بازیکنان باید قبلاً پیوی ربات را باز کرده باشند."
            )
            return

    room["status"] = "playing"
    room["phase"] = "night"
    room["phase_end"] = time.time() + PHASE_SECONDS
    _send(room["group"],
        "🎮 بازی شروع شد! نقش‌ها در پیوی ارسال شدند.\n"
        "🌙 شب اول؛ مهلت انتخاب ۴۵ ثانیه است."
    )


def _finish(room, winner):
    room["status"] = "finished"
    _send(room["group"], "🏁 بازی تمام شد! برنده: " + winner)


def _check_winner(room):
    alive = [p for p in room["players"] if p.get("alive")]
    wolves = [p for p in alive if p.get("role") == "گورگ"]
    sheep = [p for p in alive if p.get("role") != "گورگ"]
    if not wolves:
        _finish(room, "بره‌ها 🐑")
        return True
    if len(wolves) >= len(sheep):
        _finish(room, "گورگ 🐺")
        return True
    return False


def _next_phase(room):
    alive = [p for p in room["players"] if p.get("alive")]
    if room.get("phase") == "night":
        wolf = next((p for p in alive if p.get("role") == "گورگ"), None)
        doctor = next((p for p in alive if p.get("role") == "دکتر بره"), None)
        victim_id = wolf.get("action") if wolf else ""
        saved_id = doctor.get("action") if doctor else ""
        victim = next((p for p in alive if p["chat"] == victim_id), None)
        if victim and victim_id != saved_id:
            victim["alive"] = False
            note = "🐺 گورگ یک نفر را حذف کرد: " + victim["name"]
        else:
            note = "☀️ صبح شد؛ کسی حذف نشد."
        if _check_winner(room):
            return
        room["phase"] = "day"
        room["votes"] = {}
        _send(room["group"], note + "\n☀️ روز شروع شد. برای رأی: /vote شماره")
    else:
        votes = {}
        for p in alive:
            target = p.get("vote", "")
            if target:
                votes[target] = votes.get(target, 0) + 1
        if votes:
            top = max(votes.values())
            winners = [k for k, v in votes.items() if v == top]
            if len(winners) == 1:
                out = next((p for p in alive if p["chat"] == winners[0]), None)
                if out:
                    out["alive"] = False
                    _send(room["group"], "🗳 " + out["name"] + " با رأی خارج شد.")
        if _check_winner(room):
            return
        for p in room["players"]:
            p["action"] = ""
            p["vote"] = ""
        room["phase"] = "night"
        _send(room["group"], "🌙 شب شد. گورگ و دکتر در پیوی انتخاب کنند.")
    room["phase_end"] = time.time() + PHASE_SECONDS


def _tick():
    data = _load()
    changed = False
    now = time.time()
    for room in data["rooms"].values():
        if room.get("status") == "open" and now >= room.get("deadline", 0):
            if len(room["players"]) >= MIN_PLAYERS:
                _start_game(data, room)
            else:
                room["status"] = "cancelled"
                _send(room["group"], "⏰ اتاق لغو شد؛ تعداد بازیکنان به ۵ نفر نرسید.")
            changed = True
        elif room.get("status") == "playing" and now >= room.get("phase_end", now + 1):
            _next_phase(room)
            changed = True
    if changed:
        _save(data)


def handle_message(text):
    """تابع ورودی الزامی VYRO؛ فقط نسخه روبیکا."""
    try:
        msg = (text or "").strip()
        chat_id = str(CHAT_ID)

        if msg == "__VYRO_SCHEDULE_TICK__":
            _tick()
            return "SILENT:"

        if msg in ("/start", "شروع"):
            return "TEXT:🐺 به گورگگ خوش آمدی! کد اتاق را از گروه بگیر و در پیوی بفرست.\nراهنما: /help"

        if msg in ("/help", "/راهنما"):
            return ("TEXT:راهنمای گورگگ\n"
                    "۱) در گروه /gorgag بزن.\n"
                    "۲) کد GG را در پیوی ربات بفرست.\n"
                    "۳) بازی با ۵ تا ۱۱ نفر شروع می‌شود.\n"
                    "۴) شب: /act شماره\n"
                    "۵) روز: /vote شماره\n"
                    "وضعیت: /status")

        if msg.lower() == "/gorgag":
            if not _is_group(chat_id):
                return "TEXT:ساخت اتاق فقط داخل گروه انجام می‌شود."
            return "TEXT:" + _create_room(chat_id)

        if msg.upper().startswith("GG-"):
            if _is_group(chat_id):
                return "TEXT:کد اتاق را در پیوی ربات بفرست."
            return "TEXT:" + _join_room(msg.upper(), chat_id)

        data = _load()
        room = _room_for_player(data, chat_id)
        if not room:
            return "SILENT:"
        player = next(p for p in room["players"] if p["chat"] == chat_id)
        if not player.get("alive", True):
            return "TEXT:از بازی خارج شده‌ای."

        if msg == "/status":
            return "TEXT:مرحله: " + room.get("phase", "ثبت‌نام") + "\n" + _players_text(room)

        if msg.startswith("/act "):
            if room.get("phase") != "night":
                return "TEXT:الان شب نیست."
            raw = msg.split(None, 1)[1].strip()
            if player.get("role") == "گورگ":
                target_number = int(raw)
                target = room["players"][target_number - 1]
                if not target.get("alive") or target.get("role") == "گورگ":
                    return "TEXT:این هدف معتبر نیست."
                player["action"] = target["chat"]
            elif player.get("role") == "دکتر بره":
                target_number = int(raw)
                target = room["players"][target_number - 1]
                if not target.get("alive"):
                    return "TEXT:این بازیکن در بازی نیست."
                player["action"] = target["chat"]
            else:
                return "TEXT:نقش تو انتخاب شبانه ندارد."
            _save(data)
            return "TEXT:✅ انتخابت ثبت شد."

        if msg.startswith("/vote "):
            if room.get("phase") != "day":
                return "TEXT:رأی‌گیری هنوز شروع نشده است."
            target_number = int(msg.split(None, 1)[1].strip())
            target = room["players"][target_number - 1]
            if not target.get("alive") or target["chat"] == chat_id:
                return "TEXT:شماره بازیکن معتبر نیست."
            player["vote"] = target["chat"]
            _save(data)
            return "TEXT:✅ رأی تو ثبت شد."

        return "SILENT:"
    except (ValueError, IndexError):
        return "TEXT:شماره بازیکن را درست وارد کن. نمونه: /act 2 یا /vote 2"
    except Exception as exc:
        return "TEXT:خطای گورگگ روبیکا: " + str(exc)[:180]
