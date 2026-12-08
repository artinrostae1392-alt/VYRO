import os
import re
import sys
import json
import zipfile
import hashlib
import urllib.request
from pathlib import Path
from urllib.parse import quote



def _activate_account_packages(package_dir):
    """Put the selected bot's packages first without duplicating stale sys.path entries."""
    path = str(Path(package_dir).resolve())
    while path in sys.path:
        sys.path.remove(path)
    sys.path.insert(0, path)
    return path


def _purge_foreign_account_modules(package_dir):
    """Drop cached modules loaded from another bot's private package directory."""
    current = Path(package_dir).resolve()
    accounts_root = current.parent.parent
    for module_name, module in list(sys.modules.items()):
        spec = getattr(module, "__spec__", None)
        paths = []
        origin = getattr(spec, "origin", None) if spec else None
        if not origin:
            origin = getattr(module, "__file__", None)
        if origin and origin not in ("built-in", "frozen"):
            paths.append(origin)
        if spec:
            paths.extend(list(spec.submodule_search_locations or []))
        foreign = False
        for location in paths:
            try:
                resolved = Path(location).resolve()
                if accounts_root == resolved or accounts_root in resolved.parents:
                    if current != resolved and current not in resolved.parents:
                        foreign = True
                        break
            except Exception:
                continue
        if foreign:
            sys.modules.pop(module_name, None)


def _account_has_distribution(package_name, target):
    """Check the selected bot and shared runtime, never another bot's private packages."""
    import importlib.metadata

    normalized = re.sub(r"[-_.]+", "-", package_name).lower()
    target = Path(target).resolve()
    accounts_root = target.parent.parent
    try:
        distributions = importlib.metadata.distributions()
        for dist in distributions:
            try:
                name = dist.metadata.get("Name") or dist.metadata.get("name") or ""
                if re.sub(r"[-_.]+", "-", name).lower() != normalized:
                    continue
                dist_path = Path(str(getattr(dist, "_path", ""))).resolve()
                if target == dist_path or target in dist_path.parents:
                    return True
                # Ignore packages installed under any other bot account.
                if accounts_root == dist_path or accounts_root in dist_path.parents:
                    continue
                return True
            except Exception:
                continue
    except Exception:
        pass
    return False


def _module_available_for_account(module_name, target):
    """Check module resolution without accepting another account's private copy."""
    import importlib.util

    target = Path(target).resolve()
    accounts_root = target.parent.parent
    try:
        spec = importlib.util.find_spec(module_name)
    except (ImportError, ValueError, ModuleNotFoundError):
        return False
    if spec is None:
        return False
    locations = list(spec.submodule_search_locations or [])
    if spec.origin and spec.origin not in ("built-in", "frozen"):
        locations.append(spec.origin)
    if not locations:
        return spec.origin in ("built-in", "frozen")
    for location in locations:
        try:
            resolved = Path(location).resolve()
            if resolved == target or target in resolved.parents:
                return True
            if resolved == accounts_root or accounts_root in resolved.parents:
                continue
            return True
        except Exception:
            continue
    return False

def _install_one(package_name, target):
    """Download and safely extract the latest universal pure-Python wheel."""
    normalized = re.sub(r"[-_.]+", "-", package_name).lower()
    api = "https://pypi.org/pypi/" + quote(normalized, safe="") + "/json"
    request = urllib.request.Request(api, headers={"User-Agent": "VYRO-Package-Installer/1.1"})
    with urllib.request.urlopen(request, timeout=25) as response:
        metadata = json.loads(response.read(2_000_000).decode("utf-8"))
    wheels = [
        item for item in metadata.get("urls", [])
        if item.get("packagetype") == "bdist_wheel"
        and item.get("filename", "").endswith("py3-none-any.whl")
        and not item.get("yanked", False)
    ]
    if not wheels:
        raise RuntimeError("برای این بسته wheel خالص Python پیدا نشد؛ بسته‌های native در این نصب‌کننده پشتیبانی نمی‌شوند.")
    wheel = wheels[0]
    if int(wheel.get("size", 0)) > 20 * 1024 * 1024:
        raise RuntimeError("حجم بسته بیشتر از ۲۰ مگابایت است.")
    req = urllib.request.Request(wheel["url"], headers={"User-Agent": "VYRO-Package-Installer/1.1"})
    with urllib.request.urlopen(req, timeout=45) as response:
        data = response.read(20 * 1024 * 1024 + 1)
    if len(data) > 20 * 1024 * 1024:
        raise RuntimeError("حجم دانلود از حد مجاز بیشتر شد.")
    expected_hash = (wheel.get("digests") or {}).get("sha256", "")
    if not expected_hash or hashlib.sha256(data).hexdigest().lower() != expected_hash.lower():
        raise RuntimeError("بررسی صحت فایل بسته ناموفق بود؛ نصب متوقف شد.")
    temp = target / (normalized + ".tmp.whl")
    temp.write_bytes(data)
    dependencies = []
    try:
        with zipfile.ZipFile(temp) as archive:
            metadata_name = next((n for n in archive.namelist() if n.endswith(".dist-info/METADATA")), None)
            if metadata_name:
                from email.parser import Parser
                package_metadata = Parser().parsestr(archive.read(metadata_name).decode("utf-8", "replace"))
                for requirement in package_metadata.get_all("Requires-Dist", []):
                    # Install unconditional runtime requirements. Extras and conditional
                    # platform requirements are left to the user to add explicitly.
                    if ";" in requirement or " extra ==" in requirement.lower():
                        continue
                    match = re.match(r"^([A-Za-z0-9][A-Za-z0-9_.-]*)", requirement)
                    if match:
                        dependencies.append(match.group(1))
            for item in archive.infolist():
                destination = (target / item.filename).resolve()
                if destination != target and target not in destination.parents:
                    raise ValueError("مسیر نامعتبر در بسته")
            archive.extractall(target)
    finally:
        temp.unlink(missing_ok=True)
    return dependencies


