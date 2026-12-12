# -*- coding: utf-8 -*-
# GORGAG - Rubika-only Werewolf game for VYRO
# Required VYRO entry point: handle_message(text)

import os
import json
import time
import random
import re
import urllib.request

MIN_PLAYERS = 5
MAX_PLAYERS = 15
JOIN_SECONDS = 90
PHASE_SECONDS = 60

ROLE_INFO = {
    "گورگ": "تیم گورگ‌ها؛ هر شب همراه دیگر گورگ‌ها یک بازیکن را برای حذف انتخاب می‌کنی.",
    "گورگ‌سالار": "تیم گورگ‌ها؛ در انتخاب شبانه شرکت می‌کنی و اگر رأی گروه مساوی شود، رأی تو در صورت قرارگرفتن بین گزینه‌های مساوی تعیین‌کننده است.",
    "گرگ‌نما": "تیم گورگ‌ها؛ همراه گروه گورگ‌ها در انتخاب هدف شبانه شرکت می‌کنی.",
    "دکتر بره": "تیم بره‌ها؛ هر شب یک بازیکن را انتخاب کن تا در برابر حمله شب محافظت شود. می‌توانی خودت را هم انتخاب کنی.",
    "کارآگاه بره": "تیم بره‌ها؛ هر شب یک بازیکن را بررسی کن تا بفهمی عضو تیم گورگ‌هاست یا تیم بره‌ها.",
    "پیشگو بره": "تیم بره‌ها؛ هر شب یک بازیکن را انتخاب کن تا نقش دقیق او را به‌صورت خصوصی ببینی.",
    "نگهبان بره": "تیم بره‌ها؛ هر شب از یک بازیکن محافظت کن. نمی‌توانی دو شب پیاپی از همان بازیکن محافظت کنی.",
    "شکارچی بره": "تیم بره‌ها؛ اگر از بازی خارج شوی، یک فرصت پایانی داری تا یک بازیکن دیگر را نیز با خودت خارج کنی.",
    "شهردار بره": "تیم بره‌ها؛ رأی تو در رأی‌گیری روز همیشه دو امتیاز دارد.",
    "قاضی بره": "تیم بره‌ها؛ یک بار در بازی، اگر رأی روز مساوی شود، می‌توانی یکی از بازیکنان مساوی را برای حذف انتخاب کنی.",
    "نجاتگر بره": "تیم بره‌ها؛ یک بار در بازی، یک بازیکن را برای نجات از حمله شب انتخاب کن.",
    "جاسوس بره": "تیم بره‌ها؛ هر شب یک بازیکن را بررسی کن تا بفهمی نشانه‌ای از تیم گورگ‌ها دارد یا نه.",
    "پیشگوی تازه‌کار": "تیم بره‌ها؛ یک بار در بازی می‌توانی تیم یک بازیکن را بررسی کنی.",
    "ردیاب بره": "تیم بره‌ها؛ هر شب بررسی کن که بازیکن انتخاب‌شده توانایی شبانه دارد یا نه.",
    "پژوهشگر بره": "تیم بره‌ها؛ یک بار در بازی نقش دقیق یک بازیکن را بررسی کن.",
    "سخنگوی بره": "تیم بره‌ها؛ یک بار در بازی پیش از ثبت رأی، توانایی رأی دوبرابر را فعال کن.",
    "هم‌پیمان بره": "تیم بره‌ها؛ اگر دو هم‌پیمان در ترکیب باشند، در آغاز بازی یکدیگر را می‌شناسید و از خروج هم‌پیمانت باخبر می‌شوی.",
    "چشم‌بان بره": "تیم بره‌ها؛ در آغاز بازی، پیشگوی بره را می‌شناسی.",
    "غیب‌گوی بره": "تیم بره‌ها؛ هر صبح یک نقش را که در ترکیب فعلی بازی نیست، به‌صورت خصوصی می‌بینی.",
    "پیشگوی وارونه": "تیم بره‌ها؛ هر شب یک بازیکن را بررسی کن و نقشی را می‌بینی که نقش واقعی او نیست.",
    "صلح‌جوی بره": "تیم بره‌ها؛ یک بار در بازی هنگام رأی‌گیری می‌توانی از حذف روز جلوگیری کنی.",
    "خواب‌بان بره": "تیم بره‌ها؛ یک بار در بازی می‌توانی شب را آرام کنی تا توانایی‌های شبانه آن شب اثری نداشته باشند.",
    "گرگ‌نمای بره": "تیم بره‌ها؛ عضو واقعی تیم بره‌ها هستی، اما بررسی‌های تیمی تو را گورگ تشخیص می‌دهند.",
    "دانای پیر": "تیم بره‌ها؛ یک بار می‌توانی از حمله شب جان سالم به در ببری.",
    "احمق بره": "تیم بره‌ها؛ هر شب با بررسی یک بازیکن، نتیجه‌ای تصادفی دریافت می‌کنی.",
    "خائن بره": "تیم بره‌ها؛ اگر همه گورگ‌ها از بازی خارج شوند، به تیم آن‌ها می‌پیوندی.",
    "نفرین‌شده بره": "تیم بره‌ها؛ اگر گورگ‌ها تو را هدف بگیرند، به‌جای حذف‌شدن به تیم آن‌ها می‌پیوندی.",
    "همزاد بره": "تیم بره‌ها؛ در شب اول یک بازیکن را به‌عنوان الگو انتخاب کن؛ اگر او حذف شود، نقش او را به ارث می‌بری.",
    "کدخدا بره": "تیم بره‌ها؛ یک بار از حذف‌شدن با رأی روز نجات پیدا می‌کنی.",
    "شاهزاده بره": "تیم بره‌ها؛ اولین بار که با رأی روز انتخاب شوی، از حذف نجات پیدا می‌کنی.",
    "بره ساده": "تیم بره‌ها؛ توانایی ویژه‌ای نداری. با گفت‌وگو، تحلیل رفتارها و رأی‌دادن به تیمت کمک کن.",
    "بره نگهبان": "تیم بره‌ها؛ یک بار می‌توانی از حمله شب جان سالم به در ببری."
}
WOLF_ROLES = {"گورگ", "گورگ‌سالار", "گرگ‌نما"}
WOLF_APPEAR_ROLES = {"گرگ‌نمای بره"}
ROLE_ORDER = [
    "گورگ", "گورگ‌سالار", "گرگ‌نما", "دکتر بره", "کارآگاه بره",
    "پیشگو بره", "نگهبان بره", "شکارچی بره", "شهردار بره",
    "قاضی بره", "نجاتگر بره", "جاسوس بره", "پیشگوی تازه‌کار",
    "کدخدا بره", "شاهزاده بره", "بره ساده", "بره نگهبان",
    "ردیاب بره", "پژوهشگر بره", "سخنگوی بره", "هم‌پیمان بره",
    "چشم‌بان بره", "غیب‌گوی بره", "پیشگوی وارونه",
    "صلح‌جوی بره", "خواب‌بان بره", "گرگ‌نمای بره",
    "دانای پیر", "احمق بره", "خائن بره", "نفرین‌شده بره", "همزاد بره"
]

def handle_message(text):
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
    request = urllib.request.Request(url, data=body,
        headers={"Content-Type": "application/json"}, method="POST")
    with urllib.request.urlopen(request, timeout=20) as response:
        result = json.loads(response.read().decode("utf-8"))
    status = str(result.get("status", "")).upper()
    if status and status != "OK":
        raise RuntimeError(str(result.get("status_det") or result.get("message") or status))
    return result.get("data") or result

def _send(chat_id, message):
    return _api("sendMessage", {"chat_id": str(chat_id), "text": str(message)})

def _send_keypad(chat_id, result):
    if not str(result).startswith("KEYBOARD:"):
        return _send(chat_id, str(result).removeprefix("TEXT:"))
    spec = json.loads(str(result).split(":", 1)[1])
    rows = []
    for i, row in enumerate(spec.get("buttons", [])[:10]):
        buttons = []
        for j, label in enumerate(row[:8]):
            label = str(label).strip()[:64]
            if label:
                buttons.append({"id": "gorgag_" + str(i) + "_" + str(j),
                                "type": "Simple", "button_text": label})
        if buttons:
            rows.append({"buttons": buttons})
    if not rows:
        return _send(chat_id, spec.get("text", ""))
    return _api("sendMessage", {
        "chat_id": str(chat_id), "text": str(spec.get("text", "")),
        "chat_keypad_type": "New",
        "chat_keypad": {"rows": rows, "resize_keyboard": True, "one_time_keyboard": False}
    })

def _push_player_keyboard(room, player):
    if not player.get("alive") and not (
        player.get("role") == "شکارچی بره" and
        str(room.get("hunter_pending", "")) == str(player.get("chat", ""))
    ):
        player["keyboard_pending"] = False
        return
    if room.get("phase") == "judge" and str(room.get("judge_pending", "")) == str(player.get("chat", "")):
        candidates = [p for p in room["players"] if str(p["chat"]) in room.get("judge_choices", [])]
        result = _keyboard("⚖️ یک گزینه را برای شکستن تساوی انتخاب کن:",
                           [["قاضی:" + _player_label(room, p)] for p in candidates])
    else:
        result = _role_keyboard(room, player)
    try:
        if result.startswith("KEYBOARD:"):
            _send_keypad(player["chat"], result)
        elif result.startswith("TEXT:"):
            _send(player["chat"], result[5:])
        player["keyboard_pending"] = False
    except Exception:
        player["keyboard_pending"] = True
        raise

def _push_phase_keyboards(room):
    for player in room.get("players", []):
        try:
            _push_player_keyboard(room, player)
        except Exception:
            _send(room["group"], "⚠️ ارسال کیبورد برای یکی از بازیکنان ناموفق بود؛ او می‌تواند «انتخاب» را دوباره بزند.")

def _remaining(room):
    deadline = room.get("join_until") if room.get("status") == "open" else room.get("phase_until")
    if not deadline:
        return 0
    return max(0, int(float(deadline) - time.time() + 0.999))

def _phase_label(phase):
    labels = {
        "night": "🌙 شب و انتخاب نقش‌ها",
        "day": "☀️ گفت‌وگوی روز",
        "vote": "🗳 رأی‌گیری",
        "judge": "⚖️ تصمیم قاضی",
        "hunter": "🐑 انتخاب پایانی شکارچی",
    }
    return labels.get(str(phase or ""), "نامشخص")

def _keyboard(message, rows):
    clean = []
    for row in rows:
        if row:
            clean.append([str(x)[:64] for x in row[:8]])
    # VYRO accepts at most 10 keypad rows; pack player choices two per row.
    if len(clean) > 10:
        flat = [item for row in clean for item in row]
        clean = [flat[i:i + 2] for i in range(0, len(flat), 2)]
    if not clean:
        return "TEXT:" + message
    return "KEYBOARD:" + json.dumps({"text": message, "buttons": clean}, ensure_ascii=False)

