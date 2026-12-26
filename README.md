# Lemonade para Fire TV y móvil Android

Reproductor de listas M3U para Fire TV con Fire OS y móviles Android. No incluye canales ni listas.

- **Instalar:** abre en Downloader `github.com/USUARIO/iptv-firetv/releases/latest/download/lemonade.apk`.
- **Mando:** OK reproduce; OK mantenido marca favorito. Viendo la tele, OK muestra los botones, otro OK pausa o reproduce, arriba/abajo cambia de canal y el botón de menú (☰) abre los idiomas del sonido y los subtítulos que traiga el canal (en el móvil, el botón de subtítulos de la barra). Lo elegido se recuerda en ese aparato para todos los canales que lo traigan. Al mostrar los botones, bajo el nombre del canal sale lo que echan ahora y después.
- **Dispositivos:** cada uno queda pendiente hasta que el administrador lo aprueba y le asigna lista desde la app. Al reinstalar la app se reconoce el mismo aparato y conserva su aprobación.
- **Guía:** los canales españoles se buscan por su nombre en la guía abierta [EPG_dobleM](https://github.com/davidmuma/EPG_dobleM); para otros países se usa la del proveedor.
  La de España se guarda en el dispositivo una vez al día; la de otro país solo se descarga cuando se elige ese país en la guía.
  En la lista de canales, debajo del nombre de cada uno sale lo que echa ahora, hasta qué hora y cuánto lleva.
  "Todos los canales" enseña qué echan, con filtros, búsqueda y campana; "Lo que sigo", los partidos de tus equipos y torneos
  y, debajo, las jornadas que la guía todavía no trae, sacadas del calendario abierto [football.json](https://github.com/openfootball/football.json).
  La Champions, que ahí no está, sale de `calendario/`, que se pone al día sola cada mañana desde [football-data.org](https://www.football-data.org/) (`calendario/actualizar.py`, con la clave gratuita guardada en el secreto `FOOTBALL_DATA_KEY`).
  Si un canal de la guía no se reconoce en la lista, se elige a mano en el partido y se recuerda.
- **Avisos:** el administrador elige para cada lista cuándo avisar y de qué equipos, en Administración, Listas, Avisos, y puede poner otros
  a un solo dispositivo. Cada móvil puede cambiar cuándo le avisan, en Guía, Lo que sigo, Avisos. En la tele, la campana avisa en pantalla con la app abierta.
- **Lo que se sigue:** los equipos y torneos elegidos en un dispositivo valen para todos los de su lista: se guardan en el
  servidor. Con un servidor sin actualizar se quedan solo en ese dispositivo.
- **Logos:** los de los canales vienen de la guía (o de la lista, si los trae); se bajan una vez y se guardan un mes.
- **VPN:** el administrador sube un archivo `.ovpn` en Administración, VPN. Cada dispositivo la enciende con el escudo de arriba, junto al logo (verde encendida, rojo apagada), y solo
  pasa por ella esta app. Hace falta Android 7 o posterior. Usa el motor de [OpenVPN para Android](https://github.com/schwabe/ics-openvpn)
  (GPLv2, ver `licencias/OpenVPN.txt`).
- **Aspecto:** claro u oscuro, se elige en Más. Sin elegir, oscuro en la tele y el del móvil en el móvil.
- **Canal en pequeño:** un toque (u OK en la tele) pone el canal en pequeño dentro de la lista, con lo que echan ahora y después, y se sigue viendo mientras se elige otro. Otro toque en el mismo canal lo pasa a pantalla completa; al volver sigue en pequeño. Atrás, o el aspa en el móvil, lo quita. Solo hay una conexión a la vez, y es la misma en pequeño y a pantalla completa: al pasar de uno a otro no se conecta de nuevo.
- **Versiones nuevas:** la app avisa al abrirla y en Más. La actualización va a pantalla entera: porcentaje de la descarga, tres pasos (descargar, confirmar en la ventana de Android, instalar) y un botón para volver a enseñar la pregunta de Android. Acaba siempre en una pantalla que hay que cerrar: verde «Actualizada» con la versión, o roja «No se ha actualizado» con el motivo y Reintentar.
- **Si la app se cierra por un fallo:** sale una pantalla con el motivo (versión, aparato y dónde falló, sin direcciones ni claves) para hacerle una foto, y un botón para abrirla de nuevo.
- **Reproductor:** en Más se elige entre el normal (ExoPlayer), el de VLC, para los aparatos en los que el primero se atasca con
  algunas emisiones, y el de VLC por software, que no usa el descodificador del aparato. En la tele, mientras no se elija otro, VLC. Con OK o un toque sobre el canal salen arriba sus datos técnicos: formato, imágenes perdidas, esperas y
  reconexiones. El de VLC es [LibVLC para Android](https://code.videolan.org/videolan/libvlcjni) (LGPL 2.1, ver `licencias/VLC.txt`).
- **Reproductor automático:** si un canal no arranca en 12 s, la imagen se para dos veces, pierde más de una de cada cinco imágenes en medio minuto o no conecta, la app pasa sola al siguiente reproductor con el aviso «Optimizando el rendimiento» y recuerda en el aparato el que va bien. Si se elige uno a mano en Más, no cambia solo.
- **Carpetas:** los grupos de la lista van agrupados por tipo (deportes, tele, cine…), en cualquier idioma y con el color e icono de cada tipo (`Folders`; iconos de [Phosphor](https://phosphoricons.com), MIT, ver `licencias/Phosphor.txt`). La estrella de una carpeta o de un tipo la pone arriba en todos los aparatos de la lista; con un servidor sin actualizar, solo en ese aparato. En «Al abrir», en Más, se elige con qué país, carpeta o canal se abre la app en cada aparato; sin elegir, España y su primera carpeta.
- **Pantalla al ritmo del canal:** en la tele, sin tocar nada, la pantalla se pone a 50 Hz con los canales de 25 o
  50 imágenes por segundo (a 60 Hz van algo a saltitos) y vuelve a su ritmo al salir.
- **Servidor:** ver `servidor/README.md`.
- **Datos:** las listas se guardan cifradas en el servidor y en el almacenamiento privado de cada dispositivo. No la subas nunca a este repositorio.