def install_package(package_name, install_dir):
    """Install a universal wheel and its unconditional pure-Python dependencies."""
    name = (package_name or "").strip()
    if not re.fullmatch(r"[A-Za-z0-9_.-]{1,80}", name):
        return "نام بسته نامعتبر است."
    target = Path(install_dir).resolve()
    target.mkdir(parents=True, exist_ok=True)
    _activate_account_packages(target)
    visited = set()
    installed = []

    def install_tree(current, depth=0):
        normalized = re.sub(r"[-_.]+", "-", current).lower()
        if normalized in visited:
            return
        if depth > 12 or len(visited) >= 40:
            raise RuntimeError("تعداد وابستگی‌های تو در تو بیش از حد مجاز است.")
        visited.add(normalized)
        if _account_has_distribution(current, target):
            return
        for dependency in _install_one(current, target):
            install_tree(dependency, depth + 1)
        installed.append(current)

    try:
        install_tree(name)
        return "نصب شد: " + name + ("\nوابستگی‌های نصب‌شده: " + ", ".join(installed[:-1]) if len(installed) > 1 else "")
    except Exception as exc:
        return "نصب ناموفق بود: " + str(exc)[:250]

def run_custom_script(source, message_text, output_dir, bot_token="", platform="telegram", chat_id="", progress_message_id=0, sender_id="", sender_name=""):
    if not source or not source.strip():
        return ""
    os.makedirs(output_dir, exist_ok=True)
    package_dir = os.path.join(output_dir, "python_packages")
    os.makedirs(package_dir, exist_ok=True)
    _activate_account_packages(package_dir)
    _purge_foreign_account_modules(package_dir)
    namespace = {
        "__builtins__": __builtins__,
        "DOWNLOAD_DIR": output_dir,
        "BOT_TOKEN": bot_token,
        "BOT_PLATFORM": platform,
        "CHAT_ID": str(chat_id),
        "SENDER_ID": str(sender_id or ""),
        "SENDER_NAME": str(sender_name or ""),
        "CHANNEL_ID": "@BL_MINECRAFT",
        "PROGRESS_MESSAGE_ID": str(progress_message_id or ""),
    }
    try:
        exec(compile(source, "<account_bot_script>", "exec"), namespace, namespace)
        handler = namespace.get("handle_message")
        if not callable(handler):
            return "TEXT:کد باید تابع handle_message(text) داشته باشد."
        result = handler(message_text)
        return str(result)[:4000] if result is not None else ""
    except Exception as exc:
        return "TEXT:خطا در اجرای کد اختصاصی: " + str(exc)[:400]


