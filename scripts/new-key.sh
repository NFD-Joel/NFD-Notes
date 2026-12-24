#!/usr/bin/env bash
# Erzeugt den Signaturschlüssel einer App und hinterlegt ihn als GitHub Secret.
# Aufruf: scripts/new-key.sh NFD-Joel/MeineApp
set -euo pipefail
repo=${1:?Aufruf: scripts/new-key.sh BENUTZER/REPO}
command -v keytool >/dev/null || { echo "keytool fehlt: sudo apt install default-jre-headless"; exit 1; }
umask 077
dir="$HOME/app-keys"; mkdir -p "$dir"
name=${repo##*/}
jks="$dir/$name.jks"
[ -e "$jks" ] && { echo "$jks gibt es schon, nichts geändert."; exit 1; }
PW=$(openssl rand -hex 24); export PW
printf '%s\n' "$PW" > "$dir/$name.password"
keytool -genkeypair -keystore "$jks" -storetype PKCS12 -alias app -keyalg RSA -keysize 4096 \
  -validity 10000 -dname "CN=$name" -storepass:env PW
if command -v gh >/dev/null && gh auth status >/dev/null 2>&1; then
  base64 < "$jks" | tr -d '\n' | gh secret set KEYSTORE_B64 --repo "$repo"
  printf %s "$PW" | gh secret set KEYSTORE_PASSWORD --repo "$repo"
  echo "Secrets in $repo gesetzt."
else
  echo "gh ist nicht angemeldet. Von Hand unter Settings > Secrets and variables > Actions anlegen:"
  echo "KEYSTORE_PASSWORD:"; echo "$PW"
  echo "KEYSTORE_B64:"; base64 < "$jks" | tr -d '\n'; echo
fi
echo "Jetzt $jks und $dir/$name.password sichern. Ohne sie sind keine Updates mehr möglich."
