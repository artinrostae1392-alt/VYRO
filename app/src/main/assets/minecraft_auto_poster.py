# Minecraft Auto Poster for VYRO (Rubika)
# Java mods are discovered through the public Modrinth API.
# Only files with an explicitly recognized redistributable license are reposted.
import os, re, json, time, sqlite3, hashlib, zipfile, urllib.request, urllib.parse, urllib.error
from pathlib import Path
from datetime import datetime, timezone

BOT_NAME = "Minecraft Auto Poster"
CHANNEL_ID = globals().get("CHANNEL_ID", "@BL_MINECRAFT")
DB_PATH = os.path.join(DOWNLOAD_DIR, "minecraft_auto_poster.sqlite3")
MAX_MOD_BYTES = 48 * 1024 * 1024
API = "https://api.modrinth.com/v2"
# Restrict automatic reposting to public-domain dedication licenses.
# Licenses requiring attribution, notices, or source redistribution are excluded.
ALLOWED_LICENSES = {"CC0-1.0", "Unlicense"}
LOADERS = {"fabric", "forge", "neoforge", "quilt"}
EDITION_MODES = {"java", "bedrock", "both"}

def db():
    con = sqlite3.connect(DB_PATH)
    con.row_factory = sqlite3.Row
    con.execute("""CREATE TABLE IF NOT EXISTS settings(
        key TEXT PRIMARY KEY, value TEXT NOT NULL)""")
    con.execute("""CREATE TABLE IF NOT EXISTS posts(
        fingerprint TEXT PRIMARY KEY, kind TEXT NOT NULL, title TEXT NOT NULL,
        posted_at INTEGER NOT NULL, source_id TEXT NOT NULL)""")
    con.execute("""CREATE TABLE IF NOT EXISTS stats(
        key TEXT PRIMARY KEY, value INTEGER NOT NULL DEFAULT 0)""")
    con.execute("""CREATE TABLE IF NOT EXISTS pending(
        id INTEGER PRIMARY KEY CHECK(id=1), fingerprint TEXT, kind TEXT,
        title TEXT, source_id TEXT, created_at INTEGER)""")
    con.commit()
    defaults = {
        "admin_id": "", "paused": "0", "interval_seconds": "21600",
        "edition": "java", "loader": "fabric", "mc_version": "",
        "template": "<b>{NAME}</b>\n\n{DESCRIPTION}\n\n<b>Minecraft:</b> {VERSION}\n<b>Loader:</b> {LOADER}\n<b>Edition:</b> {EDITION}",
        "video_template": "{DESCRIPTION}", "last_post_at": "0",
        "next_post_at": "0", "last_title": "", "channel_id": CHANNEL_ID
    }
    for k, v in defaults.items():
        con.execute("INSERT OR IGNORE INTO settings(key,value) VALUES(?,?)", (k, v))
    for k in ("total", "mods", "videos", "failed"):
        con.execute("INSERT OR IGNORE INTO stats(key,value) VALUES(?,0)", (k,))
    con.commit()
    return con

def get(con, key, default=""):
    row = con.execute("SELECT value FROM settings WHERE key=?", (key,)).fetchone()
    return row["value"] if row else default

def put(con, key, value):
    con.execute("INSERT INTO settings(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",
                (key, str(value)))
    con.commit()

def inc(con, key, amount=1):
    con.execute("INSERT INTO stats(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=value+excluded.value",
                (key, amount))
    con.commit()

def http_json(url):
    req = urllib.request.Request(url, headers={"User-Agent": "VYRO-MinecraftAutoPoster/1.0"})
    with urllib.request.urlopen(req, timeout=25) as r:
        raw = r.read(3_000_000)
    return json.loads(raw.decode("utf-8"))

def download_file(url, target, expected_hash=None, hash_kind="sha1"):
    req = urllib.request.Request(url, headers={"User-Agent": "VYRO-MinecraftAutoPoster/1.0"})
    h = hashlib.new(hash_kind)
    total = 0
    tmp = target + ".part"
    with urllib.request.urlopen(req, timeout=50) as r, open(tmp, "wb") as out:
        while True:
            chunk = r.read(256 * 1024)
            if not chunk: break
            total += len(chunk)
            if total > MAX_MOD_BYTES:
                raise ValueError("حجم مود بیشتر از ۴۸ مگابایت است.")
            h.update(chunk)
            out.write(chunk)
    if expected_hash and h.hexdigest().lower() != expected_hash.lower():
        os.remove(tmp)
        raise ValueError("بررسی سلامت فایل ناموفق بود؛ هش فایل مطابقت ندارد.")
    os.replace(tmp, target)
    return total