def _room_by_player(state, chat_id):
    wanted = str(chat_id)
    active = [r for r in state["rooms"].values() if r.get("status") in ("open", "playing")]
    for room in active:
        if any(str(p.get("chat")) == wanted for p in room.get("players", [])):
            return room
    # Group commands such as /players and /status must resolve the room by group ID too.
    return next((r for r in active if str(r.get("group")) == wanted), None)

def _alive(room):
    return [p for p in room.get("players", []) if p.get("alive")]

def _player_index(room, player):
    return room["players"].index(player) + 1

def _player_label(room, player):
    return str(_player_index(room, player)) + ". " + player.get("name", "بازیکن")

def _elimination_role_text(room, player):
    if room.get("settings", {}).get("reveal_roles", True):
        return " — نقش: " + str(player.get("role", "نامشخص"))
    return ""

def _get_user_display_name(chat_id):
    try:
        profile = _api("getChat", {"chat_id": str(chat_id)})
        chat = profile.get("chat") if isinstance(profile, dict) else None
        if not isinstance(chat, dict):
            chat = profile if isinstance(profile, dict) else {}
        first = str(chat.get("first_name") or "").strip()
        last = str(chat.get("last_name") or "").strip()
        full = " ".join(x for x in (first, last) if x)
        if full:
            return full[:40]
        username = str(chat.get("username") or "").strip().lstrip("@")
        if username:
            return ("@" + username)[:40]
    except Exception:
        pass
    return str(_env("SENDER_NAME", "")).strip()[:40]

def _bot_invite_link(code):
    """Build a Rubika bot start link from the bot's own getMe identity."""
    try:
        info = _api("getMe", {})
        if isinstance(info.get("bot"), dict):
            info = info["bot"]
        share = str(info.get("share_url") or "").strip()
        username = str(info.get("username") or "").strip().lstrip("@")
        base = share or (("https://rubika.ir/" + username) if username else "")
        if not base:
            return ""
        separator = "&" if "?" in base else "?"
        return base + separator + "start=" + code
    except Exception:
        return ""

def _create(group_id):
    group_id = str(group_id)
    if group_id.startswith("u0") or group_id.startswith("c0"):
        return "🎮 ساخت اتاق فقط داخل گروه روبیکا امکان‌پذیر است؛ منوی ساخت اتاق را در پیوی استفاده نکن."
    state = _load()
    for room in state["rooms"].values():
        if room.get("group") == str(group_id) and room.get("status") in ("open", "playing"):
            return "این گروه از قبل یک اتاق فعال دارد."
    code = "GG-" + str(random.randint(1000, 9999))
    while code in state["rooms"]:
        code = "GG-" + str(random.randint(1000, 9999))
    creator_id = str(_env("SENDER_ID", ""))
    creator_name = str(_env("SENDER_NAME", "")).strip()[:40]
    state["rooms"][code] = {
        "code": code, "group": str(group_id), "owner": creator_id,
        "creator_id": creator_id, "creator_name": creator_name,
        "players": [], "status": "open", "join_until": time.time() + JOIN_SECONDS,
        "settings": {"mode": "normal", "join_seconds": JOIN_SECONDS,
                     "phase_seconds": PHASE_SECONDS, "day_seconds": PHASE_SECONDS,
                     "discussion_seconds": PHASE_SECONDS, "vote_seconds": PHASE_SECONDS,
                     "night_seconds": PHASE_SECONDS, "max_players": MAX_PLAYERS,
                     "reveal_roles": True},
        "created": time.time(), "join_notice_60": False, "join_notice_30": False
    }
    _save(state)
    for subscriber in state.get("nextgame", {}).get(str(group_id), []):
        try:
            _send(subscriber, "🔔 ثبت‌نام دور جدید گورگگ آغاز شد. کد ورود: " + code)
        except Exception:
            pass
    invite = _bot_invite_link(code)
    message = ("🐺 اتاق گورگگ ساخته شد!\n"
        "👥 بازیکنان: 0/" + str(state["rooms"][code]["settings"]["max_players"]) + "\n"
        "⏳ مهلت ورود: " + str(state["rooms"][code]["settings"]["join_seconds"]) + " ثانیه\n"
        "سازنده اتاق می‌تواند با دکمه «▶️ آغاز بازی» بازی را زودتر شروع کند.")
    if invite:
        message += "\n\n🔗 لینک ورود به ربات:\n" + invite + "\nاگر کد اتاق خودکار وارد نشد، در پیوی ربات این کد را بفرست: " + code
    else:
        message += "\n\nکد ورود: " + code + "\nفعلاً لینک اختصاصی ساخته نشد؛ کد را در پیوی ربات بفرست."
    return message

def _join(code, private_id):
    state = _load()
    room = state["rooms"].get(code)
    if not room or room.get("status") != "open":
        return "کد اتاق معتبر نیست یا ثبت‌نام تمام شده است."
    if time.time() > room.get("join_until", 0):
        return "مهلت ثبت‌نام تمام شده است."
    players = room["players"]
    existing_room = next((r for r in state["rooms"].values()
                          if r.get("status") in ("open", "playing") and
                          any(str(p.get("chat")) == str(private_id) for p in r.get("players", []))), None)
    if existing_room:
        if existing_room.get("code") == code:
            return "قبلاً وارد این اتاق شده‌ای."
        return "تو هم‌اکنون عضو اتاق " + str(existing_room.get("code")) + " هستی؛ ابتدا از آن خارج شو."
    capacity = int(room.get("settings", {}).get("max_players", MAX_PLAYERS))
    if len(players) >= capacity:
        return "ظرفیت اتاق تکمیل است."
    display_name = _get_user_display_name(private_id)
    if not display_name:
        display_name = "بازیکن " + str(len(players) + 1)
    display_name = display_name.replace(chr(13), " ").replace(chr(10), " ")[:40].strip()
    players.append({
        "chat": str(private_id), "name": display_name,
        "sender_id": str(_env("SENDER_ID", private_id)),
        "alive": True, "role": "", "action": "", "vote": "",
        "used": [], "last_guard": "", "double_vote_pending": False
    })
    _save(state)
    _send(room["group"], "✅ " + display_name + " به اتاق پیوست.\n👥 بازیکنان: " + str(len(players)) + "/" +
          str(room.get("settings", {}).get("max_players", MAX_PLAYERS)))
    capacity = int(room.get("settings", {}).get("max_players", MAX_PLAYERS))
    if len(players) >= capacity:
        _start(state, room, room.get("settings", {}).get("mode", "normal"))
        _save(state)
    return "✅ وارد اتاق شدی. تعداد بازیکنان: " + str(len(players)) + "/" + str(capacity)

