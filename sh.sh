#!/usr/bin/env bash
# Путь в репозитории: scripts/release.sh   (chmod +x scripts/release.sh)
#
#   ./scripts/release.sh --setup   один раз: ключ подписи и секреты (нужен gh CLI)
#   ./scripts/release.sh           коммит + push + запуск сборки + ожидание + ссылка
#
# Токен берётся из переменной GITHUB_TOKEN (или спросит). В файлы он НЕ пишется.
set -euo pipefail

REPO="sotareko/Nearly"
WORKFLOW="build-apk.yml"
APK_URL="https://github.com/$REPO/raw/apk/rave.apk"
API="https://api.github.com/repos/$REPO"

cd "$(git rev-parse --show-toplevel)"

if [ -z "${GITHUB_TOKEN:-}" ]; then
  read -rsp "GitHub token (repo + workflow): " GITHUB_TOKEN; echo
fi
export GITHUB_TOKEN

auth_header() { printf 'AUTHORIZATION: basic %s' "$(printf 'x-access-token:%s' "$GITHUB_TOKEN" | base64 | tr -d '\n')"; }
gh_api()      { curl -fsS -H "Authorization: Bearer $GITHUB_TOKEN" -H "Accept: application/vnd.github+json" "$@"; }

if [ "${1:-}" = "--setup" ]; then
  command -v gh >/dev/null || { echo "Нужен gh CLI: https://cli.github.com"; exit 1; }
  export GH_TOKEN="$GITHUB_TOKEN"
  KS="$(mktemp -d)/debug.keystore"
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null
  gh secret set DEBUG_KEYSTORE_B64 -R "$REPO" < <(base64 < "$KS" | tr -d '\n')
  [ -f app/google-services.json ] && gh secret set GOOGLE_SERVICES_JSON_B64 -R "$REPO" < <(base64 < app/google-services.json | tr -d '\n') \
    || echo "app/google-services.json не найден — положи его и запусти --setup ещё раз"
  [ -n "${ADMIN_UID:-}" ] && gh secret set ADMIN_UID -R "$REPO" --body "$ADMIN_UID" \
    || echo "ADMIN_UID не задан (export ADMIN_UID=...) — админка в сборке будет недоступна"
  echo; echo "Добавь этот SHA-1 в Firebase (Project settings → твоё Android-приложение):"
  keytool -list -v -keystore "$KS" -storepass android -alias androiddebugkey | grep 'SHA1:'
  exit 0
fi

# google-services.json и ключи не должны попасть в публичный репозиторий
touch .gitignore
for p in "app/google-services.json" "local.properties" "*.keystore" "build/" ".gradle/"; do
  grep -qxF "$p" .gitignore || echo "$p" >> .gitignore
done
git ls-files --error-unmatch app/google-services.json >/dev/null 2>&1 \
  && echo "⚠ app/google-services.json уже в git — лучше убрать: git rm --cached app/google-services.json"

BRANCH="$(git rev-parse --abbrev-ref HEAD)"
git remote get-url origin >/dev/null 2>&1 || git remote add origin "https://github.com/$REPO.git"

git add -A
git diff --cached --quiet || git commit -m "Build $(date +%F\ %H:%M)"
git -c http.extraheader="$(auth_header)" push origin "HEAD:$BRANCH"

prev_id() { gh_api "$API/actions/workflows/$WORKFLOW/runs?event=workflow_dispatch&per_page=1" | grep -m1 '"id"' | tr -dc '0-9' || true; }
PREV="$(prev_id)"; PREV="${PREV:-0}"

gh_api -X POST "$API/actions/workflows/$WORKFLOW/dispatches" -d "{\"ref\":\"$BRANCH\"}"
echo "Сборка запущена на GitHub, жду…"

RUN=""
for _ in $(seq 1 30); do
  sleep 4; RUN="$(prev_id)"
  [ "${RUN:-0}" != "$PREV" ] && [ -n "$RUN" ] && break
done
[ -n "$RUN" ] && [ "$RUN" != "$PREV" ] || { echo "Не вижу новый запуск: https://github.com/$REPO/actions"; exit 1; }
echo "Лог: https://github.com/$REPO/actions/runs/$RUN"

while :; do
  sleep 15
  J="$(gh_api "$API/actions/runs/$RUN")"
  STATUS="$(echo "$J" | grep -m1 '"status"' | cut -d'"' -f4)"
  printf '.'
  [ "$STATUS" = "completed" ] && break
done
echo
CONCL="$(echo "$J" | grep -m1 '"conclusion"' | cut -d'"' -f4)"
if [ "$CONCL" = "success" ]; then echo "✅ Готово: $APK_URL"
else echo "❌ Сборка упала ($CONCL): https://github.com/$REPO/actions/runs/$RUN"; exit 1; fi
