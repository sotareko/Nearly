#!/bin/sh
# 1) Кнопки тем в одну строку одного размера. 2) Переходы между всеми экранами выцветанием.
# Без бэкапов и без python3. Запускать из корня проекта.

if [ ! -d app/src/main/java/com/melnikgames/rave ]; then
  cd "$(dirname "$0")" 2>/dev/null
fi
if [ ! -f app/src/main/java/com/melnikgames/rave/HalloweenTheme.kt ]; then
  echo "ОШИБКА: не нашёл HalloweenTheme.kt. Сначала примени halloween.sh и запусти из корня проекта."
  exit 1
fi

SRC=app/src/main/java/com/melnikgames/rave
RES=app/src/main/res
FAIL=0
check() {
  if grep -q "$2" "$1"; then echo "   ok: $1"; else echo "   !! НЕ УДАЛОСЬ: $1 (искал: $2)"; FAIL=1; fi
}

echo "== 1/3  Кнопки тем: одна строка, одинаковый размер =="
if ! grep -q "fun addRow" "$SRC/HalloweenTheme.kt"; then
cat > /tmp/hw_addrow.kt << 'HWKT'

    private var barRef: WeakReference<LinearLayout>? = null

    /** Кладёт переключатель темы в общую строку: два равных по ширине блока рядом. */
    fun addRow(hero: LinearLayout, row: View, d: Float) {
        val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
        val existing = barRef?.get()
        val bar: LinearLayout = if (existing != null && existing.parent === hero) existing else {
            val nb = LinearLayout(hero.context)
            nb.orientation = LinearLayout.HORIZONTAL
            nb.gravity = android.view.Gravity.CENTER
            hero.addView(
                nb,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, wrap).apply { topMargin = (14f * d).toInt() }
            )
            barRef = WeakReference(nb)
            nb
        }
        val ll = row as? LinearLayout
        ll?.setPadding((12f * d).toInt(), (6f * d).toInt(), (6f * d).toInt(), (6f * d).toInt())
        val lbl = ll?.getChildAt(0) as? TextView
        if (lbl != null) {
            lbl.textSize = 13f
            lbl.maxLines = 1
            lbl.layoutParams = LinearLayout.LayoutParams(0, wrap, 1f).apply { marginEnd = (6f * d).toInt() }
        }
        val first = bar.childCount == 0
        bar.addView(row, LinearLayout.LayoutParams(0, wrap, 1f).apply { if (!first) marginStart = (8f * d).toInt() })
    }
HWKT
  sed -i '/var hw: WeakReference<SwitchCompat>? = null/r /tmp/hw_addrow.kt' "$SRC/HalloweenTheme.kt"
  rm -f /tmp/hw_addrow.kt
fi
sed -i 's|hero.addView(row, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = (8f \* d).toInt() })|ThemeLink.addRow(hero, row, d)|' "$SRC/HalloweenTheme.kt"
sed -i 's|hero.addView(row, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = (14f \* d).toInt() })|ThemeLink.addRow(hero, row, d)|' "$SRC/NewYearTheme.kt"
sed -i 's/  Хеллоуинская тема"/ Хеллоуин"/' "$SRC/HalloweenTheme.kt"
sed -i 's/  Новогодняя тема"/ Новый год"/' "$SRC/NewYearTheme.kt"
check "$SRC/HalloweenTheme.kt" "fun addRow"
check "$SRC/HalloweenTheme.kt" "ThemeLink.addRow(hero, row, d)"
check "$SRC/NewYearTheme.kt" "ThemeLink.addRow(hero, row, d)"

echo "== 2/3  Переходы между экранами: выцветание =="
cat > "$RES/anim/rave_fade_in.xml" << 'HWXML'
<?xml version="1.0" encoding="utf-8"?>
<alpha xmlns:android="http://schemas.android.com/apk/res/android"
    android:duration="280"
    android:fromAlpha="0.0"
    android:interpolator="@android:interpolator/decelerate_quad"
    android:toAlpha="1.0" />
HWXML
cat > "$RES/anim/rave_fade_out.xml" << 'HWXML'
<?xml version="1.0" encoding="utf-8"?>
<alpha xmlns:android="http://schemas.android.com/apk/res/android"
    android:duration="220"
    android:fromAlpha="1.0"
    android:interpolator="@android:interpolator/accelerate_quad"
    android:toAlpha="0.0" />
