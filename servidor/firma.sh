#!/usr/bin/env bash
# Crea una sola vez la firma de la APK y la enseña para guardarla en GitHub como secreto FIRMA.
# Android solo instala una versión encima de otra si las dos llevan la misma firma: no la pierdas.
# Uso: sudo ./firma.sh [archivo]
set -euo pipefail
file="${1:-/etc/mi-iptv-firma.p12}"
umask 077
if [[ ! -s "$file" ]]; then
  tmp="$(mktemp -d)"
  trap 'rm -rf "$tmp"' EXIT
  openssl req -x509 -newkey rsa:3072 -sha256 -nodes -days 14600 -subj "/CN=Mi IPTV" \
    -keyout "$tmp/clave" -out "$tmp/cert" 2>/dev/null
  openssl pkcs12 -export -name mi-iptv -inkey "$tmp/clave" -in "$tmp/cert" -passout pass:mi-iptv -out "$tmp/firma"
  mv "$tmp/firma" "$file"
fi
echo "Copia todo el texto entre las dos líneas y guárdalo en GitHub como secreto FIRMA. No lo pegues en ningún otro sitio."
echo "-----------------------------------------------"
base64 -w 0 "$file"; echo
echo "-----------------------------------------------"
