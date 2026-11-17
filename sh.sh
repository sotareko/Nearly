#!/usr/bin/env bash
# Положи в корень проекта (рядом с app/ и build.gradle).
#   bash disable_voice.sh            убрать WebRTC и отключить голосовой чат
#   bash disable_voice.sh --restore  вернуть всё как было
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SRC="$ROOT/app/src/main/java/com/melnikgames/rave"
VOICE="$SRC/Voice.kt"
WATCH="$SRC/WatchVoice.kt"
GRADLE="$ROOT/app/build.gradle"
BAK="$ROOT/.webrtc-backup"
MARK='if (!VoiceConfig.ENABLED) return'

for f in "$VOICE" "$WATCH" "$GRADLE"; do
  [ -f "$f" ] || { echo "Не найден $f — запусти скрипт из корня проекта"; exit 1; }
done

if [ "${1:-}" = "--restore" ]; then
  [ -f "$BAK/Voice.kt" ] || { echo "Нет резервной копии $BAK/Voice.kt"; exit 1; }
  cp "$BAK/Voice.kt" "$VOICE"
  sed -i "/$MARK/d" "$WATCH"
  sed -i "s|// implementation 'org.webrtc:|implementation 'org.webrtc:|" "$GRADLE"
  echo "✅ Голосовой чат и WebRTC возвращены"
  exit 0
fi

# 1. Резервная копия настоящего Voice.kt (только если это ещё не заглушка)
if grep -q 'ENABLED = false' "$VOICE"; then
  echo "Voice.kt уже заглушка — копию не трогаю"
else
  mkdir -p "$BAK"
  cp "$VOICE" "$BAK/Voice.kt"
  echo "Копия: $BAK/Voice.kt"
fi

# 2. Заглушка с тем же API (WatchVoice и VoiceService продолжают компилироваться)
cat > "$VOICE" <<'EOF'
package com.melnikgames.rave

import android.content.Context

/** Голосовой чат временно отключён. Вернуть: bash disable_voice.sh --restore */
object VoiceConfig {
    const val ENABLED = false
    const val MAX_USERS = 6
}

object Voice {
    class Peer(val uid: String) {
        var muted = false
    }

    val peers = LinkedHashMap<String, Peer>()
    var roomId: String? = null
    var joined = false
    var starting = false
    var muted = false
    var speaker = true

    fun addListener(l: () -> Unit) {}
    fun removeListener(l: () -> Unit) {}
    fun isSpeaking(p: Peer): Boolean = false
    fun isMeSpeaking(): Boolean = false
    fun setUiActive(on: Boolean) {}
    fun join(ctx: Context, room: String, uid: String, onError: (String) -> Unit) {
        onError("Голосовой чат временно отключён")
    }
    fun leave() {}
    fun setMuted(m: Boolean) {}
    fun setSpeaker(on: Boolean) {}
}
EOF

# 3. Не показывать кнопку микрофона и панель голоса в комнате
if ! grep -q "$MARK" "$WATCH"; then
  sed -i "s|^\([[:space:]]*\)fun bind() {|&\n\1    $MARK|" "$WATCH"
fi

# 4. Убрать зависимость WebRTC
sed -i "s|^\([[:space:]]*\)implementation 'org.webrtc:|\1// implementation 'org.webrtc:|" "$GRADLE"

echo "✅ Готово. Проверка:"
grep -n 'webrtc' "$GRADLE" || true
grep -n -A1 'fun bind()' "$WATCH" | head -3
grep -rl 'org.webrtc' "$SRC" || echo "импортов org.webrtc в коде не осталось"
