# VYRO Instagram Downloader
# Downloads public Instagram posts/reels that yt-dlp can access.
# Private/login-protected content is not bypassed.

import os
import re
import yt_dlp

URL_RE = re.compile(r"https?://(?:www\.)?(?:instagram\.com|instagr\.am)/[^\s]+", re.I)

def handle_message(text):
    text = (text or "").strip()
    match = URL_RE.search(text)
    if not match:
        return "TEXT:لینک عمومی پست یا ریلز اینستاگرام را بفرست.\nاین قالب محتوای خصوصی یا نیازمند ورود را دور نمی‌زند."
    url = match.group(0).rstrip(".,،)")
    os.makedirs(DOWNLOAD_DIR, exist_ok=True)
    output = os.path.join(DOWNLOAD_DIR, "instagram_%(id)s.%(ext)s")
    options = {
        "outtmpl": output,
        "format": "best[ext=mp4]/best",
        "noplaylist": True,
        "quiet": True,
        "no_warnings": True,
        "max_filesize": 45 * 1024 * 1024,
        "socket_timeout": 25,
        "retries": 1,
    }
    try:
        with yt_dlp.YoutubeDL(options) as ydl:
            info = ydl.extract_info(url, download=True)
            path = ydl.prepare_filename(info)
        if not os.path.isfile(path):
            base, _ = os.path.splitext(path)
            candidates = [os.path.join(DOWNLOAD_DIR, n) for n in os.listdir(DOWNLOAD_DIR)
                          if n.startswith("instagram_" + str(info.get("id", "")))]
            path = candidates[0] if candidates else path
        if not os.path.isfile(path):
            return "TEXT:دانلود انجام شد اما فایل خروجی پیدا نشد."
        if os.path.getsize(path) > 48 * 1024 * 1024:
            os.remove(path)
            return "TEXT:حجم فایل از سقف ارسال ربات بیشتر است."
        return "FILE:" + path
    except Exception as exc:
        return "TEXT:دانلود ناموفق بود. ممکن است لینک خصوصی، حذف‌شده یا نیازمند ورود باشد.\n" + str(exc)[:220]
