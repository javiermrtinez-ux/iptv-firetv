; Instalador de Lemonade para Windows (Inno Setup). Se instala solo para el usuario, sin pedir permisos de administrador.
[Setup]
AppId={{6C1B7A52-3A0E-4B0B-9C57-2F6D0B7E4A11}
AppName=Lemonade
AppVersion={#Version}
AppPublisher=Lemonade
AppPublisherURL=https://github.com/javiermrtinez-ux/iptv-firetv
AppSupportURL=https://github.com/javiermrtinez-ux/iptv-firetv
AppCopyright=Lemonade
; Lo que Windows enseña en Propiedades, Detalles
VersionInfoVersion={#Version}
VersionInfoCompany=Lemonade
VersionInfoDescription=Instalador de Lemonade
VersionInfoProductName=Lemonade
VersionInfoProductVersion={#Version}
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
#ifdef Rapido
Compression=lzma2/fast
#else
Compression=lzma2/max
#endif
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
Type: filesandordirs; Name: "{app}\vpn"

[Files]
Source: "build\imagen\Lemonade\*"; DestDir: "{app}"; Flags: recursesubdirs ignoreversion

[Icons]
Name: "{userprograms}\Lemonade"; Filename: "{app}\Lemonade.exe"
Name: "{userdesktop}\Lemonade"; Filename: "{app}\Lemonade.exe"; Tasks: escritorio

[Run]
Filename: "{app}\Lemonade.exe"; Description: "Abrir Lemonade"; Flags: nowait postinstall skipifsilent

[Registry]
; La app lo pone si se quiere avisar con la ventana cerrada; al desinstalar se va
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueName: "Lemonade"; ValueType: none; Flags: uninsdeletevalue dontcreatekey

[Code]
{ Cuando la pone la propia app: espera a que se cierre y, haya ido bien o mal, la vuelve a abrir para que lo diga }
function Actualiza: Boolean;
begin
  Result := ExpandConstant('{param:actualiza|0}') = '1';
end;

function InitializeSetup: Boolean;
begin
  if Actualiza then Sleep(4000);
  Result := True;
end;

procedure DeinitializeSetup;
var
  Codigo: Integer;
begin
  if Actualiza then
    Exec(ExpandConstant('{localappdata}\Programs\Lemonade\Lemonade.exe'), '', '', SW_SHOWNORMAL, ewNoWait, Codigo);
end;

[UninstallDelete]
; Al desinstalar no queda nada de la lista, que lleva usuario y contraseña
Type: filesandordirs; Name: "{localappdata}\Lemonade"
