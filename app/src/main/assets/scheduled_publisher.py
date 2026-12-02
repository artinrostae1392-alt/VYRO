# VYRO scheduled publisher example
# Runs on the phone while this bot service is active.
# Set TARGET_CHANNEL to a Telegram channel username or Rubika channel ID.
import json
import os
from datetime import datetime

TARGET_CHANNEL = "@YourChannel"
STATE_FILE = os.path.join(DOWNLOAD_DIR, "scheduled_publisher.json")


def load_state():
    try:
        with open(STATE_FILE, "r", encoding="utf-8") as file:
            return json.load(file)
    except Exception:
        return {"time": "19:30", "message": "سلام! این پیام طبق برنامه منتشر شد.", "sent_date": ""}


def save_state(state):
    temp = STATE_FILE + ".tmp"
    with open(temp, "w", encoding="utf-8") as file:
        json.dump(state, file, ensure_ascii=False)
    os.replace(temp, STATE_FILE)


def handle_message(text):
    msg = (text or "").strip()
    state = load_state()

    if msg == "__VYRO_GET_CHANNEL__":
        return "CHANNEL:" + TARGET_CHANNEL

    if msg == "__VYRO_SCHEDULE_TICK__":
        now = datetime.now()  # local time zone of the phone
        today = now.strftime("%Y-%m-%d")
        if now.strftime("%H:%M") >= state["time"] and state.get("sent_date") != today:
            return "POST_TEXT:" + state["message"]
        return "SILENT:"

    if msg == "__VYRO_PUBLISH_OK__":
        state["sent_date"] = datetime.now().strftime("%Y-%m-%d")
        save_state(state)
        return "SILENT:"

    if msg == "__VYRO_PUBLISH_FAIL__":
        return "SILENT:"

    if msg.startswith("/schedule "):
        try:
            _, clock, message = msg.split(" ", 2)
            datetime.strptime(clock, "%H:%M")
            if not message.strip():
                raise ValueError("متن خالی است")
            state["time"] = clock
            state["message"] = message.strip()
            save_state(state)
            return "TEXT:زمان انتشار روزانه روی " + clock + " تنظیم شد."
        except Exception:
            return "TEXT:فرمت درست: /schedule 19:30 متن پیام"

    if msg == "/schedule":
        return "TEXT:زمان فعلی انتشار: " + state["time"] + "\\nبرای تغییر: /schedule 19:30 متن پیام"

    if msg == "/cancel":
        state["sent_date"] = datetime.now().strftime("%Y-%m-%d")
        save_state(state)
        return "TEXT:انتشار امروز لغو شد."

    return "TEXT:دستورها: /schedule و /schedule 19:30 متن پیام و /cancel"
