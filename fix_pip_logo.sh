#!/usr/bin/env bash
# Rave: убирает белую плашку с логотипом при входе в PiP (видео сразу).
# Запускать ПОСЛЕ add_pip.sh. Без бэкапов, без python3.
# Запуск из корня проекта:  bash fix_pip_logo.sh

set -e

ROOT="${1:-$(pwd)}"
if [ ! -f "$ROOT/app/src/main/AndroidManifest.xml" ]; then
  D="$(cd "$(dirname "$0")" 2>/dev/null && pwd)"
  if [ -f "$D/app/src/main/AndroidManifest.xml" ]; then
    ROOT="$D"
  else
    echo "ОШИБКА: запусти скрипт из корня проекта."
    exit 1
  fi
fi

SRC="$ROOT/app/src/main/java/com/melnikgames/rave"
WA="$SRC/WatchActivity.kt"
PH="$SRC/PipHelper.kt"

if [ ! -f "$WA" ] || [ ! -f "$PH" ]; then
  echo "ОШИБКА: нет WatchActivity.kt или PipHelper.kt. Сначала запусти add_pip.sh."
  exit 1
fi
if ! grep -q 'PIP BEGIN' "$WA"; then
  echo "ОШИБКА: в WatchActivity нет PiP-блока. Сначала запусти add_pip.sh."
  exit 1
fi

sedi() {
  f="$1"; shift
  sed "$@" "$f" > "$f.tmp" && cat "$f.tmp" > "$f" && rm -f "$f.tmp"
}

