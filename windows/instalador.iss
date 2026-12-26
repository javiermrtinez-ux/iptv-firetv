; Instalador de Lemonade para Windows (Inno Setup). Se instala solo para el usuario, sin pedir permisos de administrador.
[Setup]
AppId={{6C1B7A52-3A0E-4B0B-9C57-2F6D0B7E4A11}
AppName=Lemonade
AppVersion={#Version}
AppPublisher=Lemonade
DefaultDirName={localappdata}\Programs\Lemonade
DisableDirPage=yes
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0
OutputDir=build
OutputBaseFilename=Lemonade-Windows
SetupIconFile=build\icono.ico
UninstallDisplayIcon={app}\Lemonade.exe
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern
; Si está abierta al actualizar, la cierra y sigue
CloseApplications=force
RestartApplications=no

[Languages]
Name: "es"; MessagesFile: "compiler:Languages\Spanish.isl"

[Tasks]
Name: "escritorio"; Description: "Poner un acceso directo en el escritorio"

[InstallDelete]
; Lo de la versión anterior que ya no se use
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"
Type: filesandordirs; Name: "{app}\vlc"

[Files]
Source: "build\imagen\Lemonade\*"; DestDir: "{app}"; Flags: recursesubdirs ignoreversion

[Icons]
Name: "{userprograms}\Lemonade"; Filename: "{app}\Lemonade.exe"
Name: "{userdesktop}\Lemonade"; Filename: "{app}\Lemonade.exe"; Tasks: escritorio

[Run]
Filename: "{app}\Lemonade.exe"; Description: "Abrir Lemonade"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
; Al desinstalar no queda nada de la lista, que lleva usuario y contraseña
Type: filesandordirs; Name: "{localappdata}\Lemonade"
