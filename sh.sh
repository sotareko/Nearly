#!/bin/sh
# Nearly: главное меню без "нейросетевого" вида + пуш в GitHub (запускает сборку)
# Запуск из корня проекта:  sh calm_menu.sh

GH_USER="sotareko"
GH_REPO="Nearly"
GH_TOKEN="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"

cd "$(dirname "$0")" 2>/dev/null
if [ ! -f app/src/main/res/layout/activity_main.xml ]; then
  echo "Не найден app/src/main/res/layout/activity_main.xml"
  echo "Положи скрипт в корень проекта и запусти снова."
  exit 1
fi

RES=app/src/main/res
L=$RES/layout/activity_main.xml

# ---------- новые цвета ----------
cat > $RES/values/colors_menu.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="nm_bg">#FF131417</color>
    <color name="nm_surface">#FF1C1F24</color>
    <color name="nm_stroke">#FF2C3038</color>
    <color name="nm_text_dim">#FF9CA3AF</color>
    <color name="nm_accent">#FFE2583E</color>
    <color name="nm_graphite">#FF2A2E36</color>
</resources>
EOF

# ---------- новые drawable (только для меню) ----------
cat > $RES/drawable/nm_bg.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="@color/nm_bg" />
</shape>
EOF

cat > $RES/drawable/nm_card_create.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="@color/nm_accent" />
    <corners android:radius="24dp" />
</shape>
EOF

cat > $RES/drawable/nm_card_join.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="@color/nm_graphite" />
    <corners android:radius="24dp" />
</shape>
EOF

cat > $RES/drawable/nm_card_time.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="@color/nm_surface" />
    <corners android:radius="20dp" />
</shape>
EOF

cat > $RES/drawable/nm_chip.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="@color/nm_graphite" />
    <corners android:radius="12dp" />
</shape>
EOF

cat > $RES/drawable/nm_badge.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="@color/nm_accent" />
</shape>
EOF

cat > $RES/drawable/nm_avatar_ring.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="#00000000" />
    <stroke android:width="2dp" android:color="#FF3A3F49" />
</shape>
EOF

# ---------- правки activity_main.xml (один раз) ----------
if grep -q "nm_bg" "$L"; then
  echo "activity_main.xml уже обновлён, пропускаю."
else
  sed -i \
    -e 's|@drawable/bg_gradient_main|@drawable/nm_bg|' \
    -e 's|android:background="@drawable/bg_glow_purple"|android:background="@null" android:visibility="gone"|' \
    -e 's|android:background="@drawable/bg_glow_pink"|android:background="@null" android:visibility="gone"|' \
    -e 's|android:id="@+id/particles"|android:id="@+id/particles" android:visibility="gone"|' \
    -e 's|android:background="@drawable/bg_deco"|android:visibility="gone"|' \
    -e 's|@color/glass_stroke"|@color/nm_stroke"|g' \
    -e 's|@color/glass"|@color/nm_surface"|g' \
    -e 's|@color/purple_light|@color/nm_text_dim|g' \
    -e 's|@drawable/bg_card_create"|@drawable/nm_card_create"|' \
    -e 's|@drawable/bg_card_join"|@drawable/nm_card_join"|' \
    -e 's|@drawable/bg_card_time"|@drawable/nm_card_time"|' \
    -e 's|@drawable/bg_chip"|@drawable/nm_chip"|g' \
    -e 's|@drawable/bg_circle_primary"|@drawable/nm_badge"|g' \
    -e 's|@drawable/bg_avatar_ring"|@drawable/nm_avatar_ring"|' \
    -e 's|<com.melnikgames.rave.NearlyTitleView|<TextView|' \
    -e 's|android:text="❓"|android:text="?"|' \
    "$L"
fi

echo ""
echo "=== Что изменено в главном меню ==="
echo " - фон: плоский тёмно-графитовый вместо фиолетового градиента"
echo " - убраны светящиеся пятна и летающие частицы"
echo " - убраны декоративные блики на карточках"
echo " - карточки: плотные тёмные вместо полупрозрачного стекла"
echo " - 'Создать' — один плоский акцентный цвет, 'Войти' — графитовая"
echo " - вторичный текст, чипы, бейджи, кольцо аватара — нейтральные серые"
echo " - заголовок 'Nearly' — обычный жирный текст без искр и градиента"
echo " - ❓ заменён на ?"
echo ""

# ---------- пуш в GitHub (запускает сборку) ----------
URL="https://x-access-token:${GH_TOKEN}@github.com/${GH_USER}/${GH_REPO}.git"

BRANCH=$(git ls-remote --symref "$URL" HEAD 2>/dev/null | awk '/^ref:/{sub("refs/heads/","",$2);print $2}')
[ -z "$BRANCH" ] && BRANCH=main

if [ ! -d .git ]; then
  git init -q
  git fetch -q "$URL" "$BRANCH" && git reset -q FETCH_HEAD
  git checkout -q -B "$BRANCH" 2>/dev/null
fi

git add -A
if git diff --cached --quiet; then
  echo "Нет изменений для коммита."
else
  git -c user.name="$GH_USER" -c user.email="$GH_USER@users.noreply.github.com" \
    commit -q -m "Calmer main menu design"
fi

if git push "$URL" "HEAD:$BRANCH"; then
  echo "Отправлено в ${GH_USER}/${GH_REPO} (${BRANCH}). Сборка пойдёт на GitHub."
else
  echo "Пуш не удался. Если ветка на GitHub впереди, сделай pull и запусти скрипт снова."
  exit 1
fi
