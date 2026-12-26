#!/usr/bin/env bash
# Mira la seguridad del servidor y dice qué conviene arreglar. No cambia nada ni enseña claves.
# Uso: sudo servidor/revisar.sh [tv.ejemplo.com]
set -uo pipefail
[[ $EUID -eq 0 ]] || { echo "Ejecútalo con sudo"; exit 1; }
domain="${1:-tv.dutifri.com}"
bad=0
good() { echo "BIEN    $*"; }
warn() { echo "REVISAR $*"; bad=$((bad + 1)); }

ssh="$(sshd -T 2>/dev/null)"
if [[ -z "$ssh" ]]; then warn "no he podido leer la configuración de SSH"
else
  # Con keyboard-interactive también se entra con contraseña
  if grep -qE '^(passwordauthentication|kbdinteractiveauthentication) yes' <<<"$ssh"; then
    warn "SSH deja entrar con contraseña. Mejor solo con clave (antes, comprueba que entras con ella)"
  else good "SSH solo deja entrar con clave"; fi
  if grep -q '^permitrootlogin yes' <<<"$ssh"; then warn "SSH deja entrar directamente como root"
  else good "root no entra por SSH con contraseña"; fi
fi

if systemctl is-active --quiet fail2ban || systemctl is-active --quiet crowdsec; then good "hay freno a los intentos repetidos"
else warn "no hay fail2ban: nada frena a quien prueba contraseñas por SSH"; fi

if [[ "$(apt-config dump APT::Periodic::Unattended-Upgrade 2>/dev/null)" == *'"1"'* ]]; then good "los parches de seguridad se instalan solos"
else warn "los parches de seguridad no se instalan solos (paquete unattended-upgrades)"; fi
pending="$(apt-get -s upgrade 2>/dev/null | grep -c '^Inst .*[Ss]ecurity')"
if [[ "$pending" -gt 0 ]]; then warn "$pending parches de seguridad sin instalar"; else good "sin parches de seguridad pendientes, según la última consulta de apt"; fi
if [[ -e /var/run/reboot-required ]]; then warn "falta reiniciar para que valgan algunos parches"; fi

# Lo que escucha hacia fuera, aparte de SSH y la web
open="$(ss -ltnHp | awk '$4 !~ /^(127\.|\[::1\]|\[::ffff:127\.)/ {n=split($4,a,":"); p=$6; gsub(/users:\(\("|".*/,"",p); print a[n]" ("p")"}' | sort -un | grep -vE '^(22|80|443) |\((sshd|nginx)\)$' | paste -sd, -)"
if [[ -n "$open" ]]; then warn "puertos que escuchan hacia fuera: $open. Si hay cortafuegos puede que no se llegue a ellos"
else good "hacia fuera solo escuchan SSH y la web"; fi
if ufw status 2>/dev/null | grep -q '^Status: active' || systemctl is-active --quiet firewalld || nft list ruleset 2>/dev/null | grep -qE 'hook input.*policy drop'; then
  good "hay cortafuegos en el servidor"
else warn "no veo cortafuegos en el servidor (OVH puede tener el suyo)"; fi

if [[ -e /etc/mi-iptv-firma.p12 ]] || compgen -G '/home/*/lemonade-firma.p12' >/dev/null; then
  warn "la clave que firma las actualizaciones sigue aquí: guárdala fuera, compruébala y bórrala"
else good "la clave de firma no está en el servidor"; fi
for f in /var/lib/mi-iptv /etc/mi-iptv/clave /etc/mi-iptv-github; do
  [[ -e $f ]] || continue
  if [[ "$(stat -c %a "$f")" =~ 0$ ]]; then good "$f está cerrado a otros usuarios"; else warn "$f lo puede leer cualquier usuario del servidor"; fi
done
if systemctl is-active --quiet mi-iptv; then good "el servicio de Lemonade está en marcha"; else warn "el servicio de Lemonade está parado"; fi
if ss -ltnH 'sport = :8787' | grep -qv '127\.0\.0\.1:8787'; then warn "el puerto 8787 está abierto hacia fuera"; fi
if echo | timeout 10 openssl s_client -connect "$domain:443" -servername "$domain" 2>/dev/null | openssl x509 -checkend 1209600 -noout >/dev/null 2>&1; then
  good "el certificado de $domain vale más de 14 días"
else warn "el certificado de $domain caduca en menos de 14 días o no se puede comprobar"; fi
echo
if [[ $bad -eq 0 ]]; then echo "Nada que revisar."; else echo "Cosas que revisar: $bad"; fi
