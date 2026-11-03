#!/bin/bash
# Rave: сборка debug-APK на GitHub Actions + .gitignore.
# Запуск из корня проекта:  bash setup_github_build.sh
# Без бэкапов, без python3. Можно запускать повторно: файлы просто перезаписываются.

if [ ! -f "settings.gradle" ] || [ ! -d "app" ]; then
  echo "❌ Запусти скрипт из корня проекта Rave (рядом с settings.gradle)."
  exit 1
fi

echo "▶ Обновляю .gitignore ..."
touch .gitignore
[ -n "$(tail -c1 .gitignore 2>/dev/null)" ] && echo "" >> .gitignore
for line in "local.properties" "*.jks" "*.keystore" "*.apk" "build/" ".gradle/" ".idea/" "captures/" ".externalNativeBuild/"; do
  grep -qxF "$line" .gitignore || echo "$line" >> .gitignore
done

echo "▶ Создаю .github/workflows/build.yml ..."
mkdir -p .github/workflows
cat > .github/workflows/build.yml <<'RAVE_YML_EOF'
name: Build debug APK

on:
  push:
    branches: [main, master]
  workflow_dispatch:

permissions:
  contents: write

jobs:
  build:
    runs-on: ubuntu-latest
    timeout-minutes: 40
    steps:
      - uses: actions/checkout@v4

      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '11'

      - uses: actions/cache@v4
        with:
          path: |
            ~/.gradle/caches
            ~/.gradle/wrapper
          key: gradle-${{ runner.os }}-${{ hashFiles('**/*.gradle', '**/gradle-wrapper.properties') }}
          restore-keys: |
            gradle-${{ runner.os }}-

      - name: Android SDK
        run: |
          yes | sdkmanager --licenses > /dev/null || true
          sdkmanager "platforms;android-34" "build-tools;29.0.2" > /dev/null || true

      - name: Secrets to files
        env:
          GSJ: ${{ secrets.GOOGLE_SERVICES_JSON }}
          ADMIN: ${{ secrets.ADMIN_UID }}
          KS: ${{ secrets.DEBUG_KEYSTORE_B64 }}
        run: |
          if [ -n "$GSJ" ]; then printf '%s' "$GSJ" > app/google-services.json; fi
          {
            echo "sdk.dir=$ANDROID_HOME"
            echo "admin.uid=$ADMIN"
          } > local.properties
          if [ -n "$KS" ]; then
            mkdir -p ~/.android
            printf '%s' "$KS" | base64 -d > ~/.android/debug.keystore
          fi

      - name: Build
        run: |
          set -o pipefail
          if [ ! -f ./gradlew ]; then echo "gradlew не найден: закоммить gradlew и папку gradle/"; exit 1; fi
          chmod +x ./gradlew
          ./gradlew assembleDebug --no-daemon --stacktrace 2>&1 | tee build.log

      - name: Publish APK to branch apk
        if: success()
        env:
          GH: ${{ secrets.GITHUB_TOKEN }}
        run: |
          APK=$(ls app/build/outputs/apk/debug/*.apk | head -1)
          mkdir /tmp/pub
          cp "$APK" /tmp/pub/rave.apk
          cd /tmp/pub
          git init -q -b apk
          git config user.name github-actions
          git config user.email actions@github.com
          git add -f rave.apk
          git commit -q -m "OK $GITHUB_SHA"
          git push -q -f "https://x-access-token:${GH}@github.com/${GITHUB_REPOSITORY}.git" apk

      - name: Publish error log to branch apk
        if: failure()
        env:
          GH: ${{ secrets.GITHUB_TOKEN }}
        run: |
          mkdir /tmp/pub
          cd /tmp/pub
          if [ -f "$GITHUB_WORKSPACE/build.log" ]; then
            tail -n 150 "$GITHUB_WORKSPACE/build.log" > error.txt
          else
            echo "Сборка упала до запуска Gradle. Открой лог во вкладке Actions." > error.txt
          fi
          git init -q -b apk
          git config user.name github-actions
          git config user.email actions@github.com
          git add -f error.txt
          git commit -q -m "FAIL $GITHUB_SHA"
          git push -q -f "https://x-access-token:${GH}@github.com/${GITHUB_REPOSITORY}.git" apk
RAVE_YML_EOF

echo ""
echo "✅ Готово. Что сделано:"
echo "  • .gitignore: local.properties, ключи (*.jks, *.keystore), *.apk, build/, .gradle/ и т.п."
echo "  • .github/workflows/build.yml: на каждый push в main/master собирается debug-APK."
echo "    Готовый APK (или последние 150 строк ошибки, если сборка упала) workflow"
echo "    кладёт в ветку apk — оттуда его забирает ship.sh (нужен только git)."
echo ""
echo "▶ Дальше:"
echo "  1) Создай на GitHub ПРИВАТНЫЙ репозиторий (gradlew и папка gradle/ должны быть в проекте)."
echo "  2) Settings → Secrets and variables → Actions → добавь секреты:"
echo "     • GOOGLE_SERVICES_JSON — весь текст app/google-services.json"
echo "       (если файл лежит в репозитории, секрет не нужен)"
echo "     • ADMIN_UID — твой admin.uid из local.properties"
echo "     • DEBUG_KEYSTORE_B64 — (желательно) debug.keystore в base64, чтобы подпись"
echo "       не менялась между сборками (Google-вход и обновление поверх приложения)."
echo "  3) Дальше работай через:  bash ship.sh \"что изменил\""
