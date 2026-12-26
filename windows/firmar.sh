#!/usr/bin/env bash
# Escribe el version.json de un instalador, firmado con la clave del secreto FIRMA (la misma de la APK).
# La app solo instala lo que lleve esta firma (Update.java). Uso: FIRMA=... ./firmar.sh numero archivo.exe
set -euo pipefail
code="$1" name="0.1.$1" sum="$(sha256sum "$2" | cut -d' ' -f1)"
[ -n "${FIRMA:-}" ] || { echo "Falta el secreto FIRMA: la app no aceptaría esta versión" >&2; exit 1; }
dir="$(mktemp -d)"; trap 'rm -rf "$dir"' EXIT
# Admite que se hayan copiado también las líneas de guiones o el texto de alrededor, como en build.yml
printf '%s\n' "$FIRMA" | sed 's/-\{3,\}/\n/g' | sed 's/[[:space:]]//g' | grep -xE '[A-Za-z0-9+/=]+' | tr -d '\n' | base64 -d >"$dir/firma.p12"
openssl pkcs12 -in "$dir/firma.p12" -passin pass:mi-iptv -nocerts -nodes -out "$dir/clave" 2>/dev/null
printf 'lemonade-windows\n%s\n%s\n%s\n' "$code" "$name" "$sum" >"$dir/texto"
sig="$(openssl dgst -sha256 -sign "$dir/clave" "$dir/texto" | base64 | tr -d '\r\n')"
printf '{"code": %s, "name": "%s", "sha256": "%s", "firma": "%s"}\n' "$code" "$name" "$sum" "$sig"
