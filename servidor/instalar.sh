#!/usr/bin/env bash
# Instala Mi IPTV como proyecto aislado detrás de nginx (Debian o Ubuntu).
# Uso: sudo ./instalar.sh tv.ejemplo.com
# Repetirlo actualiza el servicio y conserva datos, clave y sitio de nginx.
set -euo pipefail

domain="${1:-}"
[[ $EUID -eq 0 ]] || { echo "Ejecútalo con sudo"; exit 1; }
[[ "$domain" =~ ^[a-z0-9-]+(\.[a-z0-9-]+)+$ ]] || { echo "Uso: sudo $0 tv.ejemplo.com"; exit 1; }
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
# Otro usuario trae la APK: así el servicio que atiende internet no puede cambiarla
id mi-iptv-apk >/dev/null 2>&1 || useradd --system --home-dir /var/www/mi-iptv --no-create-home --shell /usr/sbin/nologin mi-iptv-apk
install -d -m 755 /opt/mi-iptv
install -d -m 755 -o mi-iptv-apk -g mi-iptv-apk /var/www/mi-iptv
install -d -m 700 -o mi-iptv -g mi-iptv /var/lib/mi-iptv
install -d -m 750 -g mi-iptv /etc/mi-iptv
install -m 644 "$here/mi_iptv.py" "$here/apk.py" /opt/mi-iptv/
if [[ ! -s /etc/mi-iptv/clave ]]; then
  (umask 077; python3 -c 'from cryptography.fernet import Fernet; print(Fernet.generate_key().decode())' >/etc/mi-iptv/clave)
fi
chown root:mi-iptv /etc/mi-iptv/clave
chmod 640 /etc/mi-iptv/clave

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
ProtectKernelModules=yes
ProtectKernelLogs=yes
ProtectClock=yes
ProtectHostname=yes
RestrictNamespaces=yes
RestrictRealtime=yes
RestrictSUIDSGID=yes
LockPersonality=yes
SystemCallArchitectures=native
TasksMax=128
MemoryMax=256M

[Install]
WantedBy=multi-user.target
UNIT

cat >/etc/systemd/system/mi-iptv-apk.service <<UNIT
[Unit]
Description=Mi IPTV: traer la última APK
Wants=network-online.target
After=network-online.target

[Service]
Type=oneshot
User=mi-iptv-apk
ExecStart=/usr/bin/python3 -I /opt/mi-iptv/apk.py
NoNewPrivileges=yes
ProtectSystem=strict
ReadWritePaths=/var/www/mi-iptv
InaccessiblePaths=/var/lib/mi-iptv /etc/mi-iptv
ProtectHome=yes
PrivateTmp=yes
PrivateDevices=yes
ProtectKernelTunables=yes
ProtectControlGroups=yes
CapabilityBoundingSet=
ProtectKernelModules=yes
ProtectKernelLogs=yes
ProtectClock=yes
ProtectHostname=yes
RestrictNamespaces=yes
RestrictRealtime=yes
RestrictSUIDSGID=yes
LockPersonality=yes
SystemCallArchitectures=native
TasksMax=128
MemoryMax=256M
UNIT
cat >/etc/systemd/system/mi-iptv-apk.timer <<UNIT
[Unit]
Description=Mi IPTV: buscar versiones nuevas cada 5 minutos

[Timer]
OnCalendar=*:0/5
RandomizedDelaySec=30s
Persistent=true

[Install]
WantedBy=timers.target
UNIT

if [[ ! -s /var/lib/mi-iptv/admin.json ]]; then
  runuser -u mi-iptv -- /usr/bin/python3 -I /opt/mi-iptv/mi_iptv.py contrasena
fi
systemctl daemon-reload
systemctl enable mi-iptv
systemctl restart mi-iptv
curl -fs --noproxy '*' --retry 10 --retry-delay 1 --retry-connrefused "http://127.0.0.1:$port/api/health" >/dev/null

# En los servidores de antes la descarga se guardaba con otro nombre
if [[ -e $site ]] && grep -q 'filename="iptv.apk"' "$site"; then
  sed -i 's/filename="iptv.apk"/filename="lemonade.apk"/' "$site"
  if nginx -t; then systemctl reload nginx; else sed -i 's/filename="lemonade.apk"/filename="iptv.apk"/' "$site"; fi
fi
if [[ ! -e $site ]]; then
  cat >"$site" <<NGINX
server {
    listen 80;
    server_name $domain;

    location = /app { return 302 /iptv.apk; }
    location = /iptv.apk {
        root /var/www/mi-iptv;
        types { application/vnd.android.package-archive apk; }
        add_header Content-Disposition 'attachment; filename="lemonade.apk"';
    }
    location /windows/ {
        root /var/www/mi-iptv;
        default_type application/octet-stream;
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
# Los servidores de antes de la versión de Windows no tienen de dónde servirla: se añade a su sitio, y si nginx no lo
# acepta se deja como estaba
if ! grep -q 'location /windows/' "$site"; then
  cp -p "$site" /root/mi-iptv-nginx.antes
  sed -i '0,/^[[:space:]]*location \/api\/ {/s||    location /windows/ {\n        root /var/www/mi-iptv;\n        default_type application/octet-stream;\n    }\n&|' "$site"
  if grep -q 'location /windows/' "$site" && nginx -t; then
    systemctl reload nginx
  else
    cat /root/mi-iptv-nginx.antes >"$site"
    echo "No he podido añadir la descarga de Windows a nginx; el resto sigue igual y Lemonade la bajará de GitHub."
  fi
fi
# Pide un certificado solo para este subdominio
certbot --nginx --redirect --keep-until-expiring -d "$domain"
# Solo para este subdominio: quien ya entró por HTTPS no vuelve a bajar nada sin cifrar, y nginx no dice su versión.
# Si nginx no lo acepta, el sitio se queda como estaba
snippet=/etc/nginx/mi-iptv-seguro.conf
if ! grep -q "include $snippet;" "$site"; then
  cat >"$snippet" <<'NGINX'
server_tokens off;
add_header Strict-Transport-Security "max-age=31536000" always;
add_header X-Content-Type-Options nosniff always;
NGINX
  cp -p "$site" /root/mi-iptv-nginx.antes
  sed -i -E "s|^([[:space:]]*)server_name [^;]*;.*|&\\n\\1include $snippet;|; s|^([[:space:]]*)add_header Content-Disposition .*|&\\n\\1include $snippet;|" "$site"
  if nginx -t; then
    systemctl reload nginx
  else
    cat /root/mi-iptv-nginx.antes >"$site"
    rm -f "$snippet"
    echo "No he podido reforzar nginx: el sitio sigue como estaba."
  fi
fi
curl -fsS "https://$domain/api/health" >/dev/null
systemctl enable --now mi-iptv-apk.timer
if systemctl start mi-iptv-apk.service; then
  echo "Listo: https://$domain/app"
else
  journalctl -u mi-iptv-apk.service -n 5 --no-pager -o cat || true
  echo "El servidor funciona, pero no he podido traer la APK. Lo reintenta solo cada media hora."
fi
