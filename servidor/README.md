# Servicio de Mi IPTV

Un proceso de Python sin base de datos, detrás de nginx. No pasa vídeo por aquí.

- **Instalar o actualizar:** `sudo ./instalar.sh tv.ejemplo.com`. Antes, el subdominio debe apuntar a la IP del VPS.
- **Cambiar la contraseña de administrador:** `sudo runuser -u mi-iptv -- python3 -I /opt/mi-iptv/mi_iptv.py contrasena`. Cierra todas las sesiones.
- **Datos:** `/var/lib/mi-iptv/datos.cifrado`. **Clave:** `/etc/mi-iptv/clave`. Copia las dos cosas, en sitios distintos: sin la clave los datos no se recuperan.
- El cifrado protege copias y discos, no frente a quien ya sea root en el servidor.
- **APK:** `mi-iptv-apk.timer` busca cada 5 minutos la última versión publicada en GitHub y la deja en `/app`; la app avisa sola. Para no esperar: `sudo systemctl start mi-iptv-apk`.
- **Windows:** el mismo temporizador deja el último instalador en `/windows/Lemonade-Windows.exe`; Lemonade mira ahí y, si no está, en GitHub.
- **Firma de la APK:** `sudo ./firma.sh` la crea en `/etc/mi-iptv-firma.p12` y la enseña para guardarla como secreto `FIRMA` del repositorio. Sin ella no se publican versiones; si se pierde, hay que desinstalar la app para actualizar. Guárdala fuera del servidor y, comprobada la copia, bórrala de él: aquí no la usa nadie y es lo que protege las actualizaciones si alguien entra en el servidor.
- **Repositorio privado:** crea en GitHub un token de acceso detallado, solo para este repositorio y solo con lectura de "Contents", y ejecuta `sudo ./acceso.sh`: lo pide sin enseñarlo, lo guarda en `/etc/mi-iptv-github`, sirve también para `git pull` y comprueba que funciona. `sudo ./acceso.sh comprobar` lo repite sin pedirlo. Si caduca, dejan de llegar versiones: crea otro y repite.
- **Calendario:** el mismo temporizador trae `calendario/` cada seis horas y el servicio lo sirve en `/api/calendario/`.
- **Quitar:** `sudo systemctl disable --now mi-iptv mi-iptv-apk.timer`, borrar `/etc/nginx/sites-enabled/mi-iptv` y recargar nginx.
- **Revisar la seguridad del servidor:** `sudo ./revisar.sh tv.ejemplo.com`. Solo mira: ni cambia nada ni enseña claves.
- **Probar:** `python3 test_mi_iptv.py` (necesita `python3-cryptography`).

La dirección que usa la app está en `gradle.properties` (`servidor=`).