HWXML
cat > "$RES/values/styles_fade.xml" << 'HWXML'
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="NearlyFadeAnim" parent="@android:style/Animation.Activity">
        <item name="android:activityOpenEnterAnimation">@anim/rave_fade_in</item>
        <item name="android:activityOpenExitAnimation">@anim/rave_fade_out</item>
        <item name="android:activityCloseEnterAnimation">@anim/rave_fade_in</item>
        <item name="android:activityCloseExitAnimation">@anim/rave_fade_out</item>
    </style>
</resources>
HWXML
if ! grep -q "windowAnimationStyle" "$RES/values/themes.xml"; then
  sed -i '/<style name="Theme.Nearly" parent=/a\        <item name="android:windowAnimationStyle">@style/NearlyFadeAnim</item>' "$RES/values/themes.xml"
fi
check "$RES/values/themes.xml" "windowAnimationStyle"

# Все явные переходы в коде (слайды, подъём, анимации админки) -> выцветание
for f in "$SRC"/*.kt; do
  sed -i \
    -e 's/R\.anim\.slide_in_right/R.anim.rave_fade_in/g' \
    -e 's/R\.anim\.slide_in_left/R.anim.rave_fade_in/g' \
    -e 's/R\.anim\.slide_out_left/R.anim.rave_fade_out/g' \
    -e 's/R\.anim\.slide_out_right/R.anim.rave_fade_out/g' \
    -e 's/R\.anim\.slide_up/R.anim.rave_fade_in/g' \
    -e 's/R\.anim\.fade_out/R.anim.rave_fade_out/g' \
    -e 's/R\.anim\.rave_admin_menu_in/R.anim.rave_fade_in/g' \
    -e 's/R\.anim\.rave_admin_menu_out/R.anim.rave_fade_out/g' \
    -e 's/R\.anim\.rave_admin_in/R.anim.rave_fade_in/g' \
    -e 's/R\.anim\.rave_admin_out/R.anim.rave_fade_out/g' \
    "$f"
done

# Переход с общим элементом (карточка видео) -> обычное выцветание
if grep -q "makeSceneTransitionAnimation" "$SRC/MainActivity.kt"; then
  sed -i '/ActivityOptionsCompat.makeSceneTransitionAnimation(/{N;N;s/.*/                val options = ActivityOptionsCompat.makeCustomAnimation(this, R.anim.rave_fade_in, R.anim.rave_fade_out)/}' "$SRC/MainActivity.kt"
fi
if grep -q "makeSceneTransitionAnimation" "$SRC/MainActivity.kt"; then
  echo "   !! не заменил makeSceneTransitionAnimation в MainActivity.kt"
  FAIL=1
else
  echo "   ok: переход карточки видео"
fi
check "$SRC/BaseActivity.kt" "rave_fade_in"

if [ "$FAIL" = "1" ]; then
  echo ""
  echo "Часть правок не применилась. Сборку не запускаю."
  exit 1
fi

echo ""
echo "=============================================="
echo " Что изменилось"
echo "=============================================="
echo "  • Кнопки «❄️ Новый год» и «🎃 Хеллоуин» теперь в одной строке,"
echo "    равной ширины и высоты, на главном экране."
echo "  • Все переходы между экранами теперь плавное выцветание:"
echo "    открытие и закрытие экранов, переход в комнату просмотра,"
echo "    админка, карточка видео. Системная анимация активити по умолчанию"
echo "    для всей темы Nearly тоже заменена на выцветание."
echo " Файлы:"
echo "  + $RES/anim/rave_fade_in.xml, rave_fade_out.xml"
echo "  + $RES/values/styles_fade.xml"
echo "  ~ themes.xml, HalloweenTheme.kt, NewYearTheme.kt, MainActivity.kt,"
echo "    BaseActivity.kt и остальные .kt с анимациями переходов"
echo "=============================================="

echo ""
if [ -d .git ]; then
  echo "== 3/3  Отправляю в GitHub (сборка запустится автоматически) =="
  git add -A
  git commit -m "Theme toggles in one row, fade transitions" >/dev/null 2>&1 && echo "   коммит создан" || echo "   нет изменений для коммита"
  GH_TOKEN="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"
  if git push "https://sotareko:${GH_TOKEN}@github.com/sotareko/Nearly.git" HEAD; then
    echo "   готово: пуш выполнен, GitHub Actions соберёт проект"
  else
    echo "   !! git push не удался. Проверь доступ/ветку и сделай push вручную."
  fi
else
  echo "== 3/3  Папки .git здесь нет: сделай git add/commit/push вручную =="
fi