def list_installed_packages(install_dir):
    """Return installed base Chaquopy packages and account-local wheel packages."""
    import importlib.metadata
    target = str(Path(install_dir).resolve())
    Path(target).mkdir(parents=True, exist_ok=True)
    _activate_account_packages(target)
    found = {}
    try:
        for dist in importlib.metadata.distributions():
            try:
                name = dist.metadata.get("Name") or dist.metadata.get("name")
                version = dist.version
                if name:
                    found[name.lower().replace("_", "-")] = {
                        "name": name, "version": version,
                        "scope": "حساب فعلی" if str(getattr(dist, "_path", "")).startswith(target) else "داخلی برنامه"
                    }
            except Exception:
                continue
    except Exception:
        pass
    # Fallback for wheels which contain metadata but are not exposed by metadata API.
    try:
        for metadata_file in Path(target).glob("*.dist-info/METADATA"):
            try:
                name = version = ""
                for line in metadata_file.read_text(encoding="utf-8", errors="replace").splitlines():
                    if line.startswith("Name:"):
                        name = line.split(":", 1)[1].strip()
                    elif line.startswith("Version:"):
                        version = line.split(":", 1)[1].strip()
                    if name and version:
                        break
                if name:
                    found[name.lower().replace("_", "-")] = {
                        "name": name, "version": version or "نامشخص", "scope": "حساب فعلی"
                    }
            except Exception:
                continue
    except Exception:
        pass
    return json.dumps(sorted(found.values(), key=lambda item: item["name"].lower()), ensure_ascii=False)

def detect_and_install_dependencies(source, install_dir):
    """Detect top-level imports in a user script and install missing PyPI packages."""
    import ast
    import importlib.util
    import importlib.metadata

    module_to_distribution = {
        "PIL": "Pillow", "cv2": "opencv-python", "bs4": "beautifulsoup4",
        "yaml": "PyYAML", "sklearn": "scikit-learn", "Crypto": "pycryptodome",
        "dateutil": "python-dateutil", "dotenv": "python-dotenv",
        "telegram": "python-telegram-bot", "yt_dlp": "yt-dlp", "edge_tts": "edge-tts",
    }
    try:
        tree = ast.parse(source or "")
    except SyntaxError as exc:
        return json.dumps({"ok": False, "error": "خطای نحوی کد: " + str(exc),
                           "detected": [], "installed": [], "failed": []}, ensure_ascii=False)

    modules = set()
    for node in ast.walk(tree):
        if isinstance(node, ast.Import):
            modules.update(alias.name.split(".")[0] for alias in node.names)
        elif isinstance(node, ast.ImportFrom) and node.module:
            modules.add(node.module.split(".")[0])

    detected = sorted(m for m in modules if m and m not in getattr(sys, "stdlib_module_names", set()))
    installed, already_installed, failed = [], [], []
    target = str(Path(install_dir).resolve())
    Path(target).mkdir(parents=True, exist_ok=True)
    _activate_account_packages(target)

    for module in detected:
        package = module_to_distribution.get(module, module.replace("_", "-"))
        try:
            if _account_has_distribution(package, target) or _module_available_for_account(module, target):
                already_installed.append(package)
                continue
            result = install_package(package, target)
            if result.startswith("نصب شد:"):
                installed.append(package)
            else:
                failed.append({"module": module, "package": package, "reason": result})
        except Exception as exc:
            failed.append({"module": module, "package": package, "reason": str(exc)[:180]})

    return json.dumps({"ok": len(failed) == 0, "detected": detected,
                       "installed": installed, "already_installed": already_installed,
                       "missing": [item["package"] for item in failed],
                       "failed": failed}, ensure_ascii=False)

