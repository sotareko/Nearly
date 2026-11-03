#!/usr/bin/env bash
# Nearly (Rave): только шаг 4 — 5 новых огоньков после 30 дней
set -u

REPO_SLUG="sotareko/Nearly"
RAVE="app/src/main/java/com/melnikgames/rave"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

die() { echo "ОШИБКА: $*" >&2; exit 1; }

[ -d .git ] || die "запусти скрипт в корне репозитория (где лежит .git)"
FV="$RAVE/FlameView.kt"
[ -f "$FV" ] || die "нет файла $FV"

replace() {
  local f="$1" a="$2" b="$3" cnt
  cnt=$(grep -cF -- "$a" "$f")
  [ "$cnt" = 1 ] || die "якорь найден $cnt раз в $f: $a"
  awk -v a="$a" -v b="$b" '{ i = index($0, a); if (i) { $0 = substr($0, 1, i-1) b substr($0, i + length(a)) } print }' "$f" > "$f.tmp" && mv "$f.tmp" "$f" || die "не удалось изменить $f"
}

if grep -q "const val MAX_RANK" "$FV"; then
  echo "Огоньки уже обновлены в FlameView.kt, пропускаю"
else
  CLS=$(grep -n "^class FlameView" "$FV" | head -1 | cut -d: -f1)
  [ -n "$CLS" ] || die "не найден class FlameView"
  START=$(awk -v c="$CLS" 'NR>c && $0=="    companion object {" {print NR; exit}' "$FV")
  [ -n "$START" ] || die "не найден companion object в FlameView"
  END=$(awk -v s="$START" 'NR>s && $0=="    }" {print NR; exit}' "$FV")
  [ -n "$END" ] || die "не найден конец companion"
  echo "companion object в FlameView.kt: строки $START–$END"
  sed -n "${START},${END}p" "$FV" | grep -q "OUT = intArrayOf" || die "в этом блоке нет палитры огоньков"
  sed -n "${START},${END}p" "$FV" | grep -q "fun rankOf" || die "в этом блоке нет rankOf"

  cat > "$TMP/companion.kt" <<'EOF'
    companion object {
        const val MAX_RANK = 12
        private val OUT = intArrayOf(
            0xFF7A6A62.toInt(), 0xFFFF7A2A.toInt(), 0xFFFF5A14.toInt(), 0xFFFF4D00.toInt(),
            0xFFE63B0E.toInt(), 0xFFD3201A.toInt(), 0xFFB0123C.toInt(), 0xFFF5A300.toInt(),
            0xFF1F5FD6.toInt(), 0xFF0E9F6E.toInt(), 0xFFD97706.toInt(), 0xFF7C3AED.toInt(), 0xFF4338CA.toInt()
        )
        private val MID = intArrayOf(
            0xFF988679.toInt(), 0xFFFF9E2C.toInt(), 0xFFFFA42B.toInt(), 0xFFFFB02E.toInt(),
            0xFFFF8A1F.toInt(), 0xFFFF7A1A.toInt(), 0xFFFF4A1C.toInt(), 0xFFFFE066.toInt(),
            0xFF4FA3FF.toInt(), 0xFF34D399.toInt(), 0xFFFBBF24.toInt(), 0xFFC026D3.toInt(), 0xFF93C5FD.toInt()
        )
        private val COR = intArrayOf(
            0xFFB9A99B.toInt(), 0xFFFFE27A.toInt(), 0xFFFFE27A.toInt(), 0xFFFFEB8A.toInt(),
            0xFFFFD84D.toInt(), 0xFFFFE97A.toInt(), 0xFFFFD23F.toInt(), 0xFFFFFFFF.toInt(),
            0xFFBFE3FF.toInt(), 0xFFD1FAE5.toInt(), 0xFFFEF3C7.toInt(), 0xFFF5D0FE.toInt(), 0xFFFFFFFF.toInt()
        )
        private val LCORE = intArrayOf(
            0xB3FFFFFF.toInt(), 0xFFFFA62E.toInt(), 0xFFFFA62E.toInt(), 0xFFFF9A1F.toInt(),
            0xFFFF7A1A.toInt(), 0xFFFF5A14.toInt(), 0xFFE0245E.toInt(), 0xFFFFB300.toInt(),
            0xFF3B82F6.toInt(), 0xFF10B981.toInt(), 0xFFF59E0B.toInt(), 0xFFD946EF.toInt(), 0xFFBFDBFE.toInt()
        )
        private val GLOW = intArrayOf(
            0, 0xFFFF6A00.toInt(), 0xFFFF7A1A.toInt(), 0xFFFF8A1A.toInt(),
            0xFFFF5A14.toInt(), 0xFFFF3B14.toInt(), 0xFFFF1F4D.toInt(), 0xFFFFC83D.toInt(),
            0xFF2F80FF.toInt(), 0xFF22C55E.toInt(), 0xFFFBBF24.toInt(), 0xFFC026D3.toInt(), 0xFF60A5FA.toInt()
        )
        private val TEXT = intArrayOf(
            0xFF9A8A7E.toInt(), 0xFFFF7A1A.toInt(), 0xFFFF8A2B.toInt(), 0xFFFF9A1F.toInt(),
            0xFFFF5A14.toInt(), 0xFFFF3B30.toInt(), 0xFFE0245E.toInt(), 0xFFF5B301.toInt(),
            0xFF4FA3FF.toInt(), 0xFF34D399.toInt(), 0xFFFBBF24.toInt(), 0xFFE879F9.toInt(), 0xFF93C5FD.toInt()
        )
        private val SCALE = floatArrayOf(0.80f, 0.62f, 0.74f, 0.84f, 0.90f, 0.94f, 1.00f, 1.00f, 1.00f, 1.02f, 1.04f, 1.06f, 1.08f)
        private val DUR = longArrayOf(0L, 2100L, 1900L, 1700L, 1500L, 1350L, 1200L, 1600L, 1100L, 1000L, 900L, 850L, 800L)
        private val SPARKS = intArrayOf(0, 1, 2, 3, 4, 5, 7, 8, 9, 10, 11, 12, 12)
        fun rankOf(days: Int): Int = when {
            days >= 90 -> 12
            days >= 75 -> 11
            days >= 60 -> 10
            days >= 50 -> 9
            days >= 40 -> 8
            days >= 30 -> 7
            days >= 22 -> 6
            days >= 15 -> 5
            days >= 10 -> 4
            days >= 6 -> 3
            days >= 3 -> 2
            days >= 1 -> 1
            else -> 0
        }
        fun rankColor(rank: Int): Int = TEXT[rank.coerceIn(0, MAX_RANK)]
    }
