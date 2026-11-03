#!/bin/sh
# Аватарка в главном меню плавно летит и увеличивается до места в профиле (и обратно при возврате).
# Без бэкапов и без python3. Запускать из корня проекта.

if [ ! -d app/src/main/java/com/melnikgames/rave ]; then
  cd "$(dirname "$0")" 2>/dev/null
fi
SRC=app/src/main/java/com/melnikgames/rave
if [ ! -f "$SRC/ProfileActivity.kt" ] || [ ! -f "$SRC/MainActivity.kt" ]; then
  echo "ОШИБКА: запусти из корня проекта (там, где папка app)."
  exit 1
fi

FAIL=0
check() {
  if grep -q "$2" "$1"; then echo "   ok: $1"; else echo "   !! НЕ УДАЛОСЬ: $1 (искал: $2)"; FAIL=1; fi
}

echo "== 1/3  Главное меню: старт перехода от аватарки =="
if ! grep -q 'nearly_avatar' "$SRC/MainActivity.kt"; then
  sed -i 's|val openProfile = View.OnClickListener { openScreen(Intent(this, ProfileActivity::class.java)) }|val openProfile = View.OnClickListener { b.imgAvatar.transitionName = "nearly_avatar"; startActivity(Intent(this, ProfileActivity::class.java), ActivityOptionsCompat.makeSceneTransitionAnimation(this, b.imgAvatar, "nearly_avatar").toBundle()) }|' "$SRC/MainActivity.kt"
fi
check "$SRC/MainActivity.kt" 'nearly_avatar'

echo "== 2/3  Профиль: приём аватарки и возврат =="
if ! grep -q 'nearly_avatar' "$SRC/ProfileActivity.kt"; then
  CNT=$(grep -c 'val v = content.getChildAt(i)' "$SRC/ProfileActivity.kt")
  if [ "$CNT" != "1" ]; then
    echo "   !! ожидал одну строку 'val v = content.getChildAt(i)' в ProfileActivity.kt, нашёл: $CNT"
    exit 1
  fi
  cat > /tmp/hw_avatar.kt << 'HWKT'
        if (isMine) {
            b.imgAvatar.transitionName = "nearly_avatar"
            val sharedSet = android.transition.TransitionSet()
            sharedSet.addTransition(android.transition.ChangeBounds())
            sharedSet.addTransition(android.transition.ChangeTransform())
            sharedSet.addTransition(android.transition.ChangeClipBounds())
            sharedSet.addTransition(android.transition.ChangeImageTransform())
            sharedSet.duration = 420
            sharedSet.interpolator = android.view.animation.DecelerateInterpolator(1.4f)
            window.sharedElementEnterTransition = sharedSet
            window.sharedElementReturnTransition = sharedSet
            val fadeIn = android.transition.Fade()
            fadeIn.duration = 320
            fadeIn.excludeTarget(android.R.id.statusBarBackground, true)
            fadeIn.excludeTarget(android.R.id.navigationBarBackground, true)
            window.enterTransition = fadeIn
            val fadeOut = android.transition.Fade()
            fadeOut.duration = 280
            fadeOut.excludeTarget(android.R.id.statusBarBackground, true)
            fadeOut.excludeTarget(android.R.id.navigationBarBackground, true)
            window.returnTransition = fadeOut
            window.allowEnterTransitionOverlap = true
            window.allowReturnTransitionOverlap = true
            postponeEnterTransition()
            val avView = b.imgAvatar
            avView.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    avView.viewTreeObserver.removeOnPreDrawListener(this)
                    startPostponedEnterTransition()
                    return true
                }
            })
        }
HWKT
  cat > /tmp/hw_skip.kt << 'HWKT'
                var avHolds = v === b.imgAvatar
                var avParent: android.view.ViewParent? = b.imgAvatar.parent
                while (avParent != null) {
                    if (avParent === v) avHolds = true
                    avParent = avParent.parent
                }
                if (avHolds) continue
HWKT
  # блок с аватаркой не должен съезжать при общей анимации появления
  sed -i '/val v = content.getChildAt(i)/r /tmp/hw_skip.kt' "$SRC/ProfileActivity.kt"
  # настройка перехода после кнопки «назад»
  sed -i '/b.btnBack.setOnClickListener { finish() }/r /tmp/hw_avatar.kt' "$SRC/ProfileActivity.kt"
  sed -i 's|b.btnBack.setOnClickListener { finish() }|b.btnBack.setOnClickListener { finishAfterTransition() }|' "$SRC/ProfileActivity.kt"
  rm -f /tmp/hw_avatar.kt /tmp/hw_skip.kt
fi
check "$SRC/ProfileActivity.kt" 'nearly_avatar'
check "$SRC/ProfileActivity.kt" 'finishAfterTransition'
check "$SRC/ProfileActivity.kt" 'avHolds'

if [ "$FAIL" = "1" ]; then
  echo ""
  echo "Часть правок не применилась. Сборку не запускаю."
  exit 1
fi

echo ""
echo "=============================================="
echo " Что изменилось"
echo "=============================================="
echo "  • Тап по аватарке в главном меню: она плавно перелетает и растёт"
echo "    до своего места в профиле (общий элемент: позиция, размер, обрезка)."
echo "    Остальное содержимое профиля мягко проявляется."
echo "  • Возврат (кнопка «назад» в профиле или жест): аватарка так же"
echo "    уменьшается и возвращается на место в главном меню, профиль гаснет."
echo "  • Блок профиля с аватаркой не прыгает при появлении."
echo " Файлы: MainActivity.kt, ProfileActivity.kt"
echo "=============================================="

echo ""
if [ -d .git ]; then
  echo "== 3/3  Отправляю в GitHub (сборка запустится автоматически) =="
  git add -A
  git commit -m "Avatar shared element transition" >/dev/null 2>&1 && echo "   коммит создан" || echo "   нет изменений для коммита"
  GH_TOKEN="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"
  if git push "https://sotareko:${GH_TOKEN}@github.com/sotareko/Nearly.git" HEAD; then
    echo "   готово: пуш выполнен, GitHub Actions соберёт проект"
  else
    echo "   !! git push не удался. Проверь доступ/ветку и сделай push вручную."
  fi
else
  echo "== 3/3  Папки .git здесь нет: сделай git add/commit/push вручную =="
fi