if grep -q 'androidx.media3' "$SRC"/*.kt; then
  PLAYER="androidx.media3.common.Player"
else
  PLAYER="com.google.android.exoplayer2.Player"
fi

# ---------- 1. PipHelper: sourceRectHint ----------
echo "[1/2] PipHelper.kt"
if ! grep -q 'hint: android.graphics.Rect' "$PH"; then
  sedi "$PH" 's/fun buildParams(ctx: Context, player: Player?): PictureInPictureParams {/fun buildParams(ctx: Context, player: Player?, hint: android.graphics.Rect? = null): PictureInPictureParams {/'
  sedi "$PH" 's/val b = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))/&\n        if (hint != null) {\n            try {\n                b.setSourceRectHint(hint)\n            } catch (e: Exception) {\n            }\n        }/'
  sedi "$PH" 's/fun enter(activity: Activity, player: Player?): Boolean {/fun enter(activity: Activity, player: Player?, hint: android.graphics.Rect? = null): Boolean {/'
  sedi "$PH" 's/activity.enterPictureInPictureMode(buildParams(activity, player))/activity.enterPictureInPictureMode(buildParams(activity, player, hint))/'
fi
if ! grep -q 'setSourceRectHint' "$PH" || ! grep -q 'buildParams(activity, player, hint)' "$PH"; then
  echo "ОШИБКА: не удалось пропатчить PipHelper.kt (файл отличается от ожидаемого)."
  exit 1
fi

# ---------- 2. WatchActivity: новый PiP-блок ----------
echo "[2/2] WatchActivity.kt"
sedi "$WA" '/\/\/ ==== PIP BEGIN ====/,/\/\/ ==== PIP END ====/d'

HAS_ULH=0
if grep -q 'fun onUserLeaveHint' "$WA"; then HAS_ULH=1; fi

BLK="$ROOT/.pip_block.tmp"
cat > "$BLK" << 'EOF'
    // ==== PIP BEGIN ====
    private var pipLastPlaying: Boolean? = null
    private var pipLastRect: android.graphics.Rect? = null
    private var pipOrigBg: android.graphics.drawable.Drawable? = null
    private var pipBgSet = false
    private val pipHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val pipSavedVis = HashMap<String, Int>()
    private var pipSavedH = Int.MIN_VALUE
    private var pipSavedW = 0f
    private val pipHideNames = arrayOf(
        "topBar", "panelControls", "chatArea", "btnFullscreen", "txtSyncStatus", "tickerLayer"
    )

    private val pipTick = object : Runnable {
        override fun run() {
            pipTickRun()
            pipHandler.postDelayed(this, 1000L)
        }
    }

    private val pipObserver = androidx.lifecycle.LifecycleEventObserver { _, event ->
        when (event) {
            androidx.lifecycle.Lifecycle.Event.ON_START -> {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                    PipHelper.isSupported(this)
                ) {
                    PipHelper.registerActionsReceiver(this) { cmd ->
                        PipHelper.applyCommand(pipPlayer(), cmd)
                        pipLastPlaying = null
                        pipUpdateParams()
                    }
                    pipHandler.removeCallbacks(pipTick)
                    pipHandler.post(pipTick)
                }
            }
            androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> {
                // чёрный фон окна — чтобы при сворачивании не мелькала белая плашка
                if (PipHelper.isSupported(this)) pipBlackBg(true)
            }
            androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                pipBlackBg(false)
            }
            androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                pipHandler.removeCallbacks(pipTick)
            }
            androidx.lifecycle.Lifecycle.Event.ON_DESTROY -> {
                pipHandler.removeCallbacks(pipTick)
                PipHelper.unregisterActionsReceiver(this)
            }
            else -> {
            }
        }
    }

    init {
        lifecycle.addObserver(pipObserver)
    }

    private fun pipBlackBg(on: Boolean) {
        try {
            if (on) {
                if (!pipBgSet) {
                    pipOrigBg = window.decorView.background
                    pipBgSet = true
                }
                window.setBackgroundDrawable(
                    android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK)
                )
            } else if (pipBgSet) {
                window.setBackgroundDrawable(pipOrigBg)
                pipBgSet = false
                pipOrigBg = null
            }
        } catch (e: Exception) {
        }
    }

    private fun pipPlayer(): __PLAYER__? = try {
        player
    } catch (e: Throwable) {
        null
    }

    /** Область видео на экране (16:9 по центру плеера) — от неё система анимирует вход в PiP. */
    private fun pipRect(): android.graphics.Rect? {
        return try {
            val v = pipView("playerView") ?: pipView("playerContainer") ?: return null
            val r = android.graphics.Rect()
            if (!v.getGlobalVisibleRect(r)) return null
            if (r.width() <= 0 || r.height() <= 0) return null
            var w = r.width()
            var h = w * 9 / 16
            if (h > r.height()) {
                h = r.height()
                w = h * 16 / 9
            }
            val cx = r.centerX()
            val cy = r.centerY()
            android.graphics.Rect(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        } catch (e: Exception) {
            null
        }
    }

    private fun pipTickRun() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
        val playing = PipHelper.isPlaying(pipPlayer())
        val rect = if (isInPictureInPictureMode) pipLastRect else pipRect()
        if (pipLastPlaying != playing || rect != pipLastRect) {
            pipLastPlaying = playing
            pipLastRect = rect
            pipUpdateParams()
        }
    }

    private fun pipUpdateParams() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
        if (!PipHelper.isSupported(this)) return
        try {
            val rect = if (isInPictureInPictureMode) null else pipRect()
            setPictureInPictureParams(PipHelper.buildParams(this, pipPlayer(), rect))
        } catch (e: Exception) {
        }
    }

    /** Войти в PiP (Home / уход из приложения / вручную). */
    fun pipEnter() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
        if (!PipHelper.isSupported(this)) return
        if (isFinishing || isDestroyed) return
        if (isInPictureInPictureMode) return
        //__PICK__
        val p = pipPlayer() ?: return
        if (p.playbackState == __PLAYER__.STATE_IDLE) return
        val hint = pipRect()
        pipBlackBg(true)
        PipHelper.enter(this, p, hint)
    }

    private fun pipSnake(name: String): String {
        val sb = StringBuilder()
        for (c in name) {
            if (c.isUpperCase()) {
                sb.append('_')
                sb.append(Character.toLowerCase(c))
            } else {
                sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun pipView(name: String): android.view.View? {
        var id = resources.getIdentifier(name, "id", packageName)
        if (id == 0) id = resources.getIdentifier(pipSnake(name), "id", packageName)
        return if (id == 0) null else findViewById(id)
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            // в PiP оставляем только видео
            if (pipSavedVis.isEmpty()) {
                for (n in pipHideNames) {
                    val v = pipView(n) ?: continue
                    pipSavedVis[n] = v.visibility
                    v.visibility = android.view.View.GONE
                }
            }
            val pc = pipView("playerContainer")
            if (pc != null && pipSavedH == Int.MIN_VALUE) {
                val lp = pc.layoutParams
                if (lp != null) {
                    pipSavedH = lp.height
                    if (lp is android.widget.LinearLayout.LayoutParams) {
                        pipSavedW = lp.weight
                        lp.weight = 0f
                    }
                    lp.height = android.view.ViewGroup.LayoutParams.MATCH_PARENT
                    pc.layoutParams = lp
                }
            }
            try {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                val f = currentFocus
                if (f != null) imm.hideSoftInputFromWindow(f.windowToken, 0)
            } catch (e: Exception) {
            }
        } else {
            // вышли из PiP — вернуть всё как было
            for ((n, vis) in pipSavedVis) {
                pipView(n)?.visibility = vis
            }
            pipSavedVis.clear()
            val pc = pipView("playerContainer")
            if (pc != null && pipSavedH != Int.MIN_VALUE) {
                val lp = pc.layoutParams
                if (lp != null) {
                    lp.height = pipSavedH
                    if (lp is android.widget.LinearLayout.LayoutParams) lp.weight = pipSavedW
                    pc.layoutParams = lp
                }
            }
            pipSavedH = Int.MIN_VALUE
            pipSavedW = 0f
            pipLastPlaying = null
            pipLastRect = null
            pipBlackBg(false)
        }
    }
EOF

if [ "$HAS_ULH" = "0" ]; then
cat >> "$BLK" << 'EOF'

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        pipEnter()
    }
EOF
fi

cat >> "$BLK" << 'EOF'
    // ==== PIP END ====
EOF

sedi "$BLK" "s#__PLAYER__#$PLAYER#g"
if grep -q 'pickingPhoto' "$WA"; then
  sedi "$BLK" 's#//__PICK__#if (pickingPhoto) return#'
else
  sedi "$BLK" '/\/\/__PICK__/d'
fi

START=$(grep -n 'class WatchActivity' "$WA" | head -1 | cut -d: -f1)
if [ -z "$START" ]; then
  echo "ОШИБКА: не найден class WatchActivity"
  rm -f "$BLK"
  exit 1
fi
LAST=$(awk -v s="$START" 'NR>s && /^}/ {print NR; exit}' "$WA")
if [ -z "$LAST" ]; then
  echo "ОШИБКА: не найдена закрывающая } класса WatchActivity"
  rm -f "$BLK"
  exit 1
fi
head -n $((LAST - 1)) "$WA" > "$WA.tmp"
cat "$BLK" >> "$WA.tmp"
tail -n +"$LAST" "$WA" >> "$WA.tmp"
cat "$WA.tmp" > "$WA"
rm -f "$WA.tmp" "$BLK"

echo
echo "Готово. Пересобери проект в AndroidIDE."
