#!/usr/bin/env python3
"""Телеграм-бот: стикеры и видеостикеры из Telegram -> аккаунт в Nearly.

Работает в GitHub Actions (долгий опрос getUpdates), файлы кладёт в S3,
записи о стикерах пишет в Firebase: stickers/<uid>/<id> = {url, ts, anim}.
Секреты: TG_BOT_TOKEN, FIREBASE_SA_JSON, S3_KEY, S3_SECRET.
"""
import hashlib
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import traceback
from concurrent.futures import ThreadPoolExecutor

import requests
import release_cmd

TOKEN = os.environ.get("TG_BOT_TOKEN", "").strip()
SA_JSON = os.environ.get("FIREBASE_SA_JSON", "").strip()
S3_KEY = os.environ.get("S3_KEY", "").strip()
S3_SECRET = os.environ.get("S3_SECRET", "").strip()
RUN_MINUTES = float(os.environ.get("RUN_MINUTES", "345"))

S3_ENDPOINT = "https://s3.twcstorage.ru"
S3_BUCKET = "rave-media-2026"
MEDIA_PREFIX = "https://s3.twcstorage.ru/rave-media-2026/"
MAX_STICKERS = 60
PAGE = 8
ANIM_LIMIT = 1_000_000  # байт на анимированный webp

API = "https://api.telegram.org/bot" + TOKEN
FILE_API = "https://api.telegram.org/file/bot" + TOKEN