def _role_deck(count, mode="normal", enabled_roles=None):
    # Wolves are core roles; village special roles can be configured per room.
    wolf_count = max(1, count // 5) if mode == "chaos" else (1 if count <= 7 else (2 if count <= 11 else 3))
    wolves = random.sample(list(WOLF_ROLES), min(wolf_count, len(WOLF_ROLES)))
    while len(wolves) < wolf_count:
        wolves.append("گورگ")
    allowed = set(enabled_roles) if enabled_roles is not None else set(ROLE_ORDER)
    village_pool = [r for r in ROLE_ORDER if r not in WOLF_ROLES and r != "بره ساده" and r in allowed]
    if mode == "chaos":
        roles = wolves + [random.choice(village_pool + ["بره ساده"]) for _ in range(count - wolf_count)]
    else:
        special_count = min(max(2, count // 2), max(0, count - wolf_count - 1))
        roles = wolves + random.sample(village_pool, min(special_count, len(village_pool)))
        roles += ["بره ساده"] * (count - len(roles))
    ally_indexes = [i for i, role in enumerate(roles) if role == "هم‌پیمان بره"]
    if len(ally_indexes) == 1:
        roles[ally_indexes[0]] = "بره ساده"
    elif len(ally_indexes) > 2:
        for i in ally_indexes[2:]:
            roles[i] = "بره ساده"
    random.shuffle(roles)
    return roles


def _game_navigation_rows():
    return [
        ["👥 فهرست بازیکنان", "📊 وضعیت اتاق"],
        ["🎭 فهرست نقش‌ها", "📊 آمار من"],
        ["📖 راهنمای بازی", "🏠 منوی اصلی"]
    ]


def _role_keyboard(room, player):
    alive = _alive(room)
    role = player.get("role", "")
    phase = room.get("phase")
    navigation = _game_navigation_rows()

    if phase == "judge":
        return _keyboard(
            "⚖️ مرحله تصمیم قاضی بره است. فقط قاضی انتخاب‌کننده می‌تواند نتیجه تساوی را مشخص کند.",
            navigation
        )
    if role == "شکارچی بره" and str(room.get("hunter_pending", "")) == str(player.get("chat", "")):
        options = [p for p in alive if p["chat"] != player["chat"]]
        rows = [["شکار:" + _player_label(room, p)] for p in options]
        rows.extend(navigation)
        return _keyboard(
            "🏹 فرصت پایانی شکارچی\n"
            "یک بازیکن را انتخاب کن تا همراهت از بازی خارج شود. این انتخاب قابل بازگشت نیست.",
            rows
        )
    if phase == "hunter":
        return _keyboard("🎯 شکارچی در حال انجام انتخاب پایانی است؛ پس از آن بازی ادامه پیدا می‌کند.", navigation)
    if phase == "day":
        return _keyboard(
            "☀️ روز " + str(room.get("round", 1)) + " — زمان گفت‌وگو\n"
            "درباره اتفاقات شب گذشته صحبت کنید و سرنخ‌ها را بررسی کنید. "
            "رأی‌گیری پس از پایان زمان گفت‌وگو آغاز می‌شود.",
            navigation
        )
    if phase == "vote":
        if player.get("vote"):
            return _keyboard("✅ رأی تو ثبت شده است. تا پایان رأی‌گیری می‌توانی وضعیت و فهرست بازیکنان را ببینی.", navigation)
        options = [p for p in alive if p["chat"] != player["chat"]]
        rows = [["رأی:" + _player_label(room, p)] for p in options]
        rows.append(["⏭ رأی نمی‌دهم"])
        if role == "سخنگوی بره" and "double_vote" not in player.get("used", []):
            rows.append(["🗳 رأی دوبرابر"])
        if role == "صلح‌جوی بره" and "pacifist" not in player.get("used", []):
            rows.append(["🕊 جلوگیری از حذف امروز"])
        rows.extend(navigation)
        return _keyboard(
            "🗳 مرحله رأی‌گیری — روز " + str(room.get("round", 1)) + "\n"
            "با توجه به گفت‌وگوها یک نفر را انتخاب کن. اگر نمی‌خواهی به کسی رأی بدهی، رأی ممتنع را بزن.",
            rows
        )
    if phase == "night":
        if role in WOLF_ROLES:
            options = [p for p in alive if p.get("role") not in WOLF_ROLES]
            prefix = "هدف:"
            prompt = "🐺 هم‌تیمی‌های تو در انتخاب شبانه شرکت می‌کنند. هدف گروه را انتخاب کن؛ نتیجه بر اساس رأی گروه تعیین می‌شود."
        elif role in ("دکتر بره", "نگهبان بره", "نجاتگر بره"):
            if role == "نجاتگر بره" and "rescue" in player.get("used", []):
                return _keyboard("✨ توانایی یک‌باره نجاتگر را قبلاً استفاده کرده‌ای.", navigation)
            options = list(alive)
            prefix = "حفاظت:"
            prompt = {
                "دکتر بره": "🩺 یک بازیکن را برای نجات از حمله شب انتخاب کن.",
                "نگهبان بره": "🛡 یک بازیکن را برای محافظت انتخاب کن؛ نمی‌توانی دو شب پیاپی از یک نفر محافظت کنی.",
                "نجاتگر بره": "✨ یک بازیکن را برای نجات انتخاب کن. این توانایی فقط یک بار در بازی قابل استفاده است."
            }.get(role, "یک بازیکن را انتخاب کن.")
        elif role in ("کارآگاه بره", "پیشگو بره", "جاسوس بره", "پیشگوی تازه‌کار", "ردیاب بره", "پژوهشگر بره", "پیشگوی وارونه", "احمق بره"):
            if role == "پیشگوی تازه‌کار" and "apprentice_check" in player.get("used", []):
                return _keyboard("🔎 توانایی یک‌باره پیشگوی تازه‌کار را قبلاً استفاده کرده‌ای.", navigation)
            if role == "پژوهشگر بره" and "research" in player.get("used", []):
                return _keyboard("🔎 بررسی یک‌باره پژوهشگر قبلاً استفاده شده است.", navigation)
            options = [p for p in alive if p["chat"] != player["chat"]]
            prefix = "بررسی:"
            prompt = {
                "کارآگاه بره": "🕵️ یک بازیکن را بررسی کن تا از تیم او باخبر شوی.",
                "پیشگو بره": "🔮 یک بازیکن را انتخاب کن تا نقش دقیق او را ببینی.",
                "جاسوس بره": "🕶 یک بازیکن را بررسی کن تا بفهمی نشانه‌ای از تیم گورگ دارد یا نه.",
                "پیشگوی تازه‌کار": "🔎 یک بار در بازی می‌توانی تیم یک بازیکن را بررسی کنی.",
                "ردیاب بره": "🐾 یک بازیکن را بررسی کن تا بفهمی نقش او توانایی شبانه دارد یا نه.",
                "پژوهشگر بره": "📚 یک بار در بازی می‌توانی نقش دقیق یک بازیکن را بررسی کنی.",
                "پیشگوی وارونه": "🪞 یک بازیکن را بررسی کن؛ نتیجه، نقشی را نشان می‌دهد که او نیست.",
                "احمق بره": "🃏 یک بازیکن را بررسی کن؛ نتیجه‌ای تصادفی دریافت می‌کنی."
            }.get(role, "یک بازیکن را بررسی کن.")
        elif role == "همزاد بره" and not player.get("model_chat"):
            options = [p for p in alive if p["chat"] != player["chat"]]
            rows = [["بررسی:" + _player_label(room, p)] for p in options]
            rows.append(["⏭ رد کردن این شب"])
            rows.extend(navigation)
            return _keyboard("🪞 یک بازیکن را به‌عنوان الگوی خود انتخاب کن؛ اگر او حذف شود، نقش او را به ارث می‌بری.", rows)
        elif role == "خواب‌بان بره" and "sleep" not in player.get("used", []):
            return _keyboard(
                "🌙 توانایی یک‌باره خواب‌بان آماده است. با انتخاب آن، همه توانایی‌های شبانه این دور بی‌اثر می‌شوند.",
                [["🌙 آرام‌کردن شب"]] + navigation
            )
        else:
            return _keyboard(
                "🌙 شب " + str(room.get("round", 1)) + "\n"
                "در این مرحله توانایی شبانه‌ای برای نقش تو فعال نیست. منتظر اعلام صبح بمان.",
                navigation
            )
        rows = [["بررسی:" + _player_label(room, p)] if prefix == "بررسی:" else
                [prefix + _player_label(room, p)] for p in options]
        rows.append(["⏭ رد کردن این شب"])
        rows.extend(navigation)
        return _keyboard(
            "🌙 شب " + str(room.get("round", 1)) + " — " + role + "\n" + prompt +
            "\nاگر نمی‌خواهی از توانایی‌ات استفاده کنی، می‌توانی این شب را رد کنی.",
            rows
        )
    return _keyboard("🎮 بازی در جریان است. برای دیدن وضعیت یا راهنما از منوی زیر استفاده کن.", navigation)


def _start(state, room, mode=None):
    players = room["players"]
    settings = room.setdefault("settings", {})
    if len(players) < MIN_PLAYERS:
        return False
    mode = mode or settings.get("mode", "normal")
    settings["mode"] = mode
    roles = _role_deck(len(players), mode, settings.get("enabled_roles"))
    room.update({
        "status": "playing", "phase": "night",
        "phase_until": time.time() + int(settings.get("night_seconds", settings.get("phase_seconds", PHASE_SECONDS))),
        "round": 1, "night_target": "", "night_saved": "", "night_guarded": "",
        "night_saved_targets": [], "night_guarded_targets": [],
        "night_silenced": False, "pacifist_active": False
    })
    wolves = []
    for player, role in zip(players, roles):
        player.update({
            "role": role, "alive": True, "action": "", "vote": "",
            "used": [], "last_guard": "", "double_vote_pending": False,
            "model_chat": ""
        })
        if role in WOLF_ROLES:
            wolves.append(player)
    for player in players:
        role = player.get("role", "")
        team = "گورگ‌ها 🐺" if role in WOLF_ROLES else "بره‌ها 🐑"
        private_text = (
            "🎭 نقش تو در گورگگ: " + role + "\n"
            "🤝 تیم تو: " + team + "\n\n"
            + ROLE_INFO.get(role, "")
            + "\n\n🔒 این پیام خصوصی است؛ نقش خودت را فقط در صورت صلاح‌دید فاش کن.\n"
            "در هر مرحله، دکمه‌های مربوط به نقش و وضعیت بازی در پیوی نمایش داده می‌شوند.\n"
            "کد اتاق: " + room["code"]
        )
        if role in WOLF_ROLES:
            teammates = [p.get("name", "بازیکن") for p in wolves if p is not player]
            private_text += (
                "\n\n🐺 هم‌تیمی‌های تو: " +
                (", ".join(teammates) if teammates else "فعلاً فقط خودت در تیم گورگ هستی.")
            )
        try:
            _send(player["chat"], private_text)
        except Exception:
            room["status"] = "cancelled"
            _send(room["group"], "⛔ بازی لغو شد؛ همه بازیکنان باید پیش از شروع، پیوی ربات را باز کرده باشند.")
            return False
    allies = [p for p in players if p.get("role") == "هم‌پیمان بره"]
    if len(allies) == 2:
        for p in allies:
            other = next(x for x in allies if x is not p)
            p["ally_chat"] = str(other.get("chat", ""))
            try:
                _send(p["chat"], "🤝 هم‌پیمان تو: " + other.get("name", "بازیکن"))
            except Exception:
                pass
    seers = [p for p in players if p.get("role") == "پیشگو بره"]
    for beholder in [p for p in players if p.get("role") == "چشم‌بان بره"]:
        try:
            if seers:
                names = "، ".join(p.get("name", "بازیکن") for p in seers)
                _send(beholder["chat"], "👁 پیشگوی بره در این بازی: " + names)
            else:
                _send(beholder["chat"], "👁 در ترکیب این بازی پیشگوی بره وجود ندارد.")
        except Exception:
            pass
    _send(
        room["group"],
        "🎮 بازی گورگگ آغاز شد!\n"
        "🌙 شب اول شروع شده است. نقش‌هایی که توانایی شبانه دارند، انتخاب خود را در پیوی ربات ثبت کنند.\n"
        "⏳ زمان هر مرحله محدود است؛ وضعیت بازی از منوی ربات در دسترس است."
    )
    _push_phase_keyboards(room)
    return True

def _eliminate(room, player):
    player["alive"] = False
    for twin in room.get("players", []):
        if (twin.get("alive") and twin.get("role") == "همزاد بره"
                and str(twin.get("model_chat", "")) == str(player.get("chat", ""))):
            inherited = player.get("role", "بره ساده")
            if inherited == "همزاد بره":
                inherited = "بره ساده"
            twin["role"] = inherited
            twin["model_chat"] = ""
            try:
                team = "گورگ‌ها 🐺" if inherited in WOLF_ROLES else "بره‌ها 🐑"
                _send(twin["chat"], "🪞 الگوی تو از بازی خارج شد؛ نقش تازه‌ات: " + inherited + "\nتیم تو: " + team)
            except Exception:
                pass
    if player.get("role") == "هم‌پیمان بره":
        partner = next((p for p in room.get("players", []) if str(p.get("chat")) == str(player.get("ally_chat", ""))), None)
        if partner and partner.get("alive"):
            try:
                _send(partner["chat"], "🤝 هم‌پیمانت از بازی خارج شد.")
            except Exception:
                pass
    if player.get("role") == "شکارچی بره":
        room["hunter_pending"] = str(player["chat"])
    if not any(p.get("alive") and p.get("role") in WOLF_ROLES for p in room.get("players", [])):
        for traitor in room.get("players", []):
            if traitor.get("alive") and traitor.get("role") == "خائن بره":
                traitor["role"] = "گورگ"
                try:
                    _send(traitor["chat"], "🐺 همه گورگ‌ها از بازی خارج شدند؛ اکنون عضو تیم گورگ‌ها هستی.")
                except Exception:
                    pass

def _begin_night(room, now=None, increment=True):
    now = time.time() if now is None else now
    if increment:
        room["round"] = int(room.get("round", 1)) + 1
    room["phase"] = "night"
    settings = room.get("settings", {})
    room["phase_until"] = now + int(settings.get("night_seconds", settings.get("phase_seconds", PHASE_SECONDS)))
    room["night_target"] = ""
    room["night_saved"] = ""
    room["night_guarded"] = ""
    room["night_saved_targets"] = []
    room["night_guarded_targets"] = []
    for p in room.get("players", []):
        p["action"] = ""
        p["vote"] = ""
    _send(room["group"], "🌙 شب " + str(room.get("round", 1)) + " آغاز شد.\nنقش‌هایی که توانایی شبانه دارند، انتخاب خود را در پیوی ربات ثبت کنند.")
    _push_phase_keyboards(room)

def _begin_day(room, now=None):
    now = time.time() if now is None else now
    room["phase"] = "day"
    settings = room.get("settings", {})
    room["phase_until"] = now + int(settings.get("discussion_seconds", settings.get("day_seconds", settings.get("phase_seconds", PHASE_SECONDS))))
    for p in room.get("players", []):
        p["vote"] = ""
        p["action"] = ""
    present_roles = {p.get("role") for p in room.get("players", [])}
    missing_roles = [r for r in ROLE_ORDER if r not in present_roles]
    for augur in [p for p in _alive(room) if p.get("role") == "غیب‌گوی بره"]:
        if missing_roles:
            try:
                _send(augur["chat"], "🔭 نشانه‌های صبحگاهی: نقش «" + random.choice(missing_roles) + "» در ترکیب فعلی این بازی حضور ندارد.")
            except Exception:
                pass
    _send(room["group"], "☀️ روز " + str(room.get("round", 1)) + " آغاز شد!\nاکنون زمان گفت‌وگو و بررسی اتفاقات شب گذشته است.\n🗳 رأی‌گیری پس از پایان زمان گفت‌وگو فعال می‌شود.")
    _push_phase_keyboards(room)

def _open_hunter_choice(room, next_phase):
    hunter = next((p for p in room.get("players", [])
                   if str(p.get("chat")) == str(room.get("hunter_pending", ""))), None)
    if not hunter:
        room.pop("hunter_pending", None)
        return False
    room["hunter_return_phase"] = next_phase
    room["phase"] = "hunter"
    room["phase_until"] = time.time() + 30
    _send(room["group"], "🎯 توانایی پایانی شکارچی فعال شده است.\nپس از انتخاب او، مرحله بعدی بازی آغاز خواهد شد.")
    _push_player_keyboard(room, hunter)
    return True

def _winner(room):
    alive = _alive(room)
    wolves = [p for p in alive if p.get("role") in WOLF_ROLES]
    sheep = [p for p in alive if p.get("role") not in WOLF_ROLES]
    if not wolves:
        return "بره‌ها 🐑"
    if len(wolves) >= len(sheep):
        return "گورگ‌ها 🐺"
    return ""


def _finish(room, winner, state=None):
    if room.get("status") == "finished":
        return
    room["status"] = "finished"
    state = state if isinstance(state, dict) else _load()
    if not room.get("stats_recorded"):
        stats = state.setdefault("player_stats", {})
        wolves_won = "گورگ" in winner
        for participant in room.get("players", []):
            key = str(participant.get("sender_id") or participant.get("chat") or "")
            if not key:
                continue
            record = stats.setdefault(key, {"games": 0, "wins": 0, "losses": 0})
            record["games"] = int(record.get("games", 0)) + 1
            is_wolf = participant.get("role") in WOLF_ROLES
            if (is_wolf and wolves_won) or (not is_wolf and not wolves_won):
                record["wins"] = int(record.get("wins", 0)) + 1
                participant["game_result"] = "پیروزی"
            else:
                record["losses"] = int(record.get("losses", 0)) + 1
                participant["game_result"] = "شکست"
        room["stats_recorded"] = True
        state.setdefault("rooms", {})[room.get("code", "")] = room
        _save(state)
    summary = [
        "🏁 بازی گورگگ به پایان رسید!",
        "🏆 تیم برنده: " + winner,
        "📋 ترکیب نهایی نقش‌ها:"
    ]
    for p in room["players"]:
        status = "زنده ماند" if p.get("alive") else "از بازی خارج شد"
        summary.append(
            _player_label(room, p) + " — " + p.get("role", "نامشخص") + "؛ " + status
        )
        personal = (
            "🏁 بازی به پایان رسید.\n"
            "🏆 تیم برنده: " + winner + "\n"
            "🎭 نقش تو: " + p.get("role", "نامشخص") + "\n"
            "📌 وضعیت نهایی: " + status + "\n"
            "نتیجه تو: " + p.get("game_result", "ثبت‌نشده")
        )
        try:
            _send(p["chat"], personal)
        except Exception:
            pass
    _send(room["group"], "\n".join(summary))

def _night_action_required(player):
    role = player.get("role")
    used = player.get("used", [])
    if role in WOLF_ROLES or role in {"دکتر بره", "نگهبان بره",
            "کارآگاه بره", "پیشگو بره", "جاسوس بره", "ردیاب بره"}:
        return True
    if role == "نجاتگر بره":
        return "rescue" not in used
    if role == "پیشگوی تازه‌کار":
        return "apprentice_check" not in used
    if role == "پژوهشگر بره":
        return "research" not in used
    if role in ("پیشگوی وارونه", "احمق بره"):
        return True
    if role == "همزاد بره":
        return not bool(player.get("model_chat"))
    if role == "خواب‌بان بره":
        return "sleep" not in used
    return False

def _night_actions_complete(room):
    required = [p for p in _alive(room) if _night_action_required(p)]
    return bool(required) and all(bool(p.get("action")) for p in required)

def _night_resolve(room, state=None):
    alive = _alive(room)
    # Count every valid pack vote. Passing is an abstention, not a target.
    wolves = [p for p in alive if p.get("role") in WOLF_ROLES]
    wolf_votes = [str(p.get("action")) for p in wolves
                  if p.get("action") and p.get("action") != "__PASS__"]
    target_id = ""
    if wolf_votes:
        counts = {}
        for vote in wolf_votes:
            counts[vote] = counts.get(vote, 0) + 1
        highest = max(counts.values())
        tied_targets = [target for target, votes in counts.items() if votes == highest]
        # The pack leader only breaks a tie when their vote is among tied targets.
        alpha = next((p for p in wolves if p.get("role") == "گورگ‌سالار"
                      and p.get("action") in tied_targets), None)
        target_id = str(alpha.get("action")) if alpha else random.choice(tied_targets)
    saved = room.get("night_saved", "")
    guarded = room.get("night_guarded", "")
    saved_targets = room.get("night_saved_targets", [])
    guarded_targets = room.get("night_guarded_targets", [])
    protected = {str(x) for x in list(saved_targets) + list(guarded_targets) + [saved, guarded]
                 if x and x != "__PASS__"}
    target = next((p for p in alive if str(p["chat"]) == str(target_id)), None)
    night_silenced = bool(room.pop("night_silenced", False))
    message = "🌅 صبح شد."
    if night_silenced:
        message += "\n🌙 خواب‌بان شب را آرام کرد؛ هیچ توانایی شبانه‌ای اثر نکرد."
    elif target and target.get("role") == "نفرین‌شده بره":
        target["role"] = "گورگ"
        try:
            _send(target["chat"], "🐺 گورگ‌ها تو را هدف گرفتند؛ نفرین فعال شد و اکنون عضو تیم گورگ‌ها هستی.")
        except Exception:
            pass
        message += "\n🌙 نفرین‌شده به تیم گورگ‌ها پیوست."
    elif target and target_id not in protected:
        if target.get("role") == "دانای پیر" and "elder_save" not in target.get("used", []):
            target.setdefault("used", []).append("elder_save")
            message += "\n📜 دانای پیر با توانایی ویژه از حمله جان سالم به در برد."
        elif target.get("role") == "بره نگهبان" and "shield" not in target.get("used", []):
            target["used"].append("shield")
            message += "\n🛡 یک بازیکن با توانایی ویژه از حمله جان سالم به در برد."
        elif target.get("role") == "نجاتگر بره" and "rescue" not in target.get("used", []):
            target["used"].append("rescue")
            message += "\n✨ نجاتگر با توانایی خود از حذف نجات پیدا کرد."
        else:
            _eliminate(room, target)
            message += "\n💤 " + target.get("name", "یک بازیکن") + _elimination_role_text(room, target) + "؛ شبانه از بازی خارج شد."
    else:
        message += "\n🐑 کسی در حمله شب حذف نشد."
    _send(room["group"], message)
    if room.get("hunter_pending") and _open_hunter_choice(room, "day"):
        return
    winner = _winner(room)
    if winner:
        _finish(room, winner, state)
        return
    _begin_day(room)

def _day_resolve(room, state=None):
    alive = _alive(room)
    counts = {}
    alive_ids = {str(p["chat"]) for p in alive}
    for p in alive:
        target_id = str(p.get("vote", ""))
        if target_id and target_id in alive_ids:
            weight = 2 if (p.get("role") == "شهردار بره" or
                            (p.get("role") == "سخنگوی بره" and p.get("double_vote_pending"))) else 1
            counts[target_id] = counts.get(target_id, 0) + weight
    # Consume the speaker's one-ballot boost only after every vote was counted.
    for voter in alive:
        if voter.get("role") == "سخنگوی بره":
            voter["double_vote_pending"] = False
    message = "🗳 رأی‌گیری تمام شد."
    pacifist_stopped = bool(room.pop("pacifist_active", False))
    if pacifist_stopped:
        message += "\n🕊 صلح‌جو از حذف‌شدن بازیکن در این رأی‌گیری جلوگیری کرد."
    elif counts:
        tally_lines = ["📊 شمارش نهایی رأی‌ها:"]
        for target_id, total in sorted(counts.items(), key=lambda item: (-item[1], item[0])):
            target_player = next((p for p in alive if str(p["chat"]) == str(target_id)), None)
            if target_player:
                tally_lines.append("• " + _player_label(room, target_player) + ": " + str(total) + " رأی")
        abstentions = sum(1 for voter in alive if voter.get("vote") == "__PASS__")
        if abstentions:
            tally_lines.append("• رأی ممتنع: " + str(abstentions))
        message += "\n" + "\n".join(tally_lines)
        highest = max(counts.values())
        chosen = [k for k, v in counts.items() if v == highest]
        if len(chosen) == 1:
            out = next((p for p in alive if str(p["chat"]) == str(chosen[0])), None)
            if out and out.get("role") == "کدخدا بره" and "mayor_save" not in out.get("used", []):
                out["used"].append("mayor_save")
                message += "\n🏡 کدخدا با توانایی ویژه از رأی نجات پیدا کرد."
            elif out and out.get("role") == "شاهزاده بره" and "prince_save" not in out.get("used", []):
                out["used"].append("prince_save")
                message += "\n👑 شاهزاده بره با توانایی ویژه از رأی نجات پیدا کرد."
            elif out:
                _eliminate(room, out)
                message += "\n⚖️ " + out.get("name", "یک بازیکن") + _elimination_role_text(room, out) + "؛ با رأی از بازی خارج شد."
        else:
            judge = next((p for p in alive if p.get("role") == "قاضی بره" and "judge" not in p.get("used", [])), None)
            if judge:
                judge["used"].append("judge")
                room["judge_pending"] = str(judge["chat"])
                room["judge_choices"] = chosen
                room["phase"] = "judge"
                room["phase_until"] = time.time() + 30
                _send(room["group"], "⚖️ رأی‌ها مساوی شده‌اند.\nقاضی بره اکنون نتیجه را بین گزینه‌های مساوی مشخص می‌کند.")
                _push_player_keyboard(room, judge)
                return
            message += "\nرأی مساوی شد؛ کسی حذف نشد."
    else:
        message += "\nرأی معتبری ثبت نشد."
    _send(room["group"], message)
    if room.get("hunter_pending") and _open_hunter_choice(room, "night"):
        return
    winner = _winner(room)
    if winner:
        _finish(room, winner, state)
        return
    _begin_night(room)

def _apply_action(state, room, player, target):
    role = player.get("role")
    target_id = str(target["chat"])
    is_pending_hunter = (
        role == "شکارچی بره" and
        str(room.get("hunter_pending", "")) == str(player.get("chat", ""))
    )
    if not player.get("alive") and not is_pending_hunter:
        return "TEXT:بازیکن حذف‌شده دیگر نمی‌تواند اقدامی انجام دهد."
    if room.get("status") != "playing":
        return "TEXT:این بازی در حال اجرا نیست."
    if role == "شکارچی بره" and str(room.get("hunter_pending", "")) == str(player["chat"]):
        if not target.get("alive") or target_id == str(player["chat"]):
            return "TEXT:این انتخاب معتبر نیست."
        _eliminate(room, target)
        room.pop("hunter_pending", None)
        next_phase = room.pop("hunter_return_phase", "night")
        _send(room["group"], "🎯 شکارچی " + target.get("name", "بازیکن") + _elimination_role_text(room, target) + " را از بازی خارج کرد.")
        winner = _winner(room)
        if winner:
            _finish(room, winner, state)
        elif next_phase == "day":
            _begin_day(room)
        else:
            _begin_night(room)
        _save(state)
        return "TEXT:🎯 انتخاب شکارچی ثبت شد."
    if room.get("phase") == "vote":
        if player.get("vote"):
            return "TEXT:رأی تو قبلاً ثبت شده؛ امکان رأی‌دادن دوباره وجود ندارد."
        if target_id == str(player["chat"]):
            return "TEXT:نمی‌توانی به خودت رأی بدهی."
        if not target.get("alive"):
            return "TEXT:این بازیکن دیگر در بازی نیست."
        player["vote"] = target_id
        doubled = bool(player.get("role") == "سخنگوی بره" and player.get("double_vote_pending"))
        _save(state)
        if all(bool(voter.get("vote")) for voter in _alive(room)):
            _day_resolve(room, state)
            _save(state)
            return "TEXT:✅ رأی تو ثبت شد؛ همه رأی داده‌اند و نتیجه اعلام شد."
        return "TEXT:✅ رأی تو ثبت شد." + (" (با امتیاز دوبرابر)" if doubled else "")
    if room.get("phase") == "judge":
        if str(player["chat"]) != str(room.get("judge_pending", "")):
            return "TEXT:این مرحله برای تو نیست."
        if target_id not in room.get("judge_choices", []):
            return "TEXT:این گزینه در رأی مساوی نبود."
        _eliminate(room, target)
        room.pop("judge_pending", None)
        room.pop("judge_choices", None)
        _send(room["group"], "⚖️ قاضی رأی مساوی را شکست؛ " + target.get("name", "بازیکن") + _elimination_role_text(room, target) + " از بازی خارج شد.")
        if room.get("hunter_pending") and _open_hunter_choice(room, "night"):
            _save(state)
            return "TEXT:✅ تصمیم قاضی ثبت شد؛ انتخاب پایانی شکارچی در انتظار است."
        winner = _winner(room)
        if winner:
            _finish(room, winner, state)
        else:
            _begin_night(room)
        _save(state)
        return "TEXT:✅ تصمیم قاضی ثبت شد."
    if room.get("phase") != "night":
        return "TEXT:در حال حاضر امکان انتخاب وجود ندارد."
    if player.get("action"):
        return "TEXT:انتخاب شبانه تو قبلاً ثبت شده است."
    if not target.get("alive"):
        return "TEXT:این بازیکن دیگر در بازی نیست."
    if role in WOLF_ROLES:
        if target.get("role") in WOLF_ROLES:
            return "TEXT:نمی‌توانی هم‌تیمی خودت را انتخاب کنی."
        player["action"] = target_id
        room["night_target"] = target_id
        result = "انتخاب هدف گورگ ثبت شد."
    elif role == "دکتر بره":
        room["night_saved"] = target_id
        room.setdefault("night_saved_targets", []).append(target_id)
        player["action"] = target_id
        result = "🩺 انتخاب نجات ثبت شد."
    elif role == "نگهبان بره":
        if player.get("last_guard") == target_id:
            return "TEXT:نمی‌توانی دو شب پیاپی از یک نفر محافظت کنی."
        room["night_guarded"] = target_id
        room.setdefault("night_guarded_targets", []).append(target_id)
        player["last_guard"] = target_id
        player["action"] = target_id
        result = "🛡 محافظت ثبت شد."
    elif role == "نجاتگر بره":
        if "rescue" in player.get("used", []):
            return "TEXT:توانایی نجاتت قبلاً استفاده شده است."
        room["night_saved"] = target_id
        room.setdefault("night_saved_targets", []).append(target_id)
        player["used"].append("rescue")
        player["action"] = target_id
        result = "✨ توانایی نجات ثبت شد."
    elif role in ("کارآگاه بره", "پیشگو بره", "جاسوس بره", "پیشگوی تازه‌کار", "ردیاب بره", "پژوهشگر بره", "پیشگوی وارونه", "احمق بره"):
        if role == "پیشگوی تازه‌کار" and "apprentice_check" in player.get("used", []):
            return "TEXT:توانایی بررسی یک‌باره‌ات قبلاً استفاده شده است."
        if role == "پژوهشگر بره" and "research" in player.get("used", []):
            return "TEXT:بررسی یک‌باره پژوهشگر قبلاً استفاده شده است."
        is_wolf = target.get("role") in WOLF_ROLES or target.get("role") in WOLF_APPEAR_ROLES
        if role == "ردیاب بره":
            active_roles = WOLF_ROLES | {"دکتر بره", "نگهبان بره", "نجاتگر بره", "کارآگاه بره", "پیشگو بره", "جاسوس بره", "پیشگوی تازه‌کار", "پژوهشگر بره", "ردیاب بره", "پیشگوی وارونه", "خواب‌بان بره"}
            info = "بله؛ نقش او توانایی شبانه دارد." if target.get("role") in active_roles else "خیر؛ نقش او توانایی شبانه ندارد."
        elif role == "پژوهشگر بره":
            info = "نقش دقیق او: " + target.get("role", "نامشخص")
            player.setdefault("used", []).append("research")
        elif role == "پیشگوی وارونه":
            alternatives = [candidate for candidate in ROLE_ORDER if candidate != target.get("role")]
            info = "نقشی که او نیست: " + random.choice(alternatives)
        elif role == "احمق بره":
            info = "نتیجه تصادفی: " + random.choice(ROLE_ORDER)
        elif role == "کارآگاه بره":
            info = "عضو تیم گورگ است." if is_wolf else "عضو تیم بره‌هاست."
        elif role == "پیشگو بره":
            info = "نقش او: " + target.get("role", "نامشخص")
        else:
            info = "نشانه گورگ پیدا شد." if is_wolf else "نشانه‌ای از تیم گورگ پیدا نشد."
        _send(player["chat"], "🔎 نتیجه بررسی " + target.get("name", "بازیکن") + ": " + info)
        if role == "پیشگوی تازه‌کار":
            player.setdefault("used", []).append("apprentice_check")
        player["action"] = target_id
        result = "نتیجه بررسی در پیوی برایت ارسال شد."
    elif role == "همزاد بره":
        if player.get("model_chat"):
            return "TEXT:الگوی تو قبلاً انتخاب شده است."
        if target_id == str(player.get("chat", "")):
            return "TEXT:نمی‌توانی خودت را الگو انتخاب کنی."
        player["model_chat"] = target_id
        player["action"] = target_id
        _send(player["chat"], "🪞 الگوی تو ثبت شد: " + target.get("name", "بازیکن"))
        result = "الگوی تو برای این بازی ثبت شد."
    elif role == "شکارچی بره":
        if str(room.get("hunter_pending", "")) != str(player["chat"]):
            return "TEXT:توانایی شکار فقط پس از حذف‌شدن فعال می‌شود."
        target["alive"] = False
        room.pop("hunter_pending", None)
        _send(room["group"], "🏹 شکارچی آخرین انتخابش را انجام داد؛ یک بازیکن دیگر حذف شد.")
        winner = _winner(room)
        if winner:
            _finish(room, winner, state)
        result = "🎯 انتخاب شکارچی ثبت شد."
    else:
        return "TEXT:نقش تو در این مرحله انتخابی ندارد."
    _save(state)
    if room.get("phase") == "night" and _night_actions_complete(room):
        _night_resolve(room, state)
        _save(state)
        return "TEXT:✅ " + result + " همه نقش‌های شب تصمیم گرفته‌اند؛ صبح شد."
    return "TEXT:✅ " + result

def _leave_room(state, room, chat_id):
    if room.get("status") != "open":
        return "در میانه بازی امکان خروج از اتاق وجود ندارد."
    before = len(room.get("players", []))
    room["players"] = [p for p in room["players"] if str(p.get("chat")) != str(chat_id)]
    if len(room["players"]) == before:
        return "تو عضو این اتاق نیستی."
    _save(state)
    _send(room["group"], "🚪 یک بازیکن از اتاق خارج شد؛ تعداد فعلی: " + str(len(room["players"])))
    return "از اتاق خارج شدی."

def _cancel_room(state, room, sender_id, group_id):
    if str(room.get("group")) != str(group_id):
        return "لغو اتاق فقط از گروه سازنده انجام می‌شود."
    if not sender_id or str(room.get("creator_id", "")) != str(sender_id):
        return "فقط سازنده اتاق اجازه لغو آن را دارد."
    if room.get("status") not in ("open", "playing"):
        return "این اتاق فعال نیست."
    room["status"] = "cancelled"
    _save(state)
    _send(room["group"], "⛔ اتاق توسط سازنده لغو شد.")
    for player in room.get("players", []):
        try:
            _send(player["chat"], "⛔ اتاق " + room.get("code", "") + " توسط سازنده لغو شد.")
        except Exception:
            pass
    return "اتاق لغو شد."

def _tick():
    state = _load()
    changed = False
    now = time.time()
    for room in state["rooms"].values():
        if room.get("status") == "open":
            remaining = max(0, int(room.get("join_until", 0) - now))
            if 0 < remaining <= 60 and not room.get("join_notice_60"):
                _send(room["group"], "⏳ یک دقیقه تا پایان ثبت‌نام باقی مانده است.")
                room["join_notice_60"] = True
                changed = True
            if 0 < remaining <= 30 and not room.get("join_notice_30"):
                _send(room["group"], "⏳ فقط ۳۰ ثانیه تا پایان ثبت‌نام باقی مانده است.")
                room["join_notice_30"] = True
                changed = True
        if room.get("status") == "open" and now >= room.get("join_until", 0):
            if len(room["players"]) >= MIN_PLAYERS:
                _start(state, room)
            else:
                room["status"] = "cancelled"
                _send(room["group"], "⏰ اتاق لغو شد؛ تعداد بازیکنان به ۵ نفر نرسید.")
            changed = True
        elif room.get("status") == "playing" and now >= room.get("phase_until", now + 1):
            if room.get("phase") == "night":
                _night_resolve(room, state)
            elif room.get("phase") == "day":
                room["phase"] = "vote"
                settings = room.get("settings", {})
                room["phase_until"] = now + int(settings.get("vote_seconds", settings.get("phase_seconds", PHASE_SECONDS)))
                for voter in _alive(room):
                    voter["vote"] = ""
                _send(room["group"], "🗳 زمان گفت‌وگو به پایان رسید.\nرأی‌گیری روز " + str(room.get("round", 1)) + " آغاز شد؛ انتخاب خود را در پیوی ربات ثبت کنید.")
                _push_phase_keyboards(room)
            elif room.get("phase") == "vote":
                _day_resolve(room, state)
            elif room.get("phase") == "judge":
                room.pop("judge_pending", None)
                room.pop("judge_choices", None)
                _send(room["group"], "⌛ زمان قاضی تمام شد؛ رأی مساوی بدون حذف پایان یافت.")
                _begin_night(room, now=now)
            elif room.get("phase") == "hunter":
                room.pop("hunter_pending", None)
                next_phase = room.pop("hunter_return_phase", "night")
                _send(room["group"], "⌛ زمان انتخاب شکارچی تمام شد؛ بازی ادامه پیدا می‌کند.")
                winner = _winner(room)
                if winner:
                    _finish(room, winner, state)
                elif next_phase == "day":
                    _begin_day(room, now=now)
                else:
                    _begin_night(room, now=now)
            changed = True
        if room.get("status") == "playing":
            for player in room.get("players", []):
                if player.get("keyboard_pending"):
                    try:
                        _push_player_keyboard(room, player)
                        changed = True
                    except Exception:
                        pass
            remaining = max(0, int(room.get("phase_until", 0) - now))
            warning_key = str(room.get("phase")) + ":" + str(room.get("round", 1))
            if 0 < remaining <= 30 and room.get("phase_notice_key") != warning_key:
                _send(room["group"], "⏳ کمتر از ۳۰ ثانیه تا پایان مرحله «" + _phase_label(room.get("phase")) + "» باقی مانده است.")
                room["phase_notice_key"] = warning_key
                changed = True
    if changed:
        _save(state)

def _config_keyboard(room):
    settings = room.setdefault("settings", {})
    mode = "آشوب 🌪" if settings.get("mode") == "chaos" else "عادی 🎲"
    return _keyboard(
        "⚙️ تنظیمات اتاق " + room.get("code", "") +
        "\nحالت: " + mode +
        "\nمهلت ثبت‌نام: " + str(settings.get("join_seconds", JOIN_SECONDS)) + " ثانیه" +
        "\nمدت گفت‌وگو: " + str(settings.get("discussion_seconds", settings.get("day_seconds", settings.get("phase_seconds", PHASE_SECONDS)))) + " ثانیه" +
        "\nمدت رأی‌گیری: " + str(settings.get("vote_seconds", settings.get("phase_seconds", PHASE_SECONDS))) + " ثانیه" +
        "\nمدت شب: " + str(settings.get("night_seconds", settings.get("phase_seconds", PHASE_SECONDS))) + " ثانیه" +
        "\nظرفیت: " + str(settings.get("max_players", MAX_PLAYERS)) +
        "\nنمایش نقش بازیکن حذف‌شده: " + ("روشن" if settings.get("reveal_roles", True) else "خاموش"),
        [["🎲 حالت عادی", "🌪 حالت آشوب"],
         ["⏳ ثبت‌نام ۹۰ ثانیه", "⏳ ثبت‌نام ۱۲۰ ثانیه"],
         ["💬 گفت‌وگو ۶۰ ثانیه", "💬 گفت‌وگو ۹۰ ثانیه"],
         ["🗳 رأی‌گیری ۶۰ ثانیه", "🗳 رأی‌گیری ۹۰ ثانیه"],
         ["🌙 شب ۶۰ ثانیه", "🌙 شب ۹۰ ثانیه"],
         ["👥 ظرفیت ۱۰", "👥 ظرفیت ۱۵"],
         ["🔎 نمایش نقش حذف‌شده: " + ("روشن" if settings.get("reveal_roles", True) else "خاموش")],
         ["🎭 تنظیم نقش‌ها"],
         ["❌ بستن تنظیمات"]])



def _role_settings_keyboard(room):
    enabled = set(room.setdefault("settings", {}).get("enabled_roles", ROLE_ORDER))
    rows = []
    for role in ROLE_ORDER:
        if role in WOLF_ROLES or role == "بره ساده":
            continue
        rows.append(["نقش:" + role + (" ✅" if role in enabled else " 🚫")])
    rows.append(["↩️ بازگشت به تنظیمات"])
    return _keyboard(
        "🎭 ترکیب نقش‌های اتاق\n"
        "برای فعال یا غیرفعال‌کردن هر نقش، دکمه آن را انتخاب کن.\n"
        "نقش‌های پایه گورگ و بره ساده همیشه در بازی حضور دارند.",
        rows
    )


def _lobby_keyboard(room, message="🐺 اتاق بازی ساخته شد"):
    is_creator = str(_env("SENDER_ID", "")) == str(room.get("creator_id", ""))
    settings = room.get("settings", {})
    rows = [
        ["👥 فهرست بازیکنان", "📊 وضعیت اتاق"],
        ["📖 راهنمای بازی", "🎭 فهرست نقش‌ها"],
    ]
    if is_creator:
        rows.extend([
            ["▶️ آغاز بازی", "⚙️ تنظیمات اتاق"],
            ["⏳ تمدید مهلت", "⛔ بستن اتاق"],
        ])
    rows.append(["🏠 منوی اصلی"])
    return _keyboard(
        message + "\n"
        "کد اتاق: " + str(room.get("code", "")) + "\n"
        "بازیکنان ثبت‌نام‌شده: " + str(len(room.get("players", []))) + "/" +
        str(settings.get("max_players", MAX_PLAYERS)) + "\n"
        "برای پیوستن، لینک دعوت یا کد اتاق را در گفت‌وگوی خصوصی ربات ارسال کن.",
        rows
    )


def _private_player_keyboard(room, message="✅ ثبت‌نامت انجام شد"):
    settings = room.get("settings", {})
    return _keyboard(
        message + "\n"
        "کد اتاق: " + str(room.get("code", "")) + "\n"
        "تعداد بازیکنان: " + str(len(room.get("players", []))) + "/" +
        str(settings.get("max_players", MAX_PLAYERS)),
        [
            ["👥 فهرست بازیکنان", "📊 وضعیت اتاق"],
            ["🎭 فهرست نقش‌ها", "📊 آمار من"],
            ["🚪 ترک اتاق", "📖 راهنمای بازی"],
            ["🏠 منوی اصلی"]
        ]
    )


def _main_keyboard(message="🐺 منوی اصلی گورگگ"):
    return _keyboard(message, [
        ["🎮 ساخت اتاق", "📖 راهنمای بازی"],
        ["🎭 فهرست نقش‌ها", "📊 آمار من"],
        ["🏆 دستاوردها", "📜 قوانین بازی"],
        ["📊 وضعیت اتاق", "🏓 بررسی اتصال"],
    ])

def _route(message):
    chat_id = _env("CHAT_ID")
    if message == "__VYRO_SCHEDULE_TICK__":
        _tick()
        return "SILENT:"
    if message in ("/start", "شروع", "منوی اصلی", "🏠 منوی اصلی"):
        return _main_keyboard("🐺 به گورگگ خوش آمدی!\nدر این بازی، هر بازیکن یک نقش پنهانی دارد و باید با گفت‌وگو، بررسی و رأی‌گیری تیم برنده را مشخص کند.\nبرای شروع، یکی از گزینه‌های منو را انتخاب کن.")
    if message in ("/help", "/راهنما", "📖 راهنما", "📖 راهنمای بازی"):
        return _keyboard("📖 راهنمای بازی\n۱) ساخت اتاق: ربات را به گروه اضافه کن و گزینه «🎮 ساخت اتاق» را بزن.\n۲) ورود: بازیکنان لینک دعوت یا کد اتاق را در پیوی ربات ارسال می‌کنند.\n۳) دریافت نقش: پس از آغاز بازی، نقش هر نفر به‌صورت خصوصی برایش فرستاده می‌شود.\n۴) مرحله شب: از دکمه «🎯 انتخاب» برای انجام توانایی نقش استفاده کن؛ اگر نمی‌خواهی اقدامی انجام دهی، گزینه ردکردن شب را بزن.\n۵) مرحله روز: درباره اتفاقات گفت‌وگو کنید؛ سپس در رأی‌گیری، یک نفر را انتخاب کنید یا رأی ممتنع بدهید.\n۶) وضعیت و بازیکنان: از منوی اتاق می‌توانی وضعیت بازی و فهرست بازیکنان را ببینی.", [
            ["🎮 ساخت اتاق", "👥 بازیکنان"],
            ["🎭 فهرست نقش‌ها", "🏠 منوی اصلی"]
        ])
    if message.lower() in ("/gorgag", "ساخت اتاق", "🎮 ساخت اتاق"):
        result = _create(chat_id)
        if result.startswith("🎮 ساخت اتاق فقط"):
            return "TEXT:" + result
        state = _load()
        room = next((r for r in state["rooms"].values()
                     if str(r.get("group")) == str(chat_id) and r.get("status") == "open"), None)
        return _lobby_keyboard(room, result) if room else "TEXT:" + result
    code_match = re.search(r"GG-\d{4}", message.upper())
    if code_match:
        joined = _join(code_match.group(0), chat_id)
        state = _load()
        joined_room = _room_by_player(state, chat_id)
        if joined_room and (joined.startswith("✅") or joined.startswith("قبلاً وارد")):
            return _private_player_keyboard(joined_room, joined)
        return "TEXT:" + joined
    state = _load()
    room = _room_by_player(state, chat_id)
    sender_id = str(_env("SENDER_ID", ""))
    if message.lower() in ("/rolelist", "نقش‌ها", "🎭 فهرست نقش‌ها"):
        wolf_lines = ["🐺 تیم گورگ‌ها:"]
        sheep_lines = ["🐑 تیم بره‌ها:"]
        for role in ROLE_ORDER:
            line = "• " + role + " — " + ROLE_INFO[role]
            (wolf_lines if role in WOLF_ROLES else sheep_lines).append(line)
        return "TEXT:🎭 راهنمای نقش‌های گورگگ — " + str(len(ROLE_ORDER)) + " نقش\n\n" + "\n".join(wolf_lines) + "\n\n" + "\n".join(sheep_lines)
    if message.startswith("/about "):
        role_name = message[7:].strip()
        if role_name in ROLE_INFO:
            return "TEXT:🎭 " + role_name + "\n" + ROLE_INFO[role_name]
        return "TEXT:این نقش در فهرست فعلی گورگگ نیست."
    if message.lower() in ("/stats", "آمار من", "📊 آمار من"):
        record = state.get("player_stats", {}).get(sender_id) or state.get("player_stats", {}).get(chat_id, {})
        games = int(record.get("games", 0))
        wins = int(record.get("wins", 0))
        losses = int(record.get("losses", 0))
        rate = round((wins * 100.0 / games), 1) if games else 0
        return "TEXT:📊 آمار بازی‌های تو\nبازی‌ها: " + str(games) + "\nبرد: " + str(wins) + "\nباخت: " + str(losses) + "\nدرصد برد: " + str(rate) + "%"
    if message.lower() in ("/achievements", "دستاوردهای من", "🏆 دستاوردها"):
        record = state.get("player_stats", {}).get(sender_id) or state.get("player_stats", {}).get(chat_id, {})
        games = int(record.get("games", 0))
        wins = int(record.get("wins", 0))
        achievements = []
        if games >= 1: achievements.append("🏅 اولین بازی")
        if games >= 10: achievements.append("🎖 ده بازی انجام‌شده")
        if wins >= 5: achievements.append("🏆 پنج پیروزی")
        return "TEXT:🎖 دستاوردها\n" + ("\n".join(achievements) if achievements else "هنوز دستاوردی باز نشده است.")
    if message.lower() in ("/rules", "/قوانین", "قوانین بازی", "📜 قوانین بازی"):
        return "TEXT:📜 قوانین بازی\n۱) نقش و اطلاعات محرمانه‌ات را در پیوی ربات دریافت می‌کنی؛ پیش از شروع، پیوی ربات را باز کن.\n۲) در شب، فقط توانایی نقش خودت را انجام بده.\n۳) در روز، با احترام گفت‌وگو کن و برای استدلالت دلیل بیاور.\n۴) رأی هر بازیکن باید پیش از پایان مهلت ثبت شود؛ امکان رأی ممتنع هم وجود دارد.\n۵) اطلاعات خصوصی نقش دیگران را بدون اجازه فاش نکن.\n۶) بازی با رسیدن یکی از تیم‌ها به شرط پیروزی پایان می‌یابد."
    if message.lower() in ("/modes", "حالت‌ها"):
        return "TEXT:🎲 حالت عادی: نقش‌ها با توزیع متعادل انتخاب می‌شوند.\n🌪 حالت آشوب: ترکیب نقش‌ها تصادفی است و تعداد گورگ‌ها محدود می‌ماند."
    if message.lower() in ("/ping", "پینگ", "🏓 بررسی اتصال"):
        return "TEXT:🏓 اتصال ربات برقرار است؛ گورگگ آماده دریافت فرمان است."
    if message.lower() in ("/version", "نسخه"):
        return "TEXT:🐺 گورگگ برای روبیکا — نسخه بازسازی‌شده VYRO"
    if message.lower() in ("/startgame", "شروع بازی", "▶️ شروع بازی", "▶️ آغاز بازی",
                            "/forcestart", "شروع اجباری"):
        if not room or room.get("group") != chat_id:
            return "TEXT:این گزینه فقط در گروهی قابل استفاده است که اتاق در آن ساخته شده."
        if not sender_id or str(room.get("creator_id", "")) != sender_id:
            return "TEXT:فقط سازنده اتاق اجازه آغاز زودتر بازی را دارد."
        if room.get("status") != "open":
            return "TEXT:این اتاق اکنون در مرحله ثبت‌نام قرار ندارد."
        if len(room["players"]) < MIN_PLAYERS:
            return "TEXT:برای آغاز بازی هنوز بازیکن کافی نیست؛ حداقل ۵ نفر باید ثبت‌نام کرده باشند."
        _start(state, room, room.get("settings", {}).get("mode", "normal"))
        _save(state)
        return "TEXT:🐺 بازی آغاز شد! نقش‌ها به‌صورت خصوصی برای بازیکنان ارسال شده‌اند.\nبرای دیدن اقدام در دسترس نقش خودت، دکمه «🎯 انتخاب» را در پیوی ربات بزن."
    if message.lower() in ("/startchaos", "شروع آشوب", "🌪 شروع حالت آشوب"):
        if not room or room.get("group") != chat_id:
            return "TEXT:این دستور را فقط در گروه سازنده اتاق بفرست."
        if str(room.get("creator_id", "")) != sender_id:
            return "TEXT:فقط سازنده اتاق می‌تواند حالت آشوب را فعال کند."
        if room.get("status") != "open":
            return "TEXT:ثبت‌نام این اتاق تمام شده است."
        room.setdefault("settings", {})["mode"] = "chaos"
        _save(state)
        if len(room.get("players", [])) >= MIN_PLAYERS:
            _start(state, room, "chaos")
            _save(state)
            return "TEXT:🌪 حالت آشوب انتخاب شد و بازی آغاز شد؛ نقش‌ها به‌صورت تصادفی توزیع شدند."
        return "TEXT:🌪 حالت آشوب فعال شد؛ بازی با رسیدن به حداقل ۵ نفر یا پایان زمان ثبت‌نام شروع می‌شود."
    if message.lower().startswith("/extend") or message.lower().startswith("تمدید ") or message in ("⏳ تمدید ۶۰ ثانیه", "⏳ تمدید مهلت"):
        if not room or room.get("group") != chat_id:
            return "TEXT:این دستور را فقط در گروه اتاق بفرست."
        if str(room.get("creator_id", "")) != sender_id:
            return "TEXT:فقط سازنده اتاق می‌تواند زمان را تمدید کند."
        if room.get("status") != "open":
            return "TEXT:فقط زمان ثبت‌نام قابل تمدید است."
        parts = message.replace("تمدید", "/extend", 1).split()
        try:
            seconds = 60 if message in ("⏳ تمدید ۶۰ ثانیه", "⏳ تمدید مهلت") else int(parts[1]) if len(parts) > 1 else 60
        except Exception:
            seconds = 0
        if seconds < 15 or seconds > 300:
            return "TEXT:مقدار تمدید باید بین ۱۵ تا ۳۰۰ ثانیه باشد."
        room["join_until"] = max(time.time(), float(room.get("join_until", time.time()))) + seconds
        _save(state)
        return _lobby_keyboard(room, "⏳ زمان ثبت‌نام " + str(seconds) + " ثانیه تمدید شد.")
    if message.lower() in ("/config", "تنظیمات", "⚙️ تنظیمات اتاق"):
        if not room or room.get("group") != chat_id:
            return "TEXT:تنظیمات را داخل گروه اتاق باز کن."
        if str(room.get("creator_id", "")) != sender_id:
            return "TEXT:فعلاً فقط سازنده اتاق می‌تواند تنظیمات را تغییر دهد."
        if room.get("status") != "open":
            return "TEXT:تنظیمات فقط پیش از شروع بازی قابل تغییر است."
        return _config_keyboard(room)
    if message.startswith("🔎 نمایش نقش حذف‌شده:"):
        if not room or room.get("group") != chat_id or str(room.get("creator_id", "")) != sender_id:
            return "TEXT:فقط سازنده اتاق می‌تواند تنظیمات را تغییر دهد."
        if room.get("status") != "open":
            return "TEXT:این تنظیم فقط پیش از شروع بازی قابل تغییر است."
        settings = room.setdefault("settings", {})
        settings["reveal_roles"] = not settings.get("reveal_roles", True)
        _save(state)
        return _config_keyboard(room)
    if message == "🎭 تنظیم نقش‌ها":
        if not room or room.get("group") != chat_id or str(room.get("creator_id", "")) != sender_id:
            return "TEXT:فقط سازنده اتاق می‌تواند نقش‌ها را تنظیم کند."
        if room.get("status") != "open":
            return "TEXT:تنظیم نقش‌ها پس از شروع بازی قفل می‌شود."
        return _role_settings_keyboard(room)
    if message == "↩️ بازگشت به تنظیمات":
        if not room or room.get("group") != chat_id or str(room.get("creator_id", "")) != sender_id:
            return "TEXT:فقط سازنده اتاق می‌تواند تنظیمات را باز کند."
        return _config_keyboard(room)
    if message.startswith("نقش:"):
        if not room or room.get("group") != chat_id or str(room.get("creator_id", "")) != sender_id:
            return "TEXT:فقط سازنده اتاق می‌تواند نقش‌ها را تغییر دهد."
        if room.get("status") != "open":
            return "TEXT:نقش‌ها پس از شروع بازی قابل تغییر نیستند."
        role_name = message[4:].rsplit(" ", 1)[0].strip()
        if role_name not in ROLE_ORDER or role_name in WOLF_ROLES or role_name == "بره ساده":
            return "TEXT:این نقش قابل تغییر نیست."
        settings = room.setdefault("settings", {})
        enabled = set(settings.get("enabled_roles", ROLE_ORDER))
        if role_name in enabled:
            enabled.discard(role_name)
        else:
            enabled.add(role_name)
        settings["enabled_roles"] = [r for r in ROLE_ORDER if r in enabled]
        _save(state)
        return _role_settings_keyboard(room)
    if message in ("🎲 حالت عادی", "🌪 حالت آشوب",
                   "⏳ ثبت‌نام ۹۰ ثانیه", "⏳ ثبت‌نام ۱۲۰ ثانیه",
                   "💬 گفت‌وگو ۶۰ ثانیه", "💬 گفت‌وگو ۹۰ ثانیه",
                   "🗳 رأی‌گیری ۶۰ ثانیه", "🗳 رأی‌گیری ۹۰ ثانیه",
                   "🌙 شب ۶۰ ثانیه", "🌙 شب ۹۰ ثانیه",
                   "👥 ظرفیت ۱۰", "👥 ظرفیت ۱۵"):
        if not room or room.get("group") != chat_id or str(room.get("creator_id", "")) != sender_id:
            return "TEXT:فقط سازنده اتاق می‌تواند تنظیمات را تغییر دهد."
        if room.get("status") != "open":
            return "TEXT:بازی شروع شده و تنظیمات قفل شده‌اند."
        settings = room.setdefault("settings", {})
        if message == "🎲 حالت عادی": settings["mode"] = "normal"
        elif message == "🌪 حالت آشوب": settings["mode"] = "chaos"
        elif message == "⏳ ثبت‌نام ۹۰ ثانیه":
            settings["join_seconds"] = 90
            room["join_until"] = time.time() + 90
        elif message == "⏳ ثبت‌نام ۱۲۰ ثانیه":
            settings["join_seconds"] = 120
            room["join_until"] = time.time() + 120
        elif message == "💬 گفت‌وگو ۶۰ ثانیه": settings["discussion_seconds"] = 60
        elif message == "💬 گفت‌وگو ۹۰ ثانیه": settings["discussion_seconds"] = 90
        elif message == "🗳 رأی‌گیری ۶۰ ثانیه": settings["vote_seconds"] = 60
        elif message == "🗳 رأی‌گیری ۹۰ ثانیه": settings["vote_seconds"] = 90
        elif message == "🌙 شب ۶۰ ثانیه": settings["night_seconds"] = 60
        elif message == "🌙 شب ۹۰ ثانیه": settings["night_seconds"] = 90
        elif message == "👥 ظرفیت ۱۰":
            if len(room.get("players", [])) > 10:
                return "TEXT:تعداد بازیکنان از ۱۰ نفر بیشتر است؛ ظرفیت کم نمی‌شود."
            settings["max_players"] = 10
        elif message == "👥 ظرفیت ۱۵": settings["max_players"] = 15
        _save(state)
        return _config_keyboard(room)
    if message in ("❌ بستن تنظیمات",):
        return _main_keyboard("منوی اصلی گورگگ")
    if message.lower() in ("/nextgame", "بازی بعدی", "🔔 بازی بعدی"):
        if not room or room.get("group") != chat_id:
            return "TEXT:برای فعال‌کردن اعلان بازی بعدی، این دستور را در گروهی بفرست که عضو بازی آن هستی."
        participant = next((p for p in room.get("players", [])
                            if str(p.get("sender_id", "")) == sender_id), None)
        if not participant:
            return "TEXT:برای دریافت اعلان بازی بعدی باید در اتاق فعلی عضو باشی."
        subscribers = state.setdefault("nextgame", {}).setdefault(str(room["group"]), [])
        if participant["chat"] not in subscribers:
            subscribers.append(participant["chat"])
        _save(state)
        return "TEXT:🔔 اعلان شروع ثبت‌نام دور بعدی برایت فعال شد."
    if message.lower() in ("/endgame", "/abort", "پایان بازی"):
        if not room or room.get("group") != chat_id or str(room.get("creator_id", "")) != sender_id:
            return "TEXT:فقط سازنده اتاق می‌تواند بازی را پایان دهد."
        if room.get("status") not in ("open", "playing"):
            return "TEXT:اتاق فعالی وجود ندارد."
        room["status"] = "cancelled"
        _save(state)
        _send(room["group"], "⛔ بازی به درخواست سازنده پایان یافت.")
        for p in room.get("players", []):
            try:
                _send(p["chat"], "⛔ بازی پایان یافت.")
            except Exception:
                pass
        return "TEXT:بازی پایان یافت."
    if message.lower() in ("/cancelroom", "لغو اتاق", "⛔ لغو اتاق", "⛔ بستن اتاق"):
        if not room:
            return "TEXT:اتاق فعالی پیدا نشد."
        return "TEXT:" + _cancel_room(state, room, _env("SENDER_ID"), chat_id)
    if message.lower() in ("/leave", "/flee", "flee", "خروج از اتاق", "🚪 خروج از اتاق", "🚪 ترک اتاق"):
        if not room:
            return "TEXT:اتاق فعالی برای خروج پیدا نشد."
        participant = next((p for p in room.get("players", [])
                            if str(p.get("chat")) == chat_id or
                            (sender_id and str(p.get("sender_id", "")) == sender_id)), None)
        if not participant:
            return "TEXT:تو عضو این اتاق نیستی."
        return "TEXT:" + _leave_room(state, room, participant["chat"])
    if message.lower() in ("/players", "بازیکنان", "👥 بازیکنان", "👥 فهرست بازیکنان"):
        if not room:
            return "TEXT:در بازی فعالی عضو نیستی."
        lines = ["👥 بازیکنان اتاق " + room["code"] + ":"]
        for p in room["players"]:
            lines.append(_player_label(room, p) + (" 🟢" if p.get("alive") else " ⚫"))
        return "TEXT:" + "\n".join(lines)
    if message.lower() in ("/rolelist", "نقش‌ها", "🎭 فهرست نقش‌ها"):
        return "TEXT:نقش‌های فعلی گورگگ (" + str(len(ROLE_ORDER)) + " نقش):\n" + "\n".join(
            "• " + role + ": " + ROLE_INFO[role] for role in ROLE_ORDER)
    if not room:
        if message.lower().startswith("/join"):
            return "TEXT:کد اتاق را همین‌جا بفرست؛ نمونه: GG-1234"
        return "SILENT:"
    player = next((p for p in room["players"] if str(p["chat"]) == chat_id), None)
    if message in ("/status", "📊 وضعیت بازی", "📊 وضعیت اتاق", "⏳ زمان باقی‌مانده"):
        if room.get("status") == "open":
            phase_text = "ثبت‌نام"
        else:
            phase_text = _phase_label(room.get("phase"))
        status_message = "📊 وضعیت اتاق " + room.get("code", "") + "\nمرحله: " + phase_text + "\nبازیکنان: " + str(len(room["players"])) + "/" + str(room.get("settings", {}).get("max_players", MAX_PLAYERS)) + "\n⏳ زمان باقی‌مانده: " + str(_remaining(room)) + " ثانیه"
        if room.get("status") == "open" and str(room.get("group")) == str(chat_id):
            return _lobby_keyboard(room, status_message)
        if room.get("status") == "open" and player:
            return _private_player_keyboard(room, status_message)
        return "TEXT:" + status_message
    if not player:
        return "SILENT:"
    if message.lower() in ("/doublevote", "رأی دوبرابر", "🗳 رأی دوبرابر"):
        if not player or player.get("role") != "سخنگوی بره":
            return "TEXT:این توانایی فقط برای سخنگوی بره است."
        if room.get("phase") != "vote":
            return "TEXT:رأی دوبرابر فقط هنگام رأی‌گیری فعال است."
        if player.get("vote"):
            return "TEXT:ابتدا رأی بده؛ پس از ثبت رأی امکان فعال‌کردن رأی دوبرابر نیست."
        if "double_vote" in player.get("used", []):
            return "TEXT:رأی دوبرابر قبلاً استفاده شده است."
        player.setdefault("used", []).append("double_vote")
        player["double_vote_pending"] = True
        _save(state)
        return _role_keyboard(room, player)
    if message == "🕊 جلوگیری از حذف امروز":
        if room.get("status") != "playing" or room.get("phase") != "vote":
            return "TEXT:توانایی صلح‌جو فقط هنگام رأی‌گیری فعال است."
        if not player.get("alive") or player.get("role") != "صلح‌جوی بره":
            return "TEXT:این توانایی فقط برای صلح‌جوی بره است."
        if "pacifist" in player.get("used", []):
            return "TEXT:توانایی صلح‌جو قبلاً استفاده شده است."
        player.setdefault("used", []).append("pacifist")
        room["pacifist_active"] = True
        _save(state)
        if all(bool(voter.get("vote")) for voter in _alive(room)):
            _day_resolve(room, state)
            _save(state)
            return "TEXT:🕊 توانایی صلح‌جو فعال شد؛ نتیجه رأی‌گیری اعلام شد."
        return "TEXT:🕊 توانایی صلح‌جو فعال شد؛ در پایان رأی‌گیری کسی حذف نخواهد شد."

    if message == "🌙 آرام‌کردن شب":
        if room.get("status") != "playing" or room.get("phase") != "night":
            return "TEXT:این توانایی فقط در مرحله شب فعال است."
        if not player.get("alive") or player.get("role") != "خواب‌بان بره":
            return "TEXT:این توانایی فقط برای خواب‌بان بره است."
        if "sleep" in player.get("used", []):
            return "TEXT:توانایی خواب‌بان قبلاً استفاده شده است."
        if player.get("action"):
            return "TEXT:انتخاب شبانه تو قبلاً ثبت شده است."
        player.setdefault("used", []).append("sleep")
        room["night_silenced"] = True
        for active_player in _alive(room):
            active_player["action"] = "__PASS__"
        _save(state)
        _night_resolve(room, state)
        _save(state)
        return "TEXT:🌙 شب آرام شد؛ توانایی‌های شبانه این دور بی‌اثر شدند."

    if message in ("⏭ رأی نمی‌دهم", "رأی ممتنع"):
        if room.get("status") != "playing" or room.get("phase") != "vote":
            return "TEXT:رأی ممتنع فقط هنگام رأی‌گیری ممکن است."
        if not player.get("alive"):
            return "TEXT:بازیکن حذف‌شده نمی‌تواند رأی بدهد."
        if player.get("vote"):
            return "TEXT:رأی تو قبلاً ثبت شده است."
        player["vote"] = "__PASS__"
        _save(state)
        if all(bool(voter.get("vote")) for voter in _alive(room)):
            _day_resolve(room, state)
            _save(state)
            return "TEXT:⏭ رأی ممتنع ثبت شد؛ همه بازیکنان تصمیم گرفته‌اند و نتیجه اعلام شد."
        return "TEXT:⏭ رأی ممتنع تو ثبت شد."

    if message in ("⏭ رد کردن این شب", "رد کردن این شب"):
        if not player or room.get("status") != "playing" or room.get("phase") != "night":
            return "TEXT:رد کردن فقط در مرحله شب و برای بازیکن زنده ممکن است."
        if not player.get("alive") or not _night_action_required(player):
            return "TEXT:نقش تو در این شب توانایی قابل‌ردکردنی ندارد."
        if player.get("action"):
            return "TEXT:انتخاب شبانه تو قبلاً ثبت شده است."
        player["action"] = "__PASS__"
        _save(state)
        if _night_actions_complete(room):
            _night_resolve(room, state)
            _save(state)
            return "TEXT:⏭ انتخابت رد شد؛ همه نقش‌های شب تصمیم گرفته‌اند و صبح شد."
        return "TEXT:⏭ این شب از توانایی‌ات استفاده نمی‌کنی."

    if message.lower() in ("/action", "انتخاب", "🎯 انتخاب", "🗳 رأی", "🎯 انتخاب هدف/رأی"):
        if room.get("status") != "playing":
            return "TEXT:بازی هنوز شروع نشده است."
        if not player.get("alive") and not (player.get("role") == "شکارچی بره" and room.get("hunter_pending") == chat_id):
            return "TEXT:تو از بازی خارج شده‌ای."
        if room.get("phase") == "judge" and room.get("judge_pending") == chat_id:
            candidates = [p for p in room["players"] if str(p["chat"]) in room.get("judge_choices", [])]
            return _keyboard("⚖️ یک گزینه را برای شکستن تساوی انتخاب کن:",
                             [["قاضی:" + _player_label(room, p)] for p in candidates])
        return _role_keyboard(room, player)
    # Button labels are plain message text in Rubika; resolve them to a room player.
    match = re.match(r"^(هدف:|حفاظت:|بررسی:|رأی:|شکار:|قاضی:)\s*(\d+)\.\s*(.+)$", message)
    if match:
        action_type, number = match.group(1), int(match.group(2))
        if number < 1 or number > len(room["players"]):
            return "TEXT:گزینه معتبر نیست."
        target = room["players"][number - 1]
        if not target.get("alive"):
            return "TEXT:این بازیکن دیگر در بازی نیست."
        if not player.get("alive") and not (
            player.get("role") == "شکارچی بره" and
            str(room.get("hunter_pending", "")) == str(chat_id)
        ):
            return "TEXT:بازیکن حذف‌شده نمی‌تواند انتخابی ثبت کند."
        expected = ""
        phase = room.get("phase")
        role = player.get("role", "")
        if phase == "vote":
            expected = "رأی:"
        elif phase == "judge":
            expected = "قاضی:"
        elif phase == "hunter" and role == "شکارچی بره":
            expected = "شکار:"
        elif phase == "night":
            if role in WOLF_ROLES:
                expected = "هدف:"
            elif role in ("دکتر بره", "نگهبان بره", "نجاتگر بره"):
                expected = "حفاظت:"
            elif role in ("کارآگاه بره", "پیشگو بره", "جاسوس بره",
                          "پیشگوی تازه‌کار", "ردیاب بره", "پژوهشگر بره", "پیشگوی وارونه", "احمق بره", "همزاد بره"):
                expected = "بررسی:"
        if not expected or action_type != expected:
            return "TEXT:این دکمه برای نقش یا مرحله فعلی تو معتبر نیست."
        if action_type == "شکار:" and str(room.get("hunter_pending", "")) != str(chat_id):
            return "TEXT:توانایی شکار برای تو فعال نیست."
        return _apply_action(state, room, player, target)
    return "SILENT:"
