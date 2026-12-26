# Lemonade para Windows

Java 21 y Swing, con VLC (vlcj) para el vídeo. La lista, los países, la guía, los partidos y el servidor son **las
mismas clases** de la app de Android (`compartidos` en `build.gradle`); lo poco de Android que usan está hecho para el PC
en `src/android`.

- Compilar: `gradle juntar`. El instalador lo hace `.github/workflows/windows.yml` (jpackage e Inno Setup).
- Datos del usuario: `%LOCALAPPDATA%\Lemonade`. Los fallos, sin direcciones, en `registro.txt`.
- Prueba: `pruebas/servidor.py` (el servicio y un proveedor inventado) y `pruebas/Recorrido.java`, que recorre el programa
  instalado con ratón y teclado y guarda capturas.
- El vídeo no puede cambiar de panel ni la ventana rehacerse: Windows le daría otra ventana y VLC reconectaría.