def scan_dependencies(source, install_dir=None):
    """Statically inspect imports and report PyPI package names and install state."""
    import ast
    import importlib.util
    import importlib.metadata

    module_to_distribution = {
        "PIL": "Pillow", "cv2": "opencv-python", "bs4": "beautifulsoup4",
        "yaml": "PyYAML", "sklearn": "scikit-learn", "Crypto": "pycryptodome",
        "dateutil": "python-dateutil", "dotenv": "python-dotenv",
        "telegram": "python-telegram-bot", "yt_dlp": "yt-dlp",
        "aiohttp": "aiohttp", "PIL": "Pillow",
        "requests": "requests", "httpx": "httpx", "yaml": "PyYAML",
        "dateutil": "python-dateutil", "dotenv": "python-dotenv",
        "discord": "discord.py", "cv2": "opencv-python",
        "lxml": "lxml", "orjson": "orjson", "pydantic": "pydantic",
    }
    try:
        tree = ast.parse(source or "")
    except SyntaxError as exc:
        return json.dumps({"ok": False, "error": "خطای نحوی کد: " + str(exc), "packages": []}, ensure_ascii=False)

    modules = set()
    for node in ast.walk(tree):
        if isinstance(node, ast.Import):
            modules.update(alias.name.split(".")[0] for alias in node.names)
        elif isinstance(node, ast.ImportFrom) and node.module:
            modules.add(node.module.split(".")[0])
        elif isinstance(node, ast.Call):
            # Also recognize literal dynamic imports such as importlib.import_module("requests")
            # and __import__("requests"). Computed names cannot be resolved statically.
            func = node.func
            is_dynamic_import = (
                isinstance(func, ast.Name) and func.id == "__import__"
            ) or (
                isinstance(func, ast.Attribute) and func.attr == "import_module"
            )
            if is_dynamic_import and node.args and isinstance(node.args[0], ast.Constant):
                value = node.args[0].value
                if isinstance(value, str) and value and not value.startswith("."):
                    modules.add(value.split(".")[0])

    target = str(Path(install_dir or ".").resolve())
    Path(target).mkdir(parents=True, exist_ok=True)
    _activate_account_packages(target)

    stdlib = getattr(sys, "stdlib_module_names", set())
    packages = []
    seen = set()
    for module in sorted(modules):
        if not module or module in stdlib:
            continue
        package = module_to_distribution.get(module, module.replace("_", "-"))
        normalized = re.sub(r"[-_.]+", "-", package).lower()
        if normalized in seen:
            continue
        seen.add(normalized)
        installed = _account_has_distribution(package, target) or _module_available_for_account(module, target)
        packages.append({"module": module, "name": package, "installed": installed})
    return json.dumps({"ok": True, "packages": packages}, ensure_ascii=False)



def run_custom_file(source, file_path, output_dir, bot_token="", platform="telegram", chat_id=""):
    """Run a template's optional incoming-media handler for one bot account."""
    if not source or not source.strip():
        return "TEXT:برای این ربات هنوز کد اختصاصی ذخیره نشده است."
    os.makedirs(output_dir, exist_ok=True)
    package_dir = os.path.join(output_dir, "python_packages")
    os.makedirs(package_dir, exist_ok=True)
    _activate_account_packages(package_dir)
    _purge_foreign_account_modules(package_dir)
    namespace = {
        "__builtins__": __builtins__, "DOWNLOAD_DIR": output_dir,
        "BOT_TOKEN": bot_token, "BOT_PLATFORM": platform, "CHAT_ID": str(chat_id),
    }
    try:
        exec(compile(source, "<account_bot_script>", "exec"), namespace, namespace)
        handler = namespace.get("handle_file")
        if not callable(handler):
            return "TEXT:این قالب دریافت فایل را پشتیبانی نمی‌کند."
        result = handler(file_path)
        return str(result)[:4000] if result is not None else ""
    except Exception as exc:
        return "TEXT:خطا در پردازش فایل ورودی: " + str(exc)[:400]


def transcribe_translate_audio(wav_path, target_language, output_dir, source_language="fa"):
    """Transcribe a WAV file, translate it, then synthesize a translated MP3."""
    import asyncio, time, hashlib
    import speech_recognition as sr
    from deep_translator import GoogleTranslator
    import edge_tts
    language_map = {
        "fa": "fa-IR-DilaraNeural", "en": "en-US-JennyNeural",
        "de": "de-DE-KatjaNeural", "fr": "fr-FR-DeniseNeural",
        "es": "es-ES-ElviraNeural", "tr": "tr-TR-EmelNeural",
        "ru": "ru-RU-SvetlanaNeural", "ar": "ar-SA-ZariyahNeural",
    }
    target = target_language if target_language in language_map else "fa"
    recognizer = sr.Recognizer()
    with sr.AudioFile(wav_path) as source:
        audio = recognizer.record(source)
    source_codes = {"fa": "fa-IR", "en": "en-US", "de": "de-DE", "fr": "fr-FR", "es": "es-ES", "tr": "tr-TR", "ru": "ru-RU", "ar": "ar-SA"}
    transcript = recognizer.recognize_google(audio, language=source_codes.get(source_language, "fa-IR"))
    translated = GoogleTranslator(source="auto", target=target).translate(transcript)
    if not translated:
        raise RuntimeError("متن ترجمه‌شده خالی است.")
    os.makedirs(output_dir, exist_ok=True)
    digest = hashlib.sha256((translated + str(time.time_ns())).encode()).hexdigest()[:12]
    output = os.path.join(output_dir, "translated_" + digest + ".mp3")
    async def create():
        await edge_tts.Communicate(translated[:3000], language_map[target]).save(output)
    asyncio.run(create())
    return json.dumps({"ok": True, "transcript": transcript[:3000],
                       "translation": translated[:3000], "file": output}, ensure_ascii=False)
