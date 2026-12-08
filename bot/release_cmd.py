"""Команда /release: запускает релизную сборку Nearly в GitHub Actions
и рассылает готовый APK всем, кто писал боту.

Секреты/переменные: GITHUB_TOKEN (из Actions, нужны permissions actions: write),
TG_ADMIN_IDS (id в Telegram через запятую, кому можно /release),
RELEASE_WORKFLOW (имя файла workflow, по умолчанию release.yml),
RELEASE_REF (ветка, по умолчанию основная ветка репозитория).
"""
import calendar
import io
import os
import threading
import time
import traceback
import zipfile

import requests

GH = os.environ.get("GITHUB_TOKEN", "").strip()
REPO = os.environ.get("GITHUB_REPOSITORY", "sotareko/Nearly").strip()
WORKFLOW = os.environ.get("RELEASE_WORKFLOW", "release.yml").strip() or "release.yml"
REF = os.environ.get("RELEASE_REF", "").strip()
ADMINS = {x.strip() for x in os.environ.get("TG_ADMIN_IDS", "").split(",") if x.strip()}
TG_API = "https://api.telegram.org/bot" + os.environ.get("TG_BOT_TOKEN", "").strip()
TG_LIMIT = 49 * 1024 * 1024
BUILD_MINUTES = 45

_lock = threading.Lock()
_known = set()


def log(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


def _gh(method, path, **kw):
    h = {"Authorization": "Bearer " + GH, "Accept": "application/vnd.github+json",
         "X-GitHub-Api-Version": "2022-11-28"}
    h.update(kw.pop("headers", {}))
    url = path if path.startswith("http") else "https://api.github.com/repos/%s%s" % (REPO, path)
    return requests.request(method, url, headers=h, timeout=kw.pop("timeout", 60), **kw)


def _tg(method, **params):
    r = requests.post(TG_API + "/" + method, json=params, timeout=60)
    return r.json()


def _say(chat_id, text):
    try:
        _tg("sendMessage", chat_id=chat_id, text=text, disable_web_page_preview=True)
    except Exception as e:
        log("sendMessage:", e)


def remember(fb, chat):
    """Запоминаем личные чаты, чтобы потом было кому слать сборку."""
    cid = chat.get("id")
    if chat.get("type") != "private" or cid in _known:
        return
    _known.add(cid)
    try:
        fb.put("tgChats/%s" % cid, True)
    except Exception as e:
        log("tgChats:", e)


def _ts(s):
    return calendar.timegm(time.strptime(s, "%Y-%m-%dT%H:%M:%SZ"))


def _find_apk(run_id):
    arts = _gh("GET", "/actions/runs/%s/artifacts" % run_id).json().get("artifacts", [])
    for a in arts:
        if a.get("expired"):
            continue
        r = _gh("GET", a["archive_download_url"], timeout=300)
        if r.status_code != 200:
            continue
        try:
            z = zipfile.ZipFile(io.BytesIO(r.content))
        except Exception:
            continue
        names = [n for n in z.namelist() if n.lower().endswith(".apk")]
        if names:
            names.sort(key=lambda n: ("release" not in n.lower(), len(n)))
            return os.path.basename(names[0]), z.read(names[0])
    rel = _gh("GET", "/releases/latest")
    if rel.status_code == 200:
        for a in rel.json().get("assets", []):
            if a["name"].lower().endswith(".apk"):
                r = _gh("GET", a["url"], headers={"Accept": "application/octet-stream"}, timeout=300)
                if r.status_code == 200:
                    return a["name"], r.content
    return None, None


def _recipients(fb, admin_chat):
    ids = {str(admin_chat)}
    for node in ("tgChats", "tgLinks"):
        try:
            ids.update((fb.get(node, shallow="true") or {}).keys())
        except Exception as e:
            log(node, e)
    return sorted(ids)


def _run(fb, chat_id):
    try:
        ref = REF
        if not ref:
            ref = _gh("GET", "").json().get("default_branch", "main")
        t0 = time.time()
        r = _gh("POST", "/actions/workflows/%s/dispatches" % WORKFLOW, json={"ref": ref})
        if r.status_code != 204:
            hint = ""
            if r.status_code == 404:
                hint = "\nНет workflow %s с триггером workflow_dispatch." % WORKFLOW
            elif r.status_code in (401, 403):
                hint = "\nУ токена нет прав: в workflow нужно permissions: actions: write."
            _say(chat_id, "Не удалось запустить сборку (%d).%s" % (r.status_code, hint))
            return
        _say(chat_id, "Сборка запущена (ветка %s). Это займёт несколько минут." % ref)

        run = None
        for _ in range(24):
            time.sleep(5)
            runs = _gh("GET", "/actions/workflows/%s/runs" % WORKFLOW,
                       params={"event": "workflow_dispatch", "branch": ref, "per_page": 5}).json().get("workflow_runs", [])
            runs = [x for x in runs if _ts(x["created_at"]) >= t0 - 15]
            if runs:
                run = max(runs, key=lambda x: x["created_at"])
                break
        if not run:
            _say(chat_id, "Не нашёл запущенную сборку: %s/actions" % ("https://github.com/" + REPO))
            return

        deadline = time.time() + BUILD_MINUTES * 60
        while time.time() < deadline:
            time.sleep(20)
            run = _gh("GET", "/actions/runs/%s" % run["id"]).json()
            if run.get("status") == "completed":
                break
        else:
            _say(chat_id, "Сборка идёт слишком долго: %s" % run.get("html_url"))
            return
        if run.get("conclusion") != "success":
            _say(chat_id, "Сборка не удалась (%s): %s" % (run.get("conclusion"), run.get("html_url")))
            return

        name, data = _find_apk(run["id"])
        if not data:
            _say(chat_id, "Сборка прошла, но APK не нашёл ни в артефактах, ни в релизе: %s" % run.get("html_url"))
            return
        if len(data) > TG_LIMIT:
            _say(chat_id, "APK весит %d МБ, бот не может отправить больше 50 МБ. Скачать: %s" % (len(data) // 1048576, run.get("html_url")))
            return

        caption = "Nearly: новая сборка (#%s)" % run.get("run_number")
        file_id = None
        ok = bad = 0
        for cid in _recipients(fb, chat_id):
            try:
                if file_id is None:
                    resp = requests.post(TG_API + "/sendDocument", data={"chat_id": cid, "caption": caption},
                                         files={"document": (name, data, "application/vnd.android.package-archive")},
                                         timeout=300).json()
                    if resp.get("ok"):
                        file_id = resp["result"]["document"]["file_id"]
                else:
                    resp = _tg("sendDocument", chat_id=cid, document=file_id, caption=caption)
                if resp.get("ok"):
                    ok += 1
                else:
                    bad += 1
            except Exception as e:
                bad += 1
                log("sendDocument:", e)
            time.sleep(0.06)
        _say(chat_id, "Готово. Отправлено: %d, не дошло: %d." % (ok, bad))
    except Exception as e:
        traceback.print_exc()
        _say(chat_id, "Ошибка релиза: %s" % str(e)[:200])
    finally:
        _lock.release()


def handle(fb, tg_user_id, chat_id):
    if str(tg_user_id) not in ADMINS:
        _say(chat_id, "Эта команда только для владельца.")
        return
    if not GH:
        _say(chat_id, "Нет GITHUB_TOKEN в окружении бота.")
        return
    if not _lock.acquire(blocking=False):
        _say(chat_id, "Сборка уже идёт, дождись её конца.")
        return
    threading.Thread(target=_run, args=(fb, chat_id), daemon=True).start()