def safe_text(value, limit=700):
    value = re.sub(r"<[^>]*>", "", str(value or ""))
    value = re.sub(r"https?://\S+", "", value)
    value = re.sub(r"[\r\t]+", " ", value)
    return value.strip()[:limit]

def escape_html(value):
    return (str(value).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"))

def format_template(template, fields):
    # Keep only supported variables. The bot never inserts URLs or author names.
    allowed = {"NAME", "VERSION", "DESCRIPTION", "LOADER", "EDITION"}
    def repl(m):
        key = m.group(1)
        return escape_html(fields.get(key, "")) if key in allowed else ""
    return re.sub(r"\{([A-Z_]+)\}", repl, template)

def pending_set(con, fingerprint, kind, title, source_id):
    con.execute("DELETE FROM pending")
    con.execute("INSERT INTO pending(id,fingerprint,kind,title,source_id,created_at) VALUES(1,?,?,?,?,?)",
                (fingerprint, kind, title, source_id, int(time.time())))
    con.commit()

def pending_finish(con, success):
    row = con.execute("SELECT * FROM pending WHERE id=1").fetchone()
    if not row: return
    if success:
        con.execute("INSERT OR IGNORE INTO posts(fingerprint,kind,title,posted_at,source_id) VALUES(?,?,?,?,?)",
                    (row["fingerprint"], row["kind"], row["title"], int(time.time()), row["source_id"]))
        inc(con, "total")
        inc(con, "mods" if row["kind"] == "mod" else "videos")
        put(con, "last_post_at", int(time.time()))
        put(con, "last_title", row["title"])
        put(con, "next_post_at", int(time.time()) + int(get(con, "interval_seconds", "21600")))
    else:
        inc(con, "failed")
    con.execute("DELETE FROM pending")
    con.commit()

def get_candidate(con):
    edition = get(con, "edition", "java")
    if edition not in ("java", "both"):
        raise ValueError("جست‌وجوی خودکار Bedrock هنوز منبع API و کلید معتبر ندارد؛ فعلاً حالت Java را انتخاب کن.")
    loader = get(con, "loader", "fabric").lower()
    if loader not in LOADERS: loader = "fabric"
    mc_version = get(con, "mc_version", "").strip()
    facets = [["project_type:mod"]]
    if mc_version:
        facets.append(["versions:" + mc_version])
    query = urllib.parse.urlencode({
        "query": "minecraft",
        "facets": json.dumps(facets, separators=(",", ":")),
        "limit": "40",
        "index": "updated"
    })
    search = http_json(API + "/search?" + query)
    hits = search.get("hits", [])
    seen = set()
    for hit in hits:
        project_id = hit.get("project_id") or hit.get("slug")
        if not project_id or project_id in seen: continue
        seen.add(project_id)
        project = http_json(API + "/project/" + urllib.parse.quote(str(project_id), safe=""))
        license_id = (project.get("license") or {}).get("id", "")
        if license_id not in ALLOWED_LICENSES: continue
        versions_query = {"loaders": json.dumps([loader]), "featured": "true"}
        if mc_version: versions_query["game_versions"] = json.dumps([mc_version])
        versions = http_json(API + "/project/" + urllib.parse.quote(str(project_id), safe="") +
                             "/version?" + urllib.parse.urlencode(versions_query))
        for version in versions[:8]:
            game_versions = version.get("game_versions") or []
            if mc_version and mc_version not in game_versions: continue
            files = version.get("files") or []
            primary = next((x for x in files if x.get("primary")), files[0] if files else None)
            if not primary or not primary.get("url"): continue
            filename = primary.get("filename", "")
            if not filename.lower().endswith(".jar"): continue
            hashes = primary.get("hashes") or {}
            expected = hashes.get("sha512") or hashes.get("sha1")
            hash_kind = "sha512" if hashes.get("sha512") else "sha1"
            if not expected: continue
            fingerprint = hashes.get("sha512") or hashes.get("sha1") or (str(project_id) + ":" + str(version.get("id")))
            if con.execute("SELECT 1 FROM posts WHERE fingerprint=?", (fingerprint,)).fetchone():
                continue
            name = safe_text(project.get("title") or hit.get("title") or "Minecraft Mod", 100)
            desc = safe_text(project.get("description") or hit.get("description") or "Minecraft mod", 500)
            game = ", ".join(game_versions[:5]) or mc_version or "Various"
            return {
                "fingerprint": fingerprint, "kind": "mod", "title": name,
                "source_id": str(project_id), "url": primary["url"], "filename": filename,
                "hash": expected, "hash_kind": hash_kind,
                "fields": {"NAME": name, "VERSION": game, "DESCRIPTION": desc,
                           "LOADER": loader.title(), "EDITION": "Java"}
            }
    return None

def prepare_post(con, manual=False):
    if get(con, "paused", "0") == "1" and not manual:
        return None
    now = int(time.time())
    due = int(get(con, "next_post_at", "0") or 0)
    if not manual and due and now < due:
        return None
    candidate = get_candidate(con)
    if not candidate:
        raise ValueError("مود جدیدِ سازگار با فیلترها و مجوز قابل بازنشر پیدا نشد.")
    target = os.path.join(DOWNLOAD_DIR, "map_" + re.sub(r"[^a-fA-F0-9]", "", candidate["fingerprint"])[:24] + ".jar")
    download_file(candidate["url"], target, candidate["hash"], candidate["hash_kind"])
    # Validate ZIP/JAR container before any post is attempted.
    with zipfile.ZipFile(target) as z:
        bad = z.testzip()
        if bad: raise ValueError("فایل مود خراب است و از آزمون ZIP عبور نکرد.")
    template = get(con, "template")
    caption = format_template(template, candidate["fields"])
    pending_set(con, candidate["fingerprint"], "mod", candidate["title"], candidate["source_id"])
    return "POST_FILE:" + target + "\nCAPTION:" + caption

def help_text():
    return (
        "<b>Minecraft Auto Poster</b>\n"
        "/admin — ثبت مدیر در اولین اجرا\n"
        "/channel — نمایش یا تغییر کانال\n"
        "/pause و /resume — توقف و ادامه انتشار\n"
        "/next — انتشار مود بعدی\n"
        "/interval 6h — فاصله انتشار\n"
        "/loader fabric — لودر بازی\n"
        "/version 1.20.1 — نسخه Minecraft\n"
        "/stats — آمار انتشار\n"
        "/help — همین راهنما"
    )

def handle_message(text):
    con = db()
    msg = (text or "").strip()
    chat = str(CHAT_ID)
    admin = get(con, "admin_id", "")
    if msg == "__VYRO_GET_CHANNEL__":
        return "CHANNEL:" + get(con, "channel_id", CHANNEL_ID)
    if msg == "__VYRO_PUBLISH_OK__":
        pending_finish(con, True)
        return "SILENT:"
    if msg.startswith("__VYRO_PUBLISH_FAIL__"):
        pending_finish(con, False)
        return "SILENT:"
    if msg == "__VYRO_SCHEDULE_TICK__":
        try:
            result = prepare_post(con, False)
            return result or "SILENT:"
        except Exception as e:
            inc(con, "failed")
            put(con, "next_post_at", int(time.time()) + 1800)
            return "TEXT:⚠️ خطای انتشار خودکار؛ تلاش بعدی ۳۰ دقیقه دیگر: " + safe_text(str(e), 220)
    if msg in ("/start", "/help"):
        return "TEXT:" + help_text()
    if msg == "/id":
        return "TEXT:شناسه چت شما:\n<code>" + escape_html(chat) + "</code>\nبرای ثبت مدیر، دستور /admin را بفرست."
    if msg == "/admin":
        if admin and admin != chat:
            return "TEXT:مدیر قبلاً ثبت شده است؛ این دستور فقط برای مدیر فعلی قابل استفاده است."
        put(con, "admin_id", chat)
        return "TEXT:✅ این حساب به‌عنوان مدیر ربات ثبت شد."
    if not admin:
        return "TEXT:برای امنیت، ابتدا مدیر ربات باید با دستور /admin ثبت شود."
    if chat != admin:
        return "TEXT:⛔ فقط مدیر ربات اجازه تغییر تنظیمات و انتشار دارد."
    if msg == "/stats":
        total = con.execute("SELECT value FROM stats WHERE key='total'").fetchone()[0]
        mods = con.execute("SELECT value FROM stats WHERE key='mods'").fetchone()[0]
        videos = con.execute("SELECT value FROM stats WHERE key='videos'").fetchone()[0]
        failed = con.execute("SELECT value FROM stats WHERE key='failed'").fetchone()[0]
        last = int(get(con, "last_post_at", "0") or 0)
        nxt = int(get(con, "next_post_at", "0") or 0)
        fmt = lambda t: datetime.fromtimestamp(t).strftime("%Y-%m-%d %H:%M") if t else "ثبت نشده"
        return "TEXT:<b>آمار Minecraft Auto Poster</b>\nکل پست‌ها: %s\nمودها: %s\nویدئوها: %s\nخطاها: %s\nآخرین انتشار: %s\nانتشار بعدی: %s\nوضعیت: %s" % (
            total, mods, videos, failed, fmt(last), fmt(nxt), "متوقف" if get(con,"paused")=="1" else "فعال")
    if msg == "/channel":
        return "TEXT:کانال مقصد فعلی: " + escape_html(get(con, "channel_id", CHANNEL_ID)) + "\nبرای تغییر: /channel @NewChannel"
    if msg.startswith("/channel "):
        target = msg.split(None, 1)[1].strip()
        if not re.fullmatch(r"@[A-Za-z0-9_]{4,64}|[-A-Za-z0-9_]{5,80}", target):
            return "TEXT:شناسه کانال معتبر نیست. نمونه: /channel @MyMinecraftChannel"
        put(con, "channel_id", target)
        return "TEXT:کانال مقصد به " + escape_html(target) + " تغییر کرد. ربات باید اجازه انتشار در آن کانال را داشته باشد."
    if msg == "/pause":
        put(con, "paused", "1")
        return "TEXT:⏸ انتشار خودکار متوقف شد."
    if msg == "/resume":
        put(con, "paused", "0")
        if not int(get(con, "next_post_at", "0") or 0):
            put(con, "next_post_at", int(time.time()))
        return "TEXT:▶️ انتشار خودکار فعال شد."
    if msg.startswith("/interval "):
        raw = msg.split(None, 1)[1].strip().lower()
        m = re.fullmatch(r"(\d+)(s|m|h)", raw)
        if not m: return "TEXT:فرمت زمان: /interval 900s یا 30m یا 6h"
        seconds = int(m.group(1)) * {"s":1,"m":60,"h":3600}[m.group(2)]
        if seconds < 60 or seconds > 30*24*3600: return "TEXT:فاصله باید بین ۱ دقیقه تا ۳۰ روز باشد."
        put(con, "interval_seconds", seconds)
        put(con, "next_post_at", int(time.time()) + seconds)
        return "TEXT:فاصله انتشار ذخیره شد: %s ثانیه." % seconds
    if msg.startswith("/edition "):
        mode = msg.split(None, 1)[1].strip().lower()
        if mode not in EDITION_MODES: return "TEXT:مقدار معتبر: java یا bedrock یا both"
        if mode != "java":
            return "TEXT:پشتیبانی خودکار Bedrock هنوز نیازمند اتصال منبع دارای API و مجوز بازنشر است؛ برای جلوگیری از دانلود نامعتبر فعلاً Java فعال می‌ماند."
        put(con, "edition", mode)
        return "TEXT:حالت Java فعال شد."
    if msg.startswith("/loader "):
        loader = msg.split(None, 1)[1].strip().lower()
        if loader not in LOADERS: return "TEXT:لودر معتبر: fabric، forge، neoforge یا quilt"
        put(con, "loader", loader)
        return "TEXT:لودر ذخیره شد: " + loader
    if msg.startswith("/version "):
        version = msg.split(None, 1)[1].strip()
        if not re.fullmatch(r"\d{1,2}\.\d{1,2}(\.\d{1,2})?", version):
            return "TEXT:نسخه نامعتبر است؛ نمونه: /version 1.20.1"
        put(con, "mc_version", version)
        return "TEXT:نسخه Minecraft ذخیره شد: " + version
    if msg.startswith("/template "):
        template = msg.split(None, 1)[1]
        if len(template) > 1200: return "TEXT:قالب حداکثر ۱۲۰۰ نویسه باشد."
        if "{LOADER}" not in template or "{NAME}" not in template or "{VERSION}" not in template or "{DESCRIPTION}" not in template:
            return "TEXT:برای حالت Java متغیرهای {NAME}، {VERSION}، {DESCRIPTION} و {LOADER} الزامی‌اند."
        put(con, "template", template)
        return "TEXT:قالب مود ذخیره شد."
    if msg == "/preview":
        try:
            # Preview uses metadata only; it does not download or publish.
            c = get_candidate(con)
            if not c: return "TEXT:مورد تازه‌ای برای پیش‌نمایش پیدا نشد."
            return "TEXT:پیش‌نمایش:\n" + format_template(get(con, "template"), c["fields"])
        except Exception as e:
            return "TEXT:پیش‌نمایش ناموفق بود: " + safe_text(str(e), 220)
    if msg == "/next":
        try:
            return prepare_post(con, True) or "TEXT:موردی برای انتشار وجود ندارد."
        except Exception as e:
            inc(con, "failed")
            return "TEXT:انتشار دستی ناموفق بود: " + safe_text(str(e), 220)
    return "TEXT:دستور نامعتبر است. /help"
