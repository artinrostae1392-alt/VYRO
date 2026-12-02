# Example custom reply keyboard for Telegram and Rubika.
# Import this Python file as the account's custom bot code.
import json

def keyboard(text, rows):
    return "KEYBOARD:" + json.dumps(
        {"text": text, "buttons": rows},
        ensure_ascii=False
    )

def handle_message(text):
    msg = (text or "").strip()

    if msg in ("/start", "/menu"):
        return keyboard(
            "سلام! یکی از گزینه‌ها را انتخاب کن:",
            [
                ["📥 دانلود از اینستاگرام"],
                ["🎬 دانلود ویدئو", "📁 فایل‌های من"],
                ["ℹ️ راهنما", "❌ بستن کیبورد"]
            ]
        )

    if msg == "❌ بستن کیبورد":
        return "KEYBOARD_REMOVE:"

    if msg == "📥 دانلود از اینستاگرام":
        return "TEXT:لینک عمومی پست یا ریلز اینستاگرام را ارسال کن."

    if msg == "🎬 دانلود ویدئو":
        return "TEXT:لینک ویدئو را ارسال کن."

    if msg == "📁 فایل‌های من":
        return "TEXT:این بخش را می‌توانی به منطق فایل‌های ربات خودت وصل کنی."

    if msg == "ℹ️ راهنما":
        return "TEXT:برای شروع /start را بفرست."

    # Button taps arrive as normal text messages for reply keyboards.
    if msg.startswith("http://") or msg.startswith("https://"):
        return "TEXT:لینک دریافت شد؛ منطق دانلود خودت را اینجا اجرا کن."

    return "TEXT:برای دیدن منو /start را بفرست."