EOF

  sed -i "${START},${END}d" "$FV" && sed -i "$((START-1))r $TMP/companion.kt" "$FV" || die "не удалось заменить companion"
  replace "$FV" "v.coerceIn(0, 7)" "v.coerceIn(0, MAX_RANK)"
  echo "FlameView.kt обновлён"
fi

RN=$(grep -rlF 'days >= 30 -> "Легенда"' app/src/main/java | head -1)
[ -n "$RN" ] || die "не найдена функция rankName"
if grep -q 'days >= 90 -> "Сверхновая"' "$RN"; then
  echo "Названия рангов уже добавлены, пропускаю"
else
  cat > "$TMP/ranknames.kt" <<'EOF'
        days >= 90 -> "Сверхновая"
        days >= 75 -> "Феникс"
        days >= 60 -> "Солнце"
        days >= 50 -> "Комета"
        days >= 40 -> "Звезда"
EOF
  L=$(grep -nF 'days >= 30 -> "Легенда"' "$RN" | head -1 | cut -d: -f1)
  sed -i "$((L-1))r $TMP/ranknames.kt" "$RN" || die "не удалось добавить названия"
  echo "Названия рангов добавлены в $RN"
fi

echo
echo "Огоньки: 5 новых видов на 40, 50, 60, 75 и 90 днях (названия Звезда, Комета, Солнце, Феникс, Сверхновая)."
echo

BRANCH=$(git rev-parse --abbrev-ref HEAD)
if [ -z "${GH_TOKEN:-}" ]; then
  read -r -s -p "Вставь GitHub токен для $REPO_SLUG: " GH_TOKEN; echo
fi
[ -n "$GH_TOKEN" ] || die "токен пустой"
git add -A
git commit -m "Огоньки: 5 новых видов после 30 дней" || echo "нечего коммитить"
git push "https://x-access-token:${GH_TOKEN}@github.com/${REPO_SLUG}.git" "HEAD:refs/heads/${BRANCH}" \
  && echo "Отправлено в $REPO_SLUG ($BRANCH)." || die "push не удался"