#!/usr/bin/env bash
# En un Linux aparte (WSL): un servidor OpenVPN de verdad y, solo al otro lado de él, un canal. Deja el .ovpn donde se le diga.
# Uso: vpn.sh /ruta/emision.ts /ruta/vpn.ovpn
set -euo pipefail
stream="$1" out="$2"
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq && apt-get install -y -qq openvpn openssl python3 iproute2 >/dev/null
rm -rf /srv/vpn && mkdir -p /srv/vpn && cd /srv/vpn
cp "$stream" emision.ts
openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -keyout ca.key -out ca.crt -days 30 -subj "/CN=Prueba Lemonade" 2>/dev/null
for who in servidor cliente; do
  openssl req -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -keyout $who.key -out $who.csr -subj "/CN=$who" 2>/dev/null
  usage=$([ $who = servidor ] && echo serverAuth || echo clientAuth)
  openssl x509 -req -in $who.csr -CA ca.crt -CAkey ca.key -CAcreateserial -days 30 -out $who.crt \
    -extfile <(printf 'keyUsage=critical,digitalSignature,keyAgreement\nextendedKeyUsage=%s\n' $usage) 2>/dev/null
done
cat >clave.sh <<'S'
#!/bin/sh
[ "$(sed -n 1p "$1")" = demo ] && [ "$(sed -n 2p "$1")" = "clave de prueba" ]
S
chmod +x clave.sh
# Como los de verdad, pide que todo el equipo vaya por la VPN: Lemonade no debe hacerle caso
cat >servidor.conf <<C
port 1194
proto tcp-server
dev tun
server 10.8.0.0 255.255.255.0
topology subnet
ca ca.crt
cert servidor.crt
key servidor.key
dh none
auth-user-pass-verify ./clave.sh via-file
script-security 2
push "redirect-gateway def1"
keepalive 5 30
tmp-dir /tmp
verb 3
log servidor.log
C
ip addr add 10.99.0.1/32 dev lo 2>/dev/null || true
cat >canal.py <<'P'
import http.server, time
data = open("emision.ts", "rb").read()
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200); self.send_header("Content-Type", "video/mp2t"); self.end_headers()
        began, sent, size = time.time(), 0, 18800
        try:
            while True:
                at = sent % len(data)
                self.wfile.write(data[at:at + size]); sent += len(data[at:at + size])
                ahead = sent / (len(data) / 60) - (time.time() - began) - 3
                if ahead > 0: time.sleep(ahead)
        except OSError: pass
http.server.ThreadingHTTPServer(("10.99.0.1", 9001), H).serve_forever()
P
{
  printf 'client\ndev tun\nproto tcp\nremote %s 1194\nnobind\nremote-cert-tls server\nauth-user-pass\nverb 3\nredirect-gateway def1\n' "$(hostname -I | cut -d' ' -f1)"
  printf '<ca>\n%s\n</ca>\n<cert>\n%s\n</cert>\n<key>\n%s\n</key>\n' "$(cat ca.crt)" "$(openssl x509 -in cliente.crt)" "$(cat cliente.key)"
} >"$out"
python3 canal.py >canal.log 2>&1 &
echo "Servidor de la VPN en marcha"
exec openvpn --config servidor.conf
