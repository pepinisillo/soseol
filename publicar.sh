#!/usr/bin/env bash
# Publica una versión nueva de soseol en GitHub Releases; la app la encuentra y se actualiza sola.
#   ./publicar.sh          sube la versión (1.1 → 1.2)
#   ./publicar.sh 2.0      con el nombre que quieras
# Junta en una sola actualización todo lo que se subió desde la versión anterior.
set -euo pipefail
cd "$(dirname "$0")"

GRADLE=app/build.gradle.kts
[[ -f ~/.config/soseol/firma.properties ]] || { echo "Falta la llave de firma en ~/.config/soseol"; exit 1; }
[[ -z "$(git status --porcelain)" ]] || { echo "Hay cambios sin commit; haz commit antes de publicar."; exit 1; }
[[ "$(git branch --show-current)" == main ]] || { echo "Publica desde main."; exit 1; }

code=$(grep -oP 'versionCode = \K\d+' "$GRADLE")
name=$(grep -oP 'versionName = "\K[^"]+' "$GRADLE")
new_code=$((code + 1))
if [[ $# -ge 1 ]]; then new_name=$1
else IFS=. read -r major minor <<<"$name"; new_name="$major.$((${minor:-0} + 1))"; fi

prev=$(git describe --tags --abbrev=0 --match 'v*' 2>/dev/null || true)
# Qué trae: los títulos de los commits desde la versión anterior, sin «feat:»/«fix:».
if [[ -n "$prev" ]]; then
  notes=$(git log --no-merges --format='%s' "$prev"..HEAD | grep -vE '^(chore|docs|test)(\(.*\))?:' \
    | sed -E 's/^[a-z]+(\([^)]*\))?: *//; s/^./\U&/; s/^/• /' || true)
else notes="• Primera versión para probar."; fi
[[ -n "$notes" ]] || notes="• Arreglos pequeños."

echo "Versión $name ($code) → $new_name ($new_code)"
echo "$notes"

sed -i -E "s/versionCode = $code/versionCode = $new_code/; s/versionName = \"$name\"/versionName = \"$new_name\"/" "$GRADLE"
./gradlew -q assembleRelease
apk="app/build/outputs/apk/release/soseol-$new_code.apk"
cp app/build/outputs/apk/release/app-release.apk "$apk"

git commit -q -am "chore: versión $new_name"
git tag "v$new_name"
git push -q origin main "v$new_name"
gh release create "v$new_name" "$apk" --title "soseol $new_name" --notes "$notes"
echo "Listo: soseol $new_name publicada."
