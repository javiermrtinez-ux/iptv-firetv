# Servicio de Mi IPTV

Un proceso de Python sin base de datos, detrás de nginx. No pasa vídeo por aquí.

- **Instalar o actualizar:** `sudo ./instalar.sh tv.ejemplo.com [apk]`. Antes, el subdominio debe apuntar a la IP del VPS.
- **Cambiar la contraseña de administrador:** `sudo runuser -u mi-iptv -- python3 -I /opt/mi-iptv/mi_iptv.py contrasena`. Cierra todas las sesiones.
- **Datos:** `/var/lib/mi-iptv/datos.cifrado`. **Clave:** `/etc/mi-iptv/clave`. Copia las dos cosas, en sitios distintos: sin la clave los datos no se recuperan.
- El cifrado protege copias y discos, no frente a quien ya sea root en el servidor.
- **Quitar:** `sudo systemctl disable --now mi-iptv`, borrar `/etc/nginx/sites-enabled/mi-iptv` y recargar nginx.
- **Probar:** `python3 test_mi_iptv.py` (necesita `python3-cryptography`).

La dirección que usa la app está en `gradle.properties` (`servidor=`).
