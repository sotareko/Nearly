#!/usr/bin/env bash
# Nearly: коммит -> push -> сборка APK на GitHub Actions -> прогресс -> rave.apk
set -u

REPO="sotareko/Nearly"
API="https://api.github.com/repos/$REPO"
WF=".github/workflows/build-apk.yml"
OUT="rave.apk"
TIMEOUT=3600

die() { echo; echo "ОШИБКА: $*" >&2; exit 1; }
fmt() { printf '%02d:%02d' $(( $1 / 60 )) $(( $1 % 60 )); }

bar() { # done total label
  local d=$1 t=$2 w=30 p f i s=""
  [ "$t" -gt 0 ] && p=$(( d * 100 / t )) || p=0
  [ "$p" -gt 100 ] && p=100
  f=$(( p * w / 100 ))
  for ((i=0; i<w; i++)); do
    if [ "$i" -lt "$f" ]; then s+="#"; else s+="-"; fi
  done
  printf "\r[%s] %3d%%  %s   " "$s" "$p" "$3"
}

# HTTP-клиент: curl, wget или busybox
if command -v curl >/dev/null 2>&1; then HTTP=curl
elif command -v wget >/dev/null 2>&1; then HTTP=wget
elif command -v busybox >/dev/null 2>&1; then HTTP=busybox
else die "нет curl, wget и busybox. Установи один из них через менеджер пакетов AndroidIDE"
fi
echo "HTTP-клиент: $HTTP"

get() { # url -> stdout
  case $HTTP in
    curl)    curl -s -H "$AUTH" "$1" ;;
    wget)    wget -qO- --header="$AUTH" "$1" ;;
    busybox) busybox wget -qO- --header="$AUTH" "$1" ;;
  esac
}
get_file() { # url out
  case $HTTP in
    curl)    curl -sL -H "$AUTH" -H "Accept: application/vnd.github.raw" "$1" -o "$2" ;;
    wget)    wget -q --header="$AUTH" --header="Accept: application/vnd.github.raw" "$1" -O "$2" ;;
    busybox) busybox wget -q --header="$AUTH" --header="Accept: application/vnd.github.raw" "$1" -O "$2" ;;
  esac
}

[ -d .git ] || die "запусти скрипт в корне репозитория (где .git)"

if [ -z "${GH_TOKEN:-}" ]; then
  read -r -s -p "GitHub токен (scope: repo + workflow): " GH_TOKEN; echo
fi
[ -n "$GH_TOKEN" ] || die "токен пустой"
AUTH="Authorization: Bearer $GH_TOKEN"

BR=$(git rev-parse --abbrev-ref HEAD)
[ "$BR" != "apk" ] || die "нельзя запускать на ветке apk, перейди на main"

T0=$(date +%s)

echo "== 1/4 Workflow"
mkdir -p .github/workflows
if [ ! -f "$WF" ]; then
  cat > "$WF" <<'EOF'
name: build-apk

on:
  push:
    branches-ignore:
      - apk
  workflow_dispatch:

permissions:
  contents: write

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4

      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '11'

      - name: Сборка debug APK
        run: |
          chmod +x gradlew
          ./gradlew assembleDebug --no-daemon

      - name: Публикация в ветку apk
        env:
          GH_TOKEN: ${{ github.token }}
        run: |
          APK="app/build/outputs/apk/debug/app-debug.apk"
          test -f "$APK"
          rm -rf /tmp/apkrepo && mkdir /tmp/apkrepo && cd /tmp/apkrepo
          git init -q
          git remote add origin "https://x-access-token:${GH_TOKEN}@github.com/${GITHUB_REPOSITORY}.git"
          if git ls-remote --exit-code --heads origin apk >/dev/null 2>&1; then
            git fetch -q origin apk && git checkout -q -b apk FETCH_HEAD
          else
            git checkout -q --orphan apk
          fi
          cp "$GITHUB_WORKSPACE/$APK" rave.apk
          git add rave.apk
          git -c user.name="github-actions" -c user.email="actions@github.com" \
            commit -qm "APK build ${GITHUB_SHA}"
          git push -q origin apk
EOF
  echo "Workflow создан: $WF"
else
  echo "Workflow уже есть: $WF"
fi

echo "== 2/4 Коммит и отправка в $BR"
git add -A
git -c user.name="${GIT_AUTHOR_NAME:-dev}" -c user.email="${GIT_AUTHOR_EMAIL:-dev@local}" \
  commit -qm "Сборка APK: обновления" 2>/dev/null || echo "новых изменений нет, отправляю текущий HEAD"
SHA=$(git rev-parse HEAD)
git push -q "https://x-access-token:${GH_TOKEN}@github.com/$REPO.git" "HEAD:refs/heads/$BR" \
  || die "push не удался (проверь токен и scope workflow)"
echo "Отправлено, commit ${SHA:0:7}"

echo "== 3/4 Ожидание запуска"
RUN=""
for _ in $(seq 1 40); do
  RUN=$(get "$API/actions/runs?head_sha=$SHA&per_page=1" \
        | grep -o '"id":[0-9]*' | head -1 | cut -d: -f2)
  [ -n "$RUN" ] && break
  sleep 3
done
if [ -z "$RUN" ]; then
  die "запуск не появился за 2 минуты. Проверь: https://github.com/$REPO/settings/actions (Actions должны быть разрешены) и https://github.com/$REPO/actions"
fi
echo "Запуск #$RUN: https://github.com/$REPO/actions/runs/$RUN"

echo "== 4/4 Сборка"
CO=""
while true; do
  NOW=$(date +%s); EL=$(( NOW - T0 ))
  [ "$EL" -lt "$TIMEOUT" ] || die "таймаут ожидания сборки"

  R=$(get "$API/actions/runs/$RUN")
  ST=$(echo "$R" | grep -o '"status":"[^"]*"' | head -1 | cut -d'"' -f4)
  CO=$(echo "$R" | grep -o '"conclusion":"[^"]*"' | head -1 | cut -d'"' -f4)

  J=$(get "$API/actions/runs/$RUN/jobs")
  TOT=$(echo "$J" | grep -o '"number":[0-9]*' | wc -l)
  DONE=$(echo "$J" | grep -o '"status":"completed"' | wc -l)
  [ "$TOT" -gt 0 ] || TOT=1
  [ "$DONE" -le "$TOT" ] || TOT=$DONE

  LABEL="$ST  $(fmt $EL)"
  if [ "$ST" = completed ]; then
    bar "$TOT" "$TOT" "$LABEL"; echo
    break
  fi
  bar "$DONE" "$TOT" "$LABEL"
  sleep 5
done

DUR=$(( $(date +%s) - T0 ))
echo
if [ "$CO" != "success" ]; then
  echo "РЕЗУЛЬТАТ: НЕУСПЕШНО ❌  статус: ${CO:-неизвестно}  время: $(fmt $DUR)"
  echo "Лог: https://github.com/$REPO/actions/runs/$RUN"
  exit 1
fi
echo "РЕЗУЛЬТАТ: УСПЕШНО ✅  время сборки: $(fmt $DUR)"

echo "Скачивание APK из ветки apk..."
get_file "$API/contents/rave.apk?ref=apk" "$OUT" || die "не удалось скачать"
[ "$(head -c2 "$OUT")" = "PK" ] || die "скачан не APK, проверь ветку apk"
SIZE=$(wc -c < "$OUT")
echo "Готово: ./$OUT ($((SIZE / 1024)) КБ)"
echo "Ссылка: https://github.com/$REPO/raw/apk/rave.apk"