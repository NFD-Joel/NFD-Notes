#!/usr/bin/env bash
# Bricht ab, wenn die APK eine Berechtigung enthält, die app.properties nicht erlaubt
# (zum Beispiel, weil eine Bibliothek sie heimlich mitbringt).
# Aufruf: aapt2 dump permissions app.apk | scripts/check-permissions.sh app.properties
set -euo pipefail
props=$1
id=$(sed -n 's/^id=//p' "$props" | tr -d '[:space:]')
allowed=$(sed -n 's/^permissions=//p' "$props" | tr -d '[:space:]' | tr ',' '\n')
found=$(sed -n "s/^uses-permission[^:]*: name='\([^']*\)'.*/\1/p")
bad=0
while IFS= read -r p; do
  [ -n "$p" ] || continue
  # Fügt AndroidX in jede App ein, gilt nur innerhalb der App selbst.
  [ "$p" = "$id.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" ] && continue
  if ! grep -qxF -e "$p" -e "${p#android.permission.}" <<<"$allowed"; then
    echo "::error::Nicht erlaubte Berechtigung: $p"
    bad=1
  fi
done <<<"$found"
[ "$bad" = 0 ] && echo "Berechtigungen in Ordnung"
exit "$bad"
