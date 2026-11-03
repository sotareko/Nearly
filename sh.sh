#!/bin/bash
# Rave: отправить изменения на GitHub, дождаться сборки и забрать APK.
# Запуск из корня проекта:  bash ship.sh "что изменил"
# Нужен только git. Без бэкапов, без python3.

if [ ! -f "settings.gradle" ] || [ ! -d "app" ]; then
  echo "❌ Запусти из корня проекта Rave (рядом с settings.gradle)."
  exit 1
fi
command -v git >/dev/null 2>&1 || { echo "❌ Нет git."; exit 1; }

CONF="$HOME/.rave_ship"
if [ -f "$CONF" ]; then . "$CONF"; fi
if [ -z "$GH_REPO" ] || [ -z "$GH_TOKEN" ]; then
  echo "Первая настройка (сохраню в $CONF, вне проекта)."
  printf "Репозиторий (владелец/название, например ivan/rave): "
  read -r GH_REPO
  printf "GitHub-токен (classic, права repo): "
  read -r GH_TOKEN
  printf 'GH_REPO="%s"\nGH_TOKEN="%s"\n' "$GH_REPO" "$GH_TOKEN" > "$CONF"
  chmod 600 "$CONF"
fi

URL="https://x-access-token:$GH_TOKEN@github.com/$GH_REPO.git"
OUT="/storage/emulated/0/Download/rave_apk"
TMP="$HOME/.rave_ship_tmp"

[ -d .git ] || { git init -q && git checkout -q -b main; }
[ -n "$(git config user.name)" ] || git config user.name "rave"
[ -n "$(git config user.email)" ] || git config user.email "rave@local"

echo "▶ Коммит ..."
git add -A
git commit -q -m "${1:-update}" || echo "  (новых изменений нет, собираю текущую версию)"
BRANCH=$(git rev-parse --abbrev-ref HEAD)
SHA=$(git rev-parse HEAD)
case "$BRANCH" in
  main|master) ;;
  *) echo "⚠ Ветка $BRANCH: сборка запускается только для main/master." ;;
esac

OLD=$(git ls-remote "$URL" refs/heads/apk 2>/dev/null | cut -f1)

echo "▶ Push на GitHub ..."
PUSHOUT=$(git push -q "$URL" "HEAD:refs/heads/$BRANCH" 2>&1)
if [ $? -ne 0 ]; then
  echo "${PUSHOUT//$GH_TOKEN/***}"
  echo "❌ Push не удался. Проверь репозиторий и токен в $CONF."
  exit 1
fi

echo "▶ Сборка идёт на GitHub (обычно 3–5 минут), жду ..."
echo "  https://github.com/$GH_REPO/actions"
for i in $(seq 1 160); do
  sleep 15
  NEW=$(git ls-remote "$URL" refs/heads/apk 2>/dev/null | cut -f1)
  [ -z "$NEW" ] && continue
  [ "$NEW" = "$OLD" ] && continue
  rm -rf "$TMP"
  git init -q --bare "$TMP"
  git --git-dir="$TMP" fetch -q "$URL" "+refs/heads/apk:refs/heads/apk" 2>/dev/null || { OLD="$NEW"; continue; }
  MSG=$(git --git-dir="$TMP" log -1 --format=%s apk)
  case "$MSG" in
    "OK $SHA")
      mkdir -p "$OUT" || { echo "❌ Нет доступа к $OUT (дай AndroidIDE доступ к памяти)."; rm -rf "$TMP"; exit 1; }
      git --git-dir="$TMP" show apk:rave.apk > "$OUT/rave.apk"
      rm -rf "$TMP"
      echo ""
      echo "✅ Готово! APK: $OUT/rave.apk"
      echo "   Открой его в «Файлах» (Download/rave_apk) и нажми «Установить»."
      exit 0
      ;;
    "FAIL $SHA")
      mkdir -p "$OUT"
      git --git-dir="$TMP" show apk:error.txt > "$OUT/error.txt"
      rm -rf "$TMP"
      echo ""
      echo "❌ Сборка не прошла. Последние строки лога:"
      echo "----------------------------------------"
      tail -n 60 "$OUT/error.txt"
      echo "----------------------------------------"
      echo "Полный текст (150 строк): $OUT/error.txt — скопируй и пришли мне."
      exit 1
      ;;
    *)
      OLD="$NEW"
      ;;
  esac
done
rm -rf "$TMP"
echo "❌ Сборка не завершилась за 40 минут. Открой вкладку Actions: https://github.com/$GH_REPO/actions"
exit 1
