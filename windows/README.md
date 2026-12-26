# Lemonade para Windows

Java 21 y Swing, con VLC (vlcj) para el vídeo. La lista, los países, la guía, los partidos y el servidor son **las
mismas clases** de la app de Android (`compartidos` en `build.gradle`); lo poco de Android que usan está hecho para el PC
en `src/android`.

- Compilar: `gradle juntar`. El instalador lo hace `.github/workflows/windows.yml` (jpackage e Inno Setup).
- Datos del usuario: `%LOCALAPPDATA%\Lemonade`. Los fallos, sin direcciones, en `registro.txt`.
- Prueba: `pruebas/servidor.py` (el servicio y un proveedor inventado) y `pruebas/Recorrido.java`, que recorre el programa
  instalado con ratón y teclado y guarda capturas.
- El vídeo no puede cambiar de panel ni la ventana rehacerse: Windows le daría otra ventana y VLC reconectaría.
- VPN: el OpenVPN oficial (va en el instalador y se instala la primera vez que se usa, con permiso de administrador). La
  ruta por la VPN tiene la peor prioridad, así que solo la usa quien sale desde su dirección: `Relay.java`, por donde pasan
  la lista, la guía y los canales de Lemonade. El resto del equipo sigue por su conexión.
- Administración: botón derecho en ☰, o «Soy el administrador» en la pantalla de aprobar. Con la sesión abierta sale en ☰.
- Versiones: si pasan las pruebas, el workflow publica el instalador y `version.json` en la etiqueta `windows`
  (prepublicación, para no tocar `releases/latest`, que es la APK). El servidor guarda una copia en `/windows/`.
