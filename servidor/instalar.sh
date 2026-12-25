#!/usr/bin/env bash
# Instala Mi IPTV como proyecto aislado detrás de nginx (Debian o Ubuntu).
# Uso: sudo ./instalar.sh tv.ejemplo.com [ruta-o-enlace-https-de-iptv.apk]
# Repetirlo actualiza el servicio y conserva datos, clave y sitio de nginx.
set -euo pipefail

domain="${1:-}" apk="${2:-}"
[[ $EUID -eq 0 ]] || { echo "Ejecútalo con sudo"; exit 1; }
[[ "$domain" =~ ^[a-z0-9-]+(\.[a-z0-9-]+)+$ ]] || { echo "Uso: sudo $0 tv.ejemplo.com [apk]"; exit 1; }
here="$(cd "$(dirname "$0")" && pwd)"
port=8787
site=/etc/nginx/sites-available/mi-iptv
link=/etc/nginx/sites-enabled/mi-iptv

for tool in nginx systemctl certbot curl ss python3; do
  command -v "$tool" >/dev/null || { echo "Falta $tool en el servidor. No he cambiado nada."; exit 1; }
done
[[ -d /etc/nginx/sites-enabled ]] || { echo "nginx no usa sites-enabled aquí. No he cambiado nada."; exit 1; }
nginx -t 2>/dev/null || { echo "La configuración actual de nginx ya tiene errores. No he cambiado nada."; exit 1; }
if [[ ! -e $site ]]; then
  names="$(nginx -T 2>/dev/null | grep -oE 'server_name[[:space:]][^;]*' || true)"
  if grep -qwF -- "$domain" <<<"$names"; then
    echo "Otro proyecto ya usa $domain. No he cambiado nada."; exit 1
  fi
  if [[ -n "$(ss -ltnH "sport = :$port")" ]]; then
    echo "El puerto $port está ocupado. No he cambiado nada."; exit 1
  fi
fi

python3 -c 'import cryptography' 2>/dev/null || apt-get install -y python3-cryptography
id mi-iptv >/dev/null 2>&1 || useradd --system --home-dir /var/lib/mi-iptv --shell /usr/sbin/nologin mi-iptv
install -d -m 755 /opt/mi-iptv /var/www/mi-iptv
install -d -m 700 -o mi-iptv -g mi-iptv /var/lib/mi-iptv
install -d -m 750 -g mi-iptv /etc/mi-iptv
install -m 644 "$here/mi_iptv.py" /opt/mi-iptv/mi_iptv.py
if [[ ! -s /etc/mi-iptv/clave ]]; then
  (umask 077; python3 -c 'from cryptography.fernet import Fernet; print(Fernet.generate_key().decode())' >/etc/mi-iptv/clave)
fi
chown root:mi-iptv /etc/mi-iptv/clave
chmod 640 /etc/mi-iptv/clave

if [[ -n "$apk" ]]; then
  tmp="$(mktemp)"
  if [[ "$apk" == https://* ]]; then curl -fsSL --proto '=https' -o "$tmp" "$apk"; else cp -- "$apk" "$tmp"; fi
  [[ "$(head -c 2 "$tmp")" == PK ]] || { rm -f "$tmp"; echo "Ese archivo no es una APK"; exit 1; }
  install -m 644 "$tmp" /var/www/mi-iptv/iptv.apk
  rm -f "$tmp"
fi

cat >/etc/systemd/system/mi-iptv.service <<UNIT
[Unit]
Description=Mi IPTV
After=network.target

[Service]
User=mi-iptv
ExecStart=/usr/bin/python3 -I /opt/mi-iptv/mi_iptv.py
Environment=MI_IPTV_PUERTO=$port
Restart=on-failure
UMask=0077
NoNewPrivileges=yes
ProtectSystem=strict
ReadWritePaths=/var/lib/mi-iptv
ProtectHome=yes
PrivateTmp=yes
PrivateDevices=yes
ProtectKernelTunables=yes
ProtectControlGroups=yes
RestrictAddressFamilies=AF_INET AF_UNIX
CapabilityBoundingSet=
MemoryMax=256M

[Install]
WantedBy=multi-user.target
UNIT

if [[ ! -s /var/lib/mi-iptv/admin.json ]]; then
  runuser -u mi-iptv -- /usr/bin/python3 -I /opt/mi-iptv/mi_iptv.py contrasena
fi
systemctl daemon-reload
systemctl enable mi-iptv
systemctl restart mi-iptv
curl -fsS --noproxy '*' --retry 10 --retry-delay 1 --retry-connrefused "http://127.0.0.1:$port/api/health" >/dev/null

if [[ ! -e $site ]]; then
  cat >"$site" <<NGINX
server {
    listen 80;
    server_name $domain;

    location = /app { return 302 /iptv.apk; }
    location = /iptv.apk {
        root /var/www/mi-iptv;
        types { application/vnd.android.package-archive apk; }
        add_header Content-Disposition 'attachment; filename="iptv.apk"';
    }
    location /api/ {
        proxy_pass http://127.0.0.1:$port;
        proxy_set_header X-Real-IP \$remote_addr;
        client_max_body_size 64k;
    }
    location / { return 404; }
}
NGINX
  ln -s "$site" "$link"
  if ! nginx -t; then
    rm -f "$link" "$site"
    echo "nginx no acepta el sitio nuevo: lo he quitado. El resto de proyectos sigue igual."; exit 1
  fi
  systemctl reload nginx
fi
# Pide un certificado solo para este subdominio
certbot --nginx --redirect --keep-until-expiring -d "$domain"
curl -fsS "https://$domain/api/health" >/dev/null
echo "Listo: https://$domain/app"
