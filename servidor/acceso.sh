#!/usr/bin/env bash
# Da al servidor acceso de solo lectura al repositorio privado, para traer versiones y para "git pull".
# Uso: sudo ./acceso.sh            pide la clave, la guarda y la comprueba
#      sudo ./acceso.sh comprobar  solo comprueba la que ya hay
set -euo pipefail

[[ $EUID -eq 0 ]] || { echo "Ejecútalo con sudo"; exit 1; }
file=/etc/mi-iptv-github
url=https://github.com/javiermrtinez-ux/iptv-firetv
repo="$(cd "$(dirname "$0")/.." && pwd)"
grep -q comprobar /opt/mi-iptv/apk.py 2>/dev/null || { echo "Antes, actualiza el servidor: sudo servidor/instalar.sh tv.dutifri.com"; exit 1; }

if [[ "${1:-}" != comprobar ]]; then
  read -rsp "Pega la clave de GitHub (no se ve al pegarla) y pulsa Intro: " key; echo
  key="${key//[[:space:]]/}"
  [[ "$key" =~ ^github_pat_[A-Za-z0-9_]{20,}$ ]] || { echo "Eso no es una clave de acceso detallado (empiezan por github_pat_). No he cambiado nada."; exit 1; }
  tmp="$(mktemp "$file.XXXXXX")"
  trap 'rm -f "$tmp"' EXIT
  printf '%s\n' "$key" >"$tmp"
  chown root:mi-iptv-apk "$tmp"; chmod 640 "$tmp"
  mv "$tmp" "$file"
  # "git pull" lee la clave del mismo archivo; se guarda cómo leerla, no la clave
  owner="$(stat -c %U "$repo/.git")"
  as() { runuser -u "$owner" -- git -C "$repo" "$@"; }
  as config --unset-all "credential.https://github.com.helper" || true
  as config --add "credential.https://github.com.helper" ""
  as config --add "credential.https://github.com.helper" '!f() { [ "$1" = get ] && echo username=x-access-token && echo "password=$(sudo cat /etc/mi-iptv-github)"; }; f'
  echo "Clave guardada."
fi
[[ -s $file ]] || { echo "Todavía no hay clave: ejecuta sudo $0"; exit 1; }

runuser -u mi-iptv-apk -- /usr/bin/python3 -I /opt/mi-iptv/apk.py comprobar
GIT_TERMINAL_PROMPT=0 git -c credential.helper= -c credential.helper='!f() { [ "$1" = get ] && echo username=x-access-token && echo "password=$(cat /etc/mi-iptv-github)"; }; f' \
  ls-remote --exit-code "$url" refs/heads/main >/dev/null || { echo "La clave no sirve para git pull"; exit 1; }
echo "git pull funcionará."