def log(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


# ---------------------------------------------------------------- Telegram
def tg(method, _http_timeout=60, **params):
    r = requests.post(API + "/" + method, json=params, timeout=_http_timeout)
    try:
        j = r.json()
    except Exception:
        r.raise_for_status()
        raise
    if not j.get("ok"):
        raise RuntimeError("telegram %s: %s" % (method, j.get("description")))
    return j["result"]


def say(chat_id, text, **kw):
    try:
        return tg("sendMessage", chat_id=chat_id, text=text, **kw)
    except Exception as e:
        log("sendMessage failed:", e)
        return None


# ---------------------------------------------------------------- Firebase
class Firebase:
    def __init__(self, sa_info):
        from google.auth.transport.requests import AuthorizedSession
        from google.oauth2 import service_account

        creds = service_account.Credentials.from_service_account_info(
            sa_info,
            scopes=[
                "https://www.googleapis.com/auth/firebase.database",
                "https://www.googleapis.com/auth/userinfo.email",
            ],
        )
        self.s = AuthorizedSession(creds)
        self.base = self._find_base(sa_info)
        log("база:", self.base)

    @staticmethod
    def _find_base(sa_info):
        env = os.environ.get("FIREBASE_DB_URL", "").strip()
        if env:
            return env.rstrip("/")
        for p in ("app/google-services.json", "google-services.json"):
            try:
                with open(p, encoding="utf-8") as f:
                    url = json.load(f).get("project_info", {}).get("firebase_url")
                if url:
                    return url.rstrip("/")
            except Exception:
                pass
        return "https://%s-default-rtdb.firebaseio.com" % sa_info["project_id"]

    def get(self, path, **params):
        r = self.s.get("%s/%s.json" % (self.base, path), params=params, timeout=30)
        r.raise_for_status()
        return r.json()

    def put(self, path, data):
        r = self.s.put("%s/%s.json" % (self.base, path), data=json.dumps(data), timeout=30)
        r.raise_for_status()

    def delete(self, path):
        r = self.s.delete("%s/%s.json" % (self.base, path), timeout=30)
        r.raise_for_status()


# ---------------------------------------------------------------- S3
_s3 = None


def s3_put(key, body, ctype):
    global _s3
    import boto3
    from botocore.config import Config

    if _s3 is None:
        _s3 = boto3.client(
            "s3",
            endpoint_url=S3_ENDPOINT,
            aws_access_key_id=S3_KEY,
            aws_secret_access_key=S3_SECRET,
            region_name="ru-1",
            config=Config(signature_version="s3v4", s3={"addressing_style": "path"}),
        )
    extra = {"ContentType": ctype, "CacheControl": "public, max-age=31536000"}
    try:
        _s3.put_object(Bucket=S3_BUCKET, Key=key, Body=body, ACL="public-read", **extra)
    except Exception as e:
        log("put с ACL не вышел (%s), пробую без" % str(e)[:120])
        _s3.put_object(Bucket=S3_BUCKET, Key=key, Body=body, **extra)


# ---------------------------------------------------------------- конвертация
def convert_static(data, side=384):
    """Статичный стикер (webp) -> PNG с прозрачностью, до side px."""
    from PIL import Image

    im = Image.open(io.BytesIO(data)).convert("RGBA")
    m = max(im.size)
    if m > side:
        k = side / m
        im = im.resize((max(1, round(im.width * k)), max(1, round(im.height * k))), Image.LANCZOS)
    out = io.BytesIO()
    im.save(out, "PNG", optimize=True)
    return out.getvalue()


def _run(cmd):
    p = subprocess.run(cmd, capture_output=True, timeout=180)
    if p.returncode != 0:
        raise RuntimeError("ffmpeg: " + p.stderr.decode("utf-8", "replace")[-400:])


def convert_video(data):
    """Видеостикер (webm VP9 с прозрачностью) -> анимированный webp + постер png.

    Анимированный webp на Android 9+ играется системным декодером без лагов.
    Подбираем fps и размер так, чтобы файл был не больше ANIM_LIMIT.
    """
    with tempfile.TemporaryDirectory() as d:
        src = os.path.join(d, "in.webm")
        with open(src, "wb") as f:
            f.write(data)
        best = None
        for fps, side, q in ((24, 320, 60), (20, 288, 50), (15, 256, 45), (12, 224, 40), (10, 192, 35)):
            out = os.path.join(d, "o.webp")
            vf = "fps=%d,scale=%d:%d:force_original_aspect_ratio=decrease:flags=lanczos,format=rgba" % (fps, side, side)
            base = ["ffmpeg", "-y", "-loglevel", "error", "-c:v", "libvpx-vp9", "-i", src, "-vf", vf, "-an"]
            enc = ["-lossless", "0", "-q:v", str(q), "-compression_level", "5", "-loop", "0", "-f", "webp", out]
            try:
                _run(base + ["-c:v", "libwebp_anim"] + enc)
            except RuntimeError:
                _run(base + ["-c:v", "libwebp"] + enc)
            with open(out, "rb") as f:
                webp = f.read()
            best = webp
            log("видео: fps=%d side=%d q=%d -> %d КБ" % (fps, side, q, len(webp) // 1024))
            if len(webp) <= ANIM_LIMIT:
                break
        if best is None or len(best) > 2 * ANIM_LIMIT:
            raise RuntimeError("видеостикер слишком тяжёлый")
        poster = os.path.join(d, "p.png")
        _run([
            "ffmpeg", "-y", "-loglevel", "error", "-c:v", "libvpx-vp9", "-i", src,
            "-frames:v", "1",
            "-vf", "scale=256:256:force_original_aspect_ratio=decrease:flags=lanczos,format=rgba",
            poster,
        ])
        with open(poster, "rb") as f:
            png = f.read()
        return best, png


# ---------------------------------------------------------------- аккаунты Nearly
_accounts = {"t": 0.0, "list": []}


def accounts(fb, force=False):
    if not force and time.time() - _accounts["t"] < 120 and _accounts["list"]:
        return _accounts["list"]
    uids = list((fb.get("profiles", shallow="true") or {}).keys())

    def name_of(uid):
        try:
            n = fb.get("profiles/%s/name" % uid)
            return uid, (n if isinstance(n, str) and n else "(без имени)")
        except Exception:
            return uid, "(без имени)"

    with ThreadPoolExecutor(8) as ex:
        res = list(ex.map(name_of, uids))
    res.sort(key=lambda x: x[1].lower())
    counts = {}
    for _, n in res:
        counts[n.lower()] = counts.get(n.lower(), 0) + 1
    out = []
    for uid, n in res:
        label = n if counts[n.lower()] == 1 else "%s · %s" % (n, uid[:4])
        out.append((uid, n, label))
    _accounts.update(t=time.time(), list=out)
    return out


# ---------------------------------------------------------------- логика бота
pending = {}   # chat_id -> [sticker, ...] ждут выбора аккаунта
picking = {}   # chat_id -> {"q": фильтр}


def link_get(fb, tg_id):
    try:
        v = fb.get("tgLinks/%s" % tg_id)
        return v if isinstance(v, dict) and v.get("uid") else None
    except Exception:
        return None


def show_picker(fb, chat_id, page=0, query="", edit_id=None):
    accs = accounts(fb)
    q = query.strip().lower()
    if q:
        accs = [a for a in accs if q in a[2].lower()]
    picking[chat_id] = {"q": query}
    if not accs:
        say(chat_id, "Никого не нашёл по «%s». Напиши часть имени ещё раз." % query)
        return
    pages = (len(accs) + PAGE - 1) // PAGE
    page = max(0, min(page, pages - 1))
    rows = [[{"text": label[:60], "callback_data": "p:" + uid}] for uid, _, label in accs[page * PAGE:(page + 1) * PAGE]]
    if pages > 1:
        nav = []
        if page > 0:
            nav.append({"text": "◀", "callback_data": "n:%d" % (page - 1)})
        nav.append({"text": "%d/%d" % (page + 1, pages), "callback_data": "n:%d" % page})
        if page < pages - 1:
            nav.append({"text": "▶", "callback_data": "n:%d" % (page + 1)})
        rows.append(nav)
    text = "Выбери свой аккаунт в Nearly.\nМожно написать часть имени, чтобы найти быстрее."
    markup = {"inline_keyboard": rows}
    if edit_id:
        try:
            tg("editMessageText", chat_id=chat_id, message_id=edit_id, text=text, reply_markup=markup)
            return
        except Exception:
            pass
    say(chat_id, text, reply_markup=markup)


def add_sticker(fb, chat_id, uid, name, st):
    fu = re.sub(r"[^A-Za-z0-9_-]", "", st.get("file_unique_id", "")) or hashlib.sha1(st["file_id"].encode()).hexdigest()[:16]
    is_video = bool(st.get("is_video"))
    try:
        have = fb.get("stickers/%s" % uid, shallow="true") or {}
        if len(have) >= MAX_STICKERS:
            say(chat_id, "В аккаунте «%s» уже %d стикеров, это максимум. Удали лишние в приложении." % (name, MAX_STICKERS))
            return
        info = tg("getFile", file_id=st["file_id"])
        data = requests.get(FILE_API + "/" + info["file_path"], timeout=60).content
        if is_video:
            webp, png = convert_video(data)
            key = "sa/%s.webp" % fu
            s3_put(key, webp, "image/webp")
            s3_put("sa/%s.png" % fu, png, "image/png")
        else:
            key = "st/%s.png" % fu
            s3_put(key, convert_static(data), "image/png")
        url = MEDIA_PREFIX + key
        sid = hashlib.sha1(url.encode("utf-8")).hexdigest()[:20]
        if sid in have:
            say(chat_id, "Этот стикер уже есть в аккаунте «%s»." % name)
            return
        fb.put("stickers/%s/%s" % (uid, sid), {"url": url, "ts": {".sv": "timestamp"}, "anim": is_video})
        say(chat_id, "Добавлено в «%s» ✅%s" % (name, " (видеостикер)" if is_video else ""))
    except Exception as e:
        traceback.print_exc()
        say(chat_id, "Не получилось добавить: %s" % str(e)[:200])


def flush_pending(fb, chat_id, uid, name):
    items = pending.pop(chat_id, [])
    for st in items:
        add_sticker(fb, chat_id, uid, name, st)
    return len(items)


def on_message(fb, m):
    chat_id = m["chat"]["id"]
    uid_tg = (m.get("from") or {}).get("id", chat_id)
    text = (m.get("text") or "").strip()
    st = m.get("sticker")
    release_cmd.remember(fb, m["chat"])
    if text.startswith("/release"):
        release_cmd.handle(fb, uid_tg, chat_id)
        return
    if st:
        if st.get("is_animated"):
            say(chat_id, "Анимированные стикеры (.tgs) пока не поддерживаются. Обычные и видеостикеры подходят.")
            return
        link = link_get(fb, uid_tg)
        if link:
            add_sticker(fb, chat_id, link["uid"], link.get("name", "?"), st)
        else:
            pending.setdefault(chat_id, []).append(st)
            if len(pending[chat_id]) == 1:
                show_picker(fb, chat_id)
        return
    if text.startswith("/account") or text.startswith("/change"):
        try:
            fb.delete("tgLinks/%s" % uid_tg)
        except Exception:
            pass
        show_picker(fb, chat_id)
        return
    if text.startswith("/start") or text.startswith("/help"):
        say(chat_id, "Привет! Пришли мне стикер или видеостикер, и я добавлю его в твой аккаунт в Nearly.\n"
                     "Сменить аккаунт: /account")
        return
    if text and chat_id in picking:
        show_picker(fb, chat_id, 0, text)
        return
    if text:
        say(chat_id, "Пришли стикер. Сменить аккаунт: /account")


def on_callback(fb, cb):
    chat_id = cb["message"]["chat"]["id"]
    msg_id = cb["message"]["message_id"]
    uid_tg = cb["from"]["id"]
    data = cb.get("data", "")
    try:
        tg("answerCallbackQuery", callback_query_id=cb["id"])
    except Exception:
        pass
    if data.startswith("n:"):
        q = picking.get(chat_id, {}).get("q", "")
        show_picker(fb, chat_id, int(data[2:] or 0), q, edit_id=msg_id)
        return
    if data.startswith("p:"):
        uid = data[2:]
        name = next((a[1] for a in accounts(fb) if a[0] == uid), None)
        if name is None:
            say(chat_id, "Такого аккаунта уже нет. Нажми /account.")
            return
        fb.put("tgLinks/%s" % uid_tg, {"uid": uid, "name": name})
        picking.pop(chat_id, None)
        try:
            tg("editMessageText", chat_id=chat_id, message_id=msg_id, text="Аккаунт: %s" % name)
        except Exception:
            pass
        n = flush_pending(fb, chat_id, uid, name)
        if n == 0:
            say(chat_id, "Готово, теперь присылай стикеры.")


def main():
    if not (TOKEN and SA_JSON and S3_KEY and S3_SECRET):
        miss = [k for k, v in (("TG_BOT_TOKEN", TOKEN), ("FIREBASE_SA_JSON", SA_JSON), ("S3_KEY", S3_KEY), ("S3_SECRET", S3_SECRET)) if not v]
        log("не заданы секреты:", ", ".join(miss))
        sys.exit(1)
    fb = Firebase(json.loads(SA_JSON))
    try:
        tg("deleteWebhook")
    except Exception as e:
        log("deleteWebhook:", e)
    me = tg("getMe")
    log("бот @%s запущен на %.0f мин" % (me.get("username"), RUN_MINUTES))
    deadline = time.time() + RUN_MINUTES * 60
    offset = None
    while time.time() < deadline:
        try:
            wait = int(max(1, min(50, deadline - time.time())))
            params = {"timeout": wait, "allowed_updates": ["message", "callback_query"]}
            if offset is not None:
                params["offset"] = offset
            ups = tg("getUpdates", _http_timeout=wait + 15, **params)
        except Exception as e:
            log("getUpdates:", e)
            time.sleep(3)
            continue
        for u in ups:
            offset = u["update_id"] + 1
            try:
                if "message" in u:
                    on_message(fb, u["message"])
                elif "callback_query" in u:
                    on_callback(fb, u["callback_query"])
            except Exception:
                traceback.print_exc()
    if offset is not None:  # подтверждаем обработанное, чтобы следующий запуск не повторил его
        try:
            tg("getUpdates", offset=offset, timeout=0, limit=1)
        except Exception:
            pass
    log("время вышло, следующий запуск подхватит")


if __name__ == "__main__":
    main()
